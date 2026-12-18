package de.kjltowinkler.msapp.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.data.schoolway.SchoolWayPlanner
import de.kjltowinkler.msapp.data.schoolway.SchoolWayRepository
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.ui.components.PredictiveBackContainer
import kotlin.math.max
import kotlin.math.min
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Einstellungen-Screen für "Mein Schulweg" exakt nach Figma-Design `settings#meinschulweg.png`:
 *
 * - Top-Bar mit Zurück-Pfeil, Titel "Mein Schulweg" und 3-Punkte-Menü
 * - Bereich 1: "Hinfahrt (Morgens)" mit Einstiegshaltestelle & Zielhaltestelle
 *   -> Beim Klick auf "Einstiegshaltestelle" oder "Zielhaltestelle" öffnet sich
 *      das Bottom-Sheet nach `settings#einstiegsheet.png`
 * - Bereich 2: "Rückfahrt (Nachmittags)" mit Ausstiegshaltestelle & Gehzeit zum Bussteig
 * - Interaktiver Gehzeit-Slider / Stepper mit Minus-/Plus-Buttons und Pill-Thumb
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolWayScreen(
    onBackClicked: () -> Unit,
    modifier: Modifier = Modifier,
    useMaterialYou: Boolean = true
) {
    val config = SchoolWayRepository.currentConfig
    val departures = SchoolWayRepository.liveDepartures
    var activeStopSheet by remember { mutableStateOf<StopSelectionTarget?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showBusTimeDialog by remember { mutableStateOf(false) }

    // Bei geöffnetem Dropdown-Menü schließt die Zurück-Geste dieses Menü
    PredictiveBackContainer(
        enabled = showOverflowMenu,
        onBack = { showOverflowMenu = false }
    ) {}

    // Farbwerte: Exakte Figma-Werte mit Material You Fallback
    val screenBackground = if (useMaterialYou) {
        MaterialTheme.colorScheme.background
    } else {
        Color(0xFF0C0F0B)
    }

    val cardBackground = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        Color(0xFF151B15)
    }

    val backButtonBg = MaterialTheme.colorScheme.surfaceContainerHigh

    val textPrimary = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurface
    } else {
        Color(0xFFDFE9DE)
    }

    val textSecondary = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFFA5ADA2)
    }

    val categoryHeaderColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(0xFFF7FFBC) // Exakter Figma-Hexwert für Hinfahrt/Rückfahrt Überschriften
    }

    val accentColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(0xFFABD0AA) // Exakter Figma-Hexwert für Slider-Füllung & Buttons
    }

    val sliderTrackInactive = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        Color(0xFF202820) // Exakter Figma-Hexwert für inaktiven Slider-Track
    }

    val dividerColor = screenBackground

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = screenBackground
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // --- TOP BAR (Zurück-Pfeil, Titel, 3-Punkte-Menü) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClicked,
                    modifier = Modifier
                        .size(40.dp)
                        .handCursor()
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_arrow_back),
                        contentDescription = "Zurück",
                        tint = textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Text(
                    text = "Mein Schulweg",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = getQuicksandFontFamily(),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Normal,
                        color = textPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_more_vert),
                            contentDescription = "Weitere Optionen",
                            tint = textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Auf Standard zurücksetzen") },
                            onClick = {
                                SchoolWayRepository.resetToDefaults()
                                showOverflowMenu = false
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // --- GANZ OBEN: MEIN SCHULWEG AKTIVIEREN / DEAKTIVIEREN ---
            val schoolWayEnabled = de.kjltowinkler.msapp.data.settings.SettingsRepository.settings.schoolWayEnabled

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBackground,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .handCursor()
                    .clickable {
                        de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWayEnabled(!schoolWayEnabled)
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mein Schulweg",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = textPrimary
                            )
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (schoolWayEnabled) {
                                "Aktiviert (Startseiten-Karte sichtbar)"
                            } else {
                                "Deaktiviert (Startseiten-Karte ausgeblendet)"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                color = textSecondary
                            )
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Switch(
                        checked = schoolWayEnabled,
                        onCheckedChange = { enabled ->
                            de.kjltowinkler.msapp.data.settings.SettingsRepository.updateSchoolWayEnabled(enabled)
                        },
                        modifier = Modifier.handCursor()
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // --- LIVE-VORSCHAU: Nächster Bus, Losgehen & Aufstehen ---
            SchoolWayLiveCard(useMaterialYou = useMaterialYou)

            Spacer(modifier = Modifier.height(24.dp))

            // --- BEREICH 1: Hinfahrt (Morgens) ---
            Text(
                text = "Hinfahrt (Morgens)",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Normal,
                    color = categoryHeaderColor
                ),
                modifier = Modifier.padding(start = 8.dp, bottom = 10.dp, top = 4.dp)
            )

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Item 1: Einstiegshaltestelle (öffnet einstiegsheet.png)
                    SchoolWayItemRow(
                        title = "Einstiegshaltestelle",
                        subtitle = config.morningStartStop,
                        titleColor = textPrimary,
                        subtitleColor = textSecondary,
                        onClick = { activeStopSheet = StopSelectionTarget.START }
                    )

                    HorizontalDivider(thickness = 1.dp, color = dividerColor)

                    // Item 2: Zielhaltestelle (öffnet einstiegsheet.png)
                    SchoolWayItemRow(
                        title = "Zielhaltestelle",
                        subtitle = config.morningEndStop,
                        titleColor = textPrimary,
                        subtitleColor = textSecondary,
                        onClick = { activeStopSheet = StopSelectionTarget.END }
                    )

                    HorizontalDivider(thickness = 1.dp, color = dividerColor)

                    // Item 3: Bevorzugter Bus (Abfahrtszeit je Unterrichtsbeginn wählen)
                    val busSummary = if (config.preferredBusTimesByStart.isNotEmpty()) {
                        config.preferredBusTimesByStart.entries
                            .sortedBy { SchoolWayPlanner.parseMinutes(it.key) ?: Int.MAX_VALUE }
                            .joinToString(" • ") { "${it.key} → ${it.value} Uhr" }
                    } else {
                        config.preferredBusTime?.let { "$it Uhr (pünktlich zum Unterricht)" }
                            ?: "Automatisch (je nach Unterrichtsbeginn)"
                    }
                    SchoolWayItemRow(
                        title = "Bevorzugter Bus",
                        subtitle = busSummary,
                        titleColor = textPrimary,
                        subtitleColor = textSecondary,
                        onClick = { showBusTimeDialog = true }
                    )

                    HorizontalDivider(thickness = 1.dp, color = dividerColor)

                    // Item 5: Ankunftspuffer an der Zielhaltestelle vor Unterrichtsbeginn
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Text(
                            text = "Puffer vor Unterrichtsbeginn",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.5.sp,
                                fontWeight = FontWeight.Normal,
                                color = textPrimary
                            )
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = if (config.arrivalBufferMinutes == 0) {
                                "Pünktlich zum Unterrichtsbeginn an der Haltestelle"
                            } else {
                                "${config.arrivalBufferMinutes} Min. vor Unterrichtsbeginn an der Haltestelle"
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                                color = textSecondary,
                                lineHeight = 21.sp
                            )
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    if (config.arrivalBufferMinutes > 0) {
                                        SchoolWayRepository.updateArrivalBufferMinutes(
                                            (config.arrivalBufferMinutes - 5).coerceAtLeast(0)
                                        )
                                    }
                                },
                                enabled = config.arrivalBufferMinutes > 0,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_remove),
                                    contentDescription = "Ankunftspuffer verringern",
                                    tint = if (config.arrivalBufferMinutes > 0) accentColor else accentColor.copy(alpha = 0.38f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            StepsSlider(
                                value = config.arrivalBufferMinutes,
                                onValueChange = { SchoolWayRepository.updateArrivalBufferMinutes(it) },
                                activeColor = accentColor,
                                inactiveColor = sliderTrackInactive,
                                cardBackground = cardBackground,
                                minValue = 0,
                                maxValue = 30,
                                stepSize = 5,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            )

                            Spacer(modifier = Modifier.width(14.dp))

                            IconButton(
                                onClick = {
                                    if (config.arrivalBufferMinutes < 30) {
                                        SchoolWayRepository.updateArrivalBufferMinutes(
                                            (config.arrivalBufferMinutes + 5).coerceAtMost(30)
                                        )
                                    }
                                },
                                enabled = config.arrivalBufferMinutes < 30,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_add),
                                    contentDescription = "Ankunftspuffer erhöhen",
                                    tint = if (config.arrivalBufferMinutes < 30) accentColor else accentColor.copy(alpha = 0.38f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // --- BEREICH 2: Rückfahrt (Nachmittags) ---
            Text(
                text = "Rückfahrt (Nachmittags)",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Normal,
                    color = categoryHeaderColor
                ),
                modifier = Modifier.padding(start = 8.dp, bottom = 10.dp, top = 4.dp)
            )

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Item 1: Ausstiegshaltestelle
                    SchoolWayItemRow(
                        title = "Ausstiegshaltestelle",
                        subtitle = config.afternoonEndStop,
                        titleColor = textPrimary,
                        subtitleColor = textSecondary,
                        onClick = null
                    )

                    HorizontalDivider(thickness = 1.dp, color = dividerColor)

                    // Item 2: Gehzeit zum Bussteig mit Stepper & Slider
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Text(
                            text = "Gehzeit zum Bussteig",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.5.sp,
                                fontWeight = FontWeight.Normal,
                                color = textPrimary
                            )
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = "${config.walkingMinutes} Min. Fußweg vom\nKlassenzimmer",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                                color = textSecondary,
                                lineHeight = 21.sp
                            )
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        // Custom Stepper / Slider Row im Google Apps / Material 3 Expressive Design
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Minus Button (schlichtes Icon ohne Hintergrund wie in Android Einstellungen)
                            IconButton(
                                onClick = {
                                    if (config.walkingMinutes > 1) {
                                        SchoolWayRepository.updateWalkingMinutes(config.walkingMinutes - 1)
                                    }
                                },
                                enabled = config.walkingMinutes > 1,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_remove),
                                    contentDescription = "Gehzeit verringern",
                                    tint = if (config.walkingMinutes > 1) accentColor else accentColor.copy(alpha = 0.38f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            // Steps-Slider im Google Apps / Material 3 Expressive Design
                            StepsSlider(
                                value = config.walkingMinutes,
                                onValueChange = { SchoolWayRepository.updateWalkingMinutes(it) },
                                activeColor = accentColor,
                                inactiveColor = sliderTrackInactive,
                                cardBackground = cardBackground,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            )

                            Spacer(modifier = Modifier.width(14.dp))

                            // Plus Button (schlichtes Icon ohne Hintergrund wie in Android Einstellungen)
                            IconButton(
                                onClick = {
                                    if (config.walkingMinutes < 10) {
                                        SchoolWayRepository.updateWalkingMinutes(config.walkingMinutes + 1)
                                    }
                                },
                                enabled = config.walkingMinutes < 10,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_add),
                                    contentDescription = "Gehzeit erhöhen",
                                    tint = if (config.walkingMinutes < 10) accentColor else accentColor.copy(alpha = 0.38f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // --- BEREICH 3: Morgenroutine & Aufstehzeit ---
            Text(
                text = "Morgenroutine & Wecker",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Normal,
                    color = categoryHeaderColor
                ),
                modifier = Modifier.padding(start = 8.dp, bottom = 10.dp, top = 4.dp)
            )

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cardBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = "Zeit zum Fertigmachen",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.5.sp,
                            fontWeight = FontWeight.Normal,
                            color = textPrimary
                        )
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "${config.morningRoutineMinutes} Min. vor dem Losgehen aufstehen",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            color = textSecondary,
                            lineHeight = 21.sp
                        )
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (config.morningRoutineMinutes > 15) {
                                    SchoolWayRepository.updateMorningRoutineMinutes(config.morningRoutineMinutes - 5)
                                }
                            },
                            enabled = config.morningRoutineMinutes > 15,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_remove),
                                contentDescription = "Morgenroutine verringern",
                                tint = if (config.morningRoutineMinutes > 15) accentColor else accentColor.copy(alpha = 0.38f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        StepsSlider(
                            value = config.morningRoutineMinutes,
                            onValueChange = { SchoolWayRepository.updateMorningRoutineMinutes(it) },
                            activeColor = accentColor,
                            inactiveColor = sliderTrackInactive,
                            cardBackground = cardBackground,
                            minValue = 15,
                            maxValue = 90,
                            stepSize = 5,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        IconButton(
                            onClick = {
                                if (config.morningRoutineMinutes < 90) {
                                    SchoolWayRepository.updateMorningRoutineMinutes(config.morningRoutineMinutes + 5)
                                }
                            },
                            enabled = config.morningRoutineMinutes < 90,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_add),
                                contentDescription = "Morgenroutine erhöhen",
                                tint = if (config.morningRoutineMinutes < 90) accentColor else accentColor.copy(alpha = 0.38f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    if (showBusTimeDialog) {
        val plan = remember(config, departures) {
            SchoolWayPlanner.calculateMorningPlan(config = config, departures = departures)
        }
        val startTimes = remember {
            SchoolWayPlanner.getAvailableMorningStartTimes()
        }
        var activeStartTime by remember(showBusTimeDialog) {
            mutableStateOf(
                startTimes.firstOrNull { it.first == plan.firstLessonStartTime }?.first
                    ?: startTimes.first().first
            )
        }
        val draftSelections = remember(showBusTimeDialog) {
            mutableStateMapOf<String, String>().apply {
                putAll(config.preferredBusTimesByStart)
                if (isEmpty() && config.preferredBusTime != null) {
                    put(plan.firstLessonStartTime, config.preferredBusTime)
                }
            }
        }
        val departuresByStart = remember(showBusTimeDialog) {
            mutableStateMapOf<String, List<de.kjltowinkler.msapp.data.schoolway.RmvDepartureDto>>().apply {
                if (departures.isNotEmpty()) {
                    put(plan.firstLessonStartTime, departures)
                }
            }
        }
        var isLoadingForStart by remember { mutableStateOf(false) }

        LaunchedEffect(activeStartTime, showBusTimeDialog) {
            if (!departuresByStart.containsKey(activeStartTime) ||
                SchoolWayPlanner.getPunctualBusesForStartTime(
                    startTime = activeStartTime,
                    config = config,
                    departures = departuresByStart[activeStartTime].orEmpty()
                ).isEmpty()
            ) {
                isLoadingForStart = true
                SchoolWayRepository.fetchMorningDeparturesForStartTime(activeStartTime)
                    .onSuccess { resp ->
                        if (resp.departures.isNotEmpty()) {
                            departuresByStart[activeStartTime] = resp.departures
                        }
                    }
                isLoadingForStart = false
            }
        }

        val activeDepartures = departuresByStart[activeStartTime] ?: departures
        val punctualBuses = remember(activeStartTime, config, activeDepartures) {
            SchoolWayPlanner.getPunctualBusesForStartTime(
                startTime = activeStartTime,
                config = config,
                departures = activeDepartures
            )
        }
        val selectedTime = draftSelections[activeStartTime]

        AlertDialog(
            onDismissRequest = { showBusTimeDialog = false },
            title = { Text("Bevorzugter Bus") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    Text(
                        text = "Wähle je nach Unterrichtsbeginn deinen bevorzugten Bus (nur pünktliche Abfahrten):",
                        style = MaterialTheme.typography.bodySmall,
                        color = textSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        startTimes.forEach { (startKey, label) ->
                            val hasCustom = draftSelections.containsKey(startKey)
                            FilterChip(
                                selected = activeStartTime == startKey,
                                onClick = { activeStartTime = startKey },
                                label = {
                                    Text(if (hasCustom) "$label •" else label)
                                }
                            )
                        }
                    }

                    if (isLoadingForStart) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .handCursor()
                                .clickable { draftSelections.remove(activeStartTime) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedTime == null,
                                onClick = { draftSelections.remove(activeStartTime) }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Automatisch",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Spätester pünktlicher Bus vor $activeStartTime Uhr",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textSecondary
                                )
                            }
                        }

                        if (punctualBuses.isEmpty() && !isLoadingForStart) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Keine pünktlichen Abfahrten vor $activeStartTime Uhr gefunden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = textSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        } else {
                            punctualBuses.forEach { bus ->
                                val isSelected = selectedTime == bus.plannedTime
                                val arrivalNote = bus.arrivalTimeAtSchool?.let { "Ankunft ca. $it Uhr" }
                                    ?: bus.direction
                                val delayNote = if (bus.delayMinutes > 0) " • +${bus.delayMinutes} Min." else ""
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .handCursor()
                                        .clickable { draftSelections[activeStartTime] = bus.plannedTime }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { draftSelections[activeStartTime] = bus.plannedTime }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "${bus.plannedTime} Uhr (${bus.line})$delayNote",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = arrivalNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        SchoolWayRepository.updatePreferredBusTimesByStart(draftSelections.toMap())
                        showBusTimeDialog = false
                    }
                ) {
                    Text("Speichern")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBusTimeDialog = false }) {
                    Text("Abbrechen")
                }
            }
        )
    }

    // --- BOTTOM SHEET BEIM KLICK AUF "Einstiegshaltestelle" ODER "Zielhaltestelle" (settings#einstiegsheet.png) ---
    activeStopSheet?.let { target ->
        SelectStopBottomSheet(
            initialTarget = target,
            onDismissRequest = { activeStopSheet = null },
            useMaterialYou = useMaterialYou
        )
    }
}

