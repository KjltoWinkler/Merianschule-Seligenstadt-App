package de.kjltowinkler.msapp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.settings.SettingsRepository
import de.kjltowinkler.msapp.data.task.TaskNotificationManager
import de.kjltowinkler.msapp.data.update.AppUpdateManager
import de.kjltowinkler.msapp.data.update.UpdateCheckStatus
import de.kjltowinkler.msapp.data.update.UpdateDownloadStatus
import de.kjltowinkler.msapp.theme.DesktopTheme
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.textCursor
import de.kjltowinkler.msapp.util.PlatformAppUpdater
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

private enum class DesktopSettingsCategory(
    val title: String,
    val icon: DrawableResource
) {
    ALL("Alle Bereiche", Res.drawable.ic_apps),
    SCHOOL_WAY("Schulweg & Mobilität", Res.drawable.ic_location_on),
    NOTIFICATIONS("Benachrichtigungen", Res.drawable.ic_notifications),
    SECURITY("Sicherheit & Konto", Res.drawable.ic_lock),
    APPEARANCE("Darstellung", Res.drawable.ic_visibility),
    UPDATES("Geräte & Updates", Res.drawable.ic_system_update)
}

/**
 * Modernes Google-Workspace- / Chrome-Settings-Layout für Desktop & Web (>= 840.dp).
 */
