package de.kjltowinkler.msapp.server.repository

import de.kjltowinkler.msapp.data.courses.CourseScheduleSlot
import de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem
import de.kjltowinkler.msapp.data.courses.UserCourse
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.sql.ResultSet

object CourseServerRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private fun decodeStrings(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeSchedules(raw: String?): List<CourseScheduleSlot> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<CourseScheduleSlot>>(raw) }.getOrDefault(emptyList())
    }

    private fun mapResultSet(rs: ResultSet): UserCourse = UserCourse(
        id = rs.getString("id"),
        subject = rs.getString("subject"),
        teacher = rs.getString("teacher"),
        name = rs.getString("name"),
        room = rs.getString("room"),
        isCustom = rs.getInt("is_custom") == 1,
        targetClasses = decodeStrings(runCatching { rs.getString("target_classes_json") }.getOrNull()),
        category = runCatching { rs.getString("category") }.getOrNull().orEmpty(),
        weekParity = runCatching { rs.getString("week_parity") }.getOrNull().orEmpty().ifBlank { "ALL" },
        groupLabel = runCatching { rs.getString("group_label") }.getOrNull().orEmpty(),
        schedules = decodeSchedules(runCatching { rs.getString("schedules_json") }.getOrNull()),
        catalogCourseId = runCatching { rs.getString("catalog_course_id") }.getOrNull().orEmpty()
    )

    private fun mapCatalogResultSet(rs: ResultSet): SchoolCourseCatalogItem = SchoolCourseCatalogItem(
        id = rs.getString("id"),
        subject = rs.getString("subject"),
        name = rs.getString("name"),
        category = rs.getString("category"),
        teacher = rs.getString("teacher"),
        room = rs.getString("room"),
        targetClasses = decodeStrings(rs.getString("target_classes_json")),
        weekParity = rs.getString("week_parity").ifBlank { "ALL" },
        groupLabel = rs.getString("group_label"),
        schedules = decodeSchedules(rs.getString("schedules_json")),
        description = rs.getString("description"),
        updatedAt = rs.getLong("updated_at")
    )

    suspend fun getUserCourses(userId: String): List<UserCourse> = DatabaseFactory.query { conn ->
        val sql = "SELECT * FROM user_courses WHERE user_id = ? ORDER BY subject ASC;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, userId)
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<UserCourse>()
                while (rs.next()) {
                    list.add(mapResultSet(rs))
                }
                list
            }
        }
    }

    suspend fun saveUserCourses(userId: String, courses: List<UserCourse>): Boolean = DatabaseFactory.query { conn ->
        conn.autoCommit = false
        try {
            // 1. Vorhandene Kurse des Nutzers löschen
            conn.prepareStatement("DELETE FROM user_courses WHERE user_id = ?;").use { stmt ->
                stmt.setString(1, userId)
                stmt.executeUpdate()
            }

            // 2. Neue Kurse einfügen
            val sql = """
                INSERT INTO user_courses (
                    id, user_id, subject, teacher, name, room, is_custom,
                    target_classes_json, category, week_parity, group_label, schedules_json, catalog_course_id,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent()

            val now = System.currentTimeMillis()
            conn.prepareStatement(sql).use { stmt ->
                for (c in courses) {
                    stmt.setString(1, c.id)
                    stmt.setString(2, userId)
                    stmt.setString(3, c.subject)
                    stmt.setString(4, c.teacher)
                    stmt.setString(5, c.name)
                    stmt.setString(6, c.room)
                    stmt.setInt(7, if (c.isCustom) 1 else 0)
                    stmt.setString(8, json.encodeToString(c.targetClasses))
                    stmt.setString(9, c.category)
                    stmt.setString(10, c.weekParity.ifBlank { "ALL" })
                    stmt.setString(11, c.groupLabel)
                    stmt.setString(12, json.encodeToString(c.schedules))
                    stmt.setString(13, c.catalogCourseId)
                    stmt.setLong(14, now)
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }

            conn.commit()
            true
        } catch (e: Exception) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }
    }

    // ==========================================
    // ADMIN-KURSKATALOG (school_courses)
    // ==========================================

    suspend fun getAllCatalogCourses(): List<SchoolCourseCatalogItem> = DatabaseFactory.query { conn ->
        val sql = "SELECT * FROM school_courses ORDER BY category ASC, subject ASC, name ASC;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<SchoolCourseCatalogItem>()
                while (rs.next()) {
                    list.add(mapCatalogResultSet(rs))
                }
                list
            }
        }
    }

    suspend fun getCatalogCoursesForClass(userClass: String): List<SchoolCourseCatalogItem> {
        val all = getAllCatalogCourses()
        if (userClass.isBlank()) return all
        val normUser = userClass.trim().uppercase().replace("^0+".toRegex(), "")
        return all.filter { item ->
            if (item.targetClasses.isEmpty()) true
            else item.targetClasses.any { tc ->
                val normTc = tc.trim().uppercase().replace("^0+".toRegex(), "")
                normTc == normUser || normTc.contains(normUser) || normUser.contains(normTc)
            }
        }
    }

    suspend fun upsertCatalogCourse(item: SchoolCourseCatalogItem): SchoolCourseCatalogItem = DatabaseFactory.query { conn ->
        val now = System.currentTimeMillis()
        val finalId = item.id.ifBlank { "cat_${now}_${(1000..9999).random()}" }
        val saved = item.copy(id = finalId, updatedAt = now)
        val sql = """
            INSERT INTO school_courses (
                id, subject, name, category, teacher, room,
                target_classes_json, week_parity, group_label, schedules_json, description, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                subject = excluded.subject,
                name = excluded.name,
                category = excluded.category,
                teacher = excluded.teacher,
                room = excluded.room,
                target_classes_json = excluded.target_classes_json,
                week_parity = excluded.week_parity,
                group_label = excluded.group_label,
                schedules_json = excluded.schedules_json,
                description = excluded.description,
                updated_at = excluded.updated_at;
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, saved.id)
            stmt.setString(2, saved.subject.trim())
            stmt.setString(3, saved.name.trim())
            stmt.setString(4, saved.category.trim().ifBlank { "WPU" })
            stmt.setString(5, saved.teacher.trim())
            stmt.setString(6, saved.room.trim())
            stmt.setString(7, json.encodeToString(saved.targetClasses))
            stmt.setString(8, saved.weekParity.trim().ifBlank { "ALL" })
            stmt.setString(9, saved.groupLabel.trim())
            stmt.setString(10, json.encodeToString(saved.schedules))
            stmt.setString(11, saved.description.trim())
            stmt.setLong(12, saved.updatedAt)
            stmt.executeUpdate()
        }
        saved
    }

    suspend fun deleteCatalogCourse(courseId: String): Boolean = DatabaseFactory.query { conn ->
        conn.prepareStatement("DELETE FROM school_courses WHERE id = ?;").use { stmt ->
            stmt.setString(1, courseId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun assignCatalogCoursesToUser(userId: String, courseIds: List<String>): List<UserCourse> {
        val allCatalog = getAllCatalogCourses().associateBy { it.id }
        val existingCustom = getUserCourses(userId).filter { it.isCustom }
        val selected = courseIds.mapNotNull { allCatalog[it]?.toUserCourse() }
        val combined = (selected + existingCustom).distinctBy { it.id }
        saveUserCourses(userId, combined)
        return combined
    }
}
