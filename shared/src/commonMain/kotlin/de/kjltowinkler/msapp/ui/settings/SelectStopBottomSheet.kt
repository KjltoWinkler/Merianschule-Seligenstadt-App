package de.kjltowinkler.msapp.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.backend.createPlatformHttpClient
import de.kjltowinkler.msapp.data.schoolway.RmvStopDto
import de.kjltowinkler.msapp.data.schoolway.SchoolWayRepository
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.util.GeoPoint
import de.kjltowinkler.msapp.util.PlatformLocationProvider
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.textCursor

enum class StopSelectionTarget {
    START,
    END
}

/**
 * Bottom-Sheet exakt nach Figma-Design `settings#einstiegsheet.png` & `settings#zielstellesheet.png`:
 *
 * - Erscheint beim Klick auf "Einstiegshaltestelle" oder "Zielhaltestelle"
 * - Header mit Titel "Haltestelle wählen" und rundem Schließen-Button
 * - Zwei separate abgerundete Pillen-Felder:
 *     1. "Einstiegshaltestelle wählen" mit Kreis-Icon
 *     2. "Deine Zielhaltestelle" mit Location-Pin-Icon
 * - Vertikal gestrichelte Verbindungslinie zwischen beiden Feldern
 * - Sektion "Empfehlungen" mit Trennlinien
 * - Haltestellen in Hellgrün (`#ABD0AA`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectStopBottomSheet(
    initialTarget: StopSelectionTarget = StopSelectionTarget.START,
    onDismissRequest: () -> Unit,
    useMaterialYou: Boolean = false,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val config = SchoolWayRepository.currentConfig
    val isStart = initialTarget == StopSelectionTarget.START
    val isEnd = initialTarget == StopSelectionTarget.END

    var startStopTextFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = config.morningStartStop,
                selection = if (isStart) TextRange(0, config.morningStartStop.length) else TextRange.Zero
            )
        )
    }
    var endStopTextFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = config.morningEndStop,
                selection = if (isEnd) TextRange(0, config.morningEndStop.length) else TextRange.Zero
            )
        )
    }
    var selectedStartStopId by remember { mutableStateOf(config.morningStartStopId) }
    var selectedEndStopId by remember { mutableStateOf(config.morningEndStopId) }

    val startFocusRequester = remember { FocusRequester() }
    val endFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val recommendations = SchoolWayRepository.customRecommendations
    val scope = rememberCoroutineScope()
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var hasLocationPermission by remember { mutableStateOf(PlatformLocationProvider.hasLocationPermission()) }
    var nearbyStops by remember {
        mutableStateOf<List<de.kjltowinkler.msapp.data.schoolway.RmvStopDto>>(emptyList())
    }
    var remoteStops by remember {
        mutableStateOf<List<RmvStopDto>>(emptyList())
    }
    var isSearchingStops by remember { mutableStateOf(false) }
    var hasUserTyped by remember { mutableStateOf(false) }
    val directRmvClient = remember { createPlatformHttpClient() }
    val directRmvJson = remember { Json { ignoreUnknownKeys = true; isLenient = true } }

    suspend fun searchStopsDirectRmv(query: String): List<RmvStopDto> {
        return runCatching {
            val encoded = query.encodeURLParameter()
            val url = "https://www.rmv.de/hapi/location.name?accessId=afaf1ef1-1fc8-4654-b90a-45d583ee7985&input=$encoded&format=json&type=S&maxNo=12"
            val body = directRmvClient.get(url).bodyAsText()
            val root = directRmvJson.parseToJsonElement(body).jsonObject
            root["stopLocationOrCoordLocation"]?.jsonArray.orEmpty().mapNotNull { elem ->
                val obj = elem.jsonObject["StopLocation"]?.jsonObject ?: return@mapNotNull null
                val id = obj["extId"]?.jsonPrimitive?.content ?: obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull
                val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull
                RmvStopDto(id = id, extId = id, name = name, lat = lat, lon = lon, products = listOf("Bus"))
            }
        }.getOrElse { emptyList() }
    }

    val schoolLat = 50.04009
    val schoolLon = 8.974561

    suspend fun loadNearbyFromGps() {
        isSearchingStops = true
        val loc = PlatformLocationProvider.getCurrentLocation()
        if (loc != null) {
            userLocation = loc
            val res = de.kjltowinkler.msapp.data.backend.BackendApiClient.getNearbyTransitStops(loc.lat, loc.lon)
            res.onSuccess { response ->
                nearbyStops = response.stops
            }
        }
        isSearchingStops = false
    }

    suspend fun loadNearbyFromSchool() {
        isSearchingStops = true
        val res = de.kjltowinkler.msapp.data.backend.BackendApiClient.getNearbyTransitStops(schoolLat, schoolLon)
        res.onSuccess { response ->
            nearbyStops = response.stops
        }
        isSearchingStops = false
    }

    LaunchedEffect(hasLocationPermission, isEnd) {
        if (isEnd) {
            loadNearbyFromSchool()
        } else if (hasLocationPermission) {
            loadNearbyFromGps()
        }
    }

    val activeQuery = if (isStart) startStopTextFieldValue.text else endStopTextFieldValue.text

    LaunchedEffect(activeQuery, userLocation, hasUserTyped) {
        val q = activeQuery.trim()
        if (q.length < 2) {
            remoteStops = emptyList()
            isSearchingStops = false
            return@LaunchedEffect
        }
        if (!hasUserTyped) {
            return@LaunchedEffect
        }
        delay(250)
        isSearchingStops = true
        val res = de.kjltowinkler.msapp.data.backend.BackendApiClient.searchTransitStops(
            query = q,
            lat = if (isEnd) schoolLat else userLocation?.lat,
            lon = if (isEnd) schoolLon else userLocation?.lon
        )
        val backendResponse = res.getOrNull()
        val backendStops = if (backendResponse != null && backendResponse.source == "rmv_live") {
            backendResponse.stops
        } else {
            emptyList()
        }
        remoteStops = backendStops.ifEmpty { searchStopsDirectRmv(q) }
        isSearchingStops = false
    }

    LaunchedEffect(Unit) {
        delay(150)
        try {
            if (isStart) {
                startStopTextFieldValue = startStopTextFieldValue.copy(
                    selection = TextRange(0, startStopTextFieldValue.text.length)
                )
                startFocusRequester.requestFocus()
            } else {
                endStopTextFieldValue = endStopTextFieldValue.copy(
                    selection = TextRange(0, endStopTextFieldValue.text.length)
                )
                endFocusRequester.requestFocus()
            }
            keyboardController?.show()
        } catch (_: Exception) {
        }
    }

    val showSearchDropdown = hasUserTyped && activeQuery.trim().length >= 2

    fun selectStopAndClose(stop: RmvStopDto) {
        val stopName = stop.name
        val stopId = stop.extId.ifBlank { stop.id }
        if (isStart) {
            SchoolWayRepository.updateMorningStops(
                startStop = stopName,
                endStop = endStopTextFieldValue.text,
                startStopId = stopId,
                endStopId = selectedEndStopId,
                startLat = stop.lat,
                startLon = stop.lon
            )
        } else {
            SchoolWayRepository.updateMorningStops(
                startStop = startStopTextFieldValue.text,
                endStop = stopName,
                startStopId = selectedStartStopId,
                endStopId = stopId,
                endLat = stop.lat,
                endLon = stop.lon
            )
        }
        onDismissRequest()
    }

    // Exakte Figma-Farben aus settings#einstiegsheet.png & settings#zielstellesheet.png
    val sheetContainerColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        Color(0xFF151B15) // Exakter Figma Hex-Wert
    }

    val dragHandleColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    } else {
        Color(0xFF484E47)
    }

    val closeButtonBg = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        Color(0xFF222822)
    }

    val closeIconTint = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFFB0B8AE)
    }

    val pillBackground = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        Color(0xFF0C0F0B) // Exakter Figma Hex-Wert für die beiden Haltestellen-Pillen
    }

    val textPrimary = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurface
    } else {
        Color(0xFFE4EDE0)
    }

    val textSecondary = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFFA5ADA2)
    }

    val activeAccent = if (useMaterialYou) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(0xFFABD0AA) // Exakter Figma Hex-Wert für empfohlene Haltestellen
    }

    val dividerColor = Color(0xFF1E251E)

    ModalBottomSheet(
        onDismissRequest = {
            SchoolWayRepository.updateMorningStops(
                startStop = startStopTextFieldValue.text,
                endStop = endStopTextFieldValue.text,
                startStopId = selectedStartStopId,
                endStopId = selectedEndStopId
            )
            onDismissRequest()
        },
        sheetState = sheetState,
        containerColor = sheetContainerColor,
        contentColor = textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(34.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(dragHandleColor)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(520.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp)
        ) {
            // --- TITELLEISTE: "Haltestelle wählen" & runder Schließen-Button ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Haltestelle wählen",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = getQuicksandFontFamily(),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textPrimary
                    )
                )

                IconButton(
                    onClick = {
                        SchoolWayRepository.updateMorningStops(
                            startStop = startStopTextFieldValue.text,
                            endStop = endStopTextFieldValue.text,
                            startStopId = selectedStartStopId,
                            endStopId = selectedEndStopId
                        )
                        onDismissRequest()
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(closeButtonBg)
                        .handCursor()
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_close),
                        contentDescription = "Schließen",
                        tint = closeIconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // --- ZWEI SEPARATE PILLEN MIT GESTRICHELTER VERBINDUNGSLINIE ---
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                // 1. Pille: Einstiegshaltestelle (settings#einstiegsheet.png aktiv / settings#zielstellesheet.png inaktiv)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(27.dp))
                        .background(pillBackground)
                        .then(
                            if (isStart) {
                                Modifier
                                    .clickable {
                                        startFocusRequester.requestFocus()
                                        keyboardController?.show()
                                    }
                                    .handCursor()
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Kreis-Icon für Start (Weiß/textPrimary wenn aktiv, Grau/textSecondary wenn inaktiv)
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .border(
                                width = 1.5.dp,
                                color = if (isStart) textPrimary else textSecondary,
                                shape = CircleShape
                            )
                    )

                    Spacer(modifier = Modifier.width(14.dp))

                    BasicTextField(
                        value = startStopTextFieldValue,
                        onValueChange = {
                            if (isStart) {
                                if (it.text != startStopTextFieldValue.text) {
                                    hasUserTyped = true
                                }
                                startStopTextFieldValue = it
                            }
                        },
                        readOnly = !isStart,
                        enabled = isStart,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (isStart) Modifier.focusRequester(startFocusRequester) else Modifier)
                            .textCursor(isStart),
                        textStyle = TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal,
                            color = if (isStart) textPrimary else textSecondary
                        ),
                        cursorBrush = SolidColor(textPrimary),
                        singleLine = true,
                        decorationBox = { innerTextField ->
                            if (startStopTextFieldValue.text.isEmpty()) {
                                Text(
                                    text = "Einstiegshaltestelle wählen",
                                    style = TextStyle(
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Normal,
                                        color = if (isStart) textPrimary else textSecondary
                                    )
                                )
                            }
                            innerTextField()
                        }
                    )
                }

                // Routen-Verbindung zwischen den beiden Pillen ("von dort nach da")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .padding(start = 21.5.dp) // Zentriert unter dem 15.dp Start-Kreis (18dp + 7.5dp = 25.5dp)
                            .width(8.dp)
                            .fillMaxHeight()
                    ) {
                        val cx = size.width / 2f
                        val dotColor = activeAccent.copy(alpha = 0.85f)
                        val dotRadius = 1.6.dp.toPx()

                        // Zwei Routenpunkte + kleiner Richtungspfeil nach unten
                        drawCircle(
                            color = dotColor.copy(alpha = 0.55f),
                            radius = dotRadius,
                            center = Offset(cx, size.height * 0.22f)
                        )
                        drawCircle(
                            color = dotColor.copy(alpha = 0.8f),
                            radius = dotRadius,
                            center = Offset(cx, size.height * 0.50f)
                        )

                        // Kleiner Richtungspfeil nach unten zur Zielhaltestelle
                        val arrowY = size.height * 0.82f
                        val arrowWing = 3.dp.toPx()
                        val arrowHeight = 2.6.dp.toPx()
                        val stroke = 1.6.dp.toPx()
                        drawLine(
                            color = dotColor,
                            start = Offset(cx - arrowWing, arrowY - arrowHeight),
                            end = Offset(cx, arrowY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = dotColor,
                            start = Offset(cx + arrowWing, arrowY - arrowHeight),
                            end = Offset(cx, arrowY),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }
                }

                // 2. Pille: Zielhaltestelle (settings#zielstellesheet.png aktiv / settings#einstiegsheet.png inaktiv)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(27.dp))
                        .background(pillBackground)
                        .then(
                            if (isEnd) {
                                Modifier
                                    .clickable {
                                        endFocusRequester.requestFocus()
                                        keyboardController?.show()
                                    }
                                    .handCursor()
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Location-Pin für Ziel (Weiß/textPrimary wenn aktiv, Grau/textSecondary wenn inaktiv)
                    Icon(
                        painter = painterResource(Res.drawable.ic_location_on),
                        contentDescription = null,
                        tint = if (isEnd) textPrimary else textSecondary,
                        modifier = Modifier.size(17.dp)
                    )

                    Spacer(modifier = Modifier.width(13.dp))

                    BasicTextField(
                        value = endStopTextFieldValue,
                        onValueChange = {
                            if (isEnd) {
                                if (it.text != endStopTextFieldValue.text) {
                                    hasUserTyped = true
                                }
                                endStopTextFieldValue = it
                            }
                        },
                        readOnly = !isEnd,
                        enabled = isEnd,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (isEnd) Modifier.focusRequester(endFocusRequester) else Modifier)
                            .textCursor(isEnd),
                        textStyle = TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal,
                            color = if (isEnd) textPrimary else textSecondary
                        ),
                        cursorBrush = SolidColor(textPrimary),
                        singleLine = true,
                        decorationBox = { innerTextField ->
                            if (endStopTextFieldValue.text.isEmpty()) {
                                Text(
                                    text = "Deine Zielhaltestelle",
                                    style = TextStyle(
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Normal,
                                        color = if (isEnd) textPrimary else textSecondary
                                    )
                                )
                            }
                            innerTextField()
                        }
                    )
                }

            }

            Spacer(modifier = Modifier.height(16.dp))

            // Fester, scrollbarer Ergebnisbereich, damit das BottomSheet beim Tippen nie springt
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (showSearchDropdown) {
                    StopSearchDropdown(
                        query = activeQuery.trim(),
                        stops = remoteStops,
                        isSearching = isSearchingStops,
                        containerColor = pillBackground,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accentColor = activeAccent,
                        dividerColor = dividerColor,
                        onSelectStop = ::selectStopAndClose
                    )
                } else {
                    // --- EMPFEHLUNGEN / IN DEINER NÄHE ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val sectionTitle = when {
                    remoteStops.isNotEmpty() -> "Gefundene Haltestellen"
                    nearbyStops.isNotEmpty() -> if (isEnd) "In der Nähe der Schule" else "In deiner Nähe"
                    else -> "Empfehlungen"
                }
                Text(
                    text = sectionTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Normal,
                        color = textPrimary
                    )
                )
                if (isSearchingStops) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = activeAccent
                    )
                }
            }

            if (!isEnd && !hasLocationPermission && remoteStops.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(pillBackground)
                        .clickable {
                            PlatformLocationProvider.requestLocationPermission { granted ->
                                hasLocationPermission = granted
                                if (granted) {
                                    scope.launch { loadNearbyFromGps() }
                                }
                            }
                        }
                        .handCursor()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Standort für Haltestellen in deiner Nähe aktivieren",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = activeAccent,
                            fontSize = 13.sp
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Aktivieren",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = activeAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }

            val displayedStops = when {
                remoteStops.isNotEmpty() -> remoteStops
                nearbyStops.isNotEmpty() -> nearbyStops
                else -> recommendations.map {
                    de.kjltowinkler.msapp.data.schoolway.RmvStopDto(id = "", extId = "", name = it)
                }
            }

            // Liste der Haltestellen mit Trennlinien
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
            ) {
                itemsIndexed(displayedStops) { index, stop ->
                    val stopName = stop.name
                    val stopId = stop.extId.ifBlank { stop.id }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectStopAndClose(stop) }
                            .handCursor()
                            .padding(vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Kreis-Icon
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .border(
                                    width = 1.5.dp,
                                    color = textSecondary,
                                    shape = CircleShape
                                )
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Text(
                            text = stopName,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                                color = activeAccent
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        stop.distanceMeters?.let { dist ->
                            val distLabel = if (dist < 1000) {
                                "$dist m"
                            } else {
                                val kmTenths = (dist / 100)
                                "${kmTenths / 10}.${kmTenths % 10} km"
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = distLabel,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = textSecondary,
                                    fontSize = 12.5.sp
                                )
                            )
                        }
                    }

                    if (index < displayedStops.size - 1) {
                        HorizontalDivider(
                            thickness = 0.8.dp,
                            color = dividerColor
                        )
                    }
                }
            }
                }
            }
        }
    }
}

@Composable
private fun StopSearchDropdown(
    query: String,
    stops: List<RmvStopDto>,
    isSearching: Boolean,
    containerColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    accentColor: Color,
    dividerColor: Color,
    onSelectStop: (RmvStopDto) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accentColor.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isSearching) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = accentColor
                    )
                    Text(
                        text = "Suche Haltestellen...",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = textSecondary,
                            fontSize = 14.sp
                        )
                    )
                }
            } else if (stops.isEmpty()) {
                Text(
                    text = "Keine Haltestellen für „$query“ gefunden",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = textSecondary,
                        fontSize = 14.sp
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                ) {
                    itemsIndexed(stops) { index, stop ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectStop(stop) }
                                .handCursor()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .border(width = 1.5.dp, color = accentColor, shape = CircleShape)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stop.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = textPrimary,
                                    fontSize = 15.sp
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (index < stops.lastIndex) {
                            HorizontalDivider(thickness = 1.dp, color = dividerColor)
                        }
                    }
                }
            }
        }
    }
}
