package de.kjltowinkler.msapp.server.repository

import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.exam.SchoolExamItem
import de.kjltowinkler.msapp.data.exam.SyncExamsResponse
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.security.DataEncryptionService
import java.sql.ResultSet

object ExamServerRepository {

    private fun mapExam(rs: ResultSet): ExamItem = ExamItem(
        id = rs.getString("id"),
        subject = DataEncryptionService.decrypt(rs.getString("subject") ?: ""),
        title = DataEncryptionService.decrypt(rs.getString("title")),
        description = DataEncryptionService.decrypt(rs.getString("description") ?: ""),
        date = rs.getString("date") ?: "",
        time = rs.getString("time") ?: "",
        room = DataEncryptionService.decrypt(rs.getString("room") ?: ""),
        grade = DataEncryptionService.decrypt(rs.getString("grade") ?: ""),
        isClassExam = rs.getInt("is_class_exam") == 1,
        targetClass = rs.getString("target_class") ?: "",
        creatorName = rs.getString("creator_name") ?: "",
        reminderDaysBefore = rs.getInt("reminder_days_before"),
        isStarred = rs.getInt("is_starred") == 1,
        isArchived = runCatching { rs.getInt("is_archived") == 1 }.getOrDefault(false),
        updatedAt = rs.getLong("updated_at")
    )

    private fun mapSchoolExam(rs: ResultSet): SchoolExamItem = SchoolExamItem(
        id = rs.getString("id"),
        subject = rs.getString("subject") ?: "",
        title = rs.getString("title"),
        description = rs.getString("description") ?: "",
        date = rs.getString("date") ?: "",
        time = rs.getString("time") ?: "",
        room = rs.getString("room") ?: "",
        targetClass = rs.getString("target_class") ?: "09AR",
        targetCourseId = runCatching { rs.getString("target_course_id") }.getOrNull().orEmpty(),
        targetCourseName = runCatching { rs.getString("target_course_name") }.getOrNull().orEmpty(),
        creatorName = rs.getString("creator_name") ?: "Lehrkraft",
        updatedAt = rs.getLong("updated_at")
    )

    private suspend fun getUserClass(userId: String): String = DatabaseFactory.query { conn ->
        conn.prepareStatement("SELECT class_name FROM users WHERE id = ?").use { stmt ->
            stmt.setString(1, userId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.getString("class_name") ?: "09AR" else "09AR"
            }
        }
    }

    suspend fun getSchoolExamsForClass(className: String): List<SchoolExamItem> = DatabaseFactory.query { conn ->
        val trimmed = className.trim()
        val queryClass = trimmed.lowercase()
        val altClass = when {
            queryClass.startsWith("0") && queryClass.length > 1 && queryClass[1].isDigit() -> queryClass.substring(1)
            queryClass.isNotEmpty() && queryClass[0].isDigit() -> "0$queryClass"
            else -> queryClass
        }

        val sql = """
            SELECT * FROM school_exams
            WHERE lower(target_class) = 'all'
               OR lower(target_class) = 'alle'
               OR lower(target_class) = ?
               OR lower(target_class) = ?
            ORDER BY date ASC, updated_at DESC;
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, queryClass)
            stmt.setString(2, altClass)
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<SchoolExamItem>()
                while (rs.next()) {
                    list.add(mapSchoolExam(rs))
                }
                list
            }
        }
    }

    suspend fun getAllSchoolExams(): List<SchoolExamItem> = DatabaseFactory.query { conn ->
        conn.prepareStatement("SELECT * FROM school_exams ORDER BY date ASC, updated_at DESC;").use { stmt ->
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<SchoolExamItem>()
                while (rs.next()) {
                    list.add(mapSchoolExam(rs))
                }
                list
            }
        }
    }

    suspend fun upsertSchoolExam(exam: SchoolExamItem): SchoolExamItem = DatabaseFactory.query { conn ->
        val now = if (exam.updatedAt > 0L) exam.updatedAt else System.currentTimeMillis()
        val examId = exam.id.ifBlank { "school_exam_${System.currentTimeMillis()}" }
        val resolvedSubject = TimetableRepository.resolveSubjectName(exam.subject)
        val targetClass = exam.targetClass.trim().uppercase().ifBlank { "09AR" }
        val creatorName = exam.creatorName.trim().ifBlank { "Lehrkraft" }

        val sql = """
            INSERT INTO school_exams (
                id, subject, title, description, date, time, room, target_class, target_course_id, target_course_name, creator_name, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                subject = excluded.subject,
                title = excluded.title,
                description = excluded.description,
                date = excluded.date,
                time = excluded.time,
                room = excluded.room,
                target_class = excluded.target_class,
                target_course_id = excluded.target_course_id,
                target_course_name = excluded.target_course_name,
                creator_name = excluded.creator_name,
                updated_at = excluded.updated_at;
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, examId)
            stmt.setString(2, resolvedSubject)
            stmt.setString(3, exam.title.trim())
            stmt.setString(4, exam.description.trim())
            stmt.setString(5, exam.date.trim())
            stmt.setString(6, exam.time.trim())
            stmt.setString(7, exam.room.trim())
            stmt.setString(8, targetClass)
            stmt.setString(9, exam.targetCourseId.trim())
            stmt.setString(10, exam.targetCourseName.trim())
            stmt.setString(11, creatorName)
            stmt.setLong(12, now)
            stmt.executeUpdate()
        }

