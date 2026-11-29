package de.kjltowinkler.msapp.server.service

import de.kjltowinkler.msapp.data.schoolway.RmvDepartureDto
import de.kjltowinkler.msapp.data.schoolway.RmvDeparturesResponse
import de.kjltowinkler.msapp.data.schoolway.RmvStopDto
import de.kjltowinkler.msapp.data.schoolway.RmvStopSearchResponse
import de.kjltowinkler.msapp.server.config.ServerConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bindet die offizielle RMV Open-Data HAFAS REST API (https://www.rmv.de/hapi/) an.
 * Solange auf dem Server kein `RMV_API_KEY` gesetzt ist, liefert der Service einen
 * lokalen Fahrplan-Fallback für Seligenstadt/Mainhausen, damit App und Widget sofort funktionieren.
 */
object RmvTransitService {

    private const val RMV_BASE_URL = "https://www.rmv.de/hapi"
    private const val OVERPASS_URL = "https://overpass-api.de/api/interpreter"
    private const val CACHE_TTL_MS = 45_000L
    private const val STOP_CACHE_TTL_MS = 300_000L

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val stopIdCache = ConcurrentHashMap<String, RmvStopDto>()
    private val nearbyCache = ConcurrentHashMap<String, Pair<Long, RmvStopSearchResponse>>()
    private val departureCache = ConcurrentHashMap<String, Pair<Long, RmvDeparturesResponse>>()

    private val localFallbackStops = listOf(
        RmvStopDto(id = "3011345", extId = "3011345", name = "Mainhausen-Zellhausen Wiesenstraße", lat = 50.0156, lon = 8.9832, products = listOf("Bus")),
        RmvStopDto(id = "3011346", extId = "3011346", name = "Mainhausen-Zellhausen Rathaus", lat = 50.0172, lon = 8.9891, products = listOf("Bus")),
        RmvStopDto(id = "3011340", extId = "3011340", name = "Mainhausen-Mainflingen Bürgerhaus", lat = 50.0124, lon = 9.0185, products = listOf("Bus")),
        RmvStopDto(id = "3011412", extId = "3011412", name = "Seligenstadt Merianschule", lat = 50.0419, lon = 8.9693, products = listOf("Bus")),
        RmvStopDto(id = "3011415", extId = "3011415", name = "Seligenstadt Würzburger Straße (Kleingärten)", lat = 50.0398, lon = 8.9655, products = listOf("Bus")),
        RmvStopDto(id = "3011418", extId = "3011418", name = "Seligenstadt Schwimmbad", lat = 50.0445, lon = 8.9628, products = listOf("Bus")),
        RmvStopDto(id = "3011400", extId = "3011400", name = "Seligenstadt Bahnhof", lat = 50.0442, lon = 8.9684, products = listOf("Bus", "RB"))
    )

    fun searchStops(query: String, lat: Double? = null, lon: Double? = null): RmvStopSearchResponse {
        val trimmed = query.trim()
        val apiKey = ServerConfig.rmvApiKey?.trim()
        if (apiKey.isNullOrBlank()) {
            if (trimmed.length >= 2) {
                val osmStops = searchOsmStops(trimmed, lat, lon)
                if (osmStops.isNotEmpty()) {
                    return RmvStopSearchResponse(
                        success = true,
                        source = "osm_live",
                        stops = osmStops
                    )
                }
            }
            val filtered = if (trimmed.isBlank()) {
                localFallbackStops
            } else {
                localFallbackStops.filter { it.name.contains(trimmed, ignoreCase = true) }
            }.let { list -> sortStopsByDistance(list, lat, lon) }
            return RmvStopSearchResponse(
                success = true,
                source = "fallback_schedule",
                stops = filtered,
                message = "RMV_API_KEY nicht konfiguriert – lokale Haltestellenliste aktiv."
            )
        }

        if (trimmed.length < 2) {
            return if (lat != null && lon != null) {
                getNearbyStops(lat, lon)
            } else {
                RmvStopSearchResponse(success = true, source = "rmv_live", stops = localFallbackStops)
            }
        }

        return try {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8)
            val url = "$RMV_BASE_URL/location.name?accessId=$apiKey&input=$encoded&format=json&type=S&maxNo=15"
            val body = httpGet(url)
            val root = json.parseToJsonElement(body).jsonObject
            val items = extractArray(root["stopLocationOrCoordLocation"])
            val stops = items.mapNotNull { elem ->
                val stopObj = elem.jsonObject["StopLocation"]?.jsonObject ?: return@mapNotNull null
                val id = stopObj["id"]?.jsonPrimitive?.contentOrNull ?: ""
                val extId = stopObj["extId"]?.jsonPrimitive?.contentOrNull ?: id
                val name = stopObj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val stopLat = stopObj["lat"]?.jsonPrimitive?.doubleOrNull
                val stopLon = stopObj["lon"]?.jsonPrimitive?.doubleOrNull
                val dist = if (lat != null && lon != null && stopLat != null && stopLon != null) {
                    haversineMeters(lat, lon, stopLat, stopLon)
                } else null
                val dto = RmvStopDto(
                    id = extId.ifBlank { id },
                    extId = extId,
                    name = name,
                    lat = stopLat,
                    lon = stopLon,
                    distanceMeters = dist,
                    products = listOf("Bus")
                )
                stopIdCache[name.lowercase()] = dto
                dto
            }
            RmvStopSearchResponse(
                success = true,
                source = "rmv_live",
                stops = sortStopsByDistance(stops, lat, lon)
            )
        } catch (e: Exception) {
            val osmStops = if (trimmed.length >= 2) searchOsmStops(trimmed, lat, lon) else emptyList()
            if (osmStops.isNotEmpty()) {
                return RmvStopSearchResponse(success = true, source = "osm_live", stops = osmStops)
            }
            val filtered = localFallbackStops.filter { it.name.contains(trimmed, ignoreCase = true) }
            RmvStopSearchResponse(
                success = true,
                source = "fallback_schedule",
                stops = sortStopsByDistance(filtered.ifEmpty { localFallbackStops }, lat, lon),
                message = "RMV-Suche nicht erreichbar (${e.message}), Fallback aktiv."
            )
        }
    }

    fun getNearbyStops(lat: Double, lon: Double, radiusMeters: Int = 2000): RmvStopSearchResponse {
        val cacheKey = "${(lat * 1000).roundToInt()}_${(lon * 1000).roundToInt()}_$radiusMeters"
        val nowMs = System.currentTimeMillis()
        nearbyCache[cacheKey]?.let { (ts, cached) ->
            if (nowMs - ts < STOP_CACHE_TTL_MS) return cached
        }

        val apiKey = ServerConfig.rmvApiKey?.trim()
        if (!apiKey.isNullOrBlank()) {
            try {
                val url = "$RMV_BASE_URL/location.nearbystops?accessId=$apiKey&originCoordLat=$lat&originCoordLong=$lon&r=${radiusMeters.coerceIn(200, 10000)}&maxNo=12&format=json"
                val body = httpGet(url)
                val root = json.parseToJsonElement(body).jsonObject
                val items = extractArray(root["stopLocationOrCoordLocation"])
                val stops = items.mapNotNull { elem ->
                    val stopObj = elem.jsonObject["StopLocation"]?.jsonObject ?: return@mapNotNull null
                    val id = stopObj["id"]?.jsonPrimitive?.contentOrNull ?: ""
                    val extId = stopObj["extId"]?.jsonPrimitive?.contentOrNull ?: id
                    val name = stopObj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val stopLat = stopObj["lat"]?.jsonPrimitive?.doubleOrNull
                    val stopLon = stopObj["lon"]?.jsonPrimitive?.doubleOrNull
                    val dist = stopObj["dist"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                        ?: if (stopLat != null && stopLon != null) haversineMeters(lat, lon, stopLat, stopLon) else null
                    val dto = RmvStopDto(
                        id = extId.ifBlank { id },
                        extId = extId,
                        name = name,
                        lat = stopLat,
                        lon = stopLon,
                        distanceMeters = dist,
                        products = listOf("Bus")
                    )
                    stopIdCache[name.lowercase()] = dto
                    dto
                }
                if (stops.isNotEmpty()) {
                    val res = RmvStopSearchResponse(success = true, source = "rmv_live", stops = stops)
                    nearbyCache[cacheKey] = nowMs to res
                    return res
                }
            } catch (_: Exception) {
            }
        }

        val osmNearby = searchOsmNearbyStops(lat, lon, radiusMeters)
        if (osmNearby.isNotEmpty()) {
            val res = RmvStopSearchResponse(success = true, source = "osm_live", stops = osmNearby)
            nearbyCache[cacheKey] = nowMs to res
            return res
        }

        val fallback = sortStopsByDistance(localFallbackStops, lat, lon)
        return RmvStopSearchResponse(
            success = true,
            source = "fallback_schedule",
            stops = fallback,
            message = "Standortvorschläge aus lokalem Fallback."
        )
    }

    fun getDepartures(
        stopId: String?,
        stopName: String,
        destName: String?,
        lineFilter: String?,
        durationMinutes: Int = 90
    ): RmvDeparturesResponse {
        val cleanName = stopName.trim().ifBlank { "Mainhausen-Zellhausen Wiesenstraße" }
        val cleanLine = lineFilter?.trim().orEmpty()
        val cacheKey = "${stopId.orEmpty()}|$cleanName|${destName.orEmpty()}|$cleanLine|$durationMinutes"
        val nowMs = System.currentTimeMillis()
        departureCache[cacheKey]?.let { (ts, cached) ->
            if (nowMs - ts < CACHE_TTL_MS) return cached
        }

        val apiKey = ServerConfig.rmvApiKey?.trim()
        if (apiKey.isNullOrBlank()) {
            val fallback = buildFallbackDepartures(cleanName, destName, cleanLine)
            departureCache[cacheKey] = nowMs to fallback
            return fallback
        }

        return try {
            val resolvedStop = resolveStop(stopId, cleanName, apiKey)
                ?: return buildFallbackDepartures(cleanName, destName, cleanLine, "Haltestelle '$cleanName' nicht bei RMV gefunden.")

            val url = "$RMV_BASE_URL/departureBoard?accessId=$apiKey&id=${URLEncoder.encode(resolvedStop.id, StandardCharsets.UTF_8)}&format=json&duration=${durationMinutes.coerceIn(15, 240)}"
            val body = httpGet(url)
            val root = json.parseToJsonElement(body).jsonObject
            val rawDeps = extractArray(root["Departure"])

            val parsed = rawDeps.mapNotNull { elem ->
                val obj = elem.jsonObject
                val line = obj["ProductAtStop"]?.jsonObject?.get("line")?.jsonPrimitive?.contentOrNull
                    ?: obj["name"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: return@mapNotNull null

                if (cleanLine.isNotBlank() && !line.contains(cleanLine, ignoreCase = true)) {
                    return@mapNotNull null
                }

                val direction = obj["direction"]?.jsonPrimitive?.contentOrNull ?: destName ?: "Seligenstadt"
                val plannedRaw = obj["time"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val rtRaw = obj["rtTime"]?.jsonPrimitive?.contentOrNull
                val cancelled = obj["cancelled"]?.jsonPrimitive?.booleanOrNull == true
                val platform = obj["rtTrack"]?.jsonPrimitive?.contentOrNull
                    ?: obj["track"]?.jsonPrimitive?.contentOrNull

                val plannedTime = normalizeHhMm(plannedRaw)
                val realtimeTime = rtRaw?.let { normalizeHhMm(it) }
                val delayMinutes = calculateDelayMinutes(plannedTime, realtimeTime)

                RmvDepartureDto(
                    line = line,
                    direction = direction,
                    plannedTime = plannedTime,
                    realtimeTime = realtimeTime,
                    delayMinutes = delayMinutes,
                    cancelled = cancelled,
                    platform = platform,
                    stopName = resolvedStop.name
                )
            }

            val response = RmvDeparturesResponse(
                success = true,
                source = "rmv_live",
                stopName = resolvedStop.name,
                stopId = resolvedStop.id,
                departures = parsed
            )
            departureCache[cacheKey] = nowMs to response
            response
        } catch (e: Exception) {
            buildFallbackDepartures(cleanName, destName, cleanLine, "RMV-Liveabfrage fehlgeschlagen (${e.message}), Fahrplan-Fallback aktiv.")
        }
    }

    private fun resolveStop(stopId: String?, stopName: String, apiKey: String): RmvStopDto? {
        if (!stopId.isNullOrBlank()) {
            return RmvStopDto(id = stopId, extId = stopId, name = stopName)
        }
        stopIdCache[stopName.lowercase()]?.let { return it }

        val encoded = URLEncoder.encode(stopName, StandardCharsets.UTF_8)
        val url = "$RMV_BASE_URL/location.name?accessId=$apiKey&input=$encoded&format=json&type=S&maxNo=5"
        val body = httpGet(url)
        val root = json.parseToJsonElement(body).jsonObject
        val first = extractArray(root["stopLocationOrCoordLocation"]).firstOrNull()
            ?.jsonObject?.get("StopLocation")?.jsonObject ?: return null

        val id = first["extId"]?.jsonPrimitive?.contentOrNull
            ?: first["id"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val name = first["name"]?.jsonPrimitive?.contentOrNull ?: stopName
        val dto = RmvStopDto(id = id, extId = id, name = name)
        stopIdCache[stopName.lowercase()] = dto
        return dto
    }

    private fun buildFallbackDepartures(
        stopName: String,
        destName: String?,
        lineFilter: String,
        customMessage: String? = null
    ): RmvDeparturesResponse {
        val line = lineFilter.ifBlank { "OF-85" }
        val direction = destName?.takeIf { it.isNotBlank() } ?: "Seligenstadt Merianschule"
        val now = LocalTime.now()
        val formatter = DateTimeFormatter.ofPattern("HH:mm")

        // Realistische Schulbus-Abfahrtszeiten morgens + tagsüber im 20/30-Minuten-Takt
        val baseTimes = listOf(
            LocalTime.of(6, 52),
            LocalTime.of(7, 12),
            LocalTime.of(7, 32),
            LocalTime.of(8, 12),
            LocalTime.of(8, 32)
        )
        val nextSlots = (0..4).map { idx ->
            val candidate = now.plusMinutes((12 + idx * 20).toLong())
            candidate.withSecond(0).withNano(0)
        }

        val combined = (baseTimes + nextSlots)
            .distinctBy { it.format(formatter) }
            .sortedBy { it }
            .take(6)

        val departures = combined.map { depTime ->
            val arrTime = depTime.plusMinutes(14)
            RmvDepartureDto(
                line = line,
                direction = direction,
                plannedTime = depTime.format(formatter),
                realtimeTime = null,
                delayMinutes = 0,
                cancelled = false,
                platform = "1",
                stopName = stopName,
                arrivalTimeAtSchool = arrTime.format(formatter),
                tripDurationMinutes = 14
            )
        }

        return RmvDeparturesResponse(
            success = true,
            source = "fallback_schedule",
            stopName = stopName,
            stopId = localFallbackStops.firstOrNull { it.name.equals(stopName, ignoreCase = true) }?.id.orEmpty(),
            departures = departures,
            message = customMessage ?: "Fahrplan-Vorschau aktiv (RMV_API_KEY auf dem Server noch nicht gesetzt)."
        )
    }

    private fun httpGet(url: String): String {
        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            error("HTTP ${response.statusCode()}")
        }
        return response.body()
    }

    private fun extractArray(element: JsonElement?): List<JsonElement> {
        return when (element) {
            is JsonArray -> element.jsonArray
            is JsonObject -> listOf(element)
            else -> emptyList()
        }
    }

    private fun normalizeHhMm(raw: String): String {
        val parts = raw.trim().split(":")
        return if (parts.size >= 2) "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}" else raw
    }

    private fun calculateDelayMinutes(planned: String, realtime: String?): Int {
        if (realtime.isNullOrBlank()) return 0
        val p = parseMinutes(planned) ?: return 0
        val r = parseMinutes(realtime) ?: return 0
        val diff = r - p
        return if (diff < -720) diff + 1440 else diff.coerceAtLeast(0)
    }

    private fun parseMinutes(hhmm: String): Int? {
        val parts = hhmm.split(":")
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun searchOsmNearbyStops(lat: Double, lon: Double, radiusMeters: Int): List<RmvStopDto> {
        return try {
            val r = radiusMeters.coerceIn(300, 5000)
            val query = """
                [out:json][timeout:8];
                (
                  node["highway"="bus_stop"]["name"](around:$r,$lat,$lon);
                  node["public_transport"="platform"]["name"](around:$r,$lat,$lon);
                  node["railway"~"station|halt"]["name"](around:$r,$lat,$lon);
                );
                out body 25;
            """.trimIndent()
            val body = httpPostForm(OVERPASS_URL, "data=" + URLEncoder.encode(query, StandardCharsets.UTF_8))
            parseOverpassStops(body, lat, lon).take(12)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchOsmStops(queryText: String, lat: Double?, lon: Double?): List<RmvStopDto> {
        return try {
            val sanitized = queryText.replace("\"", "").replace("\\", "").trim()
            if (sanitized.length < 2) return emptyList()
            val areaFilter = if (lat != null && lon != null) {
                "(around:30000,$lat,$lon)"
            } else {
                // Hessen-weit (RMV-Gebiet)
                "(49.39,7.77,51.66,10.24)"
            }
            val query = """
                [out:json][timeout:8];
                (
                  node["highway"="bus_stop"]["name"~"$sanitized",i]$areaFilter;
                  node["railway"~"station|halt"]["name"~"$sanitized",i]$areaFilter;
                );
                out body 20;
            """.trimIndent()
            val body = httpPostForm(OVERPASS_URL, "data=" + URLEncoder.encode(query, StandardCharsets.UTF_8))
            parseOverpassStops(body, lat, lon).take(15)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseOverpassStops(body: String, refLat: Double?, refLon: Double?): List<RmvStopDto> {
        val root = json.parseToJsonElement(body).jsonObject
        val elements = extractArray(root["elements"])
        val seen = HashSet<String>()
        val result = mutableListOf<RmvStopDto>()
        for (elem in elements) {
            val obj = elem.jsonObject
            val tags = obj["tags"]?.jsonObject ?: continue
            val name = tags["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: continue
            if (!seen.add(name.lowercase())) continue
            val sLat = obj["lat"]?.jsonPrimitive?.doubleOrNull
            val sLon = obj["lon"]?.jsonPrimitive?.doubleOrNull
            val dist = if (refLat != null && refLon != null && sLat != null && sLon != null) {
                haversineMeters(refLat, refLon, sLat, sLon)
            } else null
            val isRail = tags["railway"] != null
            result.add(
                RmvStopDto(
                    id = "",
                    extId = "",
                    name = name,
                    lat = sLat,
                    lon = sLon,
                    distanceMeters = dist,
                    products = if (isRail) listOf("Bahn") else listOf("Bus")
                )
            )
        }
        return sortStopsByDistance(result, refLat, refLon)
    }

    private fun httpPostForm(url: String, formBody: String): String {
        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(formBody))
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            error("HTTP ${response.statusCode()}")
        }
        return response.body()
    }

    private fun sortStopsByDistance(stops: List<RmvStopDto>, lat: Double?, lon: Double?): List<RmvStopDto> {
        if (lat == null || lon == null) return stops
        return stops.map { stop ->
            val sLat = stop.lat
            val sLon = stop.lon
            if (stop.distanceMeters == null && sLat != null && sLon != null) {
                stop.copy(distanceMeters = haversineMeters(lat, lon, sLat, sLon))
            } else {
                stop
            }
        }.sortedBy { it.distanceMeters ?: Int.MAX_VALUE }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (r * c).roundToInt()
    }
}
