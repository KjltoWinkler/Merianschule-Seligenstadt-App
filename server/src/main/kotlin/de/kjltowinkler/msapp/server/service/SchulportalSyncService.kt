package de.kjltowinkler.msapp.server.service

import de.kjltowinkler.msapp.data.schulportal.SchulportalClient
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.currentSchoolId
import de.kjltowinkler.msapp.server.database.withSchool
import de.kjltowinkler.msapp.server.repository.SubstitutionServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class SchulportalSyncStatus(
    val hasCredentials: Boolean,
    val schoolId: String,
    val username: String,
    val autoSyncEnabled: Boolean,
    val syncIntervalMinutes: Int,
    val lastSyncTimestamp: Long,
    val lastSyncText: String,
    val lastStatusMessage: String,
    val entriesCount: Int
)

@Serializable
data class SetSchulportalCredentialsRequest(
    val schoolId: String = "4322",
    val username: String,
    val password: String,
    val autoSyncEnabled: Boolean = true,
    val syncIntervalMinutes: Int = 15
)

private data class SchoolSyncState(
    var schulportalSchoolId: String = "",
    var username: String = "",
    var password: String = "",
    var autoSyncEnabled: Boolean = true,
    var syncIntervalMinutes: Int = 15,
    var lastSyncTimestamp: Long = 0L,
    var lastSyncText: String = "",
    var lastStatusMessage: String = "Noch keine Synchronisation durchgeführt.",
    var initialized: Boolean = false
) {
    val hasCredentials: Boolean
        get() = username.isNotBlank() && password.isNotBlank()
}

object SchulportalSyncService {

    private val schoolStates = ConcurrentHashMap<String, SchoolSyncState>()
    private val syncMutex = Mutex()

