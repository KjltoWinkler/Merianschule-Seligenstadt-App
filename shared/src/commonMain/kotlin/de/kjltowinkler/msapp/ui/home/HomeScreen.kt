package de.kjltowinkler.msapp.ui.home

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import de.kjltowinkler.msapp.PlatformBackHandler
import de.kjltowinkler.msapp.ui.components.PredictiveBackContainer
import de.kjltowinkler.msapp.ui.components.AppSnackbarManager
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.util.PlatformNetworkMonitor
import de.kjltowinkler.msapp.theme.AppTheme
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Startseite Screen entsprechend dem Entwurf in `FigmaDesigns/startseite.png`.
 * 
 * Beinhaltet:
 * 1. Material 3 Top Search Bar nach AOSP `SimpleSearchBarSample` (mit `rememberSearchBarState()`,
 *    `rememberTextFieldState()`, Suchergebnissen und Profil-Avatar).
 * 2. Material 3 Expressive `ShortNavigationBar` nach AOSP `ShortNavigationBarSample`
 *    mit Reitern: Startseite, Stundenpl., Vertretungspl., Aufgaben.
 * 3. Platzhalterbereich für den Hauptinhalt des gewählten Tabs.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    accountName: String = "Sebastian Wagner",
    accountEmail: String = "sebastian.wagner@mssof.onmicrosoft.com",
    className: String = "9aR",
    schoolType: String = "Realschule",
    classTeacher: String = "Hr. Thomas",
    studentId: String = "",
    avatarType: String = "initials",
    avatarColorHex: Long = 0xFF395A3CL,
    avatarUrl: String? = null,
    onAvatarChanged: (avatarType: String, avatarColorHex: Long) -> Unit = { _, _ -> },
    onAvatarUrlChanged: ((avatarType: String, avatarColorHex: Long, avatarUrl: String?) -> Unit)? = null,
    onProfileClicked: () -> Unit = {},
    onNotificationsClicked: () -> Unit = {},
    onSettingsClicked: () -> Unit = {},
    onLogoutClicked: () -> Unit = {},
    isAdmin: Boolean = false,
    useMaterialYou: Boolean = true,
    forceSkeleton: Boolean = false
) {
    var showAccountBottomSheet by rememberSaveable { mutableStateOf(false) }

    val handleProfileClick: () -> Unit = {
        showAccountBottomSheet = true
        onProfileClicked()
    }

    LaunchedEffect(Unit) {
        de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.startPeriodicSync(intervalMinutes = 5)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            de.kjltowinkler.msapp.ui.desktop.DesktopHomeScreen(
                accountName = accountName,
                accountEmail = accountEmail,
                className = className,
                schoolType = schoolType,
                classTeacher = classTeacher,
                studentId = studentId,
                gradeAndSchool = "Klasse $className • $schoolType",
                avatarType = avatarType,
                avatarColorHex = avatarColorHex,
                avatarUrl = avatarUrl,
                onAvatarChanged = onAvatarChanged,
                onAvatarUrlChanged = onAvatarUrlChanged,
                onSettingsClicked = onSettingsClicked,
                onLogoutClicked = onLogoutClicked,
                isAdmin = isAdmin
            )
        } else {
            MobileHomeScreen(
                accountName = accountName,
                className = className,
                schoolType = schoolType,
                avatarType = avatarType,
                avatarColorHex = avatarColorHex,
                avatarUrl = avatarUrl,
                onProfileClicked = handleProfileClick,
                onNotificationsClicked = onNotificationsClicked,
                isAdmin = isAdmin,
                useMaterialYou = useMaterialYou,
                forceSkeleton = forceSkeleton
            )
        }
    }

    if (showAccountBottomSheet) {
        de.kjltowinkler.msapp.ui.account.AccountBottomSheet(
            onDismissRequest = { showAccountBottomSheet = false },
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
            onSettingsClicked = {
                showAccountBottomSheet = false
                onSettingsClicked()
            },
            onLogoutClicked = {
                showAccountBottomSheet = false
                onLogoutClicked()
            },
            useMaterialYou = useMaterialYou
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MobileHomeScreen(
    accountName: String = "Sebastian Wagner",
    className: String = "9aR",
    schoolType: String = "Realschule",
    avatarType: String = "initials",
    avatarColorHex: Long = 0xFF395A3CL,
    avatarUrl: String? = null,
    onProfileClicked: () -> Unit = {},
    onNotificationsClicked: () -> Unit = {},
    isAdmin: Boolean = false,
    useMaterialYou: Boolean = true,
    forceSkeleton: Boolean = false
) {
    val effectiveIsAdmin = isAdmin ||
        de.kjltowinkler.msapp.data.backend.BackendApiClient.currentUser?.role?.contains("ADMIN", ignoreCase = true) == true ||
        accountName.equals("admin", ignoreCase = true) ||
        accountName.equals("Administrator", ignoreCase = true)

    val adminRailState = rememberWideNavigationRailState()
    var activeAdminSection by remember { mutableStateOf<de.kjltowinkler.msapp.ui.desktop.AdminSection?>(null) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var highlightedSubstitutionEntryId by remember { mutableStateOf<String?>(null) }
    var highlightedTaskId by remember { mutableStateOf<String?>(null) }
    var showNeuigkeitenScreen by rememberSaveable { mutableStateOf(false) }
    var showFullscreenSchoolWayMap by rememberSaveable { mutableStateOf(false) }
    var selectedArticleItem by remember { mutableStateOf<de.kjltowinkler.msapp.data.news.NewsItem?>(null) }
    var showFabMenu by remember { mutableStateOf(false) }
    var showCreateNewsDialog by remember { mutableStateOf(false) }

    var showQuickCreateExamSheet by remember { mutableStateOf(false) }

    val isTeacherOrAdmin = remember {
        val role = de.kjltowinkler.msapp.data.backend.BackendApiClient.currentUser?.role?.uppercase()
        role in listOf("TEACHER", "ADMIN", "LEHRER")
    }

    val handleNavigationTarget: (de.kjltowinkler.msapp.util.NavigationTarget) -> Unit = { target ->
        when (target.route) {
            "news", "neuigkeiten" -> {
                showNeuigkeitenScreen = true
            }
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
            "news", "neuigkeiten", "substitution", "vplan",
            "tasks", "aufgaben", "home", "startseite",
            "timetable", "stundenplan", "exams", "klausuren"
        )
        de.kjltowinkler.msapp.util.NavigationEvents.consumePendingTargetForRoutes(homeRoutes)
            ?.let(handleNavigationTarget)
        de.kjltowinkler.msapp.util.NavigationEvents.targetFlow.collect { target ->
            handleNavigationTarget(target)
        }
    }

    val navItems = listOf(
        "Startseite" to (Res.drawable.ic_nav_home_filled to Res.drawable.ic_nav_home_outlined),
        "Stundenpl." to (Res.drawable.ic_nav_schedule to Res.drawable.ic_nav_schedule),
        "Vertretungspl." to (Res.drawable.ic_nav_event_note to Res.drawable.ic_nav_event_note),
        "Aufgaben" to (Res.drawable.ic_nav_checklist_rtl to Res.drawable.ic_nav_checklist_rtl),
        "Klausuren" to (Res.drawable.ic_assignment_filled to Res.drawable.ic_assignment)
    )

    // SearchBar States gemäß SimpleSearchBarSample
    val searchBarState = rememberSearchBarState()
    val textFieldState = rememberTextFieldState()
    val scope = rememberCoroutineScope()

    val inputField = @Composable {
        SearchBarDefaults.InputField(
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = { scope.launch { searchBarState.animateToCollapsed() } },
            placeholder = {
                Text(
                    text = "Notes+",
                    modifier = Modifier.clearAndSetSemantics {},
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = de.kjltowinkler.msapp.theme.getGoogleSansFlexBrandFontFamily(),
                        fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None
                    )
                )
            },
            leadingIcon = {
                if (searchBarState.currentValue == SearchBarValue.Expanded) {
                    de.kjltowinkler.msapp.ui.components.WithTooltip("Suche schließen") {
                        IconButton(
                            onClick = { scope.launch { searchBarState.animateToCollapsed() } }
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_arrow_back),
                                contentDescription = "Zurück",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_search),
                        contentDescription = "Suchen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            trailingIcon = {
                Row(
                    modifier = Modifier.padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    de.kjltowinkler.msapp.ui.components.WithTooltip("Benachrichtigungen") {
                        IconButton(
                            onClick = {
                                if (searchBarState.currentValue == SearchBarValue.Expanded) {
                                    scope.launch { searchBarState.animateToCollapsed() }
                                }
                                onNotificationsClicked()
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .handCursor()
                        ) {
                            val unreadCount = de.kjltowinkler.msapp.data.notifications.NotificationRepository.unreadCount
                            BadgedBox(
                                badge = {
                                    if (unreadCount > 0) {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_notifications),
                                    contentDescription = "Benachrichtigungen",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (searchBarState.currentValue == SearchBarValue.Expanded) {
                                    scope.launch { searchBarState.animateToCollapsed() }
                                }
                                onProfileClicked()
                            }
                            .handCursor(),
                        contentAlignment = Alignment.Center
                    ) {
                        de.kjltowinkler.msapp.ui.account.AccountAvatar(
                            accountName = accountName,
                            avatarType = avatarType,
                            avatarColorHex = avatarColorHex,
                            avatarUrl = avatarUrl,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            },
            colors = SearchBarDefaults.inputFieldColors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
            )
        )
    }

    var showNewTaskBottomSheet by remember { mutableStateOf(false) }
    var showExamEditorBottomSheet by remember { mutableStateOf(false) }
    var examEditorTarget by remember { mutableStateOf<de.kjltowinkler.msapp.data.exam.ExamItem?>(null) }
    var isNewTaskStarred by remember { mutableStateOf(false) }
    var newTaskTargetListId by remember { mutableStateOf("my_tasks") }
    var isNewTaskSchoolTask by remember { mutableStateOf(false) }
    var newTaskSubject by remember { mutableStateOf("") }
    var showNewListScreen by remember { mutableStateOf(false) }
    var shareListTarget by remember { mutableStateOf<de.kjltowinkler.msapp.data.task.TaskList?>(null) }

    // Hinweis: Die Zurück-Gesten für Unter-Tabs und Suchleiste werden
    // über PredictiveBackContainer mit vorausschauender Animation gesteuert.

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

    Box(modifier = Modifier.fillMaxSize()) {
        val hasFullscreenOverlay = showNeuigkeitenScreen || selectedArticleItem != null || showFullscreenSchoolWayMap || (effectiveIsAdmin && activeAdminSection != null)
        val homeBackgroundScale by animateFloatAsState(
            targetValue = if (hasFullscreenOverlay) 0.95f else 1f,
            animationSpec = tween(280, easing = FastOutSlowInEasing),
            label = "HomeBackgroundScale"
        )

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = homeBackgroundScale
                    scaleY = homeBackgroundScale
                },
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState
                )
            },
            bottomBar = {
                ShortNavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                navItems.forEachIndexed { index, (label, icons) ->
                    val isSelected = selectedTab == index
                    ShortNavigationBarItem(
                        icon = {
                            Icon(
                                painter = painterResource(if (isSelected) icons.first else icons.second),
                                contentDescription = label
                            )
                        },
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    letterSpacing = 0.2.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None
                                )
                            )
                        },
                        selected = isSelected,
                        onClick = {
                            activeAdminSection = null
                            selectedTab = index
                        },
                        colors = ShortNavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            selectedIndicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 4.dp)
            ) {
                // Top SearchBar platzieren (verkleinert mit Admin-Menü links, wenn Admin)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (effectiveIsAdmin) {
                        IconButton(
                            onClick = {
                                scope.launch { adminRailState.expand() }
                            },
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = "Admin-Menü öffnen",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    SearchBar(
                        state = searchBarState,
                        inputField = inputField,
                        modifier = Modifier.weight(1f),
                        colors = SearchBarDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    )
                }

                // Content für den ausgewählten Tab mit intelligenter Predictive-Back-Geste zurück zur Startseite (Tab 0)
                PredictiveBackContainer(
                    enabled = selectedTab != 0 &&
                        searchBarState.currentValue != SearchBarValue.Expanded &&
                        !showNewTaskBottomSheet &&
                        !showExamEditorBottomSheet &&
                        examEditorTarget == null &&
                        !showNewListScreen &&
                        shareListTarget == null &&
                        !showNeuigkeitenScreen &&
                        selectedArticleItem == null &&
                        !showFullscreenSchoolWayMap &&
                        !showFabMenu &&
                        !showCreateNewsDialog,
                    onBack = { selectedTab = 0 },
                    maxScaleReduction = 0.08f,
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                ) {
                    when (selectedTab) {
                        0 -> {
                            var isStartseiteRefreshing by remember { mutableStateOf(false) }
                            val startseitePullState = rememberPullToRefreshState()
                            PullToRefreshBox(
                                isRefreshing = isStartseiteRefreshing,
                                onRefresh = {
                                    isStartseiteRefreshing = true
                                    scope.launch {
                                        if (!PlatformNetworkMonitor.isOnline.value) {
                                            AppSnackbarManager.showOfflineActionMessage("Aktualisierung der Startseite")
                                        }
                                        try {
                                            val minTimeJob = async { delay(400) }
                                            de.kjltowinkler.msapp.data.news.NewsRepository.loadNews(forceRefresh = true)
                                            de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.loadSubstitutions(forceRefresh = true)
                                            if (de.kjltowinkler.msapp.data.backend.BackendApiClient.isLoggedIn) {
                                                de.kjltowinkler.msapp.data.task.TasksRepository.reloadAndSync()
                                                de.kjltowinkler.msapp.data.timetable.TimetableRepository.loadFromServer()
                                            }
                                            try {
                                                de.kjltowinkler.msapp.data.update.AppUpdateManager.checkAndNotifyUpdate()
                                            } catch (_: Throwable) {}
                                            minTimeJob.await()
                                        } finally {
                                            isStartseiteRefreshing = false
                                        }
                                    }
                                },
                                state = startseitePullState,
                                modifier = Modifier.fillMaxSize(),
                                indicator = {
                                    PullToRefreshDefaults.LoadingIndicator(
                                        state = startseitePullState,
                                        isRefreshing = isStartseiteRefreshing,
                                        modifier = Modifier.align(Alignment.TopCenter),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            ) {
                                val newsList by de.kjltowinkler.msapp.data.news.NewsRepository.newsFlow.collectAsState()
                                val isNewsLoading by de.kjltowinkler.msapp.data.news.NewsRepository.isLoading.collectAsState()
                                val showStartseiteSkeleton = forceSkeleton || (isNewsLoading && newsList.isEmpty())
                                val schoolWayEnabled = de.kjltowinkler.msapp.data.settings.SettingsRepository.settings.schoolWayEnabled

                                AnimatedContent(
                                    targetState = showStartseiteSkeleton,
                                    transitionSpec = {
                                        fadeIn(animationSpec = tween(250)) togetherWith fadeOut(animationSpec = tween(200))
                                    },
                                    label = "startseite_skeleton_transition"
                                ) { isSkeleton ->
                                    if (isSkeleton) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            de.kjltowinkler.msapp.ui.components.AppLoadingIndicator()
                                        }
                                    } else {
                                        val effectiveClass = de.kjltowinkler.msapp.data.timetable.TimetableRepository.getEffectiveUserClass(className)
                                        val targetDay = remember { de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay() }
                                        val lessonsForTargetDay = de.kjltowinkler.msapp.data.timetable.TimetableRepository.getLessonsForDay(targetDay)
                                        val allSubstitutions = remember(isStartseiteRefreshing) {
                                            de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.getInitialOrCachedEntries()
                                        }
                                        val mySubstitutions = remember(allSubstitutions, effectiveClass) {
                                            val cleanClass = effectiveClass.replace(" ", "").lowercase()
                                            val filtered = allSubstitutions.filter { entry ->
                                                entry.className.replace(" ", "").lowercase().contains(cleanClass)
                                            }
                                            if (filtered.isNotEmpty()) filtered else allSubstitutions
                                        }
                                        val cancellationCount = remember(mySubstitutions) {
                                            mySubstitutions.count { it.type.contains("Entfall", ignoreCase = true) }
                                        }
                                        val openTasks = de.kjltowinkler.msapp.data.task.TasksRepository.tasks.filter { !it.isCompleted }
                                        val todayIso = remember { de.kjltowinkler.msapp.data.task.getTodayDate().toIsoString() }
                                        val upcomingExams = de.kjltowinkler.msapp.data.exam.ExamsRepository.exams.filter { exam ->
                                            !exam.isArchived && exam.date.isNotBlank() && exam.date >= todayIso
                                        }

                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(rememberScrollState())
                                                .padding(top = 8.dp, bottom = 96.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            // 1. Expressive Hero Greeting & Decorative Cookie8 Badge
                                            ExpressiveHeroGreeting(
                                                accountName = accountName,
                                                className = className,
                                                schoolType = schoolType,
                                                onBadgeClick = { showNeuigkeitenScreen = true }
                                            )

                                            Spacer(modifier = Modifier.height(18.dp))

                                            // 2. Quick-Access Expressive Shape Strip
                                            ExpressiveQuickActionStrip(
                                                substitutionCount = mySubstitutions.size,
                                                openTaskCount = openTasks.size,
                                                upcomingExamCount = upcomingExams.size,
                                                onOpenTimetable = { selectedTab = 1 },
                                                onOpenSubstitutions = { selectedTab = 2 },
                                                onOpenTasks = { selectedTab = 3 },
                                                onOpenExams = { selectedTab = 4 },
                                                onOpenNews = { showNeuigkeitenScreen = true }
                                            )

                                            Spacer(modifier = Modifier.height(18.dp))

                                            // 3. Asymmetric Hero Bento Row (Next Lesson + Substitutions)
                                            ExpressiveHeroBentoRow(
                                                lessonsToday = lessonsForTargetDay,
                                                targetDay = targetDay,
                                                substitutionsCount = mySubstitutions.size,
                                                cancellationCount = cancellationCount,
                                                onOpenTimetable = { selectedTab = 1 },
                                                onOpenSubstitutions = { selectedTab = 2 }
                                            )

                                            Spacer(modifier = Modifier.height(20.dp))

                                            // 4. "Das ist neu" Editorial Header + Expressive Carousel
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 20.dp, end = 16.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = "Das ist neu",
                                                        style = MaterialTheme.typography.titleLarge.copy(
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    if (newsList.isNotEmpty()) {
                                                        Surface(
                                                            shape = de.kjltowinkler.msapp.theme.ExpressiveShapes.pill,
                                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                                        ) {
                                                            Text(
                                                                text = newsList.size.toString(),
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontWeight = FontWeight.Bold
                                                                ),
                                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                FilledTonalButton(
                                                    onClick = { showNeuigkeitenScreen = true },
                                                    shape = de.kjltowinkler.msapp.theme.ExpressiveShapes.pill,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                    modifier = Modifier
                                                        .height(32.dp)
                                                        .handCursor(),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        contentColor = MaterialTheme.colorScheme.onSurface
                                                    )
                                                ) {
                                                    Text(
                                                        text = "Alle anzeigen",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    )
                                                    Spacer(modifier = Modifier.width(2.dp))
                                                    Icon(
                                                        painter = painterResource(Res.drawable.ic_chevron_right),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(10.dp))

                                            StartseiteCarousel(
                                                newsItems = newsList,
                                                onItemClick = { item -> selectedArticleItem = item }
                                            )

                                            Spacer(modifier = Modifier.height(18.dp))

                                            // 5. Grouped Vertretungsplan Preview
                                            if (mySubstitutions.isNotEmpty()) {
                                                ExpressiveSubstitutionPreviewSection(
                                                    entries = mySubstitutions,
                                                    onEntryClick = { entry ->
                                                        highlightedSubstitutionEntryId = entry.id
                                                        selectedTab = 2
                                                    },
                                                    onSeeAllClick = { selectedTab = 2 }
                                                )
                                                Spacer(modifier = Modifier.height(14.dp))
                                            }

                                            // 6. Grouped Upcoming Tasks & Next Exam Preview
                                            if (openTasks.isNotEmpty() || upcomingExams.isNotEmpty()) {
                                                ExpressiveTasksAndExamsSection(
                                                    openTasks = openTasks,
                                                    upcomingExam = upcomingExams.firstOrNull(),
                                                    onTaskClick = { task ->
                                                        highlightedTaskId = task.id
                                                        selectedTab = 3
                                                    },
                                                    onExamClick = { selectedTab = 4 },
                                                    onSeeAllTasksClick = { selectedTab = 3 }
                                                )
                                                Spacer(modifier = Modifier.height(14.dp))
                                            }

                                            // 7. Schulweg-Karte (Mapbox + Live-Bus & Weckzeit), wenn aktiviert
                                            if (schoolWayEnabled) {
                                                SchoolWayMapCard(
                                                    useMaterialYou = useMaterialYou,
                                                    onOpenSchoolWaySettings = {
                                                        de.kjltowinkler.msapp.util.NavigationEvents.emitRoute("settings_school_way")
                                                    },
                                                    onOpenFullscreenMap = {
                                                        showFullscreenSchoolWayMap = true
                                                    }
                                                )

                                                Spacer(modifier = Modifier.height(16.dp))
                                            }

                                            val updateStatus by de.kjltowinkler.msapp.data.update.AppUpdateManager.checkStatus
                                            if (updateStatus is de.kjltowinkler.msapp.data.update.UpdateCheckStatus.UpdateAvailable) {
                                                val info = (updateStatus as de.kjltowinkler.msapp.data.update.UpdateCheckStatus.UpdateAvailable).updateInfo
                                                Card(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                    colors = CardDefaults.cardColors(
                                                        containerColor = MaterialTheme.colorScheme.primaryContainer
                                                    )
                                                ) {
                                                    Column(modifier = Modifier.padding(16.dp)) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            Icon(
                                                                painter = painterResource(Res.drawable.ic_refresh),
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                modifier = Modifier.size(24.dp)
                                                            )
                                                            Text(
                                                                text = "Neues Update verfügbar: v${info.versionName}",
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                fontSize = 16.sp
                                                            )
                                                        }
                                                        if (info.releaseNotes.isNotBlank()) {
                                                            Spacer(modifier = Modifier.height(6.dp))
                                                            Text(
                                                                text = info.releaseNotes,
                                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                                                fontSize = 14.sp
                                                            )
                                                        }
                                                        Spacer(modifier = Modifier.height(12.dp))
                                                        Button(
                                                            onClick = {
                                                                de.kjltowinkler.msapp.util.NavigationEvents.emitRoute(
                                                                    "settings",
                                                                    de.kjltowinkler.msapp.util.NavigationEvents.SETTINGS_AUTO_UPDATE
                                                                )
                                                            },
                                                            colors = ButtonDefaults.buttonColors(
                                                                containerColor = MaterialTheme.colorScheme.primary,
                                                                contentColor = MaterialTheme.colorScheme.onPrimary
                                                            )
                                                        ) {
                                                            Text("Jetzt aktualisieren")
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            de.kjltowinkler.msapp.ui.timetable.TimetableScreen(
                                modifier = Modifier.fillMaxSize(),
                                useMaterialYou = useMaterialYou,
                                onAddTaskForSubject = { subjectName ->
                                    selectedTab = 3
                                    isNewTaskStarred = false
                                    isNewTaskSchoolTask = true
                                    newTaskSubject = subjectName
                                    newTaskTargetListId = "my_tasks"
                                    showNewTaskBottomSheet = true
                                },
                                onNavigateToSubstitution = { entry ->
                                    highlightedSubstitutionEntryId = entry.id
                                    selectedTab = 2
                                    de.kjltowinkler.msapp.util.NavigationEvents.emit("substitution", entry.id)
                                }
                            )
                        }
                        2 -> {
                            de.kjltowinkler.msapp.ui.substitution.SubstitutionPlanScreen(
                                modifier = Modifier.fillMaxSize(),
                                useMaterialYou = useMaterialYou,
                                highlightEntryId = highlightedSubstitutionEntryId,
                                onHighlightHandled = { highlightedSubstitutionEntryId = null }
                            )
                        }
                        3 -> {
                            de.kjltowinkler.msapp.ui.tasks.TasksScreen(
                                modifier = Modifier.fillMaxSize(),
                                useMaterialYou = useMaterialYou,
                                highlightTaskId = highlightedTaskId,
                                onHighlightHandled = { highlightedTaskId = null },
                                onAddTaskClicked = { isStarred, targetListId, isSchoolTask ->
                                    isNewTaskStarred = isStarred
                                    newTaskTargetListId = targetListId
                                    isNewTaskSchoolTask = isSchoolTask
                                    showNewTaskBottomSheet = true
                                },
                                onNewListClicked = {
                                    showNewListScreen = true
                                },
                                onShareListClicked = { listToShare ->
                                    shareListTarget = listToShare
                                }
                            )
                        }
                        else -> {
                            de.kjltowinkler.msapp.ui.exams.ExamsScreen(
                                modifier = Modifier.fillMaxSize(),
                                isDesktop = false,
                                useMaterialYou = useMaterialYou,
                                onAddExamClicked = {
                                    examEditorTarget = null
                                    showExamEditorBottomSheet = true
                                },
                                onEditExamClicked = { exam ->
                                    examEditorTarget = exam
                                    showExamEditorBottomSheet = true
                                }
                            )
                        }
                    }
                }
            }

            // Vollbild SearchBar Overlay beim Ausklappen (nutzt natives Material 3 Predictive Back)
            ExpandedFullScreenSearchBar(
                state = searchBarState,
                inputField = inputField,
                colors = SearchBarDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                        val searchSuggestions = listOf(
                            "Vertretungsplan heute",
                            "Klausurentermine",
                            "Hausaufgaben Mathe",
                            "Lehrerzimmer",
                            "Schulkalender"
                        )
                        Text(
                            text = "Vorschläge",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        searchSuggestions.forEach { suggestion ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = suggestion,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                leadingContent = {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_search),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                colors = ListItemDefaults.colors(
                                    containerColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (suggestion.contains("Klausur", ignoreCase = true)) {
                                            selectedTab = 4
                                        } else {
                                            textFieldState.setTextAndPlaceCursorAtEnd(suggestion)
                                        }
                                        scope.launch { searchBarState.animateToCollapsed() }
                                    }
                            )
                    }
                }
            }

            if (selectedTab == 0 && !showNeuigkeitenScreen) {
                if (isTeacherOrAdmin) {
                    PlatformBackHandler(showFabMenu) { showFabMenu = false }

                    if (showFabMenu) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    showFabMenu = false
                                }
                        )
                    }

                    val fabContainerColor = if (useMaterialYou) {
                        ToggleFloatingActionButtonDefaults.containerColor()
                    } else {
                        ToggleFloatingActionButtonDefaults.containerColor(
                            initialColor = Color(0xFF395A3C),
                            finalColor = Color(0xFFABD0AA)
                        )
                    }
                    val menuItemContainerColor = if (useMaterialYou) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color(0xFF395A3C)
                    }
                    val menuItemContentColor = if (useMaterialYou) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        Color.White
                    }

                    FloatingActionButtonMenu(
                        modifier = Modifier.align(Alignment.BottomEnd),
                        expanded = showFabMenu,
                        button = {
                            de.kjltowinkler.msapp.ui.components.WithTooltip(
                                label = if (showFabMenu) "Menü schließen" else "Hinzufügen",
                                position = if (showFabMenu) TooltipAnchorPosition.Start else TooltipAnchorPosition.Above
                            ) {
                                ToggleFloatingActionButton(
                                    modifier = Modifier.handCursor(),
                                    checked = showFabMenu,
                                    onCheckedChange = { showFabMenu = !showFabMenu },
                                    containerColor = fabContainerColor
                                ) {
                                    val imageVector by remember {
                                        derivedStateOf {
                                            if (checkedProgress > 0.5f) Icons.Filled.Close else Icons.Filled.Add
                                        }
                                    }
                                    Icon(
                                        painter = rememberVectorPainter(imageVector),
                                        contentDescription = if (showFabMenu) "Menü schließen" else "Hinzufügen",
                                        modifier = Modifier.animateIcon({ checkedProgress })
                                    )
                                }
                            }
                        }
                    ) {
                        FloatingActionButtonMenuItem(
                            modifier = Modifier.handCursor(),
                            onClick = {
                                showFabMenu = false
                                isNewTaskStarred = false
                                isNewTaskSchoolTask = false
                                newTaskSubject = ""
                                newTaskTargetListId = "my_tasks"
                                showNewTaskBottomSheet = true
                            },
                            containerColor = menuItemContainerColor,
                            contentColor = menuItemContentColor,
                            icon = {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_add_task),
                                    contentDescription = null
                                )
                            },
                            text = {
                                Text("Aufgabe erstellen", maxLines = 1)
                            }
                        )
                        FloatingActionButtonMenuItem(
                            modifier = Modifier.handCursor(),
                            onClick = {
                                showFabMenu = false
                                showCreateNewsDialog = true
                            },
                            containerColor = menuItemContainerColor,
                            contentColor = menuItemContentColor,
                            icon = {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_tag_label),
                                    contentDescription = null
                                )
                            },
                            text = {
                                Text("Neuigkeit / Event", maxLines = 1)
                            }
                        )
                    }
                } else {
                    val fabContainerColor = if (useMaterialYou) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color(0xFF395A3C)
                    }
                    val fabContentColor = if (useMaterialYou) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        Color.White
                    }
                    Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                        de.kjltowinkler.msapp.ui.components.WithTooltip(
                            label = "Aufgabe erstellen"
                        ) {
                            FloatingActionButton(
                                onClick = {
                                    isNewTaskStarred = false
                                    isNewTaskSchoolTask = false
                                    newTaskSubject = ""
                                    newTaskTargetListId = "my_tasks"
                                    showNewTaskBottomSheet = true
                                },
                                containerColor = fabContainerColor,
                                contentColor = fabContentColor,
                                shape = de.kjltowinkler.msapp.theme.ExpressiveShapes.squircle,
                                modifier = Modifier
                                    .padding(16.dp)
                                    .handCursor()
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_add),
                                    contentDescription = "Hinzufügen",
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

        if (effectiveIsAdmin) {
            de.kjltowinkler.msapp.ui.desktop.AdminMobileModalNavigationRail(
                railState = adminRailState,
                selectedSection = activeAdminSection,
                onSectionSelected = { activeAdminSection = it }
            )
        }

        if (showNewTaskBottomSheet) {
            de.kjltowinkler.msapp.ui.tasks.NewTaskBottomSheet(
                initialIsStarred = isNewTaskStarred,
                initialIsSchoolTask = isNewTaskSchoolTask,
                initialSubject = newTaskSubject,
                targetListId = newTaskTargetListId,
                onDismissRequest = {
                    showNewTaskBottomSheet = false
                    newTaskSubject = ""
                },
                onSaveTask = { newTask ->
                    de.kjltowinkler.msapp.data.task.TasksRepository.addTask(newTask)
                    newTaskSubject = ""
                }
            )
        }

        if (showExamEditorBottomSheet) {
            val editingTarget = examEditorTarget
            if (editingTarget != null) {
                val currentExam = de.kjltowinkler.msapp.data.exam.ExamsRepository.exams.find { it.id == editingTarget.id } ?: editingTarget
                de.kjltowinkler.msapp.ui.exams.ExamDetailBottomSheet(
                    exam = currentExam,
                    useMaterialYou = useMaterialYou,
                    onDismissRequest = {
                        showExamEditorBottomSheet = false
                        examEditorTarget = null
                    },
                    onUpdateExam = { updated ->
                        de.kjltowinkler.msapp.data.exam.ExamsRepository.updateExam(updated)
                    },
                    onDeleteExam = { examId ->
                        de.kjltowinkler.msapp.data.exam.ExamsRepository.deleteExam(examId)
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar("Klausurtermin gelöscht", duration = SnackbarDuration.Short)
                        }
                    }
                )
            } else {
                de.kjltowinkler.msapp.ui.exams.ExamEditorModal(
                    existingExam = null,
                    isDesktop = false,
                    onDismiss = {
                        showExamEditorBottomSheet = false
                        examEditorTarget = null
                    },
                    onSaved = {
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar("Klausurtermin eingetragen", duration = SnackbarDuration.Short)
                        }
                    }
                )
            }
        }

        if (showNewListScreen) {
            de.kjltowinkler.msapp.ui.tasks.NewListScreen(
                onDismissRequest = { showNewListScreen = false },
                onSaveList = { newTitle ->
                    de.kjltowinkler.msapp.data.task.TasksRepository.createPrivateList(newTitle)
                    showNewListScreen = false
                },
                useMaterialYou = useMaterialYou
            )
        }

        AnimatedVisibility(
            visible = shareListTarget != null,
            enter = slideInVertically(
                initialOffsetY = { (it * 0.12f).toInt() },
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + fadeIn(animationSpec = tween(240)),
            exit = slideOutVertically(
                targetOffsetY = { (it * 0.12f).toInt() },
                animationSpec = tween(220, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(180))
        ) {
            shareListTarget?.let { list ->
                de.kjltowinkler.msapp.ui.tasks.ShareListScreen(
                    list = list,
                    onDismissRequest = { shareListTarget = null },
                    useMaterialYou = useMaterialYou
                )
            }
        }

        // Vollbild-Ansicht: "Das ist neu" (NeuigkeitenScreen) entsprechend den Figma-Designs
        AnimatedVisibility(
            visible = showNeuigkeitenScreen,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(300, easing = FastOutSlowInEasing)
            ) + fadeIn(animationSpec = tween(200)),
            exit = slideOutHorizontally(
                targetOffsetX = { it / 3 },
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + scaleOut(
                targetScale = 0.90f,
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(220))
        ) {
            PredictiveBackContainer(
                enabled = showNeuigkeitenScreen && !showCreateNewsDialog,
                onBack = { showNeuigkeitenScreen = false },
                modifier = Modifier.fillMaxSize()
            ) {
                de.kjltowinkler.msapp.ui.news.NeuigkeitenScreen(
                    onBackClicked = { showNeuigkeitenScreen = false },
                    modifier = Modifier.fillMaxSize(),
                    useMaterialYou = useMaterialYou
                )
            }
        }

        // Vollbild-Ansicht: Admin-Bereich aus der Navigation Rail
        AnimatedVisibility(
            visible = effectiveIsAdmin && activeAdminSection != null,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(300, easing = FastOutSlowInEasing)
            ) + fadeIn(animationSpec = tween(200)),
            exit = slideOutHorizontally(
                targetOffsetX = { it / 3 },
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + scaleOut(
                targetScale = 0.90f,
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(220))
        ) {
            val section = activeAdminSection
            if (section != null) {
                PredictiveBackContainer(
                    enabled = true,
                    onBack = { activeAdminSection = null },
                    modifier = Modifier.fillMaxSize()
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        de.kjltowinkler.msapp.ui.desktop.DesktopAdminPanelScreen(
                            section = section,
                            onBackToApp = { activeAdminSection = null },
                            modifier = Modifier
                                .fillMaxSize()
                                .systemBarsPadding()
                        )
                    }
                }
            }
        }

        // Vollbild-Ansicht: Ausgewählter Artikel mit Karussell für alle Bilder
        AnimatedVisibility(
            visible = selectedArticleItem != null,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(300, easing = FastOutSlowInEasing)
            ) + fadeIn(animationSpec = tween(200)),
            exit = slideOutHorizontally(
                targetOffsetX = { it / 3 },
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + scaleOut(
                targetScale = 0.90f,
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(220))
        ) {
            selectedArticleItem?.let { article ->
                PredictiveBackContainer(
                    enabled = true,
                    onBack = { selectedArticleItem = null },
                    modifier = Modifier.fillMaxSize()
                ) {
                    de.kjltowinkler.msapp.ui.news.NewsArticleScreen(
                        item = article,
                        articles = de.kjltowinkler.msapp.data.news.NewsRepository.newsFlow.collectAsState().value,
                        onBackClicked = { selectedArticleItem = null },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Vollbild-Ansicht: Schulweg-Karte im Stil der Artikelansicht mit TopBar
        AnimatedVisibility(
            visible = showFullscreenSchoolWayMap,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(300, easing = FastOutSlowInEasing)
            ) + fadeIn(animationSpec = tween(200)),
            exit = slideOutHorizontally(
                targetOffsetX = { it / 3 },
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + scaleOut(
                targetScale = 0.90f,
                animationSpec = tween(280, easing = FastOutSlowInEasing)
            ) + fadeOut(animationSpec = tween(220))
        ) {
            PredictiveBackContainer(
                enabled = showFullscreenSchoolWayMap,
                onBack = { showFullscreenSchoolWayMap = false },
                modifier = Modifier.fillMaxSize()
            ) {
                SchoolWayMapFullscreenScreen(
                    onBackClicked = { showFullscreenSchoolWayMap = false },
                    onOpenSchoolWaySettings = {
                        showFullscreenSchoolWayMap = false
                        de.kjltowinkler.msapp.util.NavigationEvents.emitRoute("settings_school_way")
                    },
                    useMaterialYou = useMaterialYou,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (showCreateNewsDialog) {
            de.kjltowinkler.msapp.ui.news.CreateNewsDialog(
                onDismissRequest = { showCreateNewsDialog = false },
                onSave = { request ->
                    scope.launch {
                        de.kjltowinkler.msapp.data.news.NewsRepository.createNews(request)
                        showCreateNewsDialog = false
                    }
                }
            )
        }
    }
}

@Preview
@Composable
private fun HomeScreenPreview() {
    AppTheme(darkTheme = true) {
        HomeScreen()
    }
}
