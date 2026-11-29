package de.kjltowinkler.msapp.data.schoolway

import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.SimpleTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
}
