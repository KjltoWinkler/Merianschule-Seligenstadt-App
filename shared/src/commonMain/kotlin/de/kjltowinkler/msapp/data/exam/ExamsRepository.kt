package de.kjltowinkler.msapp.data.exam

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.getCurrentEpochMillis
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.data.task.parseDateTimeToEpochMillis
import de.kjltowinkler.msapp.data.task.parseIsoDate
import de.kjltowinkler.msapp.util.PlatformNotifier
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
import kotlin.math.roundToInt

object ExamsRepository {
    private const val KEY_CACHED_EXAMS = "cached_exams"
    private const val KEY_PENDING_DEL_EXAMS = "pending_deleted_exams"
    private const val KEY_DIRTY_EXAMS = "dirty_exams"
    private const val KEY_NOTIFIED_REMINDERS = "notified_exam_reminders"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val _exams = mutableStateListOf<ExamItem>()
    val exams: List<ExamItem> get() = _exams

    private val _pendingDeletedExamIds = mutableSetOf<String>()
    private val _dirtyExamIds = mutableSetOf<String>()

    var isSyncing by mutableStateOf(false)
        private set

    var lastSyncError by mutableStateOf<String?>(null)
        private set

    private val _examsChangedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val examsChangedEvents: SharedFlow<Unit> = _examsChangedEvents.asSharedFlow()

    private val repositoryScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var syncJob: Job? = null
    private val syncMutex = Mutex()
    private var hasPendingSync = false

    init {
        loadFromCache()
        if (BackendApiClient.isLoggedIn) {
            triggerBackgroundSync(debounceMs = 0)
            startRealtimeSync()
        }
    }

    private fun saveToCache() {
        runCatching {
            PlatformStorage.setString(KEY_CACHED_EXAMS, json.encodeToString(_exams.toList()))
            PlatformStorage.setString(KEY_PENDING_DEL_EXAMS, json.encodeToString(_pendingDeletedExamIds.toList()))
            PlatformStorage.setString(KEY_DIRTY_EXAMS, json.encodeToString(_dirtyExamIds.toList()))
        }
        _examsChangedEvents.tryEmit(Unit)
    }

