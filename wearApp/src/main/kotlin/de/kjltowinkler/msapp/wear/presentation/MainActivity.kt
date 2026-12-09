package de.kjltowinkler.msapp.wear.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.wear.tiles.TileService
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.courses.CourseRepository
import de.kjltowinkler.msapp.data.schulportal.SchulportalClient
import de.kjltowinkler.msapp.data.settings.SettingsRepository
import de.kjltowinkler.msapp.data.task.TasksRepository
import de.kjltowinkler.msapp.data.wear.PlatformWearPairing
import de.kjltowinkler.msapp.wear.presentation.screens.FailureConfirmationScreen
import de.kjltowinkler.msapp.wear.presentation.screens.OnboardingPairingScreen
import de.kjltowinkler.msapp.wear.presentation.screens.OnboardingPromptScreen
import de.kjltowinkler.msapp.wear.presentation.screens.OpenOnPhoneScreen
import de.kjltowinkler.msapp.wear.presentation.screens.SuccessConfirmationScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearAccountsScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearCreateExamScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearCreateTaskScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearExamsScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearHomeScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearSettingsScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearSubstitutionScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearTasksScreen
import de.kjltowinkler.msapp.wear.presentation.screens.WearTimetableScreen
import de.kjltowinkler.msapp.wear.presentation.theme.WearAppTheme
import de.kjltowinkler.msapp.wear.sync.WearSyncCoordinator
import de.kjltowinkler.msapp.wear.tiles.TasksTileService
import de.kjltowinkler.msapp.wear.tiles.requestAllTileUpdates
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class WearAppState {
    PROMPT,          // Screen 1: onboarding#1.png
    CHECK_PHONE,     // Screen 2: onboarding#2.png
    PAIRING_WAIT,    // Screen 3: onboarding#3.png
    SUCCESS,         // Screen 4: onboarding#erfolgreich.png
    FAILURE,         // Screen 5: onboarding#fehlgeschlagen.png
    HOME             // HomeScreen
}

