package sapienz.allison.disclab

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.hardware.SensorManager
import android.net.nsd.NsdManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import sapienz.allison.disclab.calibration.AimScreen
import sapienz.allison.disclab.calibration.GripScreen
import sapienz.allison.disclab.calibration.StepKind
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.FileRecordingStore
import sapienz.allison.disclab.capture.ReadingsScreen
import sapienz.allison.disclab.capture.SensorRecorder
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.evaluation.FileEvaluationLog
import sapienz.allison.disclab.haptics.VibratorHaptics
import sapienz.allison.disclab.hole.RoundPlaybackScreen
import sapienz.allison.disclab.notices.AndroidNotifier
import sapienz.allison.disclab.network.Authenticator
import sapienz.allison.disclab.network.CloudConfig
import sapienz.allison.disclab.network.FileSessionStore
import sapienz.allison.disclab.network.NsdEdgeFinder
import sapienz.allison.disclab.network.OkHttpThrowClient
import sapienz.allison.disclab.saves.FileSaveStore
import sapienz.allison.disclab.saves.SavedThrowsScreen
import sapienz.allison.disclab.range.PlaybackScreen
import sapienz.allison.disclab.settings.Connection
import sapienz.allison.disclab.settings.DeveloperTools
import sapienz.allison.disclab.settings.PreferencesSettingsStore
import sapienz.allison.disclab.settings.SettingsScreen
import sapienz.allison.disclab.settings.settingsDataStore
import sapienz.allison.disclab.ui.theme.DiscLabTheme
import sapienz.allison.disclab.wind.AndroidLocator
import sapienz.allison.disclab.wind.OpenMeteoWindSource
import java.io.File

/**
 * Hosts the places of the navigation bar, [MainScreen], [SettingsScreen] with the [ReadingsScreen], and
 * [SavedThrowsScreen], and full-screen above them [AimScreen], [GripScreen], [PlaybackScreen] and
 * [RoundPlaybackScreen]. Forwards key, lifecycle and focus events to [MainViewModel].
 */
