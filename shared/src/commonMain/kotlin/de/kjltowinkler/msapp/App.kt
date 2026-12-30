package de.kjltowinkler.msapp

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import de.kjltowinkler.msapp.util.PlatformNetworkMonitor
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.kjltowinkler.msapp.data.auth.LoginRequest
import de.kjltowinkler.msapp.data.auth.SetInitialPasswordRequest
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.theme.AppTheme
import de.kjltowinkler.msapp.ui.components.LocalPredictiveBackEnabled
import de.kjltowinkler.msapp.ui.onboarding.OnboardingOneTimePasswordScreen
import de.kjltowinkler.msapp.ui.onboarding.OnboardingUsernameScreen
import de.kjltowinkler.msapp.ui.onboarding.OnboardingWelcomeScreen
import kotlinx.coroutines.launch

object AppRoutes {
    const val START = "start"
    const val WELCOME = "welcome"
    const val USERNAME = "username"
    const val ONE_TIME_PASSWORD = "one_time_password"
    const val NEW_PASSWORD = "new_password"
    const val TWO_FACTOR_AUTH = "two_factor_auth"
    const val TWO_FACTOR_CONNECT = "two_factor_connect"
    const val TWO_FACTOR_CONFIRM = "two_factor_confirm"
    const val READY = "ready"
    
    // Regulärer Login für Accounts mit eigenem Passwort
    const val LOGIN_PASSWORD = "login_password"
    const val LOGIN_READY = "login_ready"

    // Kurs-Einrichtung (falls noch nicht abgeschlossen)
    const val COURSE_SETUP = "course_setup"

    // Hauptseite
    const val HOME = "home"

    // Einstellungen
    const val SETTINGS = "settings"
    const val SETTINGS_SCHOOL_WAY = "settings_school_way"
    const val SETTINGS_COURSES = "settings_courses"
    const val SETTINGS_WEAR_DEVICES = "settings_wear_devices"

    // Smartwatch-Pairing
    const val PAIR_SMARTWATCH_PROCEED = "pair_smartwatch_proceed"
    const val PAIR_SMARTWATCH_PAIRING = "pair_smartwatch_pairing"

    // Benachrichtigungen
    const val NOTIFICATIONS = "notifications"

    // Neuigkeiten
    const val NEWS = "news"
}

/**
 * Zustand des Accounts für die Navigation:
 * - hasCustomPassword: Hat der Account bereits ein eigenes Passwort oder noch das Einmalpasswort der Schule?
 * - isTwoFactorEnabled: Ist 2FA bereits eingerichtet?
 */
data class MockAccountState(
    val username: String = "Sebastian Wagner",
    val loginUsername: String = "sebastian.wagner",
    val email: String = "sebastian.wagner@mssof.onmicrosoft.com",
    val studentId: String = "#104829",
    val className: String = "9aR",
    val schoolType: String = "Realschule",
    val classTeacher: String = "Hr. Thomas",
    val avatarType: String = "initials",
    val avatarColorHex: Long = 0xFF395A3CL,
    val avatarUrl: String? = null,
    val hasCustomPassword: Boolean = false,
    val isTwoFactorEnabled: Boolean = false,
    val isAdmin: Boolean = false
)

fun de.kjltowinkler.msapp.data.auth.UserProfileDto.toAccountState(): MockAccountState = MockAccountState(
    username = fullName.ifBlank { username },
    loginUsername = username,
    email = email,
    studentId = studentId,
    className = className,
    schoolType = schoolType,
    classTeacher = classTeacher,
    avatarType = avatarType,
    avatarColorHex = avatarColorHex,
    avatarUrl = avatarUrl,
    hasCustomPassword = hasCustomPassword,
    isTwoFactorEnabled = isTwoFactorEnabled,
    isAdmin = role.contains("ADMIN", ignoreCase = true) ||
        username.equals("admin", ignoreCase = true) ||
        email.startsWith("admin@", ignoreCase = true)
)

fun createMockAccount(
    enteredUsername: String,
    hasCustomPassword: Boolean,
    isTwoFactorEnabled: Boolean
): MockAccountState {
    val clean = enteredUsername.trim()
    val lower = clean.lowercase()
    return when {
        lower.contains("anna") || lower.contains("becker") -> {
            MockAccountState(
                username = if (clean.isNotBlank()) clean else "Anna Becker",
                email = "anna.becker@mssof.onmicrosoft.com",
                studentId = "#102341",
                className = "7bG",
                schoolType = "Gymnasium",
                classTeacher = "Fr. Schneider",
                avatarType = "initials",
                avatarColorHex = 0xFF6B4FA2L,
                hasCustomPassword = hasCustomPassword,
                isTwoFactorEnabled = isTwoFactorEnabled
            )
        }
        lower.contains("leon") || lower.contains("schmidt") -> {
            MockAccountState(
                username = if (clean.isNotBlank()) clean else "Leon Schmidt",
                email = "leon.schmidt@mssof.onmicrosoft.com",
                studentId = "#105582",
                className = "10aH",
                schoolType = "Hauptschule",
                classTeacher = "Hr. Weber",
                avatarType = "mascot_clean",
                avatarColorHex = 0xFF007A78L,
                hasCustomPassword = hasCustomPassword,
                isTwoFactorEnabled = isTwoFactorEnabled
            )
        }
        lower.contains("thomas") || lower.contains("lehrer") -> {
            MockAccountState(
                username = if (clean.isNotBlank()) clean else "Hr. Thomas",
                email = "thomas@merianschule.de",
                studentId = "#100002",
                className = "9aR (Leitung)",
                schoolType = "Realschule",
                classTeacher = "Hr. Thomas (Selbst)",
                avatarType = "app_icon",
                avatarColorHex = 0xFF395A3CL,
                hasCustomPassword = hasCustomPassword,
                isTwoFactorEnabled = isTwoFactorEnabled
            )
        }
        lower.contains("wagner") || lower.contains("sebastian") -> {
            MockAccountState(
                username = if (clean.isNotBlank()) clean else "Sebastian Wagner",
                email = if (clean.contains("@")) clean else "sebastian.wagner@mssof.onmicrosoft.com",
                studentId = "#104829",
                className = "9aR",
                schoolType = "Realschule",
                classTeacher = "Hr. Thomas",
                avatarType = "initials",
                avatarColorHex = 0xFF395A3CL,
                hasCustomPassword = hasCustomPassword,
                isTwoFactorEnabled = isTwoFactorEnabled
            )
        }
        else -> {
            val name = if (clean.isNotBlank()) clean else "Sebastian Wagner"
            val email = if (clean.contains("@")) clean else {
                val emailPrefix = name.lowercase().replace("\\s+".toRegex(), ".")
                "$emailPrefix@mssof.onmicrosoft.com"
            }
            MockAccountState(
                username = name,
                email = email,
                studentId = "#104829",
                className = "8bR",
                schoolType = "Realschule",
                classTeacher = "Fr. Hoffmann",
                avatarType = "initials",
                avatarColorHex = 0xFF1B65A4L,
                hasCustomPassword = hasCustomPassword,
                isTwoFactorEnabled = isTwoFactorEnabled
            )
        }
    }
}

