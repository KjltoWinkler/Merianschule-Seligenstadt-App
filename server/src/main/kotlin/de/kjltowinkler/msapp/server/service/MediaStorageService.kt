package de.kjltowinkler.msapp.server.service

import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.database.SchoolManager
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest
import java.io.File
import java.net.URI
import java.time.Duration

data class PresignedUploadInfo(
    val key: String,
    val uploadUrl: String,
    val contentType: String,
    val expiresInSeconds: Long
)

data class StoredMedia(
    val bytes: ByteArray,
    val contentType: String,
    val etag: String
)

/**
 * Einheitlicher Medien-Speicher für Avatare, News-Bilder und Lehrerporträts.
 * Nutzt S3-kompatiblen Object Storage (AWS S3, MinIO, Hetzner, Cloudflare R2), sobald S3_BUCKET gesetzt ist;
 * andernfalls transparent das lokale Dateisystem unter `server/data/`.
 */
object MediaStorageService {

    @Volatile
    private var s3Client: S3Client? = null

    @Volatile
    private var s3Presigner: S3Presigner? = null

    val isS3Enabled: Boolean
        get() = !ServerConfig.s3Bucket.isNullOrBlank()

    private fun getBucket(): String = ServerConfig.s3Bucket
        ?: error("S3_BUCKET ist nicht konfiguriert.")

    private fun sanitizeKey(rawKey: String): String {
        val cleaned = rawKey.replace("\\", "/").trimStart('/')
        require(cleaned.isNotBlank() && !cleaned.contains("..")) {
            "Ungültiger Medien-Schlüssel: $rawKey"
        }
        return cleaned
    }

    @Synchronized
    private fun requireS3Client(): S3Client {
        s3Client?.let { return it }
        val credentialsProvider = if (!ServerConfig.s3AccessKey.isNullOrBlank() && !ServerConfig.s3SecretKey.isNullOrBlank()) {
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(ServerConfig.s3AccessKey, ServerConfig.s3SecretKey)
            )
        } else {
            DefaultCredentialsProvider.create()
        }

        val builder = S3Client.builder()
            .region(Region.of(ServerConfig.s3Region))
            .credentialsProvider(credentialsProvider)
            .serviceConfiguration(
                S3Configuration.builder()
                    .pathStyleAccessEnabled(ServerConfig.s3PathStyle)
                    .build()
            )

        ServerConfig.s3Endpoint?.let { endpoint ->
            builder.endpointOverride(URI.create(endpoint))
        }