class MainActivity : ComponentActivity() {
    /**
     * ViewModel created with a [SensorRecorder], a [FileRecordingStore], the settings, an
     * [NsdEdgeFinder] and the [VibratorHaptics] on the application context, an [OkHttpThrowClient],
     * the installed app version, the device's model and Android version, the elapsedRealtimeNanos
     * clock, the build's cloud with an [Authenticator] that keeps its session in the app's
     * no-backup files, a [FileEvaluationLog], and Open-Meteo's wind at the phone's approximate
     * location.
     */
    private val viewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer {
                val appContext = applicationContext
                val sensorManager = appContext.getSystemService(SensorManager::class.java)
                val packageInfo = packageManager.getPackageInfo(packageName, 0)
                val client = OkHttpThrowClient()
                val cloud = CloudConfig.of(BuildConfig.CLOUD_URL, BuildConfig.FIREBASE_API_KEY)
                MainViewModel(
                    recorder = SensorRecorder(sensorManager),
                    // Resolves the app-specific external files directory at each export.
                    store = FileRecordingStore { appContext.getExternalFilesDir(null) },
                    settings = PreferencesSettingsStore(appContext.settingsDataStore),
                    throwClient = client,
                    edgeFinder = NsdEdgeFinder(
                        nsd = appContext.getSystemService(NsdManager::class.java),
                        wifi = appContext.getSystemService(WifiManager::class.java),
                    ),
                    haptics = VibratorHaptics.of(appContext),
                    notifier = AndroidNotifier(appContext),
                    app = AppInfo(
                        versionName = packageInfo.versionName.orEmpty(),
                        versionCode = PackageInfoCompat.getLongVersionCode(packageInfo),
                    ),
                    device = DeviceInfo(
                        manufacturer = Build.MANUFACTURER,
                        model = Build.MODEL,
                        androidRelease = Build.VERSION.RELEASE,
                        sdkInt = Build.VERSION.SDK_INT,
                    ),
                    elapsedRealtimeNs = SystemClock::elapsedRealtimeNanos,
                    cloud = cloud,
                    tokens = cloud?.let {
                        Authenticator(it, client, FileSessionStore(File(appContext.noBackupFilesDir, SESSION_FILE)))
                    },
                    saveStore = FileSaveStore(File(appContext.noBackupFilesDir, SAVES_FOLDER)),
                    autoEdgeClient = client.forAutoEdge(),
                    // Resolves the app-specific external files directory at each write.
                    evaluationLog = FileEvaluationLog { appContext.getExternalFilesDir(null) },
                    windSource = OpenMeteoWindSource(AndroidLocator(appContext), client),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DiscLabTheme {
                // Collects only while the Activity is at least STARTED.
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val armed = state.capture.phase != CapturePhase.Idle
                val step = state.calibrationStep
                val calibrated = state.aim != null || state.grip != null
                LaunchedEffect(armed, step != null, calibrated) { holdWindow(armed, step != null, calibrated) }
                if (step != null || state.aim != null) FrameTicks(onFrame = viewModel::onFrame)
                val playback = state.playback
                val roundPlayback = state.roundPlayback
                if (step != null) {
                    when (step.kind) {
                        StepKind.AIM -> AimScreen(
                            step = step,
                            onPreviewChange = viewModel::onAimPreviewChange,
                            onConfirm = viewModel::onStepConfirm,
                            onCancel = viewModel::onStepCancel,
                        )

                        StepKind.GRIP -> GripScreen(
                            step = step,
                            onConfirm = viewModel::onStepConfirm,
                            onCancel = viewModel::onStepCancel,
                        )
                    }
                } else if (roundPlayback != null) {
                    RoundPlaybackScreen(
                        playback = roundPlayback,
                        saves = state.saves.states,
                        unit = state.rangeSettings.speedUnit,
                        showTrail = state.rangeSettings.trail,
                        onClose = viewModel::onRoundPlaybackClose,
                    )
                } else if (playback != null) {
                    PlaybackScreen(
                        computed = playback,
                        save = state.saves.states[playback.throwId],
                        readMs = state.playbackReadMs,
                        stats = state.stats.of(playback.mode),
                        unit = state.rangeSettings.speedUnit,
                        showTrail = state.rangeSettings.trail,
                        onBack = viewModel::onPlaybackClose,
                        onNextThrow = viewModel::onNextThrow,
                        onPlayRound = viewModel::onRoundPlay,
                        onFinish = viewModel::onFinish,
                    )
                } else {
                    val phase = state.capture.phase
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = {
                            PlaceBar(
                                place = state.place,
                                // No place is left while a throw is recorded or finalized.
                                enabled = phase == CapturePhase.Idle || phase == CapturePhase.Ready,
                                savedAvailable = state.cloudHost != null,
                                waiting = state.saves.pending,
                                onChange = viewModel::onPlaceChange,
                            )
                        },
                    ) { innerPadding ->
                        val inside = Modifier
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                        when (state.place) {
                            Place.SETTINGS -> Settings(state, inside)
                            Place.PLAY -> Play(state, inside)
                            Place.SAVED -> state.saved?.let { saved ->
                                SavedThrowsScreen(
                                    state = saved,
                                    saves = state.saves,
                                    onRetrySaves = viewModel::onRetrySaves,
                                    onOpen = viewModel::onSavedThrowOpen,
                                    onOpenRound = viewModel::onSavedRoundOpen,
                                    onShowMore = viewModel::onSavedShowMore,
                                    onLoadAgain = viewModel::onSavedLoadAgain,
                                    onBack = viewModel::onSavedClose,
                                    modifier = inside,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Shows the place to play with [state]. */
    @Composable
    private fun Play(state: MainUiState, modifier: Modifier) = MainScreen(
        state = state,
        onPlayHole = viewModel::onPlayHole,
        onHolePowerChange = viewModel::onHolePowerChange,
        onNewRound = viewModel::onNewRound,
        onPlayRound = viewModel::onRoundPlay,
        onCalibrate = viewModel::onCalibrate,
        onAimAgain = viewModel::onAimAgain,
        onWindChange = viewModel::onWindChange,
        onWindRefused = viewModel::onWindRefused,
        onWindRaise = viewModel::onWindRaise,
        onArm = viewModel::onArm,
        onDisarm = viewModel::onDisarm,
        onPlay = viewModel::onPlaybackOpen,
        onSendAgain = viewModel::onSendAgain,
        modifier = modifier,
    )

    /** Shows the settings with [state], or the sensor readings opened from them. */
    @Composable
    private fun Settings(state: MainUiState, modifier: Modifier) {
        if (state.readingsOpen) {
            ReadingsScreen(state = state, onBack = viewModel::onReadingsClose, modifier = modifier)
            return
        }
        SettingsScreen(
            settings = state.rangeSettings,
            cloudAvailable = state.cloudHost != null,
            onChange = viewModel::onRangeSettingsChange,
            onBack = viewModel::onSettingsClose,
            modifier = modifier,
            connection = {
                Connection(
                    address = state.edgeAddress,
                    route = state.rangeSettings.route,
                    edge = state.edge,
                    cloudHost = state.cloudHost,
                    signedInAs = state.signedInAs,
                    search = state.search,
                    onSave = viewModel::onEdgeAddressSave,
                    onFind = viewModel::onFindEdge,
                )
            },
            developerTools = {
                DeveloperTools(
                    state = state,
                    onReadingsOpen = viewModel::onReadingsOpen,
                    onExportEnabledChange = viewModel::onExportEnabledChange,
                    onExport = viewModel::onExportLastRecording,
                    onSendNewestExport = viewModel::onSendNewestExport,
                    onEvaluationLabelChange = viewModel::onEvaluationLabelChange,
                    onEvaluationAfterIdleChange = viewModel::onEvaluationAfterIdleChange,
                    onCompareLastThrow = viewModel::onCompareLastThrow,
                    onTimeReads = viewModel::onTimeReads,
                    onEvaluationStop = viewModel::onEvaluationStop,
                )
            },
        )
    }

    /**
     * Forwards a volume-down key-down to the calibration and, when the calibration doesn't consume
     * it, to the throw button; returns true when the key is consumed.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val key = ThrowKey.Down(event.eventTime, event.repeatCount)
            if (viewModel.onCalibrationKey(key) || viewModel.onThrowKey(key)) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Forwards a volume-down key-up to the calibration and, when the calibration doesn't consume
     * it, to the throw button; returns true when the key is consumed.
     */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val key = ThrowKey.Up(event.eventTime, canceled = event.isCanceled)
            if (viewModel.onCalibrationKey(key) || viewModel.onThrowKey(key)) return true
        }
        return super.onKeyUp(keyCode, event)
    }

    /** Starts sensor streaming. */
    override fun onStart() {
        super.onStart()
        viewModel.onScreenStarted()
    }

    /** Stops sensor streaming. */
    override fun onStop() {
        viewModel.onScreenStopped()
        super.onStop()
    }

    /** Cancels an active throw. */
    override fun onPause() {
        super.onPause()
        viewModel.onInterrupted(CancelReason.APP_PAUSED)
    }

    /** Cancels an active throw when the window loses focus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) viewModel.onInterrupted(CancelReason.FOCUS_LOST)
    }

    /**
     * Keeps the screen on while [armed], [calibrating] or [calibrated]. Locks the orientation to
     * portrait while [calibrating] or [calibrated], locks the current orientation while [armed],
     * and clears both otherwise. Shows light system bar icons while [calibrating].
     */
    private fun holdWindow(armed: Boolean, calibrating: Boolean, calibrated: Boolean) {
        if (armed || calibrating || calibrated) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        requestedOrientation = when {
            calibrating || calibrated -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            armed -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (calibrating) {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            )
        } else {
            enableEdgeToEdge()
        }
    }
}

/** Name of the file in the app's no-backup files that keeps the player's sign-in. */
private const val SESSION_FILE = "firebase-session.json"

/** Name of the folder in the app's no-backup files that keeps the saves the cloud doesn't have yet. */
private const val SAVES_FOLDER = "pending-saves"

/** Calls [onFrame] once per frame while this composable is shown and the screen is started. */
@Composable
private fun FrameTicks(onFrame: () -> Unit) {
    val frame by rememberUpdatedState(onFrame)
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            frame()
        }
    }
}
