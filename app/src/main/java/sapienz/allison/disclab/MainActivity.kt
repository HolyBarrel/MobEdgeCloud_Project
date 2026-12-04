package sapienz.allison.disclab

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import sapienz.allison.disclab.calibration.AimScreen
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.FileRecordingStore
import sapienz.allison.disclab.capture.SensorRecorder
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.ui.theme.DiscLabTheme

/** Hosts [MainScreen] and [AimScreen] and forwards key, lifecycle and focus events to [MainViewModel]. */
class MainActivity : ComponentActivity() {
    /**
     * ViewModel created with a [SensorRecorder] and a [FileRecordingStore] on the application
     * context, the installed app version and the device's model and Android version.
     */
    private val viewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer {
                val appContext = applicationContext
                val sensorManager = appContext.getSystemService(SensorManager::class.java)
                val packageInfo = packageManager.getPackageInfo(packageName, 0)
                MainViewModel(
                    recorder = SensorRecorder(sensorManager),
                    // Resolves the app-specific external files directory at each export.
                    store = FileRecordingStore { appContext.getExternalFilesDir(null) },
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
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DiscLabTheme {
                // Collects only while the Activity is at least STARTED.
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val armed = state.capture.phase != CapturePhase.Idle
                val aimStep = state.aimStep
                val aiming = aimStep != null
                LaunchedEffect(armed, aiming) { holdWindow(armed, aiming) }
                if (aimStep != null) {
                    AimScreen(
                        step = aimStep,
                        onTick = viewModel::onAimTick,
                        onConfirm = viewModel::onAimConfirm,
                        onCancel = viewModel::onAimCancel,
                    )
                } else {
                    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                        MainScreen(
                            state = state,
                            onAim = viewModel::onAimStart,
                            onArm = viewModel::onArm,
                            onDisarm = viewModel::onDisarm,
                            onExportEnabledChange = viewModel::onExportEnabledChange,
                            onExport = viewModel::onExportLastRecording,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                }
            }
        }
    }

    /** Forwards a volume-down key-down to the ViewModel; returns true when the key is consumed. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            viewModel.onThrowKey(ThrowKey.Down(event.eventTime, event.repeatCount))
        ) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Forwards a volume-down key-up to the ViewModel; returns true when the key is consumed. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN &&
            viewModel.onThrowKey(ThrowKey.Up(event.eventTime, canceled = event.isCanceled))
        ) {
            return true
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
     * Keeps the screen on while [armed] or [aiming]. Locks the orientation to portrait and shows
     * light system bar icons while [aiming], locks the current orientation while [armed], and
     * clears both otherwise.
     */
    private fun holdWindow(armed: Boolean, aiming: Boolean) {
        if (armed || aiming) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        requestedOrientation = when {
            aiming -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            armed -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (aiming) {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            )
        } else {
            enableEdgeToEdge()
        }
    }
}
