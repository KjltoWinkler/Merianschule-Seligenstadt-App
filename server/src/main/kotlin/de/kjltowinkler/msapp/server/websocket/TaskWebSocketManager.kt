package de.kjltowinkler.msapp.server.websocket

import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.currentSchoolId
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

object TaskWebSocketManager {
    // Maps schoolId -> (userId -> set of active sessions)
    private val schoolUserSessions =
        ConcurrentHashMap<String, ConcurrentHashMap<String, CopyOnWriteArraySet<DefaultWebSocketSession>>>()

    fun register(userId: String, session: DefaultWebSocketSession, schoolId: String = SchoolManager.DEFAULT_SCHOOL_ID) {
        val userMap = schoolUserSessions.computeIfAbsent(schoolId) { ConcurrentHashMap() }
        userMap.computeIfAbsent(userId) { CopyOnWriteArraySet() }.add(session)
    }

    fun unregister(userId: String, session: DefaultWebSocketSession, schoolId: String = SchoolManager.DEFAULT_SCHOOL_ID) {
        val userMap = schoolUserSessions[schoolId] ?: return
        val sessions = userMap[userId] ?: return
        sessions.remove(session)
        if (sessions.isEmpty()) {
            userMap.remove(userId)
        }
    }

    suspend fun notifyTaskUpdate(
        userId: String,
        reason: String = "tasks_updated",
        originInstanceId: String? = null
    ) {
        val schoolId = currentSchoolId()
        val sessions = schoolUserSessions[schoolId]?.get(userId) ?: return
        val originJson = if (originInstanceId != null) "\"$originInstanceId\"" else "null"
        val message = """{"event":"tasks_updated","reason":"$reason","origin":$originJson,"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for (session in sessions) {
                launch {
                    try {
                        session.send(Frame.Text(message))
                    } catch (_: Exception) {
                        // Ignore dead sessions; will be cleaned up on close
                    }
                }
            }
        }
    }

    suspend fun broadcastTaskUpdate(reason: String = "tasks_updated") {
        val schoolId = currentSchoolId()
        val userMap = schoolUserSessions[schoolId] ?: return
        val message = """{"event":"tasks_updated","reason":"$reason","origin":null,"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for ((_, sessions) in userMap) {
                for (session in sessions) {
                    launch {
                        try {
                            session.send(Frame.Text(message))
                        } catch (_: Exception) {
                            // Ignore dead sessions
                        }
                    }
                }
            }
        }
    }

    suspend fun broadcastSubstitutionUpdate(reason: String = "substitutions_updated", count: Int = 0) {
        val schoolId = currentSchoolId()
        val userMap = schoolUserSessions[schoolId] ?: return
        val message = """{"event":"substitutions_updated","reason":"$reason","count":$count,"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for ((_, sessions) in userMap) {
                for (session in sessions) {
                    launch {
                        try {
                            session.send(Frame.Text(message))
                        } catch (_: Exception) {
                            // Ignore dead sessions
                        }
                    }
                }
            }
        }
    }

    suspend fun notifySettingsUpdate(
        userId: String,
        originInstanceId: String? = null
    ) {
        val schoolId = currentSchoolId()
        val sessions = schoolUserSessions[schoolId]?.get(userId) ?: return
        val originJson = if (originInstanceId != null) "\"$originInstanceId\"" else "null"
        val message = """{"event":"settings_updated","origin":$originJson,"timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for (session in sessions) {
                launch {
                    try {
                        session.send(Frame.Text(message))
                    } catch (_: Exception) {
                        // Ignore dead sessions
                    }
                }
            }
        }
    }

    suspend fun broadcastTimetableUpdate(className: String) {
        val schoolId = currentSchoolId()
        val userMap = schoolUserSessions[schoolId] ?: return
        val cleanClass = className.replace("\"", "\\\"")
        val message = """{"event":"timetable_updated","className":"$cleanClass","timestamp":${System.currentTimeMillis()}}"""
        coroutineScope {
            for ((_, sessions) in userMap) {
                for (session in sessions) {
                    launch {
                        try {
                            session.send(Frame.Text(message))
                        } catch (_: Exception) {
                            // Ignore dead sessions
                        }
                    }
                }
            }
        }
    }

    fun getActiveSessionCount(userId: String, schoolId: String = SchoolManager.DEFAULT_SCHOOL_ID): Int {
        return schoolUserSessions[schoolId]?.get(userId)?.size ?: 0
    }
}
