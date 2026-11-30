package de.kjltowinkler.msapp.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.backend.createPlatformHttpClient
import de.kjltowinkler.msapp.data.schoolway.SchoolWayPlanner
import de.kjltowinkler.msapp.data.schoolway.SchoolWayRepository
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.util.GeoPoint
import de.kjltowinkler.msapp.util.PlatformLocationProvider
import de.kjltowinkler.msapp.util.decodeBytesToImageBitmap
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.ic_arrow_back
import org.jetbrains.compose.resources.painterResource
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

private object MapboxTileCache {
    const val MAPBOX_PUBLIC_TOKEN =
        "pk.eyJ1Ijoic3cxMTA4MjkxMSIsImEiOiJjbXgyZDN4Zm4xaWZ5MnpyM2ptb3Y1Z3NvIn0.v4t89pzif8sJDm-oWA8k9w"
    private const val RMV_BASE_URL = "https://www.rmv.de/hapi"
    private const val RMV_FALLBACK_KEY = "afaf1ef1-1fc8-4654-b90a-45d583ee7985"
    private val cache = mutableMapOf<String, ImageBitmap>()
    private val routeCache = mutableMapOf<String, List<GeoPoint>>()
    private val geoCache = mutableMapOf<String, GeoPoint>()
    private val client by lazy { createPlatformHttpClient() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun getCached(key: String): ImageBitmap? = cache[key]

    suspend fun getTile(z: Int, x: Int, y: Int, isDark: Boolean): Pair<ImageBitmap?, String?> {
        val styleId = if (isDark) "dark-v11" else "streets-v12"
        val key = "$styleId/$z/$x/$y"
        cache[key]?.let { return it to null }
        return runCatching {
            val url = "https://api.mapbox.com/styles/v1/mapbox/$styleId/tiles/256/$z/$x/$y@2x?access_token=$MAPBOX_PUBLIC_TOKEN"
            val response = client.get(url) {
                header("User-Agent", "MerianschuleSeligenstadtApp/1.0")
            }
            if (response.status.value !in 200..299) {
                return null to "Mapbox HTTP ${response.status.value}"
            }
            val bytes = response.readRawBytes()
            val bmp = decodeBytesToImageBitmap(bytes)
            if (bmp != null) {
                if (cache.size > 120) cache.clear()
                cache[key] = bmp
                bmp to null
            } else {
                null to "Tile-Dekodierung fehlgeschlagen"
            }
        }.getOrElse { err ->
            null to (err.message ?: "Netzwerkfehler")
        }
    }

    suspend fun geocodeStop(stopName: String, proximityLat: Double = 50.03, proximityLon: Double = 8.97): GeoPoint? {
        val clean = stopName.trim()
        if (clean.isBlank()) return null
        geoCache[clean.lowercase()]?.let { return it }

        // 1. Haltestellen-API (exakter Name bevorzugt)
        val firstResults = BackendApiClient.searchTransitStops(clean, proximityLat, proximityLon)
            .getOrNull()?.stops.orEmpty().filter { it.lat != null && it.lon != null }
        val exactMatch = firstResults.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: firstResults.firstOrNull()
        if (exactMatch != null) {
            val pt = GeoPoint(exactMatch.lat!!, exactMatch.lon!!)
            geoCache[clean.lowercase()] = pt
            return pt
        }

        // 2. Falls Ortsteil vorangestellt ist (z.B. "Mainhausen-Zellhausen Wiesenstraße" -> "Wiesenstraße")
        val shortPart = clean.substringAfter(" ", "").trim()
        if (shortPart.length >= 3) {
            val shortResults = BackendApiClient.searchTransitStops(shortPart, proximityLat, proximityLon)
                .getOrNull()?.stops.orEmpty().filter { it.lat != null && it.lon != null }
            val shortMatch = shortResults.firstOrNull { it.name.contains(shortPart, ignoreCase = true) }
                ?: shortResults.firstOrNull()
            if (shortMatch != null) {
                val pt = GeoPoint(shortMatch.lat!!, shortMatch.lon!!)
                geoCache[clean.lowercase()] = pt
                return pt
            }
        }

        // 3. Mapbox Geocoding API als präziser Straßen-/Orts-Fallback
        return runCatching {
            val encoded = clean.encodeURLParameter()
            val url = "https://api.mapbox.com/geocoding/v5/mapbox.places/$encoded.json?proximity=$proximityLon,$proximityLat&country=de&limit=1&access_token=$MAPBOX_PUBLIC_TOKEN"
            val body = client.get(url).bodyAsText()
            val root = json.parseToJsonElement(body).jsonObject
            val coords = root["features"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("center")?.jsonArray
            val lon = coords?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
            val lat = coords?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
            if (lat != null && lon != null) {
                val pt = GeoPoint(lat, lon)
                geoCache[clean.lowercase()] = pt
                pt
            } else null
        }.getOrNull()
    }

    suspend fun fetchDrivingRoute(waypoints: List<GeoPoint>): List<GeoPoint> {
        if (waypoints.size < 2) return waypoints
        // Mapbox Directions unterstützt maximal 25 Wegpunkte pro Anfrage
        val sampled = if (waypoints.size <= 25) {
            waypoints
        } else {
            val step = (waypoints.size - 1).toDouble() / 24.0
            (0 until 24).map { i -> waypoints[(i * step).toInt()] } + waypoints.last()
        }
        val key = sampled.joinToString(";") { "${it.lat},${it.lon}" }
        routeCache[key]?.let { return it }

        return runCatching {
            val coordsParam = sampled.joinToString(";") { "${it.lon},${it.lat}" }
            val url = "https://api.mapbox.com/directions/v5/mapbox/driving/$coordsParam?geometries=geojson&overview=full&access_token=$MAPBOX_PUBLIC_TOKEN"
            val body = client.get(url).bodyAsText()
            val root = json.parseToJsonElement(body).jsonObject
            val coords = root["routes"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("geometry")?.jsonObject
                ?.get("coordinates")?.jsonArray
                ?: return sampled

            val points = coords.mapNotNull { elem ->
                val pair = elem.jsonArray
                val lon = pair.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lat = pair.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                GeoPoint(lat, lon)
            }.toMutableList()

            if (points.size >= 2) {
                // Exakte Start- und Zielhaltestelle als Linienanfang/-ende garantieren
                val startPt = sampled.first()
                val endPt = sampled.last()
                if (points.first() != startPt) points.add(0, startPt)
                if (points.last() != endPt) points.add(endPt)

                if (routeCache.size > 30) routeCache.clear()
                routeCache[key] = points
                points
            } else {
                sampled
            }
        }.getOrElse {
            sampled
        }
    }

    suspend fun fetchDirectRmvStop(stopName: String): Triple<String, GeoPoint, String>? {
        val clean = stopName.trim()
        if (clean.isBlank()) return null
        return runCatching {
            val encoded = clean.encodeURLParameter()
            val url = "$RMV_BASE_URL/location.name?accessId=$RMV_FALLBACK_KEY&input=$encoded&format=json&type=S&maxNo=5"
            val body = client.get(url).bodyAsText()
            val root = json.parseToJsonElement(body).jsonObject
            val items = root["stopLocationOrCoordLocation"]?.jsonArray.orEmpty()
            val stops = items.mapNotNull { it.jsonObject["StopLocation"]?.jsonObject }
            val chosen = stops.firstOrNull {
                it["name"]?.jsonPrimitive?.content?.equals(clean, ignoreCase = true) == true
            } ?: stops.firstOrNull() ?: return null
            val extId = chosen["extId"]?.jsonPrimitive?.content
                ?: chosen["id"]?.jsonPrimitive?.content ?: return null
            val lat = chosen["lat"]?.jsonPrimitive?.doubleOrNull ?: return null
            val lon = chosen["lon"]?.jsonPrimitive?.doubleOrNull ?: return null
            val name = chosen["name"]?.jsonPrimitive?.content ?: clean
            Triple(extId, GeoPoint(lat, lon), name)
        }.getOrNull()
    }

    suspend fun fetchDirectRmvRoute(
        startStopName: String,
        endStopName: String,
        busLine: String
    ): Triple<GeoPoint, GeoPoint, List<GeoPoint>>? {
        return runCatching {
            val startResolved = fetchDirectRmvStop(startStopName) ?: return null
            val endResolved = fetchDirectRmvStop(endStopName) ?: return null
            val sPt = startResolved.second
            val ePt = endResolved.second

            suspend fun queryTrips(withMorningTime: Boolean): List<List<kotlinx.serialization.json.JsonObject>> {
                val timeParam = if (withMorningTime) "&time=07:30" else ""
                val tripUrl = "$RMV_BASE_URL/trip?accessId=$RMV_FALLBACK_KEY" +
                    "&originId=${startResolved.first.encodeURLParameter()}" +
                    "&destId=${endResolved.first.encodeURLParameter()}" +
                    "&poly=1&passlist=1&format=json$timeParam"
                val tripBody = client.get(tripUrl).bodyAsText()
                val tripRoot = json.parseToJsonElement(tripBody).jsonObject
                return tripRoot["Trip"]?.jsonArray.orEmpty().map { t ->
                    t.jsonObject["LegList"]?.jsonObject?.get("Leg")?.jsonArray.orEmpty()
                        .map { it.jsonObject }
                }.filter { it.isNotEmpty() }
            }

            val normLine = busLine.trim().replace(" ", "").replace("-", "")
            val trips = queryTrips(true).ifEmpty { queryTrips(false) }
            val chosenTripLegs = if (normLine.isNotBlank()) {
                trips.firstOrNull { legs ->
                    legs.any { l ->
                        val name = l["name"]?.jsonPrimitive?.content.orEmpty().replace(" ", "").replace("-", "")
                        name.contains(normLine, ignoreCase = true)
                    }
                } ?: trips.firstOrNull()
            } else {
                trips.firstOrNull()
            }

            if (chosenTripLegs.isNullOrEmpty()) {
                return Triple(sPt, ePt, listOf(sPt, ePt))
            }

            val combinedPoly = mutableListOf<GeoPoint>()
            for (leg in chosenTripLegs) {
                val originObj = leg["Origin"]?.jsonObject
                val destObj = leg["Destination"]?.jsonObject
                val legStart = GeoPoint(
                    originObj?.get("lat")?.jsonPrimitive?.doubleOrNull ?: sPt.lat,
                    originObj?.get("lon")?.jsonPrimitive?.doubleOrNull ?: sPt.lon
                )
                val legEnd = GeoPoint(
                    destObj?.get("lat")?.jsonPrimitive?.doubleOrNull ?: ePt.lat,
                    destObj?.get("lon")?.jsonPrimitive?.doubleOrNull ?: ePt.lon
                )
                val jRef = leg["JourneyDetailRef"]?.jsonObject?.get("ref")?.jsonPrimitive?.content
                val legPoly = if (!jRef.isNullOrBlank()) {
                    runCatching {
                        val jUrl = "$RMV_BASE_URL/journeyDetail?accessId=$RMV_FALLBACK_KEY&id=${jRef.encodeURLParameter()}&poly=1&format=json"
                        val jBody = client.get(jUrl).bodyAsText()
                        val jRoot = json.parseToJsonElement(jBody).jsonObject
                        val descs = jRoot["PolylineGroup"]?.jsonObject?.get("polylineDesc")?.jsonArray.orEmpty()
                        val allPts = descs.flatMap { d ->
                            val crd = d.jsonObject["crd"]?.jsonArray.orEmpty()
                            val list = mutableListOf<GeoPoint>()
                            var i = 0
                            while (i + 1 < crd.size) {
                                val lon = crd[i].jsonPrimitive.doubleOrNull
                                val lat = crd[i + 1].jsonPrimitive.doubleOrNull
                                if (lat != null && lon != null) list.add(GeoPoint(lat, lon))
                                i += 2
                            }
                            list
                        }
                        if (allPts.size >= 2) {
                            var sIdx = 0
                            var bestS = Double.MAX_VALUE
                            for (i in allPts.indices) {
                                val dist = (allPts[i].lat - legStart.lat) * (allPts[i].lat - legStart.lat) +
                                    (allPts[i].lon - legStart.lon) * (allPts[i].lon - legStart.lon)
                                if (dist < bestS) { bestS = dist; sIdx = i }
                            }
                            var eIdx = sIdx
                            var bestE = Double.MAX_VALUE
                            for (i in sIdx until allPts.size) {
                                val dist = (allPts[i].lat - legEnd.lat) * (allPts[i].lat - legEnd.lat) +
                                    (allPts[i].lon - legEnd.lon) * (allPts[i].lon - legEnd.lon)
                                if (dist < bestE) { bestE = dist; eIdx = i }
                            }
                            if (eIdx > sIdx) allPts.subList(sIdx, eIdx + 1) else emptyList()
                        } else emptyList()
                    }.getOrElse { emptyList() }
                } else emptyList()

                if (legPoly.size >= 2) {
                    combinedPoly.addAll(legPoly)
                } else {
                    combinedPoly.add(legStart)
                    combinedPoly.add(legEnd)
                }
            }

            if (combinedPoly.firstOrNull() != sPt) combinedPoly.add(0, sPt)
            if (combinedPoly.lastOrNull() != ePt) combinedPoly.add(ePt)
            Triple(sPt, ePt, combinedPoly)
        }.getOrNull()
    }
}

/**
 * Interaktive OpenStreetMap-Schulweg-Karte für den Startbildschirm:
 * Zeigt Start- & Zielhaltestelle, eigenen GPS-Standort (falls freigegeben)
 * sowie Aufstehzeit, Losgehzeit und den nächsten Bus.
 */
@Composable
fun SchoolWayMapCard(
    modifier: Modifier = Modifier,
    useMaterialYou: Boolean = true,
    onOpenSchoolWaySettings: () -> Unit = {},
    onOpenFullscreenMap: (() -> Unit)? = null
) {
    val config = SchoolWayRepository.currentConfig
    val departures = SchoolWayRepository.liveDepartures

    var startGeo by remember {
        mutableStateOf(
            if (config.morningStartLat != null && config.morningStartLon != null) {
                GeoPoint(config.morningStartLat, config.morningStartLon)
            } else {
                GeoPoint(50.016709, 8.993636)
            }
        )
    }
    var endGeo by remember {
        mutableStateOf(
            if (config.morningEndLat != null && config.morningEndLon != null) {
                GeoPoint(config.morningEndLat, config.morningEndLon)
            } else {
                GeoPoint(50.04009, 8.974561)
            }
        )
    }
    var routePoints by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var userGeo by remember { mutableStateOf<GeoPoint?>(null) }

    LaunchedEffect(
        config.morningStartStop,
        config.morningStartStopId,
        config.morningStartLat,
        config.morningStartLon,
        config.morningEndStop,
        config.morningEndStopId,
        config.morningEndLat,
        config.morningEndLon,
        config.busLine
    ) {
        routePoints = emptyList()
        coroutineScope {
            val depJob = async {
                SchoolWayRepository.refreshDepartures(isMorningDirection = true)
            }
            val locJob = async {
                if (PlatformLocationProvider.hasLocationPermission()) {
                    PlatformLocationProvider.getCurrentLocation()
                } else null
            }
            val busRouteJob = async {
                BackendApiClient.getTransitRoute(
                    startStopId = config.morningStartStopId,
                    startStopName = config.morningStartStop,
                    endStopId = config.morningEndStopId,
                    endStopName = config.morningEndStop,
                    line = config.busLine
                ).getOrNull()
            }

            val resolvedLoc = locJob.await()
            userGeo = resolvedLoc
            val proxLat = resolvedLoc?.lat ?: 50.03
            val proxLon = resolvedLoc?.lon ?: 8.97

            val busRoute = busRouteJob.await()
            if (busRoute != null && busRoute.success) {
                val rStart = busRoute.startStop
                val rEnd = busRoute.endStop
                if (rStart?.lat != null && rStart.lon != null) {
                    startGeo = GeoPoint(rStart.lat, rStart.lon)
                } else if (config.morningStartLat != null && config.morningStartLon != null) {
                    startGeo = GeoPoint(config.morningStartLat, config.morningStartLon)
                } else {
                    MapboxTileCache.geocodeStop(config.morningStartStop, proxLat, proxLon)?.let { startGeo = it }
                }

                if (rEnd?.lat != null && rEnd.lon != null) {
                    endGeo = GeoPoint(rEnd.lat, rEnd.lon)
                } else if (config.morningEndLat != null && config.morningEndLon != null) {
                    endGeo = GeoPoint(config.morningEndLat, config.morningEndLon)
                } else {
                    MapboxTileCache.geocodeStop(config.morningEndStop, proxLat, proxLon)?.let { endGeo = it }
                }

                val waypoints = busRoute.waypoints
                    .map { GeoPoint(it.lat, it.lon) }
                    .ifEmpty { listOf(startGeo, endGeo) }
                val finalWaypoints = if (waypoints.size >= 2) waypoints else listOf(startGeo, endGeo)
                routePoints = if (busRoute.isExactPolyline && finalWaypoints.size >= 2) {
                    val exact = finalWaypoints.toMutableList()
                    if (exact.first() != startGeo) exact.add(0, startGeo)
                    if (exact.last() != endGeo) exact.add(endGeo)
                    exact
                } else {
                    MapboxTileCache.fetchDrivingRoute(finalWaypoints)
                }
                depJob.await()
            } else {
                val directRmv = MapboxTileCache.fetchDirectRmvRoute(
                    startStopName = config.morningStartStop,
                    endStopName = config.morningEndStop,
                    busLine = config.busLine
                )
                depJob.await()
                if (directRmv != null) {
                    startGeo = directRmv.first
                    endGeo = directRmv.second
                    routePoints = directRmv.third
                } else {
                    val startJob = async {
                        MapboxTileCache.geocodeStop(config.morningStartStop, proxLat, proxLon)
                            ?: if (config.morningStartLat != null && config.morningStartLon != null) {
                                GeoPoint(config.morningStartLat, config.morningStartLon)
                            } else null
                    }
                    val endJob = async {
                        MapboxTileCache.geocodeStop(config.morningEndStop, proxLat, proxLon)
                            ?: if (config.morningEndLat != null && config.morningEndLon != null) {
                                GeoPoint(config.morningEndLat, config.morningEndLon)
                            } else null
                    }

                    val resolvedStart = startJob.await()
                    val resolvedEnd = endJob.await()
                    if (resolvedStart != null) startGeo = resolvedStart
                    if (resolvedEnd != null) endGeo = resolvedEnd

                    routePoints = MapboxTileCache.fetchDrivingRoute(listOf(startGeo, endGeo))
                }
            }
        }
    }

    val plan = remember(config, departures) {
        SchoolWayPlanner.calculateMorningPlan(config = config, departures = departures)
    }

    var mapCenterLat by remember { mutableStateOf((startGeo.lat + endGeo.lat) / 2.0) }
    var mapCenterLon by remember { mutableStateOf((startGeo.lon + endGeo.lon) / 2.0) }
    var zoomFloat by remember { mutableStateOf(13.5f) }
    var showFullscreenMap by remember { mutableStateOf(false) }

    LaunchedEffect(startGeo, endGeo) {
        mapCenterLat = (startGeo.lat + endGeo.lat) / 2.0
        mapCenterLon = (startGeo.lon + endGeo.lon) / 2.0
    }

    val isDarkTheme = de.kjltowinkler.msapp.data.settings.SettingsRepository.settings.isDarkTheme
    val zoom = zoomFloat.roundToInt().coerceIn(11, 18)
    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    var tileError by remember { mutableStateOf<String?>(null) }

    val (cxDouble, cyDouble) = latLonToTileDouble(mapCenterLat, mapCenterLon, zoom)
    val centerTileX = floor(cxDouble).toInt()
    val centerTileY = floor(cyDouble).toInt()

    LaunchedEffect(centerTileX, centerTileY, zoom, isDarkTheme) {
        val stylePrefix = if (isDarkTheme) "dark-v11" else "streets-v12"
        val maxTile = (1 shl zoom) - 1
        val offsets = buildList {
            for (dx in -2..2) {
                for (dy in -3..3) {
                    add(dx to dy)
                }
            }
        }.sortedBy { (dx, dy) -> dx * dx + dy * dy }

        coroutineScope {
            for ((dx, dy) in offsets) {
                val tx = centerTileX + dx
                val ty = centerTileY + dy
                if (tx !in 0..maxTile || ty !in 0..maxTile) continue
                val key = "$stylePrefix/$zoom/$tx/$ty"
                val cached = MapboxTileCache.getCached(key)
                if (cached != null) {
                    tiles[key] = cached
                } else if (!tiles.containsKey(key)) {
                    launch {
                        val (bmp, err) = MapboxTileCache.getTile(zoom, tx, ty, isDarkTheme)
                        if (bmp != null) {
                            tiles[key] = bmp
                            tileError = null
                        } else if (err != null && tileError == null) {
                            tileError = err
                        }
                    }
                }
            }
        }
    }

    val cardBg = if (useMaterialYou) MaterialTheme.colorScheme.surfaceContainer else Color(0xFF151B15)
    val chipBg = if (useMaterialYou) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xFF1F271F)
    val textPrimary = if (useMaterialYou) MaterialTheme.colorScheme.onSurface else Color(0xFFDFE9DE)
    val textSecondary = if (useMaterialYou) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFFA5ADA2)
    val accentColor = if (useMaterialYou) MaterialTheme.colorScheme.primary else Color(0xFFABD0AA)
    val startPinColor = Color(0xFF66BB6A)
    val endPinColor = accentColor
    val userPinColor = Color(0xFF42A5F5)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header (Tippen öffnet Mein Schulweg)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenSchoolWaySettings)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Schulweg-Karte",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = getQuicksandFontFamily(),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary
                        )
                    )
                    Text(
                        text = "${config.morningStartStop.substringAfterLast(" ")} → ${config.morningEndStop.substringAfterLast(" ")}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = textSecondary,
                            fontSize = 12.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (onOpenFullscreenMap != null) {
                                onOpenFullscreenMap()
                            } else {
                                showFullscreenMap = true
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Karte vergrößern",
                            tint = textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = onOpenSchoolWaySettings,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Mein Schulweg konfigurieren",
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Interaktive OpenStreetMap-Karte (Zoom & Pan)
            InteractiveOsmMapBox(
                centerLat = mapCenterLat,
                centerLon = mapCenterLon,
                zoomFloat = zoomFloat,
                tiles = tiles,
                stylePrefix = if (isDarkTheme) "dark-v11" else "streets-v12",
                startGeo = startGeo,
                endGeo = endGeo,
                routePoints = routePoints,
                userGeo = userGeo,
                accentColor = accentColor,
                startPinColor = startPinColor,
                endPinColor = endPinColor,
                userPinColor = userPinColor,
                onPanOrZoom = { newLat, newLon, newZoom ->
                    mapCenterLat = newLat
                    mapCenterLon = newLon
                    zoomFloat = newZoom
                },
                onCenterRoute = {
                    mapCenterLat = (startGeo.lat + endGeo.lat) / 2.0
                    mapCenterLon = (startGeo.lon + endGeo.lon) / 2.0
                    zoomFloat = 13.5f
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
            )

            // Bottom Quick Info Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MapQuickChip(
                    icon = Icons.Rounded.Alarm,
                    label = "Aufstehen",
                    value = plan.wakeUpTime ?: "--:--",
                    bg = chipBg,
                    accent = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    modifier = Modifier.weight(1f)
                )
                MapQuickChip(
                    icon = Icons.Rounded.DirectionsWalk,
                    label = "Losgehen",
                    value = plan.leaveHomeTime ?: "--:--",
                    bg = chipBg,
                    accent = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    modifier = Modifier.weight(1f)
                )
                val busSub = when {
                    plan.isCancelled -> "Ausfall!"
                    plan.delayMinutes > 0 -> "${plan.recommendedBus?.effectiveTime ?: "--:--"} (+${plan.delayMinutes}')"
                    else -> plan.recommendedBus?.effectiveTime ?: "--:--"
                }
                MapQuickChip(
                    icon = Icons.Rounded.DirectionsBus,
                    label = plan.recommendedBus?.line ?: config.busLine.ifBlank { "Bus" },
                    value = busSub,
                    bg = chipBg,
                    accent = if (plan.hasDelay) Color(0xFFFFB74D) else startPinColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showFullscreenMap) {
        Dialog(
            onDismissRequest = { showFullscreenMap = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                shape = RoundedCornerShape(24.dp),
                color = cardBg
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Schulweg-Karte",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = getQuicksandFontFamily(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = textPrimary
                                )
                            )
                            Text(
                                text = "${config.morningStartStop} → ${config.morningEndStop}",
                                style = MaterialTheme.typography.bodySmall.copy(color = textSecondary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { showFullscreenMap = false }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Schließen",
                                tint = textPrimary
                            )
                        }
                    }

                    InteractiveOsmMapBox(
                        centerLat = mapCenterLat,
                        centerLon = mapCenterLon,
                        zoomFloat = zoomFloat,
                        tiles = tiles,
                        stylePrefix = if (isDarkTheme) "dark-v11" else "streets-v12",
                        startGeo = startGeo,
                        endGeo = endGeo,
                        routePoints = routePoints,
                        userGeo = userGeo,
                        accentColor = accentColor,
                        startPinColor = startPinColor,
                        endPinColor = endPinColor,
                        userPinColor = userPinColor,
                        onPanOrZoom = { newLat, newLon, newZoom ->
                            mapCenterLat = newLat
                            mapCenterLon = newLon
                            zoomFloat = newZoom
                        },
                        onCenterRoute = {
                            mapCenterLat = (startGeo.lat + endGeo.lat) / 2.0
                            mapCenterLon = (startGeo.lon + endGeo.lon) / 2.0
                            zoomFloat = 14f
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                }
            }
        }
    }
}

