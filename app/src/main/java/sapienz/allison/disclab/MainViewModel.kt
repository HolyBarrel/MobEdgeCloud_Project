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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import sapienz.allison.disclab.calibration.AimReadout
import sapienz.allison.disclab.calibration.AimReference
import sapienz.allison.disclab.calibration.AimTracker
import sapienz.allison.disclab.calibration.CalibrationStep
import sapienz.allison.disclab.calibration.GripReference
import sapienz.allison.disclab.calibration.GripTracker
import sapienz.allison.disclab.calibration.StepKind
import sapienz.allison.disclab.calibration.StepStatus
import sapienz.allison.disclab.capture.AimRecord
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CaptureEvent
import sapienz.allison.disclab.capture.CaptureMachine
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.GripRecord
import sapienz.allison.disclab.capture.KeyClock
import sapienz.allison.disclab.capture.MotionRecorder
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.RecordingCalibration
import sapienz.allison.disclab.capture.RecordingBuilder
import sapienz.allison.disclab.capture.RecordingJson
import sapienz.allison.disclab.capture.RecordingStore
import sapienz.allison.disclab.capture.RecordingSummary
import sapienz.allison.disclab.capture.RotationSample
import sapienz.allison.disclab.capture.SensorInfo
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.capture.ThrowOutcome
import sapienz.allison.disclab.capture.ThrowRecording
import sapienz.allison.disclab.capture.recordingFileName
import sapienz.allison.disclab.evaluation.Comparison
import sapienz.allison.disclab.evaluation.EvaluationCsv
import sapienz.allison.disclab.evaluation.EvaluationLog
import sapienz.allison.disclab.evaluation.EvaluationRow
import sapienz.allison.disclab.evaluation.EvaluationRun
import sapienz.allison.disclab.evaluation.EvaluationState
import sapienz.allison.disclab.evaluation.Operation
import sapienz.allison.disclab.evaluation.Outcome
import sapienz.allison.disclab.evaluation.PlannedRequest
import sapienz.allison.disclab.evaluation.RunKind
import sapienz.allison.disclab.evaluation.ThrowLabel
import sapienz.allison.disclab.haptics.Haptics
import sapienz.allison.disclab.hole.Hole
import sapienz.allison.disclab.hole.HoleState
import sapienz.allison.disclab.hole.HoleThrow
import sapienz.allison.disclab.hole.Round
import sapienz.allison.disclab.network.Answer
import sapienz.allison.disclab.network.CloudConfig
import sapienz.allison.disclab.network.EdgeAddress
import sapienz.allison.disclab.network.EdgeFinder
import sapienz.allison.disclab.network.HttpReply
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.network.SignInRefused
import sapienz.allison.disclab.network.TokenSource
import sapienz.allison.disclab.network.ThrowApi
import sapienz.allison.disclab.network.ThrowClient
import sapienz.allison.disclab.network.ThrowResult
import sapienz.allison.disclab.network.ResultsApi
import sapienz.allison.disclab.network.SaveClient
import sapienz.allison.disclab.notices.Notifier
import sapienz.allison.disclab.notices.RouteEvent
import sapienz.allison.disclab.notices.RouteWatch
import sapienz.allison.disclab.range.RangeStats
import sapienz.allison.disclab.saves.SavePut
import sapienz.allison.disclab.saves.SaveQueue
import sapienz.allison.disclab.saves.SaveState
import sapienz.allison.disclab.saves.SaveStore
import sapienz.allison.disclab.saves.SaveSummary
import sapienz.allison.disclab.saves.SavedEntry
import sapienz.allison.disclab.saves.SavedFailure
import sapienz.allison.disclab.saves.SavedList
import sapienz.allison.disclab.saves.SavedThrowsState
import sapienz.allison.disclab.saves.savedEntries
import sapienz.allison.disclab.settings.RangeSettings
import sapienz.allison.disclab.settings.SettingsStore
import sapienz.allison.disclab.wind.NoWind
import sapienz.allison.disclab.wind.WindResult
import sapienz.allison.disclab.wind.WindSession
import sapienz.allison.disclab.wind.WindSource
import sapienz.allison.disclab.wind.WindState
import java.io.IOException
import java.io.InterruptedIOException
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
    /** The open calibration step; null while none is open. */
    val calibrationStep: CalibrationStep? = null,
    /** The session's aim; null before the first confirmed aim and after the sensor session stops. */
    val aim: AimReference? = null,
    /** The session's neutral grip; null before the first confirmed grip and after the sensor session stops. */
    val grip: GripReference? = null,
    /** Live comparison of the camera axis with [aim]; null without an aim or an orientation sample. */
    val readout: AimReadout? = null,
    /** Whether a calibration was cleared because the sensor session stopped. */
    val calibrationLost: Boolean = false,
    /** The edge PC's saved address as "host:port"; empty when none is set. */
    val edgeAddress: String = "",
    /** Progress or result of the last search for the edge PC; null before the first. */
    val search: SearchState? = null,
    /** Whether the edge PC answers, as the Auto route uses it. */
    val edge: EdgeStatus = EdgeStatus.Unknown,
    /** Progress or result of the throw sent last; null before the first. */
    val send: SendState? = null,
    /** The computed throw on the playback screen; null while the screen is closed. */
    val playback: SendState.Computed? = null,
    /** The round trip in ms of the read of the saved throw on the playback screen; null for a throw sent in this run. */
    val playbackReadMs: Double? = null,
    /** The saved throws screen; null while it is closed. */
    val saved: SavedThrowsState? = null,
    /** The session's statistics on the range. */
    val stats: RangeStats = RangeStats(),
    /** The saved settings of the range. */
    val rangeSettings: RangeSettings = RangeSettings(),
    /** Whether the settings screen is open. */
    val settingsOpen: Boolean = false,
    /** Whether the sensor readings are open on the settings. */
    val readingsOpen: Boolean = false,
    /** The cloud's host; null when this build has no cloud. */
    val cloudHost: String? = null,
    /** The Firebase user of the player's sign-in; null before the first. */
    val signedInAs: String? = null,
    /** The saves of the computed throws, and how many wait on the phone or failed. */
    val saves: SaveSummary = SaveSummary(),
    /** The measured comparison's tool. */
    val evaluation: EvaluationState = EvaluationState(),
    /** The session's local wind. */
    val wind: WindState = WindState(),
    /** The player's game on the hole, and whether the next throws play it. */
    val hole: HoleState = HoleState(),
    /** The computed throws of the round on the hole, in the order they were thrown. */
    val roundThrows: List<SendState.Computed> = emptyList(),
    /** The round on the playback screen, which plays throw by throw; null while none shows. */
    val roundPlayback: RoundPlayback? = null,
) {
    /** The place of the navigation bar that is on screen. */
    val place: Place
        get() = when {
            settingsOpen -> Place.SETTINGS
            saved != null -> Place.SAVED
            else -> Place.PLAY
        }
}

/** Progress or result of a search for the edge PC on the local network. */
sealed interface SearchState {
    /** The search is running. */
    data object Searching : SearchState

    /** The edge PC was found at [address], which is now the saved address. */
    data class Found(val address: String) : SearchState

    /** No edge PC answered in time. */
    data object NotFound : SearchState

    /** The search couldn't run, as [message] says. */
    data class Failed(val message: String) : SearchState
}

/** Whether the edge PC answers at its saved address, as the Auto route uses it. */
sealed interface EdgeStatus {
    /** The edge PC's address as "host:port" that this status belongs to; null before the first check. */
    val address: String?

    /** The edge PC hasn't been checked. */
    data object Unknown : EdgeStatus {
        override val address: String? = null
    }

    /** The edge PC at [address] answered last, at [atMs] in ms since the Unix epoch. */
    data class Answering(override val address: String, val atMs: Long) : EdgeStatus

    /** The edge PC at [address] hasn't answered since [sinceMs] in ms since the Unix epoch. */
    data class NotAnswering(override val address: String, val sinceMs: Long) : EdgeStatus
}

/** Progress or result of sending a throw to the edge PC or the cloud. */
sealed interface SendState {
    /** The throw [throwId] is being sent to [address], the edge PC's "host:port" or the cloud's host, and computed there. */
    data class Sending(val throwId: String, val address: String) : SendState

