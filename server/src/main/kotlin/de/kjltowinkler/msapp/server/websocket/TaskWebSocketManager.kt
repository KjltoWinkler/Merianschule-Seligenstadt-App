package de.kjltowinkler.msapp.server.websocket

import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.currentSchoolId
import de.kjltowinkler.msapp.server.service.ClusterEvent
import de.kjltowinkler.msapp.server.service.RedisEventBus
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object TaskWebSocketManager {
    private const val SEND_TIMEOUT_MS = 5_000L
    private const val MAX_SESSIONS_PER_USER = 20

    // Maps schoolId -> (userId -> set of active sessions)
    private val schoolUserSessions =
        ConcurrentHashMap<String, ConcurrentHashMap<String, CopyOnWriteArraySet<DefaultWebSocketSession>>>()

    private fun escapeJson(value: String): String = buildString(value.length + 4) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun nullableJsonString(value: String?): String =
        if (value != null) "\"${escapeJson(value)}\"" else "null"

    fun register(userId: String, session: DefaultWebSocketSession, schoolId: String = SchoolManager.DEFAULT_SCHOOL_ID): Boolean {
        val userMap = schoolUserSessions.computeIfAbsent(schoolId) { ConcurrentHashMap() }
        val sessions = userMap.computeIfAbsent(userId) { CopyOnWriteArraySet() }
        if (sessions.size >= MAX_SESSIONS_PER_USER) {
            return false
        }
        sessions.add(session)
        return true
    }

    fun unregister(userId: String, session: DefaultWebSocketSession, schoolId: String = SchoolManager.DEFAULT_SCHOOL_ID) {
        val userMap = schoolUserSessions[schoolId] ?: return
        val sessions = userMap[userId] ?: return
        sessions.remove(session)
        if (sessions.isEmpty()) {
            userMap.remove(userId, sessions)
        }
        if (userMap.isEmpty()) {
            schoolUserSessions.remove(schoolId, userMap)
        }
    }

    private suspend fun sendSafe(
        schoolId: String,
        userId: String,
        session: DefaultWebSocketSession,
        message: String
    ) {
        val sent = try {
            withTimeoutOrNull(SEND_TIMEOUT_MS) {
                session.send(Frame.Text(message))
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
        if (!sent) {
            unregister(userId, session, schoolId)
        }
    }

    suspend fun deliverTaskUpdateLocally(
        schoolId: String,
        userId: String,
        reason: String,
        originInstanceId: String?
    ) {
        val sessions = schoolUserSessions[schoolId]?.get(userId) ?: return
        val message = """{"event":"tasks_updated","reason":"${escapeJson(reason)}","origin":${nullableJsonString(originInstanceId)},"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for (session in sessions) {
                launch { sendSafe(schoolId, userId, session, message) }
            }
        }
    }

    suspend fun notifyTaskUpdate(
        userId: String,
        reason: String = "tasks_updated",
        originInstanceId: String? = null
    ) {
        val schoolId = currentSchoolId()
        deliverTaskUpdateLocally(schoolId, userId, reason, originInstanceId)
        RedisEventBus.publish(
            ClusterEvent(
                type = "ws_task_update",
                originNodeId = RedisEventBus.nodeId,
                schoolId = schoolId,
                targetUserId = userId,
                reason = reason,
                originClientId = originInstanceId
            )
        )
    }

    suspend fun deliverTaskBroadcastLocally(schoolId: String, reason: String) {
        val userMap = schoolUserSessions[schoolId] ?: return
        val message = """{"event":"tasks_updated","reason":"${escapeJson(reason)}","origin":null,"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for ((userId, sessions) in userMap) {
                for (session in sessions) {
                    launch { sendSafe(schoolId, userId, session, message) }
                }
            }
        }
    }

    suspend fun broadcastTaskUpdate(reason: String = "tasks_updated") {
        val schoolId = currentSchoolId()
        deliverTaskBroadcastLocally(schoolId, reason)
        RedisEventBus.publish(
            ClusterEvent(
                type = "ws_task_broadcast",
                originNodeId = RedisEventBus.nodeId,
                schoolId = schoolId,
                reason = reason
            )
        )
    }

    suspend fun deliverSubstitutionBroadcastLocally(schoolId: String, reason: String, count: Int) {
        val userMap = schoolUserSessions[schoolId] ?: return
        val message = """{"event":"substitutions_updated","reason":"${escapeJson(reason)}","count":$count,"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for ((userId, sessions) in userMap) {
                for (session in sessions) {
                    launch { sendSafe(schoolId, userId, session, message) }
                }
            }
        }
    }

    suspend fun broadcastSubstitutionUpdate(reason: String = "substitutions_updated", count: Int = 0) {
        val schoolId = currentSchoolId()
        deliverSubstitutionBroadcastLocally(schoolId, reason, count)
        RedisEventBus.publish(
            ClusterEvent(
                type = "ws_sub_broadcast",
                originNodeId = RedisEventBus.nodeId,
                schoolId = schoolId,
                reason = reason,
                count = count
            )
        )
    }

    suspend fun deliverSettingsUpdateLocally(schoolId: String, userId: String, originInstanceId: String?) {
        val sessions = schoolUserSessions[schoolId]?.get(userId) ?: return
        val message = """{"event":"settings_updated","origin":${nullableJsonString(originInstanceId)},"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for (session in sessions) {
                launch { sendSafe(schoolId, userId, session, message) }
            }
        }
    }

    suspend fun notifySettingsUpdate(
        userId: String,
        originInstanceId: String? = null
    ) {
        val schoolId = currentSchoolId()
        deliverSettingsUpdateLocally(schoolId, userId, originInstanceId)
        RedisEventBus.publish(
            ClusterEvent(
                type = "ws_settings_update",
                originNodeId = RedisEventBus.nodeId,
                schoolId = schoolId,
                targetUserId = userId,
                originClientId = originInstanceId
            )
        )
    }

    suspend fun deliverTimetableBroadcastLocally(schoolId: String, className: String) {
        val userMap = schoolUserSessions[schoolId] ?: return
        val message = """{"event":"timetable_updated","className":"${escapeJson(className)}","timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for ((userId, sessions) in userMap) {
                for (session in sessions) {
                    launch { sendSafe(schoolId, userId, session, message) }
                }
            }
        }
    }

    suspend fun broadcastTimetableUpdate(className: String) {
        val schoolId = currentSchoolId()
        deliverTimetableBroadcastLocally(schoolId, className)
        RedisEventBus.publish(
            ClusterEvent(
                type = "ws_timetable_update",
                originNodeId = RedisEventBus.nodeId,
                schoolId = schoolId,
                className = className
            )
        )
    }

    fun getActiveSessionCount(userId: String, schoolId: String = SchoolManager.DEFAULT_SCHOOL_ID): Int {
        return schoolUserSessions[schoolId]?.get(userId)?.size ?: 0
    }
}
