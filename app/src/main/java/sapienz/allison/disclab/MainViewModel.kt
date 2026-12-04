package sapienz.allison.disclab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sapienz.allison.disclab.calibration.AimReference
import sapienz.allison.disclab.calibration.AimStatus
import sapienz.allison.disclab.calibration.AimStep
import sapienz.allison.disclab.calibration.AimTracker
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CaptureEvent
import sapienz.allison.disclab.capture.CaptureMachine
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.KeyClock
import sapienz.allison.disclab.capture.MotionRecorder
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.RecordingBuilder
import sapienz.allison.disclab.capture.RecordingJson
import sapienz.allison.disclab.capture.RecordingStore
import sapienz.allison.disclab.capture.RecordingSummary
import sapienz.allison.disclab.capture.SensorInfo
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.capture.ThrowOutcome
import sapienz.allison.disclab.capture.ThrowRecording
import sapienz.allison.disclab.capture.recordingFileName
import java.io.IOException
import java.time.Instant
import java.util.UUID

/** State rendered by [MainScreen]. */
data class MainUiState(
    /** Throw button state. */
    val capture: CaptureState = CaptureState(),
    /** Manufacturer and model of the device. */
    val deviceModel: String = "",
    /** Availability and metadata of each motion sensor. */
    val sensors: List<SensorInfo> = emptyList(),
    /** Summary of the last captured throw's recording; null after a cancel. */
    val lastRecording: RecordingSummary? = null,
    /** Number of sensor events sampled while the recorder was stopped. */
    val eventsWhileStopped: Int = 0,
    /** Whether the developer export is switched on. */
    val exportEnabled: Boolean = false,
    /** Progress or result of the export of the recording on screen; null without one. */
    val exportStatus: ExportStatus? = null,
    /** The open aim step; null while it is closed. */
    val aimStep: AimStep? = null,
    /** The session's aim; null before the first confirmed aim. */
    val aim: AimReference? = null,
)

/** Progress or result of an export. */
sealed interface ExportStatus {
    /** The file is being written. */
    data object Running : ExportStatus

    /** The recording was written to the file at [path]. */
    data class Saved(val path: String) : ExportStatus

    /** The export failed with [message]. */
    data class Failed(val message: String) : ExportStatus
}

/**
 * Runs [CaptureMachine] on incoming events, drives [recorder], builds a [ThrowRecording] for each
 * captured throw, exports it to [store] on request, runs the aim step on [recorder]'s orientation
 * samples and publishes [uiState].
 *
 * [app] and [device] are copied into each recording, [newRecordingId] returns its ID and
 * [wallClockMs] returns its creation time in ms since the Unix epoch. Exports run on [ioDispatcher].
 */
