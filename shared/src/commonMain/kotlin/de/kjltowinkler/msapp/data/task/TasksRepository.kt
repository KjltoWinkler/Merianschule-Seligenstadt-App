package de.kjltowinkler.msapp.data.task

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object TasksRepository {
    private const val KEY_CACHED_TASKS = "cached_tasks"
    private const val KEY_CACHED_LISTS = "cached_task_lists"
    private const val KEY_PENDING_DEL_TASKS = "pending_deleted_tasks"
    private const val KEY_PENDING_DEL_LISTS = "pending_deleted_lists"
    private const val KEY_DIRTY_TASKS = "dirty_tasks"
    private const val KEY_DIRTY_LISTS = "dirty_task_lists"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val _tasks = mutableStateListOf<TaskItem>()
    val tasks: List<TaskItem> get() = _tasks

    val privateLists = mutableStateListOf(
        TaskList(id = "my_tasks", title = "Meine Aufgaben")
    )

    val pendingInvitations = mutableStateListOf<SharedListInvitation>()
    var activeInvitationDialog by mutableStateOf<SharedListInvitation?>(null)
    private val notifiedInvitationIds = mutableSetOf<String>()

    private val _pendingDeletedTaskIds = mutableSetOf<String>()
    private val _pendingDeletedListIds = mutableSetOf<String>()
    private val _dirtyTaskIds = mutableSetOf<String>()
    private val _dirtyListIds = mutableSetOf<String>()

    var isSyncing by mutableStateOf(false)
        private set

    var lastSyncError by mutableStateOf<String?>(null)
        private set

    private val _tasksChangedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val tasksChangedEvents: SharedFlow<Unit> = _tasksChangedEvents.asSharedFlow()

    private val repositoryScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var syncJob: Job? = null
    private val syncMutex = Mutex()
    private var hasPendingSync = false

    var myTasksTitle: String
        get() = privateLists.firstOrNull { it.id == "my_tasks" }?.title ?: "Meine Aufgaben"
        set(value) {
            val index = privateLists.indexOfFirst { it.id == "my_tasks" }
            if (index != -1) {
                val now = getCurrentEpochMillis()
                privateLists[index] = privateLists[index].copy(title = value, updatedAt = now)
                _dirtyListIds.add("my_tasks")
                saveToCache()
                triggerBackgroundSync()
            }
        }

    init {
        loadFromCache()
        // Vorhandene Dummy-Sample-Aufgaben (z. B. "Bis", "Yes") vollständig aus dem Speicher entfernen
        val legacySamples = _tasks.filter { it.id.startsWith("sample_") }
        if (legacySamples.isNotEmpty()) {
            _tasks.removeAll(legacySamples)
            _pendingDeletedTaskIds.addAll(legacySamples.map { it.id })
            saveToCache()
        }
        if (BackendApiClient.isLoggedIn) {
            triggerBackgroundSync(debounceMs = 0)
            startRealtimeSync()
        }
    }

    private fun saveToCache() {
        runCatching {
            PlatformStorage.setString(KEY_CACHED_TASKS, json.encodeToString(_tasks.toList()))
            PlatformStorage.setString(KEY_CACHED_LISTS, json.encodeToString(privateLists.toList()))
            PlatformStorage.setString(KEY_PENDING_DEL_TASKS, json.encodeToString(_pendingDeletedTaskIds.toList()))
            PlatformStorage.setString(KEY_PENDING_DEL_LISTS, json.encodeToString(_pendingDeletedListIds.toList()))
            PlatformStorage.setString(KEY_DIRTY_TASKS, json.encodeToString(_dirtyTaskIds.toList()))
            PlatformStorage.setString(KEY_DIRTY_LISTS, json.encodeToString(_dirtyListIds.toList()))
        }
        _tasksChangedEvents.tryEmit(Unit)
    }

    private fun loadFromCache(): Boolean {
        return runCatching {
            val delTasksJson = PlatformStorage.getString(KEY_PENDING_DEL_TASKS)
            val delListsJson = PlatformStorage.getString(KEY_PENDING_DEL_LISTS)
            if (!delTasksJson.isNullOrBlank()) {
                val ids = json.decodeFromString<List<String>>(delTasksJson)
                _pendingDeletedTaskIds.addAll(ids)
            }
            if (!delListsJson.isNullOrBlank()) {
                val ids = json.decodeFromString<List<String>>(delListsJson)
                _pendingDeletedListIds.addAll(ids)
            }

            val dirtyTasksJson = PlatformStorage.getString(KEY_DIRTY_TASKS)
            val dirtyListsJson = PlatformStorage.getString(KEY_DIRTY_LISTS)
            if (!dirtyTasksJson.isNullOrBlank()) {
                val ids = json.decodeFromString<List<String>>(dirtyTasksJson)
                _dirtyTaskIds.addAll(ids)
            }
            if (!dirtyListsJson.isNullOrBlank()) {
                val ids = json.decodeFromString<List<String>>(dirtyListsJson)
                _dirtyListIds.addAll(ids)
            }

            val listsJson = PlatformStorage.getString(KEY_CACHED_LISTS)
            if (!listsJson.isNullOrBlank()) {
                val loadedLists = json.decodeFromString<List<TaskList>>(listsJson)
                privateLists.clear()
                privateLists.addAll(loadedLists)
                if (privateLists.none { it.id == "my_tasks" }) {
                    privateLists.add(0, TaskList(id = "my_tasks", title = "Meine Aufgaben"))
                }
            }

            val tasksJson = PlatformStorage.getString(KEY_CACHED_TASKS)
            if (!tasksJson.isNullOrBlank()) {
                val loadedTasks = json.decodeFromString<List<TaskItem>>(tasksJson)
                _tasks.clear()
                _tasks.addAll(loadedTasks)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun triggerBackgroundSync(debounceMs: Long = 300) {
        if (!BackendApiClient.isLoggedIn) return
        syncJob?.cancel()
        syncJob = repositoryScope.launch {
            if (debounceMs > 0) {
                delay(debounceMs)
            }
            syncWithServer()
        }
    }

    /**
     * Synchronisiert alle Aufgaben und Listen mit dem Ktor-Backend.
     */
    suspend fun syncWithServer(): Boolean {
        if (!BackendApiClient.isLoggedIn) return false
        if (!syncMutex.tryLock()) {
            hasPendingSync = true
            return false
        }
        isSyncing = true
        lastSyncError = null
        return try {
            val currentTasks = _tasks.filterNot { it.id.startsWith("sample_") }
            val currentLists = privateLists.toList()
            val legacySampleIds = _tasks.filter { it.id.startsWith("sample_") }.map { it.id }
            val delTasks = (_pendingDeletedTaskIds + legacySampleIds).distinct().toList()
            val delLists = _pendingDeletedListIds.toList()

            val result = BackendApiClient.syncTasks(
                tasks = currentTasks,
                lists = currentLists,
                deletedTaskIds = delTasks,
                deletedListIds = delLists
            )
            if (result.isSuccess) {
                val response = result.getOrNull()
                if (response != null) {
                    _pendingDeletedTaskIds.removeAll(delTasks.toSet())
                    _pendingDeletedListIds.removeAll(delLists.toSet())
                    _dirtyTaskIds.removeAll(currentTasks.map { it.id }.toSet())
                    _dirtyListIds.removeAll(currentLists.map { it.id }.toSet())

                    val cleanServerTasks = response.tasks.filterNot { it.id.startsWith("sample_") }
                    val extraServerSampleIds = response.tasks.filter { it.id.startsWith("sample_") }.map { it.id }
                    if (extraServerSampleIds.isNotEmpty()) {
                        _pendingDeletedTaskIds.addAll(extraServerSampleIds)
                    }

                    // In-place Abgleich, damit kein Flackern oder Statusverlust in Compose entsteht
                    val serverIds = cleanServerTasks.map { it.id }.toSet()
                    _tasks.removeAll { (!serverIds.contains(it.id) && !_dirtyTaskIds.contains(it.id)) || it.id.startsWith("sample_") }
                    for (serverTask in cleanServerTasks) {
                        val index = _tasks.indexOfFirst { it.id == serverTask.id }
                        if (index != -1) {
                            val local = _tasks[index]
                            if (!_dirtyTaskIds.contains(local.id) || serverTask.updatedAt >= local.updatedAt) {
                                if (local != serverTask) {
                                    _tasks[index] = serverTask
                                }
                            }
                        } else {
                            _tasks.add(serverTask)
                        }
                    }

                    val serverListIds = response.lists.map { it.id }.toSet()
                    privateLists.removeAll { it.id != "my_tasks" && !serverListIds.contains(it.id) && !_dirtyListIds.contains(it.id) }
                    for (serverList in response.lists) {
                        val index = privateLists.indexOfFirst { it.id == serverList.id }
                        if (index != -1) {
                            if (privateLists[index] != serverList) {
                                privateLists[index] = serverList
                            }
                        } else {
                            privateLists.add(serverList)
                        }
                    }
                    if (privateLists.none { it.id == "my_tasks" }) {
                        privateLists.add(0, TaskList(id = "my_tasks", title = "Meine Aufgaben"))
                    }
                    saveToCache()
                    true
                } else false
            } else {
                lastSyncError = result.exceptionOrNull()?.message
                false
            }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            lastSyncError = e.message
            false
        } finally {
            isSyncing = false
            syncMutex.unlock()
            if (hasPendingSync) {
                hasPendingSync = false
                triggerBackgroundSync(debounceMs = 100)
            }
        }
    }

    /**
     * Führt einen vollständigen, erzwungenen Abgleich mit dem Backend-Server / der Datenbank durch (z. B. bei Pull-to-Refresh).
     * Wartet via syncMutex.withLock zuverlässig auf eventuell laufende Hintergrund-Syncs, anstatt abzuweisen.
     */
    suspend fun reloadAndSync(): Boolean {
        if (!BackendApiClient.isLoggedIn) {
            loadFromCache()
            _tasks.removeAll { it.id.startsWith("sample_") }
            return true
        }
        return syncMutex.withLock {
            isSyncing = true
            lastSyncError = null
            try {
                val currentTasks = _tasks.filterNot { it.id.startsWith("sample_") }
                val currentLists = privateLists.toList()
                val legacySampleIds = _tasks.filter { it.id.startsWith("sample_") }.map { it.id }
                val delTasks = (_pendingDeletedTaskIds + legacySampleIds).distinct().toList()
                val delLists = _pendingDeletedListIds.toList()

                val result = BackendApiClient.syncTasks(
                    tasks = currentTasks,
                    lists = currentLists,
                    deletedTaskIds = delTasks,
                    deletedListIds = delLists
                )
                if (result.isSuccess) {
                    val response = result.getOrNull()
                    if (response != null) {
                        _pendingDeletedTaskIds.removeAll(delTasks.toSet())
                        _pendingDeletedListIds.removeAll(delLists.toSet())
                        _dirtyTaskIds.removeAll(currentTasks.map { it.id }.toSet())
                        _dirtyListIds.removeAll(currentLists.map { it.id }.toSet())

                        val cleanServerTasks = response.tasks.filterNot { it.id.startsWith("sample_") }
                        val extraServerSampleIds = response.tasks.filter { it.id.startsWith("sample_") }.map { it.id }
                        if (extraServerSampleIds.isNotEmpty()) {
                            _pendingDeletedTaskIds.addAll(extraServerSampleIds)
                        }

                        val serverIds = cleanServerTasks.map { it.id }.toSet()
                        _tasks.removeAll { (!serverIds.contains(it.id) && !_dirtyTaskIds.contains(it.id)) || it.id.startsWith("sample_") }
                        for (serverTask in cleanServerTasks) {
                            val index = _tasks.indexOfFirst { it.id == serverTask.id }
                            if (index != -1) {
                                val local = _tasks[index]
                                if (!_dirtyTaskIds.contains(local.id) || serverTask.updatedAt >= local.updatedAt) {
                                    if (local != serverTask) {
                                        _tasks[index] = serverTask
                                    }
                                }
                            } else {
                                _tasks.add(serverTask)
                            }
                        }

                        val serverListIds = response.lists.map { it.id }.toSet()
                        privateLists.removeAll { it.id != "my_tasks" && !serverListIds.contains(it.id) && !_dirtyListIds.contains(it.id) }
                        for (serverList in response.lists) {
                            val index = privateLists.indexOfFirst { it.id == serverList.id }
                            if (index != -1) {
                                if (privateLists[index] != serverList) {
                                    privateLists[index] = serverList
                                }
                            } else {
                                privateLists.add(serverList)
                            }
                        }
                        if (privateLists.none { it.id == "my_tasks" }) {
                            privateLists.add(0, TaskList(id = "my_tasks", title = "Meine Aufgaben"))
                        }
                        saveToCache()
                        true
                    } else false
                } else {
                    lastSyncError = result.exceptionOrNull()?.message
                    false
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastSyncError = e.message
                false
            } finally {
                isSyncing = false
            }
        }
    }

    /**
     * Zieht die neuesten Aufgaben und Listen vom Server (z.B. ausgelöst durch ein WebSocket-Event eines anderen Geräts),
     * ohne lokale ungespeicherte Daten blind zu überschreiben oder einen Push-Loop auszulösen.
     */
    suspend fun pullFromServer(): Boolean {
        if (!BackendApiClient.isLoggedIn) return false
        if (!syncMutex.tryLock()) {
            return false
        }
        return try {
            val tasksResult = BackendApiClient.fetchTasks()
            val listsResult = BackendApiClient.fetchTaskLists()
            if (tasksResult.isSuccess && listsResult.isSuccess) {
                val serverTasks = tasksResult.getOrNull() ?: emptyList()
                val serverLists = listsResult.getOrNull() ?: emptyList()

                val serverIds = serverTasks.map { it.id }.toSet()
                _tasks.removeAll { !serverIds.contains(it.id) && !_dirtyTaskIds.contains(it.id) }
                for (serverTask in serverTasks) {
                    val index = _tasks.indexOfFirst { it.id == serverTask.id }
                    if (index != -1) {
                        val local = _tasks[index]
                        if (!_dirtyTaskIds.contains(local.id) || serverTask.updatedAt > local.updatedAt) {
                            if (local != serverTask) {
                                _tasks[index] = serverTask
                                _dirtyTaskIds.remove(local.id)
                            }
                        }
                    } else {
                        _tasks.add(serverTask)
                    }
                }

                val serverListIds = serverLists.map { it.id }.toSet()
                privateLists.removeAll { it.id != "my_tasks" && !serverListIds.contains(it.id) && !_dirtyListIds.contains(it.id) }
                for (serverList in serverLists) {
                    val index = privateLists.indexOfFirst { it.id == serverList.id }
                    if (index != -1) {
                        val local = privateLists[index]
                        if (!_dirtyListIds.contains(local.id) || serverList.updatedAt > local.updatedAt) {
                            if (local != serverList) {
                                privateLists[index] = serverList
                                _dirtyListIds.remove(local.id)
                            }
                        }
                    } else {
                        privateLists.add(serverList)
                    }
                }
                if (privateLists.none { it.id == "my_tasks" }) {
                    privateLists.add(0, TaskList(id = "my_tasks", title = "Meine Aufgaben"))
                }
                saveToCache()
                checkPendingInvitations()
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        } finally {
            syncMutex.unlock()
        }
    }

    /**
     * Startet die permanente WebSocket-Echtzeitsynchronisation.
     */
    fun startRealtimeSync() {
        if (!BackendApiClient.isLoggedIn) return
        BackendApiClient.startRealtimeTaskUpdates {
            pullFromServer()
            checkPendingInvitations()
        }
        BackendApiClient.onInvitationReceivedListener = {
            checkPendingInvitations()
        }
    }

    fun stopRealtimeSync() {
        BackendApiClient.stopRealtimeTaskUpdates()
    }

    fun clearAndReset() {
        stopRealtimeSync()
        syncJob?.cancel()
        _tasks.clear()
        privateLists.clear()
        privateLists.add(TaskList(id = "my_tasks", title = "Meine Aufgaben"))
        pendingInvitations.clear()
        activeInvitationDialog = null
        notifiedInvitationIds.clear()
        _pendingDeletedTaskIds.clear()
        _pendingDeletedListIds.clear()
        _dirtyTaskIds.clear()
        _dirtyListIds.clear()
        hasPendingSync = false
        PlatformStorage.remove(KEY_CACHED_TASKS)
        PlatformStorage.remove(KEY_CACHED_LISTS)
        PlatformStorage.remove(KEY_PENDING_DEL_TASKS)
        PlatformStorage.remove(KEY_PENDING_DEL_LISTS)
        PlatformStorage.remove(KEY_DIRTY_TASKS)
        PlatformStorage.remove(KEY_DIRTY_LISTS)
        _tasksChangedEvents.tryEmit(Unit)
    }

    suspend fun checkPendingInvitations(): List<SharedListInvitation> {
        if (!BackendApiClient.isLoggedIn) return emptyList()
        return try {
            val result = BackendApiClient.fetchPendingInvitations()
            val invs = result.getOrNull() ?: emptyList()
            pendingInvitations.clear()
            pendingInvitations.addAll(invs)
            if (invs.isNotEmpty()) {
                val first = invs.first()
                if (activeInvitationDialog == null || activeInvitationDialog?.listId != first.listId) {
                    activeInvitationDialog = first
                }
                for (inv in invs) {
                    if (notifiedInvitationIds.add(inv.listId)) {
                        de.kjltowinkler.msapp.util.PlatformNotifier.sendTaskNotification(
                            title = "Einladung zu einer Liste",
                            summary = "${inv.ownerName} hat dich zu seiner Liste “${inv.title}” eingeladen."
                        )
                        de.kjltowinkler.msapp.data.notifications.NotificationRepository.addNotification(
                            title = "Einladung zu einer Liste",
                            message = "${inv.ownerName} hat dich zu seiner Liste “${inv.title}” eingeladen.",
                            type = de.kjltowinkler.msapp.data.notifications.NotificationType.INVITATION,
                            targetId = inv.listId
                        )
                    }
                }
            } else {
                activeInvitationDialog = null
            }
            invs
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            emptyList()
        }
    }

    suspend fun acceptInvitation(invitation: SharedListInvitation): Result<Boolean> = runCatching {
        val res = BackendApiClient.acceptInvitation(invitation.listId)
        if (res.isFailure) error(res.exceptionOrNull()?.message ?: "Fehler beim Annehmen")
        pendingInvitations.removeAll { it.listId == invitation.listId }
        if (activeInvitationDialog?.listId == invitation.listId) {
            activeInvitationDialog = pendingInvitations.firstOrNull()
        }
        pullFromServer()
        true
    }

    suspend fun declineInvitation(invitation: SharedListInvitation): Result<Boolean> = runCatching {
        val res = BackendApiClient.declineInvitation(invitation.listId)
        if (res.isFailure) error(res.exceptionOrNull()?.message ?: "Fehler beim Ablehnen")
        pendingInvitations.removeAll { it.listId == invitation.listId }
        if (activeInvitationDialog?.listId == invitation.listId) {
            activeInvitationDialog = pendingInvitations.firstOrNull()
        }
        true
    }

    suspend fun leaveSharedList(listId: String): Result<Boolean> = runCatching {
        val res = BackendApiClient.leaveSharedList(listId)
        if (res.isFailure) error(res.exceptionOrNull()?.message ?: "Fehler beim Verlassen")
        privateLists.removeAll { it.id == listId }
        _tasks.removeAll { it.listId == listId }
        saveToCache()
        pullFromServer()
        true
    }

    fun addTask(task: TaskItem) {
        val now = getCurrentEpochMillis()
        val taskWithDate = if (task.createdDate.isBlank()) {
            task.copy(createdDate = getTodayDate().formattedCompletedGerman(), updatedAt = now)
        } else task.copy(updatedAt = now)
        _dirtyTaskIds.add(taskWithDate.id)
        _tasks.add(0, taskWithDate)
        saveToCache()
        triggerBackgroundSync()
        TaskNotificationManager.checkAndNotify()
    }

    fun updateTask(task: TaskItem) {
        val index = _tasks.indexOfFirst { it.id == task.id }
        if (index != -1) {
            val now = getCurrentEpochMillis()
            val updated = task.copy(updatedAt = now)
            _dirtyTaskIds.add(updated.id)
            _tasks[index] = updated
            saveToCache()
            triggerBackgroundSync()
            TaskNotificationManager.checkAndNotify()
        }
    }

    fun toggleStarred(taskId: String) {
        val index = _tasks.indexOfFirst { it.id == taskId }
        if (index != -1) {
            val current = _tasks[index]
            val now = getCurrentEpochMillis()
            val updated = current.copy(isStarred = !current.isStarred, updatedAt = now)
            _dirtyTaskIds.add(updated.id)
            _tasks[index] = updated
            saveToCache()
            triggerBackgroundSync()
        }
    }

    fun toggleCompleted(taskId: String) {
        val index = _tasks.indexOfFirst { it.id == taskId }
        if (index != -1) {
            val current = _tasks[index]
            val now = getCurrentEpochMillis()
            val willBeCompleted = !current.isCompleted
            val completedDate = if (willBeCompleted) getTodayDate().formattedCompletedGerman() else ""
            val updated = current.copy(
                isCompleted = willBeCompleted,
                completedDate = completedDate,
                updatedAt = now
            )
            _dirtyTaskIds.add(updated.id)
            _tasks[index] = updated
            saveToCache()
            triggerBackgroundSync()
        }
    }

    fun deleteTask(taskId: String) {
        val task = _tasks.find { it.id == taskId }
        // Nur offizielle vom Admin/Lehrer erstellte Schulaufgaben (school_task_*) dürfen nicht gelöscht werden
        if (task?.isSchoolTask == true && task.id.startsWith("school_task_")) {
            return
        }
        _pendingDeletedTaskIds.add(taskId)
        _dirtyTaskIds.remove(taskId)
        _tasks.removeAll { it.id == taskId }
        saveToCache()
        triggerBackgroundSync()
    }

    fun deleteCompletedTasks(isSchoolTask: Boolean = false) {
        val toDelete = _tasks.filter { it.isSchoolTask == isSchoolTask && it.isCompleted && (!it.isSchoolTask || !it.id.startsWith("school_task_")) }
        toDelete.forEach {
            _pendingDeletedTaskIds.add(it.id)
            _dirtyTaskIds.remove(it.id)
        }
        _tasks.removeAll { toDelete.contains(it) }
        saveToCache()
        triggerBackgroundSync()
    }

    fun deleteAllMyTasks() {
        val toDelete = _tasks.filter { !it.isSchoolTask }
        toDelete.forEach {
            _pendingDeletedTaskIds.add(it.id)
            _dirtyTaskIds.remove(it.id)
        }
        _tasks.removeAll { !it.isSchoolTask }
        saveToCache()
        triggerBackgroundSync()
    }

    fun reorderPrivateLists(newOrder: List<TaskList>) {
        privateLists.clear()
        privateLists.addAll(newOrder)
        saveToCache()
    }

    fun moveTask(fromTaskId: String, toTaskId: String) {
        if (fromTaskId == toTaskId) return
        val fromIndex = _tasks.indexOfFirst { it.id == fromTaskId }
        val toIndex = _tasks.indexOfFirst { it.id == toTaskId }
        if (fromIndex != -1 && toIndex != -1) {
            val item = _tasks.removeAt(fromIndex)
            val newTargetIndex = _tasks.indexOfFirst { it.id == toTaskId }
            if (fromIndex < toIndex) {
                _tasks.add(newTargetIndex + 1, item)
            } else {
                _tasks.add(newTargetIndex, item)
            }
            _dirtyTaskIds.add(fromTaskId)
            saveToCache()
            triggerBackgroundSync()
        }
    }

    fun reorderTasks(orderedSubset: List<TaskItem>) {
        if (orderedSubset.size <= 1) return
        val subsetIds = orderedSubset.map { it.id }.toSet()
        val positions = _tasks.mapIndexedNotNull { index, task ->
            if (task.id in subsetIds) index else null
        }
        if (positions.size != orderedSubset.size) return
        var changed = false
        orderedSubset.forEachIndexed { i, task ->
            val pos = positions[i]
            if (_tasks[pos].id != task.id) {
                _tasks[pos] = task
                _dirtyTaskIds.add(task.id)
                changed = true
            }
        }
        if (changed) {
            saveToCache()
            triggerBackgroundSync()
        }
    }

    fun createPrivateList(title: String): TaskList {
        val now = getCurrentEpochMillis()
        val id = "list_${(100000..999999).random()}"
        val newList = TaskList(id = id, title = title.trim(), updatedAt = now)
        _dirtyListIds.add(newList.id)
        privateLists.add(newList)
        saveToCache()
        triggerBackgroundSync()
        return newList
    }

    fun renamePrivateList(listId: String, newTitle: String) {
        val index = privateLists.indexOfFirst { it.id == listId }
        if (index != -1) {
            val now = getCurrentEpochMillis()
            val updated = privateLists[index].copy(title = newTitle.trim(), updatedAt = now)
            _dirtyListIds.add(updated.id)
            privateLists[index] = updated
            saveToCache()
            triggerBackgroundSync()
        }
    }

    fun deletePrivateList(listId: String) {
        if (listId == "my_tasks") {
            deleteAllMyTasks()
            return
        }
        val toDeleteTasks = _tasks.filter { it.listId == listId }
        toDeleteTasks.forEach {
            if (!it.isSchoolTask) {
                _pendingDeletedTaskIds.add(it.id)
                _dirtyTaskIds.remove(it.id)
            }
        }
        _tasks.removeAll { it.listId == listId }
        privateLists.removeAll { it.id == listId }
        _dirtyListIds.remove(listId)
        _pendingDeletedListIds.add(listId)
        saveToCache()
        triggerBackgroundSync()
    }

    fun deleteCompletedTasksInList(listId: String) {
        val toDelete = if (listId == "my_tasks") {
            _tasks.filter { !it.isSchoolTask && (it.listId == "my_tasks" || it.listId.isEmpty()) && it.isCompleted }
        } else {
            _tasks.filter { it.listId == listId && it.isCompleted }
        }
        toDelete.forEach {
            _pendingDeletedTaskIds.add(it.id)
            _dirtyTaskIds.remove(it.id)
        }
        if (listId == "my_tasks") {
            _tasks.removeAll { !it.isSchoolTask && (it.listId == "my_tasks" || it.listId.isEmpty()) && it.isCompleted }
        } else {
            _tasks.removeAll { it.listId == listId && it.isCompleted }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun deleteAllTasksInList(listId: String) {
        val toDelete = if (listId == "my_tasks") {
            _tasks.filter { !it.isSchoolTask && (it.listId == "my_tasks" || it.listId.isEmpty()) }
        } else {
            _tasks.filter { it.listId == listId }
        }
        toDelete.forEach {
            _pendingDeletedTaskIds.add(it.id)
            _dirtyTaskIds.remove(it.id)
        }
        if (listId == "my_tasks") {
            _tasks.removeAll { !it.isSchoolTask && (it.listId == "my_tasks" || it.listId.isEmpty()) }
        } else {
            _tasks.removeAll { it.listId == listId }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllTasksInListCompleted(listId: String) {
        val today = getTodayDate().formattedCompletedGerman()
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            val matches = if (listId == "my_tasks") (!task.isSchoolTask && (task.listId == "my_tasks" || task.listId.isEmpty()))
                          else (!task.isSchoolTask && task.listId == listId)
            if (matches && !task.isCompleted) {
                val updated = task.copy(isCompleted = true, completedDate = today, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllTasksInListUncompleted(listId: String) {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            val matches = if (listId == "my_tasks") (!task.isSchoolTask && (task.listId == "my_tasks" || task.listId.isEmpty()))
                          else (!task.isSchoolTask && task.listId == listId)
            if (matches && task.isCompleted) {
                val updated = task.copy(isCompleted = false, completedDate = "", updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllTasksInListStarred(listId: String) {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            val matches = if (listId == "my_tasks") (!task.isSchoolTask && (task.listId == "my_tasks" || task.listId.isEmpty()))
                          else (!task.isSchoolTask && task.listId == listId)
            if (matches && !task.isStarred) {
                val updated = task.copy(isStarred = true, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun unstarAllTasksInList(listId: String) {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            val matches = if (listId == "my_tasks") (!task.isSchoolTask && (task.listId == "my_tasks" || task.listId.isEmpty()))
                          else (!task.isSchoolTask && task.listId == listId)
            if (matches && task.isStarred) {
                val updated = task.copy(isStarred = false, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllSchoolTasksStarred() {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isSchoolTask && !task.isStarred) {
                val updated = task.copy(isStarred = true, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun unstarAllSchoolTasks() {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isSchoolTask && task.isStarred) {
                val updated = task.copy(isStarred = false, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllSchoolTasksCompleted() {
        val today = getTodayDate().formattedCompletedGerman()
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isSchoolTask && !task.isCompleted) {
                val updated = task.copy(isCompleted = true, completedDate = today, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllSchoolTasksUncompleted() {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isSchoolTask && task.isCompleted) {
                val updated = task.copy(isCompleted = false, completedDate = "", updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun deleteCompletedStarredTasks() {
        val toDelete = _tasks.filter { it.isStarred && it.isCompleted && !it.isSchoolTask }
        toDelete.forEach {
            _pendingDeletedTaskIds.add(it.id)
            _dirtyTaskIds.remove(it.id)
        }
        _tasks.removeAll { it.isStarred && it.isCompleted && !it.isSchoolTask }
        saveToCache()
        triggerBackgroundSync()
    }

    fun deleteAllStarredTasks() {
        val toDelete = _tasks.filter { it.isStarred && !it.isSchoolTask }
        toDelete.forEach {
            _pendingDeletedTaskIds.add(it.id)
            _dirtyTaskIds.remove(it.id)
        }
        _tasks.removeAll { it.isStarred && !it.isSchoolTask }
        saveToCache()
        triggerBackgroundSync()
    }

    fun unstarAllTasks() {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isStarred) {
                val updated = task.copy(isStarred = false, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllStarredTasksCompleted() {
        val today = getTodayDate().formattedCompletedGerman()
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isStarred && !task.isCompleted) {
                val updated = task.copy(isCompleted = true, completedDate = today, updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    fun markAllStarredTasksUncompleted() {
        val now = getCurrentEpochMillis()
        _tasks.forEachIndexed { index, task ->
            if (task.isStarred && task.isCompleted) {
                val updated = task.copy(isCompleted = false, completedDate = "", updatedAt = now)
                _dirtyTaskIds.add(updated.id)
                _tasks[index] = updated
            }
        }
        saveToCache()
        triggerBackgroundSync()
    }

    // ==========================================
    // FREIGABE & GETEILTE LISTEN
    // ==========================================

    suspend fun getShareInfo(listId: String): Result<SharedTaskListInfo> {
        if (_dirtyListIds.contains(listId) || privateLists.any { it.id == listId && it.updatedAt == 0L }) {
            syncWithServer()
        }
        return BackendApiClient.fetchShareInfo(listId)
    }

    suspend fun updateShareSettings(listId: String, request: UpdateShareSettingsRequest): Result<SharedTaskListInfo> {
        val result = BackendApiClient.updateShareSettings(listId, request)
        if (result.isSuccess) {
            val updated = result.getOrNull()
            if (updated != null) {
                val index = privateLists.indexOfFirst { it.id == listId }
                if (index != -1) {
                    privateLists[index] = privateLists[index].copy(
                        isShared = true,
                        shareToken = updated.shareToken
                    )
                    saveToCache()
                }
            }
        }
        return result
    }

    suspend fun searchUsers(query: String): Result<List<UserSearchResultDto>> {
        return BackendApiClient.searchUsers(query)
    }

    suspend fun getSuggestedUsers(): Result<List<UserSearchResultDto>> {
        return BackendApiClient.getSuggestedUsers()
    }

    suspend fun joinSharedList(tokenOrUrl: String): Result<SharedListJoinResponse> {
        val cleanToken = de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken(tokenOrUrl)
            ?: tokenOrUrl.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("veloschulplaner.de/share/")
                .removePrefix("api.veloschulplaner.de/share/")
                .removePrefix("veloschulplaner://share/")
                .trim('/')
        val result = BackendApiClient.joinSharedList(cleanToken)
        if (result.isSuccess) {
            val response = result.getOrNull()
            if (response != null && response.success && response.list != null) {
                val joined = response.list
                val index = privateLists.indexOfFirst { it.id == joined.id }
                if (index != -1) {
                    privateLists[index] = joined
                } else {
                    privateLists.add(joined)
                }
                for (task in response.tasks) {
                    val tIndex = _tasks.indexOfFirst { it.id == task.id }
                    if (tIndex != -1) {
                        _tasks[tIndex] = task
                    } else {
                        _tasks.add(task)
                    }
                }
                saveToCache()
            }
        }
        return result
    }
}
