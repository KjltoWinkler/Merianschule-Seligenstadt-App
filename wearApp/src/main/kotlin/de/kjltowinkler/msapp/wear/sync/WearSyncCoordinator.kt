package de.kjltowinkler.msapp.wear.sync

import android.content.Context
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.settings.SettingsRepository
import de.kjltowinkler.msapp.data.substitution.SubstitutionRepository
import de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager
import de.kjltowinkler.msapp.data.exam.ExamsRepository
import de.kjltowinkler.msapp.data.task.TasksRepository
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.data.timetable.TimetableSyncManager
import de.kjltowinkler.msapp.util.AppContextProvider
import de.kjltowinkler.msapp.wear.tiles.requestAllTileUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Zentrale Synchronisations-Steuerung für Wear OS.
 *
 * Hält Stundenplan, Vertretungsplan, Aufgaben, Einstellungen und alle Wear-OS-Tiles
 * über WebSocket-Echtzeit-Events sowie gezielte Server-Syncs aktuell.
 */
object WearSyncCoordinator {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val syncMutex = Mutex()
    private var realtimeStarted = false

    @Volatile
    private var lastFullSyncMillis = 0L
    private const val RESUME_SYNC_COOLDOWN_MS = 15_000L

    fun startRealtimeSync(context: Context) {
        val appCtx = context.applicationContext
        AppContextProvider.init(appCtx)
        BackendApiClient.loadSavedSession()
        if (!BackendApiClient.isLoggedIn) return

        TasksRepository.startRealtimeSync()
        ExamsRepository.startRealtimeSync()
        TimetableSyncManager.initializeRealtimeListener()
        SubstitutionSyncManager.initializeRealtimeListener()
        SettingsRepository.startRealtimeSync()
        BackendApiClient.startRealtimeConnection()

        if (realtimeStarted) return
        realtimeStarted = true

        scope.launch {
            TimetableSyncManager.timetableUpdatedEvents.collect {
                requestAllTileUpdates(appCtx)
            }
        }
        scope.launch {
            SubstitutionSyncManager.changeEvents.collect {
                requestAllTileUpdates(appCtx)
            }
        }
    }

    suspend fun syncIfStale(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastFullSyncMillis < RESUME_SYNC_COOLDOWN_MS) return
        syncAll(context, forceRefresh = true)
    }

    suspend fun syncAll(context: Context, forceRefresh: Boolean = true) {
        val appCtx = context.applicationContext
        AppContextProvider.init(appCtx)
        BackendApiClient.loadSavedSession()
        if (!BackendApiClient.isLoggedIn) return

        syncMutex.withLock {
            lastFullSyncMillis = System.currentTimeMillis()
            TimetableRepository.loadFromCache()

            coroutineScope {
                launch {
                    runCatching { SettingsRepository.syncWithServer() }
                }
                launch {
                    runCatching { TasksRepository.reloadAndSync() }
                }
                launch {
                    runCatching { ExamsRepository.reloadAndSync() }
                }
                launch {
                    runCatching { TimetableRepository.loadFromServer() }
                }
                launch {
                    runCatching { SubstitutionRepository.loadSubstitutions(forceRefresh = forceRefresh) }
                }
            }

            runCatching { requestAllTileUpdates(appCtx) }
        }
    }
}
