package de.kjltowinkler.msapp.data.schoolway

import de.kjltowinkler.msapp.data.settings.SettingsRepository
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.substitution.SubstitutionRepository
import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.SimpleTime
import de.kjltowinkler.msapp.data.task.getCurrentTime
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.data.timetable.TimetableDay
import de.kjltowinkler.msapp.data.timetable.TimetableLesson
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay
import de.kjltowinkler.msapp.util.PlatformNotifier

/**
 * Berechnet aus Stundenplan, Vertretungsplan, Gehzeit, Morgenroutine und RMV-Echtzeitdaten
 * den konkreten morgendlichen Schulweg-Plan ("Wann aufstehen?", "Wann losgehen?", "Nächster Bus").
 */
object SchoolWayPlanner {

    private const val KEY_LAST_DELAY_ALERT = "schoolway_last_delay_alert"
    private const val KEY_LAST_RELAXED_DISMISSAL = "schoolway_last_relaxed_dismissal"
    private const val DEFAULT_ESTIMATED_RIDE_MINUTES = 15

    private data class FirstLessonInfo(
        val targetDay: TimetableDay,
        val isToday: Boolean,
        val targetDayLabel: String,
        val firstLessonStartTime: String,
        val firstLessonSubject: String,
        val firstLessonMinutes: Int,
        val isFirstPeriodCancelled: Boolean
    )

    private fun resolveFirstLessonInfo(
        today: SimpleDate,
        now: SimpleTime
    ): FirstLessonInfo {
        val targetDay = getInitialTimetableDay(today = today, now = now)
        val todayDay = mapDayOfWeekToTimetableDay(today.dayOfWeek)
        val isToday = (targetDay == todayDay)
        val targetDayLabel = if (isToday) "Heute" else "Morgen (${targetDay.shortName})"

        val lessons = TimetableRepository.getLessonsForDay(targetDay).sortedBy { it.periodNumber }
        val userClass = TimetableRepository.getEffectiveUserClass()
        val substitutions = SubstitutionRepository.getInitialOrCachedEntries()

        val cancelledPeriods = findCancelledPeriodsForDay(
            substitutions = substitutions,
            userClass = userClass,
            targetDay = targetDay
        )

        val firstRawLesson = lessons.firstOrNull()
        val firstActiveLesson = lessons.firstOrNull { it.periodNumber !in cancelledPeriods } ?: firstRawLesson

        val isFirstPeriodCancelled = firstRawLesson != null &&
            firstActiveLesson != null &&
            firstRawLesson.periodNumber != firstActiveLesson.periodNumber

        val firstLessonStartTime = firstActiveLesson?.timeRange
            ?.substringBefore("-")
            ?.trim()
            ?.takeIf { parseMinutes(it) != null }
            ?: "08:00"

        val firstLessonSubject = firstActiveLesson?.let {
            TimetableRepository.resolveSubjectName(it.subject)
        } ?: "Unterricht"

        val firstLessonMinutes = parseMinutes(firstLessonStartTime) ?: (8 * 60)

        return FirstLessonInfo(
            targetDay = targetDay,
            isToday = isToday,
            targetDayLabel = targetDayLabel,
            firstLessonStartTime = firstLessonStartTime,
            firstLessonSubject = firstLessonSubject,
            firstLessonMinutes = firstLessonMinutes,
            isFirstPeriodCancelled = isFirstPeriodCancelled
        )
    }

    /**
     * Liefert (YYYY-MM-DD, HH:MM) für die RMV-Abfrage, wenn für einen zukünftigen Schultag
     * (z.B. abends für morgen früh) oder sehr früh am Morgen geplant wird.
     * Gibt null zurück, wenn Live-Abfahrten ab jetzt abgefragt werden sollen.
     */
    fun getTargetMorningQueryDateTime(
        today: SimpleDate = getTodayDate(),
        now: SimpleTime = getCurrentTime()
    ): Pair<String, String>? {
        val info = resolveFirstLessonInfo(today = today, now = now)
        val nowMinutes = now.hour * 60 + now.minute

        if (info.isToday && nowMinutes >= info.firstLessonMinutes - 120) {
            return null
        }

        val targetDate = if (info.isToday) {
            today
        } else {
            val targetDow = mapTimetableDayToDayOfWeek(info.targetDay)
            val daysAhead = ((targetDow - today.dayOfWeek) + 7) % 7
            today.plusDays(if (daysAhead == 0) 7 else daysAhead)
        }
        return targetDate.toIsoString() to info.firstLessonStartTime
    }