    /**
     * The throw [throwId], sent in the power mode [mode], was computed as [result], and the phone
     * measured [timings]; [fellBack] is true when the cloud computed it after the edge PC didn't
     * answer on the Auto route, and [hole] is what it did in a round, null for a throw that counts in
     * none.
     */
    data class Computed(
        val throwId: String,
        val result: ThrowResult,
        val timings: SendTimings,
        val mode: PowerMode,
        val fellBack: Boolean = false,
        val hole: HoleThrow? = null,
    ) : SendState

    /** The server refused the throw [throwId] with the error [kind] for [reason]; it isn't sent again. */
    data class Refused(val throwId: String, val kind: String, val reason: String) : SendState

    /**
     * The throw [throwId], or a recording file without one, wasn't computed, as [message] says;
     * [canSendAgain] is true after a failed connection, a timeout, an HTTP 429, 502, 503 or 504, or a
     * sign-in that can't reach Firebase.
     */
    data class Failed(val throwId: String?, val message: String, val canSendAgain: Boolean) : SendState
}

/**
 * A round on the playback screen: its [throws] in the order they were thrown, and the round trips of
 * their reads together in ms [readMs], null for the round of this run.
 */
data class RoundPlayback(val throws: List<SendState.Computed>, val readMs: Double? = null)

/** A read of the saved throws: the server's [reply] with its [roundTripMs], or the [failure] of a request that wasn't answered with 200. */
private class SavedRead(val reply: HttpReply? = null, val roundTripMs: Double = 0.0, val failure: SavedFailure? = null)

/**
 * The phone's figures of one computed throw: the request's round trip [roundTripMs], the time
 * [releaseToResultMs] from the key-up to the result, null for a recording read from a file, and the
 * sizes [requestBytes] and [responseBytes] of the bodies.
 */
