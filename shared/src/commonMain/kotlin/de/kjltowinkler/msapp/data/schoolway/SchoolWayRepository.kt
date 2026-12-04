package de.kjltowinkler.msapp.data.schoolway

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.kjltowinkler.msapp.data.backend.createPlatformHttpClient
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Datenmodell für die Konfiguration "Mein Schulweg".
 * Entspricht den Figma-Entwürfen `settings#meinschulweg.png` und `settings#einstiegsheet.png`.
 */
@Serializable
data class SchoolWayConfig(
    val morningStartStop: String = "Mainhausen-Zellhausen Wiesenstraße",
    val morningStartStopId: String = "",
    val morningStartLat: Double? = null,
    val morningStartLon: Double? = null,
    val morningEndStop: String = "Seligenstadt Würzburger Straße (Kleingärten)",
    val morningEndStopId: String = "",
    val morningEndLat: Double? = null,
    val morningEndLon: Double? = null,
    val afternoonEndStop: String = "Mainhausen-Zellhausen Wiesenstraße",
    val afternoonEndStopId: String = "",
    val walkingMinutes: Int = 5,
    val morningRoutineMinutes: Int = 45,
    val arrivalBufferMinutes: Int = 5,
    val busLine: String = "OF-85",
    val preferredBusTime: String? = null,
    val preferredBusTimesByStart: Map<String, String> = emptyMap()
)

/**
 * Repository zur Verwaltung der Schulweg-Einstellungen, Haltestellen-Empfehlungen
 * und Echtzeit-RMV-Abfahrten.
 */
object SchoolWayRepository {

    private const val KEY_SCHOOL_WAY_CONFIG = "cached_school_way_config"
    private const val KEY_SCHOOL_WAY_RECOMMENDATIONS = "cached_school_way_recommendations"
    private const val KEY_SCHOOL_WAY_DEPARTURES = "cached_school_way_departures"
    private val json = Json { ignoreUnknownKeys = true }

    val defaultRecommendations: List<String> = listOf(
        "Mainhausen-Zellhausen Wiesenstraße",
        "Seligenstadt-Würzburger Straße (Kleingärten)",
        "Seligenstadt-Schwimmbad",
        "Seligenstadt Merianschule",
        "Seligenstadt Bahnhof",
        "Mainhausen-Mainflingen Bürgerhaus",
        "Mainhausen-Zellhausen Rathaus"
    )

    var currentConfig by mutableStateOf(loadPersistedConfig())
    var customRecommendations by mutableStateOf(loadPersistedRecommendations())
    var liveDepartures by mutableStateOf(loadPersistedDepartures())
    var liveSource by mutableStateOf("cached")
    var liveStatusMessage by mutableStateOf<String?>(null)
    var isLoadingDepartures by mutableStateOf(false)
    var lastUpdatedText by mutableStateOf("")

    private fun loadPersistedConfig(): SchoolWayConfig {
        val cached = PlatformStorage.getString(KEY_SCHOOL_WAY_CONFIG)
        if (!cached.isNullOrBlank()) {
            try {
                return json.decodeFromString<SchoolWayConfig>(cached)
            } catch (_: Throwable) {}
        }
        return SchoolWayConfig()
    }

    private fun persistConfig() {
        try {
            val jsonStr = json.encodeToString(currentConfig)
            PlatformStorage.setString(KEY_SCHOOL_WAY_CONFIG, jsonStr)
        } catch (_: Throwable) {}
    }

    private fun loadPersistedRecommendations(): List<String> {
        val cached = PlatformStorage.getString(KEY_SCHOOL_WAY_RECOMMENDATIONS)
        if (!cached.isNullOrBlank()) {
            try {
                return json.decodeFromString<List<String>>(cached)
            } catch (_: Throwable) {}
        }
        return defaultRecommendations
    }

    private fun persistRecommendations() {
        try {
            val jsonStr = json.encodeToString(customRecommendations)
            PlatformStorage.setString(KEY_SCHOOL_WAY_RECOMMENDATIONS, jsonStr)
        } catch (_: Throwable) {}
    }