    /**
     * Liefert (YYYY-MM-DD, HH:MM) für die RMV-Abfrage einer beliebigen Unterrichts-Startzeit
     * (z.B. 07:40, 08:30, 09:35) am nächsten relevanten Schultag.
     */
    fun getQueryDateTimeForStartTime(
        startTime: String,
        today: SimpleDate = getTodayDate(),
        now: SimpleTime = getCurrentTime()
    ): Pair<String, String> {
        val info = resolveFirstLessonInfo(today = today, now = now)
        val targetDate = if (info.isToday) {
            today
        } else {
            val targetDow = mapTimetableDayToDayOfWeek(info.targetDay)
            val daysAhead = ((targetDow - today.dayOfWeek) + 7) % 7
            today.plusDays(if (daysAhead == 0) 7 else daysAhead)
        }
        val startMinutes = parseMinutes(startTime) ?: (8 * 60)
        return targetDate.toIsoString() to formatMinutes(startMinutes)
    }

    /**
     * Liefert alle im Stundenplan vorkommenden morgendlichen Unterrichts-Startzeiten
     * als Liste von (startTime, label), z.B. ("07:40", "1. Std. (07:40)").
     */
    fun getAvailableMorningStartTimes(): List<Pair<String, String>> {
        val byStartTime = linkedMapOf<String, Int>()
        TimetableDay.entries.forEach { day ->
            TimetableRepository.getLessonsForDay(day).forEach { lesson ->
                val start = lesson.timeRange.substringBefore("-").trim()
                val mins = parseMinutes(start) ?: return@forEach
                if (mins < 12 * 60 && start !in byStartTime) {
                    byStartTime[start] = lesson.periodNumber
                }
            }
        }
        if (byStartTime.isEmpty()) {
            return listOf(
                "07:40" to "1. Std. (07:40)",
                "08:30" to "2. Std. (08:30)",
                "09:35" to "3. Std. (09:35)"
            )
        }
        return byStartTime.entries
            .sortedBy { parseMinutes(it.key) ?: Int.MAX_VALUE }
            .map { (start, period) -> start to "$period. Std. ($start)" }
    }

