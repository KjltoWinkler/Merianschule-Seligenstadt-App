package de.kjltowinkler.msapp.data.courses

import kotlinx.serialization.Serializable

/**
 * Einzelner Zeitplan-Slot eines Kurses (z. B. Donnerstag 5.–6. Std. in A-Woche, Hälfte 1).
 *
 * @property dayOfWeek 1 = Montag .. 5 = Freitag
 * @property periodStart Erste Schulstunde (z. B. 5)
 * @property periodEnd Letzte Schulstunde (z. B. 6 bei Doppelstunde)
 * @property weekParity "ALL" = jede Woche, "A" = A-Woche (ungerade KW), "B" = B-Woche (gerade KW)
 * @property groupLabel Optionale Teilgruppe (z. B. "Hälfte 1", "Hälfte 2")
 * @property room Optionaler abweichender Raum für diesen Slot
 * @property teacher Optionales abweichendes Lehrerkürzel für diesen Slot
 */
@Serializable
data class CourseScheduleSlot(
    val dayOfWeek: Int = 1,
    val periodStart: Int = 1,
    val periodEnd: Int = periodStart,
    val weekParity: String = "ALL",
    val groupLabel: String = "",
    val room: String = "",
    val teacher: String = ""
) {
    fun matchesParity(currentParity: String): Boolean {
        val norm = weekParity.trim().uppercase()
        return norm.isBlank() || norm == "ALL" || norm == currentParity.uppercase()
    }

    fun formatSummary(): String {
        val dayName = when (dayOfWeek) {
            1 -> "Mo"
            2 -> "Di"
            3 -> "Mi"
            4 -> "Do"
            5 -> "Fr"
            else -> "Tag $dayOfWeek"
        }
        val periodText = if (periodEnd > periodStart) "$periodStart.–$periodEnd. Std." else "$periodStart. Std."
        val parityText = when (weekParity.uppercase()) {
            "A" -> " • A-Woche"
            "B" -> " • B-Woche"
            else -> ""
        }
        val groupText = if (groupLabel.isNotBlank()) " • $groupLabel" else ""
        return "$dayName $periodText$parityText$groupText"
    }
}

/**
 * Repräsentiert einen Kurs oder ein differenziertes Fach eines Schülers
 * (z. B. Ethik, ev./kath. Religion, WPU, 2. Fremdsprache wie Französisch/Latein).
 */
@Serializable
data class UserCourse(
    val id: String,
    val subject: String,
    val teacher: String = "",
    val name: String = "",
    val room: String = "",
    val isCustom: Boolean = false,
    val targetClasses: List<String> = emptyList(),
    val category: String = "",
    val weekParity: String = "ALL",
    val groupLabel: String = "",
    val schedules: List<CourseScheduleSlot> = emptyList(),
    val catalogCourseId: String = ""
) {
    /**
     * Gibt ein lesbares Label zurück, z.B. "Ethik (Web)" oder "WPU Informatik (Mül)".
     */
    fun displayLabel(): String {
        val base = when {
            name.isNotBlank() && teacher.isNotBlank() -> "$name ($teacher)"
            name.isNotBlank() -> name
            teacher.isNotBlank() -> "$subject ($teacher)"
            else -> subject
        }
        val extras = buildList {
            if (groupLabel.isNotBlank()) add(groupLabel)
            when (weekParity.uppercase()) {
                "A" -> add("A-Woche")
                "B" -> add("B-Woche")
            }
        }
        return if (extras.isEmpty()) base else "$base • ${extras.joinToString(", ")}"
    }
}

/**
 * Vom Admin im Admin-Panel angelegter Schulkurs (Katalog-Eintrag mit Zeitplänen),
 * der Schülern im Admin-Panel zugewiesen oder im Setup-Assistenten ausgewählt werden kann.
 */
@Serializable
data class SchoolCourseCatalogItem(
    val id: String = "",
    val subject: String,
    val name: String = "",
    val category: String = "WPU",
    val teacher: String = "",
    val room: String = "",
    val targetClasses: List<String> = emptyList(),
    val weekParity: String = "ALL",
    val groupLabel: String = "",
    val schedules: List<CourseScheduleSlot> = emptyList(),
    val description: String = "",
    val updatedAt: Long = 0L
) {
    fun toUserCourse(): UserCourse = UserCourse(
        id = id.ifBlank { "course_${subject.lowercase()}_${teacher.lowercase()}" },
        subject = subject,
        teacher = teacher,
        name = name,
        room = room,
        isCustom = false,
        targetClasses = targetClasses,
        category = category,
        weekParity = weekParity,
        groupLabel = groupLabel,
        schedules = schedules,
        catalogCourseId = id
    )
}
