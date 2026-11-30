package sapienz.allison.disclab

import android.content.pm.ActivityInfo
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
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
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.FileRecordingStore
import sapienz.allison.disclab.capture.SensorRecorder
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.ui.theme.DiscLabTheme

/** Hosts [MainScreen] and forwards key, lifecycle and focus events to [MainViewModel]. */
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
                LaunchedEffect(armed) { holdWindowForCapture(armed) }
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    MainScreen(
                        state = state,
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

    /** Keeps the screen on and locks the orientation while [armed]; clears both otherwise. */
    private fun holdWindowForCapture(armed: Boolean) {
        if (armed) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