    fun calculateMorningPlan(
        config: SchoolWayConfig = SchoolWayRepository.currentConfig,
        departures: List<RmvDepartureDto> = SchoolWayRepository.liveDepartures,
        today: SimpleDate = getTodayDate(),
        now: SimpleTime = getCurrentTime()
    ): SchoolWayMorningPlan {
        val info = resolveFirstLessonInfo(today = today, now = now)
        val isToday = info.isToday
        val targetDayLabel = info.targetDayLabel
        val firstLessonStartTime = info.firstLessonStartTime
        val firstLessonSubject = info.firstLessonSubject
        val isFirstPeriodCancelled = info.isFirstPeriodCancelled
        val firstLessonMinutes = info.firstLessonMinutes
        val nowMinutes = now.hour * 60 + now.minute

        val preferredForStart = config.preferredBusTimesByStart[firstLessonStartTime] ?: config.preferredBusTime
        val recommendedBus = selectBestBus(
            departures = departures,
            firstLessonMinutes = firstLessonMinutes,
            arrivalBufferMinutes = config.arrivalBufferMinutes,
            nowMinutes = if (isToday) nowMinutes else null,
            isToday = isToday,
            preferredBusTime = preferredForStart
        )

        val busDepMinutes = recommendedBus?.let { parseMinutes(it.effectiveTime) }
        val leaveMinutes = busDepMinutes?.let { (it - config.walkingMinutes).mod(24 * 60) }
        val wakeUpMinutes = leaveMinutes?.let { (it - config.morningRoutineMinutes).mod(24 * 60) }

        val minutesUntilBus = if (isToday && busDepMinutes != null) {
            (busDepMinutes - nowMinutes).takeIf { it >= -2 }?.coerceAtLeast(0)
        } else {
            null
        }

        val minutesUntilLeave = if (isToday && leaveMinutes != null) {
            (leaveMinutes - nowMinutes).takeIf { it >= -2 }?.coerceAtLeast(0)
        } else {
            null
        }

        val delayMinutes = recommendedBus?.delayMinutes ?: 0
        val isCancelled = recommendedBus?.cancelled == true
        val hasDelay = delayMinutes > 0 || isCancelled

        val statusMessage = when {
            recommendedBus == null -> "Keine Live-Abfahrten geladen"
            isCancelled -> "Bus ${recommendedBus.line} (${recommendedBus.plannedTime}) fällt aus!"
            delayMinutes > 0 -> "+$delayMinutes Min. Verspätung (${recommendedBus.line})"
            else -> "Pünktlich (${recommendedBus.line})"
        }

        return SchoolWayMorningPlan(
            targetDayLabel = targetDayLabel,
            firstLessonStartTime = firstLessonStartTime,
            firstLessonSubject = firstLessonSubject,
            isFirstPeriodCancelled = isFirstPeriodCancelled,
            recommendedBus = recommendedBus,
            leaveHomeTime = leaveMinutes?.let { formatMinutes(it) },
            wakeUpTime = wakeUpMinutes?.let { formatMinutes(it) },
            minutesUntilBus = minutesUntilBus,
            minutesUntilLeave = minutesUntilLeave,
            hasDelay = hasDelay,
            delayMinutes = delayMinutes,
            isCancelled = isCancelled,
            statusMessage = statusMessage
        )
    }

    /**
     * Prüft nach einem RMV-Refresh, ob eine relevante Verspätung oder ein Ausfall vorliegt,
     * und sendet bei aktivierten Verspätungs-Warnungen eine Benachrichtigung.
     */
    fun checkAndNotifyDelays(
        departures: List<RmvDepartureDto> = SchoolWayRepository.liveDepartures,
        today: SimpleDate = getTodayDate()
    ) {
        if (!SettingsRepository.settings.schoolWayEnabled || !SettingsRepository.settings.delayWarningsEnabled) return
        val relevant = departures.firstOrNull { !it.cancelled } ?: departures.firstOrNull() ?: return
        val delayedOrCancelled = departures.firstOrNull { it.cancelled || it.delayMinutes >= 3 } ?: return

        // Nur benachrichtigen, wenn der relevante nächste Bus betroffen ist
        if (delayedOrCancelled != relevant && !relevant.cancelled && relevant.delayMinutes < 3) return

        val alertKey = "${today.year}-${today.monthNumber}-${today.dayOfMonth}_${delayedOrCancelled.line}_${delayedOrCancelled.plannedTime}_${delayedOrCancelled.delayMinutes}_${delayedOrCancelled.cancelled}"
        val lastAlert = PlatformStorage.getString(KEY_LAST_DELAY_ALERT)
        if (lastAlert == alertKey) return

        PlatformStorage.setString(KEY_LAST_DELAY_ALERT, alertKey)

        val title = if (delayedOrCancelled.cancelled) {
            "Bus ${delayedOrCancelled.line} fällt aus!"
        } else {
            "Bus ${delayedOrCancelled.line}: +${delayedOrCancelled.delayMinutes} Min. Verspätung"
        }
        val summary = if (delayedOrCancelled.cancelled) {
            "Abfahrt ${delayedOrCancelled.plannedTime} ab ${delayedOrCancelled.stopName} entfällt."
        } else {
            "Neue Abfahrt: ${delayedOrCancelled.effectiveTime} Uhr (planmäßig ${delayedOrCancelled.plannedTime} Uhr)."
        }

        PlatformNotifier.sendNotification(
            title = title,
            summary = summary,
            details = listOf(
                "Haltestelle: ${delayedOrCancelled.stopName}",
                "Richtung: ${delayedOrCancelled.direction}",
                if (delayedOrCancelled.cancelled) "Bitte auf den nächsten Bus ausweichen."
                else "Gehzeit: ${SchoolWayRepository.currentConfig.walkingMinutes} Min. einplanen."
            )
        )
    }

