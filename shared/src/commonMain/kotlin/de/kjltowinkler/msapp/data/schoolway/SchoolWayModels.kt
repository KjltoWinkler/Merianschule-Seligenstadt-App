package de.kjltowinkler.msapp.data.schoolway

import kotlinx.serialization.Serializable

/**
 * Repräsentiert eine RMV-Haltestelle aus der Haltestellensuche (`location.name`).
 */
@Serializable
data class RmvStopDto(
    val id: String,
    val extId: String = "",
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val distanceMeters: Int? = null,
    val products: List<String> = emptyList()
)

/**
 * Antwort des Backend-Endpunkts `/api/transit/stops`.
 */
@Serializable
data class RmvStopSearchResponse(
    val success: Boolean,
    val source: String = "fallback_schedule",
    val stops: List<RmvStopDto> = emptyList(),
    val message: String? = null
)

/**
 * Einzelne Bus-/Bahn-Abfahrt inklusive Echtzeit-Verspätung und Ausfallstatus.
 */
@Serializable
data class RmvDepartureDto(
    val line: String,
    val direction: String,
    val plannedTime: String,
    val realtimeTime: String? = null,
    val delayMinutes: Int = 0,
    val cancelled: Boolean = false,
    val platform: String? = null,
    val stopName: String = "",
    val arrivalTimeAtSchool: String? = null,
    val tripDurationMinutes: Int? = null
) {
    val effectiveTime: String
        get() = realtimeTime?.takeIf { it.isNotBlank() } ?: plannedTime
}

/**
 * Antwort des Backend-Endpunkts `/api/transit/departures`.
 */
@Serializable
data class RmvDeparturesResponse(
    val success: Boolean,
    val source: String = "fallback_schedule",
    val stopName: String = "",
    val stopId: String = "",
    val departures: List<RmvDepartureDto> = emptyList(),
    val message: String? = null
)

/**
 * Einzelner Wegpunkt (Haltestelle oder Koordinatenpunkt) entlang einer Busroute.
 */
@Serializable
data class RmvRoutePointDto(
    val lat: Double,
    val lon: Double,
    val name: String? = null
)

/**
 * Antwort des Backend-Endpunkts `/api/transit/route`.
 */
@Serializable
data class RmvBusRouteResponse(
    val success: Boolean,
    val source: String = "fallback",
    val line: String? = null,
    val startStop: RmvStopDto? = null,
    val endStop: RmvStopDto? = null,
    val waypoints: List<RmvRoutePointDto> = emptyList(),
    val isExactPolyline: Boolean = false,
    val message: String? = null
)

/**
 * Berechneter morgendlicher Schulweg-Plan inklusive Aufsteh- und Losgehzeit.
 */
data class SchoolWayMorningPlan(
    val targetDayLabel: String,
    val firstLessonStartTime: String,
    val firstLessonSubject: String,
    val isFirstPeriodCancelled: Boolean,
    val recommendedBus: RmvDepartureDto?,
    val leaveHomeTime: String?,
    val wakeUpTime: String?,
    val minutesUntilBus: Int?,
    val minutesUntilLeave: Int?,
    val hasDelay: Boolean,
    val delayMinutes: Int,
    val isCancelled: Boolean,
    val statusMessage: String
)
