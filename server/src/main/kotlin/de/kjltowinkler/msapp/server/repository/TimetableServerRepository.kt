package de.kjltowinkler.msapp.server.repository

import de.kjltowinkler.msapp.data.sync.ClassTimetableDto
import de.kjltowinkler.msapp.data.sync.ClassTimetableSummary
import de.kjltowinkler.msapp.data.timetable.TeacherInfo
import de.kjltowinkler.msapp.data.timetable.TimetableDay
import de.kjltowinkler.msapp.data.timetable.TimetableLesson
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.currentSchoolId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.sql.ResultSet

object TimetableServerRepository {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun getJsonFile(className: String, schoolId: String): File {
        SchoolManager.ensureSchoolDirectories(schoolId)
        return File(SchoolManager.getPaths(schoolId).dataDir, "timetable_${className.lowercase().replace(" ", "_")}.json")
    }

    suspend fun initDefaultsIfEmpty() {
        val count = getCount()
        if (count == 0) {
            // Seed Monday timetable for class 09AR from TimetableRepository
            val daysMap = mutableMapOf<String, List<TimetableLesson>>()
            TimetableDay.entries.forEach { day ->
                daysMap[day.id] = TimetableRepository.getDefaultLessonsForDay(day)
            }
            saveClassTimetable("09AR", daysMap, validFor = "Schuljahr 2026/2027")
        }
    }

    suspend fun getClassTimetable(className: String): ClassTimetableDto = DatabaseFactory.query { conn ->
        val trimmed = className.trim()
        val queryClass = trimmed.lowercase()

        // Generate possible aliases (e.g., "09ar" <-> "9ar")
        val altClass = when {
            queryClass.startsWith("0") && queryClass.length > 1 && queryClass[1].isDigit() -> queryClass.substring(1)
            queryClass.isNotEmpty() && queryClass[0].isDigit() -> "0$queryClass"
            else -> queryClass
        }

        fun fetchForClass(targetClass: String): ClassTimetableDto? {
            val sql = "SELECT day_id, lessons_json, valid_for, updated_at FROM timetables WHERE lower(class_name) = ?;"
            conn.prepareStatement(sql).use { stmt ->
                stmt.setString(1, targetClass.lowercase())
                stmt.executeQuery().use { rs ->
                    val days = mutableMapOf<String, List<TimetableLesson>>()
                    var lastUpdated = 0L
                    var validFor = ""
                    var foundAny = false
                    while (rs.next()) {
                        foundAny = true
                        val dayId = rs.getString("day_id")
                        val raw = rs.getString("lessons_json")
                        val vFor = rs.getString("valid_for") ?: ""
                        if (vFor.isNotBlank()) validFor = vFor
                        val updated = rs.getLong("updated_at")
                        if (updated > lastUpdated) lastUpdated = updated
                        try {
                            val parsed = json.decodeFromString<List<TimetableLesson>>(raw)
                            days[dayId] = parsed.map { it.copy(subject = TimetableRepository.resolveSubjectName(it.subject)) }
                        } catch (e: Exception) {
                            days[dayId] = emptyList()
                        }
                    }
                    if (foundAny && days.isNotEmpty()) {
                        return ClassTimetableDto(
                            className = targetClass.uppercase(),
                            days = days,
                            lastUpdated = lastUpdated,
                            validFor = validFor
                        )
                    }
                }
            }
            return null
        }

        // 1. Try exact requested class
        var result = fetchForClass(queryClass)

        // 2. Try alias (with/without leading zero)
        if (result == null && altClass != queryClass) {
            result = fetchForClass(altClass)
        }

        // 3. Fallback: If still nothing found (e.g. "Schulleitung", "Lehrer", or non-existent class),
        // return the most recently updated class timetable in the database
        if (result == null) {
            val fallbackSql = "SELECT class_name FROM timetables ORDER BY updated_at DESC LIMIT 1;"
            conn.createStatement().use { stmt ->
                stmt.executeQuery(fallbackSql).use { rs ->
                    if (rs.next()) {
                        val availableClass = rs.getString("class_name")
                        if (!availableClass.isNullOrBlank()) {
                            result = fetchForClass(availableClass)
                        }
                    }
                }
            }
        }

        result ?: ClassTimetableDto(
            className = className,
            days = emptyMap(),
            lastUpdated = 0L,
            validFor = ""
        )
    }