    /**
     * Prüft rund um den heutigen Schulschluss, wann der nächste erreichbare Bus abfährt
     * und sendet bei aktiviertem „Entspannter Schulschluss“ einen smarten Gehzeit-Hinweis.
     */
    fun checkAndNotifyRelaxedDismissal(
        departures: List<RmvDepartureDto> = SchoolWayRepository.liveDepartures,
        today: SimpleDate = getTodayDate(),
        now: SimpleTime = getCurrentTime()
    ) {
        val settings = SettingsRepository.settings
        if (!settings.schoolWayEnabled || !settings.relaxedDismissalEnabled) return

        val todayDay = mapDayOfWeekToTimetableDay(today.dayOfWeek) ?: return
        val lessons = TimetableRepository.getLessonsForDay(todayDay).sortedBy { it.periodNumber }
        if (lessons.isEmpty()) return

        val userClass = TimetableRepository.getEffectiveUserClass()
        val substitutions = SubstitutionRepository.getInitialOrCachedEntries()
        val cancelledPeriods = findCancelledPeriodsForDay(
            substitutions = substitutions,
            userClass = userClass,
            targetDay = todayDay
        )

        val lastActiveLesson = lessons.lastOrNull { it.periodNumber !in cancelledPeriods } ?: return
        val endTimeStr = lastActiveLesson.timeRange.substringAfter("-").trim()
        val lastLessonEndMinutes = parseMinutes(endTimeStr) ?: return
        val nowMinutes = now.hour * 60 + now.minute

        // Nur im Zeitfenster rund um den Schulschluss (20 Min. vorher bis 25 Min. danach) benachrichtigen
        if (nowMinutes !in (lastLessonEndMinutes - 20)..(lastLessonEndMinutes + 25)) return

        val config = SchoolWayRepository.currentConfig
        val earliestReachable = maxOf(lastLessonEndMinutes, nowMinutes) + config.walkingMinutes
        val nextBus = departures
            .filter { !it.cancelled }
            .mapNotNull { dep ->
                val depMin = parseMinutes(dep.effectiveTime) ?: return@mapNotNull null
                if (depMin >= earliestReachable) dep to depMin else null
            }
            .minByOrNull { it.second }
            ?: return

        val (bus, busMinutes) = nextBus
        val leaveSchoolMinutes = busMinutes - config.walkingMinutes
        val bufferMinutes = leaveSchoolMinutes - lastLessonEndMinutes

        val alertKey = "${today.year}-${today.monthNumber}-${today.dayOfMonth}_${bus.line}_${bus.plannedTime}_${bus.delayMinutes}"
        if (PlatformStorage.getString(KEY_LAST_RELAXED_DISMISSAL) == alertKey) return
        PlatformStorage.setString(KEY_LAST_RELAXED_DISMISSAL, alertKey)

        val delaySuffix = if (bus.delayMinutes > 0) " (+${bus.delayMinutes} Min.)" else ""
        val title = if (bufferMinutes >= 5) {
            "Entspannter Schulschluss"
        } else {
            "Bus nach Schulschluss: ${bus.line} um ${bus.effectiveTime} Uhr"
        }
        val summary = if (bufferMinutes >= 5) {
            "Bus ${bus.line} fährt um ${bus.effectiveTime} Uhr$delaySuffix (${bufferMinutes} Min. Zeit nach dem Gong)."
        } else {
            "Direkt nach Schulschluss ($endTimeStr Uhr) losgehen (${config.walkingMinutes} Min. Fußweg)."
        }

        PlatformNotifier.sendNotification(
            title = title,
            summary = summary,
            details = listOf(
                "Schulende: $endTimeStr Uhr (${TimetableRepository.resolveSubjectName(lastActiveLesson.subject)})",
                "Abfahrt ab ${bus.stopName}: ${bus.effectiveTime} Uhr$delaySuffix",
                "Spätestens um ${formatMinutes(leaveSchoolMinutes)} Uhr losgehen."
            )
        )
    }