    private suspend fun getOrLoadState(notesSchoolId: String): SchoolSyncState {
        val existing = schoolStates[notesSchoolId]
        if (existing != null && existing.initialized) return existing

        val isDefault = notesSchoolId == SchoolManager.DEFAULT_SCHOOL_ID
        val state = schoolStates.computeIfAbsent(notesSchoolId) {
            if (isDefault) {
                SchoolSyncState(
                    schulportalSchoolId = System.getenv("SCHULPORTAL_SCHOOL_ID") ?: "4322",
                    username = System.getenv("SCHULPORTAL_USER") ?: "",
                    password = System.getenv("SCHULPORTAL_PASSWORD") ?: "",
                    autoSyncEnabled = (System.getenv("SCHULPORTAL_AUTO_SYNC") ?: "true").toBoolean(),
                    syncIntervalMinutes = System.getenv("SCHULPORTAL_SYNC_INTERVAL_MINUTES")?.toIntOrNull() ?: 15
                )
            } else {
                SchoolSyncState()
            }
        }

        if (!state.initialized) {
            DatabaseFactory.query(notesSchoolId) { conn ->
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT key, value FROM server_metadata WHERE key LIKE 'schulportal_%' OR key = 'substitutions_last_updated_text';").use { rs ->
                        while (rs.next()) {
                            val key = rs.getString("key")
                            val value = rs.getString("value")
                            when (key) {
                                "schulportal_school_id" -> if (value.isNotBlank()) state.schulportalSchoolId = value.trim('\'', '"', ' ')
                                "schulportal_username" -> if (value.isNotBlank()) state.username = value.trim('\'', '"', ' ')
                                "schulportal_password" -> if (value.isNotBlank()) state.password = value.trim('\'', '"', ' ')
                                "schulportal_auto_sync" -> state.autoSyncEnabled = value.trim('\'', '"', ' ').toBoolean()
                                "schulportal_interval" -> state.syncIntervalMinutes = value.trim('\'', '"', ' ').toIntOrNull() ?: 15
                                "schulportal_last_sync_time" -> state.lastSyncTimestamp = value.trim('\'', '"', ' ').toLongOrNull() ?: 0L
                                "schulportal_last_sync_text" -> state.lastSyncText = value.trim('\'', '"', ' ')
                                "substitutions_last_updated_text" -> if (state.lastSyncText.isBlank() && value.isNotBlank()) state.lastSyncText = value.trim('\'', '"', ' ')
                                "schulportal_last_status" -> state.lastStatusMessage = value.trim('\'', '"', ' ')
                            }
                        }
                    }
                }
            }
            state.initialized = true
        }
        return state
    }

    suspend fun init() {
        val schools = SchoolManager.listSchools()
        for (school in schools) {
            val state = getOrLoadState(school.id)
            if (state.hasCredentials) {
                println("Schulportal-Zugangsdaten für [${school.id}] ${state.schulportalSchoolId} (${state.username}) geladen. Auto-Sync: ${state.autoSyncEnabled} (${state.syncIntervalMinutes} Min.)")
            }
        }
    }

    suspend fun saveCredentials(req: SetSchulportalCredentialsRequest) {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        state.schulportalSchoolId = req.schoolId.trim()
        state.username = req.username.trim()
        state.password = req.password.trim()
        state.autoSyncEnabled = req.autoSyncEnabled
        state.syncIntervalMinutes = req.syncIntervalMinutes.coerceIn(2, 120)

        val now = System.currentTimeMillis()
        DatabaseFactory.query(notesSchoolId) { conn ->
            val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
            conn.prepareStatement(sql).use { stmt ->
                fun saveMeta(key: String, value: String) {
                    stmt.setString(1, key)
                    stmt.setString(2, value)
                    stmt.setLong(3, now)
                    stmt.executeUpdate()
                }

                saveMeta("schulportal_school_id", state.schulportalSchoolId)
                saveMeta("schulportal_username", state.username)
                saveMeta("schulportal_password", state.password)
                saveMeta("schulportal_auto_sync", state.autoSyncEnabled.toString())
                saveMeta("schulportal_interval", state.syncIntervalMinutes.toString())
            }
        }
    }

    suspend fun syncNow(force: Boolean = false): Result<Int> {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        if (!state.hasCredentials) {
            val msg = "Keine Schulportal-Zugangsdaten konfiguriert."
            state.lastStatusMessage = msg
            return Result.failure(IllegalStateException(msg))
        }

        return try {
            val (remoteEntries, updatedTime) = syncMutex.withLock {
                println("Starte automatische Synchronisation mit Schulportal Hessen [${notesSchoolId}] (${state.schulportalSchoolId}, Benutzer: ${state.username})...")
                val loginResult = SchulportalClient.login(state.schulportalSchoolId, state.username, state.password)
                if (loginResult.isFailure) {
                    val err = loginResult.exceptionOrNull()?.message ?: "Unbekannter Login-Fehler"
                    val msg = "Schulportal-Login fehlgeschlagen: $err"
                    state.lastStatusMessage = msg
                    println(msg)
                    return Result.failure(Exception(msg))
                }

                val fetchResult = SchulportalClient.fetchSubstitutionPlan()
                if (fetchResult.isFailure) {
                    val err = fetchResult.exceptionOrNull()?.message ?: "Unbekannter Abruf-Fehler"
                    val msg = "Abruf des Vertretungsplans fehlgeschlagen: $err"
                    state.lastStatusMessage = msg
                    println(msg)
                    return Result.failure(Exception(msg))
                }

                val entries = fetchResult.getOrNull() ?: emptyList()
                val updated = SchulportalClient.lastUpdated ?: "Letzte Aktualisierung: ${java.time.LocalDate.now()}"
                entries to updated
            }

            if (remoteEntries.isEmpty()) {
                state.lastStatusMessage = "Schulportal meldet 0 Vertretungs-Einträge."
                state.lastSyncTimestamp = System.currentTimeMillis()
                return Result.success(0)
            }

            val currentEntries = SubstitutionServerRepository.getAll()
            val hasChanges = currentEntries.size != remoteEntries.size ||
                currentEntries.map { it.id }.toSet() != remoteEntries.map { it.id }.toSet()

            state.lastSyncText = updatedTime
            state.lastSyncTimestamp = System.currentTimeMillis()

            if (hasChanges || force || currentEntries.isEmpty()) {
                val savedCount = SubstitutionServerRepository.replaceEntries(remoteEntries, replaceAll = true)
                SubstitutionServerRepository.cleanupOldWeeks()
                state.lastStatusMessage = "Erfolgreich synchronisiert: $savedCount Einträge übernommen ($updatedTime)."
                println(">>> [${notesSchoolId}] ${state.lastStatusMessage}")

                try {
                    de.kjltowinkler.msapp.server.websocket.TaskWebSocketManager.broadcastSubstitutionUpdate(
                        reason = "schulportal_sync",
                        count = savedCount
                    )
                } catch (e: Exception) {
                    println("Warnung beim Senden des Substitution-Broadcasts: ${e.message}")
                }

                DatabaseFactory.query(notesSchoolId) { conn ->
                    val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
                    conn.prepareStatement(sql).use { stmt ->
                        stmt.setString(1, "substitutions_last_updated_text")
                        stmt.setString(2, updatedTime)
                        stmt.setLong(3, state.lastSyncTimestamp)
                        stmt.executeUpdate()

                        stmt.setString(1, "schulportal_last_sync_time")
                        stmt.setString(2, state.lastSyncTimestamp.toString())
                        stmt.setLong(3, state.lastSyncTimestamp)
                        stmt.executeUpdate()
                    }
                }
                Result.success(savedCount)
            } else {
                DatabaseFactory.query(notesSchoolId) { conn ->
                    val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES ('schulportal_last_sync_time', ?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
                    conn.prepareStatement(sql).use { stmt ->
                        stmt.setString(1, state.lastSyncTimestamp.toString())
                        stmt.setLong(2, state.lastSyncTimestamp)
                        stmt.executeUpdate()
                    }
                }
                state.lastStatusMessage = "Keine Änderungen im Schulportal vorhanden. ($updatedTime)"
                println("[${notesSchoolId}] ${state.lastStatusMessage}")
                Result.success(remoteEntries.size)
            }
        } catch (e: Exception) {
            state.lastStatusMessage = "Fehler bei der Schulportal-Synchronisation: ${e.message}"
            println("[${notesSchoolId}] ${state.lastStatusMessage}")
            Result.failure(e)
        }
    }

    fun startBackgroundScheduler(scope: CoroutineScope) {
        scope.launch {
            delay(3000)
            runDueSyncs(initial = true)

            while (isActive) {
                delay(60_000L)
                runDueSyncs(initial = false)
            }
        }
    }

    private suspend fun runDueSyncs(initial: Boolean) {
        val schools = try {
            SchoolManager.listSchools()
        } catch (_: Exception) {
            return
        }
        val now = System.currentTimeMillis()
        for (school in schools) {
            try {
                val state = getOrLoadState(school.id)
                if (!state.hasCredentials || !state.autoSyncEnabled) continue
                val intervalMs = (state.syncIntervalMinutes * 60 * 1000L).coerceAtLeast(60_000L)
                if (initial || now - state.lastSyncTimestamp >= intervalMs) {
                    withSchool(school.id) {
                        syncNow()
                    }
                }
            } catch (e: Exception) {
                println("Hintergrund-Synchronisation [${school.id}] fehlgeschlagen: ${e.message}")
            }
        }
    }

    suspend fun getStatus(): SchulportalSyncStatus {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        val count = SubstitutionServerRepository.getCount()
        return SchulportalSyncStatus(
            hasCredentials = state.hasCredentials,
            schoolId = state.schulportalSchoolId,
            username = state.username,
            autoSyncEnabled = state.autoSyncEnabled,
            syncIntervalMinutes = state.syncIntervalMinutes,
            lastSyncTimestamp = state.lastSyncTimestamp,
            lastSyncText = state.lastSyncText,
            lastStatusMessage = state.lastStatusMessage,
            entriesCount = count
        )
    }
}