    suspend fun saveClassTimetable(
        className: String, 
        days: Map<String, List<TimetableLesson>>,
        validFor: String = "",
        rawJsonContent: String? = null
    ): Int {
        val schoolId = currentSchoolId()
        return DatabaseFactory.query(schoolId) { conn ->
        val now = System.currentTimeMillis()
        val normalizedClass = className.trim().uppercase()

        conn.autoCommit = false
        var count = 0
        try {
            conn.prepareStatement("DELETE FROM timetables WHERE class_name = ?;").use { stmt ->
                stmt.setString(1, normalizedClass)
                stmt.executeUpdate()
            }

            val sql = "INSERT INTO timetables (class_name, day_id, lessons_json, valid_for, updated_at) VALUES (?, ?, ?, ?, ?);"
            conn.prepareStatement(sql).use { stmt ->
                for ((dayId, lessons) in days) {
                    val normalizedLessons = lessons.map { it.copy(subject = TimetableRepository.resolveSubjectName(it.subject)) }
                    stmt.setString(1, normalizedClass)
                    stmt.setString(2, dayId)
                    stmt.setString(3, json.encodeToString(normalizedLessons))
                    stmt.setString(4, validFor)
                    stmt.setLong(5, now)
                    stmt.addBatch()
                    count += normalizedLessons.size
                }
                stmt.executeBatch()
            }
            conn.commit()
        } catch (e: Exception) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }

        // Persist file backup to disk
        try {
            val textToSave = rawJsonContent ?: json.encodeToString(
                ClassTimetableDto(className = normalizedClass, days = days, lastUpdated = now, validFor = validFor)
            )
            getJsonFile(normalizedClass, schoolId).writeText(textToSave)
        } catch (e: Exception) {
            println("Fehler beim Speichern der timetable_${normalizedClass}.json: ${e.message}")
        }

        count
        }
    }

    suspend fun getAllClassesWithTimetables(): List<ClassTimetableSummary> = DatabaseFactory.query { conn ->
        val sql = """
            SELECT class_name, valid_for, MAX(updated_at) as last_updated, COUNT(day_id) as day_count 
            FROM timetables 
            GROUP BY class_name, valid_for
            ORDER BY class_name ASC;
        """.trimIndent()
        conn.createStatement().use { stmt ->
            stmt.executeQuery(sql).use { rs ->
                val list = mutableListOf<ClassTimetableSummary>()
                while (rs.next()) {
                    list.add(
                        ClassTimetableSummary(
                            className = rs.getString("class_name"),
                            validFor = rs.getString("valid_for") ?: "",
                            lastUpdated = rs.getLong("last_updated"),
                            daysCount = rs.getInt("day_count")
                        )
                    )
                }
                list
            }
        }
    }

    suspend fun deleteClassTimetable(className: String): Boolean {
        val schoolId = currentSchoolId()
        return DatabaseFactory.query(schoolId) { conn ->
            val normalized = className.trim().uppercase()
            val deleted = conn.prepareStatement("DELETE FROM timetables WHERE upper(class_name) = ?;").use { stmt ->
                stmt.setString(1, normalized)
                stmt.executeUpdate() > 0
            }
            try {
                val file = getJsonFile(normalized, schoolId)
                if (file.exists()) file.delete()
            } catch (_: Exception) {}
            deleted
        }
    }

    fun normalizeTeacherAvatarKey(code: String): String {
        return code.trim()
            .lowercase()
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss")
            .replace(Regex("[^a-z0-9_-]"), "_")
    }

    fun getBundledTeacherAvatar(code: String): Pair<ByteArray, String>? {
        val safeCode = normalizeTeacherAvatarKey(code)
        if (safeCode.isBlank()) return null
        for (ext in listOf("png", "jpg", "jpeg", "webp")) {
            val stream = TimetableServerRepository::class.java
                .getResourceAsStream("/teacher_avatars/teacher_${safeCode}.$ext")
            if (stream != null) {
                return stream.use { it.readBytes() } to ext
            }
        }
        return null
    }

    suspend fun getTeacherAvatarFile(code: String): File? {
        val safeCode = normalizeTeacherAvatarKey(code)
        if (safeCode.isBlank()) return null
        val avatarsDir = File(SchoolManager.getPaths(currentSchoolId()).avatarsDir)
        if (!avatarsDir.exists()) return null
        val candidateFiles = listOf(
            File(avatarsDir, "teacher_${safeCode}.jpg"),
            File(avatarsDir, "teacher_${safeCode}.jpeg"),
            File(avatarsDir, "teacher_${safeCode}.png"),
            File(avatarsDir, "teacher_${safeCode}.webp")
        )
        return candidateFiles.firstOrNull { it.exists() && it.isFile }
    }

    suspend fun saveTeacherAvatar(code: String, ext: String, bytes: ByteArray): String {
        val schoolId = currentSchoolId()
        SchoolManager.ensureSchoolDirectories(schoolId)
        val safeCode = normalizeTeacherAvatarKey(code)
        val avatarsDir = File(SchoolManager.getPaths(schoolId).avatarsDir)
        avatarsDir.listFiles { _, name ->
            name.startsWith("teacher_${safeCode}.")
        }?.forEach { it.delete() }

        val targetFile = File(avatarsDir, "teacher_${safeCode}.${ext}")
        targetFile.writeBytes(bytes)
        val schoolParam = if (schoolId != SchoolManager.DEFAULT_SCHOOL_ID) "&schoolId=$schoolId" else ""
        return "/api/timetable/teachers/avatar/${safeCode}?v=${targetFile.lastModified()}$schoolParam"
    }

    suspend fun deleteTeacherAvatar(code: String): Boolean {
        val safeCode = normalizeTeacherAvatarKey(code)
        if (safeCode.isBlank()) return false
        val avatarsDir = File(SchoolManager.getPaths(currentSchoolId()).avatarsDir)
        if (!avatarsDir.exists()) return false
        var deleted = false
        avatarsDir.listFiles { _, name ->
            name.startsWith("teacher_${safeCode}.")
        }?.forEach {
            if (it.delete()) deleted = true
        }
        return deleted
    }

    suspend fun getTeacherDirectory(): Map<String, TeacherInfo> {
        val schoolId = currentSchoolId()
        val schoolParam = if (schoolId != SchoolManager.DEFAULT_SCHOOL_ID) "&schoolId=$schoolId" else ""
        return TimetableRepository.teacherDirectory.mapValues { (code, info) ->
            val safeCode = normalizeTeacherAvatarKey(code)
            val avatarFile = getTeacherAvatarFile(code)
            when {
                avatarFile != null -> info.copy(
                    avatarUrl = "/api/timetable/teachers/avatar/${safeCode}?v=${avatarFile.lastModified()}$schoolParam"
                )
                getBundledTeacherAvatar(code) != null -> info.copy(
                    avatarUrl = "/api/timetable/teachers/avatar/${safeCode}?v=1"
                )
                else -> info
            }
        }
    }

    /**
     * Lädt https://merianschule-seligenstadt.de/kollegium/, überspringt Platzhalter-Silhouetten
     * und ordnet echte Porträts per Name den bekannten Lehrkräften zu.
     */
    suspend fun syncAvatarsFromSchoolWebsite(): String {
        val url = java.net.URI("https://merianschule-seligenstadt.de/kollegium/").toURL()
        val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0")
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        val htmlText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val imgRegex = Regex("""src="(https://merianschule-seligenstadt\.de/wp-content/uploads/[^"]+)"[^>]*>""")
        val tagRegex = Regex("""<[^>]+>""")

        var imported = 0
        var foundPortraits = 0

        for (match in imgRegex.findAll(htmlText)) {
            val imgUrl = match.groupValues[1]
            if (imgUrl.contains("silhouette", ignoreCase = true) ||
                imgUrl.contains("male-user", ignoreCase = true) ||
                imgUrl.contains("logo-merianschule", ignoreCase = true)
            ) {
                continue
            }
            foundPortraits++
            val endIdx = minOf(htmlText.length, match.range.last + 1500)
            val snippet = tagRegex.replace(htmlText.substring(match.range.last + 1, endIdx), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .lowercase()

            val matchedEntry = TimetableRepository.teacherDirectory.entries.firstOrNull { (_, info) ->
                val lastName = info.fullName
                    .removePrefix("Hr. ")
                    .removePrefix("Fr. ")
                    .trim()
                    .split(" ")
                    .lastOrNull()
                    ?.lowercase()
                    ?: ""
                lastName.length >= 3 && snippet.contains(lastName)
            } ?: continue

            val imgConn = (java.net.URI(imgUrl).toURL().openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0")
                connectTimeout = 10_000
                readTimeout = 15_000
            }
            val bytes = imgConn.inputStream.use { it.readBytes() }
            val ext = de.kjltowinkler.msapp.server.routes.detectImageExtension(bytes) ?: continue
            saveTeacherAvatar(matchedEntry.key, ext, bytes)
            imported++
        }

        return "$foundPortraits Porträts auf der Schulwebsite gefunden, $imported mit dem Lehrerverzeichnis verknüpft."
    }

    suspend fun getCount(): Int = DatabaseFactory.query { conn ->
        val sql = "SELECT COUNT(*) FROM timetables;"
        conn.createStatement().use { stmt ->
            stmt.executeQuery(sql).use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }
}