    /**
     * Liefert alle nicht-ausgefallenen Busse aus [departures], die den Schüler rechtzeitig
     * zu [startTime] (inkl. Ankunftspuffer) zur Schule bringen, aufsteigend sortiert.
     */
    fun getPunctualBusesForStartTime(
        startTime: String,
        config: SchoolWayConfig = SchoolWayRepository.currentConfig,
        departures: List<RmvDepartureDto> = SchoolWayRepository.liveDepartures
    ): List<RmvDepartureDto> {
        if (departures.isEmpty()) return emptyList()
        val startMinutes = parseMinutes(startTime) ?: return emptyList()
        val targetArrivalMinutes = startMinutes - config.arrivalBufferMinutes
        return departures
            .filter { dep ->
                if (dep.cancelled) return@filter false
                val depMin = parseMinutes(dep.effectiveTime) ?: return@filter false
                val arrMin = dep.arrivalTimeAtSchool?.let { parseMinutes(it) }
                    ?: (depMin + (dep.tripDurationMinutes ?: DEFAULT_ESTIMATED_RIDE_MINUTES))
                arrMin <= targetArrivalMinutes
            }
            .distinctBy { it.plannedTime }
            .sortedBy { parseMinutes(it.effectiveTime) ?: Int.MAX_VALUE }
    }

    /**
     * Liefert alle nicht-ausgefallenen Busse aus [departures], die den Schüler rechtzeitig
     * zum nächsten Unterrichtsbeginn (inkl. Ankunftspuffer) zur Schule bringen, aufsteigend sortiert.
     */
    fun getPunctualMorningBuses(
        config: SchoolWayConfig = SchoolWayRepository.currentConfig,
        departures: List<RmvDepartureDto> = SchoolWayRepository.liveDepartures,
        today: SimpleDate = getTodayDate(),
        now: SimpleTime = getCurrentTime()
    ): List<RmvDepartureDto> {
        val info = resolveFirstLessonInfo(today = today, now = now)
        return getPunctualBusesForStartTime(
            startTime = info.firstLessonStartTime,
            config = config,
            departures = departures
        )
    }

    private fun selectBestBus(
        departures: List<RmvDepartureDto>,
        firstLessonMinutes: Int,
        arrivalBufferMinutes: Int,
        nowMinutes: Int?,
        isToday: Boolean,
        preferredBusTime: String? = null
    ): RmvDepartureDto? {
        if (departures.isEmpty()) return null

        val upcoming = if (nowMinutes != null) {
            departures.filter {
                val depMin = parseMinutes(it.effectiveTime) ?: return@filter false
                depMin >= nowMinutes - 1
            }
        } else {
            departures
        }

        val candidates = if (isToday) {
            upcoming.ifEmpty { departures }
        } else {
            // Für einen zukünftigen Schultag (z.B. abends für morgen früh) nur Abfahrten
            // vor Unterrichtsbeginn berücksichtigen, nie späte Abendbusse von heute.
            upcoming.filter { dep ->
                val depMin = parseMinutes(dep.effectiveTime) ?: return@filter false
                depMin <= firstLessonMinutes
            }
        }
        if (candidates.isEmpty()) return null

        val activeCandidates = candidates.filter { !it.cancelled }.ifEmpty { candidates }

        val targetArrivalMinutes = firstLessonMinutes - arrivalBufferMinutes
        val punctualCandidates = activeCandidates.filter { dep ->
            val depMin = parseMinutes(dep.effectiveTime) ?: return@filter false
            val arrMin = dep.arrivalTimeAtSchool?.let { parseMinutes(it) }
                ?: (depMin + (dep.tripDurationMinutes ?: DEFAULT_ESTIMATED_RIDE_MINUTES))
            arrMin <= targetArrivalMinutes
        }

        val cleanPreferred = preferredBusTime?.trim()?.takeIf { it.isNotBlank() }
        if (cleanPreferred != null) {
            val preferredPunctual = punctualCandidates.firstOrNull {
                it.plannedTime == cleanPreferred || it.effectiveTime == cleanPreferred
            }
            if (preferredPunctual != null) return preferredPunctual
        }

        val bestForSchoolStart = punctualCandidates
            .maxByOrNull { parseMinutes(it.effectiveTime) ?: 0 }

        if (bestForSchoolStart != null) return bestForSchoolStart

        return if (isToday) {
            activeCandidates.firstOrNull()
        } else {
            activeCandidates
                .filter { (parseMinutes(it.effectiveTime) ?: Int.MAX_VALUE) < firstLessonMinutes }
                .maxByOrNull { parseMinutes(it.effectiveTime) ?: 0 }
        }
    }

