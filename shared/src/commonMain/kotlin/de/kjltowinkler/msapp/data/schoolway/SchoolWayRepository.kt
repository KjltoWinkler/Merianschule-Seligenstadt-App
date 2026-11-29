package de.kjltowinkler.msapp.data.schoolway

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Datenmodell für die Konfiguration "Mein Schulweg".
 * Entspricht den Figma-Entwürfen `settings#meinschulweg.png` und `settings#einstiegsheet.png`.
 */
@Serializable
data class SchoolWayConfig(
    val morningStartStop: String = "Mainhausen-Zellhausen Wiesenstraße",
    val morningStartStopId: String = "",
    val morningEndStop: String = "Seligenstadt Würzburger Straße (Kleingärten)",
    val morningEndStopId: String = "",
    val afternoonEndStop: String = "Mainhausen-Zellhausen Wiesenstraße",
    val afternoonEndStopId: String = "",
    val walkingMinutes: Int = 5,
    val morningRoutineMinutes: Int = 45,
    val arrivalBufferMinutes: Int = 5,
    val busLine: String = "OF-85"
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
        endStopId: String = currentConfig.morningEndStopId
    ) {
        currentConfig = currentConfig.copy(
            morningStartStop = startStop,
            morningStartStopId = startStopId,
            morningEndStop = endStop,
            morningEndStopId = endStopId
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

    fun updateBusLine(busLine: String) {
        currentConfig = currentConfig.copy(
            busLine = busLine.trim()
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

    suspend fun refreshDepartures(isMorningDirection: Boolean = true): Result<RmvDeparturesResponse> {
        isLoadingDepartures = true
        val config = currentConfig
        val stopId = if (isMorningDirection) config.morningStartStopId else config.morningEndStopId
        val stopName = if (isMorningDirection) config.morningStartStop else config.morningEndStop
        val destName = if (isMorningDirection) config.morningEndStop else config.afternoonEndStop

        val result = de.kjltowinkler.msapp.data.backend.BackendApiClient.getTransitDepartures(
            stopId = stopId,
            stopName = stopName,
            destName = destName,
            line = config.busLine,
            duration = 120
        )

        result.onSuccess { response ->
            liveDepartures = response.departures
            liveSource = response.source
            liveStatusMessage = response.message
            val now = de.kjltowinkler.msapp.data.task.getCurrentTime()
            val h = now.hour.toString().padStart(2, '0')
            val m = now.minute.toString().padStart(2, '0')
            lastUpdatedText = "$h:$m Uhr"
            persistDepartures(response.departures)
        }.onFailure { err ->
            liveStatusMessage = err.message ?: "Verbindung fehlgeschlagen"
        }

        isLoadingDepartures = false
        return result
    }
}