    fun loadFromCache(): Boolean {
        return runCatching {
            val delJson = PlatformStorage.getString(KEY_PENDING_DEL_EXAMS)
            if (!delJson.isNullOrBlank()) {
                _pendingDeletedExamIds.clear()
                _pendingDeletedExamIds.addAll(json.decodeFromString<List<String>>(delJson))
            }

            val dirtyJson = PlatformStorage.getString(KEY_DIRTY_EXAMS)
            if (!dirtyJson.isNullOrBlank()) {
                _dirtyExamIds.clear()
                _dirtyExamIds.addAll(json.decodeFromString<List<String>>(dirtyJson))
            }

            val cachedJson = PlatformStorage.getString(KEY_CACHED_EXAMS)
            if (!cachedJson.isNullOrBlank()) {
                val decoded = json.decodeFromString<List<ExamItem>>(cachedJson)
                _exams.clear()
                _exams.addAll(sortExams(decoded))
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    private fun sortExams(items: List<ExamItem>): List<ExamItem> {
        val todayIso = getTodayDate().toIsoString()
        val upcoming = items.filter { it.date.isBlank() || it.date >= todayIso }
            .sortedWith(compareBy<ExamItem> { it.date.ifBlank { "9999-99-99" } }.thenBy { it.time })
        val past = items.filter { it.date.isNotBlank() && it.date < todayIso }
            .sortedWith(compareByDescending<ExamItem> { it.date }.thenByDescending { it.time })
        return upcoming + past
    }

    /**
     * Berechnet die Anzahl Tage bis zur Klausur (0 = heute, 1 = morgen, negativ = vergangen).
     */
    fun daysUntilExam(isoDate: String): Int? {
        val target = parseIsoDate(isoDate) ?: return null
        val today = getTodayDate()
        val targetMillis = parseDateTimeToEpochMillis(target.year, target.monthNumber, target.dayOfMonth, 12, 0)
        val todayMillis = parseDateTimeToEpochMillis(today.year, today.monthNumber, today.dayOfMonth, 12, 0)
        val diffDays = ((targetMillis - todayMillis).toDouble() / 86_400_000.0).roundToInt()
        return diffDays
    }

    fun formatCountdownLabel(isoDate: String): String {
        val days = daysUntilExam(isoDate) ?: return "Kein Datum"
        return when {
            days == 0 -> "Heute"
            days == 1 -> "Morgen"
            days in 2..13 -> "in $days Tagen"
            days >= 14 -> {
                val weeks = days / 7
                if (weeks == 1) "in 1 Woche" else "in $weeks Wochen"
            }
            days == -1 -> "Gestern"
            else -> "Vor ${-days} Tagen"
        }
    }

    fun formatShortDate(isoDate: String): String {
        val parsed = parseIsoDate(isoDate) ?: return isoDate
        return parsed.formattedCompletedGerman()
    }

    fun getUpcomingExams(): List<ExamItem> {
        val todayIso = getTodayDate().toIsoString()
        return _exams.filter {
            (it.date.isBlank() || it.date >= todayIso) &&
                de.kjltowinkler.msapp.data.courses.CourseRepository.isExamRelevant(it)
        }
    }

    fun getPastExams(): List<ExamItem> {
        val todayIso = getTodayDate().toIsoString()
        return _exams.filter {
            it.date.isNotBlank() && it.date < todayIso &&
                de.kjltowinkler.msapp.data.courses.CourseRepository.isExamRelevant(it)
        }
    }

    fun canManageClassExams(): Boolean {
        val role = BackendApiClient.currentUser?.role?.uppercase() ?: "USER"
        return role == "ADMIN" || role == "TEACHER"
    }

    fun addExam(
        subject: String,
        title: String,
        description: String = "",
        date: String,
        time: String = "",
        room: String = "",
        grade: String = "",
        isClassExam: Boolean = false,
        targetClass: String = "",
        reminderDaysBefore: Int = 3
    ): ExamItem {
        val now = getCurrentEpochMillis()
        val id = if (isClassExam) "school_exam_$now" else "exam_$now"
        val user = BackendApiClient.currentUser
        val newExam = ExamItem(
            id = id,
            subject = subject.trim(),
            title = title.trim().ifBlank { subject.trim().ifBlank { "Klausur" } },
            description = description.trim(),
            date = date.trim(),
            time = time.trim(),
            room = room.trim(),
            grade = grade.trim(),
            isClassExam = isClassExam,
            targetClass = if (isClassExam) targetClass.ifBlank { user?.className ?: "09AR" } else "",
            creatorName = if (isClassExam) (user?.fullName ?: "Lehrkraft") else "",
            reminderDaysBefore = reminderDaysBefore,
            updatedAt = now
        )

        if (isClassExam && canManageClassExams()) {
            _exams.add(0, newExam)
            val sorted = sortExams(_exams.toList())
            _exams.clear()
            _exams.addAll(sorted)
            saveToCache()
            repositoryScope.launch {
                BackendApiClient.upsertClassExam(
                    SchoolExamItem(
                        id = newExam.id,
                        subject = newExam.subject,
                        title = newExam.title,
                        description = newExam.description,
                        date = newExam.date,
                        time = newExam.time,
                        room = newExam.room,
                        targetClass = newExam.targetClass,
                        creatorName = newExam.creatorName,
                        updatedAt = now
                    )
                )
                syncWithServer()
            }
        } else {
            _exams.add(0, newExam)
            val sorted = sortExams(_exams.toList())
            _exams.clear()
            _exams.addAll(sorted)
            _dirtyExamIds.add(newExam.id)
            saveToCache()
            triggerBackgroundSync()
        }
        return newExam
    }

    fun updateExam(updated: ExamItem) {
        val now = getCurrentEpochMillis()
        val withTime = updated.copy(updatedAt = now)
        val idx = _exams.indexOfFirst { it.id == updated.id }
        if (idx != -1) {
            _exams[idx] = withTime
            val sorted = sortExams(_exams.toList())
            _exams.clear()
            _exams.addAll(sorted)
        } else {
            _exams.add(withTime)
        }
        _dirtyExamIds.add(withTime.id)
        saveToCache()

        if (withTime.isClassExam && canManageClassExams()) {
            repositoryScope.launch {
                BackendApiClient.upsertClassExam(
                    SchoolExamItem(
                        id = withTime.id,
                        subject = withTime.subject,
                        title = withTime.title,
                        description = withTime.description,
                        date = withTime.date,
                        time = withTime.time,
                        room = withTime.room,
                        targetClass = withTime.targetClass,
                        creatorName = withTime.creatorName,
                        updatedAt = now
                    )
                )
                syncWithServer()
            }
        } else {
            triggerBackgroundSync()
        }
    }

    fun updateGrade(examId: String, grade: String) {
        val existing = _exams.firstOrNull { it.id == examId } ?: return
        val now = getCurrentEpochMillis()
        val updated = existing.copy(grade = grade.trim(), updatedAt = now)
        val idx = _exams.indexOfFirst { it.id == examId }
        if (idx != -1) {
            _exams[idx] = updated
        }
        _dirtyExamIds.add(examId)
        saveToCache()
        triggerBackgroundSync()
    }

    fun toggleStarred(examId: String) {
        val existing = _exams.firstOrNull { it.id == examId } ?: return
        val now = getCurrentEpochMillis()
        val updated = existing.copy(isStarred = !existing.isStarred, updatedAt = now)
        val idx = _exams.indexOfFirst { it.id == examId }
        if (idx != -1) {
            _exams[idx] = updated
        }
        _dirtyExamIds.add(examId)
        saveToCache()
        triggerBackgroundSync()
    }

    fun archiveExam(examId: String, archived: Boolean = true) {
        val existing = _exams.find { it.id == examId } ?: return
        val isAdminExam = existing.isClassExam || existing.id.startsWith("school_exam_")
        if (isAdminExam && archived) {
            val todayIso = getTodayDate().toIsoString()
            val isFinished = existing.grade.isNotBlank() || (existing.date.isNotBlank() && existing.date < todayIso)
            if (!isFinished) return
        }
        if (existing.isArchived == archived) return
        updateExam(existing.copy(isArchived = archived))
    }

    fun deleteExam(examId: String) {
        val existing = _exams.firstOrNull { it.id == examId }
        if (existing?.isClassExam == true || existing?.id?.startsWith("school_exam_") == true) {
            return
        }
        _exams.removeAll { it.id == examId }
        _dirtyExamIds.remove(examId)
        _pendingDeletedExamIds.add(examId)
        saveToCache()
        triggerBackgroundSync()
    }

    private fun triggerBackgroundSync(debounceMs: Long = 350L) {
        if (!BackendApiClient.isLoggedIn) return
        syncJob?.cancel()
        syncJob = repositoryScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            syncWithServer()
        }
    }

    suspend fun reloadAndSync() {
        loadFromCache()
        syncWithServer()
    }

    suspend fun syncWithServer(): Boolean {
        if (!BackendApiClient.isLoggedIn) return false
        return syncMutex.withLock {
            isSyncing = true
            lastSyncError = null
            try {
                val dirtyIdsSnapshot = _dirtyExamIds.toSet()
                val deletedSnapshot = _pendingDeletedExamIds.toList()
                val examsToPush = _exams.filter { it.id in dirtyIdsSnapshot }

                val result = BackendApiClient.syncExams(
                    exams = examsToPush,
                    deletedExamIds = deletedSnapshot
                )

                result.fold(
                    onSuccess = { response ->
                        _dirtyExamIds.removeAll(dirtyIdsSnapshot)
                        _pendingDeletedExamIds.removeAll(deletedSnapshot.toSet())
                        val localDirty = _exams.filter { it.id in _dirtyExamIds }.associateBy { it.id }
                        val merged = response.exams
                            .filter { it.id !in _pendingDeletedExamIds }
                            .map { serverItem -> localDirty[serverItem.id] ?: serverItem }
                        val extraLocal = _exams.filter { local ->
                            local.id in _dirtyExamIds && merged.none { it.id == local.id }
                        }
                        _exams.clear()
                        _exams.addAll(sortExams(merged + extraLocal))
                        saveToCache()
                        checkAndNotifyUpcomingReminders()
                        true
                    },
                    onFailure = { err ->
                        lastSyncError = err.message
                        false
                    }
                )
            } finally {
                isSyncing = false
            }
        }
    }

    fun checkReminders() {
        checkAndNotifyUpcomingReminders()
    }

    private fun checkAndNotifyUpcomingReminders() {
        runCatching {
            val settings = de.kjltowinkler.msapp.data.settings.SettingsRepository.settings
            if (!settings.examReminderEnabled || settings.examReminderDaysBefore <= 0) return

            val todayIso = getTodayDate().toIsoString()
            val notifiedJson = PlatformStorage.getString(KEY_NOTIFIED_REMINDERS)
            val notified = if (!notifiedJson.isNullOrBlank()) {
                json.decodeFromString<List<String>>(notifiedJson).toMutableSet()
            } else {
                mutableSetOf()
            }

            var changed = false
            for (exam in _exams) {
                if (!de.kjltowinkler.msapp.data.courses.CourseRepository.isExamRelevant(exam)) continue
                if (exam.date.isBlank()) continue
                val days = daysUntilExam(exam.date) ?: continue
                if (days in 0..settings.examReminderDaysBefore) {
                    val key = "${exam.id}_$todayIso"
                    if (key !in notified) {
                        val whenText = formatCountdownLabel(exam.date)
                        val subjectPrefix = if (exam.subject.isNotBlank()) "${exam.subject}: " else ""
                        val summary = "$subjectPrefix${exam.title}" +
                            (if (exam.room.isNotBlank()) " • Raum ${exam.room}" else "")
                        val notifTitle = "Klausur-Erinnerung ($whenText)"
                        PlatformNotifier.sendTaskNotification(
                            title = notifTitle,
                            summary = summary,
                            taskId = exam.id
                        )
                        de.kjltowinkler.msapp.data.notifications.NotificationRepository.addNotification(
                            title = notifTitle,
                            message = summary,
                            type = de.kjltowinkler.msapp.data.notifications.NotificationType.EXAM,
                            targetId = exam.id
                        )
                        notified.add(key)
                        changed = true
                    }
                }
            }
            if (changed) {
                PlatformStorage.setString(KEY_NOTIFIED_REMINDERS, json.encodeToString(notified.toList()))
            }
        }
    }

    fun startRealtimeSync() {
        if (!BackendApiClient.isLoggedIn) return
        BackendApiClient.startRealtimeExamUpdates {
            syncWithServer()
        }
    }

    fun stopRealtimeSync() {
        BackendApiClient.stopRealtimeExamUpdates()
    }

    fun clearAndReset() {
        stopRealtimeSync()
        syncJob?.cancel()
        _exams.clear()
        _pendingDeletedExamIds.clear()
        _dirtyExamIds.clear()
        lastSyncError = null
        PlatformStorage.remove(KEY_CACHED_EXAMS)
        PlatformStorage.remove(KEY_PENDING_DEL_EXAMS)
        PlatformStorage.remove(KEY_DIRTY_EXAMS)
        _examsChangedEvents.tryEmit(Unit)
    }
}
