package de.kjltowinkler.msapp.ui.desktop

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.substitution.SubstitutionStateManager
import de.kjltowinkler.msapp.data.task.TasksRepository
import de.kjltowinkler.msapp.theme.DesktopBackground
import de.kjltowinkler.msapp.theme.DesktopTheme
import de.kjltowinkler.msapp.ui.substitution.SubstitutionPlanScreen
import de.kjltowinkler.msapp.ui.tasks.TasksScreen
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import de.kjltowinkler.msapp.ui.components.AppSnackbarManager
import de.kjltowinkler.msapp.util.PlatformNetworkMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Vollständiges Desktop-Layout für die Merianschule App:
 * 1. Feste linke Sidebar mit Schulbranding, Navigation & Benutzerstatus
 * 2. Einheitlicher Top-Header mit Titel, Datum, Schnellsuche & Shortcuts
 * 3. Flüssiger Wechsel zwischen den Hauptbereichen mit Animation
 * 4. Desktop-Dialoge anstelle mobiler Bottom-Sheets
 * 5. Tastenkürzel (Strg+K für Suche, Strg+N für neue Aufgaben, Strg+1-4 für Tabs)
 */
@Composable
fun DesktopHomeScreen(
    accountName: String = "Sebastian Wagner",
    accountEmail: String = "sebastian.wagner@mssof.onmicrosoft.com",
    className: String = "9aR",
    schoolType: String = "Realschule",
    classTeacher: String = "Hr. Thomas",
    studentId: String = "",
    gradeAndSchool: String = "Klasse 9aR • Realschule",
    avatarType: String = "initials",
    avatarColorHex: Long = 0xFF395A3CL,
    avatarUrl: String? = null,
    onAvatarChanged: (avatarType: String, avatarColorHex: Long) -> Unit = { _, _ -> },
    onAvatarUrlChanged: ((avatarType: String, avatarColorHex: Long, avatarUrl: String?) -> Unit)? = null,
    onSettingsClicked: () -> Unit = {},
    onLogoutClicked: () -> Unit = {},
    isAdmin: Boolean = false,
    onProfileClicked: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var highlightedSubstitutionEntryId by remember { mutableStateOf<String?>(null) }
    var highlightedTaskId by remember { mutableStateOf<String?>(null) }

    val handleNavigationTarget: (de.kjltowinkler.msapp.util.NavigationTarget) -> Unit = { target ->
        when (target.route) {
            "substitution", "vplan" -> {
                selectedTab = 2
                highlightedSubstitutionEntryId = target.highlightId
            }
            "tasks", "aufgaben" -> {
                selectedTab = 3
                highlightedTaskId = target.highlightId
            }
            "home", "startseite" -> {
                selectedTab = 0
            }
            "timetable", "stundenplan" -> {
                selectedTab = 1
            }
            "exams", "klausuren" -> {
                selectedTab = 4
            }
        }
    }

    LaunchedEffect(Unit) {
        val homeRoutes = setOf(
            "substitution", "vplan", "tasks", "aufgaben",
            "home", "startseite", "timetable", "stundenplan",
            "exams", "klausuren"
        )
        de.kjltowinkler.msapp.util.NavigationEvents.consumePendingTargetForRoutes(homeRoutes)
            ?.let(handleNavigationTarget)
        de.kjltowinkler.msapp.util.NavigationEvents.targetFlow.collect { target ->
            handleNavigationTarget(target)
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }
    var showNewTaskDialog by remember { mutableStateOf(false) }
    var showNewExamDialog by remember { mutableStateOf(false) }
    var showAccountMenu by remember { mutableStateOf(false) }
    val adminRailState = rememberWideNavigationRailState()
    var activeAdminSection by remember { mutableStateOf<AdminSection?>(null) }
    var isNewTaskStarred by remember { mutableStateOf(false) }
    var newTaskTargetListId by remember { mutableStateOf("my_tasks") }
    var isNewTaskSchoolTask by remember { mutableStateOf(false) }

    val searchFocusRequester = remember { FocusRequester() }
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        AppSnackbarManager.bindToNetworkMonitor(this)
        AppSnackbarManager.messages.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = msg.message,
                actionLabel = msg.actionLabel,
                withDismissAction = msg.withDismissAction,
                duration = msg.duration
            )
            if (result == SnackbarResult.ActionPerformed) {
                msg.onActionPerformed?.invoke()
            }
        }
    }

    // Live Badge-Zähler
    val tasksCount = TasksRepository.tasks.count { !it.isCompleted }
    val substitutionsCount = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.defaultEntries.count {
        SubstitutionStateManager.isNew(it.id) || SubstitutionStateManager.isMarked(it.id)
    }

    val effectiveIsAdmin = isAdmin ||
        de.kjltowinkler.msapp.data.backend.BackendApiClient.currentUser?.role?.contains("ADMIN", ignoreCase = true) == true ||
        accountEmail.startsWith("admin@", ignoreCase = true) ||
        accountName.equals("admin", ignoreCase = true) ||
        accountName.equals("Administrator", ignoreCase = true)

    val systemDark = isSystemInDarkTheme()
    var isDarkTheme by rememberSaveable { mutableStateOf(systemDark) }

    DesktopTheme(darkTheme = isDarkTheme) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .onKeyEvent { keyEvent ->
                    // Tastatur-Shortcuts für Desktop Power-User
                    if (keyEvent.type == KeyEventType.KeyDown && (keyEvent.isCtrlPressed || keyEvent.isMetaPressed)) {
                        when (keyEvent.key) {
                            Key.K -> {
                                searchFocusRequester.requestFocus()
                                true
                            }
                            Key.N -> {
                                showNewTaskDialog = true
                                true
                            }
                            Key.One -> {
                                selectedTab = 0
                                true
                            }
                            Key.Two -> {
                                selectedTab = 1
                                true
                            }
                            Key.Three -> {
                                selectedTab = 2
                                true
                            }
                            Key.Four -> {
                                selectedTab = 3
                                true
                            }
                            Key.Five -> {
                                selectedTab = 4
                                true
                            }
                            else -> false
                        }
                    } else false
                }
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                // --- 0. MATERIAL 3 EXPRESSIVE ADMIN NAVIGATION RAIL ---
                if (effectiveIsAdmin) {
                    AdminModalWideNavigationRail(
                        railState = adminRailState,
                        selectedSection = activeAdminSection,
                        onSectionSelected = { activeAdminSection = it }
                    )
                }

                // --- 1. LINKE NAVIGATIONS-SIDEBAR ---
                DesktopNavigationSidebar(
                    selectedTab = selectedTab,
                    onTabSelected = {
                        activeAdminSection = null
                        selectedTab = it
                    },
                    accountName = accountName,
                    gradeAndSchool = gradeAndSchool,
                    avatarType = avatarType,
                    avatarColorHex = avatarColorHex,
                    avatarUrl = avatarUrl,
                    onProfileClicked = {
                        showAccountMenu = true
                        onProfileClicked()
                    },
                    onCreateClicked = {
                        if (selectedTab == 4) {
                            showNewExamDialog = true
                        } else {
                            showNewTaskDialog = true
                        }
                    },
                    substitutionBadgeCount = substitutionsCount,
                    tasksBadgeCount = tasksCount,
                    examsBadgeCount = de.kjltowinkler.msapp.data.exam.ExamsRepository.getUpcomingExams().size
                )

                // --- 2. HAUPT-INHALTSBEREICH ---
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    // Top-Header mit Titeln, Suche & Aktionen
                    DesktopTopHeader(
                        selectedTab = selectedTab,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        searchFocusRequester = searchFocusRequester,
                        isRefreshing = isRefreshing,
                        onRefreshClicked = {
                            isRefreshing = true
                            coroutineScope.launch {
                                if (!PlatformNetworkMonitor.isOnline.value) {
                                    AppSnackbarManager.showOfflineActionMessage("Aktualisierung")
                                }
                                delay(900)
                                isRefreshing = false
                            }
                        },
                        onPrimaryActionClicked = {
                            if (selectedTab == 4) {
                                showNewExamDialog = true
                            } else {
                                showNewTaskDialog = true
                            }
                        },
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = { isDarkTheme = !isDarkTheme },
                        accountName = accountName,
                        avatarType = avatarType,
                        avatarColorHex = avatarColorHex,
                        avatarUrl = avatarUrl,
                        onProfileClicked = {
                            showAccountMenu = true
                            onProfileClicked()
                        },
                        isAdmin = effectiveIsAdmin,
                        activeAdminSection = activeAdminSection,
                        onAdminMenuClicked = {
                            coroutineScope.launch {
                                if (adminRailState.targetValue == androidx.compose.material3.WideNavigationRailValue.Expanded) {
                                    adminRailState.collapse()
                                } else {
                                    adminRailState.expand()
                                }
                            }
                        }
                    )

                    // Hauptbereich im abgerundeten Google-Workspace-Content-Sheet
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(end = 16.dp, bottom = 16.dp)
                    ) {
                        if (effectiveIsAdmin && activeAdminSection != null) {
                            DesktopAdminPanelScreen(
                                section = activeAdminSection!!,
                                onBackToApp = { activeAdminSection = null },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                        AnimatedContent(
                            targetState = selectedTab,
                            transitionSpec = {
                                (fadeIn(animationSpec = tween(220)) +
                                 scaleIn(initialScale = 0.98f, animationSpec = tween(220)))
                                    .togetherWith(fadeOut(animationSpec = tween(180)))
                            },
                            modifier = Modifier.fillMaxSize()
                        ) { targetTab ->
                            when (targetTab) {
                                0 -> {
                                    // Startseite / Dashboard
                                    DesktopStartseiteDashboard(
                                        accountName = accountName,
                                        onNavigateToTab = { selectedTab = it },
                                        onAddNewTask = { showNewTaskDialog = true },
                                        onAddNewExam = { showNewExamDialog = true }
                                    )
                                }
                                1 -> {
                                    // Stundenplan Desktop Ansicht
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = "Stundenplan Wochenübersicht",
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = "Hier wird das interaktive Wochenraster (Montag bis Freitag) dargestellt.",
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            )
                                        }
                                    }
                                }
                                2 -> {
                                    // Vertretungsplan
                                    SubstitutionPlanScreen(
                                        modifier = Modifier.fillMaxSize(),
                                        highlightEntryId = highlightedSubstitutionEntryId,
                                        onHighlightHandled = { highlightedSubstitutionEntryId = null }
                                    )
                                }
                                3 -> {
                                    // Aufgaben
                                    TasksScreen(
                                        modifier = Modifier.fillMaxSize(),
                                        highlightTaskId = highlightedTaskId,
                                        onHighlightHandled = { highlightedTaskId = null },
                                        onAddTaskClicked = { isStarred, targetListId, isSchoolTask ->
                                            isNewTaskStarred = isStarred
                                            newTaskTargetListId = targetListId
                                            isNewTaskSchoolTask = isSchoolTask
                                            showNewTaskDialog = true
                                        }
                                    )
                                }
                                4 -> {
                                    // Klausuren
                                    de.kjltowinkler.msapp.ui.exams.ExamsScreen(
                                        modifier = Modifier.fillMaxSize(),
                                        isDesktop = true
                                    )
                                }
                            }
                        }
                        }
                    }
                }
            }

            // --- 3. MODAL-DIALOG FÜR NEUE AUFGABE (DESKTOP) ---
            if (showNewTaskDialog) {
                DesktopNewTaskDialog(
                    initialIsStarred = isNewTaskStarred,
                    initialIsSchoolTask = isNewTaskSchoolTask,
                    targetListId = newTaskTargetListId,
                    onDismissRequest = {
                        showNewTaskDialog = false
                        isNewTaskStarred = false
                    },
                    onSaveTask = { newTask ->
                        TasksRepository.addTask(newTask)
                    }
                )
            }

            if (showNewExamDialog) {
                de.kjltowinkler.msapp.ui.exams.ExamEditorModal(
                    existingExam = null,
                    isDesktop = true,
                    onDismiss = { showNewExamDialog = false }
                )
            }

            if (showAccountMenu) {
                DesktopAccountMenuDialog(
                    onDismissRequest = { showAccountMenu = false },
                    accountName = accountName,
                    accountEmail = accountEmail,
                    className = className,
                    schoolType = schoolType,
                    classTeacher = classTeacher,
                    studentId = studentId,
                    avatarType = avatarType,
                    avatarColorHex = avatarColorHex,
                    avatarUrl = avatarUrl,
                    onAvatarChanged = onAvatarChanged,
                    onAvatarUrlChanged = onAvatarUrlChanged,
                    onSettingsClicked = onSettingsClicked,
                    onLogoutClicked = onLogoutClicked
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
            )
        }
    }
}
