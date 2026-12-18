package de.kjltowinkler.msapp.ui.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.courses.CourseRepository
import de.kjltowinkler.msapp.data.exam.ExamsRepository
import de.kjltowinkler.msapp.data.news.NewsRepository
import de.kjltowinkler.msapp.data.substitution.SubstitutionRepository
import de.kjltowinkler.msapp.data.task.TasksRepository
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.util.PlatformAppUpdater
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.app_icon
import merianschuleseligenstadtapp.shared.generated.resources.ic_arrow_back
import org.jetbrains.compose.resources.painterResource

/**
 * Alle Admin-Bereiche analog zum Web-Admin-Panel (`admin_panel.html`).
 */
enum class AdminSection(
    val title: String,
    val description: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    USERS(
        title = "Benutzer",
        description = "Accounts anlegen, Passwörter & 2FA zurücksetzen",
        selectedIcon = Icons.Filled.Group,
        unselectedIcon = Icons.Outlined.Group
    ),
    SYSTEM(
        title = "System",
        description = "Server-Statistiken, Versionen & App-Updates",
        selectedIcon = Icons.Filled.Analytics,
        unselectedIcon = Icons.Outlined.Analytics
    ),
    SCHULPORTAL(
        title = "Schulportal",
        description = "Schulportal-Anbindung, Sync & Gemini-Status",
        selectedIcon = Icons.Filled.CloudSync,
        unselectedIcon = Icons.Outlined.CloudSync
    ),
    TIMETABLE(
        title = "Stundenpläne",
        description = "Klassen-Stundenpläne & Vertretungsdaten verwalten",
        selectedIcon = Icons.Filled.CalendarMonth,
        unselectedIcon = Icons.Outlined.CalendarMonth
    ),
    SCHOOL_TASKS(
        title = "Schulaufgaben",
        description = "Globale Schulaufgaben für Klassen verwalten",
        selectedIcon = Icons.Filled.Checklist,
        unselectedIcon = Icons.Outlined.Checklist
    ),
    SCHOOL_EXAMS(
        title = "Schulklausuren",
        description = "Zentrale Klausur- und Arbeitstermine verwalten",
        selectedIcon = Icons.Filled.Assignment,
        unselectedIcon = Icons.Outlined.Assignment
    ),
    NEWS(
        title = "Neuigkeiten",
        description = "Schul-News, Events & Ankündigungen veröffentlichen",
        selectedIcon = Icons.Filled.Newspaper,
        unselectedIcon = Icons.Outlined.Newspaper
    ),
    COURSES(
        title = "Kurse",
        description = "Fächer, Kurse & Lehrkräfte zuordnen",
        selectedIcon = Icons.Filled.School,
        unselectedIcon = Icons.Outlined.School
    ),
    SCHOOLS(
        title = "Schulen",
        description = "Mandanten-Schulen & Schul-IDs verwalten",
        selectedIcon = Icons.Filled.AccountBalance,
        unselectedIcon = Icons.Outlined.AccountBalance
    )
}