data class SendTimings(
    val roundTripMs: Double,
    val releaseToResultMs: Double?,
    val requestBytes: Int,
    val responseBytes: Int,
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
 * captured throw, exports it to [store] on request, sends it through [throwClient] in the saved
 * power mode by the saved route: to the edge PC whose address [settings] holds, or to [cloud] with
 * [tokens]' sign-in token, renewed once after a 401. On the Auto route a throw goes to the edge PC
 * while its health route answers, through [autoEdgeClient], and else to the cloud, with one
 * fallback to the cloud when the edge PC can't be reached. With [saveStore] and [tokens], each fresh
 * capture's computed answer is saved in the cloud by the route in force, kept in [saveStore] until
 * it is delivered, with the session's ID [sessionId]. It searches for the edge PC with
 * [edgeFinder] at the start and on request, runs the calibration steps and the aim readout on
 * [recorder]'s orientation samples and publishes [uiState]. While the saved settings allow it,
 * [haptics] confirm each recorded release and each computed result, and [notifier] posts when the
 * tier that the Auto route can use changes, when saves that waited are saved in the cloud and when a
 * hole is finished.
 *
 * With [evaluationLog], the measured comparison's tool replays the last computed throw on both
 * tiers and times reads of the saved throws, and while the developer export is on, each request of
 * a fresh capture's throw or of a save adds a row to the app session's evaluation file.
 *
 * While the local wind from [windSource] is on, each throw's request freezes it, and the disc flies
 * in it.
 *
 * While the hole is played, each throw's request freezes the round's lie, the heading from it to the
 * basket and the power mode of the hole, and the accepted flight changes the round once. The round
 * has an ID from [newRoundId] and lives in memory.
 *
 * [app] and [device] are copied into each recording, [newRecordingId] returns its ID and
 * [wallClockMs] returns its creation time in ms since the Unix epoch. [elapsedRealtimeNs] returns
 * the time in ns on the sample clock (elapsedRealtimeNanos base). Exports and the reading of
 * recording files run on [ioDispatcher].
 */
class MainViewModel(
    private val recorder: MotionRecorder,
    private val store: RecordingStore,
    private val settings: SettingsStore,
    private val throwClient: ThrowClient,
    private val edgeFinder: EdgeFinder,
    private val haptics: Haptics,
    private val notifier: Notifier,
    private val app: AppInfo,
    private val device: DeviceInfo,
    private val elapsedRealtimeNs: () -> Long,
    private val cloud: CloudConfig? = null,
    private val tokens: TokenSource? = null,
    private val saveStore: SaveStore? = null,
    private val sessionId: String = UUID.randomUUID().toString(),
    private val newRecordingId: () -> String = { UUID.randomUUID().toString() },
    private val wallClockMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val autoEdgeClient: ThrowClient = throwClient,
    private val evaluationLog: EvaluationLog? = null,
    windSource: WindSource = WindSource { WindResult.None(NoWind.NO_FIX) },
    private val newRoundId: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        MainUiState(
            deviceModel = "${device.manufacturer} ${device.model}",
            sensors = recorder.sensors,
            cloudHost = cloud?.host?.takeIf { tokens != null },
        ),
    )

    /** Current screen state. */
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    /** [tokens] that publish the signed-in user to [uiState] after each token, for the throws and the saves. */
    private val shownTokens: TokenSource? = tokens?.let { source ->
        object : TokenSource {
            override val userId: String? get() = source.userId

            override suspend fun token(renew: Boolean): String =
                source.token(renew).also { _uiState.update { it.copy(signedInAs = source.userId) } }
        }
    }

    /** The delivery of the saves; null without a store or a sign-in. */
    private val saves: SaveQueue? = if (saveStore != null && shownTokens != null) {
        SaveQueue(
            saveStore,
            throwClient,
            shownTokens,
            ::saveTarget,
            elapsedRealtimeNs,
            wallClockMs,
            viewModelScope,
            ioDispatcher,
            onWaitingSaved = { count -> if (_uiState.value.rangeSettings.notifications) notifier.waitingSavesSaved(count) },
            onPut = ::onSavePut,
        )
    } else {
        null
    }

    /** The session's local wind. */
    private val wind = WindSession(windSource, viewModelScope)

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

    /** Tracker of the open aim step; null while it is closed. */
    private var aimTracker: AimTracker? = null

    /** Tracker of the open grip step; null while it is closed. */
    private var gripTracker: GripTracker? = null

    /** Number of steps of the open calibration: 2 with the grip step, 1 for a new aim alone. */
    private var stepCount = 2

    /** Time in ns of the sample of the published readout; null before the first. */
    private var readoutAtNs: Long? = null

    /** Whether a volume-down press that confirmed a calibration step is still held. */
    private var calibrationKeyHeld = false

    /** Whether the aim step shows the camera preview. */
    private var aimPreviewShown = false

    /** Calibration in effect at the press of the throw being recorded. */
    private var throwCalibration = RecordingCalibration(aim = null, grip = null)

    /** Request of the throw sent last; null before the first and after a recording file couldn't be read. */
    private var sentThrow: FrozenThrow? = null

    /** Coroutine that sends [sentThrow]; null before the first send. */
    private var sendJob: Job? = null

    /** The pending read of the saved throws' list or of one saved throw; null when none is pending. */
    private var savedJob: Job? = null

    /** Coroutine of the search for the edge PC; null before the first search. */
    private var searchJob: Job? = null

    /** Route of the last attempt of the throw sent last, which "Send again" uses; null before the first. */
    private var lastTried: Route? = null

    /** Coroutine of the running check of the edge PC's health route; null before the first. */
    private var edgeCheckJob: Job? = null

    /** Coroutine that checks the edge PC again while it doesn't answer on the Auto route; null while none waits. */
    private var edgeRecheckJob: Job? = null

    /** Whether the screen is started, between [onScreenStarted] and [onScreenStopped]. */
    private val screenStarted = MutableStateFlow(false)

    /** What the Auto route knows of its tiers, for the route notification. */
    private var routeWatch = RouteWatch()

    /** Request of the last computed throw, captured or read from a file, which a comparison run replays; null before one. */
    private var comparable: FrozenThrow? = null

    /** Coroutine of the running comparison run or run of reads; null before the first. */
    private var evaluationJob: Job? = null

    /** Number of the last run of the measured comparison's tool. */
    private var runs = 0

    /** Number of the last attempt written to the evaluation file. */
    private var attempts = 0

    /** The throw ID and the attempt's number of the last fresh capture's request; null before one. */
    private var lastLiveAttempt: Pair<String, Int>? = null

    /** The attempt's number of each save's last PUT, by throw ID. */
    private val saveAttempts = mutableMapOf<String, Int>()

    /** Name of the app session's evaluation file. */
    private val evaluationFile = EvaluationCsv.fileName(wallClockMs())

    /** Lock that keeps the writes to the evaluation file one at a time. */
    private val evaluationWrites = Mutex()

    /** Whether the device has a game rotation vector sensor. */
    private val hasRotationSensor =
        recorder.sensors.any { it.stream == MotionStream.GAME_ROTATION_VECTOR && it.details != null }

    init {
        viewModelScope.launch {
            settings.edgeAddress.collect { address -> _uiState.update { it.copy(edgeAddress = address) } }
        }
        viewModelScope.launch {
            settings.rangeSettings.collect { saved -> _uiState.update { it.copy(rangeSettings = saved) } }
        }
        viewModelScope.launch { wind.state.collect { state -> _uiState.update { it.copy(wind = state) } } }
        saves?.let { queue ->
            viewModelScope.launch { queue.summary.collect { summary -> _uiState.update { it.copy(saves = summary) } } }
            queue.deliver()
        }
        onFindEdge()
    }

    /** Arms capture, with a new round when the hole is played and its round is complete. */
    fun onArm() {
        startRoundAfterComplete()
        handle(CaptureEvent.Arm)
    }

    /** Disarms capture. */
    fun onDisarm() = handle(CaptureEvent.Disarm)

    /** Applies [key]; returns true when the key is consumed. Ignores and doesn't consume it while the playback, the settings or the saved throws are open. */
    fun onThrowKey(key: ThrowKey): Boolean {
        val state = _uiState.value
        if (state.playback != null || state.roundPlayback != null || state.settingsOpen || state.saved != null) return false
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

    /**
     * Saves the edge PC's address in [text], or clears it when [text] is blank, and on the Auto route
     * checks the saved address, or has the edge PC searched for again when none is saved; does
     * nothing when [text] is no address.
     */
    fun onEdgeAddressSave(text: String) {
        val address = if (text.isBlank()) "" else EdgeAddress.parse(text)?.toString() ?: return
        viewModelScope.launch {
            saving { settings.setEdgeAddress(address) }
            if (autoRoute()) checkEdge()
        }
    }

    /**
     * Searches the local network for the edge PC, saves the address of the one found in place of
     * the saved address, and then checks the saved address on the Auto route; does nothing while a
     * search runs.
     */
    fun onFindEdge() {
        if (searchJob?.isActive == true) return
        _uiState.update { it.copy(search = SearchState.Searching) }
        searchJob = viewModelScope.launch {
            search()
            if (autoRoute()) checkEdge()
        }
    }

    /** Opens the playback of the computed throw on screen; does nothing without one or while a throw is recorded or finalized. */
    fun onPlaybackOpen() {
        val state = _uiState.value
        val computed = state.send as? SendState.Computed ?: return
        if (state.capture.phase is CapturePhase.Recording || state.capture.phase is CapturePhase.Finalizing) return
        _uiState.update { it.copy(playback = computed, playbackReadMs = null) }
    }

    /** Closes the playback screen, back to the saved throws when it was opened from them. */
    fun onPlaybackClose() = _uiState.update { it.copy(playback = null, playbackReadMs = null) }

    /** Opens the saved throws and reads their list; does nothing without a sign-in or while a throw is recorded or finalized. */
    fun onSavedOpen() {
        val phase = _uiState.value.capture.phase
        if (shownTokens == null || phase is CapturePhase.Recording || phase is CapturePhase.Finalizing) return
        _uiState.update { it.copy(saved = SavedThrowsState(SavedList.Loading)) }
        loadSaved()
    }

    /** Reads the list of the saved throws again; does nothing while they are closed. */
    fun onSavedLoadAgain() {
        if (_uiState.value.saved == null) return
        _uiState.update { state -> state.copy(saved = state.saved?.copy(list = SavedList.Loading, reading = null, readFailure = null)) }
        loadSaved()
    }

    /** Shows more entries of the saved throws' list; does nothing while they are closed. */
    fun onSavedShowMore() =
        _uiState.update { state -> state.copy(saved = state.saved?.let { it.copy(shown = it.shown + SavedThrowsState.PAGE) }) }

    /** Closes the saved throws and abandons a pending read. */
    fun onSavedClose() {
        savedJob?.cancel()
        _uiState.update { it.copy(saved = null) }
    }

    /**
     * Reads the saved throw [throwId] from the server of the route in force and opens its playback,
     * which sends, saves and counts nothing; does nothing while the saved throws are closed.
     */
    fun onSavedThrowOpen(throwId: String) {
        if (_uiState.value.saved == null) return
        readThrows(throwId, listOf(throwId)) { state, throws, readMs -> state.copy(playback = throws.single(), playbackReadMs = readMs) }
    }

    /**
     * Reads the saved throws of the round [roundId] in the list, in the order they were thrown, and plays
     * them throw by throw, which sends, saves and counts nothing; does nothing for a round that isn't in
     * the list.
     */
    fun onSavedRoundOpen(roundId: String) {
        val list = _uiState.value.saved?.list as? SavedList.Loaded ?: return
        val round = savedEntries(list.throws).filterIsInstance<SavedEntry.Round>().firstOrNull { it.roundId == roundId } ?: return
        readThrows(roundId, round.throws.map { it.throwId }) { state, throws, readMs -> state.copy(roundPlayback = RoundPlayback(throws, readMs)) }
    }

    /**
     * Reads the saved throws [throwIds] one after the other in place of any pending read, shown as the
     * read of [reading], and publishes them with the round trips of their reads together through [open],
     * or why one of them couldn't be read.
     */
    private fun readThrows(reading: String, throwIds: List<String>, open: (MainUiState, List<SendState.Computed>, Double) -> MainUiState) {
        savedJob?.cancel()
        _uiState.update { state -> state.copy(saved = state.saved?.copy(reading = reading, readFailure = null)) }
        savedJob = viewModelScope.launch {
            val throws = mutableListOf<SendState.Computed>()
            var readMs = 0.0
            for (throwId in throwIds) {
                val read = readSaved { ResultsApi.resultUrl(it, throwId) }
                val saved = read.reply?.let { ResultsApi.decodeSaved(it.body.decodeToString(), throwId) }
                if (saved == null) {
                    val failure = read.failure ?: SavedFailure(UNREADABLE_SAVED, canLoadAgain = false)
                    _uiState.update { state -> state.copy(saved = state.saved?.copy(reading = null, readFailure = failure)) }
                    return@launch
                }
                val client = saved.client
                throws += SendState.Computed(
                    throwId,
                    saved.result,
                    SendTimings(client.roundTripMs, client.releaseToResultMs, client.requestBytes, client.responseBytes),
                    saved.mode,
                    hole = saved.hole,
                )
                readMs += read.roundTripMs
            }
            _uiState.update { state -> open(state.copy(saved = state.saved?.copy(reading = null)), throws, readMs) }
        }
    }

    /** Reads the list of the newest saved throws in place of any pending read and publishes it. */
    private fun loadSaved() {
        savedJob?.cancel()
        savedJob = viewModelScope.launch {
            val read = readSaved { ResultsApi.listUrl(it) }
            val reply = read.reply
            val throws = reply?.takeIf { it.status == 200 }?.let { ResultsApi.decodeList(it.body.decodeToString()) }
            val list = when {
                throws != null -> SavedList.Loaded(throws, read.roundTripMs)
                else -> SavedList.Failed(read.failure ?: SavedFailure(UNREADABLE_LIST, canLoadAgain = false))
            }
            _uiState.update { state -> state.copy(saved = state.saved?.copy(list = list)) }
        }
    }

    /**
     * Sends a GET to [url] of the server of the route in force with the sign-in token, renewing it
     * once after a 401, and returns its reply and round trip, or the failure of a request that
     * can't be made or is answered with an error.
     */
    private suspend fun readSaved(url: (String) -> String): SavedRead {
        val source = shownTokens ?: return SavedRead(failure = SavedFailure(NO_SIGN_IN, canLoadAgain = false))
        return try {
            val base = saveTarget() ?: return SavedRead(failure = SavedFailure(NO_SERVER, canLoadAgain = false))
            var startNs = elapsedRealtimeNs()
            var reply = throwClient.send("GET", url(base), null, source.token(renew = false))
            if (reply.status == HTTP_UNAUTHORIZED) {
                val renewed = source.token(renew = true)
                startNs = elapsedRealtimeNs()
                reply = throwClient.send("GET", url(base), null, renewed)
            }
            val roundTripMs = (elapsedRealtimeNs() - startNs) / 1e6
            if (reply.status == 200) {
                SavedRead(reply, roundTripMs)
            } else {
                val message = ResultsApi.describe(reply.status, reply.body.decodeToString())
                SavedRead(roundTripMs = roundTripMs, failure = SavedFailure(message, reply.status in RETRYABLE_STATUSES))
            }
        } catch (e: IOException) {
            SavedRead(failure = SavedFailure("${e.javaClass.simpleName}: ${e.message}", canLoadAgain = true))
        } catch (e: SignInRefused) {
            SavedRead(failure = SavedFailure("Sign-in refused: ${e.message}", canLoadAgain = false))
        } catch (e: IllegalArgumentException) {
            SavedRead(failure = SavedFailure(e.message ?: e.toString(), canLoadAgain = false))
        }
    }

    /** Opens the settings screen; does nothing while a throw is recorded or finalized. */
    fun onSettingsOpen() {
        val phase = _uiState.value.capture.phase
        if (phase is CapturePhase.Recording || phase is CapturePhase.Finalizing) return
        _uiState.update { it.copy(settingsOpen = true) }
    }

    /** Closes the settings screen and the sensor readings on it. */
    fun onSettingsClose() = _uiState.update { it.copy(settingsOpen = false, readingsOpen = false) }

    /** Opens the sensor readings on the settings; does nothing while the settings are closed. */
    fun onReadingsOpen() = _uiState.update { it.copy(readingsOpen = it.settingsOpen) }

    /** Closes the sensor readings, back to the settings. */
    fun onReadingsClose() = _uiState.update { it.copy(readingsOpen = false) }

    /**
     * Goes to [place] of the navigation bar, or from the sensor readings back to the settings; does
     * nothing while a throw is recorded or finalized.
     */
    fun onPlaceChange(place: Place) {
        if (throwActive()) return
        onReadingsClose()
        if (place == _uiState.value.place) return
        onSettingsClose()
        onSavedClose()
        when (place) {
            Place.SETTINGS -> onSettingsOpen()
            Place.PLAY -> Unit
            Place.SAVED -> onSavedOpen()
        }
    }

    /**
     * Shows [changed] as the range's settings at once, so a quick next change builds on it, and saves
     * it; checks the edge PC when the Auto route is chosen.
     */
    fun onRangeSettingsChange(changed: RangeSettings) {
        val before = _uiState.value.rangeSettings.route
        _uiState.update { it.copy(rangeSettings = changed) }
        viewModelScope.launch { saving { settings.setRangeSettings(changed) } }
        if (changed.route == Route.AUTO && before != Route.AUTO) checkEdge()
    }

    /** Closes the playback screen and the saved throws, and arms capture for the next throw. */
    fun onNextThrow() {
        onPlaybackClose()
        onSavedClose()
        onArm()
    }

    /** Closes the playback of the throw that completed the hole and disarms a ready capture. */
    fun onFinish() {
        onPlaybackClose()
        onDisarm()
    }

    /**
     * Plays the complete round throw by throw in place of the playback and disarms a ready capture; does
     * nothing before the hole is complete or while a throw is recorded or finalized.
     */
    fun onRoundPlay() {
        if (throwActive() || _uiState.value.hole.round?.completed != true) return
        onFinish()
        _uiState.update { it.copy(roundPlayback = RoundPlayback(it.roundThrows)) }
    }

    /** Closes the round's playback, back to the saved throws when it was opened from them. */
    fun onRoundPlaybackClose() = _uiState.update { it.copy(roundPlayback = null) }

    /**
     * Plays the hole with the next throws while [playing], in the round so far or a first one, and the
     * driving range otherwise; does nothing while a throw is recorded or finalized.
     */
    fun onPlayHole(playing: Boolean) {
        if (throwActive()) return
        if (playing && _uiState.value.hole.round == null) startRound()
        _uiState.update { it.copy(hole = it.hole.copy(playing = playing)) }
    }

    /** Chooses the power mode [mode] for the next throw on the hole; does nothing while a throw is recorded or finalized. */
    fun onHolePowerChange(mode: PowerMode) {
        if (!throwActive()) _uiState.update { it.copy(hole = it.hole.copy(chosenPower = mode)) }
    }

    /**
     * Starts a new round at the tee and abandons a throw of the earlier round that isn't computed; does
     * nothing while a throw is recorded or finalized.
     */
    fun onNewRound() {
        if (throwActive()) return
        if (sentThrow?.roundId != null && _uiState.value.send !is SendState.Computed) {
            sendJob?.cancel()
            sentThrow = null
            _uiState.update { it.copy(send = null) }
        }
        startRound()
    }

    /** Sends the saves that wait on the phone again, by the route in force. */
    fun onRetrySaves() {
        saves?.deliver()
    }

    /**
     * Sends the request of the throw sent last again when its failure allows it
     * ([SendState.Failed.canSendAgain]): to the tier it was tried on last, without a fallback; does
     * nothing otherwise.
     */
    fun onSendAgain() {
        val request = sentThrow ?: return
        val state = _uiState.value.send
        if (state is SendState.Failed && state.canSendAgain) send(request.on(lastTried ?: request.route))
    }

    /**
     * Reads the newest recording file in [store] and sends it like a fresh throw by the saved route;
     * does nothing while the export is off or while that route has no destination.
     */
    fun onSendNewestExport() {
        if (!_uiState.value.exportEnabled || firstRoute(_uiState.value.rangeSettings.route) == null) return
        viewModelScope.launch {
            val (throwId, json) = try {
                withContext(ioDispatcher) {
                    val json = store.newest()
                    RecordingJson.decode(json).recordingId to json
                }
            } catch (e: IOException) {
                unsent(e)
                return@launch
            } catch (e: IllegalArgumentException) {
                unsent(e)
                return@launch
            }
            send(freeze(throwId, json, releaseTimeNs = null))
        }
    }

    /** Sets the label of the throw that the next comparison run replays. */
    fun onEvaluationLabelChange(label: ThrowLabel) =
        _uiState.update { it.copy(evaluation = it.evaluation.copy(label = label)) }

    /** Sets whether the next comparison run's first request goes to the cloud after an idle period. */
    fun onEvaluationAfterIdleChange(afterIdle: Boolean) =
        _uiState.update { it.copy(evaluation = it.evaluation.copy(afterIdle = afterIdle)) }

    /**
     * Replays the frozen request of the last computed throw on the edge PC and on the cloud,
     * one request at a time in the order of [Comparison.schedule], writes a row for each request and
     * checks each computed flight against the run's first. It counts, saves, vibrates and notifies
     * nothing and leaves the throw on screen; does nothing without such a throw or unless
     * [canStartRun].
     */
    fun onCompareLastThrow() {
        val request = comparable ?: return
        if (!canStartRun()) return
        val evaluation = _uiState.value.evaluation
        val plan = Comparison.schedule(evaluation.afterIdle)
        val run = EvaluationRun(++runs, RunKind.COMPARE, request.throwId, evaluation.label, plan.size)
        _uiState.update { it.copy(evaluation = it.evaluation.copy(afterIdle = false, run = run)) }
        evaluationJob = viewModelScope.launch {
            try {
                var reference: ThrowResult? = null
                for (planned in plan) {
                    val target = target(planned.route) ?: break
                    val call = call(throwClient, "POST", target.url, request.body, signed = planned.route == Route.CLOUD)
                    val answer = call.reply?.let { ThrowApi.decode(it.status, it.body.decodeToString(), request.throwId) }
                    val result = (answer as? Answer.Computed)?.result
                    val first = reference ?: result
                    if (reference == null) reference = result
                    val same = if (first != null && result != null) Comparison.sameFlight(first, result) else null
                    val gapM = if (first != null && result != null) Comparison.landingGapM(first, result) else 0.0
                    val row = throwRow(call, answer, request, planned.route, Operation.COMPUTE, run.number, evaluation.label, planned, sameFlight = same)
                    log(row)
                    updateRun(run.number) {
                        it.copy(
                            rows = it.rows + row,
                            flightsDiffering = it.flightsDiffering + if (same == false) 1 else 0,
                            largestGapM = if (same == false) maxOf(it.largestGapM, gapM) else it.largestGapM,
                        )
                    }
                }
            } finally {
                updateRun(run.number) { it.copy(running = false) }
            }
        }
    }

    /**
     * Reads each saved throw of the app session through the edge PC and from the cloud, alternating
     * which goes first as [Comparison.pairRoutes] does, one request at a time, and writes a row for
     * each read; does nothing without a saved throw or a sign-in, or unless [canStartRun].
     */
    fun onTimeReads() {
        val saved = _uiState.value.saves.states.filterValues { it is SaveState.Saved }.keys.toList()
        if (saved.isEmpty() || shownTokens == null || !canStartRun()) return
        val run = EvaluationRun(++runs, RunKind.READS, throwId = null, label = null, planned = saved.size * 2)
        _uiState.update { it.copy(evaluation = it.evaluation.copy(run = run)) }
        evaluationJob = viewModelScope.launch {
            try {
                for ((index, throwId) in saved.withIndex()) {
                    for ((order, route) in Comparison.pairRoutes(index + 1).withIndex()) {
                        val base = (if (route == Route.EDGE) edgeAddress()?.baseUrl else cloud?.baseUrl) ?: return@launch
                        val call = call(throwClient, "GET", ResultsApi.resultUrl(base, throwId), body = null, signed = true)
                        val reply = call.reply
                        val read = reply?.status == HTTP_OK && ResultsApi.decodeSaved(reply.body.decodeToString(), throwId) != null
                        val row = EvaluationRow(
                            run = run.number,
                            timeUtc = EvaluationCsv.time(wallClockMs()),
                            label = null,
                            throwId = throwId,
                            operation = Operation.READ,
                            route = route,
                            pair = index + 1,
                            order = order + 1,
                            attempt = ++attempts,
                            outcome = outcome(call.failure, read),
                            httpStatus = reply?.status,
                            error = call.failure?.javaClass?.simpleName ?: UNREADABLE.takeIf { reply?.status == HTTP_OK && !read },
                            roundTripMs = call.roundTripMs,
                            requestBytes = 0,
                            responseBytes = reply?.body?.size,
                        )
                        log(row)
                        updateRun(run.number) { it.copy(rows = it.rows + row) }
                    }
                }
            } finally {
                updateRun(run.number) { it.copy(running = false) }
            }
        }
    }

    /** Stops the running run of the measured comparison's tool; the rows written so far stay. */
    fun onEvaluationStop() {
        evaluationJob?.cancel()
    }

    /** Turns the local wind [on] or off for the throws sent from now on; the session's wind is looked up once. */
    fun onWindChange(on: Boolean) = if (on) wind.turnOn() else wind.turnOff()

    /** Raises the local wind to [speedMps] m/s for the throws sent from now on, or puts it back to the measured speed for null. */
    fun onWindRaise(speedMps: Double?) = wind.raiseTo(speedMps)

    /** Leaves the local wind off because the player refused the location permission. */
    fun onWindRefused() = wind.turnOff(NoWind.REFUSED)

    /** Clears the calibration and opens its aim step; does nothing while a throw is recorded or finalized. */
    fun onCalibrate() {
        if (!disarmBetweenThrows()) return
        stepCount = 2
        openAimStep()
        _uiState.update { it.copy(aim = null, grip = null, readout = null, calibrationLost = false) }
        publishStep()
    }

    /** Opens the aim step and keeps the grip; does nothing while a throw is recorded or finalized. */
    fun onAimAgain() {
        if (!disarmBetweenThrows()) return
        stepCount = if (_uiState.value.grip == null) 2 else 1
        openAimStep()
        publishStep()
    }

    /** Records whether the aim step shows the camera preview; the aim can be confirmed only while it does. */
    fun onAimPreviewChange(shown: Boolean) {
        aimPreviewShown = shown
        publishStep()
    }

    /** Passes the recorder's newest orientation sample to the open step and the readout; called once per frame. */
    fun onFrame() {
        val sample = recorder.latestRotation()
        if (sample != null) {
            aimTracker?.add(sample)
            gripTracker?.add(sample)
        }
        publishStep()
        publishReadout(sample)
    }

    /**
     * Takes the open step's pose when its tracker allows a confirm, and moves from the aim step to
     * the grip step of a full calibration; does nothing otherwise.
     */
    fun onStepConfirm() {
        val aimStep = aimTracker
        val gripStep = gripTracker
        when {
            aimStep != null -> {
                val aim = aimStep.confirm()?.takeIf { aimPreviewShown } ?: return
                aimTracker = null
                gripTracker = if (stepCount == 2) GripTracker() else null
                readoutAtNs = null
                _uiState.update { it.copy(aim = aim, readout = null) }
            }

            gripStep != null -> {
                val grip = gripStep.confirm() ?: return
                gripTracker = null
                _uiState.update { it.copy(grip = grip) }
            }

            else -> return
        }
        publishStep()
    }

    /** Closes the open step and keeps the poses taken so far. */
    fun onStepCancel() {
        aimTracker = null
        gripTracker = null
        publishStep()
    }

    /**
     * Confirms the open calibration step on the first key-down of a volume-down press; returns true
     * for the press's key-downs and key-up when that press confirmed or tried to confirm a step.
     */
    fun onCalibrationKey(key: ThrowKey): Boolean = when (key) {
        is ThrowKey.Down -> {
            if (key.repeatCount == 0) {
                calibrationKeyHeld = aimTracker != null || gripTracker != null
                if (calibrationKeyHeld) onStepConfirm()
            }
            calibrationKeyHeld
        }

        is ThrowKey.Up -> calibrationKeyHeld.also { calibrationKeyHeld = false }
    }

    /** Starts the recorder and refreshes [MainUiState.eventsWhileStopped]. */
    fun onScreenStarted() {
        screenStarted.value = true
        recorder.start()
        _uiState.update { it.copy(eventsWhileStopped = recorder.eventsWhileStopped) }
    }

    /**
     * Stops the recorder and clears the calibration, whose frame belongs to the stopped session. An
     * open calibration restarts at its aim step; otherwise a cleared calibration is reported as lost.
     */
    fun onScreenStopped() {
        screenStarted.value = false
        recorder.stop()
        val open = aimTracker != null || gripTracker != null
        if (open) {
            stepCount = 2
            openAimStep()
        }
        readoutAtNs = null
        _uiState.update {
            val cleared = it.aim != null || it.grip != null
            it.copy(aim = null, grip = null, readout = null, calibrationLost = it.calibrationLost || (cleared && !open))
        }
        publishStep()
    }

    /** Closes the recorder. */
    override fun onCleared() = recorder.close()

    /** Disarms a ready capture; returns false while a throw is recorded or finalized. */
    private fun disarmBetweenThrows(): Boolean {
        val phase = _uiState.value.capture.phase
        if (phase is CapturePhase.Recording || phase is CapturePhase.Finalizing) return false
        if (phase == CapturePhase.Ready) handle(CaptureEvent.Disarm)
        return true
    }

    /** Opens the aim step with an empty tracker and closes the grip step. */
    private fun openAimStep() {
        aimTracker = AimTracker()
        gripTracker = null
    }

    /** Publishes the state of the open step, or null while none is open. */
    private fun publishStep() {
        val aim = aimTracker
        val grip = gripTracker
        val step = when {
            aim != null -> CalibrationStep(
                StepKind.AIM,
                1,
                stepCount,
                status(aim.status),
                canConfirm(aim.confirm()?.takeIf { aimPreviewShown }),
            )

            grip != null -> CalibrationStep(StepKind.GRIP, 2, 2, status(grip.status), canConfirm(grip.confirm()))
            else -> null
        }
        _uiState.update { it.copy(calibrationStep = step) }
    }

    /** Returns [tracked], or [StepStatus.NO_SENSOR] without a game rotation vector sensor. */
    private fun status(tracked: StepStatus) = if (hasRotationSensor) tracked else StepStatus.NO_SENSOR

    /** Returns true when a confirm would take [pose]. */
    private fun canConfirm(pose: Any?) = hasRotationSensor && pose != null

    /** Publishes the readout of [sample] against the aim at most every [READOUT_PERIOD_NS], or null without either. */
    private fun publishReadout(sample: RotationSample?) {
        val aim = _uiState.value.aim
        if (aim == null || sample == null) {
            readoutAtNs = null
            if (_uiState.value.readout != null) _uiState.update { it.copy(readout = null) }
            return
        }
        val last = readoutAtNs
        if (last != null && sample.timeNs - last < READOUT_PERIOD_NS) return
        readoutAtNs = sample.timeNs
        _uiState.update { it.copy(readout = AimReadout.of(aim, sample)) }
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
        val recording = lastRecording
        val json = lastRecordingJson
        val saved = _uiState.value.rangeSettings
        if (recording != null && recording !== previous && saved.haptics) haptics.releaseRecorded()
        if (recording != null && recording !== previous && json != null && firstRoute(saved.route) != null) {
            send(freeze(recording.recordingId, json, recording.releaseTimeNs))
        }
    }

    /**
     * Returns the request of the throw [throwId] with the recording's JSON text [json] and its key-up
     * time [releaseTimeNs], frozen with the route and the wind in force and, on the range, the saved
     * power mode. On the hole it is played from the round's lie toward the basket in the hole's power
     * mode, in a new round when the last one is complete.
     */
    private fun freeze(throwId: String, json: String, releaseTimeNs: Long?): FrozenThrow {
        startRoundAfterComplete()
        val state = _uiState.value
        val game = state.hole.takeIf { it.playing }
        val round = game?.round
        val mode = game?.power ?: state.rangeSettings.powerMode
        val air = wind.state.value.inForce
        val body = if (round == null) {
            ThrowApi.requestBody(throwId, json, mode, air)
        } else {
            ThrowApi.requestBody(throwId, json, mode, air, round.lieM, round.hole.headingDeg(round.lieM))
        }
        return FrozenThrow(throwId, body.encodeToByteArray(), releaseTimeNs, mode, state.rangeSettings.route, round?.id)
    }

    /** Returns true while a throw is recorded or finalized. */
    private fun throwActive(): Boolean =
        _uiState.value.capture.phase.let { it is CapturePhase.Recording || it is CapturePhase.Finalizing }

    /** Starts a round on the bundled hole at its tee, with the suggested power. */
    private fun startRound() {
        val round = Round(newRoundId(), Hole.FLAT_55)
        _uiState.update { it.copy(hole = it.hole.copy(round = round, chosenPower = null), roundThrows = emptyList()) }
    }

    /** Starts a new round when the hole is played and its round is complete. */
    private fun startRoundAfterComplete() {
        val game = _uiState.value.hole
        if (game.playing && game.round?.completed == true) startRound()
    }

    /**
     * Applies the accepted flight of [request]'s throw, computed as [result], to the round it was played
     * in and returns what it did there; returns null and changes nothing for a throw on the range and
     * for one that counts already.
     */
    private fun play(request: FrozenThrow, result: ThrowResult): HoleThrow? {
        val round = _uiState.value.hole.round?.takeIf { it.id == request.roundId } ?: return null
        val played = round.with(request.throwId, result.flight)
        if (played === round) return null
        _uiState.update { it.copy(hole = it.hole.copy(round = played, chosenPower = null)) }
        return played.last
    }

    /** Runs [save], a write to the settings file, and leaves the saved settings as they were when it fails. */
    private suspend fun saving(save: suspend () -> Unit) {
        try {
            save()
        } catch (_: IOException) {
            // The settings on screen follow the file, which kept its earlier values.
        }
    }

    /** Returns the saved edge address, or null without one. */
    private fun edgeAddress(): EdgeAddress? = EdgeAddress.parse(_uiState.value.edgeAddress)

    /**
     * Returns where a throw on the tier [route] goes: the edge PC's saved address, or the cloud of
     * this build with its sign-in; null when the tier has none, and for [Route.AUTO], which isn't a tier.
     */
    private fun target(route: Route): Target? = when (route) {
        Route.EDGE -> edgeAddress()?.let { Target(it.throwsUrl, it.toString(), edge = it) }
        Route.CLOUD -> cloud?.takeIf { tokens != null }?.let { Target(it.throwsUrl, it.host) }
        Route.AUTO -> null
    }

    /**
     * Returns the tier that a throw on [route] is tried on first; null when the route has no
     * destination. Auto tries a confirmed edge PC, else the cloud, else an unconfirmed edge PC.
     */
    private fun firstRoute(route: Route): Route? = when (route) {
        Route.EDGE, Route.CLOUD -> route.takeIf { target(it) != null }
        Route.AUTO -> when {
            edgeConfirmed() && target(Route.EDGE) != null -> Route.EDGE
            target(Route.CLOUD) != null -> Route.CLOUD
            target(Route.EDGE) != null -> Route.EDGE
            else -> null
        }
    }

    /** Returns true when the edge PC at the saved address answered last. */
    private fun edgeConfirmed(): Boolean {
        val status = _uiState.value.edge
        return status is EdgeStatus.Answering && status.address == edgeAddress()?.toString()
    }

    /** Returns true when the saved route is Auto. */
    private suspend fun autoRoute() = settings.rangeSettings.first().route == Route.AUTO

    /**
     * Searches the local network for the edge PC, saves the address of the one found in place of
     * the saved address and publishes the search's progress and result; returns the address found,
     * or null.
     */
    private suspend fun search(): EdgeAddress? {
        _uiState.update { it.copy(search = SearchState.Searching) }
        var found: EdgeAddress? = null
        val state = try {
            found = edgeFinder.find()
            found?.let { settings.setEdgeAddress(it.toString()) }
            found?.let { SearchState.Found(it.toString()) } ?: SearchState.NotFound
        } catch (e: IOException) {
            SearchState.Failed(e.message ?: e.toString())
        }
        _uiState.update { it.copy(search = state) }
        return found
    }

    /** Checks the edge PC's health route at the saved address, in place of a running check, which may be of an earlier address. */
    private fun checkEdge() {
        edgeCheckJob?.cancel()
        edgeCheckJob = viewModelScope.launch { probeEdge() }
    }

    /**
     * Asks the edge PC at the saved address for its health answer, through [autoEdgeClient], and
     * publishes whether it answers as an edge PC of the API's version. Without an address it has the
     * edge PC searched for again later.
     */
    private suspend fun probeEdge() {
        val address = EdgeAddress.parse(settings.edgeAddress.first())
        if (address == null) {
            recheckEdgeLater()
            return
        }
        val answers = try {
            val reply = autoEdgeClient.send("GET", address.healthUrl, body = null, token = null)
            ThrowApi.isEdgeHealth(reply.status, reply.body.decodeToString())
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        edgeAnswered(address, answers)
    }

    /**
     * Publishes whether the edge PC at [address] [answers], keeping the time it stopped answering,
     * and checks it again later while it doesn't; does nothing when [address] is no longer the saved one.
     */
    private fun edgeAnswered(address: EdgeAddress, answers: Boolean) {
        if (address != edgeAddress()) return
        val now = wallClockMs()
        _uiState.update { state ->
            val before = state.edge
            val status = when {
                answers -> EdgeStatus.Answering(address.toString(), now)
                before is EdgeStatus.NotAnswering && before.address == address.toString() -> before
                else -> EdgeStatus.NotAnswering(address.toString(), now)
            }
            state.copy(edge = status)
        }
        watchRoute(if (answers) RouteEvent.EDGE_ANSWERED else RouteEvent.EDGE_UNREACHABLE)
        if (answers) edgeRecheckJob?.cancel() else recheckEdgeLater()
    }

    /**
     * Applies [event] to [routeWatch] on the Auto route and posts the notice of a change while the
     * notifications are on; on another route it forgets what the Auto route knew.
     */
    private fun watchRoute(event: RouteEvent) {
        val settings = _uiState.value.rangeSettings
        if (settings.route != Route.AUTO) {
            routeWatch = RouteWatch()
            return
        }
        val (next, notice) = routeWatch.after(event)
        routeWatch = next
        if (notice != null && settings.notifications) notifier.routeChanged(notice)
    }

    /**
     * Checks the edge PC again [EDGE_RECHECK_MS] after it stopped answering, or wasn't found, and every
     * [EDGE_RECHECK_MS] after that, while the route is Auto, waiting for the screen to be started:
     * first the saved address, then a search, and the address the search finds.
     */
    private fun recheckEdgeLater() {
        if (edgeRecheckJob?.isActive == true) return
        edgeRecheckJob = viewModelScope.launch {
            while (true) {
                delay(EDGE_RECHECK_MS)
                screenStarted.first { it }
                if (!autoRoute() || edgeConfirmed()) return@launch
                probeEdge()
                if (edgeConfirmed()) return@launch
                if (searchJob?.isActive != true && search() != null) probeEdge()
                if (edgeConfirmed()) return@launch
            }
        }
    }

    /**
     * Sends [request] by its route in place of any pending request and publishes its result while it
     * is still the request sent last; does nothing while the route has no destination. On the Auto
     * route a throw whose edge attempt can't reach the edge PC goes to the cloud once, with the same
     * bytes; an answer of any status ends it.
     */
    private fun send(request: FrozenThrow) {
        val first = firstRoute(request.route) ?: return
        sendJob?.cancel()
        sentThrow = request
        sendJob = viewModelScope.launch {
            var route = first
            var attempt = attempt(request, route)
            val fellBack = request.route == Route.AUTO && route == Route.EDGE && attempt.unreachable &&
                target(Route.CLOUD) != null
            if (fellBack) {
                route = Route.CLOUD
                attempt = attempt(request, route)
            }
            if (sentThrow !== request) return@launch
            lastTried = route
            val state = (attempt.state as? SendState.Computed)
                ?.let { it.copy(fellBack = fellBack, hole = play(request, it.result)) } ?: attempt.state
            // The range's statistics count the throws on the range only.
            _uiState.update {
                it.copy(
                    send = state,
                    stats = if (request.roundId == null) it.stats.counting(state) else it.stats,
                    roundThrows = if (state is SendState.Computed && state.hole != null) it.roundThrows + state else it.roundThrows,
                )
            }
            if (state is SendState.Computed && _uiState.value.rangeSettings.haptics) haptics.resultReady()
            val finishing = (state as? SendState.Computed)?.hole?.takeIf { it.completed }
            if (finishing != null && _uiState.value.rangeSettings.notifications) notifier.holeFinished(finishing.strokes, finishing.hole.par)
            if (state is SendState.Computed && request.route == Route.AUTO && route == Route.CLOUD) watchRoute(RouteEvent.CLOUD_COMPUTED)
            if (state is SendState.Computed) {
                comparable = request
                _uiState.update { it.copy(evaluation = it.evaluation.copy(comparable = request.throwId)) }
            }
            val answerJson = attempt.answerJson
            if (state is SendState.Computed && request.releaseTimeNs != null && answerJson != null) {
                save(request, route, state, answerJson)
            }
        }
    }

    /**
     * Sends [request] once to the tier [route] and returns the outcome, publishing that it is being
     * sent there. The Auto route's edge attempts go through [autoEdgeClient]. On the cloud a 401
     * renews the token once and repeats the request; the round trip is that of the last request,
     * without the sign-in. A 429, 502, 503 or 504 fails with "Send again", as a timeout does,
     * whatever its body. An attempt on the edge PC publishes whether it answered, and a fresh
     * capture's attempt writes its row while the export is on.
     */
    private suspend fun attempt(request: FrozenThrow, route: Route): Attempt {
        val target = target(route)
            ?: return Attempt(SendState.Failed(request.throwId, NO_SERVER, canSendAgain = false), null, unreachable = false)
        _uiState.update { it.copy(send = SendState.Sending(request.throwId, target.label)) }
        val client = if (request.route == Route.AUTO && route == Route.EDGE) autoEdgeClient else throwClient
        val call = call(client, "POST", target.url, request.body, signed = route == Route.CLOUD)
        val reply = call.reply
        val text = reply?.body?.decodeToString()
        val answer = if (reply != null && text != null) ThrowApi.decode(reply.status, text, request.throwId) else null
        val attempt = if (reply == null || text == null || answer == null) {
            val failure = call.failure
            val message = when (failure) {
                is IOException -> "${failure.javaClass.simpleName}: ${failure.message}"
                is SignInRefused -> "Sign-in refused: ${failure.message}"
                else -> failure?.message ?: failure.toString()
            }
            val unreachable = failure is IOException
            Attempt(SendState.Failed(request.throwId, message, canSendAgain = unreachable), null, unreachable)
        } else if (reply.status in RETRYABLE_STATUSES) {
            val reason = if (answer is Answer.Refused) "${answer.kind}: ${answer.reason}" else text.trim().take(QUOTED_CHARS)
            Attempt(SendState.Failed(request.throwId, "HTTP ${reply.status} $reason", canSendAgain = true), text, unreachable = false)
        } else {
            val state = when (answer) {
                is Answer.Computed -> SendState.Computed(
                    request.throwId,
                    answer.result,
                    SendTimings(
                        roundTripMs = call.roundTripMs,
                        releaseToResultMs = request.releaseTimeNs?.let { (call.endNs - it) / 1e6 },
                        requestBytes = request.body.size,
                        responseBytes = reply.body.size,
                    ),
                    request.mode,
                )

                is Answer.Refused -> SendState.Refused(request.throwId, answer.kind, answer.reason)
                is Answer.Unreadable -> SendState.Failed(request.throwId, answer.message, canSendAgain = false)
            }
            Attempt(state, text, unreachable = false)
        }
        target.edge?.let { edgeAnswered(it, answers = !attempt.unreachable) }
        if (request.releaseTimeNs != null && _uiState.value.exportEnabled) {
            val retryOf = lastLiveAttempt?.takeIf { it.first == request.throwId }?.second
            val releaseToResultMs = (attempt.state as? SendState.Computed)?.timings?.releaseToResultMs
            val row = throwRow(call, answer, request, route, Operation.LIVE, retryOf = retryOf, releaseToResultMs = releaseToResultMs)
            lastLiveAttempt = request.throwId to row.attempt
            log(row)
        }
        return attempt
    }

    /**
     * Sends a request with [method] and [body] to [url] through [client], with the sign-in token when
     * [signed] is true, renewed once after a 401 and the request repeated, and returns its [Call]:
     * the reply, or the failure that ended it without one. The round trip leaves out the sign-in.
     */
    private suspend fun call(client: ThrowClient, method: String, url: String, body: ByteArray?, signed: Boolean): Call {
        var startNs = elapsedRealtimeNs()
        return try {
            var token = if (signed) shownTokens?.token(renew = false) else null
            startNs = elapsedRealtimeNs()
            var reply = client.send(method, url, body, token)
            if (reply.status == HTTP_UNAUTHORIZED && token != null) {
                token = shownTokens?.token(renew = true)
                startNs = elapsedRealtimeNs()
                reply = client.send(method, url, body, token)
            }
            Call(reply, failure = null, startNs, elapsedRealtimeNs())
        } catch (e: IOException) {
            Call(reply = null, e, startNs, elapsedRealtimeNs())
        } catch (e: SignInRefused) {
            Call(reply = null, e, startNs, elapsedRealtimeNs())
        } catch (e: IllegalArgumentException) {
            Call(reply = null, e, startNs, elapsedRealtimeNs())
        }
    }

    /**
     * Returns the row of the throw request [call] of [request] by [route], with its decoded [answer],
     * as the [operation] of the run [run] with [label] at its [planned] place, repeating the attempt
     * [retryOf], with the key-up-to-result time [releaseToResultMs] and the flight check [sameFlight].
     */
    private fun throwRow(
        call: Call,
        answer: Answer?,
        request: FrozenThrow,
        route: Route,
        operation: Operation,
        run: Int? = null,
        label: ThrowLabel? = null,
        planned: PlannedRequest? = null,
        retryOf: Int? = null,
        releaseToResultMs: Double? = null,
        sameFlight: Boolean? = null,
    ): EvaluationRow {
        val result = (answer as? Answer.Computed)?.result
        return EvaluationRow(
            run = run,
            timeUtc = EvaluationCsv.time(wallClockMs()),
            label = label,
            throwId = request.throwId,
            operation = operation,
            route = route,
            tier = result?.tier,
            mode = request.mode,
            pair = planned?.pair,
            order = planned?.order,
            state = planned?.state,
            attempt = ++attempts,
            retryOf = retryOf,
            outcome = outcome(call.failure, succeeded = result != null),
            httpStatus = call.reply?.status,
            error = call.failure?.javaClass?.simpleName ?: when (answer) {
                is Answer.Refused -> answer.kind
                is Answer.Unreadable -> UNREADABLE
                else -> null
            },
            roundTripMs = call.roundTripMs,
            releaseToResultMs = releaseToResultMs,
            motionMs = result?.timings?.motionMs,
            flightMs = result?.timings?.flightMs,
            totalMs = result?.timings?.totalMs,
            requestBytes = request.body.size,
            responseBytes = call.reply?.body?.size,
            sameFlight = sameFlight,
        )
    }

    /** Returns how a request ended: [Outcome.OK] when it [succeeded], [Outcome.TIMEOUT] when [failure] is a timeout, and [Outcome.FAILED] otherwise. */
    private fun outcome(failure: Exception?, succeeded: Boolean) = when {
        succeeded -> Outcome.OK
        failure is InterruptedIOException -> Outcome.TIMEOUT
        else -> Outcome.FAILED
    }

    /** Writes a row for the PUT [put] of a save while the export is on, linked to the save's previous PUT. */
    private fun onSavePut(put: SavePut) {
        if (!_uiState.value.exportEnabled) return
        val row = EvaluationRow(
            run = null,
            timeUtc = EvaluationCsv.time(wallClockMs()),
            label = null,
            throwId = put.throwId,
            operation = Operation.SAVE,
            route = if (put.baseUrl == cloud?.baseUrl) Route.CLOUD else Route.EDGE,
            attempt = ++attempts,
            retryOf = saveAttempts[put.throwId],
            outcome = outcome(put.failure, put.stored),
            httpStatus = put.status,
            error = put.failure?.javaClass?.simpleName ?: UNREADABLE.takeIf { put.status == HTTP_OK && !put.stored },
            roundTripMs = put.roundTripMs,
            requestBytes = put.requestBytes,
            responseBytes = put.responseBytes,
        )
        saveAttempts[put.throwId] = row.attempt
        log(row)
    }

    /** Appends [row] to the app session's evaluation file on [ioDispatcher] and publishes the file's path or the write's failure. */
    private fun log(row: EvaluationRow) {
        val log = evaluationLog ?: return
        val line = EvaluationCsv.line(row)
        viewModelScope.launch {
            val (path, failure) = withContext(ioDispatcher) {
                evaluationWrites.withLock {
                    try {
                        log.append(evaluationFile, EvaluationCsv.HEADER, listOf(line)) to null
                    } catch (e: IOException) {
                        null to (e.message ?: e.toString())
                    }
                }
            }
            _uiState.update { it.copy(evaluation = it.evaluation.copy(file = path ?: it.evaluation.file, fileFailure = failure)) }
        }
    }

    /** Publishes the run on screen through [change] while it is the run [number]. */
    private fun updateRun(number: Int, change: (EvaluationRun) -> EvaluationRun) = _uiState.update { state ->
        val run = state.evaluation.run?.takeIf { it.number == number } ?: return@update state
        state.copy(evaluation = state.evaluation.copy(run = change(run)))
    }

    /**
     * Returns true when a run of the measured comparison's tool can start, after disarming a ready
     * capture: with the export on, a destination on both tiers, no run running and no throw
     * recorded or finalized.
     */
    private fun canStartRun(): Boolean {
        if (!_uiState.value.exportEnabled || evaluationJob?.isActive == true) return false
        if (target(Route.EDGE) == null || target(Route.CLOUD) == null) return false
        return disarmBetweenThrows()
    }

    /** Saves the computed throw [computed] of [request], computed on the tier [route], with the throw API's answer [answerJson] verbatim. */
    private fun save(request: FrozenThrow, route: Route, computed: SendState.Computed, answerJson: String) {
        val queue = saves ?: return
        val timings = computed.timings
        val client = SaveClient(
            appVersion = app.versionName,
            route = route,
            roundTripMs = timings.roundTripMs,
            releaseToResultMs = timings.releaseToResultMs,
            requestBytes = timings.requestBytes,
            responseBytes = timings.responseBytes,
        )
        val body = ResultsApi.saveBody(request.throwId, sessionId, request.mode, client, answerJson, computed.hole)
        queue.enqueue(request.throwId, body)
    }

    /**
     * Returns the base URL of the results routes by the saved route: the edge PC's saved address, or
     * the cloud; on the Auto route the edge PC while it answers, else the cloud. Null without one.
     */
    private suspend fun saveTarget(): String? {
        val edge = EdgeAddress.parse(settings.edgeAddress.first())
        return when (settings.rangeSettings.first().route) {
            Route.EDGE -> edge?.baseUrl
            Route.CLOUD -> cloud?.baseUrl
            Route.AUTO -> {
                val status = _uiState.value.edge
                val answers = status is EdgeStatus.Answering && status.address == edge?.toString()
                if (answers) edge?.baseUrl else cloud?.baseUrl ?: edge?.baseUrl
            }
        }
    }

    /** Returns these statistics with [state] counted when it is a computed throw. */
    private fun RangeStats.counting(state: SendState) =
        if (state is SendState.Computed) with(state.throwId, state.mode, state.result.flight.distanceM) else this

    /** Abandons the pending request and publishes that a recording file couldn't be sent because of [error]. */
    private fun unsent(error: Exception) {
        sendJob?.cancel()
        sentThrow = null
        val message = error.message ?: error.toString()
        _uiState.update { it.copy(send = SendState.Failed(throwId = null, message = message, canSendAgain = false)) }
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
                throwCalibration = currentCalibration()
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
     * Finishes the recorder's gesture, stores its recording, with the calibration in effect at the
     * press, and the recording's JSON text for [captured] and returns its summary.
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
            calibration = throwCalibration,
        )
        val json = RecordingJson.encode(recording)
        lastRecording = recording
        lastRecordingJson = json
        return RecordingSummary.of(recording, samples, json.encodeToByteArray().size)
    }

    /** Returns the calibration in effect, as a recording holds it. */
    private fun currentCalibration(): RecordingCalibration {
        val state = _uiState.value
        return RecordingCalibration(
            aim = state.aim?.let { AimRecord(it.headingDeg, it.elevationDeg, it.takenAtNs) },
            grip = state.grip?.let { GripRecord(it.x, it.y, it.z, it.w, it.takenAtNs) },
        )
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

    /**
     * The frozen request of one throw: its [throwId], the request [body], the recording's key-up
     * time [releaseTimeNs] in ns (elapsedRealtimeNanos base), null for a recording read from a file,
     * the power [mode] of its knots, the [route] it is sent by, and the ID [roundId] of the round it is
     * played in, null on the range.
     */
    private class FrozenThrow(
        val throwId: String,
        val body: ByteArray,
        val releaseTimeNs: Long?,
        val mode: PowerMode,
        val route: Route,
        val roundId: String?,
    ) {
        /** Returns this request on the route [other], with the same throw ID and bytes. */
        fun on(other: Route) = FrozenThrow(throwId, body, releaseTimeNs, mode, other, roundId)
    }

    /**
     * The outcome of one attempt of a throw: the [state] to publish, the answer's text [answerJson]
     * when the server answered, and whether the server couldn't be reached ([unreachable]).
     */
    private class Attempt(val state: SendState, val answerJson: String?, val unreachable: Boolean)

    /** Where a request goes: the throw endpoint's [url], the [label] the screen shows for it, and the edge PC's address [edge], null for the cloud. */
    private class Target(val url: String, val label: String, val edge: EdgeAddress? = null)

    /**
     * A request's [reply], or the [failure] that ended it without one, with the times in ns of the
     * last request's start [startNs] and of its end [endNs] (elapsedRealtimeNanos base).
     */
    private class Call(val reply: HttpReply?, val failure: Exception?, val startNs: Long, val endNs: Long) {
        /** Time in ms from the start to the end. */
        val roundTripMs: Double get() = (endNs - startNs) / 1e6
    }

    private companion object {
        /** HTTP status of a request without a valid sign-in token. */
        const val HTTP_UNAUTHORIZED = 401

        /** HTTP status of an answered request. */
        const val HTTP_OK = 200

        /** The error of an evaluation row whose answer can't be read. */
        const val UNREADABLE = "unreadable"

        /** HTTP statuses of a request that may succeed when it is sent again, whatever the answer's body. */
        val RETRYABLE_STATUSES = setOf(429, 502, 503, 504)

        /** The failure of a saved list whose answer can't be read. */
        const val UNREADABLE_LIST = "The list of the saved throws can't be read"

        /** The failure of a saved throw whose stored body can't be read. */
        const val UNREADABLE_SAVED = "The saved throw can't be read"

        /** The failure of a read without a sign-in. */
        const val NO_SIGN_IN = "This build has no cloud to sign in to"

        /** The failure of a read on a route without a server. */
        const val NO_SERVER = "The route in force has no server: save the edge PC's address or choose Cloud"

        /** Longest part in characters of an answer's body that a failure quotes. */
        const val QUOTED_CHARS = 120

        /** Time in ms between two checks of an edge PC that doesn't answer on the Auto route. */
        const val EDGE_RECHECK_MS = 60_000L

        /** Time in ms allowed for the last tail samples to be delivered. */
        const val TAIL_DELIVERY_MS = 50L

        /** Shortest time in ns between two published readouts. */
        const val READOUT_PERIOD_NS = 100_000_000L
    }
}
