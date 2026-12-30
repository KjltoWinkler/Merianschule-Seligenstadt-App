package de.kjltowinkler.msapp.server.service

import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.repository.ExamServerRepository
import de.kjltowinkler.msapp.server.repository.SchoolTaskRepository
import de.kjltowinkler.msapp.server.websocket.TaskWebSocketManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import redis.clients.jedis.Jedis
import redis.clients.jedis.JedisPool
import redis.clients.jedis.JedisPoolConfig
import redis.clients.jedis.JedisPubSub
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@Serializable
data class ClusterEvent(
    val type: String,
    val originNodeId: String,
    val schoolId: String,
    val targetUserId: String? = null,
    val reason: String? = null,
    val originClientId: String? = null,
    val className: String? = null,
    val count: Int = 0,
    val cacheScope: String? = null
)

/**
 * Optionaler Redis-Pub/Sub-Event-Bus für horizontale Skalierung (≥ 2 Backend-Instanzen).
 * Verteilt WebSocket-Benachrichtigungen und Cache-Invalidierungen über alle laufenden Nodes.
 * Ohne gesetzte REDIS_URL arbeitet der Server transparent im Single-Node-Modus ohne Overhead.
 */
object RedisEventBus {
    private const val CHANNEL_NAME = "msapp:cluster:events"
    private val logger = LoggerFactory.getLogger(RedisEventBus::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val nodeId: String = UUID.randomUUID().toString()

    @Volatile
    private var pool: JedisPool? = null

    @Volatile
    private var activePubSub: JedisPubSub? = null

    private val running = AtomicBoolean(false)

    val isEnabled: Boolean
        get() = !ServerConfig.redisUrl.isNullOrBlank()

    @Synchronized
    fun start() {
        val redisUrl = ServerConfig.redisUrl ?: return
        if (running.getAndSet(true)) return

        val uri = URI(redisUrl)
        val poolConfig = JedisPoolConfig().apply {
            maxTotal = 16
            maxIdle = 8
            minIdle = 2
            testOnBorrow = true
            testWhileIdle = true
            // Begrenzte Wartezeit & aktive Eviction ungenutzter Pool-Verbindungen
            blockWhenExhausted = true
            setMaxWait(java.time.Duration.ofSeconds(3))
            minEvictableIdleDuration = java.time.Duration.ofMinutes(2)
            timeBetweenEvictionRuns = java.time.Duration.ofSeconds(30)
            // Hinweis: Redis serverseitig idealerweise mit `maxmemory-policy allkeys-lru` betreiben
            // (für reine Pub/Sub- & Cache-Events).
        }
        pool = JedisPool(poolConfig, uri)

        thread(name = "redis-event-bus-subscriber", isDaemon = true) {
            while (running.get()) {
                try {
                    Jedis(uri).use { subClient ->
                        val pubSub = object : JedisPubSub() {
                            override fun onMessage(channel: String, message: String) {
                                handleIncoming(message)
                            }
                        }
                        activePubSub = pubSub
                        logger.info("RedisEventBus verbunden mit {} (Node {})", uri.host, nodeId.take(8))
                        subClient.subscribe(pubSub, CHANNEL_NAME)
                    }
                } catch (e: Exception) {
                    if (running.get()) {
                        logger.warn("RedisEventBus Verbindung getrennt ({}). Neuversuch in 3s...", e.message)
                        try {
                            Thread.sleep(3_000L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                } finally {
                    activePubSub = null
                }
            }
        }
    }

    fun publish(event: ClusterEvent) {
        val activePool = pool ?: return
        if (!running.get()) return
        scope.launch {
            try {
                activePool.resource.use { jedis ->
                    jedis.publish(CHANNEL_NAME, json.encodeToString(event))
                }
            } catch (e: Exception) {
                logger.warn("RedisEventBus Publish fehlgeschlagen ({}): {}", event.type, e.message)
            }
        }
    }

    fun publishCacheInvalidation(scopeName: String, schoolId: String? = null) {
        publish(
            ClusterEvent(
                type = "cache_invalidate",
                originNodeId = nodeId,
                schoolId = schoolId.orEmpty(),
                cacheScope = scopeName
            )
        )
    }

    internal fun handleIncoming(raw: String) {
        val event = runCatching { json.decodeFromString<ClusterEvent>(raw) }.getOrNull() ?: return
        // Eigene Nachrichten ignorieren, da lokal bereits direkt verarbeitet
        if (event.originNodeId == nodeId) return

        when (event.type) {
            "cache_invalidate" -> {
                val targetSchool = event.schoolId.takeIf { it.isNotBlank() }
                when (event.cacheScope) {
                    "schools" -> SchoolManager.invalidateCacheLocal()
                    "school_tasks" -> SchoolTaskRepository.invalidateCacheLocal(targetSchool)
                    "school_exams" -> ExamServerRepository.invalidateCacheLocal(targetSchool)
                }
            }
            "ws_task_update" -> {
                val uid = event.targetUserId ?: return
                scope.launch {
                    TaskWebSocketManager.deliverTaskUpdateLocally(
                        schoolId = event.schoolId,
                        userId = uid,
                        reason = event.reason ?: "tasks_updated",
                        originInstanceId = event.originClientId
                    )
                }
            }
            "ws_task_broadcast" -> {
                scope.launch {
                    TaskWebSocketManager.deliverTaskBroadcastLocally(
                        schoolId = event.schoolId,
                        reason = event.reason ?: "tasks_updated"
                    )
                }
            }
            "ws_sub_broadcast" -> {
                scope.launch {
                    TaskWebSocketManager.deliverSubstitutionBroadcastLocally(
                        schoolId = event.schoolId,
                        reason = event.reason ?: "substitutions_updated",
                        count = event.count
                    )
                }
            }
            "ws_settings_update" -> {
                val uid = event.targetUserId ?: return
                scope.launch {
                    TaskWebSocketManager.deliverSettingsUpdateLocally(
                        schoolId = event.schoolId,
                        userId = uid,
                        originInstanceId = event.originClientId
                    )
                }
            }
            "ws_timetable_update" -> {
                scope.launch {
                    TaskWebSocketManager.deliverTimetableBroadcastLocally(
                        schoolId = event.schoolId,
                        className = event.className.orEmpty()
                    )
                }
            }
        }
    }

    @Synchronized
    fun close() {
        running.set(false)
        runCatching { activePubSub?.unsubscribe() }
        runCatching { pool?.close() }
        pool = null
    }
}
