package de.kjltowinkler.msapp.data.courses

import androidx.compose.runtime.mutableStateListOf
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object CourseRepository {

    private const val KEY_CACHED_COURSES = "cached_user_courses"
    private val json = Json { ignoreUnknownKeys = true }

    // Liste der konfigurierten Kurse des Schülers
    val courses = mutableStateListOf<UserCourse>()

    // Vom Admin gepflegter Kurskatalog für Setup-Wizard & Kurseinstellungen
    val courseCatalog = mutableStateListOf<SchoolCourseCatalogItem>()

    init {
        loadPersistedCourses()
    }

    private fun loadPersistedCourses() {
        val cached = PlatformStorage.getString(KEY_CACHED_COURSES)
        if (!cached.isNullOrBlank()) {
            try {
                val list = json.decodeFromString<List<UserCourse>>(cached)
                courses.clear()
                courses.addAll(list)
                return
            } catch (_: Throwable) {}
        }
        // Standard-Initialisierung mit typischen Beispiel-Kursen der Merianschule
        courses.clear()
        courses.addAll(
            listOf(
                UserCourse(
                    id = "course_ethik",
                    subject = "Ethik",
                    teacher = "Web",
                    name = "Ethik (Web)"
                ),
                UserCourse(
                    id = "course_wpu",
                    subject = "WPU",
                    teacher = "Mül",
                    name = "WPU Informatik"
                ),
                UserCourse(
                    id = "course_fs2",
                    subject = "Französisch",
                    teacher = "Hol",
                    name = "Französisch"
                )
            )
        )
    }

    private fun persistCourses() {
        try {
            val jsonStr = json.encodeToString(courses.toList())
            PlatformStorage.setString(KEY_CACHED_COURSES, jsonStr)
        } catch (_: Throwable) {}
    }

    fun addCourse(course: UserCourse) {
        courses.removeAll { it.id == course.id || (it.subject.equals(course.subject, ignoreCase = true) && !course.isCustom) }
        courses.add(course)
        persistCourses()
        syncWithBackendIfPossible()
    }

    fun updateCourse(course: UserCourse) {
        val index = courses.indexOfFirst { it.id == course.id }
        if (index != -1) {
            courses[index] = course
            persistCourses()
            syncWithBackendIfPossible()
        } else {
            addCourse(course)
        }
    }

    fun removeCourse(id: String) {
        courses.removeAll { it.id == id }
        persistCourses()
        syncWithBackendIfPossible()
    }

    fun setCourses(newCourses: List<UserCourse>) {
        courses.clear()
        courses.addAll(newCourses)
        persistCourses()
    }

    fun setCatalog(items: List<SchoolCourseCatalogItem>) {
        courseCatalog.clear()
        courseCatalog.addAll(items)
    }

    /**
     * Prüft, ob ein Kurs für ein bestimmtes Datum / eine Schulstunde / einen Wochentag aktiv ist
     * (berücksichtigt A/B-Woche und konkrete Zeitplan-Slots).
     */
    fun isCourseActiveOn(
        course: UserCourse,
        dateIso: String = "",
        periodNumbers: List<Int> = emptyList(),
        dayOfWeek: Int? = null
    ): Boolean {
        val parsedDate = if (dateIso.isNotBlank()) de.kjltowinkler.msapp.data.task.parseIsoDate(dateIso) else null
        val parity = parsedDate?.weekParity()
        val effectiveDow = dayOfWeek ?: parsedDate?.dayOfWeek?.let { if (it == 0) 7 else it }

        if (course.schedules.isNotEmpty()) {
            return course.schedules.any { slot ->
                val dayOk = effectiveDow == null || effectiveDow !in 1..5 || slot.dayOfWeek == effectiveDow
                val periodOk = periodNumbers.isEmpty() || periodNumbers.any { it in slot.periodStart..slot.periodEnd }
                val parityOk = parity == null || slot.matchesParity(parity)
                dayOk && periodOk && parityOk
            }
        }

        val courseParity = course.weekParity.trim().uppercase()
        return parity == null || courseParity.isBlank() || courseParity == "ALL" || courseParity == parity
    }

    /**
     * Prüft, ob eine Klassenarbeit / Klausur für diesen Schüler anhand seiner Kurse relevant ist.
     */
    fun isExamRelevant(exam: de.kjltowinkler.msapp.data.exam.ExamItem): Boolean {
        if (!exam.isClassExam) return true

        if (exam.targetCourseId.isNotBlank() && courses.isNotEmpty()) {
            return courses.any { it.catalogCourseId == exam.targetCourseId || it.id == exam.targetCourseId }
        }
        if (exam.targetCourseName.isNotBlank() && courses.isNotEmpty()) {
            return courses.any {
                it.name.equals(exam.targetCourseName, ignoreCase = true) ||
                    it.displayLabel().contains(exam.targetCourseName, ignoreCase = true)
            }
        }

        val subjectClean = exam.subject.trim()
        if (subjectClean.isBlank() || courses.isEmpty()) return true

        // 1. Religion / Ethik
        val isRelOrEth = subjectClean.contains("Ethik", ignoreCase = true) ||
            subjectClean.contains("Religion", ignoreCase = true)
        if (isRelOrEth) {
            val userRelEth = courses.filter {
                it.subject.contains("Ethik", ignoreCase = true) || it.subject.contains("Religion", ignoreCase = true)
            }
            if (userRelEth.isNotEmpty()) {
                return userRelEth.any { c ->
                    val subjMatch = when {
                        c.subject.contains("Ethik", ignoreCase = true) -> subjectClean.contains("Ethik", ignoreCase = true)
                        c.subject.contains("Religion", ignoreCase = true) -> subjectClean.contains("Religion", ignoreCase = true)
                        else -> true
                    }
                    if (!subjMatch) return@any false
                    if (c.teacher.isNotBlank() && (exam.creatorName.isNotBlank() || exam.description.isNotBlank())) {
                        val combined = "${exam.creatorName} ${exam.description}"
                        if (containsTeacherToken(combined, c.teacher)) return@any true
                    }
                    true
                }
            }
        }

        // 2. WPU
        val isWpu = subjectClean.contains("WPU", ignoreCase = true) || exam.title.contains("WPU", ignoreCase = true)
        if (isWpu) {
            val userWpu = courses.filter {
                it.subject.contains("WPU", ignoreCase = true) || it.category.equals("WPU", ignoreCase = true)
            }
            if (userWpu.isNotEmpty()) {
                val combined = "${exam.subject} ${exam.title} ${exam.description} ${exam.creatorName}"
                return userWpu.any { c ->
                    val nameOk = c.name.isBlank() || combined.contains(c.name, ignoreCase = true) ||
                        subjectClean.contains(c.name, ignoreCase = true)
                    val teacherOk = c.teacher.isBlank() || containsTeacherToken(combined, c.teacher) ||
                        !exam.description.contains("(")
                    nameOk && (c.name.isNotBlank() || teacherOk)
                }
            }
        }

        // 3. 2. Fremdsprache
        val isLang = subjectClean.equals("Französisch", ignoreCase = true) ||
            subjectClean.equals("Latein", ignoreCase = true) ||
            subjectClean.equals("Spanisch", ignoreCase = true)
        if (isLang) {
            val userLang = courses.filter {
                it.subject.equals("Französisch", ignoreCase = true) ||
                    it.subject.equals("Latein", ignoreCase = true) ||
                    it.subject.equals("Spanisch", ignoreCase = true)
            }
            if (userLang.isNotEmpty()) {
                return userLang.any { it.subject.equals(subjectClean, ignoreCase = true) }
            }
        }

        return true
    }

    /**
     * Prüft, ob ein Vertretungsplan-Eintrag für diesen Schüler relevant ist.
     * Wenn der Schüler z.B. Ethik bei "Web" hat, werden Einträge für
     * "Religion" oder "Ethik (Car)" herausgefiltert.
     */
    fun isEntryRelevant(entry: SubstitutionEntry, userClassName: String = "09AR"): Boolean {
        // 1. Wenn die Klasse des Nutzers nicht im Eintrag vorkommt, ist es generell nicht seine Klasse
        if (!isClassMatching(entry.className, userClassName)) {
            return false
        }

        val subjectClean = entry.subject.trim()
        val details = entry.details
        val roomInfo = entry.roomInfo
        val entryPeriods = parsePeriodNumbers(entry.period)

        fun matchesCourseScheduleAndGroup(myCourse: UserCourse): Boolean {
            if (!isCourseActiveOn(myCourse, entry.date, entryPeriods)) return false
            if (myCourse.groupLabel.isNotBlank()) {
                val combined = "$details $roomInfo ${entry.subject}".lowercase()
                val myGroup = myCourse.groupLabel.trim().lowercase()
                // Wenn im Eintrag explizit eine andere Gruppe/Hälfte steht, herausfiltern
                val mentionsHalf1 = combined.contains("hälfte 1") || combined.contains("gruppe a") || combined.contains("gruppe 1")
                val mentionsHalf2 = combined.contains("hälfte 2") || combined.contains("gruppe b") || combined.contains("gruppe 2")
                if (mentionsHalf1 && !myGroup.contains("1") && !myGroup.contains("a")) return false
                if (mentionsHalf2 && !myGroup.contains("2") && !myGroup.contains("b")) return false
            }
            return true
        }

        // 2. Religion / Ethik Gruppe
        val isReligionOrEthik = subjectClean.contains("Ethik", ignoreCase = true) ||
                                subjectClean.contains("Religion", ignoreCase = true)

        if (isReligionOrEthik) {
            val userRelEthCourses = courses.filter {
                it.subject.contains("Ethik", ignoreCase = true) || it.subject.contains("Religion", ignoreCase = true)
            }
            if (userRelEthCourses.isNotEmpty()) {
                // Prüfe, ob einer der Kurse passt
                return userRelEthCourses.any { myCourse ->
                    val subjectMatches = when {
                        myCourse.subject.contains("Ethik", ignoreCase = true) -> subjectClean.contains("Ethik", ignoreCase = true)
                        myCourse.subject.contains("Religion", ignoreCase = true) -> subjectClean.contains("Religion", ignoreCase = true)
                        else -> true
                    }
                    if (!subjectMatches) return@any false
                    if (!matchesCourseScheduleAndGroup(myCourse)) return@any false

                    // Falls der Nutzer ein Lehrerkürzel angegeben hat, prüfe ob das Kürzel im Eintrag vorkommt
                    if (myCourse.teacher.isNotBlank()) {
                        containsTeacherToken(details, myCourse.teacher) || containsTeacherToken(roomInfo, myCourse.teacher)
                    } else {
                        true
                    }
                }
            }
        }

        // 3. WPU (Wahlpflichtunterricht) Gruppe
        val isWpu = subjectClean.contains("WPU", ignoreCase = true) || entry.className.contains("WPU", ignoreCase = true)
        if (isWpu) {
            val userWpuCourses = courses.filter {
                it.subject.contains("WPU", ignoreCase = true) || it.category.equals("WPU", ignoreCase = true)
            }
            if (userWpuCourses.isNotEmpty()) {
                return userWpuCourses.any { myCourse ->
                    if (!matchesCourseScheduleAndGroup(myCourse)) return@any false
                    if (myCourse.teacher.isNotBlank()) {
                        containsTeacherToken(details, myCourse.teacher) || containsTeacherToken(roomInfo, myCourse.teacher)
                    } else if (myCourse.name.isNotBlank()) {
                        details.contains(myCourse.name, ignoreCase = true) || subjectClean.contains(myCourse.name, ignoreCase = true)
                    } else {
                        true
                    }
                }
            }
        }

        // 4. 2. Fremdsprache (Französisch / Latein / Spanisch)
        val isLanguage = subjectClean.equals("Französisch", ignoreCase = true) ||
                         subjectClean.equals("Latein", ignoreCase = true) ||
                         subjectClean.equals("Spanisch", ignoreCase = true)

        if (isLanguage) {
            val userLangCourses = courses.filter {
                it.subject.equals("Französisch", ignoreCase = true) ||
                it.subject.equals("Latein", ignoreCase = true) ||
                it.subject.equals("Spanisch", ignoreCase = true)
            }
            if (userLangCourses.isNotEmpty()) {
                return userLangCourses.any { myCourse ->
                    if (!myCourse.subject.equals(subjectClean, ignoreCase = true)) return@any false
                    if (!matchesCourseScheduleAndGroup(myCourse)) return@any false
                    if (myCourse.teacher.isNotBlank()) {
                        containsTeacherToken(details, myCourse.teacher) || containsTeacherToken(roomInfo, myCourse.teacher)
                    } else {
                        true
                    }
                }
            }
        }

        // 5. Andere benutzerdefinierte Fächer
        val matchingCustomCourses = courses.filter { it.subject.equals(subjectClean, ignoreCase = true) }
        if (matchingCustomCourses.isNotEmpty()) {
            return matchingCustomCourses.any { myCourse ->
                if (!matchesCourseScheduleAndGroup(myCourse)) return@any false
                if (myCourse.teacher.isNotBlank()) {
                    containsTeacherToken(details, myCourse.teacher) || containsTeacherToken(roomInfo, myCourse.teacher)
                } else {
                    true
                }
            }
        }

        // Für reguläre Klassenstunden (z.B. Deutsch, Mathe) ist der Eintrag relevant
        return true
    }

    private fun isClassMatching(entryClassName: String, userClass: String): Boolean {
        if (entryClassName.isBlank()) return true
        if (userClass.isBlank()) return true

        // Normalisiere Klassenbezeichnungen z. B. "9aR" vs "09AR"
        fun normalize(c: String): String {
            return c.trim().uppercase()
                .replace("^0+".toRegex(), "") // "09AR" -> "9AR"
                .replace("\\s+".toRegex(), "")
        }

        val normUser = normalize(userClass)
        val classesInEntry = entryClassName.split(",", ";", "/").map { normalize(it) }

        return classesInEntry.any { it.contains(normUser) || normUser.contains(it) }
    }

    private fun parsePeriodNumbers(periodStr: String): List<Int> {
        val range = Regex("""(\d+)\s*[-/]\s*(\d+)""").find(periodStr)
        if (range != null) {
            val start = range.groupValues[1].toIntOrNull() ?: return emptyList()
            val end = range.groupValues[2].toIntOrNull() ?: start
            return if (end >= start) (start..end).toList() else listOf(start)
        }
        return Regex("""\b\d+\b""").findAll(periodStr).mapNotNull { it.value.toIntOrNull() }.toList()
    }

    private fun containsTeacherToken(text: String, teacherCode: String): Boolean {
        if (teacherCode.isBlank()) return true
        val regex = Regex("""(?i)\b${Regex.escape(teacherCode.trim())}\b""")
        return regex.containsMatchIn(text)
    }

    private fun syncWithBackendIfPossible() {
        if (de.kjltowinkler.msapp.data.backend.BackendApiClient.isLoggedIn) {
            CoroutineScope(Dispatchers.Default).launch {
                try {
                    de.kjltowinkler.msapp.data.backend.BackendApiClient.syncUserCourses(courses.toList())
                } catch (_: Throwable) {}
            }
        }
    }
}