@Composable
@Preview
fun App() {
    val userSettings = de.kjltowinkler.msapp.data.settings.SettingsRepository.settings
    val isDarkTheme = userSettings.isDarkTheme
    val isDynamicColor = userSettings.isDynamicColor
    val isPredictiveBackEnabled = userSettings.isPredictiveBackEnabled

    AppTheme(darkTheme = isDarkTheme, dynamicColor = isDynamicColor) {
        CompositionLocalProvider(
            LocalPredictiveBackEnabled provides isPredictiveBackEnabled
        ) {
            val navController = rememberNavController()

            PlatformNavigationBackHandler(navController)

        val coroutineScope = rememberCoroutineScope()
        var loginError by remember { mutableStateOf<String?>(null) }
        var isLoggingIn by remember { mutableStateOf(false) }
        var usernameError by remember { mutableStateOf<String?>(null) }
        var isCheckingUsername by remember { mutableStateOf(false) }
        val usernameTextFieldState = rememberTextFieldState("")
        var oneTimePasswordError by remember { mutableStateOf<String?>(null) }
        var isCheckingOneTimePassword by remember { mutableStateOf(false) }
        var newPasswordError by remember { mutableStateOf<String?>(null) }
        var isSettingNewPassword by remember { mutableStateOf(false) }
        var initialPasswordEntered by remember { mutableStateOf("") }
        var isOnboardingFlow by remember { mutableStateOf(false) }
        var twoFactorTempToken by remember { mutableStateOf<String?>(null) }
        var isLoginTwoFactorVerification by remember { mutableStateOf(false) }
        var twoFactorSetupUri by remember { mutableStateOf<String?>(null) }
        var twoFactorBackupSecret by remember { mutableStateOf<String?>(null) }
        var isLoadingTwoFactorSetup by remember { mutableStateOf(false) }
        var isConfirmingTwoFactor by remember { mutableStateOf(false) }
        var twoFactorConfirmError by remember { mutableStateOf<String?>(null) }
        var lastEnteredPassword by remember { mutableStateOf("") }
        var isSettingUpTwoFactorFromSettings by remember { mutableStateOf(false) }
        var pendingShareTokenToAccept by remember { mutableStateOf<String?>(null) }

        // Aktueller Account-Status (wird bei bestehender Sitzung aus dem Speicher geladen)
        var currentAccount by remember {
            mutableStateOf(
                BackendApiClient.currentUser?.toAccountState() ?: MockAccountState()
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            val isDesktop = getPlatform().name.startsWith("Desktop") || maxWidth >= 840.dp
            val initialRoute = remember {
                if (BackendApiClient.isLoggedIn) {
                    if (BackendApiClient.currentUser?.hasCustomPassword == false) {
                        AppRoutes.NEW_PASSWORD
                    } else {
                        AppRoutes.HOME
                    }
                } else if (isDesktop) {
                    AppRoutes.USERNAME
                } else {
                    AppRoutes.WELCOME
                }
            }

            // Automatische Sitzungsüberprüfung beim Start & Update-Check
            LaunchedEffect(Unit) {
                // Realtime WebSocket & periodischen Sync direkt beim Start aktivieren
                de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.initializeRealtimeListener()
                de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.startPeriodicSync()
                de.kjltowinkler.msapp.data.timetable.TimetableSyncManager.initializeRealtimeListener()

                // Prüft auf neue App-Updates und Stundenplan-Aktualisierungen
                de.kjltowinkler.msapp.data.update.AppUpdateManager.checkAndNotifyUpdate()
                de.kjltowinkler.msapp.data.timetable.TimetableSyncManager.checkForUpdates(forceRefresh = true, notifyIfChanged = true)

                val pendingNav = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("pending_navigate_to")
                val pendingHighlight = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("pending_highlight_id")
                if (pendingNav != null) {
                    de.kjltowinkler.msapp.data.storage.PlatformStorage.remove("pending_navigate_to")
                    de.kjltowinkler.msapp.data.storage.PlatformStorage.remove("pending_highlight_id")
                    if (pendingNav == "settings" && BackendApiClient.isLoggedIn) {
                        if (!pendingHighlight.isNullOrBlank()) {
                            de.kjltowinkler.msapp.util.NavigationEvents.pendingTarget =
                                de.kjltowinkler.msapp.util.NavigationTarget("settings", pendingHighlight)
                        }
                        if (navController.currentDestination?.route != AppRoutes.SETTINGS) {
                            navController.navigate(AppRoutes.SETTINGS)
                        }
                    } else {
                        de.kjltowinkler.msapp.util.NavigationEvents.emit(pendingNav, pendingHighlight)
                    }
                }

                val pendingShare = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("pending_share_token")
                if (!pendingShare.isNullOrBlank() && BackendApiClient.isLoggedIn) {
                    de.kjltowinkler.msapp.data.storage.PlatformStorage.remove("pending_share_token")
                    pendingShareTokenToAccept = pendingShare
                }
            }

            LaunchedEffect(BackendApiClient.isLoggedIn) {
                if (BackendApiClient.isLoggedIn) {
                    val pendingShare = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("pending_share_token")
                    if (!pendingShare.isNullOrBlank()) {
                        de.kjltowinkler.msapp.data.storage.PlatformStorage.remove("pending_share_token")
                        pendingShareTokenToAccept = pendingShare
                    }
                    launch {
                        de.kjltowinkler.msapp.data.task.TasksRepository.checkPendingInvitations()
                    }
                }
            }

            LaunchedEffect(navController) {
                launch {
                    de.kjltowinkler.msapp.util.NavigationEvents.targetFlow.collect { target ->
                        if (target.route == "settings" && BackendApiClient.isLoggedIn) {
                            try {
                                if (navController.currentDestination?.route != AppRoutes.SETTINGS) {
                                    navController.navigate(AppRoutes.SETTINGS)
                                }
                            } catch (_: Throwable) {}
                        } else if (target.route == AppRoutes.SETTINGS_SCHOOL_WAY) {
                            try {
                                if (navController.currentDestination?.route != AppRoutes.SETTINGS_SCHOOL_WAY) {
                                    navController.navigate(AppRoutes.SETTINGS_SCHOOL_WAY)
                                }
                            } catch (_: Throwable) {}
                        } else if (target.route == AppRoutes.PAIR_SMARTWATCH_PROCEED && BackendApiClient.isLoggedIn) {
                            try {
                                if (navController.currentDestination?.route != AppRoutes.PAIR_SMARTWATCH_PROCEED) {
                                    navController.navigate(AppRoutes.PAIR_SMARTWATCH_PROCEED)
                                }
                            } catch (_: Throwable) {}
                        } else if ((target.route == "substitution" || target.route == "tasks" || target.route == "home") && BackendApiClient.isLoggedIn) {
                            try {
                                if (navController.currentDestination?.route != AppRoutes.HOME) {
                                    navController.popBackStack(AppRoutes.HOME, inclusive = false)
                                }
                            } catch (_: Throwable) {}
                        }
                    }
                }
                launch {
                    de.kjltowinkler.msapp.util.NavigationEvents.shareTokenFlow.collect { token ->
                        if (BackendApiClient.isLoggedIn) {
                            pendingShareTokenToAccept = token
                        } else {
                            de.kjltowinkler.msapp.data.storage.PlatformStorage.setString("pending_share_token", token)
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {

                if (BackendApiClient.isLoggedIn) {
                    de.kjltowinkler.msapp.data.settings.SettingsRepository.syncWithServer()
                    de.kjltowinkler.msapp.data.notifications.NotificationRepository.reloadForCurrentUser()
                    de.kjltowinkler.msapp.data.settings.SettingsRepository.startRealtimeSync()
                    de.kjltowinkler.msapp.data.task.TasksRepository.syncWithServer()
                    de.kjltowinkler.msapp.data.task.TasksRepository.startRealtimeSync()
                    de.kjltowinkler.msapp.data.exam.ExamsRepository.syncWithServer()
                    de.kjltowinkler.msapp.data.exam.ExamsRepository.startRealtimeSync()
                    de.kjltowinkler.msapp.data.task.TaskNotificationManager.checkAndNotify()
                    BackendApiClient.fetchUserCourses().onSuccess { courses ->
                        de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(courses)
                    }
                    BackendApiClient.getProfile().onSuccess { user ->
                        currentAccount = user.toAccountState()

                        // Falls der Account noch das Einmal-Passwort hat -> zwingend neues Passwort erstellen lassen!
                        if (!user.hasCustomPassword) {
                            isOnboardingFlow = true
                            navController.navigate(AppRoutes.NEW_PASSWORD) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }.onFailure { err ->
                        val msg = err.message ?: ""
                        if (msg.contains("401") || msg.contains("Nicht autorisiert", ignoreCase = true)) {
                            de.kjltowinkler.msapp.data.notifications.NotificationRepository.clearAndReset()
                            BackendApiClient.logout()
                            de.kjltowinkler.msapp.data.task.TasksRepository.clearAndReset()
                            de.kjltowinkler.msapp.data.exam.ExamsRepository.clearAndReset()
                            de.kjltowinkler.msapp.data.schulportal.SchulportalClient.clearCredentials()
                            de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(emptyList())
                            val defaultRoute = if (isDesktop) AppRoutes.USERNAME else AppRoutes.WELCOME
                            navController.navigate(defaultRoute) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                }
            }

            // Periodischer Aufgaben-Erinnerungs- und Überfälligkeits-Checker (jede Minute bei aktiver App)
            LaunchedEffect(Unit) {
                while (true) {
                    de.kjltowinkler.msapp.data.task.TaskNotificationManager.checkAndNotify()
                    kotlinx.coroutines.delay(60_000L)
                }
            }

            // Automatische Synchronisation bei Wiederherstellung der Netzwerkverbindung
            val isNetworkOnline by PlatformNetworkMonitor.isOnline.collectAsState()
            var wasNetworkOffline by remember { mutableStateOf(false) }

            LaunchedEffect(isNetworkOnline) {
                if (!isNetworkOnline) {
                    wasNetworkOffline = true
                } else if (wasNetworkOffline) {
                    wasNetworkOffline = false
                    // Re-Sync nach Offline-Phase
                    if (BackendApiClient.isLoggedIn) {
                        de.kjltowinkler.msapp.data.settings.SettingsRepository.syncWithServer()
                        de.kjltowinkler.msapp.data.task.TasksRepository.syncWithServer()
                        de.kjltowinkler.msapp.data.exam.ExamsRepository.syncWithServer()
                        BackendApiClient.fetchUserCourses().onSuccess { courses ->
                            de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(courses)
                        }
                    }
                    de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.checkForUpdates(
                        forceRefresh = true,
                        notifyIfChanged = false
                    )
                    de.kjltowinkler.msapp.data.timetable.TimetableRepository.loadFromServer(
                        de.kjltowinkler.msapp.data.timetable.TimetableRepository.getEffectiveUserClass()
                    )
                }
            }

            val currentAccountAvatarBitmap = de.kjltowinkler.msapp.ui.account.rememberAvatarBitmap(currentAccount.avatarUrl)
            val currentAccountAvatarPainter = remember(currentAccountAvatarBitmap) {
                currentAccountAvatarBitmap?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it) }
            }

            // NavHost aus Navigation Compose (>= 2.8.0) unterstützt nativ Predictive Back Gesten:
            // 1. Auf dem Root-Screen ist kein vorheriger Screen auf dem Backstack vorhanden,
            //    sodass Android nativ die System-Animation (Back-to-Home) ausführt.
            // 2. Auf Folgeseiten fängt NavHost die Wischgeste ab und trackt
            //    die Geste mit popExitTransition & popEnterTransition in Echtzeit.
            NavHost(
                navController = navController,
                startDestination = initialRoute,
                modifier = Modifier
                    .fillMaxSize()
                    .platformEdgeBackGesture(),
                enterTransition = {
                    slideInHorizontally(
                        initialOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                    ) + fadeIn(animationSpec = tween(durationMillis = 220))
                },
                exitTransition = {
                    slideOutHorizontally(
                        targetOffsetX = { fullWidth -> -fullWidth / 6 },
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                    ) + scaleOut(
                        targetScale = 0.95f,
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                    ) + fadeOut(animationSpec = tween(durationMillis = 220))
                },
                popEnterTransition = {
                    slideInHorizontally(
                        initialOffsetX = { fullWidth -> -fullWidth / 6 },
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                    ) + (if (isPredictiveBackEnabled) {
                        scaleIn(
                            initialScale = 0.95f,
                            transformOrigin = TransformOrigin.Center,
                            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                        )
                    } else EnterTransition.None) + fadeIn(animationSpec = tween(durationMillis = 240))
                },
                popExitTransition = {
                    slideOutHorizontally(
                        targetOffsetX = { fullWidth -> fullWidth / 3 },
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                    ) + (if (isPredictiveBackEnabled) {
                        scaleOut(
                            targetScale = 0.90f,
                            transformOrigin = TransformOrigin.Center,
                            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                        )
                    } else ExitTransition.None) + fadeOut(animationSpec = tween(durationMillis = 240))
                }
            ) {
                val handleUsernameNext: (String) -> Unit = { enteredUsername ->
                    if (!isCheckingUsername) {
                        val clean = enteredUsername.trim()
                        if (clean.isNotBlank()) {
                            val hasOtp = clean.contains("otp", ignoreCase = true) ||
                                        clean.contains("einmal", ignoreCase = true)
                            val has2Fa = clean.contains("2fa", ignoreCase = true)

                            if (clean.equals("demo", ignoreCase = true) ||
                                clean.equals("demo-admin", ignoreCase = true) ||
                                clean.equals("demo admin", ignoreCase = true)
                            ) {
                                val demoIsAdmin = clean.contains("admin", ignoreCase = true)
                                currentAccount = createMockAccount(
                                    enteredUsername = if (demoIsAdmin) "Administrator" else "Sebastian Wagner",
                                    hasCustomPassword = true,
                                    isTwoFactorEnabled = false
                                ).copy(isAdmin = demoIsAdmin)
                                usernameError = null
                                navController.navigateSingle(AppRoutes.HOME, setOf(AppRoutes.USERNAME, AppRoutes.WELCOME)) {
                                    popUpTo(initialRoute) { inclusive = true }
                                }
                            } else if (hasOtp) {
                                isOnboardingFlow = true
                                currentAccount = createMockAccount(
                                    enteredUsername = clean,
                                    hasCustomPassword = false,
                                    isTwoFactorEnabled = has2Fa
                                )
                                usernameError = null
                                navController.navigateSingle(
                                    AppRoutes.ONE_TIME_PASSWORD,
                                    setOf(AppRoutes.USERNAME, AppRoutes.WELCOME)
                                )
                            } else {
                                isCheckingUsername = true
                                usernameError = null

                                coroutineScope.launch {
                                    BackendApiClient.checkAccount(clean)
                                        .onSuccess { response ->
                                            isCheckingUsername = false
                                            if (response.exists) {
                                                usernameError = null
                                                currentAccount = MockAccountState(
                                                    username = response.fullName?.ifBlank { response.username } ?: clean,
                                                    loginUsername = response.username ?: clean,
                                                    email = response.email ?: clean,
                                                    studentId = response.studentId ?: "",
                                                    className = response.className ?: "9aR",
                                                    schoolType = response.schoolType ?: "Realschule",
                                                    classTeacher = response.classTeacher ?: "Hr. Thomas",
                                                    avatarType = response.avatarType ?: "initials",
                                                    avatarColorHex = response.avatarColorHex ?: 0xFF395A3CL,
                                                    avatarUrl = response.avatarUrl,
                                                    hasCustomPassword = response.hasCustomPassword,
                                                    isTwoFactorEnabled = response.isTwoFactorEnabled
                                                )
                                                loginError = null
                                                oneTimePasswordError = null
                                                newPasswordError = null

                                                if (!response.hasCustomPassword) {
                                                    isOnboardingFlow = true
                                                    navController.navigateSingle(
                                                        AppRoutes.ONE_TIME_PASSWORD,
                                                        setOf(AppRoutes.USERNAME, AppRoutes.WELCOME)
                                                    )
                                                } else {
                                                    isOnboardingFlow = false
                                                    navController.navigateSingle(
                                                        AppRoutes.LOGIN_PASSWORD,
                                                        setOf(AppRoutes.USERNAME, AppRoutes.WELCOME)
                                                    )
                                                }
                                            } else {
                                                usernameError = "Dieser Account existiert nicht. Bitte überprüfe deine Eingabe."
                                            }
                                        }
                                        .onFailure { err ->
                                            isCheckingUsername = false
                                            val msg = err.message ?: ""
                                            usernameError = "Verbindung zum Server fehlgeschlagen. Bitte prüfe deine Internetverbindung (${msg.ifBlank { "Netzwerkfehler" }})."
                                        }
                                }
                            }
                        }
                    }
                }

                composable(
                    route = AppRoutes.START,
                    enterTransition = { fadeIn(animationSpec = tween(durationMillis = 200)) },
                    exitTransition = { fadeOut(animationSpec = tween(durationMillis = 350)) }
                ) {
                    de.kjltowinkler.msapp.ui.start.AppStartScreen(
                        onFinished = {
                            if (navController.currentDestination?.route == AppRoutes.START) {
                                val targetRoute = if (BackendApiClient.isLoggedIn) {
                                    if (BackendApiClient.currentUser?.hasCustomPassword == false) {
                                        AppRoutes.NEW_PASSWORD
                                    } else {
                                        AppRoutes.HOME
                                    }
                                } else if (isDesktop) {
                                    AppRoutes.USERNAME
                                } else {
                                    AppRoutes.WELCOME
                                }
                                navController.navigate(targetRoute) {
                                    popUpTo(AppRoutes.START) { inclusive = true }
                                }

                                val pendingNav = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("pending_navigate_to")
                                val pendingHighlight = de.kjltowinkler.msapp.data.storage.PlatformStorage.getString("pending_highlight_id")
                                if (pendingNav != null && BackendApiClient.isLoggedIn) {
                                    de.kjltowinkler.msapp.data.storage.PlatformStorage.remove("pending_navigate_to")
                                    de.kjltowinkler.msapp.data.storage.PlatformStorage.remove("pending_highlight_id")
                                    if (pendingNav == "settings") {
                                        if (!pendingHighlight.isNullOrBlank()) {
                                            de.kjltowinkler.msapp.util.NavigationEvents.pendingTarget =
                                                de.kjltowinkler.msapp.util.NavigationTarget("settings", pendingHighlight)
                                        }
                                        if (navController.currentDestination?.route != AppRoutes.SETTINGS) {
                                            navController.navigate(AppRoutes.SETTINGS)
                                        }
                                    } else {
                                        de.kjltowinkler.msapp.util.NavigationEvents.emit(pendingNav, pendingHighlight)
                                    }
                                }
                            }
                        }
                    )
                }

                composable(AppRoutes.WELCOME) {
                    if (isDesktop) {
                        OnboardingUsernameScreen(
                            textFieldState = usernameTextFieldState,
                            isLoading = isCheckingUsername,
                            errorMessage = usernameError,
                            onBackClicked = {
                                usernameError = null
                            },
                            onNextClicked = handleUsernameNext
                        )
                    } else {
                        OnboardingWelcomeScreen(
                            onNextClicked = {
                                navController.navigateSingle(AppRoutes.USERNAME, setOf(AppRoutes.WELCOME))
                            },
                            onAccessibilityClicked = {
                                // Schnelleinstellungen für Barrierefreiheit
                            }
                        )
                    }
                }
                composable(AppRoutes.USERNAME) {
                    OnboardingUsernameScreen(
                        textFieldState = usernameTextFieldState,
                        isLoading = isCheckingUsername,
                        errorMessage = usernameError,
                        onBackClicked = {
                            if (!isCheckingUsername) {
                                usernameError = null
                                if (!isDesktop) {
                                    navController.popBackStackIf(AppRoutes.USERNAME)
                                }
                            }
                        },
                        onNextClicked = handleUsernameNext
                    )
                }
            
            // --- PFAD A: ONBOARDING / ERSTEINRICHTUNG (Einmalpasswort) ---
            composable(AppRoutes.ONE_TIME_PASSWORD) {
                OnboardingOneTimePasswordScreen(
                    accountName = currentAccount.username,
                    avatarPainter = currentAccountAvatarPainter,
                    isLoading = isCheckingOneTimePassword,
                    errorMessage = oneTimePasswordError,
                    onBackClicked = {
                        oneTimePasswordError = null
                        navController.popBackStackIf(AppRoutes.ONE_TIME_PASSWORD)
                    },
                    onChangeAccountClicked = {
                        oneTimePasswordError = null
                        navController.popBackStack(AppRoutes.USERNAME, inclusive = false)
                    },
                    onNextClicked = { oneTimePassword ->
                        if (isCheckingOneTimePassword) return@OnboardingOneTimePasswordScreen
                        oneTimePasswordError = null
                        isCheckingOneTimePassword = true

                        val identifier = when {
                            currentAccount.loginUsername.isNotBlank() -> currentAccount.loginUsername
                            currentAccount.email.isNotBlank() && currentAccount.email.contains("@") -> currentAccount.email
                            else -> currentAccount.username
                        }

                        coroutineScope.launch {
                            val result = BackendApiClient.login(LoginRequest(usernameOrEmail = identifier, password = oneTimePassword))
                                .recoverCatching {
                                    val fallbackIdentifier = if (identifier == currentAccount.loginUsername && currentAccount.email.contains("@")) {
                                        currentAccount.email
                                    } else {
                                        currentAccount.username
                                    }
                                    if (fallbackIdentifier != identifier && fallbackIdentifier.isNotBlank()) {
                                        BackendApiClient.login(LoginRequest(usernameOrEmail = fallbackIdentifier, password = oneTimePassword)).getOrThrow()
                                    } else {
                                        throw it
                                    }
                                }

                            result.onSuccess {
                                isCheckingOneTimePassword = false
                                oneTimePasswordError = null
                                initialPasswordEntered = oneTimePassword
                                navController.navigateSingle(AppRoutes.NEW_PASSWORD, setOf(AppRoutes.ONE_TIME_PASSWORD))
                            }.onFailure { err ->
                                isCheckingOneTimePassword = false
                                val msg = err.message ?: ""
                                oneTimePasswordError = when {
                                    msg.contains("ConnectException") || msg.contains("UnresolvedAddressException") || msg.contains("Failed to connect") -> {
                                        "Verbindung zum Server fehlgeschlagen. Bitte prüfe deine Internetverbindung."
                                    }
                                    else -> {
                                        "Das Einmal-Passwort ist nicht korrekt."
                                    }
                                }
                            }
                        }
                    }
                )
            }
            composable(AppRoutes.NEW_PASSWORD) {
                de.kjltowinkler.msapp.ui.onboarding.OnboardingNewPasswordScreen(
                    accountName = currentAccount.username,
                    avatarPainter = currentAccountAvatarPainter,
                    isLoading = isSettingNewPassword,
                    errorMessage = newPasswordError,
                    onBackClicked = {
                        newPasswordError = null
                        navController.popBackStack()
                    },
                    onChangeAccountClicked = {
                        newPasswordError = null
                        navController.popBackStack(AppRoutes.USERNAME, inclusive = false)
                    },
                    onFinishClicked = { newPassword ->
                        newPasswordError = null
                        isSettingNewPassword = true

                        val identifier = when {
                            currentAccount.loginUsername.isNotBlank() -> currentAccount.loginUsername
                            currentAccount.email.isNotBlank() && currentAccount.email.contains("@") -> currentAccount.email
                            else -> currentAccount.username
                        }

                        coroutineScope.launch {
                            val result = BackendApiClient.setInitialPassword(
                                SetInitialPasswordRequest(
                                    usernameOrEmail = identifier,
                                    initialPassword = initialPasswordEntered,
                                    newPassword = newPassword
                                )
                            ).recoverCatching {
                                val fallbackIdentifier = if (identifier == currentAccount.loginUsername && currentAccount.email.contains("@")) {
                                    currentAccount.email
                                } else {
                                    currentAccount.username
                                }
                                if (fallbackIdentifier != identifier && fallbackIdentifier.isNotBlank()) {
                                    BackendApiClient.setInitialPassword(
                                        SetInitialPasswordRequest(
                                            usernameOrEmail = fallbackIdentifier,
                                            initialPassword = initialPasswordEntered,
                                            newPassword = newPassword
                                        )
                                    ).getOrThrow()
                                } else {
                                    throw it
                                }
                            }

                            result.onSuccess { auth ->
                                isSettingNewPassword = false
                                newPasswordError = null

                                currentAccount = auth.user.toAccountState()

                                // Kurse synchronisieren / laden
                                BackendApiClient.fetchUserCourses().onSuccess { courses ->
                                    de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(courses)
                                }
                                de.kjltowinkler.msapp.data.task.TasksRepository.syncWithServer()
                                de.kjltowinkler.msapp.data.task.TasksRepository.startRealtimeSync()
                                de.kjltowinkler.msapp.data.exam.ExamsRepository.syncWithServer()
                                de.kjltowinkler.msapp.data.exam.ExamsRepository.startRealtimeSync()

                                de.kjltowinkler.msapp.data.schulportal.SchulportalClient.saveCredentials("4322", auth.user.username, newPassword)

                                // Bei 2FA prüfen: Hat der Account es an?
                                // ja = weiter zum Fertig Screen, nein = weiter zum Fragen ob 2FA aktiviert werden soll
                                if (auth.user.isTwoFactorEnabled) {
                                    navController.navigateSingle(AppRoutes.READY, setOf(AppRoutes.NEW_PASSWORD))
                                } else {
                                    navController.navigateSingle(AppRoutes.TWO_FACTOR_AUTH, setOf(AppRoutes.NEW_PASSWORD))
                                }
                            }.onFailure { err ->
                                isSettingNewPassword = false
                                val msg = err.message ?: "Fehler beim Setzen des Passworts."
                                newPasswordError = when {
                                    msg.contains("ConnectException") || msg.contains("UnresolvedAddressException") || msg.contains("Failed to connect") -> {
                                        "Verbindung zum Server fehlgeschlagen. Bitte prüfe deine Internetverbindung."
                                    }
                                    else -> {
                                        msg.removePrefix("java.lang.IllegalStateException: ")
                                           .removePrefix("IllegalStateException: ")
                                    }
                                }
                            }
                        }
                    }
                )
            }
            composable(AppRoutes.TWO_FACTOR_AUTH) {
                de.kjltowinkler.msapp.ui.onboarding.OnboardingTwoFactorAuthScreen(
                    accountName = currentAccount.username,
                    avatarPainter = currentAccountAvatarPainter,
                    onBackClicked = {
                        navController.popBackStackIf(AppRoutes.TWO_FACTOR_AUTH)
                    },
                    onChangeAccountClicked = {
                        navController.popBackStack(AppRoutes.USERNAME, inclusive = false)
                    },
                    onSkipClicked = {
                        // 2FA abgelehnt ("Nein danke") -> weiter zum entsprechenden Ready Screen
                        val targetRoute = if (isOnboardingFlow) AppRoutes.READY else AppRoutes.LOGIN_READY
                        navController.navigateSingle(targetRoute, setOf(AppRoutes.TWO_FACTOR_AUTH))
                    },
                    onNextClicked = {
                        // 2FA einrichten ("Weiter") -> QR-Code / Connect Screen
                        navController.navigateSingle(AppRoutes.TWO_FACTOR_CONNECT, setOf(AppRoutes.TWO_FACTOR_AUTH))
                    }
                )
            }
            composable(AppRoutes.TWO_FACTOR_CONNECT) {
                LaunchedEffect(Unit) {
                    if (twoFactorSetupUri.isNullOrBlank()) {
                        isLoadingTwoFactorSetup = true
                        BackendApiClient.setup2Fa().onSuccess { setup ->
                            twoFactorSetupUri = setup.otpauthUri
                            twoFactorBackupSecret = setup.secret
                            isLoadingTwoFactorSetup = false
                        }.onFailure {
                            isLoadingTwoFactorSetup = false
                        }
                    }
                }

                de.kjltowinkler.msapp.ui.onboarding.OnboardingTwoFactorConnectScreen(
                    accountName = currentAccount.username,
                    avatarPainter = currentAccountAvatarPainter,
                    totpUri = twoFactorSetupUri ?: "",
                    backupCode = twoFactorBackupSecret ?: "",
                    isLoading = isLoadingTwoFactorSetup || twoFactorSetupUri.isNullOrBlank(),
                    showAccountBadge = !isSettingUpTwoFactorFromSettings,
                    onBackClicked = {
                        isSettingUpTwoFactorFromSettings = false
                        navController.popBackStack()
                    },
                    onChangeAccountClicked = {
                        isSettingUpTwoFactorFromSettings = false
                        navController.popBackStack(AppRoutes.USERNAME, inclusive = false)
                    },
                    onNextClicked = {
                        isLoginTwoFactorVerification = false
                        twoFactorConfirmError = null
                        navController.navigateSingle(AppRoutes.TWO_FACTOR_CONFIRM, setOf(AppRoutes.TWO_FACTOR_CONNECT))
                    }
                )
            }
            composable(AppRoutes.TWO_FACTOR_CONFIRM) {
                de.kjltowinkler.msapp.ui.onboarding.OnboardingTwoFactorConfirmScreen(
                    accountName = currentAccount.username,
                    avatarPainter = currentAccountAvatarPainter,
                    isLoading = isConfirmingTwoFactor,
                    errorMessage = twoFactorConfirmError,
                    showAccountBadge = !isSettingUpTwoFactorFromSettings,
                    onBackClicked = {
                        twoFactorConfirmError = null
                        navController.popBackStack()
                    },
                    onChangeAccountClicked = {
                        isSettingUpTwoFactorFromSettings = false
                        twoFactorConfirmError = null
                        navController.popBackStack(AppRoutes.USERNAME, inclusive = false)
                    },
                    onFinishClicked = { rawCode ->
                        val cleanCode = rawCode.filter { it.isDigit() }
                        twoFactorConfirmError = null
                        isConfirmingTwoFactor = true

                        if (isLoginTwoFactorVerification) {
                            val tempToken = twoFactorTempToken ?: ""
                            coroutineScope.launch {
                                BackendApiClient.verify2FaLogin(tempToken, cleanCode)
                                    .onSuccess { auth ->
                                        isConfirmingTwoFactor = false
                                        currentAccount = auth.user.toAccountState()

                                        BackendApiClient.fetchUserCourses().onSuccess { courses ->
                                            de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(courses)
                                        }
                                        de.kjltowinkler.msapp.data.task.TasksRepository.syncWithServer()
                                        de.kjltowinkler.msapp.data.task.TasksRepository.startRealtimeSync()
                                        de.kjltowinkler.msapp.data.exam.ExamsRepository.syncWithServer()
                                        de.kjltowinkler.msapp.data.exam.ExamsRepository.startRealtimeSync()

                                        if (lastEnteredPassword.isNotBlank()) {
                                            de.kjltowinkler.msapp.data.schulportal.SchulportalClient.saveCredentials("4322", auth.user.username, lastEnteredPassword)
                                        }

                                        navController.navigateSingle(AppRoutes.LOGIN_READY, setOf(AppRoutes.TWO_FACTOR_CONFIRM))
                                    }
                                    .onFailure { err ->
                                        isConfirmingTwoFactor = false
                                        val msg = err.message ?: ""
                                        twoFactorConfirmError = when {
                                            msg.contains("401") || msg.contains("falsch", ignoreCase = true) || msg.contains("ungültig", ignoreCase = true) -> {
                                                "Der Bestätigungscode ist falsch oder abgelaufen."
                                            }
                                            msg.contains("abgelaufen", ignoreCase = true) -> {
                                                "Die Anmeldesitzung ist abgelaufen. Bitte melde dich erneut an."
                                            }
                                            else -> {
                                                "Bestätigung fehlgeschlagen. Bitte prüfe deinen Code."
                                            }
                                        }
                                    }
                            }
                        } else {
                            coroutineScope.launch {
                                BackendApiClient.confirm2Fa(cleanCode)
                                    .onSuccess {
                                        isConfirmingTwoFactor = false
                                        currentAccount = currentAccount.copy(isTwoFactorEnabled = true)
                                        if (isSettingUpTwoFactorFromSettings) {
                                            isSettingUpTwoFactorFromSettings = false
                                            navController.popBackStack(AppRoutes.SETTINGS, inclusive = false)
                                        } else {
                                            val targetRoute = if (isOnboardingFlow) AppRoutes.READY else AppRoutes.LOGIN_READY
                                            navController.navigateSingle(targetRoute, setOf(AppRoutes.TWO_FACTOR_CONFIRM))
                                        }
                                    }
                                    .onFailure { err ->
                                        isConfirmingTwoFactor = false
                                        val msg = err.message ?: ""
                                        twoFactorConfirmError = when {
                                            msg.contains("401") || msg.contains("falsch", ignoreCase = true) || msg.contains("ungültig", ignoreCase = true) -> {
                                                "Der Bestätigungscode ist falsch. Bitte gib den aktuellen 6-stelligen Code ein."
                                            }
                                            else -> {
                                                "Bestätigung fehlgeschlagen. Bitte prüfe deinen Code."
                                            }
                                        }
                                    }
                            }
                        }
                    }
                )
            }
            composable(AppRoutes.READY) {
                de.kjltowinkler.msapp.ui.onboarding.OnboardingReadyScreen(
                    accountName = currentAccount.username,
                    gradeAndSchoolType = "Klasse ${currentAccount.className} • ${currentAccount.schoolType}",
                    schoolName = "Merianschule-Seligenstadt",
                    onFinishClicked = {
                        navController.navigateSingle(AppRoutes.HOME, setOf(AppRoutes.READY)) {
                            popUpTo(initialRoute) { inclusive = true }
                        }
                    }
                )
            }

            // --- PFAD B: REGULÄRER LOGIN (Bestehender Account mit eigenem Passwort) ---
            composable(AppRoutes.LOGIN_PASSWORD) {
                de.kjltowinkler.msapp.ui.login.LoginPasswordScreen(
                    accountName = currentAccount.username,
                    avatarPainter = currentAccountAvatarPainter,
                    isLoading = isLoggingIn,
                    errorMessage = loginError,
                    onBackClicked = {
                        loginError = null
                        navController.popBackStackIf(AppRoutes.LOGIN_PASSWORD)
                    },
                    onChangeAccountClicked = {
                        loginError = null
                        navController.popBackStack(AppRoutes.USERNAME, inclusive = false)
                    },
                    onNextClicked = { password ->
                        if (isLoggingIn) return@LoginPasswordScreen
                        loginError = null
                        isLoggingIn = true

                        val identifier = when {
                            currentAccount.loginUsername.isNotBlank() -> currentAccount.loginUsername
                            currentAccount.email.isNotBlank() && currentAccount.email.contains("@") -> currentAccount.email
                            else -> currentAccount.username
                        }

                        coroutineScope.launch {
                            val result = BackendApiClient.login(LoginRequest(usernameOrEmail = identifier, password = password))
                                .recoverCatching {
                                    val fallbackIdentifier = if (identifier == currentAccount.loginUsername && currentAccount.email.contains("@")) {
                                        currentAccount.email
                                    } else {
                                        currentAccount.username
                                    }
                                    if (fallbackIdentifier != identifier && fallbackIdentifier.isNotBlank()) {
                                        BackendApiClient.login(LoginRequest(usernameOrEmail = fallbackIdentifier, password = password)).getOrThrow()
                                    } else {
                                        throw it
                                    }
                                }

                            result.onSuccess { auth ->
                                isLoggingIn = false
                                loginError = null
                                lastEnteredPassword = password

                                currentAccount = auth.user.toAccountState()

                                if (auth.requiresTwoFactor && !auth.tempToken.isNullOrBlank()) {
                                    twoFactorTempToken = auth.tempToken
                                    isLoginTwoFactorVerification = true
                                    twoFactorConfirmError = null
                                    navController.navigateSingle(AppRoutes.TWO_FACTOR_CONFIRM, setOf(AppRoutes.LOGIN_PASSWORD))
                                } else {
                                    // Kurse synchronisieren / laden
                                    BackendApiClient.fetchUserCourses().onSuccess { courses ->
                                        de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(courses)
                                    }
                                    de.kjltowinkler.msapp.data.task.TasksRepository.syncWithServer()
                                    de.kjltowinkler.msapp.data.task.TasksRepository.startRealtimeSync()
                                    de.kjltowinkler.msapp.data.exam.ExamsRepository.syncWithServer()
                                    de.kjltowinkler.msapp.data.exam.ExamsRepository.startRealtimeSync()

                                    de.kjltowinkler.msapp.data.schulportal.SchulportalClient.saveCredentials("4322", auth.user.username, password)

                                    // Wenn der Nutzer noch kein eigenes Passwort hat -> zwingend zur Passwort-Erstellung weiterleiten!
                                    if (!auth.user.hasCustomPassword) {
                                        initialPasswordEntered = password
                                        isOnboardingFlow = true
                                        navController.navigateSingle(AppRoutes.NEW_PASSWORD, setOf(AppRoutes.LOGIN_PASSWORD))
                                    } else if (auth.user.isTwoFactorEnabled) {
                                        navController.navigateSingle(AppRoutes.LOGIN_READY, setOf(AppRoutes.LOGIN_PASSWORD))
                                    } else {
                                        navController.navigateSingle(AppRoutes.TWO_FACTOR_AUTH, setOf(AppRoutes.LOGIN_PASSWORD))
                                    }
                                }
                            }.onFailure { err ->
                                isLoggingIn = false
                                val msg = err.message ?: "Anmeldung fehlgeschlagen."
                                loginError = when {
                                    msg.contains("ConnectException") || msg.contains("UnresolvedAddressException") || msg.contains("Failed to connect") -> {
                                        "Verbindung zum Server fehlgeschlagen. Bitte prüfe deine Internetverbindung."
                                    }
                                    msg.contains("401") || msg.contains("falsch", ignoreCase = true) || msg.contains("ungültig", ignoreCase = true) -> {
                                        "Benutzername oder Passwort ist falsch."
                                    }
                                    else -> {
                                        msg.removePrefix("java.lang.IllegalStateException: ")
                                           .removePrefix("IllegalStateException: ")
                                    }
                                }
                            }
                        }
                    }
                )
            }
            composable(AppRoutes.LOGIN_READY) {
                de.kjltowinkler.msapp.ui.login.LoginReadyScreen(
                    accountName = currentAccount.username,
                    gradeAndSchoolType = "Klasse ${currentAccount.className} • ${currentAccount.schoolType}",
                    schoolName = "Merianschule-Seligenstadt",
                    onNextClicked = {
                        navController.navigateSingle(AppRoutes.HOME, setOf(AppRoutes.LOGIN_READY)) {
                            popUpTo(initialRoute) { inclusive = true }
                        }
                    }
                )
            }

            composable(AppRoutes.COURSE_SETUP) {
                de.kjltowinkler.msapp.ui.onboarding.OnboardingCourseSetupScreen(
                    userClassName = currentAccount.className,
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    onCompleted = {
                        navController.navigateSingle(AppRoutes.HOME, setOf(AppRoutes.COURSE_SETUP)) {
                            popUpTo(initialRoute) { inclusive = true }
                        }
                    }
                )
            }

            val handleLogout: () -> Unit = {
                de.kjltowinkler.msapp.data.notifications.NotificationRepository.clearAndReset()
                BackendApiClient.logout()
                twoFactorTempToken = null
                twoFactorSetupUri = null
                twoFactorBackupSecret = null
                twoFactorConfirmError = null
                isLoginTwoFactorVerification = false
                lastEnteredPassword = ""
                de.kjltowinkler.msapp.data.task.TasksRepository.clearAndReset()
                de.kjltowinkler.msapp.data.exam.ExamsRepository.clearAndReset()
                de.kjltowinkler.msapp.data.schulportal.SchulportalClient.clearCredentials()
                de.kjltowinkler.msapp.data.courses.CourseRepository.setCourses(emptyList())
                val defaultRoute = if (isDesktop) AppRoutes.USERNAME else AppRoutes.WELCOME
                navController.navigate(defaultRoute) {
                    popUpTo(0) { inclusive = true }
                }
            }

            // --- HAUPTSEITE / DASHBOARD ---
            composable(AppRoutes.HOME) {
                de.kjltowinkler.msapp.ui.home.HomeScreen(
                    accountName = currentAccount.username,
                    accountEmail = currentAccount.email,
                    className = currentAccount.className,
                    schoolType = currentAccount.schoolType,
                    classTeacher = currentAccount.classTeacher,
                    studentId = currentAccount.studentId,
                    avatarType = currentAccount.avatarType,
                    avatarColorHex = currentAccount.avatarColorHex,
                    avatarUrl = currentAccount.avatarUrl,
                    onAvatarChanged = { type, colorHex ->
                        currentAccount = currentAccount.copy(
                            avatarType = type,
                            avatarColorHex = colorHex
                        )
                        coroutineScope.launch {
                            BackendApiClient.updateProfile(
                                de.kjltowinkler.msapp.data.auth.UpdateProfileRequest(
                                    avatarType = type,
                                    avatarColorHex = colorHex
                                )
                            )
                        }
                    },
                    onAvatarUrlChanged = { type, colorHex, newUrl ->
                        currentAccount = currentAccount.copy(
                            avatarType = type,
                            avatarColorHex = colorHex,
                            avatarUrl = newUrl
                        )
                        coroutineScope.launch {
                            BackendApiClient.updateProfile(
                                de.kjltowinkler.msapp.data.auth.UpdateProfileRequest(
                                    avatarType = type,
                                    avatarColorHex = colorHex,
                                    avatarUrl = newUrl
                                )
                            )
                        }
                    },
                    onSettingsClicked = {
                        navController.navigate(AppRoutes.SETTINGS)
                    },
                    isAdmin = currentAccount.isAdmin ||
                        BackendApiClient.currentUser?.role?.contains("ADMIN", ignoreCase = true) == true ||
                        currentAccount.loginUsername.equals("admin", ignoreCase = true) ||
                        currentAccount.username.equals("Administrator", ignoreCase = true) ||
                        currentAccount.username.equals("admin", ignoreCase = true) ||
                        currentAccount.email.startsWith("admin@", ignoreCase = true),
                    onNotificationsClicked = {
                        navController.navigate(AppRoutes.NOTIFICATIONS)
                    },
                    onLogoutClicked = handleLogout,
                    useMaterialYou = isDynamicColor
                )
            }

            // --- EINSTELLUNGEN ---
            composable(AppRoutes.SETTINGS) {
                de.kjltowinkler.msapp.ui.settings.SettingsScreen(
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    studentId = currentAccount.studentId,
                    accountName = currentAccount.username,
                    useMaterialYou = isDynamicColor,
                    onMaterialYouChanged = { de.kjltowinkler.msapp.data.settings.SettingsRepository.updateDynamicColor(it) },
                    initialDarkTheme = isDarkTheme,
                    onDarkThemeChanged = { de.kjltowinkler.msapp.data.settings.SettingsRepository.updateDarkTheme(it) },
                    predictiveBackEnabled = isPredictiveBackEnabled,
                    onPredictiveBackChanged = { de.kjltowinkler.msapp.data.settings.SettingsRepository.updatePredictiveBack(it) },
                    onSchoolWayClicked = {
                        navController.navigate(AppRoutes.SETTINGS_SCHOOL_WAY)
                    },
                    onCoursesClicked = {
                        navController.navigate(AppRoutes.SETTINGS_COURSES)
                    },
                    onPairSmartwatchClicked = {
                        navController.navigate(AppRoutes.SETTINGS_WEAR_DEVICES)
                    },
                    isTwoFactorEnabled = currentAccount.isTwoFactorEnabled,
                    onNavigateTo2FaSetup = {
                        isSettingUpTwoFactorFromSettings = true
                        twoFactorSetupUri = null
                        navController.navigate(AppRoutes.TWO_FACTOR_CONNECT)
                    },
                    onDisable2Fa = {
                        coroutineScope.launch {
                            BackendApiClient.disable2Fa().onSuccess {
                                currentAccount = currentAccount.copy(isTwoFactorEnabled = false)
                            }
                        }
                    },
                    onLogoutClicked = handleLogout
                )
            }

            // --- EINSTELLUNGEN: MEIN SCHULWEG ---
            composable(AppRoutes.SETTINGS_SCHOOL_WAY) {
                de.kjltowinkler.msapp.ui.settings.SchoolWayScreen(
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    useMaterialYou = isDynamicColor
                )
            }

            // --- EINSTELLUNGEN: MEINE KURSE ---
            composable(AppRoutes.SETTINGS_COURSES) {
                de.kjltowinkler.msapp.ui.settings.CoursesSettingsScreen(
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    useMaterialYou = isDynamicColor
                )
            }

            // --- EINSTELLUNGEN: SMARTWATCHES VERWALTEN ---
            composable(AppRoutes.SETTINGS_WEAR_DEVICES) {
                de.kjltowinkler.msapp.ui.wear.WearDevicesScreen(
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    onPairNewWatchClicked = {
                        navController.navigate(AppRoutes.PAIR_SMARTWATCH_PROCEED)
                    }
                )
            }

            // --- SMARTWATCH PAIRING ---
            composable(AppRoutes.PAIR_SMARTWATCH_PROCEED) {
                de.kjltowinkler.msapp.ui.wear.PairSmartwatchProceedScreen(
                    onProceedClicked = {
                        navController.navigate(AppRoutes.PAIR_SMARTWATCH_PAIRING)
                    },
                    onBackClicked = {
                        navController.popBackStack()
                    }
                )
            }

            composable(AppRoutes.PAIR_SMARTWATCH_PAIRING) {
                de.kjltowinkler.msapp.ui.wear.PairSmartwatchPairingScreen(
                    onFinished = {
                        navController.popBackStack(AppRoutes.PAIR_SMARTWATCH_PROCEED, inclusive = true)
                    },
                    onBackClicked = {
                        navController.popBackStack()
                    }
                )
            }

            // --- BENACHRICHTIGUNGEN ---
            composable(AppRoutes.NOTIFICATIONS) {
                de.kjltowinkler.msapp.ui.notifications.NotificationsScreen(
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    useMaterialYou = isDynamicColor
                )
            }

            // --- NEUIGKEITEN & DAS IST NEU ---
            composable(AppRoutes.NEWS) {
                de.kjltowinkler.msapp.ui.news.NeuigkeitenScreen(
                    onBackClicked = {
                        navController.popBackStack()
                    },
                    useMaterialYou = isDynamicColor
                )
            }
        }

        val activeInvitation = de.kjltowinkler.msapp.data.task.TasksRepository.activeInvitationDialog
        if (activeInvitation != null) {
            de.kjltowinkler.msapp.ui.tasks.SharedListInvitationDialog(
                invitation = activeInvitation,
                onDismissRequest = {
                    de.kjltowinkler.msapp.data.task.TasksRepository.activeInvitationDialog = null
                },
                onAccepted = { targetListId ->
                    de.kjltowinkler.msapp.data.task.TasksRepository.activeInvitationDialog = null
                    try {
                        if (navController.currentDestination?.route != AppRoutes.HOME) {
                            navController.popBackStack(AppRoutes.HOME, inclusive = false)
                        }
                    } catch (_: Throwable) {}
                    de.kjltowinkler.msapp.util.NavigationEvents.emit("tasks")
                }
            )
        }

        if (pendingShareTokenToAccept != null) {
            de.kjltowinkler.msapp.ui.tasks.AcceptSharedListDialog(
                token = pendingShareTokenToAccept!!,
                onDismissRequest = {
                    pendingShareTokenToAccept = null
                },
                onListAccepted = { targetListId ->
                    pendingShareTokenToAccept = null
                    try {
                        if (navController.currentDestination?.route != AppRoutes.HOME) {
                            navController.popBackStack(AppRoutes.HOME, inclusive = false)
                        }
                    } catch (_: Throwable) {}
                    de.kjltowinkler.msapp.util.NavigationEvents.emit("tasks")
                }
            )
        }
    }
}
}
}

private fun androidx.navigation.NavHostController.navigateSingle(
    route: String,
    expectedFromRoutes: Set<String>? = null,
    builder: androidx.navigation.NavOptionsBuilder.() -> Unit = {}
) {
    val current = currentDestination?.route
    if (current == route) return
    if (expectedFromRoutes != null && current !in expectedFromRoutes) return
    navigate(route) {
        launchSingleTop = true
        builder()
    }
}

private fun androidx.navigation.NavHostController.popBackStackIf(expectedRoute: String) {
    if (currentDestination?.route == expectedRoute) {
        popBackStack()
    }
}