    fun updateMorningStops(
        startStop: String,
        endStop: String,
        startStopId: String = currentConfig.morningStartStopId,
        endStopId: String = currentConfig.morningEndStopId,
        startLat: Double? = currentConfig.morningStartLat,
        startLon: Double? = currentConfig.morningStartLon,
        endLat: Double? = currentConfig.morningEndLat,
        endLon: Double? = currentConfig.morningEndLon
    ) {
        val startChanged = startStop != currentConfig.morningStartStop
        val endChanged = endStop != currentConfig.morningEndStop
        currentConfig = currentConfig.copy(
            morningStartStop = startStop,
            morningStartStopId = startStopId,
            morningStartLat = if (startChanged && startLat == currentConfig.morningStartLat) null else startLat,
            morningStartLon = if (startChanged && startLon == currentConfig.morningStartLon) null else startLon,
            morningEndStop = endStop,
            morningEndStopId = endStopId,
            morningEndLat = if (endChanged && endLat == currentConfig.morningEndLat) null else endLat,
            morningEndLon = if (endChanged && endLon == currentConfig.morningEndLon) null else endLon
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updateAfternoonStop(
        endStop: String,
        endStopId: String = currentConfig.afternoonEndStopId
    ) {
        currentConfig = currentConfig.copy(
            afternoonEndStop = endStop,
            afternoonEndStopId = endStopId
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updateWalkingMinutes(minutes: Int) {
        currentConfig = currentConfig.copy(
            walkingMinutes = minutes.coerceIn(1, 15)
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updateMorningRoutineMinutes(minutes: Int) {
        currentConfig = currentConfig.copy(
            morningRoutineMinutes = minutes.coerceIn(15, 90)
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updateArrivalBufferMinutes(minutes: Int) {
        currentConfig = currentConfig.copy(
            arrivalBufferMinutes = minutes.coerceIn(0, 30)
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updateBusLine(busLine: String) {
        currentConfig = currentConfig.copy(
            busLine = busLine.trim()
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updatePreferredBusTime(time: String?) {
        val normalized = time?.trim()?.takeIf { it.isNotBlank() }
        currentConfig = currentConfig.copy(preferredBusTime = normalized)
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun updatePreferredBusTimesByStart(selections: Map<String, String>) {
        val cleaned = selections.mapValues { it.value.trim() }.filterValues { it.isNotBlank() }
        currentConfig = currentConfig.copy(
            preferredBusTimesByStart = cleaned,
            preferredBusTime = null
        )
        persistConfig()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun resetToDefaults() {
        currentConfig = SchoolWayConfig()
        customRecommendations = defaultRecommendations
        persistConfig()
        persistRecommendations()
        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWay(currentConfig)
    }

    fun clearRecommendations() {
        customRecommendations = emptyList()
        persistRecommendations()
    }

    private fun loadPersistedDepartures(): List<RmvDepartureDto> {
        val cached = PlatformStorage.getString(KEY_SCHOOL_WAY_DEPARTURES)
        if (!cached.isNullOrBlank()) {
            try {
                return json.decodeFromString<List<RmvDepartureDto>>(cached)
            } catch (_: Throwable) {}
        }
        return emptyList()
    }

    private fun persistDepartures(departures: List<RmvDepartureDto>) {
        try {
            PlatformStorage.setString(KEY_SCHOOL_WAY_DEPARTURES, json.encodeToString(departures))
        } catch (_: Throwable) {}
    }

    private val directRmvClient by lazy { createPlatformHttpClient() }
    private val directRmvJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend fun resolveDirectRmvStop(
        key: String,
        stopId: String,
        stopName: String
    ): Pair<String, String>? {
        val cleanId = stopId.trim()
        val cleanName = stopName.trim()
        if (cleanId.isNotBlank()) {
            return cleanId to cleanName.ifBlank { cleanId }
        }
        if (cleanName.isBlank()) return null
        val stopUrl = "https://www.rmv.de/hapi/location.name?accessId=$key&input=${cleanName.encodeURLParameter()}&format=json&type=S&maxNo=5"
        val stopBody = directRmvClient.get(stopUrl).bodyAsText()
        val stopRoot = directRmvJson.parseToJsonElement(stopBody).jsonObject
        val stops = stopRoot["stopLocationOrCoordLocation"]?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["StopLocation"]?.jsonObject }
        val chosen = stops.firstOrNull {
            it["name"]?.jsonPrimitive?.content?.equals(cleanName, ignoreCase = true) == true
        } ?: stops.firstOrNull() ?: return null
        val extId = chosen["extId"]?.jsonPrimitive?.content
            ?: chosen["id"]?.jsonPrimitive?.content ?: return null
        val resolvedName = chosen["name"]?.jsonPrimitive?.content ?: cleanName
        return extId to resolvedName
    }

    private suspend fun fetchDirectRmvDepartures(
        stopId: String = "",
        stopName: String,
        destStopId: String = "",
        destName: String,
        lineFilter: String,
        date: String = "",
        time: String = "",
        searchForArrival: Boolean = false
    ): RmvDeparturesResponse? {
        val cleanName = stopName.trim()
        if (cleanName.isBlank() && stopId.isBlank()) return null
        val key = "afaf1ef1-1fc8-4654-b90a-45d583ee7985"
        return runCatching {
            val (extId, resolvedName) = resolveDirectRmvStop(key, stopId, cleanName) ?: return null
            val dateParam = if (date.isNotBlank()) "&date=${date.encodeURLParameter()}" else ""
            val timeParam = if (time.isNotBlank()) "&time=${time.encodeURLParameter()}" else ""
            val normFilter = lineFilter.trim().replace(" ", "").replace("-", "")

            val destResolved = if (destName.isNotBlank() || destStopId.isNotBlank()) {
                runCatching { resolveDirectRmvStop(key, destStopId, destName) }.getOrNull()
            } else null

            val tripParsed = if (destResolved != null && destResolved.first != extId) {
                runCatching {
                    val modeParam = if (searchForArrival) "&searchForArrival=1" else "&numF=6"
                    val tripUrl = "https://www.rmv.de/hapi/trip?accessId=$key" +
                        "&originId=${extId.encodeURLParameter()}" +
                        "&destId=${destResolved.first.encodeURLParameter()}" +
                        "&format=json$modeParam$dateParam$timeParam"
                    val tripBody = directRmvClient.get(tripUrl).bodyAsText()
                    val tripRoot = directRmvJson.parseToJsonElement(tripBody).jsonObject
                    val trips = tripRoot["Trip"]?.jsonArray.orEmpty()
                    trips.mapNotNull { tripElem ->
                        val legs = tripElem.jsonObject["LegList"]?.jsonObject?.get("Leg")?.jsonArray.orEmpty()
                            .map { it.jsonObject }
                        val jnyLegs = legs.filter { leg ->
                            val t = leg["type"]?.jsonPrimitive?.content
                            t == null || t.equals("JNY", ignoreCase = true)
                        }
                        val firstLeg = jnyLegs.firstOrNull() ?: return@mapNotNull null
                        val lastLeg = jnyLegs.lastOrNull() ?: firstLeg

                        val prodObj = firstLeg["Product"] as? kotlinx.serialization.json.JsonObject
                            ?: (firstLeg["Product"] as? kotlinx.serialization.json.JsonArray)
                                ?.firstOrNull()?.jsonObject
                        val rawLine = prodObj?.get("line")?.jsonPrimitive?.content
                            ?: firstLeg["name"]?.jsonPrimitive?.content
                            ?: return@mapNotNull null
                        val cleanLine = rawLine.trim().removePrefix("Bus").trim().ifBlank { rawLine.trim() }
                        if (normFilter.isNotBlank()) {
                            val normLine = cleanLine.replace(" ", "").replace("-", "")
                            if (!normLine.contains(normFilter, ignoreCase = true)) return@mapNotNull null
                        }

                        val originObj = firstLeg["Origin"]?.jsonObject ?: return@mapNotNull null
                        val destObj = lastLeg["Destination"]?.jsonObject ?: return@mapNotNull null
                        val plannedTime = originObj["time"]?.jsonPrimitive?.content?.take(5) ?: return@mapNotNull null
                        val rtTime = originObj["rtTime"]?.jsonPrimitive?.content?.take(5)
                        val cancelled = (firstLeg["cancelled"]?.jsonPrimitive?.booleanOrNull == true) ||
                            (originObj["cancelled"]?.jsonPrimitive?.booleanOrNull == true)
                        val platform = originObj["rtTrack"]?.jsonPrimitive?.content
                            ?: originObj["track"]?.jsonPrimitive?.content
                        val direction = firstLeg["direction"]?.jsonPrimitive?.content ?: destResolved.second

                        val delayMin = if (rtTime != null) {
                            val pParts = plannedTime.split(":")
                            val rParts = rtTime.split(":")
                            if (pParts.size == 2 && rParts.size == 2) {
                                val pM = (pParts[0].toIntOrNull() ?: 0) * 60 + (pParts[1].toIntOrNull() ?: 0)
                                val rM = (rParts[0].toIntOrNull() ?: 0) * 60 + (rParts[1].toIntOrNull() ?: 0)
                                (rM - pM).coerceAtLeast(0)
                            } else 0
                        } else 0

                        val arrTime = (destObj["rtTime"]?.jsonPrimitive?.content ?: destObj["time"]?.jsonPrimitive?.content)?.take(5)
                        val depEff = rtTime ?: plannedTime
                        val durationMin = if (arrTime != null) {
                            val depM = depEff.split(":").let { (h, m) -> (h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0) }
                            val arrM = arrTime.split(":").let { (h, m) -> (h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0) }
                            (arrM - depM).takeIf { it in 1..180 }
                        } else null

                        RmvDepartureDto(
                            line = cleanLine,
                            direction = direction,
                            plannedTime = plannedTime,
                            realtimeTime = rtTime,
                            delayMinutes = delayMin,
                            cancelled = cancelled,
                            platform = platform,
                            stopName = resolvedName,
                            arrivalTimeAtSchool = arrTime,
                            tripDurationMinutes = durationMin
                        )
                    }
                }.getOrNull().orEmpty()
            } else {
                emptyList()
            }

            if (tripParsed.isNotEmpty()) {
                return@runCatching RmvDeparturesResponse(
                    success = true,
                    source = "rmv_live",
                    stopName = resolvedName,
                    stopId = extId,
                    departures = tripParsed
                )
            }

            val boardUrl = "https://www.rmv.de/hapi/departureBoard?accessId=$key&id=${extId.encodeURLParameter()}&format=json&duration=120$dateParam$timeParam"
            val boardBody = directRmvClient.get(boardUrl).bodyAsText()
            val boardRoot = directRmvJson.parseToJsonElement(boardBody).jsonObject
            val rawDeps = boardRoot["Departure"]?.jsonArray.orEmpty()

            val parsed = rawDeps.mapNotNull { elem ->
                val obj = elem.jsonObject
                val prod = obj["ProductAtStop"]?.jsonObject
                val rawLine = prod?.get("line")?.jsonPrimitive?.content
                    ?: obj["name"]?.jsonPrimitive?.content
                    ?: ""
                val cleanLine = rawLine.trim().removePrefix("Bus").trim()
                if (normFilter.isNotBlank()) {
                    val normLine = cleanLine.replace(" ", "").replace("-", "")
                    if (!normLine.contains(normFilter, ignoreCase = true)) return@mapNotNull null
                }
                val plannedTime = obj["time"]?.jsonPrimitive?.content?.take(5) ?: return@mapNotNull null
                val rtTime = obj["rtTime"]?.jsonPrimitive?.content?.take(5)
                val cancelled = obj["cancelled"]?.jsonPrimitive?.booleanOrNull ?: false
                val direction = obj["direction"]?.jsonPrimitive?.content ?: destName
                val platform = obj["rtTrack"]?.jsonPrimitive?.content ?: obj["track"]?.jsonPrimitive?.content

                val delayMin = if (rtTime != null) {
                    val pParts = plannedTime.split(":")
                    val rParts = rtTime.split(":")
                    if (pParts.size == 2 && rParts.size == 2) {
                        val pM = (pParts[0].toIntOrNull() ?: 0) * 60 + (pParts[1].toIntOrNull() ?: 0)
                        val rM = (rParts[0].toIntOrNull() ?: 0) * 60 + (rParts[1].toIntOrNull() ?: 0)
                        (rM - pM).coerceAtLeast(0)
                    } else 0
                } else 0

                RmvDepartureDto(
                    line = cleanLine.ifBlank { rawLine },
                    direction = direction,
                    plannedTime = plannedTime,
                    realtimeTime = rtTime,
                    delayMinutes = delayMin,
                    cancelled = cancelled,
                    platform = platform,
                    stopName = resolvedName
                )
            }

            RmvDeparturesResponse(
                success = true,
                source = "rmv_live",
                stopName = resolvedName,
                stopId = extId,
                departures = parsed
            )
        }.getOrNull()
    }

    private suspend fun fetchDeparturesInternal(
        stopId: String,
        stopName: String,
        destStopId: String,
        destName: String,
        line: String,
        queryDate: String,
        queryTime: String,
        searchForArrival: Boolean
    ): Result<RmvDeparturesResponse> {
        val backendResult = de.kjltowinkler.msapp.data.backend.BackendApiClient.getTransitDepartures(
            stopId = stopId,
            stopName = stopName,
            destStopId = destStopId,
            destName = destName,
            line = line,
            duration = 120,
            date = queryDate,
            time = queryTime,
            searchForArrival = searchForArrival
        )

        val backendResp = backendResult.getOrNull()
        return if (backendResp != null && backendResp.source == "rmv_live") {
            backendResult
        } else {
            val direct = fetchDirectRmvDepartures(
                stopId = stopId,
                stopName = stopName,
                destStopId = destStopId,
                destName = destName,
                lineFilter = line,
                date = queryDate,
                time = queryTime,
                searchForArrival = searchForArrival
            )
            if (direct != null) Result.success(direct) else backendResult
        }
    }

    suspend fun fetchMorningDeparturesForStartTime(startTime: String): Result<RmvDeparturesResponse> {
        val config = currentConfig
        val (queryDate, queryTime) = SchoolWayPlanner.getQueryDateTimeForStartTime(startTime)
        return fetchDeparturesInternal(
            stopId = config.morningStartStopId,
            stopName = config.morningStartStop,
            destStopId = config.morningEndStopId,
            destName = config.morningEndStop,
            line = config.busLine,
            queryDate = queryDate,
            queryTime = queryTime,
            searchForArrival = true
        )
    }

    suspend fun refreshDepartures(isMorningDirection: Boolean = true): Result<RmvDeparturesResponse> {
        isLoadingDepartures = true
        val config = currentConfig
        val stopId = if (isMorningDirection) config.morningStartStopId else config.morningEndStopId
        val stopName = if (isMorningDirection) config.morningStartStop else config.morningEndStop
        val destStopId = if (isMorningDirection) config.morningEndStopId else config.afternoonEndStopId
        val destName = if (isMorningDirection) {
            config.morningEndStop
        } else {
            config.afternoonEndStop.ifBlank { config.morningStartStop }
        }

        val targetMorningQuery = if (isMorningDirection) {
            SchoolWayPlanner.getTargetMorningQueryDateTime()
        } else {
            null
        }
        val queryDate = targetMorningQuery?.first.orEmpty()
        val queryTime = targetMorningQuery?.second.orEmpty()

        val finalResult = fetchDeparturesInternal(
            stopId = stopId,
            stopName = stopName,
            destStopId = destStopId,
            destName = destName,
            line = config.busLine,
            queryDate = queryDate,
            queryTime = queryTime,
            searchForArrival = targetMorningQuery != null
        )

        finalResult.onSuccess { response ->
            liveDepartures = response.departures
            liveSource = response.source
            liveStatusMessage = response.message
            val now = de.kjltowinkler.msapp.data.task.getCurrentTime()
            val h = now.hour.toString().padStart(2, '0')
            val m = now.minute.toString().padStart(2, '0')
            lastUpdatedText = "$h:$m Uhr"
            persistDepartures(response.departures)
            SchoolWayPlanner.checkAndNotifyDelays(response.departures)
            if (!isMorningDirection) {
                SchoolWayPlanner.checkAndNotifyRelaxedDismissal(response.departures)
            }
        }.onFailure { err ->
            liveStatusMessage = err.message ?: "Verbindung fehlgeschlagen"
        }

        isLoadingDepartures = false
        return finalResult
    }
}