        // Bestehende Schüler-Kopien dieser Klassenarbeit aktualisieren (Note & Erinnerung bleiben erhalten)
        val updateExistingSql = """
            UPDATE exams SET
                subject = ?,
                title = ?,
                description = ?,
                date = ?,
                time = ?,
                room = ?,
                target_class = ?,
                creator_name = ?,
                updated_at = ?
            WHERE id = ? AND is_class_exam = 1;
        """.trimIndent()

        conn.prepareStatement(updateExistingSql).use { stmt ->
            stmt.setString(1, DataEncryptionService.encrypt(resolvedSubject))
            stmt.setString(2, DataEncryptionService.encrypt(exam.title.trim()))
            stmt.setString(3, DataEncryptionService.encrypt(exam.description.trim()))
            stmt.setString(4, exam.date.trim())
            stmt.setString(5, exam.time.trim())
            stmt.setString(6, DataEncryptionService.encrypt(exam.room.trim()))
            stmt.setString(7, targetClass)
            stmt.setString(8, creatorName)
            stmt.setLong(9, now)
            stmt.setString(10, examId)
            stmt.executeUpdate()
        }

        exam.copy(
            id = examId,
            subject = resolvedSubject,
            targetClass = targetClass,
            creatorName = creatorName,
            updatedAt = now
        )
    }

    suspend fun deleteSchoolExam(examId: String): Boolean = DatabaseFactory.query { conn ->
        conn.prepareStatement("DELETE FROM exams WHERE id = ? AND is_class_exam = 1;").use { stmt ->
            stmt.setString(1, examId)
            stmt.executeUpdate()
        }
        conn.prepareStatement("DELETE FROM school_exams WHERE id = ?;").use { stmt ->
            stmt.setString(1, examId)
            stmt.executeUpdate() > 0
        }
    }

    private suspend fun ensureSchoolExamsMaterialized(userId: String) {
        val userClass = getUserClass(userId)
        val schoolExams = getSchoolExamsForClass(userClass)
        if (schoolExams.isEmpty()) return

        DatabaseFactory.query { conn ->
            val insertSql = """
                INSERT OR IGNORE INTO exams (
                    id, user_id, subject, title, description, date, time, room,
                    grade, is_class_exam, target_class, creator_name, reminder_days_before, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, '', 1, ?, ?, 3, ?);
            """.trimIndent()

            conn.prepareStatement(insertSql).use { stmt ->
                for (se in schoolExams) {
                    stmt.setString(1, se.id)
                    stmt.setString(2, userId)
                    stmt.setString(3, DataEncryptionService.encrypt(se.subject))
                    stmt.setString(4, DataEncryptionService.encrypt(se.title))
                    stmt.setString(5, DataEncryptionService.encrypt(se.description))
                    stmt.setString(6, se.date)
                    stmt.setString(7, se.time)
                    stmt.setString(8, DataEncryptionService.encrypt(se.room))
                    stmt.setString(9, se.targetClass)
                    stmt.setString(10, se.creatorName)
                    stmt.setLong(11, se.updatedAt)
                    stmt.executeUpdate()
                }
            }
        }
    }

    suspend fun getExams(userId: String): List<ExamItem> {
        ensureSchoolExamsMaterialized(userId)
        return DatabaseFactory.query { conn ->
            conn.prepareStatement("SELECT * FROM exams WHERE user_id = ? ORDER BY date ASC, updated_at DESC;").use { stmt ->
                stmt.setString(1, userId)
                stmt.executeQuery().use { rs ->
                    val list = mutableListOf<ExamItem>()
                    while (rs.next()) {
                        list.add(mapExam(rs))
                    }
                    list
                }
            }
        }
    }

    suspend fun upsertExam(userId: String, exam: ExamItem): ExamItem = DatabaseFactory.query { conn ->
        val now = if (exam.updatedAt > 0L) exam.updatedAt else System.currentTimeMillis()
        val resolvedSubject = TimetableRepository.resolveSubjectName(exam.subject)

        val sql = """
            INSERT INTO exams (
                id, user_id, subject, title, description, date, time, room,
                grade, is_class_exam, target_class, creator_name, reminder_days_before, is_starred, is_archived, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id, user_id) DO UPDATE SET
                subject = excluded.subject,
                title = excluded.title,
                description = excluded.description,
                date = excluded.date,
                time = excluded.time,
                room = excluded.room,
                grade = excluded.grade,
                is_class_exam = excluded.is_class_exam,
                target_class = excluded.target_class,
                creator_name = excluded.creator_name,
                reminder_days_before = excluded.reminder_days_before,
                is_starred = excluded.is_starred,
                is_archived = excluded.is_archived,
                updated_at = excluded.updated_at;
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, exam.id)
            stmt.setString(2, userId)
            stmt.setString(3, DataEncryptionService.encrypt(resolvedSubject))
            stmt.setString(4, DataEncryptionService.encrypt(exam.title))
            stmt.setString(5, DataEncryptionService.encrypt(exam.description))
            stmt.setString(6, exam.date)
            stmt.setString(7, exam.time)
            stmt.setString(8, DataEncryptionService.encrypt(exam.room))
            stmt.setString(9, DataEncryptionService.encrypt(exam.grade))
            stmt.setInt(10, if (exam.isClassExam) 1 else 0)
            stmt.setString(11, exam.targetClass)
            stmt.setString(12, exam.creatorName)
            stmt.setInt(13, exam.reminderDaysBefore)
            stmt.setInt(14, if (exam.isStarred) 1 else 0)
            stmt.setInt(15, if (exam.isArchived) 1 else 0)
            stmt.setLong(16, now)
            stmt.executeUpdate()
        }

        exam.copy(subject = resolvedSubject, updatedAt = now)
    }

    suspend fun deleteExam(userId: String, examId: String): Boolean = DatabaseFactory.query { conn ->
        conn.prepareStatement("DELETE FROM exams WHERE id = ? AND user_id = ?;").use { stmt ->
            stmt.setString(1, examId)
            stmt.setString(2, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun syncExams(
        userId: String,
        clientExams: List<ExamItem>,
        deletedExamIds: List<String>
    ): SyncExamsResponse {
        val now = System.currentTimeMillis()
        ensureSchoolExamsMaterialized(userId)

        DatabaseFactory.query { conn ->
            conn.autoCommit = false
            try {
                if (deletedExamIds.isNotEmpty()) {
                    conn.prepareStatement("DELETE FROM exams WHERE id = ? AND user_id = ?;").use { stmt ->
                        for (delId in deletedExamIds) {
                            stmt.setString(1, delId)
                            stmt.setString(2, userId)
                            stmt.executeUpdate()
                        }
                    }
                }

                // Aktuelle Server-Einträge laden für Last-Write-Wins Merge
                val existingMap = mutableMapOf<String, Long>()
                conn.prepareStatement("SELECT id, updated_at FROM exams WHERE user_id = ?;").use { stmt ->
                    stmt.setString(1, userId)
                    stmt.executeQuery().use { rs ->
                        while (rs.next()) {
                            existingMap[rs.getString("id")] = rs.getLong("updated_at")
                        }
                    }
                }

                val upsertSql = """
                    INSERT INTO exams (
                        id, user_id, subject, title, description, date, time, room,
                        grade, is_class_exam, target_class, creator_name, reminder_days_before, is_starred, is_archived, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(id, user_id) DO UPDATE SET
                        subject = excluded.subject,
                        title = excluded.title,
                        description = excluded.description,
                        date = excluded.date,
                        time = excluded.time,
                        room = excluded.room,
                        grade = excluded.grade,
                        is_class_exam = excluded.is_class_exam,
                        target_class = excluded.target_class,
                        creator_name = excluded.creator_name,
                        reminder_days_before = excluded.reminder_days_before,
                        is_starred = excluded.is_starred,
                        is_archived = excluded.is_archived,
                        updated_at = excluded.updated_at;
                """.trimIndent()

                conn.prepareStatement(upsertSql).use { stmt ->
                    for (exam in clientExams) {
                        if (deletedExamIds.contains(exam.id)) continue
                        val serverUpdatedAt = existingMap[exam.id] ?: -1L
                        val clientUpdatedAt = if (exam.updatedAt > 0L) exam.updatedAt else now
                        if (clientUpdatedAt >= serverUpdatedAt) {
                            val resolvedSubject = TimetableRepository.resolveSubjectName(exam.subject)
                            stmt.setString(1, exam.id)
                            stmt.setString(2, userId)
                            stmt.setString(3, DataEncryptionService.encrypt(resolvedSubject))
                            stmt.setString(4, DataEncryptionService.encrypt(exam.title))
                            stmt.setString(5, DataEncryptionService.encrypt(exam.description))
                            stmt.setString(6, exam.date)
                            stmt.setString(7, exam.time)
                            stmt.setString(8, DataEncryptionService.encrypt(exam.room))
                            stmt.setString(9, DataEncryptionService.encrypt(exam.grade))
                            stmt.setInt(10, if (exam.isClassExam) 1 else 0)
                            stmt.setString(11, exam.targetClass)
                            stmt.setString(12, exam.creatorName)
                            stmt.setInt(13, exam.reminderDaysBefore)
                            stmt.setInt(14, if (exam.isStarred) 1 else 0)
                            stmt.setInt(15, if (exam.isArchived) 1 else 0)
                            stmt.setLong(16, clientUpdatedAt)
                            stmt.executeUpdate()
                        }
                    }
                }

                conn.commit()
            } catch (e: Exception) {
                conn.rollback()
                throw e
            } finally {
                conn.autoCommit = true
            }
        }

        val merged = getExams(userId)
        return SyncExamsResponse(exams = merged, serverTime = now)
    }
}
