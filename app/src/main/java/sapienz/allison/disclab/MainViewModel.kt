package sapienz.allison.disclab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CaptureEvent
import sapienz.allison.disclab.capture.CaptureMachine
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.MotionRecorder
import sapienz.allison.disclab.capture.SensorInfo
import sapienz.allison.disclab.capture.StreamStats
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.capture.ThrowOutcome

/** State rendered by [MainScreen]. */
data class MainUiState(
    /** Throw button state. */
    val capture: CaptureState = CaptureState(),
    /** Manufacturer and model of the device. */
    val deviceModel: String = "",
    /** Availability and metadata of each motion sensor. */
    val sensors: List<SensorInfo> = emptyList(),
    /** Per-stream statistics of the last captured throw; empty after a cancel. */
    val lastGesture: List<StreamStats> = emptyList(),
    /** Number of sensor events sampled while the recorder was stopped. */
    val eventsWhileStopped: Int = 0,
)

/** Runs [CaptureMachine] on incoming events, drives [recorder] and publishes [uiState]. */
class MainViewModel(private val recorder: MotionRecorder) : ViewModel() {
    private val _uiState = MutableStateFlow(
        MainUiState(deviceModel = recorder.deviceModel, sensors = recorder.sensors),
    )

    /** Current screen state. */
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    /** Timer that cancels a hold after [CaptureMachine.MAX_HOLD_MS]. */
    private var holdTimer: Job? = null

    /** Arms capture. */
    fun onArm() = handle(CaptureEvent.Arm)

    /** Disarms capture. */
    fun onDisarm() = handle(CaptureEvent.Disarm)

    /** Applies [key]; returns true when the key is consumed. */
    fun onThrowKey(key: ThrowKey): Boolean {
        val consumed = CaptureMachine.consumesThrowKey(_uiState.value.capture.phase)
        handle(key)
        return consumed
    }

    /** Cancels an active throw for [reason]. */
    fun onInterrupted(reason: CancelReason) = handle(CaptureEvent.Interrupted(reason))

    /** Starts the recorder and refreshes [MainUiState.eventsWhileStopped]. */
    fun onScreenStarted() {
        recorder.start()
        _uiState.update { it.copy(eventsWhileStopped = recorder.eventsWhileStopped) }
    }

    /** Stops the recorder. */
    fun onScreenStopped() = recorder.stop()

    /** Closes the recorder. */
    override fun onCleared() = recorder.close()

    /** Applies [event] to the state machine and publishes the result. */
    private fun handle(event: CaptureEvent) {
        val before = _uiState.value.capture
        val after = CaptureMachine.transition(before, event)
        if (after == before) return
        val gesture = updateRecorder(before.phase, after)
        _uiState.update { it.copy(capture = after, lastGesture = gesture ?: it.lastGesture) }
        updateHoldTimer(before.phase, after.phase)
    }

    /**
     * Begins the recorder's gesture when recording starts, and finishes or discards it when
     * recording ends; returns the new gesture statistics, or null when they are unchanged.
     */
    private fun updateRecorder(before: CapturePhase, after: CaptureState): List<StreamStats>? {
        val wasRecording = before is CapturePhase.Recording
        val isRecording = after.phase is CapturePhase.Recording
        return when {
            isRecording && !wasRecording -> {
                recorder.beginGesture()
                null
            }

            wasRecording && !isRecording ->
                if (after.lastThrow is ThrowOutcome.Captured) {
                    recorder.finishGesture()
                } else {
                    recorder.discardGesture()
                    emptyList()
                }

            else -> null
        }
    }

    /** Starts the hold timer when recording starts and cancels it when recording ends. */
    private fun updateHoldTimer(before: CapturePhase, after: CapturePhase) {
        if (after is CapturePhase.Recording && before !is CapturePhase.Recording) {
            holdTimer = viewModelScope.launch {
                delay(CaptureMachine.MAX_HOLD_MS)
                handle(CaptureEvent.HoldTimedOut(after.pressTimeMs))
            }
        } else if (after !is CapturePhase.Recording) {
            holdTimer?.cancel()
            holdTimer = null
        }
    }
}