    private fun findCancelledPeriodsForDay(
        substitutions: List<SubstitutionEntry>,
        userClass: String,
        targetDay: TimetableDay
    ): Set<Int> {
        val result = mutableSetOf<Int>()
        for (entry in substitutions) {
            val matchesClass = entry.className.contains(userClass, ignoreCase = true) ||
                userClass.contains(entry.className, ignoreCase = true)
            if (!matchesClass) continue

            val matchesDay = (entry.date.isBlank() && entry.dayLabel.isBlank()) ||
                entry.dayLabel.contains(targetDay.displayName, ignoreCase = true) ||
                entry.dayLabel.contains(targetDay.shortName, ignoreCase = true) ||
                entry.date.contains(targetDay.displayName, ignoreCase = true) ||
                entry.date.contains(targetDay.shortName, ignoreCase = true)
            if (!matchesDay) continue

            val isCancellation = entry.type.contains("Entfall", ignoreCase = true) ||
                entry.details.contains("fällt aus", ignoreCase = true) ||
                entry.details.contains("Entfall", ignoreCase = true) ||
                entry.details.contains("Freistunde", ignoreCase = true)
            if (!isCancellation) continue

            val rangeMatch = Regex("""(\d+)\s*[-–]\s*(\d+)""").find(entry.period)
            if (rangeMatch != null) {
                val start = rangeMatch.groupValues[1].toIntOrNull()
                val end = rangeMatch.groupValues[2].toIntOrNull()
                if (start != null && end != null && start <= end) {
                    for (p in start..end) result.add(p)
                }
            } else {
                Regex("""\d+""").findAll(entry.period).forEach { m ->
                    m.value.toIntOrNull()?.let { result.add(it) }
                }
            }
        }
        return result
    }

    private fun mapDayOfWeekToTimetableDay(dayOfWeek: Int): TimetableDay? {
        return when (dayOfWeek) {
            1 -> TimetableDay.MONTAG
            2 -> TimetableDay.DIENSTAG
            3 -> TimetableDay.MITTWOCH
            4 -> TimetableDay.DONNERSTAG
            5 -> TimetableDay.FREITAG
            else -> null
        }
    }

    private fun mapTimetableDayToDayOfWeek(day: TimetableDay): Int {
        return when (day) {
            TimetableDay.MONTAG -> 1
            TimetableDay.DIENSTAG -> 2
            TimetableDay.MITTWOCH -> 3
            TimetableDay.DONNERSTAG -> 4
            TimetableDay.FREITAG -> 5
        }
    }

    fun parseMinutes(timeText: String): Int? {
        val clean = timeText.trim()
        val match = Regex("""(\d{1,2}):(\d{2})""").find(clean) ?: return null
        val h = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatMinutes(totalMinutes: Int): String {
        val norm = totalMinutes.mod(24 * 60)
        val h = (norm / 60).toString().padStart(2, '0')
        val m = (norm % 60).toString().padStart(2, '0')
        return "$h:$m"
    }
}