/**
 * Vollbild-Ansicht der Schulweg-Karte im gleichen Screen-Stil wie `NewsArticleScreen`
 * mit TopAppBar, Zurück-Button und Predictive-Back-Unterstützung.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolWayMapFullscreenScreen(
    onBackClicked: () -> Unit,
    onOpenSchoolWaySettings: () -> Unit = {},
    useMaterialYou: Boolean = true,
    modifier: Modifier = Modifier
) {
    val config = SchoolWayRepository.currentConfig
    val isDarkTheme = de.kjltowinkler.msapp.data.settings.SettingsRepository.settings.isDarkTheme

    var startGeo by remember {
        mutableStateOf(
            if (config.morningStartLat != null && config.morningStartLon != null) {
                GeoPoint(config.morningStartLat, config.morningStartLon)
            } else {
                GeoPoint(50.016709, 8.993636)
            }
        )
    }
    var endGeo by remember {
        mutableStateOf(
            if (config.morningEndLat != null && config.morningEndLon != null) {
                GeoPoint(config.morningEndLat, config.morningEndLon)
            } else {
                GeoPoint(50.04009, 8.974561)
            }
        )
    }
    var routePoints by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var userGeo by remember { mutableStateOf<GeoPoint?>(null) }

    LaunchedEffect(
        config.morningStartStop,
        config.morningStartStopId,
        config.morningStartLat,
        config.morningStartLon,
        config.morningEndStop,
        config.morningEndStopId,
        config.morningEndLat,
        config.morningEndLon,
        config.busLine
    ) {
        routePoints = emptyList()
        coroutineScope {
            val locJob = async {
                if (PlatformLocationProvider.hasLocationPermission()) {
                    PlatformLocationProvider.getCurrentLocation()
                } else null
            }
            val busRouteJob = async {
                BackendApiClient.getTransitRoute(
                    startStopId = config.morningStartStopId,
                    startStopName = config.morningStartStop,
                    endStopId = config.morningEndStopId,
                    endStopName = config.morningEndStop,
                    line = config.busLine
                ).getOrNull()
            }

            val resolvedLoc = locJob.await()
            userGeo = resolvedLoc
            val proxLat = resolvedLoc?.lat ?: 50.03
            val proxLon = resolvedLoc?.lon ?: 8.97

            val busRoute = busRouteJob.await()
            if (busRoute != null && busRoute.success) {
                val rStart = busRoute.startStop
                val rEnd = busRoute.endStop
                if (rStart?.lat != null && rStart.lon != null) {
                    startGeo = GeoPoint(rStart.lat, rStart.lon)
                }
                if (rEnd?.lat != null && rEnd.lon != null) {
                    endGeo = GeoPoint(rEnd.lat, rEnd.lon)
                }
                val waypoints = busRoute.waypoints.map { GeoPoint(it.lat, it.lon) }.ifEmpty { listOf(startGeo, endGeo) }
                val finalWaypoints = if (waypoints.size >= 2) waypoints else listOf(startGeo, endGeo)
                routePoints = if (busRoute.isExactPolyline) {
                    val exact = finalWaypoints.toMutableList()
                    if (exact.first() != startGeo) exact.add(0, startGeo)
                    if (exact.last() != endGeo) exact.add(endGeo)
                    exact
                } else {
                    MapboxTileCache.fetchDrivingRoute(finalWaypoints)
                }
            } else {
                val directRmv = MapboxTileCache.fetchDirectRmvRoute(
                    startStopName = config.morningStartStop,
                    endStopName = config.morningEndStop,
                    busLine = config.busLine
                )
                if (directRmv != null) {
                    startGeo = directRmv.first
                    endGeo = directRmv.second
                    routePoints = directRmv.third
                } else {
                    MapboxTileCache.geocodeStop(config.morningStartStop, proxLat, proxLon)?.let { startGeo = it }
                    MapboxTileCache.geocodeStop(config.morningEndStop, proxLat, proxLon)?.let { endGeo = it }
                    routePoints = MapboxTileCache.fetchDrivingRoute(listOf(startGeo, endGeo))
                }
            }
        }
    }

    var mapCenterLat by remember { mutableStateOf((startGeo.lat + endGeo.lat) / 2.0) }
    var mapCenterLon by remember { mutableStateOf((startGeo.lon + endGeo.lon) / 2.0) }
    var zoomFloat by remember { mutableStateOf(14.0f) }

    LaunchedEffect(startGeo, endGeo) {
        mapCenterLat = (startGeo.lat + endGeo.lat) / 2.0
        mapCenterLon = (startGeo.lon + endGeo.lon) / 2.0
    }

    val zoom = zoomFloat.roundToInt().coerceIn(11, 18)
    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val (cxDouble, cyDouble) = latLonToTileDouble(mapCenterLat, mapCenterLon, zoom)
    val centerTileX = floor(cxDouble).toInt()
    val centerTileY = floor(cyDouble).toInt()

    LaunchedEffect(centerTileX, centerTileY, zoom, isDarkTheme) {
        val stylePrefix = if (isDarkTheme) "dark-v11" else "streets-v12"
        val maxTile = (1 shl zoom) - 1
        val offsets = buildList {
            for (dx in -2..2) {
                for (dy in -4..4) {
                    add(dx to dy)
                }
            }
        }.sortedBy { (dx, dy) -> dx * dx + dy * dy }

        coroutineScope {
            for ((dx, dy) in offsets) {
                val tx = centerTileX + dx
                val ty = centerTileY + dy
                if (tx !in 0..maxTile || ty !in 0..maxTile) continue
                val key = "$stylePrefix/$zoom/$tx/$ty"
                val cached = MapboxTileCache.getCached(key)
                if (cached != null) {
                    tiles[key] = cached
                } else if (!tiles.containsKey(key)) {
                    launch {
                        val (bmp, _) = MapboxTileCache.getTile(zoom, tx, ty, isDarkTheme)
                        if (bmp != null) tiles[key] = bmp
                    }
                }
            }
        }
    }

    val accentColor = if (useMaterialYou) MaterialTheme.colorScheme.primary else Color(0xFFABD0AA)
    val startPinColor = Color(0xFF66BB6A)
    val endPinColor = accentColor
    val userPinColor = Color(0xFF42A5F5)

    Box(modifier = modifier.fillMaxSize()) {
        InteractiveOsmMapBox(
            centerLat = mapCenterLat,
            centerLon = mapCenterLon,
            zoomFloat = zoomFloat,
            tiles = tiles,
            stylePrefix = if (isDarkTheme) "dark-v11" else "streets-v12",
            startGeo = startGeo,
            endGeo = endGeo,
            routePoints = routePoints,
            userGeo = userGeo,
            accentColor = accentColor,
            startPinColor = startPinColor,
            endPinColor = endPinColor,
            userPinColor = userPinColor,
            onPanOrZoom = { newLat, newLon, newZoom ->
                mapCenterLat = newLat
                mapCenterLon = newLon
                zoomFloat = newZoom
            },
            onCenterRoute = {
                mapCenterLat = (startGeo.lat + endGeo.lat) / 2.0
                mapCenterLon = (startGeo.lon + endGeo.lon) / 2.0
                zoomFloat = 14.0f
            },
            modifier = Modifier.fillMaxSize()
        )

        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "Schulweg-Karte",
                        fontFamily = getQuicksandFontFamily(),
                        fontWeight = FontWeight.Normal,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${config.morningStartStop} → ${config.morningEndStop}",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            navigationIcon = {
                IconButton(
                    onClick = onBackClicked,
                    modifier = Modifier.handCursor()
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_arrow_back),
                        contentDescription = "Zurück"
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = onOpenSchoolWaySettings,
                    modifier = Modifier.handCursor()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Mein Schulweg konfigurieren"
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )
    }
}

@Composable
private fun MapQuickChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    bg: Color,
    accent: Color,
    textPrimary: Color,
    textSecondary: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                color = textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InteractiveOsmMapBox(
    centerLat: Double,
    centerLon: Double,
    zoomFloat: Float,
    tiles: Map<String, ImageBitmap>,
    stylePrefix: String,
    startGeo: GeoPoint,
    endGeo: GeoPoint,
    routePoints: List<GeoPoint>,
    userGeo: GeoPoint?,
    accentColor: Color,
    startPinColor: Color,
    endPinColor: Color,
    userPinColor: Color,
    onPanOrZoom: (Double, Double, Float) -> Unit,
    onCenterRoute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zoom = zoomFloat.roundToInt().coerceIn(11, 18)
    val scaleFactor = 2.0.pow((zoomFloat - zoom).toDouble()).toFloat()

    val currentLat by rememberUpdatedState(centerLat)
    val currentLon by rememberUpdatedState(centerLon)
    val currentZoomFloat by rememberUpdatedState(zoomFloat)
    val currentOnPanOrZoom by rememberUpdatedState(onPanOrZoom)

    Box(
        modifier = modifier
            .background(Color(0xFF1D242B))
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    val oldZoomFloat = currentZoomFloat
                    val oldZoomInt = oldZoomFloat.roundToInt().coerceIn(11, 18)
                    val newZoomFloat = (oldZoomFloat + (ln(zoomChange.toDouble()) / ln(2.0)).toFloat())
                        .coerceIn(11f, 18f)

                    val tileSizePx = 256.dp.toPx() * 2.0.pow((oldZoomFloat - oldZoomInt).toDouble())
                    val (cx, cy) = latLonToTileDouble(currentLat, currentLon, oldZoomInt)

                    // Panning + Zoomen um den Pinch-Mittelpunkt (centroid)
                    val halfW = size.width / 2.0
                    val halfH = size.height / 2.0
                    val dxFromCenter = centroid.x - halfW
                    val dyFromCenter = centroid.y - halfH
                    val zoomRatio = 2.0.pow((newZoomFloat - oldZoomFloat).toDouble())

                    val newCx = cx - (pan.x / tileSizePx) + (dxFromCenter * (1.0 - 1.0 / zoomRatio)) / tileSizePx
                    val newCy = cy - (pan.y / tileSizePx) + (dyFromCenter * (1.0 - 1.0 / zoomRatio)) / tileSizePx
                    val (newLat, newLon) = tileDoubleToLatLon(newCx, newCy, oldZoomInt)
                    currentOnPanOrZoom(newLat.coerceIn(-85.0, 85.0), newLon.coerceIn(-180.0, 180.0), newZoomFloat)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tileSizePx = 256.dp.toPx() * scaleFactor
            val (centerTileXDouble, centerTileYDouble) = latLonToTileDouble(centerLat, centerLon, zoom)
            val centerWorldX = centerTileXDouble * tileSizePx
            val centerWorldY = centerTileYDouble * tileSizePx
            val halfW = size.width / 2f
            val halfH = size.height / 2f

            val centerTileX = floor(centerTileXDouble).toInt()
            val centerTileY = floor(centerTileYDouble).toInt()

            for (dx in -2..2) {
                for (dy in -3..3) {
                    val tx = centerTileX + dx
                    val ty = centerTileY + dy
                    val bmp = tiles["$stylePrefix/$zoom/$tx/$ty"]
                    val left = (tx * tileSizePx - centerWorldX + halfW).roundToInt()
                    val top = (ty * tileSizePx - centerWorldY + halfH).roundToInt()
                    if (bmp != null) {
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(tileSizePx.roundToInt() + 1, tileSizePx.roundToInt() + 1)
                        )
                    }
                }
            }

            fun toScreenOffset(geo: GeoPoint): Offset {
                val (tx, ty) = latLonToTileDouble(geo.lat, geo.lon, zoom)
                return Offset(
                    x = (tx * tileSizePx - centerWorldX + halfW).toFloat(),
                    y = (ty * tileSizePx - centerWorldY + halfH).toFloat()
                )
            }

            val startPos = toScreenOffset(startGeo)
            val endPos = toScreenOffset(endGeo)

            val activePoints = if (routePoints.size >= 2) routePoints else listOf(startGeo, endGeo)
            val routePath = Path().apply {
                val first = toScreenOffset(activePoints.first())
                moveTo(first.x, first.y)
                for (i in 1 until activePoints.size) {
                    val pt = toScreenOffset(activePoints[i])
                    lineTo(pt.x, pt.y)
                }
            }
            drawPath(
                path = routePath,
                color = accentColor.copy(alpha = 0.28f),
                style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = routePath,
                color = accentColor,
                style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            drawCircle(color = Color.White, radius = 9.dp.toPx(), center = startPos)
            drawCircle(color = startPinColor, radius = 6.5.dp.toPx(), center = startPos)

            drawCircle(color = Color.White, radius = 9.dp.toPx(), center = endPos)
            drawCircle(color = endPinColor, radius = 6.5.dp.toPx(), center = endPos)

            userGeo?.let { ug ->
                val userPos = toScreenOffset(ug)
                drawCircle(color = userPinColor.copy(alpha = 0.28f), radius = 14.dp.toPx(), center = userPos)
                drawCircle(color = Color.White, radius = 7.dp.toPx(), center = userPos)
                drawCircle(color = userPinColor, radius = 5.dp.toPx(), center = userPos)
            }
        }

        // Zoom + / - / Zentrieren Controls unten rechts
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.60f),
                modifier = Modifier
                    .size(34.dp)
                    .clickable {
                        onPanOrZoom(centerLat, centerLon, (zoomFloat + 1f).coerceAtMost(18f))
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Reinzoomen",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.60f),
                modifier = Modifier
                    .size(34.dp)
                    .clickable {
                        onPanOrZoom(centerLat, centerLon, (zoomFloat - 1f).coerceAtLeast(11f))
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Rauszoomen",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.60f),
                modifier = Modifier
                    .size(34.dp)
                    .clickable(onClick = onCenterRoute)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Route zentrieren",
                        tint = userPinColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color.Black.copy(alpha = 0.50f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 10.dp, bottom = 10.dp)
        ) {
            Text(
                text = "© Mapbox • © OpenStreetMap",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 9.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

private fun latLonToTileDouble(lat: Double, lon: Double, zoom: Int): Pair<Double, Double> {
    val n = (1 shl zoom).toDouble()
    val x = (lon + 180.0) / 360.0 * n
    val latRad = lat * PI / 180.0
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
    return x to y
}

private fun tileDoubleToLatLon(x: Double, y: Double, zoom: Int): Pair<Double, Double> {
    val n = (1 shl zoom).toDouble()
    val lon = x / n * 360.0 - 180.0
    val latRad = kotlin.math.atan(kotlin.math.sinh(PI * (1.0 - 2.0 * y / n)))
    val lat = latRad * 180.0 / PI
    return lat to lon
}
