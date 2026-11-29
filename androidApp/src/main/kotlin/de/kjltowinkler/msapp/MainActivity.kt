package de.kjltowinkler.msapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var pendingLocationCallback: ((Boolean) -> Unit)? = null
    private val locationPermissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[android.Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[android.Manifest.permission.ACCESS_COARSE_LOCATION] == true
        pendingLocationCallback?.invoke(granted)
        pendingLocationCallback = null
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        val config = android.content.res.Configuration(newBase.resources.configuration)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            config.fontWeightAdjustment = 0
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun applyOverrideConfiguration(overrideConfiguration: android.content.res.Configuration?) {
        if (overrideConfiguration != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            overrideConfiguration.fontWeightAdjustment = 0
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 12+ (API 31+): System-Splashscreen sofort entfernen, sobald Compose zeichnet
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }

        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        de.kjltowinkler.msapp.util.AppContextProvider.init(this)
        de.kjltowinkler.msapp.util.PlatformLocationProvider.permissionRequester = { callback ->
            pendingLocationCallback = callback
            locationPermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
        de.kjltowinkler.msapp.data.wear.PlatformWearPairing.startListening()
        de.kjltowinkler.msapp.worker.SubstitutionWorkScheduler.schedulePeriodicSync(this)

        handleNavigationIntent(intent)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                androidx.core.app.ActivityCompat.requestPermissions(
                    this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }

        setContent {
            App()
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) {
            if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    de.kjltowinkler.msapp.data.update.AppUpdateManager.checkAndNotifyUpdate()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            de.kjltowinkler.msapp.data.update.AppUpdateManager.checkForUpdates()
            de.kjltowinkler.msapp.data.timetable.TimetableSyncManager.checkForUpdates(forceRefresh = true, notifyIfChanged = true)
        }
    }

    private fun handleNavigationIntent(intent: android.content.Intent?) {
        val nav = intent?.getStringExtra("navigate_to")
        val highlightId = intent?.getStringExtra("highlight_id")
        if (nav != null) {
            de.kjltowinkler.msapp.data.storage.PlatformStorage.setString("pending_navigate_to", nav)
            if (!highlightId.isNullOrBlank()) {
                de.kjltowinkler.msapp.data.storage.PlatformStorage.setString("pending_highlight_id", highlightId)
            }
            de.kjltowinkler.msapp.util.NavigationEvents.emit(nav, highlightId)
        }

        val shareTokenExtra = intent?.getStringExtra("share_token")
        if (!shareTokenExtra.isNullOrBlank()) {
            val token = de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken(shareTokenExtra)
            if (!token.isNullOrBlank()) {
                de.kjltowinkler.msapp.data.storage.PlatformStorage.setString("pending_share_token", token)
                de.kjltowinkler.msapp.util.NavigationEvents.emitShareToken(token)
            }
        }

        val dataUri = intent?.data
        if (dataUri != null) {
            val token = de.kjltowinkler.msapp.util.NavigationEvents.parseShareToken(dataUri.toString())
            if (!token.isNullOrBlank()) {
                de.kjltowinkler.msapp.data.storage.PlatformStorage.setString("pending_share_token", token)
                de.kjltowinkler.msapp.util.NavigationEvents.emitShareToken(token)
            }
        }
    }
}

@Preview(showSystemUi = true)
@Composable
fun AppAndroidPreview() {
    App()
}