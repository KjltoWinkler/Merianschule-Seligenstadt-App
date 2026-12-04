package de.kjltowinkler.msapp.server.routes

import de.kjltowinkler.msapp.server.service.RmvTransitService
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

/**
 * ÖPNV- / RMV-Endpunkte für das Feature "Mein Schulweg".
 */
fun Route.transitRoutes() {
    route("/api/transit") {
        get("/stops") {
            val query = call.request.queryParameters["q"].orEmpty()
            val lat = call.request.queryParameters["lat"]?.toDoubleOrNull()
            val lon = call.request.queryParameters["lon"]?.toDoubleOrNull()
            val response = RmvTransitService.searchStops(query, lat, lon)
            call.respond(HttpStatusCode.OK, response)
        }

        get("/nearby") {
            val lat = call.request.queryParameters["lat"]?.toDoubleOrNull()
            val lon = call.request.queryParameters["lon"]?.toDoubleOrNull()
            val radius = call.request.queryParameters["radius"]?.toIntOrNull() ?: 2000
            if (lat == null || lon == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    de.kjltowinkler.msapp.data.schoolway.RmvStopSearchResponse(
                        success = false,
                        message = "Parameter lat und lon erforderlich."
                    )
                )
                return@get
            }
            val response = RmvTransitService.getNearbyStops(lat, lon, radius)
            call.respond(HttpStatusCode.OK, response)
        }

        get("/departures") {
            val stopId = call.request.queryParameters["stopId"]
            val stopName = call.request.queryParameters["stopName"].orEmpty()
            val destStopId = call.request.queryParameters["destStopId"]
            val destName = call.request.queryParameters["destName"]
            val line = call.request.queryParameters["line"]
            val duration = call.request.queryParameters["duration"]?.toIntOrNull() ?: 90
            val date = call.request.queryParameters["date"]?.takeIf { it.isNotBlank() }
            val time = call.request.queryParameters["time"]?.takeIf { it.isNotBlank() }
            val searchForArrival = call.request.queryParameters["searchForArrival"]?.toBooleanStrictOrNull() ?: false

            val response = RmvTransitService.getDepartures(
                stopId = stopId,
                stopName = stopName,
                destName = destName,
                lineFilter = line,
                durationMinutes = duration,
                date = date,
                time = time,
                destStopId = destStopId,
                searchForArrival = searchForArrival
            )
            call.respond(HttpStatusCode.OK, response)
        }

        get("/route") {
            val startStopId = call.request.queryParameters["startStopId"]
            val startStopName = call.request.queryParameters["startStopName"].orEmpty()
            val endStopId = call.request.queryParameters["endStopId"]
            val endStopName = call.request.queryParameters["endStopName"].orEmpty()
            val line = call.request.queryParameters["line"]

            val response = RmvTransitService.getBusRoute(
                startStopId = startStopId,
                startStopName = startStopName,
                endStopId = endStopId,
                endStopName = endStopName,
                lineFilter = line
            )
            call.respond(HttpStatusCode.OK, response)
        }
    }
}
