package app.motioncues

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import app.motioncues.engine.GpsTracker
import app.motioncues.engine.MotionControl
import app.motioncues.engine.Player
import app.motioncues.engine.Recorder
import app.motioncues.engine.TripManager
import app.motioncues.engine.VehicleDetector
import app.motioncues.settings.Need
import app.motioncues.settings.Permissions
import app.motioncues.settings.SettingsRepository
import app.motioncues.ui.DebugScreen
import app.motioncues.ui.HomeScreen
import app.motioncues.ui.AboutScreen
import app.motioncues.ui.HelpersScreen
import app.motioncues.ui.LabScreen
import app.motioncues.ui.OnboardingScreen
import app.motioncues.ui.LOCATION_PERMISSIONS
import app.motioncues.ui.PermissionsScreen
import app.motioncues.ui.RecordingsScreen
import app.motioncues.ui.theme.MotionCuesTheme

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            MotionCuesTheme {
                McApp(resumeTick)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        app.motioncues.engine.LabEngine.syncSettings(this)
        // Back from the system settings with the permission granted: start the detection now.
        if (VehicleDetector.status.value == VehicleDetector.Status.NO_PERMISSION && VehicleDetector.hasPermission(this)) {
            VehicleDetector.refresh(this)
        }
    }

}

/** Only the app's tile and notification PendingIntent may request a start. */
class StartCuesActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val auto = intent.getBooleanExtra(EXTRA_START_AUTO, false)
        val settings = SettingsRepository.dots.value
        if (savedInstanceState == null && settings.onboarded && MotionControl.canDrawOverlays(this) &&
            (!auto || settings.autoStart && VehicleDetector.hasPermission(this) && !VehicleDetector.suppressed.value)
        ) {
            MotionControl.start(this, source = if (auto) "уведомление" else "плитка", auto = auto)
        }
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        const val EXTRA_START_AUTO = "app.motioncues.START_AUTO"
    }
}

private enum class Screen { HOME, HELPERS, LAB, ABOUT, PERMISSIONS, DEBUG, RECORDINGS }

@Composable
private fun McApp(resumeTick: Int) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }

    val running by MotionControl.running.collectAsState()
    val settings by SettingsRepository.dots.collectAsState()
    val manual by SettingsRepository.manual.collectAsState()
    val overlayGranted = remember(resumeTick) { MotionControl.canDrawOverlays(context) }
    val missing = remember(resumeTick, manual, settings.autoStart, settings.lab) { Permissions.missingCount(context) }
    val recorder by Recorder.state.collectAsState()
    val player by Player.state.collectAsState()
    val trip by TripManager.state.collectAsState()
    val autoStatus by VehicleDetector.status.collectAsState()
    val autoSuppressed by VehicleDetector.suppressed.collectAsState()

    var activityDenied by rememberSaveable { mutableStateOf(false) }
    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        activityDenied = !granted
        VehicleDetector.refresh(context)
    }
    val setAutoStart: (Boolean) -> Unit = { on ->
        SettingsRepository.update { it.copy(autoStart = on) }
        if (on && !VehicleDetector.hasPermission(context)) {
            activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        VehicleDetector.refresh(context)
    }

    // Debug only: GPS is asked for once, right before the first recording; the trip records without it if refused.
    var afterLocation by remember { mutableStateOf<(() -> Unit)?>(null) }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = afterLocation
        afterLocation = null
        next?.invoke()
    }
    fun withLocationAsked(action: () -> Unit) {
        val prefs = context.getSharedPreferences("motioncues", Context.MODE_PRIVATE)
        if (GpsTracker.hasPermission(context) || prefs.getBoolean("asked_location", false)) {
            action()
        } else {
            prefs.edit().putBoolean("asked_location", true).apply()
            afterLocation = action
            locationLauncher.launch(LOCATION_PERMISSIONS)
        }
    }
    val startRecording: () -> Unit = {
        if (!overlayGranted) screen = Screen.PERMISSIONS else withLocationAsked { Recorder.requestStart(context) }
    }

    if (!settings.onboarded) {
        OnboardingScreen(resumeTick = resumeTick, onDone = { screen = Screen.HOME })
        return
    }

    when (screen) {
        Screen.HOME -> HomeScreen(
            running = running,
            overlayGranted = overlayGranted,
            missingPermissions = missing,
            settings = settings,
            trip = trip,
            autoStatus = autoStatus,
            autoSuppressed = autoSuppressed,
            onUpdate = { f ->
                val oldStyle = settings.style
                SettingsRepository.update(f)
                if (SettingsRepository.dots.value.style != oldStyle) app.motioncues.engine.LabEngine.syncSettings(context)
                app.motioncues.engine.OverlayController.wakeView()
            },
            onStart = { MotionControl.start(context) { screen = Screen.PERMISSIONS } },
            onStop = { MotionControl.stop(context) },
            onAutoStart = setAutoStart,
            onGrantActivity = {
                if (activityDenied) Permissions.open(context, Need.ACTIVITY)
                else activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            },
            onOpenPermissions = { screen = Screen.PERMISSIONS },
            onOpenHelpers = { screen = Screen.HELPERS },
            onOpenLab = { screen = Screen.LAB },
            onOpenAbout = { screen = Screen.ABOUT },
            onOpenDebug = { if (BuildConfig.DEBUG) screen = Screen.DEBUG },
            onOpenRecordings = { if (BuildConfig.DEBUG) screen = Screen.RECORDINGS },
            recorder = recorder,
            playing = player.playing,
            onRecord = startRecording,
            onStopRecord = { Recorder.stop(context) },
            onMark = { code -> Recorder.mark(code) },
        )
        Screen.HELPERS -> HelpersScreen(onBack = { screen = Screen.HOME })
        Screen.LAB -> LabScreen(onBack = { screen = Screen.HOME })
        Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.HOME })
        Screen.RECORDINGS -> if (BuildConfig.DEBUG) RecordingsScreen(onBack = { screen = Screen.HOME }) else screen = Screen.HOME
        Screen.PERMISSIONS -> PermissionsScreen(
            resumeTick = resumeTick,
            manual = manual,
            onBack = { screen = Screen.HOME },
            onDone = { screen = Screen.HOME },
        )
        Screen.DEBUG -> if (BuildConfig.DEBUG) DebugScreen(running = running, onBack = { screen = Screen.HOME }) else screen = Screen.HOME
    }
}
