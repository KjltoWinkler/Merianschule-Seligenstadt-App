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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class SchulportalAccountDto(
    val id: String,
    val className: String,
    val schoolId: String,
    val username: String,
    val lastSyncTimestamp: Long = 0L,
    val lastStatusMessage: String = "Noch nicht synchronisiert",
    val entriesCount: Int = 0
)

@Serializable
data class SaveSchulportalAccountRequest(
    val id: String = "",
    val className: String,
    val schoolId: String = "4322",
    val username: String,
    val password: String = ""
)

@Serializable
data class SetSchulportalSettingsRequest(
    val schoolId: String = "4322",
    val autoSyncEnabled: Boolean = true,
    val syncIntervalMinutes: Int = 15
)

@Serializable
private data class StoredSchulportalAccount(
    val id: String,
    val className: String,
    val schoolId: String,
    val username: String,
    val password: String,
    val lastSyncTimestamp: Long = 0L,
    val lastStatusMessage: String = "Noch nicht synchronisiert",
    val entriesCount: Int = 0
) {
    fun toDto(): SchulportalAccountDto = SchulportalAccountDto(
        id = id,
        className = className,
        schoolId = schoolId,
        username = username,
        lastSyncTimestamp = lastSyncTimestamp,
        lastStatusMessage = lastStatusMessage,
        entriesCount = entriesCount
    )
}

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
    val entriesCount: Int,
    val accounts: List<SchulportalAccountDto> = emptyList()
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
    var accounts: MutableList<StoredSchulportalAccount> = mutableListOf(),
    var initialized: Boolean = false
) {
    val hasCredentials: Boolean
        get() = accounts.any { it.username.isNotBlank() && it.password.isNotBlank() } ||
            (username.isNotBlank() && password.isNotBlank())
}

object SchulportalSyncService {

