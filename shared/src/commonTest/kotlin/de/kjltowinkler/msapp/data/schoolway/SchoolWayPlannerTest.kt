package de.kjltowinkler.msapp.data.schoolway

import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.SimpleTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchoolWayPlannerTest {

    @Test
    fun calculatesWakeUpAndLeaveTimeWithDelay() {
        val config = SchoolWayConfig(
            morningStartStop = "Mainhausen-Zellhausen Wiesenstraße",
            morningEndStop = "Seligenstadt Würzburger Straße (Kleingärten)",
            walkingMinutes = 5,
            morningRoutineMinutes = 45,
            arrivalBufferMinutes = 5,
            busLine = "OF-85"
        )
        val departures = listOf(
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:32",
                realtimeTime = "07:36",
                delayMinutes = 4,
                cancelled = false,
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:50"
            )
        )

        val plan = SchoolWayPlanner.calculateMorningPlan(
            config = config,
            departures = departures,
            today = SimpleDate(year = 2026, monthNumber = 11, dayOfMonth = 30), // Montag
            now = SimpleTime(hour = 6, minute = 30)
        )

        assertEquals("07:36", plan.recommendedBus?.effectiveTime)
        assertEquals("07:31", plan.leaveHomeTime)
        assertEquals("06:46", plan.wakeUpTime)
        assertTrue(plan.hasDelay)
        assertEquals(4, plan.delayMinutes)
        assertFalse(plan.isCancelled)
    }

    @Test
    fun eveningPlanIgnoresTodaysEveningBusesForTomorrowMorning() {
        val config = SchoolWayConfig(
            walkingMinutes = 5,
            morningRoutineMinutes = 20,
            arrivalBufferMinutes = 10,
            busLine = "OF-85"
        )
        val eveningDepartures = listOf(
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "20:59",
                realtimeTime = null,
                delayMinutes = 0,
                cancelled = false,
                stopName = "Mainhausen-Zellhausen Wiesenstraße"
            )
        )

        val plan = SchoolWayPlanner.calculateMorningPlan(
            config = config,
            departures = eveningDepartures,
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1), // Dienstag
            now = SimpleTime(hour = 20, minute = 57)
        )

        assertNull(plan.recommendedBus)
        assertNull(plan.leaveHomeTime)
        assertNull(plan.wakeUpTime)
    }

    @Test
    fun eveningPlanSelectsTomorrowMorningBusWhenMorningDeparturesLoaded() {
        val config = SchoolWayConfig(
            walkingMinutes = 5,
            morningRoutineMinutes = 20,
            arrivalBufferMinutes = 10,
            busLine = "OF-85"
        )
        val morningDepartures = listOf(
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:12",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:26"
            ),
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:42",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:56"
            ),
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "08:12",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "08:26"
            )
        )

        val plan = SchoolWayPlanner.calculateMorningPlan(
            config = config,
            departures = morningDepartures,
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1), // Dienstag
            now = SimpleTime(hour = 20, minute = 57)
        )

        assertEquals("07:12", plan.recommendedBus?.effectiveTime)
        assertEquals("07:07", plan.leaveHomeTime)
        assertEquals("06:47", plan.wakeUpTime)

        val queryDateTime = SchoolWayPlanner.getTargetMorningQueryDateTime(
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1),
            now = SimpleTime(hour = 20, minute = 57)
        )
        assertNotNull(queryDateTime)
        assertEquals("2026-12-02", queryDateTime.first)
    }

    @Test
    fun preferredBusTimeSelectsChosenPunctualBusAndFiltersLateOnes() {
        val departures = listOf(
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:01",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:15"
            ),
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:12",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:26"
            ),
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "08:01",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "08:15"
            )
        )

        val baseConfig = SchoolWayConfig(
            walkingMinutes = 5,
            morningRoutineMinutes = 20,
            arrivalBufferMinutes = 10,
            busLine = "OF-85"
        )

        val punctual = SchoolWayPlanner.getPunctualMorningBuses(
            config = baseConfig,
            departures = departures,
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1),
            now = SimpleTime(hour = 20, minute = 57)
        )
        assertEquals(listOf("07:01", "07:12"), punctual.map { it.plannedTime })

        val chosenPlan = SchoolWayPlanner.calculateMorningPlan(
            config = baseConfig.copy(preferredBusTime = "07:01"),
            departures = departures,
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1),
            now = SimpleTime(hour = 20, minute = 57)
        )
        assertEquals("07:01", chosenPlan.recommendedBus?.effectiveTime)
        assertEquals("06:56", chosenPlan.leaveHomeTime)
        assertEquals("06:36", chosenPlan.wakeUpTime)

        // Wenn ein zu später Bus gewählt wäre, wird automatisch ein pünktlicher gewählt
        val lateFallbackPlan = SchoolWayPlanner.calculateMorningPlan(
            config = baseConfig.copy(preferredBusTime = "08:01"),
            departures = departures,
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1),
            now = SimpleTime(hour = 20, minute = 57)
        )
        assertEquals("07:12", lateFallbackPlan.recommendedBus?.effectiveTime)
    }

    @Test
    fun perStartTimePreferencesSelectMatchingBusForLessonStart() {
        val departures = listOf(
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:01",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:15"
            ),
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "07:12",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "07:26"
            ),
            RmvDepartureDto(
                line = "OF-85",
                direction = "Seligenstadt",
                plannedTime = "08:01",
                stopName = "Mainhausen-Zellhausen Wiesenstraße",
                arrivalTimeAtSchool = "08:15"
            )
        )

        val config = SchoolWayConfig(
            walkingMinutes = 5,
            morningRoutineMinutes = 20,
            arrivalBufferMinutes = 10,
            busLine = "OF-85",
            preferredBusTimesByStart = mapOf(
                "08:00" to "07:01",
                "08:30" to "08:01"
            )
        )

        // Für Unterrichtsbeginn 08:00 wird der Eintrag für 08:00 (07:01) gewählt
        val plan0800 = SchoolWayPlanner.calculateMorningPlan(
            config = config,
            departures = departures,
            today = SimpleDate(year = 2026, monthNumber = 12, dayOfMonth = 1),
            now = SimpleTime(hour = 20, minute = 57)
        )
        assertEquals("07:01", plan0800.recommendedBus?.effectiveTime)

        // getPunctualBusesForStartTime liefert für 08:30 auch den 08:01-Bus, für 08:00 aber nicht
        assertEquals(
            listOf("07:01", "07:12"),
            SchoolWayPlanner.getPunctualBusesForStartTime("08:00", config, departures).map { it.plannedTime }
        )
        assertEquals(
            listOf("07:01", "07:12", "08:01"),
            SchoolWayPlanner.getPunctualBusesForStartTime("08:30", config, departures).map { it.plannedTime }
        )
    }
}