class MainViewModel(
    private val recorder: MotionRecorder,
    private val store: RecordingStore,
    private val app: AppInfo,
    private val device: DeviceInfo,
    private val newRecordingId: () -> String = { UUID.randomUUID().toString() },
    private val wallClockMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        MainUiState(
            deviceModel = "${device.manufacturer} ${device.model}",
            sensors = recorder.sensors,
        ),
    )

    /** Current screen state. */
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    /** Recording of the last captured throw; null before the first one and after a cancel. */
    var lastRecording: ThrowRecording? = null
        private set

    /** JSON text of [lastRecording]; null when there is none. */
    var lastRecordingJson: String? = null
        private set

    /** Offset in ns from the key clock to the sample clock, sampled at the last press. */
    private var keyClockOffsetNs = 0L

    /** Timer of the current phase: the maximum hold while recording, the tail while finalizing. */
    private var phaseTimer: Job? = null

    /** Tracker of the open aim step; null while the aim step is closed. */
    private var aimTracker: AimTracker? = null

    /** Whether the device has a game rotation vector sensor. */
    private val hasRotationSensor =
        recorder.sensors.any { it.stream == MotionStream.GAME_ROTATION_VECTOR && it.details != null }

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

    /** Switches the developer export on or off. */
    fun onExportEnabledChange(enabled: Boolean) = _uiState.update { it.copy(exportEnabled = enabled) }

    /**
     * Writes the JSON text of the last recording to [store] and publishes the result while that
     * recording is still the last one; does nothing while the export is off, while an export is
     * running or without a recording.
     */
    fun onExportLastRecording() {
        val recording = lastRecording ?: return
        val json = lastRecordingJson ?: return
        val state = _uiState.value
        if (!state.exportEnabled || state.exportStatus == ExportStatus.Running) return
        _uiState.update { it.copy(exportStatus = ExportStatus.Running) }
        viewModelScope.launch {
            val status = withContext(ioDispatcher) {
                try {
                    ExportStatus.Saved(store.save(recordingFileName(recording), json))
                } catch (e: IOException) {
                    ExportStatus.Failed(e.message ?: e.toString())
                }
            }
            if (lastRecording === recording) _uiState.update { it.copy(exportStatus = status) }
        }
    }

    /** Opens the aim step and disarms capture; does nothing while a throw is recorded or finalized. */
    fun onAimStart() {
        val phase = _uiState.value.capture.phase
        if (phase is CapturePhase.Recording || phase is CapturePhase.Finalizing) return
        if (phase == CapturePhase.Ready) handle(CaptureEvent.Disarm)
        aimTracker = AimTracker()
        publishAimStep()
    }

    /** Passes the recorder's newest orientation sample to the open aim step. */
    fun onAimTick() {
        val tracker = aimTracker ?: return
        recorder.latestRotation()?.let(tracker::add)
        publishAimStep()
    }

    /** Sets the aim and closes the aim step when the tracker allows a confirm; does nothing otherwise. */
    fun onAimConfirm() {
        val aim = aimTracker?.confirm() ?: return
        aimTracker = null
        _uiState.update { it.copy(aimStep = null, aim = aim) }
    }

    /** Closes the aim step and keeps the previous aim. */
    fun onAimCancel() {
        aimTracker = null
        publishAimStep()
    }

    /** Starts the recorder and refreshes [MainUiState.eventsWhileStopped]. */
    fun onScreenStarted() {
        recorder.start()
        _uiState.update { it.copy(eventsWhileStopped = recorder.eventsWhileStopped) }
    }

    /** Stops the recorder and restarts the open aim step's window, whose samples belong to the stopped session. */
    fun onScreenStopped() {
        recorder.stop()
        if (aimTracker != null) {
            aimTracker = AimTracker()
            publishAimStep()
        }
    }

    /** Closes the recorder. */
    override fun onCleared() = recorder.close()

    /** Publishes the state of the aim step, or null while it is closed. */
    private fun publishAimStep() {
        val tracker = aimTracker
        val step = when {
            tracker == null -> null
            !hasRotationSensor -> AimStep(AimStatus.NO_SENSOR)
            else -> AimStep(tracker.status, canConfirm = tracker.confirm() != null)
        }
        _uiState.update { it.copy(aimStep = step) }
    }

    /** Applies [event] to the state machine and publishes the result. */
    private fun handle(event: CaptureEvent) {
        val before = _uiState.value.capture
        val after = CaptureMachine.transition(before, event)
        if (after == before) return
        val previous = lastRecording
        val summary = updateRecording(before.phase, after)
        _uiState.update {
            it.copy(
                capture = after,
                lastRecording = summary,
                // Clears the export status when the recording is replaced or cancelled.
                exportStatus = if (lastRecording === previous) it.exportStatus else null,
            )
        }
        updatePhaseTimer(after.phase)
    }

    /**
     * Begins the recorder's gesture when recording starts, builds the recording when the tail
     * ends and discards the gesture on a cancel; returns the summary to show.
     */
    private fun updateRecording(before: CapturePhase, after: CaptureState): RecordingSummary? {
        val outcome = after.lastThrow
        return when {
            after.phase is CapturePhase.Recording -> {
                keyClockOffsetNs = recorder.keyClockOffsetNs()
                recorder.beginGesture(KeyClock.toSampleClockNs(after.phase.pressTimeMs, keyClockOffsetNs))
                _uiState.value.lastRecording
            }

            before is CapturePhase.Finalizing && outcome is ThrowOutcome.Captured -> record(outcome)

            before is CapturePhase.Recording && after.phase !is CapturePhase.Finalizing -> {
                recorder.discardGesture()
                lastRecording = null
                lastRecordingJson = null
                null
            }

            else -> _uiState.value.lastRecording
        }
    }

    /**
     * Finishes the recorder's gesture, stores its recording and the recording's JSON text for
     * [captured] and returns its summary.
     */
    private fun record(captured: ThrowOutcome.Captured): RecordingSummary {
        val samples = recorder.finishGesture()
        val recording = RecordingBuilder.build(
            recordingId = newRecordingId(),
            createdAtUtc = Instant.ofEpochMilli(wallClockMs()).toString(),
            app = app,
            device = device,
            pressTimeMs = captured.pressTimeMs,
            releaseTimeMs = captured.releaseTimeMs,
            keyClockOffsetNs = keyClockOffsetNs,
            sensors = recorder.sensors,
            samples = samples,
        )
        val json = RecordingJson.encode(recording)
        lastRecording = recording
        lastRecordingJson = json
        return RecordingSummary.of(recording, samples, json.encodeToByteArray().size)
    }

    /** Replaces [phaseTimer] with the timer of [phase], if it has one. */
    private fun updatePhaseTimer(phase: CapturePhase) {
        phaseTimer?.cancel()
        phaseTimer = when (phase) {
            is CapturePhase.Recording -> viewModelScope.launch {
                delay(CaptureMachine.MAX_HOLD_MS)
                handle(CaptureEvent.HoldTimedOut(phase.pressTimeMs))
            }

            is CapturePhase.Finalizing -> viewModelScope.launch {
                delay(RecordingBuilder.TAIL_MS + TAIL_DELIVERY_MS)
                handle(CaptureEvent.TailElapsed(phase.pressTimeMs))
            }

            else -> null
        }
    }

    private companion object {
        /** Time in ms allowed for the last tail samples to be delivered. */
        const val TAIL_DELIVERY_MS = 50L
    }
}