    private val schoolStates = ConcurrentHashMap<String, SchoolSyncState>()
    private val syncMutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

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
            var loadedAccountsJson: String? = null
            DatabaseFactory.read(notesSchoolId) { conn ->
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT key, value FROM server_metadata WHERE key LIKE 'schulportal_%' OR key = 'substitutions_last_updated_text';").use { rs ->
                        while (rs.next()) {
                            val key = rs.getString("key")
                            val value = rs.getString("value")
                            when (key) {
                                "schulportal_school_id" -> if (value.isNotBlank()) state.schulportalSchoolId = value.trim('\'', '"', ' ')
                                "schulportal_username" -> state.username = value.trim('\'', '"', ' ')
                                "schulportal_password" -> state.password = value.trim('\'', '"', ' ')
                                "schulportal_auto_sync" -> state.autoSyncEnabled = value.trim('\'', '"', ' ').toBoolean()
                                "schulportal_interval" -> state.syncIntervalMinutes = value.trim('\'', '"', ' ').toIntOrNull() ?: 15
                                "schulportal_last_sync_time" -> state.lastSyncTimestamp = value.trim('\'', '"', ' ').toLongOrNull() ?: 0L
                                "schulportal_last_sync_text" -> state.lastSyncText = value.trim('\'', '"', ' ')
                                "substitutions_last_updated_text" -> if (state.lastSyncText.isBlank() && value.isNotBlank()) state.lastSyncText = value.trim('\'', '"', ' ')
                                "schulportal_last_status" -> state.lastStatusMessage = value.trim('\'', '"', ' ')
                                "schulportal_accounts_json" -> loadedAccountsJson = value
                            }
                        }
                    }
                }
            }
            if (!loadedAccountsJson.isNullOrBlank()) {
                val parsed = runCatching {
                    json.decodeFromString<List<StoredSchulportalAccount>>(loadedAccountsJson!!)
                }.getOrDefault(emptyList())
                state.accounts = parsed.toMutableList()
            } else if (state.username.isNotBlank() && state.password.isNotBlank()) {
                state.accounts = mutableListOf(
                    StoredSchulportalAccount(
                        id = "legacy-default",
                        className = "Alle",
                        schoolId = state.schulportalSchoolId.ifBlank { "4322" },
                        username = state.username,
                        password = state.password,
                        lastSyncTimestamp = state.lastSyncTimestamp,
                        lastStatusMessage = state.lastStatusMessage
                    )
                )
            }
            state.initialized = true
        }
        return state
    }

    private suspend fun persistAccounts(notesSchoolId: String, state: SchoolSyncState) {
        val now = System.currentTimeMillis()
        val encoded = json.encodeToString(state.accounts.toList())
        DatabaseFactory.write(notesSchoolId) { conn ->
            val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT (school_id, key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
            conn.prepareStatement(sql).use { stmt ->
                stmt.setString(1, "schulportal_accounts_json")
                stmt.setString(2, encoded)
                stmt.setLong(3, now)
                stmt.executeUpdate()
            }
        }
    }

    suspend fun init() {
        val schools = SchoolManager.listSchools()
        for (school in schools) {
            val state = getOrLoadState(school.id)
            if (state.hasCredentials) {
                println("Schulportal-Zugangsdaten für [${school.id}] geladen: ${state.accounts.size} Zugang/Zugänge. Auto-Sync: ${state.autoSyncEnabled} (${state.syncIntervalMinutes} Min.)")
            }
        }
    }

    suspend fun getAccounts(): List<SchulportalAccountDto> {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        return state.accounts.map { it.toDto() }
    }

    suspend fun saveSettings(req: SetSchulportalSettingsRequest) {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        state.schulportalSchoolId = req.schoolId.trim().ifBlank { "4322" }
        state.autoSyncEnabled = req.autoSyncEnabled
        state.syncIntervalMinutes = req.syncIntervalMinutes.coerceIn(2, 120)

        val now = System.currentTimeMillis()
        DatabaseFactory.write(notesSchoolId) { conn ->
            val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT (school_id, key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
            conn.prepareStatement(sql).use { stmt ->
                fun saveMeta(key: String, value: String) {
                    stmt.setString(1, key)
                    stmt.setString(2, value)
                    stmt.setLong(3, now)
                    stmt.executeUpdate()
                }
                saveMeta("schulportal_school_id", state.schulportalSchoolId)
                saveMeta("schulportal_auto_sync", state.autoSyncEnabled.toString())
                saveMeta("schulportal_interval", state.syncIntervalMinutes.toString())
            }
        }
    }

    suspend fun saveAccount(req: SaveSchulportalAccountRequest): Result<SchulportalAccountDto> {
        val className = req.className.trim()
        val username = req.username.trim()
        if (className.isBlank()) {
            return Result.failure(IllegalArgumentException("Klasse darf nicht leer sein."))
        }
        if (username.isBlank()) {
            return Result.failure(IllegalArgumentException("Benutzername darf nicht leer sein."))
        }

        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        val schoolId = req.schoolId.trim().ifBlank { state.schulportalSchoolId.ifBlank { "4322" } }

        val targetId = req.id.trim()
        val existingIdx = if (targetId.isNotBlank()) state.accounts.indexOfFirst { it.id == targetId } else -1

        val saved = if (existingIdx >= 0) {
            val prev = state.accounts[existingIdx]
            val finalPassword = req.password.trim().ifBlank { prev.password }
            if (finalPassword.isBlank()) {
                return Result.failure(IllegalArgumentException("Passwort ist erforderlich."))
            }
            val updated = prev.copy(
                className = className,
                schoolId = schoolId,
                username = username,
                password = finalPassword
            )
            state.accounts[existingIdx] = updated
            updated
        } else {
            val finalPassword = req.password.trim()
            if (finalPassword.isBlank()) {
                return Result.failure(IllegalArgumentException("Passwort ist erforderlich."))
            }
            val created = StoredSchulportalAccount(
                id = UUID.randomUUID().toString(),
                className = className,
                schoolId = schoolId,
                username = username,
                password = finalPassword
            )
            state.accounts.add(created)
            created
        }

        persistAccounts(notesSchoolId, state)
        return Result.success(saved.toDto())
    }

    suspend fun deleteAccount(accountId: String): Boolean {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        val removed = state.accounts.removeIf { it.id == accountId }
        if (!removed) return false

        if (accountId == "legacy-default") {
            state.username = ""
            state.password = ""
            val now = System.currentTimeMillis()
            DatabaseFactory.write(notesSchoolId) { conn ->
                val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT (school_id, key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
                conn.prepareStatement(sql).use { stmt ->
                    stmt.setString(1, "schulportal_username")
                    stmt.setString(2, "")
                    stmt.setLong(3, now)
                    stmt.executeUpdate()

                    stmt.setString(1, "schulportal_password")
                    stmt.setString(2, "")
                    stmt.setLong(3, now)
                    stmt.executeUpdate()
                }
            }
        }
        persistAccounts(notesSchoolId, state)
        return true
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
        DatabaseFactory.write(notesSchoolId) { conn ->
            val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT (school_id, key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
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

        val legacyIdx = state.accounts.indexOfFirst { it.id == "legacy-default" }
        if (legacyIdx >= 0) {
            state.accounts[legacyIdx] = state.accounts[legacyIdx].copy(
                schoolId = state.schulportalSchoolId,
                username = state.username,
                password = state.password
            )
            persistAccounts(notesSchoolId, state)
        } else if (state.accounts.isEmpty() && state.username.isNotBlank() && state.password.isNotBlank()) {
            state.accounts.add(
                StoredSchulportalAccount(
                    id = "legacy-default",
                    className = "Alle",
                    schoolId = state.schulportalSchoolId,
                    username = state.username,
                    password = state.password
                )
            )
            persistAccounts(notesSchoolId, state)
        }
    }

    suspend fun syncAccount(accountId: String, force: Boolean = true): Result<Int> {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        val account = state.accounts.find { it.id == accountId }
            ?: return Result.failure(IllegalArgumentException("Schulportal-Zugang nicht gefunden."))
        return syncAccountsInternal(notesSchoolId, state, listOf(account), isPartialSync = true, force = force)
    }

    suspend fun syncNow(force: Boolean = false): Result<Int> {
        val notesSchoolId = currentSchoolId()
        val state = getOrLoadState(notesSchoolId)
        val validAccounts = state.accounts.filter { it.username.isNotBlank() && it.password.isNotBlank() }
        if (validAccounts.isEmpty()) {
            val msg = "Keine Schulportal-Zugangsdaten konfiguriert."
            state.lastStatusMessage = msg
            return Result.failure(IllegalStateException(msg))
        }
        return syncAccountsInternal(notesSchoolId, state, validAccounts, isPartialSync = false, force = force)
    }

    private suspend fun syncAccountsInternal(
        notesSchoolId: String,
        state: SchoolSyncState,
        targetAccounts: List<StoredSchulportalAccount>,
        isPartialSync: Boolean,
        force: Boolean
    ): Result<Int> {
        return try {
            val collectedEntries = mutableListOf<de.kjltowinkler.msapp.data.substitution.SubstitutionEntry>()
            val succeededClasses = mutableSetOf<String>()
            val failedMessages = mutableListOf<String>()
            var lastUpdatedText = state.lastSyncText

            syncMutex.withLock {
                for (account in targetAccounts) {
                    val now = System.currentTimeMillis()
                    println("Starte Schulportal-Sync [${notesSchoolId}] Klasse=${account.className} (Schul-ID: ${account.schoolId}, Benutzer: ${account.username})...")
                    val loginResult = SchulportalClient.login(account.schoolId, account.username, account.password)
                    if (loginResult.isFailure) {
                        val err = loginResult.exceptionOrNull()?.message ?: "Unbekannter Login-Fehler"
                        val msg = "Login fehlgeschlagen: $err"
                        updateAccountState(state, account.id, now, msg, account.entriesCount)
                        failedMessages.add("${account.className}: $msg")
                        println("[$notesSchoolId][${account.className}] $msg")
                        continue
                    }

                    val fetchResult = SchulportalClient.fetchSubstitutionPlan()
                    if (fetchResult.isFailure) {
                        val err = fetchResult.exceptionOrNull()?.message ?: "Unbekannter Abruf-Fehler"
                        val msg = "Abruf fehlgeschlagen: $err"
                        updateAccountState(state, account.id, now, msg, account.entriesCount)
                        failedMessages.add("${account.className}: $msg")
                        println("[$notesSchoolId][${account.className}] $msg")
                        continue
                    }

                    val entries = fetchResult.getOrNull() ?: emptyList()
                    val updated = SchulportalClient.lastUpdated ?: "Letzte Aktualisierung: ${java.time.LocalDate.now()}"
                    lastUpdatedText = updated
                    collectedEntries.addAll(entries)
                    succeededClasses.add(account.className.trim().lowercase())
                    val msg = "OK: ${entries.size} Einträge ($updated)"
                    updateAccountState(state, account.id, now, msg, entries.size)
                }
            }

            persistAccounts(notesSchoolId, state)

            if (succeededClasses.isEmpty()) {
                val msg = if (failedMessages.isNotEmpty()) failedMessages.joinToString(" | ") else "Keine Zugänge erfolgreich synchronisiert."
                state.lastStatusMessage = msg
                return Result.failure(Exception(msg))
            }

            val dedupedRemote = collectedEntries.distinctBy { it.id }
            val currentEntries = SubstitutionServerRepository.getAll()

            val fullReplaceSafe = !isPartialSync && failedMessages.isEmpty()
            val finalEntries = if (fullReplaceSafe) {
                dedupedRemote
            } else {
                val keepExisting = currentEntries.filter { entry ->
                    val entryClass = entry.className.trim().lowercase()
                    entryClass.isNotBlank() && entryClass !in succeededClasses && "alle" !in succeededClasses
                }
                (keepExisting + dedupedRemote).distinctBy { it.id }
            }

            val hasChanges = currentEntries.size != finalEntries.size ||
                currentEntries.map { it.id }.toSet() != finalEntries.map { it.id }.toSet()

            state.lastSyncText = lastUpdatedText
            state.lastSyncTimestamp = System.currentTimeMillis()

            if (hasChanges || force || currentEntries.isEmpty()) {
                val savedCount = if (finalEntries.isNotEmpty()) {
                    SubstitutionServerRepository.replaceEntries(finalEntries, replaceAll = true)
                } else {
                    0
                }
                SubstitutionServerRepository.cleanupOldWeeks()
                val partialNote = if (failedMessages.isNotEmpty()) " (Fehler bei: ${failedMessages.joinToString("; ")})" else ""
                state.lastStatusMessage = "Erfolgreich synchronisiert: $savedCount Einträge aus ${succeededClasses.size}/${targetAccounts.size} Zugang/Zugängen ($lastUpdatedText).$partialNote"
                println(">>> [${notesSchoolId}] ${state.lastStatusMessage}")

                try {
                    de.kjltowinkler.msapp.server.websocket.TaskWebSocketManager.broadcastSubstitutionUpdate(
                        reason = "schulportal_sync",
                        count = savedCount
                    )
                } catch (e: Exception) {
                    println("Warnung beim Senden des Substitution-Broadcasts: ${e.message}")
                }

                DatabaseFactory.write(notesSchoolId) { conn ->
                    val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT (school_id, key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
                    conn.prepareStatement(sql).use { stmt ->
                        stmt.setString(1, "substitutions_last_updated_text")
                        stmt.setString(2, lastUpdatedText)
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
                DatabaseFactory.write(notesSchoolId) { conn ->
                    val sql = "INSERT INTO server_metadata (key, value, updated_at) VALUES ('schulportal_last_sync_time', ?, ?) ON CONFLICT (school_id, key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at;"
                    conn.prepareStatement(sql).use { stmt ->
                        stmt.setString(1, state.lastSyncTimestamp.toString())
                        stmt.setLong(2, state.lastSyncTimestamp)
                        stmt.executeUpdate()
                    }
                }
                val partialNote = if (failedMessages.isNotEmpty()) " (Fehler bei: ${failedMessages.joinToString("; ")})" else ""
                state.lastStatusMessage = "Keine Änderungen im Schulportal vorhanden. ($lastUpdatedText)$partialNote"
                println("[${notesSchoolId}] ${state.lastStatusMessage}")
                Result.success(finalEntries.size)
            }
        } catch (e: Exception) {
            state.lastStatusMessage = "Fehler bei der Schulportal-Synchronisation: ${e.message}"
            println("[${notesSchoolId}] ${state.lastStatusMessage}")
            Result.failure(e)
        }
    }

    private fun updateAccountState(
        state: SchoolSyncState,
        accountId: String,
        timestamp: Long,
        message: String,
        entriesCount: Int
    ) {
        val idx = state.accounts.indexOfFirst { it.id == accountId }
        if (idx >= 0) {
            state.accounts[idx] = state.accounts[idx].copy(
                lastSyncTimestamp = timestamp,
                lastStatusMessage = message,
                entriesCount = entriesCount
            )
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

    private suspend fun withSchoolSyncAdvisoryLock(schoolId: String, block: suspend () -> Unit) {
        DatabaseFactory.withAdvisoryLock("schulportal_sync:$schoolId", block)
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
                    withSchoolSyncAdvisoryLock(school.id) {
                        withSchool(school.id) {
                            syncNow()
                        }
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
        val displayUsername = when {
            state.accounts.size > 1 -> "${state.accounts.size} Klassen-Zugänge"
            state.accounts.size == 1 -> state.accounts.first().username
            else -> state.username
        }
        return SchulportalSyncStatus(
            hasCredentials = state.hasCredentials,
            schoolId = state.schulportalSchoolId,
            username = displayUsername,
            autoSyncEnabled = state.autoSyncEnabled,
            syncIntervalMinutes = state.syncIntervalMinutes,
            lastSyncTimestamp = state.lastSyncTimestamp,
            lastSyncText = state.lastSyncText,
            lastStatusMessage = state.lastStatusMessage,
            entriesCount = count,
            accounts = state.accounts.map { it.toDto() }
        )
    }
}