class MainActivity : ComponentActivity() {
    private var currentScreenState = mutableStateOf(WearAppState.PROMPT)
    private var pendingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        de.kjltowinkler.msapp.util.AppContextProvider.init(this)
        BackendApiClient.loadSavedSession()
        PlatformWearPairing.startListening()
        if (BackendApiClient.isLoggedIn) {
            currentScreenState.value = WearAppState.HOME
            WearSyncCoordinator.startRealtimeSync(applicationContext)
            lifecycleScope.launch {
                WearSyncCoordinator.syncAll(applicationContext, forceRefresh = true)
            }
        } else {
            currentScreenState.value = WearAppState.PROMPT
        }
        updateScreenFromIntent(intent)
        setContent {
            WearAppTheme(useDynamicColors = SettingsRepository.settings.isDynamicColor) {
                WearApp(
                    appState = currentScreenState.value,
                    onStateChange = { currentScreenState.value = it },
                    pendingRoute = pendingRoute.value,
                    onRouteConsumed = { pendingRoute.value = null }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (BackendApiClient.isLoggedIn) {
            lifecycleScope.launch {
                WearSyncCoordinator.syncIfStale(applicationContext)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        updateScreenFromIntent(intent)
    }

    private fun updateScreenFromIntent(intent: android.content.Intent?) {
        val route = intent?.getStringExtra("route")
        if (!route.isNullOrBlank()) {
            currentScreenState.value = if (BackendApiClient.isLoggedIn) {
                WearAppState.HOME
            } else {
                WearAppState.PROMPT
            }
            pendingRoute.value = route
        }
        val screenName = intent?.getStringExtra("screen") ?: return
        try {
            val target = WearAppState.valueOf(screenName)
            currentScreenState.value = if (target == WearAppState.HOME && !BackendApiClient.isLoggedIn) {
                WearAppState.PROMPT
            } else {
                target
            }
        } catch (_: Exception) {}
    }
}

@Composable
fun WearApp(
    appState: WearAppState,
    onStateChange: (WearAppState) -> Unit,
    pendingRoute: String? = null,
    onRouteConsumed: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    // Aufgaben-Tile bei jeder lokalen oder WebSocket-Änderung automatisch aktualisieren
    LaunchedEffect(Unit) {
        TasksRepository.tasksChangedEvents.collect {
            TileService.getUpdater(context).requestUpdate(TasksTileService::class.java)
        }
    }

    // Eingehende Session vom Smartphone empfangen und automatisch speichern
    LaunchedEffect(Unit) {
        PlatformWearPairing.incomingPairSession.collect { payload ->
            BackendApiClient.saveSession(payload.token, payload.user)
            WearSyncCoordinator.startRealtimeSync(context)
            launch { WearSyncCoordinator.syncAll(context, forceRefresh = true) }
            PlatformWearPairing.sendPairAckToPhone()
            onStateChange(WearAppState.SUCCESS)
        }
    }

    // Timeout für Warten auf Smartphone-Kopplung & Auto-Weiterleitung bei Erfolg
    LaunchedEffect(appState) {
        when (appState) {
            WearAppState.CHECK_PHONE -> {
                delay(1500)
                onStateChange(WearAppState.PAIRING_WAIT)
            }
            WearAppState.PAIRING_WAIT -> {
                delay(45_000)
                onStateChange(WearAppState.FAILURE)
            }
            WearAppState.SUCCESS -> {
                delay(2000)
                onStateChange(WearAppState.HOME)
            }
            WearAppState.HOME -> {
                if (!BackendApiClient.isLoggedIn) {
                    onStateChange(WearAppState.PROMPT)
                }
            }
            else -> Unit
        }
    }

    AppScaffold(
        modifier = Modifier.fillMaxSize(),
        timeText = {
            // TimeText auf dem Homescreen anzeigen
            if (appState == WearAppState.HOME) {
                TimeText()
            }
        }
    ) {
        val contentModifier = if (appState == WearAppState.SUCCESS || appState == WearAppState.FAILURE) {
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    onStateChange(
                        when (appState) {
                            WearAppState.SUCCESS -> WearAppState.HOME
                            WearAppState.FAILURE -> WearAppState.PROMPT
                            else -> appState
                        }
                    )
                }
        } else {
            Modifier.fillMaxSize()
        }

        Box(modifier = contentModifier) {
            when (appState) {
                WearAppState.PROMPT -> {
                    OnboardingPromptScreen(
                        onConfirm = {
                            onStateChange(WearAppState.CHECK_PHONE)
                            coroutineScope.launch {
                                val res = PlatformWearPairing.requestPairingFromPhone()
                                if (res.isFailure) {
                                    onStateChange(WearAppState.FAILURE)
                                }
                            }
                        }
                    )
                }

                WearAppState.CHECK_PHONE -> {
                    OpenOnPhoneScreen()
                }

                WearAppState.PAIRING_WAIT -> {
                    OnboardingPairingScreen()
                }

                WearAppState.SUCCESS -> {
                    SuccessConfirmationScreen()
                }

                WearAppState.FAILURE -> {
                    FailureConfirmationScreen()
                }

                WearAppState.HOME -> {
                    val navController = rememberSwipeDismissableNavController()
                    LaunchedEffect(pendingRoute) {
                        if (!pendingRoute.isNullOrBlank()) {
                            navController.navigate(pendingRoute) {
                                popUpTo("home") { inclusive = false }
                                launchSingleTop = true
                            }
                            onRouteConsumed()
                        }
                    }
                    SwipeDismissableNavHost(
                        navController = navController,
                        startDestination = "home"
                    ) {
                        composable("home") {
                            WearHomeScreen(
                                onAccountClick = {
                                    navController.navigate("accounts")
                                },
                                onTimetableClick = {
                                    navController.navigate("timetable")
                                },
                                onSubstitutionClick = {
                                    navController.navigate("substitution")
                                },
                                onTasksClick = {
                                    navController.navigate("tasks")
                                },
                                onExamsClick = {
                                    navController.navigate("exams")
                                },
                                onSettingsClick = {
                                    navController.navigate("settings")
                                }
                            )
                        }
                        composable("accounts") {
                            WearAccountsScreen(
                                onActiveAccountClick = {
                                    navController.popBackStack()
                                },
                                onAddAccountClick = {
                                    onStateChange(WearAppState.PROMPT)
                                },
                                onLogoutClick = {
                                    performWearLogout(context)
                                    onStateChange(WearAppState.PROMPT)
                                }
                            )
                        }
                        composable("timetable") {
                            WearTimetableScreen()
                        }
                        composable("substitution") {
                            WearSubstitutionScreen()
                        }
                        composable("settings") {
                            WearSettingsScreen(
                                onPairPhoneClick = {
                                    onStateChange(WearAppState.PROMPT)
                                },
                                onLogoutClick = {
                                    performWearLogout(context)
                                    onStateChange(WearAppState.PROMPT)
                                }
                            )
                        }
                        composable("tasks") {
                            WearTasksScreen(
                                onCreateTaskClick = { listId ->
                                    navController.navigate("create_task/$listId")
                                },
                                onEditTaskClick = { taskId ->
                                    navController.navigate("edit_task/$taskId")
                                },
                                onLoginRequiredClick = {
                                    onStateChange(WearAppState.PROMPT)
                                }
                            )
                        }
                        composable("exams") {
                            WearExamsScreen(
                                onCreateExamClick = {
                                    navController.navigate("create_exam")
                                },
                                onEditExamClick = { examId ->
                                    navController.navigate("edit_exam/$examId")
                                }
                            )
                        }
                        composable("create_exam") {
                            WearCreateExamScreen(
                                examId = null,
                                onDone = { navController.popBackStack() }
                            )
                        }
                        composable("edit_exam/{examId}") { backStackEntry ->
                            val examId = backStackEntry.arguments?.getString("examId")
                            WearCreateExamScreen(
                                examId = examId,
                                onDone = { navController.popBackStack() }
                            )
                        }
                        composable("create_task/{listId}") { backStackEntry ->
                            val listId = backStackEntry.arguments?.getString("listId") ?: "my_tasks"
                            WearCreateTaskScreen(
                                initialListId = listId,
                                onTaskCreated = {
                                    navController.popBackStack()
                                }
                            )
                        }
                        composable("edit_task/{taskId}") { backStackEntry ->
                            val taskId = backStackEntry.arguments?.getString("taskId")
                            WearCreateTaskScreen(
                                editTaskId = taskId,
                                onTaskCreated = {
                                    navController.popBackStack()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun performWearLogout(context: android.content.Context) {
    BackendApiClient.logout()
    TasksRepository.clearAndReset()
    SchulportalClient.clearCredentials()
    CourseRepository.setCourses(emptyList())
    requestAllTileUpdates(context)
}
