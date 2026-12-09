package de.kjltowinkler.msapp

import de.kjltowinkler.msapp.data.task.TaskItem
import de.kjltowinkler.msapp.data.task.TasksRepository
import de.kjltowinkler.msapp.data.task.isOverdue
import de.kjltowinkler.msapp.ui.tasks.TaskSortOption
import de.kjltowinkler.msapp.ui.tasks.sortedByOption
import de.kjltowinkler.msapp.ui.tasks.groupTasksByOption
import de.kjltowinkler.msapp.ui.tasks.groupTasksByDate
import de.kjltowinkler.msapp.ui.tasks.groupTasksByDeadline
import de.kjltowinkler.msapp.ui.tasks.groupTasksByStarred
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.timetable.TimetableDay
import de.kjltowinkler.msapp.data.timetable.TimetableLesson
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class SharedCommonTest {

    @Test
    fun testSchoolTasksOptions() {
        // Mark all school tasks starred
        TasksRepository.markAllSchoolTasksStarred()
        val schoolTasks = TasksRepository.tasks.filter { it.isSchoolTask }
        assertTrue(schoolTasks.all { it.isStarred })

        // Mark all school tasks completed
        TasksRepository.markAllSchoolTasksCompleted()
        val completedSchoolTasks = TasksRepository.tasks.filter { it.isSchoolTask }
        assertTrue(completedSchoolTasks.all { it.isCompleted })
    }

    @Test
    fun testStarredTasksOptions() {
        // Add sample tasks
        TasksRepository.addTask(
            TaskItem(
                id = "test_my_starred",
                title = "Test My Starred",
                isStarred = true,
                isSchoolTask = false
            )
        )
        TasksRepository.addTask(
            TaskItem(
                id = "test_school_starred",
                title = "Test School Starred",
                isStarred = true,
                isSchoolTask = true
            )
        )

        // Mark all starred as completed
        TasksRepository.markAllStarredTasksCompleted()
        val starred = TasksRepository.tasks.filter { it.isStarred }
        assertTrue(starred.all { it.isCompleted })

        // Delete all starred tasks -> school tasks must NOT be deleted
        TasksRepository.deleteAllStarredTasks()
        assertFalse(TasksRepository.tasks.any { it.id == "test_my_starred" })
        assertTrue(TasksRepository.tasks.any { it.id == "test_school_starred" })

        // Unstar all
        TasksRepository.unstarAllTasks()
        assertFalse(TasksRepository.tasks.any { it.isStarred })
    }

    @Test
    fun testTasksRepositoryCrudAndOfflinePersistence() {
        val testTask = TaskItem(
            id = "custom_task_99",
            title = "Physik Referat ausarbeiten",
            description = "Folien 1 bis 10",
            isCompleted = false,
            isStarred = false,
            isSchoolTask = false
        )
        TasksRepository.addTask(testTask)
        assertTrue(TasksRepository.tasks.any { it.id == "custom_task_99" })

        // Toggle completed
        TasksRepository.toggleCompleted("custom_task_99")
        val toggled = TasksRepository.tasks.first { it.id == "custom_task_99" }
        assertTrue(toggled.isCompleted)
        assertTrue(toggled.completedDate.isNotBlank())

        // Toggle starred
        TasksRepository.toggleStarred("custom_task_99")
        assertTrue(TasksRepository.tasks.first { it.id == "custom_task_99" }.isStarred)

        // Create private list and move task
        val list = TasksRepository.createPrivateList("Referate")
        assertTrue(TasksRepository.privateLists.any { it.id == list.id })

        TasksRepository.updateTask(toggled.copy(listId = list.id))
        assertEquals(list.id, TasksRepository.tasks.first { it.id == "custom_task_99" }.listId)

        // Delete list -> must delete all tasks in list
        TasksRepository.deletePrivateList(list.id)
        assertFalse(TasksRepository.privateLists.any { it.id == list.id })
        assertFalse(TasksRepository.tasks.any { it.id == "custom_task_99" })

        // Check PlatformStorage cached content
        val cached = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("cached_tasks")
        assertTrue(cached != null && cached.isNotBlank())
    }

    @Test
    fun testSchulportalHtmlParser() {
        val sampleHtml = """
            <table id="vtable22_10_2026" class="table">
              <thead><tr>
                <th data-field="Stunde">Stunde</th>
                <th data-field="Klasse_alt">Klasse_alt</th>
                <th data-field="Lehrkraft">Lehrkraft</th>
                <th data-field="Fach">Fach</th>
                <th data-field="Raum">Raum</th>
                <th data-field="Hinweis">Hinweis</th>
              </tr></thead>
              <tbody>
                <tr><td>2</td><td>09AR</td><td>Tho</td><td>B</td><td>C202</td><td>fällt aus</td></tr>
                <tr><td>3 - 4</td><td>09AR</td><td>Af</td><td>D</td><td></td><td>fällt aus</td></tr>
              </tbody>
            </table>
        """.trimIndent()

        val parsed = de.kjltowinkler.msapp.data.schulportal.SchulportalHtmlParser.parseHtml(sampleHtml)
        assertEquals(3, parsed.size)
        assertEquals("2. Std", parsed[0].period)
        assertEquals("09AR", parsed[0].className)
        assertEquals("Biologie", parsed[0].subject)
        assertEquals("Entfall", parsed[0].type)
        assertEquals("Hr. Thomas entfällt ersatzlos", parsed[0].details)
        assertEquals("2026-10-22", parsed[0].date)

        assertEquals("3. Std", parsed[1].period)
        assertEquals("Deutsch", parsed[1].subject)
        assertEquals("Fr. Afrasiabi entfällt ersatzlos", parsed[1].details)

        assertEquals("4. Std", parsed[2].period)
        assertEquals("Deutsch", parsed[2].subject)
        assertEquals("Fr. Afrasiabi entfällt ersatzlos", parsed[2].details)
    }

    @Test
    fun testTeacherDisplayNameAndFormatting() {
        assertEquals("Fr. Afrasiabi", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Af"))
        assertEquals("Hr. Thomas", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Tho"))
        assertEquals("Hr. Weber", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Web"))
        assertEquals("Hr. Weber", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Weber"))
        assertEquals("Hr. Schneider", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Sn"))
        assertEquals("Fr. Ridel", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Rd"))
        assertEquals("Fr. Zania", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Za"))
        assertEquals("Hr. Thomas / Fr. Zania", de.kjltowinkler.msapp.data.timetable.TimetableRepository.getTeacherDisplayName("Tho / Za"))

        assertEquals("Fr. Afrasiabi entfällt ersatzlos", de.kjltowinkler.msapp.data.timetable.TimetableRepository.formatDetailsWithTeacherNames("Af entfällt ersatzlos"))
        assertEquals("Hr. Schneider statt Fr. Afrasiabi", de.kjltowinkler.msapp.data.timetable.TimetableRepository.formatDetailsWithTeacherNames("Sn statt Af"))
        assertEquals("Vertretung durch Hr. Weber", de.kjltowinkler.msapp.data.timetable.TimetableRepository.formatDetailsWithTeacherNames("Vertretung durch Web"))
    }

    @Test
    fun testExtractLastUpdated() {
        val html = """
            <div class="footer">
                <i>Letzte Aktualisierung: 22.10.2026 um 10:25:48 Uhr</i>
            </div>
        """.trimIndent()

        val updated = de.kjltowinkler.msapp.data.schulportal.SchulportalHtmlParser.extractLastUpdated(html)
        assertEquals("Letzte Aktualisierung: 22.10.2026 um 10:25:48 Uhr", updated)
    }

    @Test
    fun testChangeDetectorNoChangesForIdenticalLists() {
        val entries = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries
        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(entries, entries)
        assertFalse(diff.hasChanges)
        assertEquals(0, diff.addedEntries.size)
        assertEquals(0, diff.modifiedEntries.size)
        assertEquals(0, diff.removedEntries.size)
    }

    @Test
    fun testChangeDetectorColdBootNoSpam() {
        val entries = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries
        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(emptyList(), entries)
        assertFalse(diff.hasChanges)
    }

    @Test
    fun testChangeDetectorAllowEmptyBaselineDetectsNewEntries() {
        val entries = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries
        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(
            previousEntries = emptyList(),
            newEntries = entries,
            allowEmptyBaseline = true
        )
        assertTrue(diff.hasChanges)
        assertEquals(entries.size, diff.addedEntries.size)
    }

    @Test
    fun testChangeDetectorNewCancellation() {
        val base = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries
        val newCancellation = de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
            id = "test_new_cancellation",
            date = "2026-10-22",
            dayLabel = "Heute, 22. Oktober",
            period = "1. Std",
            subject = "Englisch",
            className = "09AR",
            type = "Entfall",
            details = "Sm entfällt ersatzlos",
            roomInfo = "Entfall",
            time = "22.10.2026"
        )
        val updatedList = base + newCancellation

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(base, updatedList)
        assertTrue(diff.hasChanges)
        assertEquals(1, diff.addedEntries.size)
        assertEquals("Englisch", diff.addedEntries[0].subject)
        assertEquals("Vertretungsplan: Unterrichtsentfall", diff.title)
        assertTrue(diff.summary.contains("Englisch entfällt"))
        assertEquals(1, diff.detailLines.size)
        assertTrue(diff.detailLines[0].contains("Englisch: Entfall"))
    }

    @Test
    fun testChangeDetectorRoomModification() {
        val base = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries
        // Modify entry 0 (Biologie): room changed from C202 to D101
        val modifiedList = base.mapIndexed { index, entry ->
            if (index == 0) {
                entry.copy(roomInfo = "Raum D101")
            } else entry
        }

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(base, modifiedList)
        assertTrue(diff.hasChanges)
        assertEquals(1, diff.modifiedEntries.size)
        assertEquals("Biologie", diff.modifiedEntries[0].updated.subject)
        assertTrue(diff.detailLines[0].contains("Raum D101"))
    }

    @Test
    fun testChangeDetectorRemovedEntry() {
        val base = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries
        // Remove 1st entry (Biologie entfällt) -> regular lesson restored
        val shortenedList = base.drop(1)

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(base, shortenedList)
        assertTrue(diff.hasChanges)
        assertEquals(1, diff.removedEntries.size)
        assertEquals("Biologie", diff.removedEntries[0].subject)
        assertTrue(diff.summary.contains("Biologie findet wieder regulär statt"))
    }

    @Test
    fun testChangeDetectorPastDateIgnored() {
        val testToday = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2) // Montag, 02. Nov
        val testTime = de.kjltowinkler.msapp.data.task.SimpleTime(10, 0) // 10:00 Uhr

        val pastThursdayEntry = de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
            id = "past_entry_1",
            date = "2026-10-22", // Vergangener Donnerstag
            dayLabel = "Donnerstag, 22. Oktober",
            period = "2. Std",
            subject = "Biologie",
            className = "09AR",
            type = "Entfall",
            details = "Tho entfällt ersatzlos",
            roomInfo = "Entfall"
        )

        // Bestehende Basis ohne den Eintrag
        val base = listOf(
            de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
                id = "dummy_entry",
                date = "2026-11-02",
                dayLabel = "Heute",
                period = "6. Std",
                subject = "Mathe",
                className = "09AR",
                type = "Entfall"
            )
        )
        // Neuer Plan fügt den vergangenen Eintrag hinzu
        val updated = base + pastThursdayEntry

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(
            previousEntries = base,
            newEntries = updated,
            userClass = "09AR",
            filterActiveAndRelevantOnly = true,
            today = testToday,
            currentTime = testTime
        )

        // Der vergangene Tag darf KEINE Benachrichtigung auslösen!
        assertFalse(diff.hasChanges)
        assertEquals(0, diff.addedEntries.size)
    }

    @Test
    fun testChangeDetectorTodayPastPeriodIgnored() {
        val testToday = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2) // Montag
        val testTime = de.kjltowinkler.msapp.data.task.SimpleTime(10, 0) // 10:00 Uhr (3. Stunde)

        // 1. Stunde (07:55 - 08:40) ist um 10:00 Uhr bereits lange vorbei!
        val pastPeriodEntry = de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
            id = "today_period_1",
            date = "2026-11-02",
            dayLabel = "Heute",
            period = "1. Std",
            subject = "Deutsch",
            className = "09AR",
            type = "Entfall"
        )

        val base = listOf(
            de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
                id = "base_today",
                date = "2026-11-02",
                dayLabel = "Heute",
                period = "5. Std",
                subject = "Physik",
                className = "09AR",
                type = "Entfall"
            )
        )
        val updated = base + pastPeriodEntry

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(
            previousEntries = base,
            newEntries = updated,
            userClass = "09AR",
            filterActiveAndRelevantOnly = true,
            today = testToday,
            currentTime = testTime
        )

        // Die bereits vergangene 1. Stunde darf um 10:00 Uhr nicht benachrichtigt werden!
        assertFalse(diff.hasChanges)
    }

    @Test
    fun testChangeDetectorTodayUpcomingPeriodNotified() {
        val testToday = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2) // Montag
        val testTime = de.kjltowinkler.msapp.data.task.SimpleTime(10, 0) // 10:00 Uhr (3. Stunde)

        // 6. Stunde (12:25 - 13:10) fällt aus -> bevorstehend!
        val upcomingEntry = de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
            id = "today_period_6",
            date = "2026-11-02",
            dayLabel = "Heute",
            period = "6. Std",
            subject = "Mathe",
            className = "09AR",
            type = "Entfall",
            details = "Kne entfällt ersatzlos"
        )

        val base = listOf(
            de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
                id = "base_today",
                date = "2026-11-02",
                dayLabel = "Heute",
                period = "4. Std",
                subject = "Physik",
                className = "09AR",
                type = "Entfall"
            )
        )
        val updated = base + upcomingEntry

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(
            previousEntries = base,
            newEntries = updated,
            userClass = "09AR",
            filterActiveAndRelevantOnly = true,
            today = testToday,
            currentTime = testTime
        )

        // Bevorstehende 6. Stunde MUSS benachrichtigt werden!
        assertTrue(diff.hasChanges)
        assertEquals(1, diff.addedEntries.size)
        assertEquals("Heute • 6. Std Mathe entfällt (Kne entfällt ersatzlos)", diff.summary)
    }

    @Test
    fun testChangeDetectorForeignClassIgnored() {
        val testToday = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2)
        val testTime = de.kjltowinkler.msapp.data.task.SimpleTime(10, 0)

        // Entfall für fremde Klasse 05BR
        val foreignClassEntry = de.kjltowinkler.msapp.data.substitution.SubstitutionEntry(
            id = "foreign_class_entry",
            date = "2026-11-02",
            dayLabel = "Heute",
            period = "6. Std",
            subject = "Biologie",
            className = "05BR",
            type = "Entfall"
        )

        val base = emptyList<de.kjltowinkler.msapp.data.substitution.SubstitutionEntry>()
        val updated = listOf(foreignClassEntry)

        val diff = de.kjltowinkler.msapp.data.substitution.SubstitutionChangeDetector.detectChanges(
            previousEntries = base,
            newEntries = updated,
            userClass = "09AR",
            filterActiveAndRelevantOnly = true,
            today = testToday,
            currentTime = testTime
        )

        assertFalse(diff.hasChanges)
    }

    @Test
    fun testSimpleDateMinusDays() {
        val nov2 = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2)
        assertEquals("2026-11-01", nov2.minusDays(1).toIsoString())
        assertEquals("2026-10-31", nov2.minusDays(2).toIsoString())
        assertEquals("2026-10-26", nov2.minusDays(7).toIsoString())

        val jan1 = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 1, 1)
        assertEquals("2025-12-31", jan1.minusDays(1).toIsoString())

        val leapMarch1 = de.kjltowinkler.msapp.data.task.SimpleDate(2024, 3, 1)
        assertEquals("2024-02-29", leapMarch1.minusDays(1).toIsoString())
    }

    @Test
    fun testIsDateInCurrentWeek() {
        // Montag, 02. November 2026 (Woche: 02.11.2026 - 08.11.2026)
        val mondayNov2 = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2)
        assertEquals(1, mondayNov2.dayOfWeek) // Montag

        // Einträge dieser Woche müssen true sein
        assertTrue(mondayNov2.isDateInCurrentWeek("2026-11-02"))
        assertTrue(mondayNov2.isDateInCurrentWeek("2026-11-03"))
        assertTrue(mondayNov2.isDateInCurrentWeek("2026-11-06"))

        // Einträge der VORWOCHE (z.B. Freitag, 30. Oktober 2026) MÜSSEN FALSE sein!
        assertFalse(mondayNov2.isDateInCurrentWeek("2026-10-30"))
        assertFalse(mondayNov2.isDateInCurrentWeek("2026-10-23"))
        assertFalse(mondayNov2.isDateInCurrentWeek("2026-10-22"))

        // Kommende Tage / Nächste Woche müssen ebenfalls true sein (Schulportal plant im Voraus)
        assertTrue(mondayNov2.isDateInCurrentWeek("2026-11-09"))

        // Freitag, 06. November 2026: Nächster Montag (09.11.2026) muss unbedingt sichtbar sein!
        val fridayNov6 = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 6)
        assertEquals(5, fridayNov6.dayOfWeek)
        assertTrue(fridayNov6.isDateInCurrentWeek("2026-11-02")) // Montag dieser Woche
        assertTrue(fridayNov6.isDateInCurrentWeek("2026-11-06")) // Heute
        assertTrue(fridayNov6.isDateInCurrentWeek("2026-11-09")) // Kommender Montag (nächster Schultag)
        assertFalse(fridayNov6.isDateInCurrentWeek("2026-10-30")) // Vorwoche

        // Wochenende (Samstag/Sonntag): Freitag der endenden Woche sowie kommender Montag sind sichtbar
        val saturdayNov7 = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 7)
        assertTrue(saturdayNov7.isDateInCurrentWeek("2026-11-06"))
        assertTrue(saturdayNov7.isDateInCurrentWeek("2026-11-09"))
        assertFalse(saturdayNov7.isDateInCurrentWeek("2026-10-30"))
    }

    @Test
    fun testTaskDeadlineSortingOrdersNearestFirst() {
        val taskOverdue = TaskItem(
            id = "t_overdue",
            title = "Aufsatz abgeben (Überfällig)",
            dueDate = "2026-10-25",
            dueTime = "12:00"
        )
        val taskSoon = TaskItem(
            id = "t_soon",
            title = "Mathe Hausaufgabe",
            dueDate = "2026-11-03",
            dueTime = "08:00"
        )
        val taskLater = TaskItem(
            id = "t_later",
            title = "Biologie Projekt",
            dueDate = "2026-11-20",
            dueTime = "14:00"
        )
        val taskNoDate = TaskItem(
            id = "t_nodate",
            title = "Zimmer aufräumen",
            dueDate = "",
            dueTime = "",
            deadlineDate = ""
        )

        val unsorted = listOf(taskLater, taskNoDate, taskOverdue, taskSoon)
        val sortedByDeadline = unsorted.sortedByOption(TaskSortOption.DEADLINE)

        // Die am nächsten / dringendsten fälligen Aufgaben MÜSSEN oben stehen!
        // 1. Überfällig (25. Okt)
        // 2. Bald fällig (3. Nov)
        // 3. Später fällig (20. Nov)
        // 4. Ohne Frist ganz unten
        assertEquals("t_overdue", sortedByDeadline[0].id)
        assertEquals("t_soon", sortedByDeadline[1].id)
        assertEquals("t_later", sortedByDeadline[2].id)
        assertEquals("t_nodate", sortedByDeadline[3].id)
    }

    @Test
    fun testTaskOverdueDetectionAndDateParsing() {
        // Überfällige Aufgabe
        val overdueTask = TaskItem(
            id = "t_overdue_check",
            title = "Geschichte Hausaufgabe",
            dueDate = "2026-10-15",
            dueTime = "10:00"
        )
        assertTrue(overdueTask.isOverdue(nowMillis = de.kjltowinkler.msapp.data.task.parseDateTimeToEpochMillis(2026, 11, 2, 10, 0)))

        // Erledigte Aufgaben dürfen NIEMALS als überfällig gelten!
        val completedTask = overdueTask.copy(isCompleted = true)
        assertFalse(completedTask.isOverdue(nowMillis = de.kjltowinkler.msapp.data.task.parseDateTimeToEpochMillis(2026, 11, 2, 10, 0)))

        // Zukünftige Aufgabe
        val futureTask = TaskItem(
            id = "t_future_check",
            title = "Chemie Protokoll",
            dueDate = "2026-11-10",
            dueTime = "12:00"
        )
        assertFalse(futureTask.isOverdue(nowMillis = de.kjltowinkler.msapp.data.task.parseDateTimeToEpochMillis(2026, 11, 2, 10, 0)))
    }

    @Test
    fun testInitialTimetableDaySelection() {
        val mondayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 2)
        val tuesdayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 3)
        val wednesdayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 4)
        val thursdayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 5)
        val fridayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 6)
        val saturdayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 7)
        val sundayDate = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 8)

        val emptyLessons: (de.kjltowinkler.msapp.data.timetable.TimetableDay) -> List<de.kjltowinkler.msapp.data.timetable.TimetableLesson> = { emptyList() }

        // Montag: Während Schultag (< 13:05) -> Montag; Nach Schulschluss (>= 13:05) -> Dienstag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MONTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = mondayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(10, 0),
                getLessonsForDay = emptyLessons
            )
        )
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.DIENSTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = mondayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(15, 0),
                getLessonsForDay = emptyLessons
            )
        )

        // Dienstag: Während Schultag -> Dienstag; Nach Schulschluss -> Mittwoch
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.DIENSTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = tuesdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(11, 0),
                getLessonsForDay = emptyLessons
            )
        )
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MITTWOCH,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = tuesdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(13, 10),
                getLessonsForDay = emptyLessons
            )
        )

        // Mittwoch: Während Schultag -> Mittwoch; Nach Schulschluss -> Donnerstag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MITTWOCH,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = wednesdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(8, 0),
                getLessonsForDay = emptyLessons
            )
        )
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.DONNERSTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = wednesdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(14, 0),
                getLessonsForDay = emptyLessons
            )
        )

        // Donnerstag: Während Schultag -> Donnerstag; Nach Schulschluss -> Freitag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.DONNERSTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = thursdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(9, 30),
                getLessonsForDay = emptyLessons
            )
        )
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.FREITAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = thursdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(13, 5),
                getLessonsForDay = emptyLessons
            )
        )

        // Freitag: Während Schultag (< 12:15) -> Freitag; Nach Schulschluss (>= 12:15) -> Montag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.FREITAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = fridayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(11, 45),
                getLessonsForDay = emptyLessons
            )
        )
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MONTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = fridayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(12, 15),
                getLessonsForDay = emptyLessons
            )
        )

        // Wochenende: Samstag & Sonntag -> Immer Montag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MONTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = saturdayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(15, 0),
                getLessonsForDay = emptyLessons
            )
        )
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MONTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = sundayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(20, 0),
                getLessonsForDay = emptyLessons
            )
        )

        // Mit benutzerdefinierten Stunden (z.B. Nachmittagsunterricht bis 15:30)
        val customLessons: (de.kjltowinkler.msapp.data.timetable.TimetableDay) -> List<de.kjltowinkler.msapp.data.timetable.TimetableLesson> = { day ->
            if (day == de.kjltowinkler.msapp.data.timetable.TimetableDay.MONTAG) {
                listOf(
                    de.kjltowinkler.msapp.data.timetable.TimetableLesson(
                        id = "l1",
                        periodNumber = 1,
                        subject = "Mathematik",
                        teacherCode = "MÜL",
                        room = "R101",
                        timeRange = "07:55 - 08:40"
                    ),
                    de.kjltowinkler.msapp.data.timetable.TimetableLesson(
                        id = "l8",
                        periodNumber = 8,
                        subject = "Informatik",
                        teacherCode = "WAG",
                        room = "INF1",
                        timeRange = "14:45 - 15:30"
                    )
                )
            } else {
                emptyList()
            }
        }

        // Um 14:00 Uhr läuft der Schultag noch -> Montag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.MONTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = mondayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(14, 0),
                getLessonsForDay = customLessons
            )
        )
        // Um 15:30 Uhr ist Schluss -> Dienstag
        assertEquals(
            de.kjltowinkler.msapp.data.timetable.TimetableDay.DIENSTAG,
            de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay(
                today = mondayDate,
                now = de.kjltowinkler.msapp.data.task.SimpleTime(15, 30),
                getLessonsForDay = customLessons
            )
        )
    }

    @Test
    fun testTaskGroupingByOption() {
        val today = de.kjltowinkler.msapp.data.task.getTodayDate()
        val yesterday = today.minusDays(1)
        val tomorrow = today.plusDays(1)
        val future = today.plusDays(5)

        val taskYesterday = TaskItem(id = "t_yesterday", title = "Gestern fällig", dueDate = yesterday.toIsoString())
        val taskToday = TaskItem(id = "t_today", title = "Heute fällig", dueDate = today.toIsoString())
        val taskTomorrow = TaskItem(id = "t_tomorrow", title = "Morgen fällig", dueDate = tomorrow.toIsoString())
        val taskFuture = TaskItem(id = "t_future", title = "In 5 Tagen fällig", dueDate = future.toIsoString())
        val taskNoDate = TaskItem(id = "t_no_date", title = "Ohne Datum")

        val allTasks = listOf(taskYesterday, taskToday, taskTomorrow, taskFuture, taskNoDate)

        // 1. Gruppierung nach DATE
        val dateGroups = groupTasksByOption(allTasks, TaskSortOption.DATE)
        assertNotNull(dateGroups)
        assertEquals(5, dateGroups.size)
        assertEquals("Vergangenheit", dateGroups[0].title)
        assertTrue(dateGroups[0].isErrorColor)
        assertEquals(listOf("t_yesterday"), dateGroups[0].tasks.map { it.id })

        assertEquals("Heute", dateGroups[1].title)
        assertFalse(dateGroups[1].isErrorColor)
        assertEquals(listOf("t_today"), dateGroups[1].tasks.map { it.id })

        assertEquals("Morgen", dateGroups[2].title)
        assertFalse(dateGroups[2].isErrorColor)
        assertEquals(listOf("t_tomorrow"), dateGroups[2].tasks.map { it.id })

        assertEquals(future.formattedCompletedGerman(), dateGroups[3].title)
        assertEquals(listOf("t_future"), dateGroups[3].tasks.map { it.id })

        assertEquals("Kein Datum", dateGroups[4].title)
        assertEquals(listOf("t_no_date"), dateGroups[4].tasks.map { it.id })

        // 2. Gruppierung nach DEADLINE
        val deadlineGroups = groupTasksByOption(allTasks, TaskSortOption.DEADLINE)
        assertNotNull(deadlineGroups)
        assertTrue(deadlineGroups.any { it.title == "Keine Frist" })
        assertTrue(deadlineGroups.any { it.title.startsWith("Fällig am ") })

        // 3. Gruppierung nach RECENTLY_STARRED (in allen Tabs "Vor Kurzem markiert")
        val starredTask = TaskItem(id = "t_starred", title = "Wichtig", isStarred = true)
        val unstarredTask = TaskItem(id = "t_unstarred", title = "Normal", isStarred = false)
        val starGroups = groupTasksByOption(listOf(starredTask, unstarredTask), TaskSortOption.RECENTLY_STARRED, isStarredTab = false)
        assertNotNull(starGroups)
        assertEquals(2, starGroups.size)
        assertEquals("Vor Kurzem markiert", starGroups[0].title)
        assertEquals(listOf("t_starred"), starGroups[0].tasks.map { it.id })
        assertEquals("Nicht markiert", starGroups[1].title)
        assertEquals(listOf("t_unstarred"), starGroups[1].tasks.map { it.id })

        val starTabGroups = groupTasksByOption(listOf(starredTask), TaskSortOption.RECENTLY_STARRED, isStarredTab = true)
        assertNotNull(starTabGroups)
        assertEquals(1, starTabGroups.size)
        assertEquals("Vor Kurzem markiert", starTabGroups[0].title)
        assertEquals(listOf("t_starred"), starTabGroups[0].tasks.map { it.id })

        // 4. Keine Gruppierung bei TITLE und MY_ORDER
        assertNull(groupTasksByOption(allTasks, TaskSortOption.TITLE))
        assertNull(groupTasksByOption(allTasks, TaskSortOption.MY_ORDER))

        // 5. Gruppierung nach Fach (TaskSortOption.SUBJECT)
        val mathTask = TaskItem(id = "t_math", title = "Mathe Hausaufgabe", subject = "Mathematik")
        val germanTask = TaskItem(id = "t_german", title = "Deutsch Aufsatz", subject = "Deutsch")
        val englishTask = TaskItem(id = "t_english", title = "Englisch Vokabeln", subject = "Englisch")
        val noSubjectTask = TaskItem(id = "t_none", title = "Einkaufen", subject = "")

        val subjectTasks = listOf(mathTask, noSubjectTask, germanTask, englishTask)
        val sortedBySubject = subjectTasks.sortedByOption(TaskSortOption.SUBJECT)
        assertEquals(listOf("Deutsch Aufsatz", "Englisch Vokabeln", "Mathe Hausaufgabe", "Einkaufen"), sortedBySubject.map { it.title })

        val subjectGroups = groupTasksByOption(subjectTasks, TaskSortOption.SUBJECT)
        assertNotNull(subjectGroups)
        assertEquals(4, subjectGroups.size)
        assertEquals("Deutsch", subjectGroups[0].title)
        assertEquals(listOf("t_german"), subjectGroups[0].tasks.map { it.id })
        assertEquals("Englisch", subjectGroups[1].title)
        assertEquals(listOf("t_english"), subjectGroups[1].tasks.map { it.id })
        assertEquals("Mathematik", subjectGroups[2].title)
        assertEquals(listOf("t_math"), subjectGroups[2].tasks.map { it.id })
        assertEquals("Ohne Fach", subjectGroups[3].title)
        assertEquals(listOf("t_none"), subjectGroups[3].tasks.map { it.id })

        // Test SubjectColor Hessen Standards
        val darkRed = de.kjltowinkler.msapp.theme.SubjectColor.getColor("Deutsch", isDark = true, fallback = androidx.compose.ui.graphics.Color.White)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFEF5350), darkRed)
        val darkBlue = de.kjltowinkler.msapp.theme.SubjectColor.getColor("Mathematik", isDark = true, fallback = androidx.compose.ui.graphics.Color.White)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF42A5F5), darkBlue)
        val darkYellow = de.kjltowinkler.msapp.theme.SubjectColor.getColor("Englisch", isDark = true, fallback = androidx.compose.ui.graphics.Color.White)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFFD54F), darkYellow)
        val darkGreen = de.kjltowinkler.msapp.theme.SubjectColor.getColor("Biologie", isDark = true, fallback = androidx.compose.ui.graphics.Color.White)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF66BB6A), darkGreen)
        val darkAl = de.kjltowinkler.msapp.theme.SubjectColor.getColor("Arbeitslehre", isDark = true, fallback = androidx.compose.ui.graphics.Color.White)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF5F3ED), darkAl)
        val lightAl = de.kjltowinkler.msapp.theme.SubjectColor.getColor("AL", isDark = false, fallback = androidx.compose.ui.graphics.Color.Black)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF57534E), lightAl)
    }

    @Test
    fun testMoveTaskAndReorderTasks() {
        TasksRepository.clearAndReset()

        val task1 = TaskItem(id = "reorder_t1", title = "Task 1", listId = "my_tasks")
        val task2 = TaskItem(id = "reorder_t2", title = "Task 2", listId = "my_tasks")
        val task3 = TaskItem(id = "reorder_t3", title = "Task 3", listId = "my_tasks")
        val otherTask = TaskItem(id = "reorder_other", title = "Other List", listId = "other_list")

        TasksRepository.addTask(task1)
        TasksRepository.addTask(otherTask)
        TasksRepository.addTask(task2)
        TasksRepository.addTask(task3)

        // Initial tasks list in _tasks: [task3, task2, otherTask, task1] (since addTask inserts at index 0)
        assertEquals(listOf("reorder_t3", "reorder_t2", "reorder_other", "reorder_t1"), TasksRepository.tasks.map { it.id })

        // 1. Move task3 downwards past task2
        TasksRepository.moveTask("reorder_t3", "reorder_t2")
        assertEquals(listOf("reorder_t2", "reorder_t3", "reorder_other", "reorder_t1"), TasksRepository.tasks.map { it.id })

        // 2. Move task1 upwards before task3
        TasksRepository.moveTask("reorder_t1", "reorder_t3")
        assertEquals(listOf("reorder_t2", "reorder_t1", "reorder_t3", "reorder_other"), TasksRepository.tasks.map { it.id })

        // 3. Reorder subset: only tasks belonging to my_tasks [reorder_t3, reorder_t2, reorder_t1]
        // Note: reorder_other should stay at its relative index
        val subset = listOf(
            task3,
            task2,
            task1
        )
        TasksRepository.reorderTasks(subset)
        assertEquals(listOf("reorder_t3", "reorder_t2", "reorder_t1", "reorder_other"), TasksRepository.tasks.map { it.id })

        TasksRepository.clearAndReset()
    }

    @Test
    fun testNavigationEventsAndDeepLinking() {
        // 1. Vertretungsplan-Deep-Link
        de.kjltowinkler.msapp.util.NavigationEvents.emit("substitution", "sub_entry_42")
        val pendingTarget = de.kjltowinkler.msapp.util.NavigationEvents.pendingTarget
        assertNotNull(pendingTarget)
        assertEquals("substitution", pendingTarget.route)
        assertEquals("sub_entry_42", pendingTarget.highlightId)

        val consumedHighlight = de.kjltowinkler.msapp.util.NavigationEvents.consumePendingHighlight("substitution")
        assertEquals("sub_entry_42", consumedHighlight)
        assertNull(de.kjltowinkler.msapp.util.NavigationEvents.pendingTarget)

        // 2. Aufgaben-Deep-Link
        de.kjltowinkler.msapp.util.NavigationEvents.emit("tasks", "task_due_99")
        assertEquals("task_due_99", de.kjltowinkler.msapp.util.NavigationEvents.pendingTarget?.highlightId)
        assertEquals("task_due_99", de.kjltowinkler.msapp.util.NavigationEvents.consumePendingHighlight("tasks"))
        assertNull(de.kjltowinkler.msapp.util.NavigationEvents.consumePendingHighlight("tasks"))

        // 3. Share-Link Deep-Link & Parsing
        assertEquals("tok_abc123", de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken("https://veloschulplaner.de/share/tok_abc123"))
        assertEquals("tok_abc123", de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken("http://veloschulplaner.de/share/tok_abc123/"))
        assertEquals("tok_abc123", de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken("veloschulplaner://share/tok_abc123"))
        assertEquals("tok_abc123", de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken("veloschulplaner:///share/tok_abc123"))
        assertEquals("tok_abc123", de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken("https://veloschulplaner.de/share/tok_abc123?source=web#preview"))
        assertEquals("tok_abc123", de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken("tok_abc123"))

        de.kjltowinkler.msapp.util.NavigationEvents.emitShareToken("https://veloschulplaner.de/share/tok_xyz987")
        assertEquals("tok_xyz987", de.kjltowinkler.msapp.util.NavigationEvents.pendingShareToken)
        assertEquals("tok_xyz987", de.kjltowinkler.msapp.util.NavigationEvents.consumePendingShareToken())
        assertNull(de.kjltowinkler.msapp.util.NavigationEvents.pendingShareToken)
    }

    @Test
    fun testTimetableMatchingSubstitution() {
        val today = de.kjltowinkler.msapp.data.task.getTodayDate()
        val testDate = if (today.dayOfWeek in 1..5) today else today.plusDays(if (today.dayOfWeek == 6) 2 else 1)
        val timetableDay = when (testDate.dayOfWeek) {
            1 -> TimetableDay.MONTAG
            2 -> TimetableDay.DIENSTAG
            3 -> TimetableDay.MITTWOCH
            4 -> TimetableDay.DONNERSTAG
            5 -> TimetableDay.FREITAG
            else -> TimetableDay.MONTAG
        }

        val testLesson = TimetableLesson(
            id = "lesson_math",
            periodNumber = 2,
            timeRange = "08:30 - 09:15",
            subject = "Mathematik",
            room = "Raum B208",
            teacherCode = "Ky",
            teacherName = "Hr. Kaya"
        )

        val matchingSub = SubstitutionEntry(
            id = "sub_math_entfall",
            date = testDate.toIsoString(),
            period = "2. Std",
            subject = "Mathematik",
            className = "9aR",
            type = "Entfall",
            details = "Hr. Kaya entfällt ersatzlos"
        )

        val nonMatchingPeriodSub = SubstitutionEntry(
            id = "sub_other_period",
            date = testDate.toIsoString(),
            period = "5. Std",
            subject = "Mathematik",
            className = "9aR",
            type = "Vertretung"
        )

        val subs = listOf(matchingSub, nonMatchingPeriodSub)

        val matched = TimetableRepository.findMatchingSubstitution(
            day = timetableDay,
            lesson = testLesson,
            substitutions = subs,
            userClass = "9aR"
        )

        assertNotNull(matched)
        assertEquals("sub_math_entfall", matched.id)
        assertEquals("Entfall", matched.type)

        // Test non-matching period lesson
        val testLesson5 = TimetableLesson(
            id = "lesson_bio",
            periodNumber = 1,
            timeRange = "07:40 - 08:25",
            subject = "Biologie",
            room = "Raum BIO1",
            teacherCode = "Me"
        )
        val notMatched = TimetableRepository.findMatchingSubstitution(
            day = timetableDay,
            lesson = testLesson5,
            substitutions = subs,
            userClass = "9aR"
        )
        assertNull(notMatched)
    }

    @Test
    fun testTimetableApplyDtoAndNotification() {
        val testDto = de.kjltowinkler.msapp.data.sync.ClassTimetableDto(
            className = "09AR",
            days = mapOf(
                "mon" to listOf(
                    TimetableLesson(
                        id = "mon_1_test",
                        periodNumber = 1,
                        timeRange = "07:40 - 08:25",
                        subject = "Deutsch",
                        room = "B208",
                        teacherCode = "Af"
                    )
                )
            ),
            lastUpdated = 1794590962702L,
            validFor = "2026/7"
        )

        TimetableRepository.applyTimetableDto(testDto)
        val mondayLessons = TimetableRepository.getLessonsForDay(TimetableDay.MONTAG)
        assertEquals(1, mondayLessons.size)
        assertEquals("Deutsch", mondayLessons[0].subject)
        assertEquals("Af", mondayLessons[0].teacherCode)

        // Test PlatformNotifier.sendTimetableNotification
        de.kjltowinkler.msapp.util.PlatformNotifier.sendTimetableNotification(
            title = "Neuer Stundenplan verfügbar! 📅",
            summary = "Der Stundenplan für Klasse 09AR wurde aktualisiert.",
            details = listOf("Klasse: 09AR", "Gültig ab: 2026/7")
        )
    }

    @Test
    fun testFindNextLesson() {
        val sampleTimetable = mapOf(
            TimetableDay.MONTAG to listOf(
                TimetableLesson("m1", 1, "07:40 - 08:25", "Deutsch", "B208", "Af"),
                TimetableLesson("m2", 2, "08:30 - 09:15", "Mathematik", "B208", "Kne")
            ),
            TimetableDay.FREITAG to listOf(
                TimetableLesson("f1", 1, "07:40 - 08:25", "Englisch", "B208", "Rd"),
                TimetableLesson("f2", 2, "08:30 - 09:15", "Biologie", "BIO1", "Tho")
            )
        )
        val getter: (TimetableDay) -> List<TimetableLesson> = { sampleTimetable[it] ?: emptyList() }

        // 1. Donnerstag 20:00 -> nächste Stunde allgemein ist Freitag 07:40 Englisch
        val thursday = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 26)
        val evening = de.kjltowinkler.msapp.data.task.SimpleTime(20, 0)
        val nextAny = de.kjltowinkler.msapp.data.timetable.findNextLesson(
            subject = "",
            today = thursday,
            now = evening,
            getLessonsForDay = getter
        )
        assertNotNull(nextAny)
        assertEquals(de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 27), nextAny.date)
        assertEquals("Englisch", nextAny.lesson.subject)
        assertEquals("07:40", nextAny.startTimeFormatted)

        // 2. Donnerstag 20:00, Fach "Mathematik" -> überspringt Freitag & Wochenende -> Montag 08:30
        val nextMath = de.kjltowinkler.msapp.data.timetable.findNextLesson(
            subject = "Mathematik",
            today = thursday,
            now = evening,
            getLessonsForDay = getter
        )
        assertNotNull(nextMath)
        assertEquals(de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 30), nextMath.date)
        assertEquals(8, nextMath.startHour)
        assertEquals(30, nextMath.startMinute)

        // 3. Freitag 07:45 (Englisch läuft bereits) -> nächste Stunde allgemein ist Biologie 08:30 am selben Tag
        val friday = de.kjltowinkler.msapp.data.task.SimpleDate(2026, 11, 27)
        val duringFirst = de.kjltowinkler.msapp.data.task.SimpleTime(7, 45)
        val nextSameDay = de.kjltowinkler.msapp.data.timetable.findNextLesson(
            subject = "",
            today = friday,
            now = duringFirst,
            getLessonsForDay = getter
        )
        assertNotNull(nextSameDay)
        assertEquals(friday, nextSameDay.date)
        assertEquals("Biologie", nextSameDay.lesson.subject)
        assertEquals("08:30", nextSameDay.startTimeFormatted)

        // 4. Nicht im Stundenplan vorhandenes Fach -> null
        val notFound = de.kjltowinkler.msapp.data.timetable.findNextLesson(
            subject = "Physik",
            today = thursday,
            now = evening,
            getLessonsForDay = getter
        )
        assertNull(notFound)
    }

    @Test
    fun testExamsRepositoryCountdownAndGrade() {
        val today = de.kjltowinkler.msapp.data.task.getTodayDate()
        val tomorrowIso = today.plusDays(1).toIsoString()
        val inThreeDaysIso = today.plusDays(3).toIsoString()
        val yesterdayIso = today.minusDays(1).toIsoString()

        assertEquals("Heute", de.kjltowinkler.msapp.data.exam.ExamsRepository.formatCountdownLabel(today.toIsoString()))
        assertEquals("Morgen", de.kjltowinkler.msapp.data.exam.ExamsRepository.formatCountdownLabel(tomorrowIso))
        assertEquals("in 3 Tagen", de.kjltowinkler.msapp.data.exam.ExamsRepository.formatCountdownLabel(inThreeDaysIso))
        assertEquals("Gestern", de.kjltowinkler.msapp.data.exam.ExamsRepository.formatCountdownLabel(yesterdayIso))

        de.kjltowinkler.msapp.data.exam.ExamsRepository.clearAndReset()
        val created = de.kjltowinkler.msapp.data.exam.ExamsRepository.addExam(
            subject = "Mathematik",
            title = "2. Klassenarbeit",
            description = "Quadratische Funktionen",
            date = inThreeDaysIso,
            time = "08:00",
            room = "B204"
        )
        assertEquals(1, de.kjltowinkler.msapp.data.exam.ExamsRepository.getUpcomingExams().size)
        assertEquals("Mathematik", created.subject)

        de.kjltowinkler.msapp.data.exam.ExamsRepository.updateGrade(created.id, "2+")
        val updated = de.kjltowinkler.msapp.data.exam.ExamsRepository.exams.firstOrNull { it.id == created.id }
        assertNotNull(updated)
        assertEquals("2+", updated.grade)

        de.kjltowinkler.msapp.data.exam.ExamsRepository.deleteExam(created.id)
        assertTrue(de.kjltowinkler.msapp.data.exam.ExamsRepository.exams.none { it.id == created.id })
    }
}