/**
 * Zeile für eine Haltestelle mit Titel und Untertitel nach Figma-Design.
 */
@Composable
private fun SchoolWayItemRow(
    title: String,
    subtitle: String,
    titleColor: Color,
    subtitleColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 78.dp)
            .then(
                if (onClick != null) Modifier.handCursor().clickable(onClick = onClick) else Modifier
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.5.sp,
                fontWeight = FontWeight.Normal,
                color = titleColor
            )
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                color = subtitleColor,
                lineHeight = 21.sp
            )
        )
    }
}

/**
 * Gehzeit-Slider im modernen Google Apps / Material 3 Expressive Design (Android Einstellungen):
 * - Schlanker pill-förmiger Track (Höhe 18.dp) mit abgerundeten Endkappen (Radius 9.dp)
 * - Schlanker vertikaler Pill-Thumb (Höhe 44.dp, Breite 4.dp) mit 6.dp Abstand (Gap)
 * - 10 diskrete Gehzeit-Stufen (1 bis 10 Minuten) mit sauber platzierten Tick-Punkten
 * - Sanfte Snapping- & Drag-Gesten über rememberSliderState
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepsSlider(
    value: Int,
    onValueChange: (Int) -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    cardBackground: Color,
    modifier: Modifier = Modifier,
    minValue: Int = 1,
    maxValue: Int = 10,
    stepSize: Int = 1
) {
    val totalSteps = ((maxValue - minValue) / stepSize).coerceAtLeast(1)
    val snapValue: (Float) -> Int = { raw ->
        val stepped = minValue + kotlin.math.round((raw - minValue) / stepSize) * stepSize
        stepped.toInt().coerceIn(minValue, maxValue)
    }

    val sliderState = rememberSliderState(
        value = value.coerceIn(minValue, maxValue).toFloat(),
        steps = (totalSteps - 1).coerceAtLeast(0),
        valueRange = minValue.toFloat()..maxValue.toFloat()
    )
    sliderState.onValueChangeFinished = {
        onValueChange(snapValue(sliderState.value))
    }

    LaunchedEffect(value) {
        if (kotlin.math.abs(sliderState.value - value.toFloat()) >= stepSize / 2f) {
            sliderState.value = value.coerceIn(minValue, maxValue).toFloat()
        }
    }

    LaunchedEffect(sliderState.value) {
        val snapped = snapValue(sliderState.value)
        if (snapped != value) {
            onValueChange(snapped)
        }
    }

    val colors = SliderDefaults.colors(
        thumbColor = activeColor,
        activeTrackColor = activeColor,
        inactiveTrackColor = inactiveColor,
        activeTickColor = inactiveColor,
        inactiveTickColor = activeColor
    )

    Slider(
        state = sliderState,
        modifier = modifier.handCursor(),
        colors = colors,
        thumb = {
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 44.dp)
                    .background(color = activeColor, shape = RoundedCornerShape(2.dp))
            )
        },
        track = { state ->
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
            ) {
                val totalWidth = size.width
                val totalHeight = size.height
                val outerRadius = totalHeight / 2f
                val insideRadius = 2.5.dp.toPx()
                val fraction = state.coercedValueAsFraction // 0f .. 1f

                val thumbHalfWidth = 2.dp.toPx()
                val gap = 6.dp.toPx()
                val totalGap = thumbHalfWidth + gap

                val trackLeft = -outerRadius
                val trackRight = totalWidth + outerRadius

                val thumbX = totalWidth * fraction
                val activeEnd = thumbX - totalGap
                val inactiveStart = thumbX + totalGap

                // 1. Aktiver Track (links vom Thumb)
                if (activeEnd > trackLeft) {
                    val clampedActiveEnd = min(activeEnd, trackRight)
                    val isFullActive = clampedActiveEnd >= trackRight
                    val rightRadius = if (isFullActive) outerRadius else insideRadius
                    val activeWidth = clampedActiveEnd - trackLeft
                    val effLeftR = min(outerRadius, activeWidth / 2f)
                    val effRightR = min(rightRadius, activeWidth / 2f)

                    val activePath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = trackLeft,
                                top = 0f,
                                right = clampedActiveEnd,
                                bottom = totalHeight,
                                topLeftCornerRadius = CornerRadius(effLeftR),
                                bottomLeftCornerRadius = CornerRadius(effLeftR),
                                topRightCornerRadius = CornerRadius(effRightR),
                                bottomRightCornerRadius = CornerRadius(effRightR)
                            )
                        )
                    }
                    drawPath(activePath, color = activeColor)
                }

                // 2. Inaktiver Track (rechts vom Thumb)
                if (inactiveStart < trackRight) {
                    val clampedInactiveStart = max(trackLeft, inactiveStart)
                    val isFullInactive = clampedInactiveStart <= trackLeft
                    val leftRadius = if (isFullInactive) outerRadius else insideRadius
                    val inactiveWidth = trackRight - clampedInactiveStart
                    val effLeftR = min(leftRadius, inactiveWidth / 2f)
                    val effRightR = min(outerRadius, inactiveWidth / 2f)

                    val inactivePath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = clampedInactiveStart,
                                top = 0f,
                                right = trackRight,
                                bottom = totalHeight,
                                topLeftCornerRadius = CornerRadius(effLeftR),
                                bottomLeftCornerRadius = CornerRadius(effLeftR),
                                topRightCornerRadius = CornerRadius(effRightR),
                                bottomRightCornerRadius = CornerRadius(effRightR)
                            )
                        )
                    }
                    drawPath(inactivePath, color = inactiveColor)
                }

                // 3. Diskrete Stop-Ticks für Slider-Stufen (nur auf der rechten/inaktiven Seite)
                val tickRadius = 2.dp.toPx()
                for (step in 0..totalSteps) {
                    val stepFraction = step / totalSteps.toFloat()
                    val tickX = totalWidth * stepFraction

                    // Punkte links vom Regler/Thumb sowie im Thumb-Gap nicht zeichnen
                    if (tickX <= inactiveStart + tickRadius) continue

                    drawCircle(
                        color = activeColor.copy(alpha = 0.75f),
                        radius = tickRadius,
                        center = Offset(tickX, totalHeight / 2f)
                    )
                }
            }
        }
    )
}
