package de.kjltowinkler.msapp.server.repository

import de.kjltowinkler.msapp.data.task.SchoolTaskItem
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.database.currentSchoolId
import java.sql.ResultSet
import java.util.concurrent.ConcurrentHashMap

object SchoolTaskRepository {

    private const val CACHE_TTL_MS = 5 * 60 * 1000L // 5 Minuten TTL zusätzlich zur Event-Invalidierung
    private class CacheEntry(val items: List<SchoolTaskItem>, val loadedAt: Long)

    // Pro-Schule In-Memory-Cache für Schulaufgaben (TTL + Event-Invalidierung bei Upsert/Delete/Pool-Reset)
    private val cacheBySchool = ConcurrentHashMap<String, CacheEntry>()

    internal fun invalidateCacheLocal(schoolId: String? = null) {
        if (schoolId == null) cacheBySchool.clear() else cacheBySchool.remove(schoolId)
    }

    fun invalidateCache(schoolId: String? = null) {
        invalidateCacheLocal(schoolId)
        de.kjltowinkler.msapp.server.service.RedisEventBus.publishCacheInvalidation("school_tasks", schoolId)
    }

    private fun normalizeClassAliases(className: String): Pair<String, String> {
        val queryClass = className.trim().lowercase()
        val altClass = when {
            queryClass.startsWith("0") && queryClass.length > 1 && queryClass[1].isDigit() -> queryClass.substring(1)
            queryClass.isNotEmpty() && queryClass[0].isDigit() -> "0$queryClass"
            else -> queryClass
        }
        return queryClass to altClass
    }

    private fun mapSchoolTask(rs: ResultSet): SchoolTaskItem = SchoolTaskItem(
        id = rs.getString("id"),
        title = rs.getString("title"),
        description = rs.getString("description") ?: "",
        subject = rs.getString("subject") ?: "",
        dueDate = rs.getString("due_date") ?: "",
        dueTime = rs.getString("due_time") ?: "",
        deadlineDate = rs.getString("deadline_date") ?: "",
        createdDate = rs.getString("created_date") ?: "",
        targetClass = rs.getString("target_class") ?: "09AR",
        creatorName = rs.getString("creator_name") ?: "Lehrkraft",
        updatedAt = rs.getLong("updated_at")
    )

    suspend fun getAllSchoolTasks(): List<SchoolTaskItem> {
        val schoolId = currentSchoolId()
        val now = System.currentTimeMillis()
        cacheBySchool[schoolId]?.takeIf { now - it.loadedAt < CACHE_TTL_MS }?.let { return it.items }

        val loaded = DatabaseFactory.read(schoolId) { conn ->
            val sql = "SELECT * FROM school_tasks ORDER BY updated_at DESC;"
            conn.prepareStatement(sql).use { stmt ->
                stmt.executeQuery().use { rs ->
                    val list = mutableListOf<SchoolTaskItem>()
                    while (rs.next()) {
                        list.add(mapSchoolTask(rs))
                    }
                    list
                }
            }
        }
        cacheBySchool[schoolId] = CacheEntry(loaded, now)
        return loaded
    }

    suspend fun getSchoolTasksForClass(className: String): List<SchoolTaskItem> {
        val (queryClass, altClass) = normalizeClassAliases(className)
        return getAllSchoolTasks().filter { task ->
            val target = task.targetClass.trim().lowercase()
            target == "all" || target == "alle" || target == queryClass || target == altClass
        }
    }

    suspend fun upsertSchoolTask(task: SchoolTaskItem): SchoolTaskItem {
        val schoolId = currentSchoolId()
        val saved = DatabaseFactory.write(schoolId) { conn ->
        val now = if (task.updatedAt > 0L) task.updatedAt else System.currentTimeMillis()
        val taskId = task.id.ifBlank { "school_task_${System.currentTimeMillis()}" }
        val resolvedSubject = TimetableRepository.resolveSubjectName(task.subject)
        val targetClass = task.targetClass.trim().uppercase().ifBlank { "09AR" }
        val creatorName = task.creatorName.trim().ifBlank { "Lehrkraft" }

        val sql = """
            INSERT INTO school_tasks (
                id, title, description, subject, due_date, due_time,
                deadline_date, created_date, target_class, creator_name, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (school_id, id) DO UPDATE SET
                title = excluded.title,
                description = excluded.description,
                subject = excluded.subject,
                due_date = excluded.due_date,
                due_time = excluded.due_time,
                deadline_date = excluded.deadline_date,
                created_date = excluded.created_date,
                target_class = excluded.target_class,
                creator_name = excluded.creator_name,
                updated_at = excluded.updated_at;
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, taskId)
            stmt.setString(2, task.title.trim())
            stmt.setString(3, task.description.trim())
            stmt.setString(4, resolvedSubject)
            stmt.setString(5, task.dueDate.trim())
            stmt.setString(6, task.dueTime.trim())
            stmt.setString(7, task.deadlineDate.trim())
            stmt.setString(8, task.createdDate.trim().ifBlank {
                java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
            })
            stmt.setString(9, targetClass)
            stmt.setString(10, creatorName)
            stmt.setLong(11, now)
            stmt.executeUpdate()
        }

        // Auch alle bestehenden Schüler-Task-Einträge für diese Schulaufgabe aktualisieren (Titel, Beschreibung, Fach, Frist)
        val updateExistingTasksSql = """
            UPDATE tasks SET 
                title = ?, 
                description = ?, 
                subject = ?, 
                due_date = ?, 
                due_time = ?, 
                deadline_date = ?, 
                updated_at = ?
            WHERE id = ? AND is_school_task = TRUE;
        """.trimIndent()
        conn.prepareStatement(updateExistingTasksSql).use { stmt ->
            stmt.setString(1, task.title.trim())
            stmt.setString(2, task.description.trim())
            stmt.setString(3, resolvedSubject)
            stmt.setString(4, task.dueDate.trim())
            stmt.setString(5, task.dueTime.trim())
            stmt.setString(6, task.deadlineDate.trim())
            stmt.setLong(7, now)
            stmt.setString(8, taskId)
            stmt.executeUpdate()
        }

        task.copy(
            id = taskId,
            subject = resolvedSubject,
            targetClass = targetClass,
            creatorName = creatorName,
            updatedAt = now
        )
        }
        invalidateCache(schoolId)
        return saved
    }

    suspend fun deleteSchoolTask(id: String): Boolean {
        val schoolId = currentSchoolId()
        val deleted = DatabaseFactory.write(schoolId) { conn ->
            val sql = "DELETE FROM school_tasks WHERE id = ?;"
            val removed = conn.prepareStatement(sql).use { stmt ->
                stmt.setString(1, id)
                stmt.executeUpdate() > 0
            }
            if (removed) {
                conn.prepareStatement("DELETE FROM tasks WHERE id = ? AND is_school_task = TRUE;").use { stmt ->
                    stmt.setString(1, id)
                    stmt.executeUpdate()
                }
            }
            removed
        }
        if (deleted) invalidateCache(schoolId)
        return deleted
    }

    suspend fun getCount(): Int = DatabaseFactory.read { conn ->
        val sql = "SELECT COUNT(*) FROM school_tasks;"
        conn.createStatement().use { stmt ->
            stmt.executeQuery(sql).use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }
}