        return builder.build().also { s3Client = it }
    }

    @Synchronized
    private fun requireS3Presigner(): S3Presigner {
        s3Presigner?.let { return it }
        val credentialsProvider = if (!ServerConfig.s3AccessKey.isNullOrBlank() && !ServerConfig.s3SecretKey.isNullOrBlank()) {
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(ServerConfig.s3AccessKey, ServerConfig.s3SecretKey)
            )
        } else {
            DefaultCredentialsProvider.create()
        }

        val builder = S3Presigner.builder()
            .region(Region.of(ServerConfig.s3Region))
            .credentialsProvider(credentialsProvider)
            .serviceConfiguration(
                S3Configuration.builder()
                    .pathStyleAccessEnabled(ServerConfig.s3PathStyle)
                    .build()
            )

        ServerConfig.s3Endpoint?.let { endpoint ->
            builder.endpointOverride(URI.create(endpoint))
        }

        return builder.build().also { s3Presigner = it }
    }

    /**
     * Erzeugt eine zeitlich begrenzte pre-signed PUT-URL, damit Clients Medien direkt
     * am Backend vorbei in den Object Storage (S3/MinIO/R2) hochladen können.
     */
    fun createPresignedUploadUrl(
        key: String,
        contentType: String = detectContentType(key),
        expiresInMinutes: Long = 5L
    ): PresignedUploadInfo? {
        if (!isS3Enabled) return null
        val safeKey = sanitizeKey(key)
        val duration = Duration.ofMinutes(expiresInMinutes.coerceIn(1L, 60L))
        val putReq = PutObjectRequest.builder()
            .bucket(getBucket())
            .key(safeKey)
            .contentType(contentType)
            .build()
        val presignReq = PutObjectPresignRequest.builder()
            .signatureDuration(duration)
            .putObjectRequest(putReq)
            .build()
        val url = requireS3Presigner().presignPutObject(presignReq).url().toString()
        return PresignedUploadInfo(
            key = safeKey,
            uploadUrl = url,
            contentType = contentType,
            expiresInSeconds = duration.seconds
        )
    }

    /**
     * Erzeugt eine zeitlich begrenzte pre-signed GET-URL für direkten Download aus dem Object Storage.
     */
    fun createPresignedDownloadUrl(
        key: String,
        expiresInMinutes: Long = 60L
    ): String? {
        if (!isS3Enabled) return null
        val safeKey = sanitizeKey(key)
        val getReq = GetObjectRequest.builder()
            .bucket(getBucket())
            .key(safeKey)
            .build()
        val presignReq = GetObjectPresignRequest.builder()
            .signatureDuration(Duration.ofMinutes(expiresInMinutes.coerceIn(1L, 1440L)))
            .getObjectRequest(getReq)
            .build()
        return requireS3Presigner().presignGetObject(presignReq).url().toString()
    }

    fun detectContentType(fileNameOrExt: String): String {
        val ext = fileNameOrExt.substringAfterLast('.', fileNameOrExt).lowercase()
        return when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "jpg", "jpeg" -> "image/jpeg"
            "apk" -> "application/vnd.android.package-archive"
            "json" -> "application/json"
            else -> "application/octet-stream"
        }
    }

    fun userAvatarKey(schoolId: String, userId: String, ext: String): String =
        sanitizeKey("schools/$schoolId/avatars/$userId.$ext")

    fun userAvatarPrefix(schoolId: String, userId: String): String =
        sanitizeKey("schools/$schoolId/avatars/$userId.")

    fun teacherAvatarKey(schoolId: String, safeCode: String, ext: String): String =
        sanitizeKey("schools/$schoolId/avatars/teacher_$safeCode.$ext")

    fun teacherAvatarPrefix(schoolId: String, safeCode: String): String =
        sanitizeKey("schools/$schoolId/avatars/teacher_$safeCode.")

    fun newsImageKey(schoolId: String, fileName: String): String =
        sanitizeKey("schools/$schoolId/news_images/${File(fileName).name}")

    private fun localFileForKey(key: String): File {
        val safeKey = sanitizeKey(key)
        val parts = safeKey.split("/")
        return if (parts.size >= 4 && parts[0] == "schools") {
            val schoolId = parts[1]
            val folder = parts[2]
            val name = parts.drop(3).joinToString("/")
            val paths = SchoolManager.getPaths(schoolId)
            when (folder) {
                "avatars" -> File(paths.avatarsDir, name)
                "news_images" -> File(paths.newsImagesDir, name)
                else -> File(paths.dataDir, parts.drop(2).joinToString("/"))
            }
        } else {
            File(ServerConfig.dataDir, safeKey)
        }
    }

    fun put(key: String, bytes: ByteArray, contentType: String = detectContentType(key)) {
        val safeKey = sanitizeKey(key)
        if (isS3Enabled) {
            val req = PutObjectRequest.builder()
                .bucket(getBucket())
                .key(safeKey)
                .contentType(contentType)
                .build()
            requireS3Client().putObject(req, RequestBody.fromBytes(bytes))
        } else {
            val file = localFileForKey(safeKey)
            file.parentFile?.let { if (!it.exists()) it.mkdirs() }
            file.writeBytes(bytes)
        }
    }

    fun get(key: String): StoredMedia? {
        val safeKey = sanitizeKey(key)
        return if (isS3Enabled) {
            try {
                val req = GetObjectRequest.builder()
                    .bucket(getBucket())
                    .key(safeKey)
                    .build()
                requireS3Client().getObjectAsBytes(req).let { resp ->
                    StoredMedia(
                        bytes = resp.asByteArray(),
                        contentType = resp.response().contentType() ?: detectContentType(safeKey),
                        etag = resp.response().eTag()?.trim('"') ?: safeKey.hashCode().toString()
                    )
                }
            } catch (_: NoSuchKeyException) {
                null
            }
        } else {
            val file = localFileForKey(safeKey)
            if (file.exists() && file.isFile) {
                StoredMedia(
                    bytes = file.readBytes(),
                    contentType = detectContentType(file.name),
                    etag = file.lastModified().toString()
                )
            } else null
        }
    }

    fun findFirstExisting(candidateKeys: List<String>): Pair<String, StoredMedia>? {
        for (key in candidateKeys) {
            val media = get(key)
            if (media != null) return key to media
        }
        return null
    }

    fun existsAny(candidateKeys: List<String>): String? {
        if (isS3Enabled) {
            for (key in candidateKeys) {
                val safeKey = sanitizeKey(key)
                val prefixMatch = requireS3Client().listObjectsV2(
                    ListObjectsV2Request.builder().bucket(getBucket()).prefix(safeKey).maxKeys(1).build()
                ).contents().firstOrNull { it.key() == safeKey }
                if (prefixMatch != null) return prefixMatch.eTag()?.trim('"') ?: prefixMatch.lastModified().toEpochMilli().toString()
            }
            return null
        }
        for (key in candidateKeys) {
            val file = localFileForKey(key)
            if (file.exists() && file.isFile) return file.lastModified().toString()
        }
        return null
    }

    fun deleteByPrefix(prefix: String) {
        val safePrefix = sanitizeKey(prefix)
        if (isS3Enabled) {
            val client = requireS3Client()
            val bucket = getBucket()
            val objects = client.listObjectsV2(
                ListObjectsV2Request.builder().bucket(bucket).prefix(safePrefix).build()
            ).contents()
            for (obj in objects) {
                client.deleteObject(
                    DeleteObjectRequest.builder().bucket(bucket).key(obj.key()).build()
                )
            }
        } else {
            val marker = localFileForKey(safePrefix + "dummy")
            val dir = marker.parentFile ?: return
            val namePrefix = safePrefix.substringAfterLast('/')
            if (!dir.exists()) return
            dir.listFiles { _, name -> name.startsWith(namePrefix) }?.forEach { it.delete() }
        }
    }

    @Synchronized
    fun close() {
        runCatching { s3Presigner?.close() }
        runCatching { s3Client?.close() }
        s3Presigner = null
        s3Client = null
    }
}