/**
 * Material 3 Expressive Dismissible ModalWideNavigationRail im Gmail-Stil für Mobile (< 840.dp).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminMobileModalNavigationRail(
    railState: WideNavigationRailState,
    selectedSection: AdminSection?,
    onSectionSelected: (AdminSection?) -> Unit
) {
    val scope = rememberCoroutineScope()

    val managementSections = listOf(
        AdminSection.USERS,
        AdminSection.SYSTEM,
        AdminSection.SCHULPORTAL,
        AdminSection.SCHOOLS
    )
    val contentSections = listOf(
        AdminSection.TIMETABLE,
        AdminSection.SCHOOL_TASKS,
        AdminSection.SCHOOL_EXAMS,
        AdminSection.NEWS,
        AdminSection.COURSES
    )

    ModalWideNavigationRail(
        state = railState,
        hideOnCollapse = true,
        colors = WideNavigationRailDefaults.colors(
            modalContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        header = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)
                ) {
                    Image(
                        painter = painterResource(Res.drawable.app_icon),
                        contentDescription = "Notes+ Logo",
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Notes+",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = de.kjltowinkler.msapp.theme.getGoogleSansFlexBrandFontFamily(),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Admin",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            // Top Item wie "Alle Posteingänge" in Gmail -> Zurück zur App-Übersicht
            GmailRailItemRow(
                icon = if (selectedSection == null) Icons.Filled.Home else Icons.Outlined.Home,
                label = "App-Übersicht",
                selected = selectedSection == null,
                onClick = {
                    onSectionSelected(null)
                    scope.launch { railState.collapse() }
                }
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Text(
                text = "Verwaltung",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )

            managementSections.forEach { section ->
                val isSelected = selectedSection == section
                GmailRailItemRow(
                    icon = if (isSelected) section.selectedIcon else section.unselectedIcon,
                    label = section.title,
                    selected = isSelected,
                    onClick = {
                        onSectionSelected(section)
                        scope.launch { railState.collapse() }
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Inhalte & Pläne",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )

            contentSections.forEach { section ->
                val isSelected = selectedSection == section
                GmailRailItemRow(
                    icon = if (isSelected) section.selectedIcon else section.unselectedIcon,
                    label = section.title,
                    selected = isSelected,
                    onClick = {
                        onSectionSelected(section)
                        scope.launch { railState.collapse() }
                    }
                )
            }
        }
    }
}

@Composable
private fun GmailRailItemRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badge: String? = null,
    onClick: () -> Unit
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        androidx.compose.ui.graphics.Color.Transparent
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .height(48.dp)
            .clip(CircleShape)
            .background(containerColor)
            .handCursor()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor
            ),
            modifier = Modifier.weight(1f)
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
            )
        }
    }
}

/**
 * Material 3 Expressive WideNavigationRail (Play-Store-Stil) für Desktop & Web (>= 840.dp).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminModalWideNavigationRail(
    railState: WideNavigationRailState,
    selectedSection: AdminSection?,
    onSectionSelected: (AdminSection) -> Unit
) {
    val scope = rememberCoroutineScope()
    val headerDescription = if (railState.targetValue == WideNavigationRailValue.Expanded) {
        "Admin-Menü schließen"
    } else {
        "Admin-Menü öffnen"
    }

    WideNavigationRail(
        state = railState,
        header = {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Above
                ),
                tooltip = {
                    PlainTooltip(
                        Modifier.semantics {
                            liveRegion = LiveRegionMode.Assertive
                            paneTitle = headerDescription
                        }
                    ) {
                        Text(headerDescription)
                    }
                },
                state = rememberTooltipState(),
            ) {
                IconButton(
                    modifier = Modifier
                        .padding(start = 24.dp)
                        .handCursor()
                        .semantics {
                            stateDescription =
                                if (railState.currentValue == WideNavigationRailValue.Expanded) {
                                    "Expanded"
                                } else {
                                    "Collapsed"
                                }
                        },
                    onClick = {
                        scope.launch {
                            if (railState.targetValue == WideNavigationRailValue.Expanded) {
                                railState.collapse()
                            } else {
                                railState.expand()
                            }
                        }
                    },
                ) {
                    if (railState.targetValue == WideNavigationRailValue.Expanded) {
                        Icon(Icons.AutoMirrored.Filled.MenuOpen, headerDescription)
                    } else {
                        Icon(Icons.Filled.Menu, headerDescription)
                    }
                }
            }
        }
    ) {
        val isExpanded = railState.targetValue == WideNavigationRailValue.Expanded
        AdminSection.entries.forEach { section ->
            val isSelected = selectedSection == section
            WideNavigationRailItem(
                railExpanded = isExpanded,
                icon = {
                    Icon(
                        imageVector = if (isSelected) section.selectedIcon else section.unselectedIcon,
                        contentDescription = section.title
                    )
                },
                label = { Text(section.title) },
                selected = isSelected,
                onClick = {
                    onSectionSelected(section)
                }
            )
        }
    }
}

/**
 * Admin-Arbeitsbereich innerhalb des Google-Workspace-Content-Sheets.
 */
@Composable
fun DesktopAdminPanelScreen(
    section: AdminSection,
    onBackToApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val newsList by NewsRepository.newsFlow.collectAsState()
    val adminUrl = "${BackendApiClient.serverUrl.trimEnd('/')}/admin"

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompact = maxWidth < 640.dp

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (isCompact) 16.dp else 28.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // --- TOP BAR (IDENTISCH ZU SETTINGS SCREEN) ---
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBackToApp,
                        modifier = Modifier
                            .size(40.dp)
                            .handCursor()
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_arrow_back),
                            contentDescription = "Zurück",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = getQuicksandFontFamily(),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    FilledTonalButton(
                        onClick = { uriHandler.openUri(adminUrl) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .pointerHoverIcon(PointerIcon.Hand)
                    ) {
                        Text("Web Admin", fontSize = 12.5.sp, maxLines = 1)
                    }
                }
            }

            // --- KONTEXTUELLE BESCHREIBUNGS-CARD ---
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = section.selectedIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = section.description,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

        // --- KONTEXTUELLE INTERAKTIVE ADMIN-BEREICHE ---
        item {
            when (section) {
                AdminSection.USERS -> AdminUsersSection()
                AdminSection.SYSTEM -> AdminSystemSection()
                AdminSection.SCHULPORTAL -> AdminSchulportalSection()
                AdminSection.TIMETABLE -> AdminTimetableSection()
                AdminSection.SCHOOL_TASKS -> AdminSchoolTasksSection()
                AdminSection.SCHOOL_EXAMS -> AdminSchoolExamsSection()
                AdminSection.NEWS -> AdminNewsSection()
                AdminSection.COURSES -> AdminCoursesSection()
                AdminSection.SCHOOLS -> AdminSchoolsSection()
            }
        }
        }
    }
}
