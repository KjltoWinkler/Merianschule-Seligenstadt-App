package de.kjltowinkler.msapp.data.exam

import kotlinx.serialization.Serializable

/**
 * Repräsentiert einen Klausur- oder Klassenarbeitstermin.
 *
 * @property id Eindeutige ID (z. B. "exam_..." oder "school_exam_...")
 * @property subject Schulfach (z. B. "Mathematik")
 * @property title Titel / Art der Klausur (z. B. "2. Klassenarbeit", "Klausur Analysis")
 * @property description Thema, Lernstoff oder persönliche Notizen
 * @property date ISO-Datum im Format YYYY-MM-DD
 * @property time Uhrzeit oder Schulstunde (z. B. "08:00" oder "1.-2. Std.")
 * @property room Raumangabe (z. B. "B204")
 * @property grade Nachtragbare Note oder Punktzahl (z. B. "2+", "13 Pkt.")
 * @property isClassExam true = offizielle Klassenarbeit/Klausur für die Klasse, false = eigener Termin
 * @property targetClass Zielklasse bei Klassenarbeiten (z. B. "09AR")
 * @property creatorName Name der Lehrkraft/des Erstellers bei Klassenarbeiten
 * @property reminderDaysBefore Tage vor der Klausur für Erinnerung (0 = deaktiviert)
 * @property updatedAt Zeitstempel der letzten Änderung in Millisekunden
 */
@Serializable
data class ExamItem(
    val id: String,
    val subject: String = "",
    val title: String,
    val description: String = "",
    val date: String = "",
    val time: String = "",
    val room: String = "",
    val grade: String = "",
    val isClassExam: Boolean = false,
    val targetClass: String = "",
    val targetCourseId: String = "",
    val targetCourseName: String = "",
    val creatorName: String = "",
    val reminderDaysBefore: Int = 3,
    val isStarred: Boolean = false,
    val isArchived: Boolean = false,
    val updatedAt: Long = 0L
)

@Serializable
data class SchoolExamItem(
    val id: String = "",
    val subject: String = "",
    val title: String,
    val description: String = "",
    val date: String = "",
    val time: String = "",
    val room: String = "",
    val targetClass: String = "09AR",
    val targetCourseId: String = "",
    val targetCourseName: String = "",
    val creatorName: String = "Lehrkraft",
    val updatedAt: Long = 0L
)

fun SchoolExamItem.toExamItem(
    grade: String = "",
    reminderDaysBefore: Int = 3
): ExamItem = ExamItem(
    id = id,
    subject = subject,
    title = title,
    description = description,
    date = date,
    time = time,
    room = room,
    grade = grade,
    isClassExam = true,
    targetClass = targetClass,
    targetCourseId = targetCourseId,
    targetCourseName = targetCourseName,
    creatorName = creatorName,
    reminderDaysBefore = reminderDaysBefore,
    updatedAt = updatedAt
)

@Serializable
data class SyncExamsRequest(
    val exams: List<ExamItem> = emptyList(),
    val deletedExamIds: List<String> = emptyList()
)

@Serializable
data class SyncExamsResponse(
    val exams: List<ExamItem>,
    val serverTime: Long
)