@Composable
fun DesktopSettingsLayout(
    onBackClicked: () -> Unit,
    accountName: String,
    studentId: String,
    onSchoolWayClicked: () -> Unit,
    onPairSmartwatchClicked: () -> Unit,
    isTwoFactorOn: Boolean,
    onNavigateTo2FaSetup: () -> Unit,
    onShowDisable2FaDialog: () -> Unit,
    onShowDisableSchoolWayDialog: () -> Unit,
    onShowLogoutConfirmDialog: () -> Unit,
    onShowPickTimeDialog: () -> Unit,
    onShowPickExamReminderDialog: () -> Unit,
    onShowPermissionDialog: () -> Unit,
    onDarkThemeChanged: (Boolean) -> Unit,
    onMaterialYouChanged: (Boolean) -> Unit,
    onPredictiveBackChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentSettings = SettingsRepository.settings
    val schoolWayEnabled = currentSettings.schoolWayEnabled
    val delayWarningsEnabled = currentSettings.delayWarningsEnabled
    val relaxedDismissalEnabled = currentSettings.relaxedDismissalEnabled
    val vplanUpdatesEnabled = currentSettings.vplanUpdatesEnabled
    val taskReminderEnabled = currentSettings.taskReminderEnabled
    val examReminderEnabled = currentSettings.examReminderEnabled
    val examReminderDaysBefore = currentSettings.examReminderDaysBefore
    val darkThemeEnabled = currentSettings.isDarkTheme
    val materialYouEnabled = currentSettings.isDynamicColor
    val isPredictiveBackOn = currentSettings.isPredictiveBackEnabled
    val selectedReminderTime = currentSettings.reminderLeadTime

    val checkStatus by AppUpdateManager.checkStatus
    val downloadStatus by AppUpdateManager.downloadStatus

    var selectedCategory by remember { mutableStateOf(DesktopSettingsCategory.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchFocused by remember { mutableStateOf(false) }

    val query = searchQuery.trim().lowercase()
    fun matchesSearch(vararg texts: String): Boolean {
        if (query.isEmpty()) return true
        return texts.any { it.lowercase().contains(query) }
    }

    DesktopTheme(darkTheme = darkThemeEnabled) {
        val bgColor = MaterialTheme.colorScheme.background
        val surfaceColor = MaterialTheme.colorScheme.surface
        val cardColor = MaterialTheme.colorScheme.surfaceContainer
        val textPrimary = MaterialTheme.colorScheme.onSurface
        val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant
        val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

        Row(
            modifier = modifier
                .fillMaxSize()
                .background(bgColor)
        ) {
            // --- 1. LINKE EINSTELLUNGS-SIDEBAR ---
            Column(
                modifier = Modifier
                    .width(264.dp)
                    .fillMaxHeight()
                    .background(bgColor)
                    .padding(horizontal = 12.dp, vertical = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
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
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Einstellungen",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = textPrimary
                        )
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                DesktopSettingsCategory.entries.forEach { category ->
                    val isSelected = selectedCategory == category && query.isEmpty()
                    val interactionSource = remember { MutableInteractionSource() }
                    val isHovered by interactionSource.collectIsHoveredAsState()

                    val pillBg by animateColorAsState(
                        targetValue = when {
                            isSelected -> MaterialTheme.colorScheme.secondaryContainer
                            isHovered -> textPrimary.copy(alpha = 0.06f)
                            else -> Color.Transparent
                        },
                        animationSpec = tween(150)
                    )
                    val contentColor = when {
                        isSelected -> MaterialTheme.colorScheme.onSecondaryContainer
                        isHovered -> textPrimary
                        else -> textSecondary
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(pillBg)
                            .hoverable(interactionSource)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = {
                                    selectedCategory = category
                                    searchQuery = ""
                                }
                            )
                            .padding(horizontal = 16.dp)
                    ) {
                        Icon(
                            painter = painterResource(category.icon),
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = category.title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = contentColor
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    text = "Notes+ v${PlatformAppUpdater.currentVersionName} • $accountName",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        color = textSecondary.copy(alpha = 0.8f)
                    ),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            // --- 2. RECHTER HAUPTBEREICH ---
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(bgColor)
            ) {
                // Top Header mit Suche & Theme-Toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .padding(horizontal = 24.dp)
                ) {
                    Text(
                        text = if (query.isNotEmpty()) "Suchergebnisse" else selectedCategory.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Medium,
                            color = textPrimary
                        ),
                        modifier = Modifier.widthIn(min = 180.dp)
                    )

                    Spacer(modifier = Modifier.width(24.dp))

                    // Google Pill-Suchleiste
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 520.dp)
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSearchFocused || searchQuery.isNotEmpty()) surfaceColor
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .then(
                                if (isSearchFocused) {
                                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                } else Modifier
                            )
                            .textCursor()
                            .padding(horizontal = 16.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_search),
                            contentDescription = "Suchen",
                            tint = textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Einstellungen durchsuchen...",
                                    style = TextStyle(fontSize = 14.sp, color = textSecondary)
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 14.sp, color = textPrimary),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isSearchFocused = it.isFocused }
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_close),
                                contentDescription = "Suche löschen",
                                tint = textSecondary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .handCursor()
                                    .clickable { searchQuery = "" }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(0.2f))

                    // Hell / Dunkel Quick-Toggle
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .handCursor()
                            .clickable {
                                val next = !darkThemeEnabled
                                onDarkThemeChanged(next)
                                SettingsRepository.updateDarkTheme(next)
                            }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (darkThemeEnabled) "Hell" else "Dunkel",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = textSecondary
                            )
                        )
                    }
                }

                // Abgerundetes Google-Content-Sheet
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = surfaceColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(end = 16.dp, bottom = 16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 760.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            val showAll = query.isNotEmpty() || selectedCategory == DesktopSettingsCategory.ALL

                            // --- BEREICH: Schulweg & Mobilität ---
                            if ((showAll || selectedCategory == DesktopSettingsCategory.SCHOOL_WAY) &&
                                matchesSearch("Mein Schulweg", "Verspätungs-Warnungen", "Entspannter Schulschluss", "Bus", "Haltestelle")
                            ) {
                                DesktopSettingsSection(
                                    title = "Schulweg & Mobilität",
                                    cardColor = cardColor
                                ) {
                                    val schoolWayConfig = de.kjltowinkler.msapp.data.schoolway.SchoolWayRepository.currentConfig
                                    SettingsItemRow(
                                        title = "Mein Schulweg",
                                        subtitle = if (schoolWayEnabled) {
                                            "${schoolWayConfig.morningStartStop} → ${schoolWayConfig.morningEndStop}"
                                        } else {
                                            "Deaktiviert (Startseiten-Karte ausgeblendet)"
                                        },
                                        titleColor = if (schoolWayEnabled) textPrimary else textPrimary.copy(alpha = 0.55f),
                                        subtitleColor = if (schoolWayEnabled) textSecondary else textSecondary.copy(alpha = 0.55f),
                                        onClick = if (schoolWayEnabled) onSchoolWayClicked else null,
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (schoolWayEnabled) {
                                                    TextButton(
                                                        onClick = onSchoolWayClicked,
                                                        modifier = Modifier.handCursor()
                                                    ) {
                                                        Text("Konfigurieren")
                                                    }
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                }
                                                Switch(
                                                    checked = schoolWayEnabled,
                                                    onCheckedChange = { enabled ->
                                                        if (enabled) SettingsRepository.updateSchoolWayEnabled(true)
                                                        else onShowDisableSchoolWayDialog()
                                                    },
                                                    modifier = Modifier.handCursor()
                                                )
                                            }
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Verspätungs-Warnungen",
                                        subtitle = "Benachrichtigung bei Verspätungen oder Ausfällen.",
                                        titleColor = if (schoolWayEnabled) textPrimary else textPrimary.copy(alpha = 0.55f),
                                        subtitleColor = if (schoolWayEnabled) textSecondary else textSecondary.copy(alpha = 0.55f),
                                        trailing = {
                                            Switch(
                                                checked = delayWarningsEnabled,
                                                onCheckedChange = { SettingsRepository.updateDelayWarnings(it) },
                                                enabled = schoolWayEnabled,
                                                modifier = if (schoolWayEnabled) Modifier.handCursor() else Modifier
                                            )
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Entspannter Schulschluss",
                                        subtitle = "Smarte Hinweise zur Gehzeit nach dem Gong.",
                                        titleColor = if (schoolWayEnabled) textPrimary else textPrimary.copy(alpha = 0.55f),
                                        subtitleColor = if (schoolWayEnabled) textSecondary else textSecondary.copy(alpha = 0.55f),
                                        trailing = {
                                            Switch(
                                                checked = relaxedDismissalEnabled,
                                                onCheckedChange = { SettingsRepository.updateRelaxedDismissal(it) },
                                                enabled = schoolWayEnabled,
                                                modifier = if (schoolWayEnabled) Modifier.handCursor() else Modifier
                                            )
                                        }
                                    )
                                }
                            }

                            // --- BEREICH: Benachrichtigungen ---
                            if ((showAll || selectedCategory == DesktopSettingsCategory.NOTIFICATIONS) &&
                                matchesSearch("Benachrichtigungen", "Vertretungsplan-Updates", "Aufgaben-Erinnerung", "Klausur-Erinnerung")
                            ) {
                                DesktopSettingsSection(
                                    title = "Benachrichtigungen",
                                    cardColor = cardColor
                                ) {
                                    SettingsItemRow(
                                        title = "Vertretungsplan-Updates",
                                        subtitle = "Sofort bei Entfall oder Raumänderung benachrichtigen.",
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        trailing = {
                                            Switch(
                                                checked = vplanUpdatesEnabled,
                                                onCheckedChange = { SettingsRepository.updateVplanUpdates(it) },
                                                modifier = Modifier.handCursor()
                                            )
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Aufgaben-Erinnerung",
                                        subtitle = if (taskReminderEnabled) {
                                            "$selectedReminderTime vor Ablauf sowie bei Überfälligkeit."
                                        } else {
                                            "Deaktiviert"
                                        },
                                        titleColor = if (taskReminderEnabled) textPrimary else textPrimary.copy(alpha = 0.55f),
                                        subtitleColor = if (taskReminderEnabled) textSecondary else textSecondary.copy(alpha = 0.55f),
                                        onClick = if (taskReminderEnabled) onShowPickTimeDialog else null,
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (taskReminderEnabled) {
                                                    TextButton(
                                                        onClick = onShowPickTimeDialog,
                                                        modifier = Modifier.handCursor()
                                                    ) {
                                                        Text("Zeit wählen")
                                                    }
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                }
                                                Switch(
                                                    checked = taskReminderEnabled,
                                                    onCheckedChange = {
                                                        SettingsRepository.updateTaskReminder(it)
                                                        if (it) TaskNotificationManager.checkAndNotify()
                                                    },
                                                    modifier = Modifier.handCursor()
                                                )
                                            }
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Klausur-Erinnerung",
                                        subtitle = if (examReminderEnabled) {
                                            "$examReminderDaysBefore ${if (examReminderDaysBefore == 1) "Tag" else "Tage"} vor der Klausur"
                                        } else {
                                            "Deaktiviert"
                                        },
                                        titleColor = if (examReminderEnabled) textPrimary else textPrimary.copy(alpha = 0.55f),
                                        subtitleColor = if (examReminderEnabled) textSecondary else textSecondary.copy(alpha = 0.55f),
                                        onClick = if (examReminderEnabled) onShowPickExamReminderDialog else null,
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (examReminderEnabled) {
                                                    TextButton(
                                                        onClick = onShowPickExamReminderDialog,
                                                        modifier = Modifier.handCursor()
                                                    ) {
                                                        Text("Zeitraum")
                                                    }
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                }
                                                Switch(
                                                    checked = examReminderEnabled,
                                                    onCheckedChange = {
                                                        SettingsRepository.updateExamReminderEnabled(it)
                                                        if (it) de.kjltowinkler.msapp.data.exam.ExamsRepository.checkReminders()
                                                    },
                                                    modifier = Modifier.handCursor()
                                                )
                                            }
                                        }
                                    )
                                }
                            }

                            // --- BEREICH: Sicherheit & Konto ---
                            if ((showAll || selectedCategory == DesktopSettingsCategory.SECURITY) &&
                                matchesSearch("Sicherheit", "Konto", "2FA", "Zwei-Faktor", "Abmelden", studentId)
                            ) {
                                DesktopSettingsSection(
                                    title = "Sicherheit & Konto",
                                    cardColor = cardColor
                                ) {
                                    SettingsItemRow(
                                        title = "Zwei-Faktor-Authentifizierung (2FA)",
                                        subtitle = if (isTwoFactorOn) {
                                            "Aktiviert • Authenticator-App verknüpft"
                                        } else {
                                            "Zusätzlicher Schutz bei der Anmeldung"
                                        },
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        onClick = if (isTwoFactorOn) onShowDisable2FaDialog else null,
                                        trailing = {
                                            Switch(
                                                checked = isTwoFactorOn,
                                                onCheckedChange = { checked ->
                                                    if (checked) onNavigateTo2FaSetup()
                                                    else onShowDisable2FaDialog()
                                                },
                                                modifier = Modifier.handCursor()
                                            )
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Abmelden",
                                        subtitle = "Von diesem Gerät abmelden ($accountName)",
                                        titleColor = MaterialTheme.colorScheme.error,
                                        subtitleColor = textSecondary,
                                        onClick = onShowLogoutConfirmDialog,
                                        trailing = {
                                            Icon(
                                                painter = painterResource(Res.drawable.ic_logout),
                                                contentDescription = "Abmelden",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    )
                                }
                            }

                            // --- BEREICH: Darstellung ---
                            if ((showAll || selectedCategory == DesktopSettingsCategory.APPEARANCE) &&
                                matchesSearch("Darstellung", "Dunkles Design", "Material You", "Zurück-Geste", "Theme")
                            ) {
                                DesktopSettingsSection(
                                    title = "Darstellung",
                                    cardColor = cardColor
                                ) {
                                    SettingsItemRow(
                                        title = "Dunkles Design",
                                        subtitle = "Dunkles Google-Workspace-Design aktivieren",
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        trailing = {
                                            Switch(
                                                checked = darkThemeEnabled,
                                                onCheckedChange = {
                                                    onDarkThemeChanged(it)
                                                    SettingsRepository.updateDarkTheme(it)
                                                },
                                                modifier = Modifier.handCursor()
                                            )
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Material You (Mobil)",
                                        subtitle = "Dynamische Systemfarben auf Mobilgeräten verwenden",
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        trailing = {
                                            Switch(
                                                checked = materialYouEnabled,
                                                onCheckedChange = {
                                                    onMaterialYouChanged(it)
                                                    SettingsRepository.updateDynamicColor(it)
                                                },
                                                modifier = Modifier.handCursor()
                                            )
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    SettingsItemRow(
                                        title = "Intelligente „Zurück“-Geste",
                                        subtitle = "Vorausschauende Wischgesten & Animationen (Predictive Back)",
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        trailing = {
                                            Switch(
                                                checked = isPredictiveBackOn,
                                                onCheckedChange = {
                                                    onPredictiveBackChanged(it)
                                                    SettingsRepository.updatePredictiveBack(it)
                                                },
                                                modifier = Modifier.handCursor()
                                            )
                                        }
                                    )
                                }
                            }

                            // --- BEREICH: Geräte & Updates ---
                            if ((showAll || selectedCategory == DesktopSettingsCategory.UPDATES) &&
                                matchesSearch("Smartwatch", "Wear OS", "Updates", "Version", "Notes+")
                            ) {
                                DesktopSettingsSection(
                                    title = "Geräte & Updates",
                                    cardColor = cardColor
                                ) {
                                    SettingsItemRow(
                                        title = "Smartwatch verbinden",
                                        subtitle = "Notes+ App mit deiner Wear OS Uhr koppeln",
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        onClick = onPairSmartwatchClicked,
                                        trailing = {
                                            Icon(
                                                painter = painterResource(Res.drawable.ic_chevron_right),
                                                contentDescription = null,
                                                tint = textSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    val availableUpdate = (checkStatus as? UpdateCheckStatus.UpdateAvailable)?.updateInfo
                                    SettingsItemRow(
                                        title = "Notes+ Version",
                                        subtitle = "Version ${PlatformAppUpdater.currentVersionName} (Build ${PlatformAppUpdater.currentVersionCode})",
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        trailing = {
                                            if (availableUpdate != null) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text(
                                                        text = "Neu: v${availableUpdate.versionName}",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                                    )
                                                }
                                            } else if (checkStatus is UpdateCheckStatus.UpToDate) {
                                                Text(
                                                    text = "Aktuell",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = Color(0xFF2E7D32)
                                                )
                                            }
                                        }
                                    )
                                    HorizontalDivider(thickness = 1.dp, color = dividerColor)
                                    val currentCheck = checkStatus
                                    val currentDownload = downloadStatus
                                    SettingsItemRow(
                                        title = when {
                                            currentDownload is UpdateDownloadStatus.Downloading -> "Lade Update herunter..."
                                            currentCheck is UpdateCheckStatus.Checking -> "Suche nach Updates..."
                                            currentCheck is UpdateCheckStatus.UpdateAvailable -> "Update installieren (v${currentCheck.updateInfo.versionName})"
                                            else -> "Nach Updates suchen"
                                        },
                                        subtitle = when {
                                            currentDownload is UpdateDownloadStatus.Downloading -> "${currentDownload.progressPercent}% abgeschlossen"
                                            currentCheck is UpdateCheckStatus.UpToDate -> "Du hast bereits die neueste Version installiert."
                                            currentCheck is UpdateCheckStatus.Error -> "Prüfung fehlgeschlagen: ${currentCheck.message}"
                                            else -> "Prüft auf neue Versionen auf dem Server."
                                        },
                                        titleColor = textPrimary,
                                        subtitleColor = textSecondary,
                                        onClick = {
                                            when {
                                                currentDownload is UpdateDownloadStatus.Downloading ||
                                                    currentCheck is UpdateCheckStatus.Checking -> {}
                                                currentDownload is UpdateDownloadStatus.ReadyToInstall -> {
                                                    if (!PlatformAppUpdater.canInstallUnknownApps()) onShowPermissionDialog()
                                                    else AppUpdateManager.installApk(currentDownload.localPath)
                                                }
                                                currentCheck is UpdateCheckStatus.UpdateAvailable -> {
                                                    if (!PlatformAppUpdater.canInstallUnknownApps()) onShowPermissionDialog()
                                                    else AppUpdateManager.startDownloadAndInstall(currentCheck.updateInfo)
                                                }
                                                else -> AppUpdateManager.checkForUpdates()
                                            }
                                        },
                                        trailing = {
                                            FilledTonalButton(
                                                onClick = { AppUpdateManager.checkForUpdates() },
                                                enabled = currentCheck !is UpdateCheckStatus.Checking,
                                                shape = CircleShape,
                                                modifier = Modifier.handCursor()
                                            ) {
                                                Text("Prüfen")
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSettingsSection(
    title: String,
    cardColor: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.padding(start = 6.dp, bottom = 10.dp)
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = cardColor,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}
