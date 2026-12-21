package de.kjltowinkler.msapp

import de.kjltowinkler.msapp.data.news.NewsItem
import de.kjltowinkler.msapp.data.news.NewsRepository
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.substitution.SubstitutionRepository
import de.kjltowinkler.msapp.data.task.TaskItem
import de.kjltowinkler.msapp.data.task.TasksRepository
import de.kjltowinkler.msapp.data.task.getCurrentEpochMillis
import de.kjltowinkler.msapp.data.timetable.TeacherInfo
import de.kjltowinkler.msapp.data.timetable.TimetableDay
import de.kjltowinkler.msapp.data.timetable.TimetableLesson
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Swift-freundliche Brücke zu den gemeinsamen KMP-Repositories (`:shared`).
 * Alle Callbacks werden auf dem Main-Thread ausgeführt, sodass SwiftUI-State
 * direkt aktualisiert werden kann.
 */
object IosDataBridge {
    private val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // MARK: - Vertretungsplan

    fun getInitialSubstitutions(): List<SubstitutionEntry> =
        SubstitutionRepository.getInitialOrCachedEntries()

    fun loadSubstitutions(
        forceRefresh: Boolean,
        onResult: (List<SubstitutionEntry>) -> Unit,
        onError: (String) -> Unit
    ) {
        mainScope.launch {
            try {
                val entries = SubstitutionRepository.loadSubstitutions(forceRefresh = forceRefresh)
                onResult(entries)
            } catch (t: Throwable) {
                onError(t.message ?: "Fehler beim Laden des Vertretungsplans")
            }
        }
    }

    // MARK: - Stundenplan

    fun getInitialDay(): TimetableDay = getInitialTimetableDay()

    fun getAllDays(): List<TimetableDay> = TimetableDay.entries

    fun getEffectiveUserClass(): String = TimetableRepository.getEffectiveUserClass()

    fun getLessonsForDay(day: TimetableDay): List<TimetableLesson> {
        TimetableRepository.loadFromCache()
        return TimetableRepository.getLessonsForDay(day)
    }

    fun getTeacherInfo(code: String): TeacherInfo = TimetableRepository.getTeacherInfo(code)

    fun refreshTimetable(
        className: String,
        onResult: (Boolean) -> Unit
    ) {
        mainScope.launch {
            try {
                val ok = TimetableRepository.loadFromServer(className)
                onResult(ok)
            } catch (_: Throwable) {
                onResult(false)
            }
        }
    }

    // MARK: - Aufgaben

    fun getTasks(): List<TaskItem> = TasksRepository.tasks.toList()

    fun addTask(title: String, subject: String, description: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val now = getCurrentEpochMillis()
        TasksRepository.addTask(
            TaskItem(
                id = "ios_task_$now",
                title = trimmed,
                description = description.trim(),
                subject = subject.trim(),
                isCompleted = false,
                isStarred = false,
                listId = "my_tasks",
                updatedAt = now
            )
        )
    }

    fun toggleTaskCompleted(taskId: String) {
        TasksRepository.toggleCompleted(taskId)
    }

    fun toggleTaskStarred(taskId: String) {
        TasksRepository.toggleStarred(taskId)
    }

    fun deleteTask(taskId: String) {
        TasksRepository.deleteTask(taskId)
    }

    fun syncTasks(onResult: (List<TaskItem>) -> Unit) {
        mainScope.launch {
            try {
                TasksRepository.reloadAndSync()
            } catch (_: Throwable) {
                // Offline fallback: return local cached list
            }
            onResult(TasksRepository.tasks.toList())
        }
    }

    // MARK: - Aktuelles / News

    fun loadNews(
        forceRefresh: Boolean,
        onResult: (List<NewsItem>) -> Unit
    ) {
        NewsRepository.loadNews(forceRefresh = forceRefresh)
        mainScope.launch {
            NewsRepository.newsFlow.collectLatest { items ->
                if (items.isNotEmpty()) {
                    onResult(items)
                }
            }
        }
    }

    fun getCurrentNews(): List<NewsItem> = NewsRepository.newsFlow.value
}
