package de.kjltowinkler.msapp.server

import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.service.ClusterEvent
import de.kjltowinkler.msapp.server.service.MediaStorageService
import de.kjltowinkler.msapp.server.service.RedisEventBus
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume
import org.junit.Test
import redis.clients.jedis.Jedis
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.CreateBucketRequest
import software.amazon.awssdk.services.s3.model.HeadBucketRequest
import software.amazon.awssdk.services.s3.model.NoSuchBucketException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Live-Integrationstest für die horizontale Skalierung:
 * - Redis Pub/Sub (Pool, Publish, Subscribe, Reconnect-Konfiguration)
 * - S3/MinIO Object Storage (put/get/existsAny/deleteByPrefix + echte pre-signed PUT/GET URLs)
 * - PostgreSQL Advisory Lock (gegenseitiger Ausschluss auf derselben Connection)
 */
class MultiNodeIntegrationTest {

    @Test
    fun testLiveRedisPubSubRoundTrip() {
        val redisUrl = ServerConfig.redisUrl
        Assume.assumeTrue("REDIS_URL nicht gesetzt – Redis-Live-Test übersprungen.", !redisUrl.isNullOrBlank())

        RedisEventBus.start()
        Thread.sleep(500L) // Subscriber verbinden lassen

        val received = java.util.concurrent.CopyOnWriteArrayList<String>()
        val subReady = java.util.concurrent.CountDownLatch(1)
        val receivedLatch = java.util.concurrent.CountDownLatch(1)

        val listenerThread = Thread {
            Jedis(URI(redisUrl!!)).use { sub ->
                sub.subscribe(object : redis.clients.jedis.JedisPubSub() {
                    override fun onSubscribe(channel: String, subscribedChannels: Int) {
                        subReady.countDown()
                    }

                    override fun onMessage(channel: String, message: String) {
                        received.add(message)
                        receivedLatch.countDown()
                        unsubscribe()
                    }
                }, "msapp:cluster:events")
            }
        }
        listenerThread.isDaemon = true
        listenerThread.start()

        assertTrue(subReady.await(5, java.util.concurrent.TimeUnit.SECONDS), "Redis-Subscriber wurde nicht rechtzeitig aktiv")
        val markerSchool = "redis-test-${System.currentTimeMillis()}"
        RedisEventBus.publishCacheInvalidation("school_tasks", markerSchool)
        assertTrue(receivedLatch.await(5, java.util.concurrent.TimeUnit.SECONDS), "Redis-Event kam nicht über Pub/Sub an")
        assertTrue(received.any { it.contains(markerSchool) && it.contains("school_tasks") })
    }

    @Test
    fun testLiveMinioObjectStorageAndPresignedUrls() {
        val bucket = ServerConfig.s3Bucket
        Assume.assumeTrue("S3_BUCKET nicht gesetzt – S3/MinIO-Live-Test übersprungen.", !bucket.isNullOrBlank())

        // Bucket bei lokalem MinIO sicherstellen
        S3Client.builder()
            .region(Region.of(ServerConfig.s3Region))
            .credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(ServerConfig.s3AccessKey, ServerConfig.s3SecretKey)
                )
            )
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(ServerConfig.s3PathStyle).build())
            .apply { ServerConfig.s3Endpoint?.let { endpointOverride(URI.create(it)) } }
            .build().use { adminS3 ->
                val exists = runCatching {
                    adminS3.headBucket(HeadBucketRequest.builder().bucket(bucket).build())
                    true
                }.recoverCatching { ex ->
                    if (ex is NoSuchBucketException || ex.message?.contains("404") == true) false else throw ex
                }.getOrDefault(false)
                if (!exists) {
                    adminS3.createBucket(CreateBucketRequest.builder().bucket(bucket).build())
                }
            }

        val schoolId = "s3-live-${System.currentTimeMillis()}"
        val key = MediaStorageService.newsImageKey(schoolId, "direct_upload.png")
        val payload = "minio-presigned-payload-${System.currentTimeMillis()}".toByteArray()

        // 1. Pre-signed PUT-URL erzeugen & direkt per HTTP hochladen (am Backend vorbei!)
        val presignedPut = MediaStorageService.createPresignedUploadUrl(key, "image/png", expiresInMinutes = 5L)
        assertNotNull(presignedPut)
        assertTrue(presignedPut.uploadUrl.contains(bucket!!))

        val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        val putReq = HttpRequest.newBuilder()
            .uri(URI.create(presignedPut.uploadUrl))
            .header("Content-Type", "image/png")
            .PUT(HttpRequest.BodyPublishers.ofByteArray(payload))
            .build()
        val putRes = http.send(putReq, HttpResponse.BodyHandlers.ofByteArray())
        assertTrue(putRes.statusCode() in 200..299, "Pre-signed PUT fehlgeschlagen: HTTP ${putRes.statusCode()}")

        // 2. Prüfen über MediaStorageService.get + existsAny
        assertNotNull(MediaStorageService.existsAny(listOf(key)))
        val stored = MediaStorageService.get(key)
        assertNotNull(stored)
        assertEquals("image/png", stored.contentType)
        assertEquals(String(payload), String(stored.bytes))

        // 3. Pre-signed GET-URL erzeugen & direkt per HTTP abrufen
        val presignedGet = MediaStorageService.createPresignedDownloadUrl(key, expiresInMinutes = 5L)
        assertNotNull(presignedGet)
        val getReq = HttpRequest.newBuilder().uri(URI.create(presignedGet)).GET().build()
        val getRes = http.send(getReq, HttpResponse.BodyHandlers.ofByteArray())
        assertEquals(200, getRes.statusCode())
        assertEquals(String(payload), String(getRes.body()))

        // 4. Mandanten-Präfix löschen -> darf nicht mehr existieren
        MediaStorageService.deleteByPrefix("schools/$schoolId/news_images/direct_upload")
        assertNull(MediaStorageService.get(key))
    }

    @Test
    fun testLivePostgresAdvisoryLockExclusion(): Unit = runBlocking {
        val dbUrl = System.getenv("DATABASE_URL") ?: System.getProperty("DATABASE_URL")
        Assume.assumeTrue("DATABASE_URL nicht gesetzt – Advisory-Lock-Live-Test übersprungen.", !dbUrl.isNullOrBlank())

        DatabaseFactory.init()
        val lockKey = "test_advisory_${System.currentTimeMillis()}"
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)

        val holder = async(kotlinx.coroutines.Dispatchers.IO) {
            DatabaseFactory.withAdvisoryLock(lockKey) {
                entered.countDown()
                release.await(5, java.util.concurrent.TimeUnit.SECONDS)
            }
        }

        assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
        // Zweiter Versuch während Lock gehalten wird -> MUSS false liefern!
        val competingAcquired = DatabaseFactory.withAdvisoryLock(lockKey) { }
        assertFalse(competingAcquired, "Zweite Instanz darf Advisory Lock nicht gleichzeitig erhalten!")

        release.countDown()
        assertTrue(holder.await(), "Erster Lock-Halter muss erfolgreich abgeschlossen haben")

        // Nach Freigabe muss Lock wieder erwerbbar sein
        val reacquired = DatabaseFactory.withAdvisoryLock(lockKey) { }
        assertTrue(reacquired, "Advisory Lock muss nach Freigabe wieder verfügbar sein")
    }
}
