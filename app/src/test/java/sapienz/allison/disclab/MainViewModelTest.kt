package sapienz.allison.disclab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import sapienz.allison.disclab.calibration.AimReadout
import sapienz.allison.disclab.calibration.CalibrationStep
import sapienz.allison.disclab.calibration.StepKind
import sapienz.allison.disclab.calibration.StepStatus
import sapienz.allison.disclab.calibration.mockOrientation
import sapienz.allison.disclab.calibration.mockPose
import sapienz.allison.disclab.capture.AimRecord
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CaptureMachine.MAX_HOLD_MS
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.GripRecord
import sapienz.allison.disclab.capture.MOCK_OFFSET_NS
import sapienz.allison.disclab.capture.MOCK_PRESS_MS
import sapienz.allison.disclab.capture.MOCK_PRESS_NS
import sapienz.allison.disclab.capture.MOCK_RELEASE_MS
import sapienz.allison.disclab.capture.MOCK_RELEASE_NS
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.RecordingCalibration
import sapienz.allison.disclab.capture.RecordingJson
import sapienz.allison.disclab.capture.RotationSample
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.capture.ThrowOutcome
import sapienz.allison.disclab.capture.mockRecording
import sapienz.allison.disclab.capture.mockSamples
import sapienz.allison.disclab.capture.mockSensors
import sapienz.allison.disclab.evaluation.Operation
import sapienz.allison.disclab.evaluation.Outcome
import sapienz.allison.disclab.evaluation.RouteFigures
import sapienz.allison.disclab.evaluation.RunKind
import sapienz.allison.disclab.evaluation.RunState
import sapienz.allison.disclab.evaluation.ThrowLabel
import sapienz.allison.disclab.network.CloudConfig
import sapienz.allison.disclab.hole.Hole
import sapienz.allison.disclab.hole.HoleThrow
import sapienz.allison.disclab.network.EdgeAddress
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.ResultsApi
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.network.SaveClient
import sapienz.allison.disclab.network.SignInRefused
import sapienz.allison.disclab.network.SignInUnavailable
import sapienz.allison.disclab.network.ThrowApi
import sapienz.allison.disclab.notices.RouteNotice
import sapienz.allison.disclab.range.ModeStats
import sapienz.allison.disclab.saves.SaveState
import sapienz.allison.disclab.saves.SavedFailure
import sapienz.allison.disclab.saves.SavedList
import sapienz.allison.disclab.saves.StoredSave
import sapienz.allison.disclab.settings.RangeSettings
import sapienz.allison.disclab.settings.SpeedUnit
import sapienz.allison.disclab.wind.NoWind
import sapienz.allison.disclab.wind.Wind
import sapienz.allison.disclab.wind.WindResult
import sapienz.allison.disclab.wind.WindState
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.Locale

/** Tests [MainViewModel] with a [FakeRecorder]; key times are arbitrary ms values. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val app = AppInfo(versionName = "1.0", versionCode = 1)
    private val device = DeviceInfo(manufacturer = "Test", model = "Phone", androidRelease = "16", sdkInt = 36)

    /** Time in ms from a release to the end of the tail timer. */
    private val tailTimerMs = 250L

    private val MainViewModel.capture get() = uiState.value.capture

    private fun viewModel(
        recorder: FakeRecorder = FakeRecorder(),
        store: FakeStore = FakeStore(),
        settings: FakeSettings = FakeSettings(),
        client: FakeThrowClient = FakeThrowClient(),
        clockNs: () -> Long = { 0L },
        newRecordingId: () -> String = { "mock-id" },
        finder: FakeEdgeFinder = FakeEdgeFinder(),
        haptics: FakeHaptics = FakeHaptics(),
        notifier: FakeNotifier = FakeNotifier(),
        cloud: CloudConfig? = null,
        tokens: FakeTokens? = null,
        saveStore: FakeSaveStore? = null,
        autoEdgeClient: FakeThrowClient = client,
        evaluationLog: FakeEvaluationLog? = null,
        windSource: FakeWindSource = FakeWindSource(),
        newRoundId: () -> String = { "round-1" },
        wallClockMs: () -> Long = { 0L },
    ) = MainViewModel(
        recorder = recorder,
        store = store,
        settings = settings,
        throwClient = client,
        edgeFinder = finder,
        haptics = haptics,
        notifier = notifier,
        app = app,
        device = device,
        elapsedRealtimeNs = clockNs,
        cloud = cloud,
        tokens = tokens,
        saveStore = saveStore,
        sessionId = "session-1",
        newRecordingId = newRecordingId,
        wallClockMs = wallClockMs,
        ioDispatcher = UnconfinedTestDispatcher(),
        autoEdgeClient = autoEdgeClient,
        evaluationLog = evaluationLog,
        windSource = windSource,
        newRoundId = newRoundId,
    )

    /** Address of the mock edge PC. */
    private val edge = "10.0.2.2:8000"

    private val MainViewModel.send get() = uiState.value.send

    /** Returns the throw API's answer to the computed throw [throwId]. */
    private fun computedAnswer(throwId: String) = """
        {"apiVersion":1,"throwId":"$throwId","tier":"edge",
         "release":{"alpha":0.0,"peakSpeedMps":4.37,"virtualSpeedMps":21.247,"directionVsAimDeg":8.0,
          "launchAngleDeg":14.0,"bankVsGripDeg":-21.5,"discLaunchAngleDeg":5.6,"discBankDeg":-10.75,"spinRadS":-62.0},
         "flight":{"distanceM":17.906,"flightTimeS":1.0557,"maxHeightM":1.912,
          "samples":[[0.0,0.0,0.0,1.0],[0.5,8.4,1.2,1.9],[1.0557,17.732,2.492,0.0]]},
         "timings":{"motionMs":3.73,"flightMs":0.8,"totalMs":5.72}}
    """.trimIndent()

    /** Arms capture and sends the press and the release of the mock throw. */
    private fun MainViewModel.throwOnce() {
        onArm()
        onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
    }

    /** Recorder with mock accelerometer samples every 10 ms around the mock throw. */
    private fun recorderWithSamples() = FakeRecorder().apply {
        offsetNs = MOCK_OFFSET_NS
        samples = listOf(
            mockSamples(
                MotionStream.ACCELEROMETER,
                fromNs = MOCK_PRESS_NS - 1_000_000_000,
                toNs = MOCK_RELEASE_NS + 250_000_000,
                periodNs = 10_000_000,
            ),
        )
    }

    /** Recorder with an accelerometer and a game rotation vector. */
    private fun calibratingRecorder() = FakeRecorder(MotionStream.ACCELEROMETER, MotionStream.GAME_ROTATION_VECTOR)

    /** Gives [recorder] the sample [poseAt] returns every 10 ms from [fromMs] through [toMs], with a frame after each. */
    private fun MainViewModel.frames(recorder: FakeRecorder, fromMs: Long, toMs: Long, poseAt: (Long) -> RotationSample) {
        for (t in fromMs..toMs step 10) {
            recorder.rotation = poseAt(t)
            onFrame()
        }
    }

    private val MainViewModel.step get() = uiState.value.calibrationStep

    /** Takes a full calibration: the aim at [headingDeg] from 0 to 500 ms, and a grip tilted 35 degrees from 1000 to 1500 ms. */
    private fun MainViewModel.calibrate(recorder: FakeRecorder, headingDeg: Double = 120.0) {
        onCalibrate()
        onAimPreviewChange(true)
        frames(recorder, 0, 500) { mockPose(headingDeg, timeMs = it) }
        onStepConfirm()
        frames(recorder, 1_000, 1_500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }
        onStepConfirm()
    }

    @Test
    fun calibratingOpensTheAimStepAndDisarmsCapture() {
        val viewModel = viewModel(calibratingRecorder())
        viewModel.onArm()

        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)

        assertEquals(CapturePhase.Idle, viewModel.capture.phase)
        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.WAITING), viewModel.step)
    }

    @Test
    fun calibratingIsIgnoredWhileAThrowIsRecorded() {
        val viewModel = viewModel(calibratingRecorder())
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))

        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.onAimAgain()

        assertTrue(viewModel.capture.phase is CapturePhase.Recording)
        assertNull(viewModel.step)
    }

    @Test
    fun aFullCalibrationTakesTheAimThenTheGrip() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 500) { mockPose(120.0, timeMs = it) }
        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.READY, canConfirm = true), viewModel.step)

        viewModel.onStepConfirm()

        assertEquals(CalibrationStep(StepKind.GRIP, 2, 2, StepStatus.WAITING), viewModel.step)
        assertEquals(120.0, viewModel.uiState.value.aim!!.headingDeg, 1e-3)
        viewModel.frames(recorder, 1_000, 1_500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }
        assertEquals(CalibrationStep(StepKind.GRIP, 2, 2, StepStatus.READY, canConfirm = true), viewModel.step)

        viewModel.onStepConfirm()

        val state = viewModel.uiState.value
        assertNull(state.calibrationStep)
        assertEquals(120.0, state.aim!!.headingDeg, 1e-3)
        assertEquals(35.0, state.grip!!.screenTiltDeg, 1e-3)
        assertEquals(1_500_000_000L, state.grip!!.takenAtNs)
    }

    @Test
    fun aConfirmBeforeThePoseIsSteadyChangesNothing() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 200) { mockPose(120.0, timeMs = it) }

        viewModel.onStepConfirm()

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.UNSTEADY), viewModel.step)
        assertNull(viewModel.uiState.value.aim)
    }

    @Test
    fun aPhoneLyingFlatIsAskedToStandUpForTheAim() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 1000) { RotationSample(it * 1_000_000, 0f, 0f, 0f, 1f) }

        viewModel.onStepConfirm()

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.NOT_UPRIGHT), viewModel.step)
        assertNull(viewModel.uiState.value.aim)
    }

    @Test
    fun cancellingTheGripStepKeepsTheAim() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 500) { mockPose(120.0, timeMs = it) }
        viewModel.onStepConfirm()

        viewModel.onStepCancel()

        assertNull(viewModel.step)
        assertEquals(120.0, viewModel.uiState.value.aim!!.headingDeg, 1e-3)
        assertNull(viewModel.uiState.value.grip)
    }

    @Test
    fun aimingAgainTakesOneStepAndKeepsTheGrip() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)
        val grip = viewModel.uiState.value.grip

        viewModel.onAimAgain()
        assertEquals(CalibrationStep(StepKind.AIM, 1, 1, StepStatus.WAITING), viewModel.step)
        viewModel.frames(recorder, 2_000, 2_500) { mockPose(60.0, timeMs = it) }
        viewModel.onStepConfirm()

        assertNull(viewModel.step)
        assertEquals(60.0, viewModel.uiState.value.aim!!.headingDeg, 1e-3)
        assertSame(grip, viewModel.uiState.value.grip)
    }

    @Test
    fun calibratingAgainClearsTheCalibration() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)

        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.WAITING), viewModel.step)
        assertNull(viewModel.uiState.value.aim)
        assertNull(viewModel.uiState.value.grip)
    }

    @Test
    fun stoppingTheScreenClearsTheCalibrationAndSaysSo() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)
        viewModel.frames(recorder, 2_000, 2_000) { mockPose(120.0, timeMs = it) }
        assertTrue(viewModel.uiState.value.readout != null)

        viewModel.onScreenStopped()

        val state = viewModel.uiState.value
        assertNull(state.aim)
        assertNull(state.grip)
        assertNull(state.readout)
        assertNull(state.calibrationStep)
        assertTrue(state.calibrationLost)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        assertFalse(viewModel.uiState.value.calibrationLost)
    }

    @Test
    fun stoppingTheScreenDuringTheGripStepRestartsAtTheAim() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 500) { mockPose(120.0, timeMs = it) }
        viewModel.onStepConfirm()

        viewModel.onScreenStopped()

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.WAITING), viewModel.step)
        assertNull(viewModel.uiState.value.aim)
        assertFalse(viewModel.uiState.value.calibrationLost)
    }

    @Test
    fun volumeDownConfirmsTheOpenStepAndIsConsumedUntilReleased() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 500) { mockPose(120.0, timeMs = it) }

        assertTrue(viewModel.onCalibrationKey(ThrowKey.Down(1_000, repeatCount = 0)))
        assertEquals(StepKind.GRIP, viewModel.step!!.kind)
        viewModel.frames(recorder, 1_000, 1_500) { mockOrientation(tiltDeg = 35.0, timeMs = it) }
        // A repeat of the same press doesn't confirm the grip.
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Down(1_600, repeatCount = 1)))
        assertEquals(StepKind.GRIP, viewModel.step!!.kind)
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Up(1_700, canceled = false)))

        assertTrue(viewModel.onCalibrationKey(ThrowKey.Down(1_800, repeatCount = 0)))
        assertNull(viewModel.step)
        assertEquals(35.0, viewModel.uiState.value.grip!!.screenTiltDeg, 1e-3)
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Up(1_900, canceled = false)))

        assertFalse(viewModel.onCalibrationKey(ThrowKey.Down(2_000, repeatCount = 0)))
        assertFalse(viewModel.onCalibrationKey(ThrowKey.Up(2_100, canceled = false)))
    }

    @Test
    fun volumeDownOnAnUnsteadyStepIsConsumedWithoutAConfirm() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 200) { mockPose(120.0, timeMs = it) }

        assertTrue(viewModel.onCalibrationKey(ThrowKey.Down(1_000, repeatCount = 0)))
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Up(1_100, canceled = false)))

        assertEquals(StepKind.AIM, viewModel.step!!.kind)
        assertNull(viewModel.uiState.value.aim)
    }

    @Test
    fun theAimIsNotConfirmedWithoutACameraPreview() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onCalibrate()
        viewModel.frames(recorder, 0, 500) { mockPose(120.0, timeMs = it) }
        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.READY, canConfirm = false), viewModel.step)

        viewModel.onStepConfirm()
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Down(1_000, repeatCount = 0)))
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Up(1_100, canceled = false)))

        assertEquals(StepKind.AIM, viewModel.step!!.kind)
        assertNull(viewModel.uiState.value.aim)
        viewModel.onAimPreviewChange(true)
        assertTrue(viewModel.step!!.canConfirm)
        assertTrue(viewModel.onCalibrationKey(ThrowKey.Down(1_200, repeatCount = 0)))
        assertEquals(120.0, viewModel.uiState.value.aim!!.headingDeg, 1e-3)
    }

    @Test
    fun aimingAgainWithoutAGripTakesBothSteps() {
        val viewModel = viewModel(calibratingRecorder())

        viewModel.onAimAgain()

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.WAITING), viewModel.step)
    }

    @Test
    fun stoppingTheScreenDuringANewAimRestartsAFullCalibration() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)
        viewModel.onAimAgain()

        viewModel.onScreenStopped()

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.WAITING), viewModel.step)
        assertNull(viewModel.uiState.value.grip)
    }

    @Test
    fun stoppingTheScreenWithoutACalibrationReportsNothingLost() {
        val viewModel = viewModel(calibratingRecorder())

        viewModel.onScreenStopped()

        assertFalse(viewModel.uiState.value.calibrationLost)
    }

    @Test
    fun theReadoutAsksForANewAimAfterTwoAndAHalfMinutes() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)

        viewModel.frames(recorder, 500 + 149_900, 500 + 149_900) { mockPose(120.0, timeMs = it) }
        assertFalse(viewModel.uiState.value.readout!!.refreshDue)
        viewModel.frames(recorder, 500 + 150_000, 500 + 150_000) { mockPose(120.0, timeMs = it) }
        assertTrue(viewModel.uiState.value.readout!!.refreshDue)
    }

    @Test
    fun withoutARotationSensorTheStepSaysSo() {
        val viewModel = viewModel()

        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.onFrame()

        assertEquals(CalibrationStep(StepKind.AIM, 1, 2, StepStatus.NO_SENSOR), viewModel.step)
    }

    @Test
    fun theReadoutComparesTheCameraWithTheAim() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)

        viewModel.frames(recorder, 2_000, 2_000) { mockPose(140.0, timeMs = it) }
        assertEquals(20.0, viewModel.uiState.value.readout!!.headingDeg!!, 1e-3)
        viewModel.frames(recorder, 2_100, 2_100) { mockPose(100.0, timeMs = it) }
        assertEquals(-20.0, viewModel.uiState.value.readout!!.headingDeg!!, 1e-3)
        viewModel.frames(recorder, 2_200, 2_200) { RotationSample(it * 1_000_000, 0f, 0f, 0f, 1f) }
        assertNull(viewModel.uiState.value.readout!!.headingDeg)
    }

    @Test
    fun theReadoutIsPublishedAtMostEveryTenthOfASecond() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)
        viewModel.frames(recorder, 2_000, 2_000) { mockPose(120.0, timeMs = it) }

        viewModel.frames(recorder, 2_050, 2_050) { mockPose(130.0, timeMs = it) }
        assertEquals(0.0, viewModel.uiState.value.readout!!.headingDeg!!, 1e-3)
        viewModel.frames(recorder, 2_100, 2_100) { mockPose(130.0, timeMs = it) }
        assertEquals(10.0, viewModel.uiState.value.readout!!.headingDeg!!, 1e-3)
    }

    @Test
    fun theReadoutAsksForANewAimAtTheRefreshAge() {
        val recorder = calibratingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)
        val refreshMs = AimReadout.REFRESH_NS / 1_000_000
        // Takes the aim's time from the step: the end of its steady window at 500 ms.
        viewModel.frames(recorder, 500 + refreshMs - 1_000, 500 + refreshMs - 1_000) { mockPose(120.0, timeMs = it) }
        assertEquals(refreshMs / 1_000 - 1, viewModel.uiState.value.readout!!.ageS)
        assertFalse(viewModel.uiState.value.readout!!.refreshDue)

        viewModel.frames(recorder, 500 + refreshMs, 500 + refreshMs) { mockPose(120.0, timeMs = it) }

        assertTrue(viewModel.uiState.value.readout!!.refreshDue)
    }

    @Test
    fun startsIdleWithNoThrowsAndListsTheSensors() {
        val recorder = FakeRecorder()
        val viewModel = viewModel(recorder)
        val state = viewModel.uiState.value

        assertEquals(CaptureState(), state.capture)
        assertEquals("Test Phone", state.deviceModel)
        assertEquals(recorder.sensors, state.sensors)
        assertNull(state.lastRecording)
        assertNull(viewModel.lastRecording)
    }

    @Test
    fun theRecorderRunsWhileTheScreenIsVisible() {
        val recorder = FakeRecorder()
        val viewModel = viewModel(recorder)

        recorder.eventsWhileStopped = 3
        viewModel.onScreenStarted()
        viewModel.onScreenStopped()

        assertEquals(listOf("start", "stop"), recorder.calls)
        assertEquals(3, viewModel.uiState.value.eventsWhileStopped)
    }

    @Test
    fun aReleaseStartsTheTailAndTheThrowIsCapturedWhenItEnds() = runTest {
        val recorder = FakeRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onArm()

        viewModel.onThrowKey(ThrowKey.Down(1_000, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Down(1_500, repeatCount = 1))
        viewModel.onThrowKey(ThrowKey.Up(1_600, canceled = false))

        assertEquals(CapturePhase.Finalizing(1_000, 1_600), viewModel.capture.phase)
        assertNull(viewModel.capture.lastThrow)
        assertEquals(listOf("offset", "begin"), recorder.calls)

        advanceTimeBy(tailTimerMs - 1)
        runCurrent()
        assertEquals(CapturePhase.Finalizing(1_000, 1_600), viewModel.capture.phase)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
        assertEquals(ThrowOutcome.Captured(1_000, 1_600), viewModel.capture.lastThrow)
        assertEquals(listOf("offset", "begin", "finish"), recorder.calls)
    }

    @Test
    fun aCapturedThrowHasARecordingOnTheSampleClock() = runTest {
        val recorder = recorderWithSamples()
        val viewModel = viewModel(recorder)
        viewModel.onArm()

        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
        advanceUntilIdle()

        val recording = viewModel.lastRecording!!
        assertEquals(MOCK_PRESS_NS, recorder.beginPressTimeNs)
        assertEquals("mock-id", recording.recordingId)
        assertEquals("1970-01-01T00:00:00Z", recording.createdAtUtc)
        assertEquals(app, recording.app)
        assertEquals(device, recording.device)
        assertEquals(MOCK_PRESS_NS, recording.pressTimeNs)
        assertEquals(MOCK_RELEASE_NS, recording.releaseTimeNs)
        assertEquals(MOCK_OFFSET_NS, recording.timeBase.keyClockOffsetNs)
        // 500 ms of pre-roll, 600 ms of hold and 200 ms of tail at 100 Hz, both ends included.
        assertEquals(131, recording.streams.single().timestampsNs.size)
        assertEquals(listOf("gyroscope", "game_rotation_vector"), recording.missingStreams)
    }

    /** Recorder with an accelerometer, a game rotation vector and the mock throw's samples. */
    private fun throwingRecorder() = calibratingRecorder().apply {
        offsetNs = MOCK_OFFSET_NS
        samples = recorderWithSamples().samples
    }

    @Test
    fun aCapturedThrowRecordsTheWholeCalibrationInEffect() = runTest {
        val recorder = throwingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(RecordingCalibration(aim = null, grip = null), viewModel.lastRecording!!.calibration)
        assertFalse(viewModel.uiState.value.lastRecording!!.hasAim)
        viewModel.onCalibrate()
        viewModel.onAimPreviewChange(true)
        viewModel.frames(recorder, 0, 500) { mockPose(120.0, elevationDeg = 5.0, timeMs = it) }
        viewModel.onStepConfirm()
        viewModel.frames(recorder, 1_000, 1_500) { mockOrientation(tiltDeg = 35.0, yawDeg = 20.0, timeMs = it) }
        viewModel.onStepConfirm()

        viewModel.throwOnce()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        val aim = state.aim!!
        val grip = state.grip!!
        assertEquals(AimRecord(aim.headingDeg, aim.elevationDeg, aim.takenAtNs), viewModel.lastRecording!!.calibration.aim)
        assertEquals(GripRecord(grip.x, grip.y, grip.z, grip.w, grip.takenAtNs), viewModel.lastRecording!!.calibration.grip)
        assertTrue(state.lastRecording!!.hasAim)
        assertTrue(state.lastRecording!!.hasGrip)
    }

    @Test
    fun aThrowKeepsTheCalibrationOfItsPressWhenTheScreenStopsDuringTheTail() = runTest {
        val recorder = throwingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.calibrate(recorder)
        val aim = viewModel.uiState.value.aim!!
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))

        viewModel.onScreenStopped()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.aim)
        assertEquals(aim.headingDeg, viewModel.lastRecording!!.calibration.aim!!.headingDeg, 0.0)
        assertTrue(viewModel.lastRecording!!.calibration.grip != null)
    }

    @Test
    fun calibratingIsIgnoredWhileTheTailIsRecorded() {
        val viewModel = viewModel(calibratingRecorder())
        viewModel.throwOnce()

        viewModel.onCalibrate()
        viewModel.onAimAgain()

        assertTrue(viewModel.capture.phase is CapturePhase.Finalizing)
        assertNull(viewModel.step)
    }

    @Test
    fun aCapturedThrowShowsTheSummaryOfItsRecording() = runTest {
        val viewModel = viewModel(recorderWithSamples())
        viewModel.onArm()

        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
        advanceUntilIdle()

        val summary = viewModel.uiState.value.lastRecording!!
        val stream = summary.streams.single()
        assertEquals("mock-id", summary.recordingId)
        assertEquals(RecordingJson.encode(viewModel.lastRecording!!).length, summary.jsonBytes)
        assertEquals(7_000L, summary.keyClockOffsetMs)
        assertTrue(summary.pressAndReleaseInsideEveryStream)
        assertEquals(131, stream.samples)
        assertEquals(50, stream.beforePress)
        assertEquals(20, stream.afterRelease)
        assertTrue(stream.increasing)
    }

    @Test
    fun aCancelledThrowHasNoRecording() = runTest {
        val recorder = recorderWithSamples()
        val viewModel = viewModel(recorder)
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
        advanceUntilIdle()

        viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
        viewModel.onInterrupted(CancelReason.APP_PAUSED)

        assertEquals(listOf("offset", "begin", "finish", "offset", "begin", "discard"), recorder.calls)
        assertEquals(ThrowOutcome.Cancelled(2_000, CancelReason.APP_PAUSED), viewModel.capture.lastThrow)
        assertNull(viewModel.lastRecording)
        assertNull(viewModel.lastRecordingJson)
        assertNull(viewModel.uiState.value.lastRecording)
    }

    @Test
    fun theLastRecordingStaysWhileTheNextThrowIsHeld() = runTest {
        val viewModel = viewModel(recorderWithSamples())
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
        advanceUntilIdle()
        val first = viewModel.lastRecording

        viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(2_400, canceled = false))

        assertEquals(first, viewModel.lastRecording)
        assertEquals("mock-id", viewModel.uiState.value.lastRecording?.recordingId)
    }

    @Test
    fun nothingIsExportedWhileTheExportIsOff() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onExportLastRecording()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.exportEnabled)
        assertTrue(store.files.isEmpty())
        assertNull(viewModel.uiState.value.exportStatus)
    }

    @Test
    fun theLastRecordingIsExportedAsItsJson() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onExportEnabledChange(true)
        viewModel.onExportLastRecording()
        advanceUntilIdle()

        val fileName = "throw-19700101T000000Z-mockid.json"
        assertEquals(mapOf(fileName to RecordingJson.encode(viewModel.lastRecording!!)), store.files)
        assertEquals(ExportStatus.Saved("/mock/$fileName"), viewModel.uiState.value.exportStatus)
    }

    @Test
    fun theExportWritesTheTextMeasuredForTheSummary() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onExportEnabledChange(true)
        viewModel.onExportLastRecording()
        advanceUntilIdle()

        val json = viewModel.lastRecordingJson!!
        assertSame(json, store.files.values.single())
        assertEquals(json.encodeToByteArray().size, viewModel.uiState.value.lastRecording!!.jsonBytes)
    }

    @Test
    fun theExportStatusIsClearedWhenTheRecordingIsReplacedOrCancelled() = runTest {
        val viewModel = viewModel(recorderWithSamples())
        viewModel.throwOnce()
        advanceUntilIdle()
        viewModel.onExportEnabledChange(true)
        viewModel.onExportLastRecording()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.exportStatus is ExportStatus.Saved)

        viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(2_400, canceled = false))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.exportStatus)

        viewModel.onExportLastRecording()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.exportStatus is ExportStatus.Saved)
        viewModel.onThrowKey(ThrowKey.Down(3_000, repeatCount = 0))
        viewModel.onInterrupted(CancelReason.APP_PAUSED)
        assertNull(viewModel.uiState.value.exportStatus)
    }

    @Test
    fun anExportThatEndsAfterItsRecordingIsGoneShowsNoResult() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()
        viewModel.onExportEnabledChange(true)
        // Cancels the next throw while the file is being written.
        store.onSave = {
            viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
            viewModel.onInterrupted(CancelReason.APP_PAUSED)
        }

        viewModel.onExportLastRecording()
        advanceUntilIdle()

        assertEquals(1, store.saves)
        assertNull(viewModel.uiState.value.exportStatus)
    }

    @Test
    fun aSecondTapWhileAnExportRunsWritesNothing() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()
        viewModel.onExportEnabledChange(true)

        viewModel.onExportLastRecording()
        assertEquals(ExportStatus.Running, viewModel.uiState.value.exportStatus)
        viewModel.onExportLastRecording()
        advanceUntilIdle()

        assertEquals(1, store.saves)
    }

    @Test
    fun switchingTheExportOnAndOffAgainWritesNothing() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onExportEnabledChange(true)
        viewModel.onExportEnabledChange(false)
        viewModel.onExportLastRecording()
        advanceUntilIdle()

        assertEquals(0, store.saves)
        assertNull(viewModel.uiState.value.exportStatus)
    }

    @Test
    fun aFailedExportShowsItsError() = runTest {
        val store = FakeStore().apply { failure = IOException("mock failure") }
        val viewModel = viewModel(recorderWithSamples(), store)
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onExportEnabledChange(true)
        viewModel.onExportLastRecording()
        advanceUntilIdle()

        assertEquals(ExportStatus.Failed("mock failure"), viewModel.uiState.value.exportStatus)
    }

    @Test
    fun nothingIsExportedWithoutARecording() = runTest {
        val store = FakeStore()
        val viewModel = viewModel(store = store)

        viewModel.onExportEnabledChange(true)
        viewModel.onExportLastRecording()
        advanceUntilIdle()

        assertTrue(store.files.isEmpty())
        assertNull(viewModel.uiState.value.exportStatus)
    }

    @Test
    fun aCapturedThrowIsSentOnceAndItsResultIsShownWithItsTimings() = runTest {
        val client = FakeThrowClient()
        // The clock reads 300 ms after the mock release.
        var nowNs = MOCK_RELEASE_NS + 300_000_000
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, clockNs = { nowNs })
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()

        val body = ThrowApi.requestBody("mock-id", viewModel.lastRecordingJson!!, PowerMode.ENHANCED).encodeToByteArray()
        assertEquals("http://10.0.2.2:8000/v1/throws", client.requests.single().url)
        assertArrayEquals(body, client.requests.single().body)
        assertEquals(SendState.Sending("mock-id", edge), viewModel.send)

        nowNs += 40_000_000
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        val computed = viewModel.send as SendState.Computed
        assertEquals("mock-id", computed.throwId)
        assertEquals(17.906, computed.result.flight.distanceM, 0.0)
        val answerBytes = computedAnswer("mock-id").encodeToByteArray().size
        assertEquals(SendTimings(40.0, 340.0, body.size, answerBytes), computed.timings)

        viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
        viewModel.onInterrupted(CancelReason.APP_PAUSED)
        advanceUntilIdle()
        assertEquals(1, client.requests.size)
        assertEquals(computed, viewModel.send)
    }

    @Test
    fun withoutAnEdgeAddressNothingIsSent() = runTest {
        val client = FakeThrowClient()
        val store = FakeStore().apply { newestJson = RecordingJson.encode(mockRecording(mockSensors(), emptyList())) }
        val viewModel = viewModel(recorderWithSamples(), store, client = client)
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()
        viewModel.onExportEnabledChange(true)
        viewModel.onSendNewestExport()
        advanceUntilIdle()

        assertTrue(viewModel.lastRecording != null)
        assertTrue(client.requests.isEmpty())
        assertNull(viewModel.send)
    }

    @Test
    fun aLateAnswerForAnOlderThrowIsIgnored() = runTest {
        val client = FakeThrowClient()
        var throws = 0
        val viewModel = viewModel(
            recorderWithSamples(),
            settings = FakeSettings(edge),
            client = client,
            newRecordingId = { "mock-id-${++throws}" },
        )
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(2_400, canceled = false))
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("mock-id-1"))
        advanceUntilIdle()

        assertEquals(2, client.requests.size)
        assertEquals(SendState.Sending("mock-id-2", edge), viewModel.send)

        client.answer(1, 200, computedAnswer("mock-id-2"))
        advanceUntilIdle()
        assertEquals("mock-id-2", (viewModel.send as SendState.Computed).throwId)
    }

    @Test
    fun sendAgainResendsTheFrozenRequestAfterATimeout() = runTest {
        val client = FakeThrowClient()
        val settings = FakeSettings(edge)
        val viewModel = viewModel(recorderWithSamples(), settings = settings, client = client)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        client.fail(0, SocketTimeoutException("timeout"))
        advanceUntilIdle()
        assertEquals(SendState.Failed("mock-id", "SocketTimeoutException: timeout", canSendAgain = true), viewModel.send)

        // The power mode and the address change before the resend.
        settings.range.value = RangeSettings(powerMode = PowerMode.REALISTIC, route = Route.EDGE)
        settings.address.value = "10.0.2.3:8000"
        runCurrent()
        viewModel.onSendAgain()
        viewModel.onSendAgain()
        advanceUntilIdle()

        assertEquals(2, client.requests.size)
        assertArrayEquals(client.requests[0].body, client.requests[1].body)
        assertEquals("http://10.0.2.3:8000/v1/throws", client.requests[1].url)
        assertEquals(SendState.Sending("mock-id", "10.0.2.3:8000"), viewModel.send)
        client.answer(1, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        assertEquals(PowerMode.ENHANCED, (viewModel.send as SendState.Computed).mode)
    }

    @Test
    fun aRefusedThrowShowsItsReasonAndIsNotSentAgain() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        val refusal = """{"apiVersion":1,"throwId":"mock-id","error":{"kind":"uncalibrated","reason":"no aim"}}"""
        client.answer(0, 422, refusal)
        advanceUntilIdle()
        viewModel.onSendAgain()
        advanceUntilIdle()

        assertEquals(SendState.Refused("mock-id", "uncalibrated", "no aim"), viewModel.send)
        assertEquals(1, client.requests.size)
    }

    /** The mock cloud of a build that has one. */
    private val cloud = CloudConfig("https://disclab-api.example.run.app", "test-key")

    /** Settings with the cloud route and the mock edge PC's address. */
    private fun cloudSettings() = FakeSettings(edge, RangeSettings(route = Route.CLOUD))

    @Test
    fun onTheCloudRouteAThrowGoesToTheCloudWithTheSignInToken() = runTest {
        val client = FakeThrowClient()
        val tokens = FakeTokens()
        val viewModel = viewModel(recorderWithSamples(), settings = cloudSettings(), client = client, cloud = cloud, tokens = tokens)
        runCurrent()
        assertEquals("disclab-api.example.run.app", viewModel.uiState.value.cloudHost)
        assertNull(viewModel.uiState.value.signedInAs)

        viewModel.throwOnce()
        advanceUntilIdle()

        val request = client.requests.single()
        assertEquals("https://disclab-api.example.run.app/v1/throws", request.url)
        assertEquals("token-1", request.token)
        assertEquals(SendState.Sending("mock-id", "disclab-api.example.run.app"), viewModel.send)
        assertEquals("user-1", viewModel.uiState.value.signedInAs)
        client.answer(0, 200, computedAnswer("mock-id").replace("\"tier\":\"edge\"", "\"tier\":\"cloud\""))
        advanceUntilIdle()
        assertEquals("cloud", (viewModel.send as SendState.Computed).result.tier)
    }

    @Test
    fun onTheEdgeRouteNoTokenIsAskedForOrSent() = runTest {
        val client = FakeThrowClient()
        val tokens = FakeTokens()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, cloud = cloud, tokens = tokens)
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()

        assertEquals("http://10.0.2.2:8000/v1/throws", client.requests.single().url)
        assertNull(client.requests.single().token)
        assertTrue(tokens.calls.isEmpty())
    }

    @Test
    fun a401RenewsTheTokenOnceAndRepeatsTheRequestOnTheCloud() = runTest {
        val client = FakeThrowClient()
        val tokens = FakeTokens()
        val viewModel = viewModel(recorderWithSamples(), settings = cloudSettings(), client = client, cloud = cloud, tokens = tokens)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        val unauthorized = """{"apiVersion":1,"throwId":null,"error":{"kind":"unauthorized","reason":"expired"}}"""
        client.answer(0, 401, unauthorized)
        advanceUntilIdle()
        assertEquals(listOf(false, true), tokens.calls)
        assertEquals("token-2", client.requests[1].token)
        assertArrayEquals(client.requests[0].body, client.requests[1].body)

        client.answer(1, 401, unauthorized)
        advanceUntilIdle()
        assertEquals(2, client.requests.size)
        assertEquals(SendState.Refused("mock-id", "unauthorized", "expired"), viewModel.send)
    }

    @Test
    fun aServerThatIsUnavailableCanBeSentTheSameThrowAgain() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = cloudSettings(), client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        val unavailable = """{"apiVersion":1,"throwId":null,"error":{"kind":"unavailable","reason":"the token can't be checked"}}"""
        client.answer(0, 503, unavailable)
        advanceUntilIdle()
        val failed = viewModel.send as SendState.Failed
        assertTrue(failed.canSendAgain)
        assertTrue(failed.message.contains("unavailable"))

        viewModel.onSendAgain()
        advanceUntilIdle()
        assertEquals(2, client.requests.size)
        assertArrayEquals(client.requests[0].body, client.requests[1].body)
        client.answer(1, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        assertEquals("mock-id", (viewModel.send as SendState.Computed).throwId)
    }

    @Test
    fun anOverloadedOrUnreachableServerCanBeSentAgainWhateverItsAnswerSays() = runTest {
        for ((status, body) in listOf(503 to "Service Unavailable", 504 to "<html>Gateway Timeout</html>", 429 to "Rate exceeded.", 502 to "")) {
            val client = FakeThrowClient()
            val viewModel = viewModel(recorderWithSamples(), settings = cloudSettings(), client = client, cloud = cloud, tokens = FakeTokens())
            runCurrent()
            viewModel.throwOnce()
            advanceUntilIdle()

            client.answer(0, status, body)
            advanceUntilIdle()
            val failed = viewModel.send as SendState.Failed
            assertTrue("$status", failed.canSendAgain)
            assertTrue("$status", failed.message.startsWith("HTTP $status"))

            viewModel.onSendAgain()
            advanceUntilIdle()
            assertEquals("$status", 2, client.requests.size)
        }
    }

    @Test
    fun aComputedCaptureIsSavedOnceOnTheEdgeRouteWithASignInAndItsAnswerVerbatim() = runTest {
        val client = FakeThrowClient()
        val tokens = FakeTokens()
        val saves = FakeSaveStore()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, cloud = cloud, tokens = tokens, saveStore = saves)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        assertNull(client.requests[0].token)

        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        val save = client.requests[1]
        assertEquals("PUT", save.method)
        assertEquals("http://10.0.2.2:8000/v1/results/mock-id", save.url)
        assertEquals("token-1", save.token)
        assertEquals(listOf(false), tokens.calls)
        assertEquals(listOf("mock-id"), saves.saves.keys.toList())
        val body = Json.parseToJsonElement(save.body.decodeToString()).jsonObject
        assertEquals(Json.parseToJsonElement(computedAnswer("mock-id")), body["result"])
        assertTrue(save.body.decodeToString().endsWith(",\"result\":${computedAnswer("mock-id")}}"))
        assertEquals("session-1", body["sessionId"]!!.jsonPrimitive.content)
        val figures = body["client"]!!.jsonObject
        assertEquals("edge", figures["route"]!!.jsonPrimitive.content)
        assertEquals("${client.requests[0].body.size}", figures["requestBytes"]!!.jsonPrimitive.content)
        assertEquals(SaveState.Saving, viewModel.uiState.value.saves.states["mock-id"])

        client.answer(1, 200, """{"apiVersion":1,"throwId":"mock-id","stored":true}""")
        advanceUntilIdle()
        assertTrue(saves.saves.isEmpty())
        assertTrue(viewModel.uiState.value.saves.states["mock-id"] is SaveState.Saved)

        viewModel.onPlaybackOpen()
        viewModel.onPlaybackClose()
        advanceUntilIdle()
        assertEquals(2, client.requests.size)
    }

    @Test
    fun aThrowSentFromAFileIsNeverSaved() = runTest {
        val client = FakeThrowClient()
        val json = RecordingJson.encode(mockRecording(mockSensors(), emptyList()).copy(recordingId = "file-id"))
        val saves = FakeSaveStore()
        val viewModel = viewModel(
            store = FakeStore().apply { newestJson = json },
            settings = FakeSettings(edge),
            client = client,
            cloud = cloud,
            tokens = FakeTokens(),
            saveStore = saves,
        )
        runCurrent()
        viewModel.onExportEnabledChange(true)
        viewModel.onSendNewestExport()
        advanceUntilIdle()

        client.answer(0, 200, computedAnswer("file-id"))
        advanceUntilIdle()

        assertTrue(viewModel.send is SendState.Computed)
        assertEquals(1, client.requests.size)
        assertTrue(saves.puts.isEmpty())
    }

    @Test
    fun keptSavesAreSentWhenTheAppStartsAndAgainOnRetry() = runTest {
        val client = FakeThrowClient()
        val saves = FakeSaveStore(listOf(StoredSave("old-id", "{\"throwId\":\"old-id\"}", queuedAtMs = 1)))
        val viewModel = viewModel(settings = cloudSettings(), client = client, cloud = cloud, tokens = FakeTokens(), saveStore = saves)
        runCurrent()

        assertEquals("https://disclab-api.example.run.app/v1/results/old-id", client.requests.single().url)
        assertEquals("user-1", viewModel.uiState.value.signedInAs)
        client.fail(0, IOException("offline"))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.saves.pending)

        viewModel.onRetrySaves()
        advanceUntilIdle()
        client.answer(1, 200, """{"apiVersion":1,"throwId":"old-id","stored":true}""")
        advanceUntilIdle()

        assertEquals(0, viewModel.uiState.value.saves.pending)
        assertTrue(saves.saves.isEmpty())
    }

    @Test
    fun withoutAStoreOrASignInNothingIsSaved() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, saveStore = FakeSaveStore())
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        assertEquals(1, client.requests.size)
        assertTrue(viewModel.uiState.value.saves.states.isEmpty())
    }

    @Test
    fun aThrowKeepsItsRouteWhenItIsSentAgain() = runTest {
        val client = FakeThrowClient()
        val settings = cloudSettings()
        val viewModel = viewModel(recorderWithSamples(), settings = settings, client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        client.fail(0, SocketTimeoutException("timeout"))
        advanceUntilIdle()

        settings.range.value = RangeSettings(route = Route.EDGE)
        runCurrent()
        viewModel.onSendAgain()
        advanceUntilIdle()

        assertEquals("https://disclab-api.example.run.app/v1/throws", client.requests[1].url)
        assertEquals("token-1", client.requests[1].token)
    }

    @Test
    fun withoutACloudInTheBuildNothingIsSentOnTheCloudRoute() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = cloudSettings(), client = client)
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.cloudHost)
        assertTrue(client.requests.isEmpty())
        assertNull(viewModel.send)
    }

    @Test
    fun aSignInThatCannotReachFirebaseCanBeSentAgainAndARefusedOneCannot() = runTest {
        val client = FakeThrowClient()
        val tokens = FakeTokens(failure = IOException("offline"))
        val viewModel = viewModel(recorderWithSamples(), settings = cloudSettings(), client = client, cloud = cloud, tokens = tokens)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        assertEquals(SendState.Failed("mock-id", "IOException: offline", canSendAgain = true), viewModel.send)
        assertTrue(client.requests.isEmpty())

        tokens.failure = SignInUnavailable(503, "HTTP 503: UNAVAILABLE")
        viewModel.onSendAgain()
        advanceUntilIdle()
        assertTrue((viewModel.send as SendState.Failed).canSendAgain)
        assertTrue(client.requests.isEmpty())

        tokens.failure = SignInRefused(400, "HTTP 400: ADMIN_ONLY_OPERATION")
        viewModel.onSendAgain()
        advanceUntilIdle()
        val failed = viewModel.send as SendState.Failed
        assertFalse(failed.canSendAgain)
        assertTrue(failed.message.contains("ADMIN_ONLY_OPERATION"))
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun anUnreadableAnswerIsNotSentAgain() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()

        client.answer(0, 500, "Internal Server Error")
        advanceUntilIdle()
        viewModel.onSendAgain()
        advanceUntilIdle()

        val failed = viewModel.send as SendState.Failed
        assertFalse(failed.canSendAgain)
        assertEquals(1, client.requests.size)
    }

    @Test
    fun theNewestExportIsSentVerbatimAndAgainOnEachTap() = runTest {
        val client = FakeThrowClient()
        val json = RecordingJson.encode(mockRecording(mockSensors(), emptyList()).copy(recordingId = "file-id"))
        val store = FakeStore().apply { newestJson = json }
        val viewModel = viewModel(store = store, settings = FakeSettings(edge), client = client)
        runCurrent()

        viewModel.onSendNewestExport()
        advanceUntilIdle()
        assertTrue(client.requests.isEmpty())

        viewModel.onExportEnabledChange(true)
        viewModel.onSendNewestExport()
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("file-id"))
        advanceUntilIdle()

        assertArrayEquals(ThrowApi.requestBody("file-id", json, PowerMode.ENHANCED).encodeToByteArray(), client.requests.single().body)
        assertNull((viewModel.send as SendState.Computed).timings.releaseToResultMs)

        viewModel.onSendNewestExport()
        advanceUntilIdle()
        assertArrayEquals(client.requests[0].body, client.requests[1].body)
    }

    @Test
    fun aMissingOrBrokenExportIsReportedAndNotSent() = runTest {
        val client = FakeThrowClient()
        val store = FakeStore()
        val viewModel = viewModel(store = store, settings = FakeSettings(edge), client = client)
        runCurrent()
        viewModel.onExportEnabledChange(true)

        viewModel.onSendNewestExport()
        advanceUntilIdle()
        assertEquals(SendState.Failed(throwId = null, message = "no recording", canSendAgain = false), viewModel.send)

        store.newestJson = "{\"formatVersion\":2}"
        viewModel.onSendNewestExport()
        advanceUntilIdle()
        val failed = viewModel.send as SendState.Failed
        assertNull(failed.throwId)
        assertFalse(failed.canSendAgain)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun theEdgeAddressIsSavedAsHostAndPortAndABlankOneClearsIt() = runTest {
        val settings = FakeSettings()
        val viewModel = viewModel(settings = settings)
        runCurrent()

        viewModel.onEdgeAddressSave(" 10.0.2.2 ")
        advanceUntilIdle()
        assertEquals(edge, settings.address.value)
        assertEquals(edge, viewModel.uiState.value.edgeAddress)

        viewModel.onEdgeAddressSave("http://10.0.2.2")
        advanceUntilIdle()
        assertEquals(edge, settings.address.value)

        viewModel.onEdgeAddressSave("  ")
        advanceUntilIdle()
        assertEquals("", viewModel.uiState.value.edgeAddress)
    }

    /** Returns a view model with the edge address set and the answer to its captured mock throw computed. */
    private fun TestScope.computedThrow(client: FakeThrowClient): MainViewModel {
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun thePlaybackOpensWithTheComputedThrowAndClosesBackToTheArmedCapture() = runTest {
        val client = FakeThrowClient()
        val viewModel = computedThrow(client)
        val computed = viewModel.send as SendState.Computed

        viewModel.onPlaybackOpen()
        assertSame(computed, viewModel.uiState.value.playback)
        assertEquals(3, computed.result.flight.samples.size)

        viewModel.onPlaybackClose()
        viewModel.onPlaybackOpen()
        viewModel.onPlaybackClose()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.playback)
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
        assertEquals(1, client.requests.size)
    }

    @Test
    fun volumeDownIsNotAThrowWhileThePlaybackShows() = runTest {
        val viewModel = computedThrow(FakeThrowClient())
        viewModel.onPlaybackOpen()

        val consumed = viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0))

        assertFalse(consumed)
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
    }

    @Test
    fun thePlaybackOpensOnlyForAComputedThrowAndNotDuringAThrow() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client)
        runCurrent()
        viewModel.onPlaybackOpen()
        assertNull(viewModel.uiState.value.playback)

        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0))
        viewModel.onPlaybackOpen()

        assertNull(viewModel.uiState.value.playback)
    }

    @Test
    fun nextThrowClosesThePlaybackAndArmsTheCapture() = runTest {
        val client = FakeThrowClient()
        val viewModel = computedThrow(client)
        viewModel.onDisarm()
        viewModel.onPlaybackOpen()

        viewModel.onNextThrow()

        assertNull(viewModel.uiState.value.playback)
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
        assertEquals(1, client.requests.size)
    }

    @Test
    fun aComputedThrowCountsOnceInTheSessionsStatistics() = runTest {
        val client = FakeThrowClient()
        val json = RecordingJson.encode(mockRecording(mockSensors(), emptyList()).copy(recordingId = "file-id"))
        val store = FakeStore().apply { newestJson = json }
        val viewModel = viewModel(store = store, settings = FakeSettings(edge), client = client)
        runCurrent()
        viewModel.onExportEnabledChange(true)
        assertEquals(ModeStats(), viewModel.uiState.value.stats.of(PowerMode.ENHANCED))

        repeat(2) { index ->
            viewModel.onSendNewestExport()
            advanceUntilIdle()
            client.answer(index, 200, computedAnswer("file-id"))
            advanceUntilIdle()
        }

        assertEquals(2, client.requests.size)
        assertEquals(PowerMode.ENHANCED, (viewModel.send as SendState.Computed).mode)
        assertEquals(ModeStats(attempts = 1, lastM = 17.906, bestM = 17.906), viewModel.uiState.value.stats.of(PowerMode.ENHANCED))
    }

    @Test
    fun refusedAndFailedThrowsDontCountInTheSessionsStatistics() = runTest {
        val client = FakeThrowClient()
        var throws = 0
        val viewModel = viewModel(
            recorderWithSamples(),
            settings = FakeSettings(edge),
            client = client,
            newRecordingId = { "mock-id-${++throws}" },
        )
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        val refusal = """{"apiVersion":1,"throwId":"mock-id-1","error":{"kind":"tooSmall","reason":"too slow"}}"""
        client.answer(0, 422, refusal)
        advanceUntilIdle()

        viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(2_400, canceled = false))
        advanceUntilIdle()
        client.fail(1, SocketTimeoutException("timeout"))
        advanceUntilIdle()

        assertTrue(viewModel.send is SendState.Failed)
        assertEquals(ModeStats(), viewModel.uiState.value.stats.of(PowerMode.ENHANCED))
    }

    @Test
    fun theSavedPowerModeIsFrozenInTheRequestAndCountedUnderItsMode() = runTest {
        val client = FakeThrowClient()
        val settings = FakeSettings(edge, RangeSettings(powerMode = PowerMode.REALISTIC, route = Route.EDGE))
        val viewModel = viewModel(recorderWithSamples(), settings = settings, client = client)
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()
        settings.range.value = RangeSettings(powerMode = PowerMode.ENHANCED, route = Route.EDGE)
        runCurrent()
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        val body = ThrowApi.requestBody("mock-id", viewModel.lastRecordingJson!!, PowerMode.REALISTIC).encodeToByteArray()
        assertArrayEquals(body, client.requests.single().body)
        assertEquals(PowerMode.REALISTIC, (viewModel.send as SendState.Computed).mode)
        assertEquals(1, viewModel.uiState.value.stats.of(PowerMode.REALISTIC).attempts)
        assertEquals(0, viewModel.uiState.value.stats.of(PowerMode.ENHANCED).attempts)
    }

    @Test
    fun aRecordedReleaseAndAComputedResultEachVibrateOnce() = runTest {
        val client = FakeThrowClient()
        val haptics = FakeHaptics()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, haptics = haptics)
        runCurrent()

        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
        assertEquals(0, haptics.releases)
        advanceTimeBy(tailTimerMs + 1)
        assertEquals(1, haptics.releases)
        assertEquals(0, haptics.results)

        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        assertEquals(1, haptics.releases)
        assertEquals(1, haptics.results)
    }

    @Test
    fun aRefusedThrowAndACancelledOneDontVibrateForAResult() = runTest {
        val client = FakeThrowClient()
        val haptics = FakeHaptics()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, haptics = haptics)
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 422, """{"apiVersion":1,"throwId":"mock-id","error":{"kind":"tooSmall","reason":"too slow"}}""")
        advanceUntilIdle()

        viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0))
        viewModel.onInterrupted(CancelReason.APP_PAUSED)
        advanceUntilIdle()

        assertEquals(1, haptics.releases)
        assertEquals(0, haptics.results)
    }

    @Test
    fun theHapticsSwitchTurnsBothVibrationsOff() = runTest {
        val client = FakeThrowClient()
        val haptics = FakeHaptics()
        val settings = FakeSettings(edge, RangeSettings(haptics = false, route = Route.EDGE))
        val viewModel = viewModel(recorderWithSamples(), settings = settings, client = client, haptics = haptics)
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        assertTrue(viewModel.send is SendState.Computed)
        assertEquals(0, haptics.releases)
        assertEquals(0, haptics.results)
    }

    @Test
    fun theSettingsOpenSaveAndCloseAndVolumeDownIsNotAThrowWhileTheyShow() = runTest {
        val settings = FakeSettings()
        val viewModel = viewModel(settings = settings)
        runCurrent()
        viewModel.onArm()

        viewModel.onSettingsOpen()
        val consumed = viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0))
        val changed = RangeSettings(PowerMode.REALISTIC, SpeedUnit.KMH, trail = false, haptics = false, route = Route.EDGE)
        viewModel.onRangeSettingsChange(changed)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.settingsOpen)
        assertFalse(consumed)
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
        assertEquals(changed, settings.range.value)
        assertEquals(changed, viewModel.uiState.value.rangeSettings)

        viewModel.onSettingsClose()
        assertFalse(viewModel.uiState.value.settingsOpen)
    }

    @Test
    fun aQuickSecondSettingsChangeBuildsOnTheFirstBeforeTheStoreEmitsIt() = runTest {
        val settings = FakeSettings(emitsWrites = false)
        val viewModel = viewModel(settings = settings)
        runCurrent()

        viewModel.onRangeSettingsChange(viewModel.uiState.value.rangeSettings.copy(speedUnit = SpeedUnit.KMH))
        viewModel.onRangeSettingsChange(viewModel.uiState.value.rangeSettings.copy(trail = false))
        advanceUntilIdle()

        assertEquals(RangeSettings(speedUnit = SpeedUnit.KMH, trail = false, route = Route.EDGE), settings.writes.last())
    }

    @Test
    fun theNavigationBarLeadsToItsPlacesAndVolumeDownIsAThrowOnPlayOnly() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        assertEquals(Place.PLAY, viewModel.uiState.value.place)
        viewModel.onArm()

        viewModel.onPlaceChange(Place.SETTINGS)
        assertEquals(Place.SETTINGS, viewModel.uiState.value.place)
        assertFalse(viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0)))
        viewModel.onPlaceChange(Place.SAVED)
        runCurrent()
        assertEquals(Place.SAVED, viewModel.uiState.value.place)
        assertFalse(viewModel.uiState.value.settingsOpen)
        assertEquals("http://10.0.2.2:8000/v1/results?limit=50", client.requests.single().url)
        assertFalse(viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0)))
        viewModel.onPlaceChange(Place.PLAY)
        assertEquals(Place.PLAY, viewModel.uiState.value.place)
        assertNull(viewModel.uiState.value.saved)

        assertTrue(viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0)))
        viewModel.onPlaceChange(Place.SETTINGS)
        viewModel.onPlaceChange(Place.SAVED)
        assertEquals(Place.PLAY, viewModel.uiState.value.place)
        assertTrue(viewModel.capture.phase is CapturePhase.Recording)
    }

    @Test
    fun theSensorReadingsOpenOnTheSettingsAndCloseWithThem() = runTest {
        val viewModel = viewModel()
        viewModel.onReadingsOpen()
        assertFalse(viewModel.uiState.value.readingsOpen)

        viewModel.onPlaceChange(Place.SETTINGS)
        viewModel.onReadingsOpen()
        assertTrue(viewModel.uiState.value.readingsOpen)
        viewModel.onPlaceChange(Place.SETTINGS)
        assertFalse(viewModel.uiState.value.readingsOpen)
        assertEquals(Place.SETTINGS, viewModel.uiState.value.place)

        viewModel.onReadingsOpen()
        viewModel.onPlaceChange(Place.PLAY)
        viewModel.onPlaceChange(Place.SETTINGS)
        assertFalse(viewModel.uiState.value.readingsOpen)
    }

    @Test
    fun theSettingsDontOpenDuringAThrow() = runTest {
        val viewModel = viewModel()
        runCurrent()
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))

        viewModel.onSettingsOpen()

        assertFalse(viewModel.uiState.value.settingsOpen)
    }

    @Test
    fun atTheStartTheEdgePcFoundIsSavedAsTheAddress() = runTest {
        val settings = FakeSettings("10.0.2.2:8000")
        val finder = FakeEdgeFinder(EdgeAddress("192.168.1.53", 8000))
        val viewModel = viewModel(settings = settings, finder = finder)
        assertEquals(SearchState.Searching, viewModel.uiState.value.search)

        advanceUntilIdle()

        assertEquals(1, finder.searches)
        assertEquals("192.168.1.53:8000", settings.address.value)
        assertEquals("192.168.1.53:8000", viewModel.uiState.value.edgeAddress)
        assertEquals(SearchState.Found("192.168.1.53:8000"), viewModel.uiState.value.search)
    }

    @Test
    fun whenNoEdgePcAnswersTheSavedAddressStays() = runTest {
        val settings = FakeSettings(edge)
        val viewModel = viewModel(settings = settings)

        advanceUntilIdle()

        assertEquals(edge, settings.address.value)
        assertEquals(SearchState.NotFound, viewModel.uiState.value.search)
    }

    @Test
    fun aSearchIsStartedOnlyWhenNoneRuns() = runTest {
        val finder = FakeEdgeFinder().apply { pending = CompletableDeferred() }
        val viewModel = viewModel(finder = finder)
        runCurrent()

        viewModel.onFindEdge()
        runCurrent()
        assertEquals(1, finder.searches)

        finder.pending!!.complete(EdgeAddress("192.168.1.53", 8000))
        advanceUntilIdle()
        finder.pending = null
        viewModel.onFindEdge()
        advanceUntilIdle()

        assertEquals(2, finder.searches)
        assertEquals(SearchState.NotFound, viewModel.uiState.value.search)
    }

    @Test
    fun aSearchThatCantRunShowsItsReason() = runTest {
        val finder = FakeEdgeFinder().apply { failure = IOException("the search failed to start (error 0)") }
        val viewModel = viewModel(finder = finder)

        advanceUntilIdle()

        assertEquals(SearchState.Failed("the search failed to start (error 0)"), viewModel.uiState.value.search)
    }

    @Test
    fun aPressDuringTheTailIsConsumedAndStartsNoThrow() = runTest {
        val recorder = FakeRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(1_000, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(1_600, canceled = false))

        assertTrue(viewModel.onThrowKey(ThrowKey.Down(1_700, repeatCount = 0)))
        assertTrue(viewModel.onThrowKey(ThrowKey.Up(1_750, canceled = false)))
        viewModel.onInterrupted(CancelReason.FOCUS_LOST)
        viewModel.onDisarm()
        advanceUntilIdle()

        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
        assertEquals(ThrowOutcome.Captured(1_000, 1_600), viewModel.capture.lastThrow)
        assertEquals(listOf("offset", "begin", "finish"), recorder.calls)
    }

    @Test
    fun volumeDownBelongsToDiscLabOnlyWhileArmed() = runTest {
        val viewModel = viewModel()

        assertFalse(viewModel.onThrowKey(ThrowKey.Down(1_000, repeatCount = 0)))
        assertFalse(viewModel.onThrowKey(ThrowKey.Up(1_100, canceled = false)))

        viewModel.onArm()
        assertTrue(viewModel.onThrowKey(ThrowKey.Down(2_000, repeatCount = 0)))
        assertTrue(viewModel.onThrowKey(ThrowKey.Down(2_500, repeatCount = 1)))
        assertTrue(viewModel.onThrowKey(ThrowKey.Up(2_600, canceled = false)))
        advanceUntilIdle()

        assertEquals(ThrowOutcome.Captured(2_000, 2_600), viewModel.capture.lastThrow)
    }

    @Test
    fun holdingPastTheMaximumCancelsWithoutAKeyUp() = runTest {
        val viewModel = viewModel()
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(1_000, repeatCount = 0))

        advanceTimeBy(MAX_HOLD_MS - 1)
        runCurrent()
        assertEquals(CapturePhase.Recording(pressTimeMs = 1_000), viewModel.capture.phase)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
        assertEquals(
            ThrowOutcome.Cancelled(1_000, CancelReason.HELD_TOO_LONG),
            viewModel.capture.lastThrow,
        )
    }

    @Test
    fun anEarlierThrowsTimersDoNotEndTheNextThrow() = runTest {
        val viewModel = viewModel()
        viewModel.onArm()

        viewModel.onThrowKey(ThrowKey.Down(1_000, repeatCount = 0))
        runCurrent()
        advanceTimeBy(500)
        viewModel.onThrowKey(ThrowKey.Up(1_500, canceled = false))

        advanceTimeBy(3_500)
        viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0))
        runCurrent()

        // Past the first throw's hold deadline, but well inside the second one's.
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(CapturePhase.Recording(pressTimeMs = 5_000), viewModel.capture.phase)
        assertEquals(ThrowOutcome.Captured(1_000, 1_500), viewModel.capture.lastThrow)
    }

    /** Returns the list answer of the saved throws [throwIds], the newest first. */
    private fun savedList(vararg throwIds: String) = throwIds.joinToString(",", """{"apiVersion":1,"results":[""", "]}") {
        """{"throwId":"$it","sessionId":"s","mode":"range","powerMode":"enhanced","tier":"edge","distanceM":17.9,"flightTimeS":1.06,"createdAt":"2026-12-13T10:42:25.390Z"}"""
    }

    @Test
    fun theSavedThrowsListLoadsByTheRouteInForceWithTheSignInAndItsRoundTrip() = runTest {
        var now = 0L
        val client = FakeThrowClient()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, clockNs = { now }, cloud = cloud, tokens = FakeTokens())
        runCurrent()

        viewModel.onSavedOpen()
        runCurrent()

        assertEquals(SavedList.Loading, viewModel.uiState.value.saved!!.list)
        val request = client.requests.single()
        assertEquals("GET", request.method)
        assertEquals("http://10.0.2.2:8000/v1/results?limit=50", request.url)
        assertEquals("token-1", request.token)
        now = 125_000_000
        client.answer(0, 200, savedList("t-2", "t-1"))
        runCurrent()

        val list = viewModel.uiState.value.saved!!.list as SavedList.Loaded
        assertEquals(listOf("t-2", "t-1"), list.throws.map { it.throwId })
        assertEquals(125.0, list.roundTripMs, 1e-9)
        assertEquals("user-1", viewModel.uiState.value.signedInAs)
    }

    @Test
    fun aSavedListRenewsTheSignInOnceAfterA401AndOffersLoadAgainOnlyAfterATransientFailure() = runTest {
        val client = FakeThrowClient()
        val tokens = FakeTokens()
        val viewModel = viewModel(settings = cloudSettings(), client = client, cloud = cloud, tokens = tokens)
        runCurrent()
        viewModel.onSavedOpen()
        runCurrent()
        assertEquals("https://disclab-api.example.run.app/v1/results?limit=50", client.requests[0].url)

        client.answer(0, 401, """{"error":{"kind":"unauthorized","reason":"expired"}}""")
        runCurrent()
        assertEquals(listOf(false, true), tokens.calls)
        assertEquals("token-2", client.requests[1].token)
        client.answer(1, 503, "Service Unavailable")
        runCurrent()
        assertEquals(SavedFailure("HTTP 503 Service Unavailable", canLoadAgain = true), (viewModel.uiState.value.saved!!.list as SavedList.Failed).failure)

        viewModel.onSavedLoadAgain()
        runCurrent()
        assertEquals(SavedList.Loading, viewModel.uiState.value.saved!!.list)
        client.fail(2, IOException("timeout"))
        runCurrent()
        assertTrue((viewModel.uiState.value.saved!!.list as SavedList.Failed).failure.canLoadAgain)

        viewModel.onSavedLoadAgain()
        runCurrent()
        client.answer(3, 400, """{"error":{"kind":"badRequest","reason":"limit"}}""")
        runCurrent()
        assertEquals(SavedFailure("HTTP 400 badRequest: limit", canLoadAgain = false), (viewModel.uiState.value.saved!!.list as SavedList.Failed).failure)

        viewModel.onSavedLoadAgain()
        runCurrent()
        client.answer(4, 200, "not a list")
        runCurrent()
        assertFalse((viewModel.uiState.value.saved!!.list as SavedList.Failed).failure.canLoadAgain)

        viewModel.onSavedLoadAgain()
        runCurrent()
        client.fail(5, IllegalArgumentException("Invalid URL host"))
        runCurrent()
        assertEquals(SavedFailure("Invalid URL host", canLoadAgain = false), (viewModel.uiState.value.saved!!.list as SavedList.Failed).failure)
        assertEquals(6, client.requests.size)
    }

    @Test
    fun aSavedThrowPlaysFromItsStoredCopyWithoutSendingSavingOrCounting() = runTest {
        var now = 0L
        val client = FakeThrowClient()
        val saves = FakeSaveStore()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, clockNs = { now }, cloud = cloud, tokens = FakeTokens(), saveStore = saves)
        runCurrent()
        viewModel.onArm()
        viewModel.onSavedOpen()
        runCurrent()
        client.answer(0, 200, savedList("old-id"))
        runCurrent()

        viewModel.onSavedThrowOpen("old-id")
        runCurrent()
        assertEquals("old-id", viewModel.uiState.value.saved!!.reading)
        assertEquals("GET", client.requests[1].method)
        assertEquals("http://10.0.2.2:8000/v1/results/old-id", client.requests[1].url)
        assertEquals("token-1", client.requests[1].token)
        now = 80_000_000
        val stored = ResultsApi.saveBody(
            "old-id", "earlier-session", PowerMode.REALISTIC,
            SaveClient("0.4.0", Route.CLOUD, 120.5, 900.0, 47000, 2100), computedAnswer("old-id"),
        )
        client.answer(1, 200, stored)
        advanceUntilIdle()

        val playback = viewModel.uiState.value.playback!!
        assertEquals("old-id", playback.throwId)
        assertEquals(17.906, playback.result.flight.distanceM, 0.0)
        assertEquals(PowerMode.REALISTIC, playback.mode)
        assertEquals(SendTimings(120.5, 900.0, 47000, 2100), playback.timings)
        assertEquals(80.0, viewModel.uiState.value.playbackReadMs!!, 1e-9)
        assertNull(viewModel.uiState.value.saved!!.reading)
        assertEquals(2, client.requests.size)
        assertTrue(saves.puts.isEmpty())
        assertEquals(ModeStats(), viewModel.uiState.value.stats.of(PowerMode.REALISTIC))

        viewModel.onPlaybackClose()
        assertNotNull(viewModel.uiState.value.saved)
        assertNull(viewModel.uiState.value.playbackReadMs)
        assertFalse(viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0)))
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)

        viewModel.onSavedThrowOpen("old-id")
        runCurrent()
        client.answer(2, 200, stored)
        advanceUntilIdle()
        viewModel.onNextThrow()
        assertNull(viewModel.uiState.value.playback)
        assertNull(viewModel.uiState.value.saved)
        assertEquals(CapturePhase.Ready, viewModel.capture.phase)
    }

    @Test
    fun theSavedThrowsShowFiveEntriesAndFiveMorePerTapUntilThePageIsLeft() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        viewModel.onSavedShowMore()
        assertNull(viewModel.uiState.value.saved)
        viewModel.onPlaceChange(Place.SAVED)
        runCurrent()
        client.answer(0, 200, savedList("t-1", "t-2", "t-3", "t-4", "t-5", "t-6"))
        runCurrent()
        assertEquals(5, viewModel.uiState.value.saved!!.shown)

        viewModel.onSavedShowMore()
        assertEquals(10, viewModel.uiState.value.saved!!.shown)
        assertEquals(1, client.requests.size)
        viewModel.onSavedThrowOpen("t-6")
        runCurrent()
        val figures = SaveClient("0.5.0", Route.EDGE, 120.5, 900.0, 47000, 2100)
        client.answer(1, 200, ResultsApi.saveBody("t-6", "s", PowerMode.ENHANCED, figures, computedAnswer("t-6")))
        runCurrent()
        assertNotNull(viewModel.uiState.value.playback)
        viewModel.onPlaybackClose()
        viewModel.onSavedLoadAgain()
        runCurrent()
        assertEquals(10, viewModel.uiState.value.saved!!.shown)

        viewModel.onPlaceChange(Place.PLAY)
        viewModel.onPlaceChange(Place.SAVED)
        assertEquals(5, viewModel.uiState.value.saved!!.shown)
    }

    @Test
    fun aSavedThrowThatCantBeReadShowsWhyAndOpensNothing() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        viewModel.onSavedOpen()
        runCurrent()
        client.answer(0, 200, savedList("gone-id", "bad-id"))
        runCurrent()

        viewModel.onSavedThrowOpen("gone-id")
        runCurrent()
        client.answer(1, 404, """{"error":{"kind":"notFound","reason":"no such result"}}""")
        runCurrent()
        assertEquals(SavedFailure("HTTP 404 notFound: no such result", canLoadAgain = false), viewModel.uiState.value.saved!!.readFailure)

        viewModel.onSavedThrowOpen("bad-id")
        runCurrent()
        assertNull(viewModel.uiState.value.saved!!.readFailure)
        client.answer(2, 200, ResultsApi.saveBody("other-id", "s", PowerMode.ENHANCED, SaveClient("0.4.0", Route.EDGE, 1.0, null, 1, 1), computedAnswer("other-id")))
        runCurrent()
        assertFalse(viewModel.uiState.value.saved!!.readFailure!!.canLoadAgain)
        assertNull(viewModel.uiState.value.playback)
    }

    @Test
    fun theSavedThrowsDontOpenWithoutACloudOrDuringAThrow() = runTest {
        val withoutCloud = viewModel(settings = FakeSettings(edge))
        runCurrent()
        withoutCloud.onSavedOpen()
        assertNull(withoutCloud.uiState.value.saved)

        val client = FakeThrowClient()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onSavedOpen()
        runCurrent()
        assertNull(viewModel.uiState.value.saved)
        assertTrue(client.requests.isEmpty())
    }

    /** Settings with the Auto route and the mock edge PC's address. */
    private fun autoSettings() = FakeSettings(edge, RangeSettings(route = Route.AUTO))

    /** The mock edge PC's health answer. */
    private val edgeHealth = """{"apiVersion":1,"status":"ok","tier":"edge"}"""

    /** Returns the computed answer of the throw [throwId] from the cloud. */
    private fun cloudAnswer(throwId: String) = computedAnswer(throwId).replace("\"tier\":\"edge\"", "\"tier\":\"cloud\"")

    /**
     * Returns a view model on the Auto route with the mock cloud, sending to the cloud through
     * [client] and to the edge PC through [quick], whose first health check the edge PC answered.
     */
    private fun TestScope.autoViewModel(
        client: FakeThrowClient,
        quick: FakeThrowClient,
        saveStore: FakeSaveStore? = null,
        haptics: FakeHaptics = FakeHaptics(),
        evaluationLog: FakeEvaluationLog? = null,
    ): MainViewModel {
        val viewModel = viewModel(
            recorderWithSamples(),
            settings = autoSettings(),
            client = client,
            haptics = haptics,
            cloud = cloud,
            tokens = FakeTokens(),
            saveStore = saveStore,
            autoEdgeClient = quick,
            evaluationLog = evaluationLog,
        )
        runCurrent()
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        return viewModel
    }

    @Test
    fun autoChecksTheEdgeAfterTheSearchAndSendsAThrowToItWhileItAnswers() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val viewModel = viewModel(
            recorderWithSamples(), settings = autoSettings(), client = client, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick,
        )
        runCurrent()

        val check = quick.requests.single()
        assertEquals("GET", check.method)
        assertEquals("http://10.0.2.2:8000/v1/health", check.url)
        assertNull(check.token)
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        assertEquals(EdgeStatus.Answering("10.0.2.2:8000", 0L), viewModel.uiState.value.edge)

        viewModel.throwOnce()
        advanceUntilIdle()
        val sent = quick.requests[1]
        assertEquals("http://10.0.2.2:8000/v1/throws", sent.url)
        assertNull(sent.token)
        assertEquals(SendState.Sending("mock-id", "10.0.2.2:8000"), viewModel.send)
        quick.answer(1, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        val computed = viewModel.send as SendState.Computed
        assertEquals("edge", computed.result.tier)
        assertFalse(computed.fellBack)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun autoSendsToTheCloudWhileTheEdgeIsNotConfirmed() = runTest {
        val checks: List<(FakeThrowClient) -> Unit> = listOf(
            { it.answer(0, 503, "Service Unavailable") },
            { it.answer(0, 200, """{"apiVersion":1,"status":"ok","tier":"cloud"}""") },
            { it.answer(0, 200, """{"apiVersion":2,"status":"ok","tier":"edge"}""") },
            { it.fail(0, ConnectException("Failed to connect")) },
        )
        for ((index, answer) in checks.withIndex()) {
            val client = FakeThrowClient()
            val quick = FakeThrowClient()
            val viewModel = viewModel(
                recorderWithSamples(), settings = autoSettings(), client = client, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick,
            )
            runCurrent()
            answer(quick)
            runCurrent()
            assertEquals("$index", EdgeStatus.NotAnswering("10.0.2.2:8000", 0L), viewModel.uiState.value.edge)

            viewModel.throwOnce()
            advanceUntilIdle()

            val sent = client.requests.single()
            assertEquals("$index", "https://disclab-api.example.run.app/v1/throws", sent.url)
            assertEquals("$index", "token-1", sent.token)
            assertEquals("$index", 1, quick.requests.size)
        }
    }

    @Test
    fun anEdgeThatCantBeReachedFallsBackToTheCloudOnceWithTheSameBytes() = runTest {
        for (error in listOf(ConnectException("Failed to connect"), SocketTimeoutException("timeout"))) {
            val client = FakeThrowClient()
            val quick = FakeThrowClient()
            val haptics = FakeHaptics()
            val viewModel = autoViewModel(client, quick, FakeSaveStore(), haptics)
            viewModel.throwOnce()
            advanceUntilIdle()
            val edgeAttempt = quick.requests[1]

            quick.fail(1, error)
            runCurrent()

            val cloudAttempt = client.requests.single()
            assertEquals("https://disclab-api.example.run.app/v1/throws", cloudAttempt.url)
            assertArrayEquals(edgeAttempt.body, cloudAttempt.body)
            assertEquals("token-1", cloudAttempt.token)
            assertEquals(SendState.Sending("mock-id", "disclab-api.example.run.app"), viewModel.send)
            assertEquals(EdgeStatus.NotAnswering("10.0.2.2:8000", 0L), viewModel.uiState.value.edge)
            client.answer(0, 200, cloudAnswer("mock-id"))
            runCurrent()

            val computed = viewModel.send as SendState.Computed
            assertTrue(computed.fellBack)
            assertEquals("cloud", computed.result.tier)
            assertEquals(1, viewModel.uiState.value.stats.of(PowerMode.ENHANCED).attempts)
            assertEquals(1, haptics.results)
            val save = client.requests[1]
            assertEquals("https://disclab-api.example.run.app/v1/results/mock-id", save.url)
            val figures = Json.parseToJsonElement(save.body.decodeToString()).jsonObject["client"]!!.jsonObject
            assertEquals("cloud", figures["route"]!!.jsonPrimitive.content)
            assertEquals(2, client.requests.size)
            assertEquals(2, quick.requests.size)
        }
    }

    @Test
    fun aThrowSentToAnEarlierEdgeAddressSaysNothingAboutTheSavedOne() = runTest {
        for (newAnswers in listOf(true, false)) {
            val quick = FakeThrowClient()
            val viewModel = autoViewModel(FakeThrowClient(), quick)
            viewModel.throwOnce()
            advanceUntilIdle()
            assertEquals("http://10.0.2.2:8000/v1/throws", quick.requests[1].url)
            viewModel.onEdgeAddressSave("10.0.2.3:8000")
            runCurrent()
            assertEquals("http://10.0.2.3:8000/v1/health", quick.requests[2].url)
            if (newAnswers) quick.answer(2, 200, edgeHealth) else quick.fail(2, ConnectException("Failed to connect"))
            runCurrent()
            val checked = viewModel.uiState.value.edge
            assertEquals(if (newAnswers) EdgeStatus.Answering("10.0.2.3:8000", 0L) else EdgeStatus.NotAnswering("10.0.2.3:8000", 0L), checked)

            // The earlier PC's outcome is the opposite of the saved one's check.
            if (newAnswers) quick.fail(1, ConnectException("Failed to connect")) else quick.answer(1, 200, computedAnswer("mock-id"))
            runCurrent()

            assertEquals(checked, viewModel.uiState.value.edge)
        }
    }

    @Test
    fun anAnswerOfTheEdgeEndsTheThrowWithoutAFallback() = runTest {
        val answers = listOf(
            400 to """{"apiVersion":1,"throwId":"mock-id","error":{"kind":"badRequest","reason":"bad"}}""",
            413 to """{"apiVersion":1,"throwId":"mock-id","error":{"kind":"badRequest","reason":"too large"}}""",
            422 to """{"apiVersion":1,"throwId":"mock-id","error":{"kind":"uncalibrated","reason":"no aim"}}""",
            500 to "Internal Server Error",
            503 to "Service Unavailable",
            200 to "{}",
        )
        for ((status, body) in answers) {
            val client = FakeThrowClient()
            val quick = FakeThrowClient()
            val viewModel = autoViewModel(client, quick)
            viewModel.throwOnce()
            advanceUntilIdle()

            quick.answer(1, status, body)
            advanceUntilIdle()

            assertTrue("$status", client.requests.isEmpty())
            assertTrue("$status", viewModel.send is SendState.Refused || viewModel.send is SendState.Failed)
            assertEquals("$status", EdgeStatus.Answering("10.0.2.2:8000", 0L), viewModel.uiState.value.edge)
        }
    }

    @Test
    fun theForcedRoutesNeverSwitchTiers() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val onEdge = viewModel(
            recorderWithSamples(), settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick,
        )
        runCurrent()
        onEdge.throwOnce()
        advanceUntilIdle()
        client.fail(0, ConnectException("Failed to connect"))
        advanceUntilIdle()

        assertEquals("http://10.0.2.2:8000/v1/throws", client.requests.single().url)
        assertTrue((onEdge.send as SendState.Failed).canSendAgain)
        assertTrue(quick.requests.isEmpty())

        val cloudClient = FakeThrowClient()
        val cloudQuick = FakeThrowClient()
        val onCloud = viewModel(
            recorderWithSamples(), settings = cloudSettings(), client = cloudClient, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = cloudQuick,
        )
        runCurrent()
        onCloud.throwOnce()
        advanceUntilIdle()
        cloudClient.answer(0, 503, "Service Unavailable")
        advanceUntilIdle()

        assertEquals("https://disclab-api.example.run.app/v1/throws", cloudClient.requests.single().url)
        assertTrue((onCloud.send as SendState.Failed).canSendAgain)
        assertTrue(cloudQuick.requests.isEmpty())
    }

    @Test
    fun sendAgainGoesToTheTierTriedLastWithoutAFallback() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val viewModel = autoViewModel(client, quick)
        viewModel.throwOnce()
        advanceUntilIdle()
        quick.fail(1, ConnectException("Failed to connect"))
        runCurrent()
        client.fail(0, SocketTimeoutException("timeout"))
        advanceUntilIdle()
        assertTrue((viewModel.send as SendState.Failed).canSendAgain)

        viewModel.onSendAgain()
        advanceUntilIdle()
        assertEquals("https://disclab-api.example.run.app/v1/throws", client.requests[1].url)
        client.fail(1, ConnectException("Failed to connect"))
        advanceUntilIdle()

        assertEquals(2, client.requests.size)
        assertEquals(2, quick.requests.size)
        assertFalse((viewModel.send as? SendState.Computed)?.fellBack ?: false)

        val edgeClient = FakeThrowClient()
        val edgeQuick = FakeThrowClient()
        val again = autoViewModel(edgeClient, edgeQuick)
        again.throwOnce()
        advanceUntilIdle()
        edgeQuick.answer(1, 503, "Service Unavailable")
        advanceUntilIdle()
        again.onSendAgain()
        advanceUntilIdle()

        assertEquals("http://10.0.2.2:8000/v1/throws", edgeClient.requests.single().url)
        assertEquals(2, edgeQuick.requests.size)
    }

    @Test
    fun autoWithoutACloudSendsToTheEdgeWithoutAFallback() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val viewModel = viewModel(recorderWithSamples(), settings = autoSettings(), client = client, autoEdgeClient = quick)
        runCurrent()
        quick.fail(0, ConnectException("Failed to connect"))
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals("http://10.0.2.2:8000/v1/throws", quick.requests[1].url)
        quick.fail(1, ConnectException("Failed to connect"))
        advanceUntilIdle()

        assertTrue(client.requests.isEmpty())
        assertTrue((viewModel.send as SendState.Failed).canSendAgain)
    }

    @Test
    fun theEdgeIsCheckedWhenAutoIsChosenAndOnFindPcButNotBeforeEachThrow() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val viewModel = viewModel(
            recorderWithSamples(), settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick,
        )
        runCurrent()
        assertTrue(quick.requests.isEmpty())

        viewModel.onRangeSettingsChange(RangeSettings(route = Route.AUTO))
        runCurrent()
        assertEquals("http://10.0.2.2:8000/v1/health", quick.requests.single().url)
        quick.answer(0, 200, edgeHealth)
        runCurrent()

        viewModel.onFindEdge()
        runCurrent()
        assertEquals("http://10.0.2.2:8000/v1/health", quick.requests[1].url)
        quick.answer(1, 200, edgeHealth)
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(3, quick.requests.size)
        assertEquals("http://10.0.2.2:8000/v1/throws", quick.requests[2].url)
    }

    @Test
    fun anEdgeThatStoppedAnsweringIsCheckedAgainOnceAMinuteWhileTheScreenIsStarted() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val finder = FakeEdgeFinder()
        val viewModel = viewModel(
            recorderWithSamples(), settings = autoSettings(), client = client, finder = finder, cloud = cloud, tokens = FakeTokens(),
            autoEdgeClient = quick,
        )
        runCurrent()
        quick.fail(0, ConnectException("Failed to connect"))
        runCurrent()
        viewModel.onScreenStarted()
        assertEquals(1, finder.searches)

        advanceTimeBy(59_000)
        runCurrent()
        assertEquals(1, quick.requests.size)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals("http://10.0.2.2:8000/v1/health", quick.requests[1].url)
        quick.fail(1, ConnectException("Failed to connect"))
        runCurrent()
        assertEquals(2, finder.searches)
        assertEquals(2, quick.requests.size)

        viewModel.onScreenStopped()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(2, quick.requests.size)
        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(3, quick.requests.size)
        quick.answer(2, 200, edgeHealth)
        runCurrent()
        assertEquals(EdgeStatus.Answering("10.0.2.2:8000", 0L), viewModel.uiState.value.edge)

        advanceTimeBy(180_000)
        runCurrent()
        assertEquals(3, quick.requests.size)
    }

    @Test
    fun aNewEdgeAddressIsCheckedAlsoWhileTheEarlierOneIsBeingChecked() = runTest {
        val quick = FakeThrowClient()
        val viewModel = viewModel(settings = autoSettings(), cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick)
        runCurrent()
        assertEquals("http://10.0.2.2:8000/v1/health", quick.requests.single().url)

        viewModel.onEdgeAddressSave("10.0.2.3:8000")
        runCurrent()
        assertEquals(listOf("http://10.0.2.2:8000/v1/health", "http://10.0.2.3:8000/v1/health"), quick.requests.map { it.url })
        quick.fail(0, ConnectException("Failed to connect"))
        runCurrent()
        assertEquals(EdgeStatus.Unknown, viewModel.uiState.value.edge)
        quick.answer(1, 200, edgeHealth)
        runCurrent()

        assertEquals(EdgeStatus.Answering("10.0.2.3:8000", 0L), viewModel.uiState.value.edge)
    }

    @Test
    fun withoutASavedAddressAutoSearchesOnceAMinuteAndChecksThePcItFinds() = runTest {
        val quick = FakeThrowClient()
        val finder = FakeEdgeFinder()
        val viewModel = viewModel(
            settings = FakeSettings("", RangeSettings(route = Route.AUTO)), finder = finder, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick,
        )
        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(1, finder.searches)

        advanceTimeBy(61_000)
        runCurrent()
        assertEquals(2, finder.searches)
        assertEquals(0, quick.requests.size)
        viewModel.onScreenStopped()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(2, finder.searches)

        finder.found = EdgeAddress("192.168.1.53", 8000)
        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(3, finder.searches)
        assertEquals("http://192.168.1.53:8000/v1/health", quick.requests.single().url)
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        assertEquals(EdgeStatus.Answering("192.168.1.53:8000", 0L), viewModel.uiState.value.edge)

        advanceTimeBy(180_000)
        runCurrent()
        assertEquals(3, finder.searches)
    }

    @Test
    fun onAForcedRouteNothingSearchesForTheEdgeAgain() = runTest {
        val finder = FakeEdgeFinder()
        val viewModel = viewModel(settings = FakeSettings("", RangeSettings(route = Route.CLOUD)), finder = finder, cloud = cloud, tokens = FakeTokens())
        viewModel.onScreenStarted()
        runCurrent()

        advanceTimeBy(180_000)
        runCurrent()

        assertEquals(1, finder.searches)
    }

    @Test
    fun clearingTheSavedAddressOnAutoSearchesForThePcAgain() = runTest {
        val quick = FakeThrowClient()
        val finder = FakeEdgeFinder()
        val viewModel = viewModel(settings = autoSettings(), finder = finder, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick)
        viewModel.onScreenStarted()
        runCurrent()
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        assertEquals(EdgeStatus.Answering("10.0.2.2:8000", 0L), viewModel.uiState.value.edge)

        viewModel.onEdgeAddressSave("")
        finder.found = EdgeAddress("192.168.1.53", 8000)
        advanceTimeBy(61_000)
        runCurrent()

        assertEquals(2, finder.searches)
        assertEquals("http://192.168.1.53:8000/v1/health", quick.requests.last().url)
        quick.answer(quick.requests.lastIndex, 200, edgeHealth)
        runCurrent()
        assertEquals(EdgeStatus.Answering("192.168.1.53:8000", 0L), viewModel.uiState.value.edge)
    }

    @Test
    fun anAutoThrowThatWentToTheCloudFirstIsNeverSentThereTwice() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val viewModel = viewModel(
            recorderWithSamples(), settings = autoSettings(), client = client, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick,
        )
        runCurrent()
        quick.fail(0, ConnectException("Failed to connect"))
        runCurrent()

        viewModel.throwOnce()
        advanceUntilIdle()
        client.fail(0, SocketTimeoutException("timeout"))
        advanceUntilIdle()

        assertEquals("https://disclab-api.example.run.app/v1/throws", client.requests.single().url)
        assertEquals(1, quick.requests.size)
        assertTrue((viewModel.send as SendState.Failed).canSendAgain)
    }

    @Test
    fun anEdgeThatStaysSilentKeepsTheTimeItStoppedAnswering() = runTest {
        var nowMs = 1_000L
        val quick = FakeThrowClient()
        val viewModel = viewModel(settings = autoSettings(), cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick, wallClockMs = { nowMs })
        viewModel.onScreenStarted()
        runCurrent()
        quick.fail(0, ConnectException("Failed to connect"))
        runCurrent()
        assertEquals(EdgeStatus.NotAnswering("10.0.2.2:8000", 1_000L), viewModel.uiState.value.edge)

        nowMs = 62_000L
        advanceTimeBy(61_000)
        runCurrent()
        quick.fail(1, ConnectException("Failed to connect"))
        runCurrent()

        assertEquals(2, quick.requests.size)
        assertEquals(EdgeStatus.NotAnswering("10.0.2.2:8000", 1_000L), viewModel.uiState.value.edge)
    }

    @Test
    fun aNewRoundLeavesARangeThrowThatIsStillComputingAlone() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        viewModel.onPlayHole(false)
        viewModel.throwOnce()
        advanceUntilIdle()
        viewModel.onPlayHole(true)

        viewModel.onNewRound()
        client.answer(0, 200, computedAnswer("t-1"))
        advanceUntilIdle()

        assertNull((viewModel.send as SendState.Computed).hole)
        assertEquals(1, viewModel.uiState.value.stats.of(PowerMode.ENHANCED).attempts)
    }

    @Test
    fun onAutoTheSavesAndReadsGoThroughTheEdgeWhileItAnswers() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val viewModel = autoViewModel(client, quick, FakeSaveStore())
        viewModel.throwOnce()
        advanceUntilIdle()
        quick.answer(1, 200, computedAnswer("mock-id"))
        advanceUntilIdle()

        val save = client.requests.single()
        assertEquals("http://10.0.2.2:8000/v1/results/mock-id", save.url)
        assertEquals("token-1", save.token)
        val figures = Json.parseToJsonElement(save.body.decodeToString()).jsonObject["client"]!!.jsonObject
        assertEquals("edge", figures["route"]!!.jsonPrimitive.content)
        client.answer(0, 200, """{"apiVersion":1,"throwId":"mock-id","stored":true}""")
        advanceUntilIdle()

        viewModel.onSavedOpen()
        runCurrent()
        assertEquals("http://10.0.2.2:8000/v1/results?limit=50", client.requests[1].url)
    }

    @Test
    fun theRouteNotificationIsPostedWhenTheEdgeIsLostAndWhenItIsBack() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val notifier = FakeNotifier()
        val viewModel = viewModel(
            recorderWithSamples(), settings = autoSettings(), client = client, notifier = notifier, cloud = cloud, tokens = FakeTokens(),
            autoEdgeClient = quick,
        )
        runCurrent()
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        viewModel.onScreenStarted()
        assertEquals(emptyList<RouteNotice>(), notifier.routeNotices)

        viewModel.throwOnce()
        advanceUntilIdle()
        quick.fail(1, ConnectException("Failed to connect"))
        runCurrent()
        assertEquals(emptyList<RouteNotice>(), notifier.routeNotices)
        client.answer(0, 200, cloudAnswer("mock-id"))
        runCurrent()
        assertEquals(listOf(RouteNotice.EDGE_LOST), notifier.routeNotices)

        advanceTimeBy(61_000)
        runCurrent()
        quick.answer(2, 200, edgeHealth)
        runCurrent()
        assertEquals(listOf(RouteNotice.EDGE_LOST, RouteNotice.EDGE_BACK), notifier.routeNotices)
    }

    @Test
    fun theRouteNotificationStaysSilentWithoutACloudResultOnTheForcedRoutesAndWhenSwitchedOff() = runTest {
        val checkOnly = FakeNotifier()
        val quick = FakeThrowClient()
        viewModel(recorderWithSamples(), settings = autoSettings(), notifier = checkOnly, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = quick)
        runCurrent()
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        assertEquals(emptyList<RouteNotice>(), checkOnly.routeNotices)

        val forced = FakeNotifier()
        val client = FakeThrowClient()
        val onEdge = viewModel(recorderWithSamples(), settings = FakeSettings(edge), client = client, notifier = forced, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        onEdge.throwOnce()
        advanceUntilIdle()
        client.fail(0, ConnectException("Failed to connect"))
        advanceUntilIdle()
        assertEquals(emptyList<RouteNotice>(), forced.routeNotices)

        val off = FakeNotifier()
        val offClient = FakeThrowClient()
        val offQuick = FakeThrowClient()
        val switchedOff = viewModel(
            recorderWithSamples(), settings = FakeSettings(edge, RangeSettings(route = Route.AUTO, notifications = false)), client = offClient,
            notifier = off, cloud = cloud, tokens = FakeTokens(), autoEdgeClient = offQuick,
        )
        runCurrent()
        offQuick.answer(0, 200, edgeHealth)
        runCurrent()
        switchedOff.throwOnce()
        advanceUntilIdle()
        offQuick.fail(1, ConnectException("Failed to connect"))
        runCurrent()
        offClient.answer(0, 200, cloudAnswer("mock-id"))
        runCurrent()
        assertTrue((switchedOff.send as SendState.Computed).fellBack)
        assertEquals(emptyList<RouteNotice>(), off.routeNotices)
    }

    @Test
    fun aSaveThatWaitedIsNotifiedWhenItIsSavedButAnImmediateOneIsNot() = runTest {
        val client = FakeThrowClient()
        val notifier = FakeNotifier()
        val kept = FakeSaveStore(listOf(StoredSave("old-id", "{\"throwId\":\"old-id\"}", queuedAtMs = 1)))
        viewModel(settings = cloudSettings(), client = client, notifier = notifier, cloud = cloud, tokens = FakeTokens(), saveStore = kept)
        runCurrent()
        client.answer(0, 200, """{"apiVersion":1,"throwId":"old-id","stored":true}""")
        advanceUntilIdle()
        assertEquals(listOf(1), notifier.savedCounts)

        val fresh = FakeNotifier()
        val freshClient = FakeThrowClient()
        val viewModel = viewModel(
            recorderWithSamples(), settings = FakeSettings(edge), client = freshClient, notifier = fresh, cloud = cloud, tokens = FakeTokens(),
            saveStore = FakeSaveStore(),
        )
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        freshClient.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        freshClient.answer(1, 200, """{"apiVersion":1,"throwId":"mock-id","stored":true}""")
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), fresh.savedCounts)

        val off = FakeNotifier()
        val offClient = FakeThrowClient()
        viewModel(
            settings = FakeSettings(edge, RangeSettings(route = Route.CLOUD, notifications = false)), client = offClient, notifier = off, cloud = cloud,
            tokens = FakeTokens(), saveStore = FakeSaveStore(listOf(StoredSave("old-id", "{\"throwId\":\"old-id\"}", queuedAtMs = 1))),
        )
        runCurrent()
        offClient.answer(0, 200, """{"apiVersion":1,"throwId":"old-id","stored":true}""")
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), off.savedCounts)
    }

    /** URL of the mock edge PC's throw endpoint. */
    private val edgeThrows = "http://10.0.2.2:8000/v1/throws"

    /** URL of the mock cloud's throw endpoint. */
    private val cloudThrows = "https://disclab-api.example.run.app/v1/throws"

    private val MainViewModel.evaluationRun get() = checkNotNull(uiState.value.evaluation.run)

    /** Returns the stored answer to the save of [throwId]. */
    private fun storedAnswer(throwId: String) = """{"apiVersion":1,"throwId":"$throwId","stored":true}"""

    /**
     * Returns a view model on the forced edge route with the mock cloud, [log] and the developer
     * export on, whose throw "mock-id" the edge PC computed as the first request of [client], and
     * whose save, with [saveStore], the edge PC stored as the second.
     */
    private fun TestScope.comparingViewModel(
        client: FakeThrowClient,
        log: FakeEvaluationLog,
        haptics: FakeHaptics = FakeHaptics(),
        notifier: FakeNotifier = FakeNotifier(),
        saveStore: FakeSaveStore? = null,
        clockNs: () -> Long = { 0L },
    ): MainViewModel {
        val viewModel = viewModel(
            recorderWithSamples(),
            settings = FakeSettings(edge),
            client = client,
            clockNs = clockNs,
            haptics = haptics,
            notifier = notifier,
            cloud = cloud,
            tokens = FakeTokens(),
            saveStore = saveStore,
            evaluationLog = log,
        )
        runCurrent()
        viewModel.onExportEnabledChange(true)
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, computedAnswer("mock-id"))
        advanceUntilIdle()
        if (saveStore != null) {
            client.answer(1, 200, storedAnswer("mock-id"))
            advanceUntilIdle()
        }
        return viewModel
    }

    /** Answers each request of [client] with an index from [from] until [until] as it is sent, through [answer]. */
    private fun TestScope.answerEach(client: FakeThrowClient, from: Int, until: Int, answer: (Int, FakeThrowClient.Request) -> Unit) {
        for (index in from until until) {
            runCurrent()
            answer(index, client.requests[index])
        }
        advanceUntilIdle()
    }

    /** Answers the throw request [index] of [client] as computed on the tier of its URL. */
    private fun computedOnItsTier(client: FakeThrowClient, index: Int) {
        val request = client.requests[index]
        client.answer(index, 200, if (request.url == cloudThrows) cloudAnswer("mock-id") else computedAnswer("mock-id"))
    }

    @Test
    fun aComparisonReplaysTheLastCaptureOnBothTiersWarmUpsFirstThenTenAlternatingPairs() = runTest {
        val client = FakeThrowClient()
        val log = FakeEvaluationLog()
        val haptics = FakeHaptics()
        val notifier = FakeNotifier()
        val saves = FakeSaveStore()
        val viewModel = comparingViewModel(client, log, haptics, notifier, saves)
        val shown = viewModel.send
        val stats = viewModel.uiState.value.stats
        assertEquals("mock-id", viewModel.uiState.value.evaluation.comparable)

        viewModel.onEvaluationLabelChange(ThrowLabel.HARD)
        viewModel.onCompareLastThrow()
        answerEach(client, 2, 24) { index, _ -> computedOnItsTier(client, index) }

        val replays = client.requests.drop(2)
        val pairs = (1..10).flatMap { if (it % 2 == 1) listOf(edgeThrows, cloudThrows) else listOf(cloudThrows, edgeThrows) }
        assertEquals(listOf(edgeThrows, cloudThrows) + pairs, replays.map { it.url })
        assertTrue(replays.all { it.method == "POST" && it.body.contentEquals(client.requests[0].body) })
        assertEquals(replays.map { if (it.url == cloudThrows) "token-1" else null }, replays.map { it.token })
        val run = viewModel.evaluationRun
        assertEquals(RunKind.COMPARE, run.kind)
        assertFalse(run.running)
        assertEquals(List(2) { RunState.WARMUP } + List(20) { RunState.WARM }, run.rows.map { it.state })
        assertEquals(listOf(null, null) + (1..10).flatMap { listOf(it, it) }, run.rows.map { it.pair })
        assertEquals(replays.map { if (it.url == cloudThrows) "cloud" else "edge" }, run.rows.map { it.tier })
        assertTrue(run.rows.all { it.operation == Operation.COMPUTE && it.label == ThrowLabel.HARD && it.outcome == Outcome.OK })
        assertTrue(run.rows.all { it.sameFlight == true && it.mode == PowerMode.ENHANCED && it.totalMs == 5.72 })
        assertEquals(RouteFigures(attempted = 10, succeeded = 10, medianMs = 0.0), RouteFigures.of(run.rows, Route.CLOUD))
        assertEquals(0, run.flightsDiffering)
        assertEquals(listOf("live", "save") + List(22) { "compute" }, log.rows.map { it.split(",")[4] })
        assertEquals((1..24).map { "$it" }, log.rows.map { it.split(",")[11] })
        assertTrue(log.files.values.single().none { it.contains("token-") })

        assertSame(shown, viewModel.send)
        assertEquals(stats, viewModel.uiState.value.stats)
        assertEquals(1, haptics.results)
        assertEquals(1, saves.puts.size)
        assertTrue(replays.none { it.method == "PUT" })
        assertTrue(notifier.routeNotices.isEmpty())
        assertEquals(CapturePhase.Idle, viewModel.capture.phase)
    }

    @Test
    fun aComparisonWritesARowForEveryRequestWithItsTimeoutOrFailureAndGoesOn() = runTest {
        val client = FakeThrowClient()
        var now = 0L
        val viewModel = comparingViewModel(client, FakeEvaluationLog(), clockNs = { now })

        viewModel.onCompareLastThrow()
        answerEach(client, 1, 23) { index, _ ->
            when (index) {
                2 -> {
                    now += 3_000_000_000
                    client.fail(index, SocketTimeoutException("timeout"))
                }

                3 -> client.fail(index, ConnectException("Failed to connect"))
                4 -> client.answer(index, 503, "Service Unavailable")
                5 -> client.answer(index, 422, """{"error":{"kind":"unusableMotion","reason":"the phone never rested"}}""")
                else -> computedOnItsTier(client, index)
            }
        }

        val rows = viewModel.evaluationRun.rows
        assertEquals(22, rows.size)
        assertEquals(23, client.requests.size)
        assertEquals(Outcome.TIMEOUT, rows[1].outcome)
        assertEquals("SocketTimeoutException", rows[1].error)
        assertEquals(3000.0, rows[1].roundTripMs, 1e-9)
        assertNull(rows[1].httpStatus)
        assertNull(rows[1].responseBytes)
        assertNull(rows[1].sameFlight)
        assertEquals(listOf(Outcome.FAILED, Outcome.FAILED, Outcome.FAILED), rows.subList(2, 5).map { it.outcome })
        assertEquals(listOf("ConnectException", "unreadable", "unusableMotion"), rows.subList(2, 5).map { it.error })
        assertEquals(listOf(null, 503, 422), rows.subList(2, 5).map { it.httpStatus })
        assertTrue(rows.drop(5).all { it.outcome == Outcome.OK && it.sameFlight == true })
        assertEquals(RouteFigures(attempted = 10, succeeded = 9, medianMs = 0.0), RouteFigures.of(rows, Route.EDGE))
        assertEquals(RouteFigures(attempted = 10, succeeded = 8, medianMs = 0.0), RouteFigures.of(rows, Route.CLOUD))
    }

    @Test
    fun aComparisonChecksEachFlightAgainstTheRunsFirstAndShowsHowFarApartTheyLand() = runTest {
        val client = FakeThrowClient()
        val viewModel = comparingViewModel(client, FakeEvaluationLog())
        val moved = computedAnswer("mock-id").replace("[1.0557,17.732,2.492,0.0]", "[1.0557,17.732,2.742,0.0]")

        viewModel.onCompareLastThrow()
        answerEach(client, 1, 23) { index, _ ->
            if (index == 6) client.answer(index, 200, moved) else computedOnItsTier(client, index)
        }

        val run = viewModel.evaluationRun
        assertEquals(listOf(5), run.rows.withIndex().filter { it.value.sameFlight == false }.map { it.index })
        assertEquals(1, run.flightsDiffering)
        assertEquals(0.25, run.largestGapM, 1e-9)
    }

    @Test
    fun anIdleRunStartsOnTheCloudAndAStoppedRunKeepsItsRows() = runTest {
        val client = FakeThrowClient()
        val log = FakeEvaluationLog()
        val viewModel = comparingViewModel(client, log)

        viewModel.onEvaluationAfterIdleChange(true)
        viewModel.onCompareLastThrow()
        runCurrent()
        assertFalse(viewModel.uiState.value.evaluation.afterIdle)
        assertEquals(23, viewModel.evaluationRun.planned)
        assertEquals(cloudThrows, client.requests[1].url)
        client.answer(1, 200, cloudAnswer("mock-id"))
        runCurrent()
        assertEquals(edgeThrows, client.requests[2].url)

        viewModel.onEvaluationStop()
        advanceUntilIdle()

        val run = viewModel.evaluationRun
        assertFalse(run.running)
        assertEquals(listOf(RunState.AFTER_IDLE), run.rows.map { it.state })
        assertEquals(3, client.requests.size)
        assertEquals(listOf("live", "compute"), log.rows.map { it.split(",")[4] })
        assertEquals("afterIdle", log.rows[1].split(",")[10])
        assertEquals("/mock/evaluation/evaluation-19700101T000000Z.csv", viewModel.uiState.value.evaluation.file)
    }

    @Test
    fun aRunNeedsTheExportAComputedThrowAndNoOtherRun() = runTest {
        val refusedClient = FakeThrowClient()
        val refused = viewModel(
            recorderWithSamples(), settings = FakeSettings(edge), client = refusedClient, cloud = cloud, tokens = FakeTokens(),
            evaluationLog = FakeEvaluationLog(),
        )
        runCurrent()
        refused.onExportEnabledChange(true)
        refused.throwOnce()
        advanceUntilIdle()
        refusedClient.answer(0, 422, """{"error":{"kind":"unusableMotion","reason":"never still"}}""")
        advanceUntilIdle()
        refused.onCompareLastThrow()
        advanceUntilIdle()
        assertNull(refused.uiState.value.evaluation.comparable)
        assertNull(refused.uiState.value.evaluation.run)
        assertEquals(1, refusedClient.requests.size)

        val fileClient = FakeThrowClient()
        val fromFile = viewModel(
            store = FakeStore().apply { newestJson = RecordingJson.encode(mockRecording(mockSensors(), emptyList())) },
            settings = FakeSettings(edge), client = fileClient, cloud = cloud, tokens = FakeTokens(),
        )
        runCurrent()
        fromFile.onExportEnabledChange(true)
        fromFile.onSendNewestExport()
        advanceUntilIdle()
        val fileThrow = fileClient.requests[0].body.decodeToString().substringAfter("\"throwId\":\"").substringBefore('"')
        fileClient.answer(0, 200, computedAnswer(fileThrow))
        advanceUntilIdle()
        assertEquals(fileThrow, fromFile.uiState.value.evaluation.comparable)
        assertTrue(fileThrow.isNotEmpty())
        fromFile.onCompareLastThrow()
        runCurrent()
        assertArrayEquals(fileClient.requests[0].body, fileClient.requests[1].body)
        assertTrue(fromFile.uiState.value.evaluation.run!!.running)

        val client = FakeThrowClient()
        val viewModel = comparingViewModel(client, FakeEvaluationLog())
        viewModel.onExportEnabledChange(false)
        viewModel.onCompareLastThrow()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.evaluation.run)
        assertEquals(1, client.requests.size)

        viewModel.onExportEnabledChange(true)
        viewModel.onCompareLastThrow()
        runCurrent()
        viewModel.onCompareLastThrow()
        viewModel.onTimeReads()
        runCurrent()
        assertEquals(1, viewModel.evaluationRun.number)
        assertEquals(2, client.requests.size)
    }

    @Test
    fun aRunNeedsADestinationOnBothTiers() = runTest {
        for (withEdge in listOf(true, false)) {
            val client = FakeThrowClient()
            val viewModel = viewModel(
                recorderWithSamples(),
                settings = if (withEdge) FakeSettings(edge) else FakeSettings(initialRange = RangeSettings(route = Route.CLOUD)),
                client = client,
                cloud = if (withEdge) null else cloud,
                tokens = FakeTokens(),
                evaluationLog = FakeEvaluationLog(),
            )
            runCurrent()
            viewModel.onExportEnabledChange(true)
            viewModel.throwOnce()
            advanceUntilIdle()
            client.answer(0, 200, if (withEdge) computedAnswer("mock-id") else cloudAnswer("mock-id"))
            advanceUntilIdle()
            assertEquals("$withEdge", "mock-id", viewModel.uiState.value.evaluation.comparable)

            viewModel.onCompareLastThrow()
            advanceUntilIdle()

            assertNull("$withEdge", viewModel.uiState.value.evaluation.run)
            assertEquals("$withEdge", 1, client.requests.size)
        }
    }

    @Test
    fun liveAttemptsAndSavesAddRowsWhileTheExportIsOnAndARetryLinksToTheAttemptItRepeats() = runTest {
        val client = FakeThrowClient()
        val quick = FakeThrowClient()
        val log = FakeEvaluationLog()
        var now = 0L
        val viewModel = viewModel(
            recorderWithSamples(),
            settings = autoSettings(),
            client = client,
            clockNs = { now },
            cloud = cloud,
            tokens = FakeTokens(),
            saveStore = FakeSaveStore(),
            autoEdgeClient = quick,
            evaluationLog = log,
        )
        runCurrent()
        quick.answer(0, 200, edgeHealth)
        runCurrent()
        viewModel.onExportEnabledChange(true)

        viewModel.throwOnce()
        advanceUntilIdle()
        quick.fail(1, ConnectException("Failed to connect"))
        runCurrent()
        now += 150_000_000
        client.answer(0, 200, cloudAnswer("mock-id"))
        advanceUntilIdle()
        now += 80_000_000
        client.answer(1, 200, storedAnswer("mock-id"))
        advanceUntilIdle()

        val rows = log.rows.map { it.split(",") }
        assertEquals(listOf("live", "live", "save"), rows.map { it[4] })
        assertEquals(listOf("edge", "cloud", "cloud"), rows.map { it[5] })
        assertEquals(listOf("failed", "ok", "ok"), rows.map { it[13] })
        assertEquals(listOf("", "1", ""), rows.map { it[12] })
        assertEquals(listOf("ConnectException", "", ""), rows.map { it[15] })
        assertEquals(listOf("0.000", "150.000", "80.000"), rows.map { it[16] })
        assertEquals("cloud", rows[1][6])
        assertEquals("%.3f".format(Locale.ROOT, (150_000_000 - MOCK_RELEASE_NS) / 1e6), rows[1][17])
        assertEquals(listOf("", "200", "200"), rows.map { it[14] })

        viewModel.onExportEnabledChange(false)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(3, log.rows.size)
    }

    @Test
    fun timingReadsReadsEachSavedThrowThroughThePcAndFromTheCloudInAlternatingOrder() = runTest {
        val client = FakeThrowClient()
        val log = FakeEvaluationLog()
        var throws = 0
        val viewModel = viewModel(
            recorderWithSamples(),
            settings = FakeSettings(edge),
            client = client,
            newRecordingId = { "mock-id-${++throws}" },
            cloud = cloud,
            tokens = FakeTokens(),
            saveStore = FakeSaveStore(),
            evaluationLog = log,
        )
        runCurrent()
        viewModel.onExportEnabledChange(true)
        for (index in 1..2) {
            viewModel.throwOnce()
            advanceUntilIdle()
            client.answer(client.requests.size - 1, 200, computedAnswer("mock-id-$index"))
            advanceUntilIdle()
            client.answer(client.requests.size - 1, 200, storedAnswer("mock-id-$index"))
            advanceUntilIdle()
        }
        val before = client.requests.size
        val stored = { id: String ->
            ResultsApi.saveBody(id, "session-1", PowerMode.ENHANCED, SaveClient("1.0", Route.EDGE, 40.0, 500.0, 64000, 3700), computedAnswer(id))
        }

        viewModel.onTimeReads()
        answerEach(client, before, before + 4) { index, request ->
            if (index == before + 3) {
                client.fail(index, SocketTimeoutException("timeout"))
            } else {
                client.answer(index, 200, stored(request.url.substringAfterLast('/')))
            }
        }

        val reads = client.requests.drop(before)
        assertEquals(
            listOf(
                "http://10.0.2.2:8000/v1/results/mock-id-1",
                "https://disclab-api.example.run.app/v1/results/mock-id-1",
                "https://disclab-api.example.run.app/v1/results/mock-id-2",
                "http://10.0.2.2:8000/v1/results/mock-id-2",
            ),
            reads.map { it.url },
        )
        assertTrue(reads.all { it.method == "GET" && it.token == "token-1" })
        val run = viewModel.evaluationRun
        assertEquals(RunKind.READS, run.kind)
        assertEquals(4, run.planned)
        assertEquals(listOf(1, 1, 2, 2), run.rows.map { it.pair })
        assertEquals(listOf(1, 2, 1, 2), run.rows.map { it.order })
        assertEquals(listOf(Outcome.OK, Outcome.OK, Outcome.OK, Outcome.TIMEOUT), run.rows.map { it.outcome })
        assertTrue(run.rows.all { it.operation == Operation.READ && it.requestBytes == 0 && it.state == null })
        assertEquals(RouteFigures(attempted = 2, succeeded = 1, medianMs = 0.0), RouteFigures.of(run.rows, Route.EDGE))
        assertEquals(listOf("live", "save", "live", "save", "read", "read", "read", "read"), log.rows.map { it.split(",")[4] })
        assertEquals(null, viewModel.uiState.value.playback)
    }

    /** The wind in the body of the mock client's request; null in calm air. */
    private val FakeThrowClient.Request.wind get() = Json.parseToJsonElement(body.decodeToString()).jsonObject["wind"]

    @Test
    fun aThrowFreezesTheSessionsWindWhileItIsOn() = runTest {
        val client = FakeThrowClient()
        val windSource = FakeWindSource()
        var throws = 0
        val viewModel = viewModel(
            recorderWithSamples(), settings = FakeSettings(edge), client = client, newRecordingId = { "mock-id-${++throws}" }, windSource = windSource,
        )
        runCurrent()
        viewModel.throwOnce()
        advanceUntilIdle()
        assertNull(client.requests[0].wind)
        assertEquals(0, windSource.lookups)

        viewModel.onWindChange(true)
        runCurrent()
        assertEquals(Wind(4.2, 315.0), viewModel.uiState.value.wind.inForce)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(Json.parseToJsonElement("""{"speedMps":4.2,"fromDeg":315.0}"""), client.requests[1].wind)

        client.fail(1, SocketTimeoutException("timeout"))
        advanceUntilIdle()
        viewModel.onWindChange(false)
        viewModel.onSendAgain()
        runCurrent()
        assertArrayEquals(client.requests[1].body, client.requests[2].body)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertNull(client.requests[3].wind)
        viewModel.onWindChange(true)
        runCurrent()
        assertEquals(WindState(on = true, wind = Wind(4.2, 315.0)), viewModel.uiState.value.wind)
        assertEquals(1, windSource.lookups)

        viewModel.onWindRaise(10.0)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(Json.parseToJsonElement("""{"speedMps":10.0,"fromDeg":315.0,"measuredMps":4.2}"""), client.requests[4].wind)
        viewModel.onWindRaise(null)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(Json.parseToJsonElement("""{"speedMps":4.2,"fromDeg":315.0}"""), client.requests[5].wind)
    }

    @Test
    fun anExportSentAgainFliesInTheWindAndACalmReasonShows() = runTest {
        val client = FakeThrowClient()
        val windSource = FakeWindSource(WindResult.None(NoWind.NO_FIX))
        val viewModel = viewModel(
            store = FakeStore().apply { newestJson = RecordingJson.encode(mockRecording(mockSensors(), emptyList())) },
            settings = FakeSettings(edge), client = client, windSource = windSource,
        )
        runCurrent()
        viewModel.onExportEnabledChange(true)
        viewModel.onWindChange(true)
        runCurrent()
        assertEquals(WindState(reason = NoWind.NO_FIX), viewModel.uiState.value.wind)
        viewModel.onSendNewestExport()
        advanceUntilIdle()
        assertNull(client.requests[0].wind)

        windSource.result = WindResult.Found(Wind(7.0, 90.0))
        viewModel.onWindChange(true)
        runCurrent()
        viewModel.onSendNewestExport()
        advanceUntilIdle()
        assertEquals(Json.parseToJsonElement("""{"speedMps":7.0,"fromDeg":90.0}"""), client.requests[1].wind)

        viewModel.onWindRefused()
        runCurrent()
        assertEquals(WindState(wind = Wind(7.0, 90.0), reason = NoWind.REFUSED), viewModel.uiState.value.wind)
    }

    /** The body of the mock client's request as JSON. */
    private val FakeThrowClient.Request.json get() = Json.parseToJsonElement(body.decodeToString()).jsonObject

    private val MainViewModel.round get() = checkNotNull(uiState.value.hole.round)

    /** Returns the answer to the throw [throwId] whose disc rises straight to 5 m above ([xM], [yM]) and drops to the ground there. */
    private fun landedAnswer(throwId: String, xM: Double, yM: Double) = computedAnswer(throwId)
        .replace("[0.5,8.4,1.2,1.9],[1.0557,17.732,2.492,0.0]", "[1.0,$xM,$yM,5.0],[1.5,$xM,$yM,0.0]")

    /** Returns the launch of a request from the lie ([xM], [yM]) with the heading [headingDeg]. */
    private fun launch(xM: Double, yM: Double, headingDeg: Double) =
        Json.parseToJsonElement("""{"teeM":[$xM,$yM],"forwardHeadingDeg":$headingDeg,"releaseHeightM":1.0}""")

    /** Returns a view model that plays the hole on the forced edge route, whose throws are "t-1", "t-2", and so on, and whose rounds "round-1", and so on. */
    private fun TestScope.holeViewModel(
        client: FakeThrowClient,
        tokens: FakeTokens? = null,
        saveStore: FakeSaveStore? = null,
        store: FakeStore = FakeStore(),
        notifier: FakeNotifier = FakeNotifier(),
        notifications: Boolean = true,
    ): MainViewModel {
        var throws = 0
        var rounds = 0
        val viewModel = viewModel(
            recorderWithSamples(), store = store, settings = FakeSettings(edge, RangeSettings(route = Route.EDGE, notifications = notifications)),
            client = client, newRecordingId = { "t-${++throws}" }, notifier = notifier, cloud = cloud, tokens = tokens, saveStore = saveStore,
            newRoundId = { "round-${++rounds}" },
        )
        runCurrent()
        viewModel.onPlayHole(true)
        return viewModel
    }

    @Test
    fun onTheHoleEachThrowGoesFromItsLieTowardTheBasketWithTheSuggestedPower() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(launch(0.0, 0.0, 0.0), client.requests[0].json["launch"])
        assertEquals(Json.parseToJsonElement("[[2.0,15.0],[3.0,19.0],[4.5,22.0],[6.0,24.0]]"), client.requests[0].json["power"]!!.jsonObject["knots"])

        client.answer(0, 200, landedAnswer("t-1", 40.0, 15.0))
        advanceUntilIdle()
        assertEquals(GroundPoint(40.0, 15.0), viewModel.round.lieM)
        assertEquals(PowerMode.APPROACH, viewModel.uiState.value.hole.power)

        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(launch(40.0, 15.0, -45.0), client.requests[1].json["launch"])
        assertEquals(Json.parseToJsonElement("[[0.0,0.0],[6.0,15.0]]"), client.requests[1].json["power"]!!.jsonObject["knots"])
    }

    @Test
    fun anAcceptedThrowOnTheHoleScoresOnceAndIsSavedWithItsScoreAndNotInTheRangesStatistics() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client, FakeTokens(), FakeSaveStore())
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, landedAnswer("t-1", 50.0, 31.0))
        advanceUntilIdle()

        val played = (viewModel.send as SendState.Computed).hole
        assertEquals(viewModel.round.last, played)
        assertEquals(2, viewModel.round.strokes)
        assertEquals(ModeStats(), viewModel.uiState.value.stats.of(PowerMode.ENHANCED))
        val save = client.requests[1]
        assertEquals("PUT", save.method)
        assertEquals("hole", save.json["mode"]!!.jsonPrimitive.content)
        assertEquals(
            Json.parseToJsonElement(
                """{"roundId":"round-1","holeId":"flat-55","holeVersion":1,"throwNumber":1,"lieBeforeM":[0.0,0.0],"lieAfterM":[0.0,0.0],
                "penalty":true,"tapIn":false,"hitTimeS":null,"completed":false,"strokes":2,"par":3}""",
            ),
            save.json["hole"],
        )

        viewModel.onPlaybackOpen()
        assertEquals(played, viewModel.uiState.value.playback!!.hole)
        viewModel.onPlaybackClose()
        viewModel.onPlaybackOpen()
        advanceUntilIdle()
        assertEquals(2, viewModel.round.strokes)
        assertEquals(2, client.requests.size)
    }

    @Test
    fun cancelledRefusedAndFailedThrowsLeaveTheRoundAloneAndARetryScoresOnce() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        val start = viewModel.round
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onInterrupted(CancelReason.APP_PAUSED)
        advanceUntilIdle()
        assertEquals(0, client.requests.size)
        assertSame(start, viewModel.round)

        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 422, """{"apiVersion":1,"throwId":"t-1","error":{"kind":"tooSmall","reason":"too gentle"}}""")
        advanceUntilIdle()
        assertTrue(viewModel.send is SendState.Refused)
        assertSame(start, viewModel.round)

        viewModel.throwOnce()
        advanceUntilIdle()
        client.fail(1, SocketTimeoutException("timeout"))
        advanceUntilIdle()
        assertSame(start, viewModel.round)
        viewModel.onSendAgain()
        runCurrent()
        assertArrayEquals(client.requests[1].body, client.requests[2].body)
        client.answer(2, 200, landedAnswer("t-2", 40.0, 0.0))
        advanceUntilIdle()
        assertEquals(listOf("t-2"), viewModel.round.throws.keys.toList())
        assertEquals(1, viewModel.round.strokes)
    }

    @Test
    fun anExportSentTwiceCountsOnceInTheRound() = runTest {
        val client = FakeThrowClient()
        val store = FakeStore().apply { newestJson = RecordingJson.encode(mockRecording(mockSensors(), emptyList()).copy(recordingId = "file-id")) }
        val viewModel = holeViewModel(client, store = store)
        viewModel.onExportEnabledChange(true)

        for (index in 0..1) {
            viewModel.onSendNewestExport()
            advanceUntilIdle()
            client.answer(index, 200, landedAnswer("file-id", 40.0, 0.0))
            advanceUntilIdle()
            assertEquals(1, viewModel.round.strokes)
        }

        assertEquals(launch(40.0, 0.0, 0.0), client.requests[1].json["launch"])
        assertNull((viewModel.send as SendState.Computed).hole)
    }

    @Test
    fun theChosenPowerIsFrozenInTheRequestAndLastsUntilAThrowIsAccepted() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        viewModel.onHolePowerChange(PowerMode.APPROACH)
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 422, """{"apiVersion":1,"throwId":"t-1","error":{"kind":"tooSmall","reason":"too gentle"}}""")
        advanceUntilIdle()
        assertEquals(PowerMode.APPROACH, viewModel.uiState.value.hole.power)

        viewModel.throwOnce()
        advanceUntilIdle()
        viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0))
        viewModel.onHolePowerChange(PowerMode.REALISTIC)
        assertEquals(PowerMode.APPROACH, viewModel.uiState.value.hole.power)
        assertEquals(Json.parseToJsonElement("[[0.0,0.0],[6.0,15.0]]"), client.requests[1].json["power"]!!.jsonObject["knots"])
        client.answer(1, 200, landedAnswer("t-2", 20.0, 0.0))
        runCurrent()
        assertEquals(PowerMode.APPROACH, (viewModel.send as SendState.Computed).mode)
        assertEquals(PowerMode.ENHANCED, viewModel.uiState.value.hole.power)
    }

    @Test
    fun afterTheHoleIsCompleteFinishDisarmsAndTheNextThrowStartsANewRound() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, landedAnswer("t-1", 55.2, 0.0))
        advanceUntilIdle()
        assertTrue(viewModel.round.completed)
        assertEquals(1, viewModel.round.strokes)

        viewModel.onPlaybackOpen()
        viewModel.onFinish()
        assertNull(viewModel.uiState.value.playback)
        assertEquals(CapturePhase.Idle, viewModel.capture.phase)
        assertEquals("round-1", viewModel.round.id)

        viewModel.onArm()
        assertEquals("round-2", viewModel.round.id)
        assertEquals(Hole.FLAT_55.teeM, viewModel.round.lieM)
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(1, 200, landedAnswer("t-2", 55.2, 0.0))
        advanceUntilIdle()

        // The capture is still armed after a complete round, and its next throw opens a new one too.
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))
        viewModel.onThrowKey(ThrowKey.Up(MOCK_RELEASE_MS, canceled = false))
        advanceUntilIdle()
        assertEquals("round-3", viewModel.round.id)
        assertEquals(launch(0.0, 0.0, 0.0), client.requests[2].json["launch"])
    }

    @Test
    fun aFinishedHoleIsNotifiedOnceWithItsScoreAndNotWithTheSwitchOff() = runTest {
        for (notifications in listOf(true, false)) {
            val client = FakeThrowClient()
            val notifier = FakeNotifier()
            val viewModel = holeViewModel(client, notifier = notifier, notifications = notifications)
            viewModel.throwOnce()
            advanceUntilIdle()
            client.answer(0, 200, landedAnswer("t-1", 50.0, 31.0))
            advanceUntilIdle()
            assertEquals(emptyList<Pair<Int, Int>>(), notifier.finishedHoles)

            // Dropping into the basket finishes the hole after the penalty with 3 strokes.
            viewModel.throwOnce()
            advanceUntilIdle()
            client.answer(1, 200, landedAnswer("t-2", 55.2, 0.0))
            advanceUntilIdle()
            viewModel.onPlaybackOpen()
            viewModel.onRoundPlay()
            viewModel.onRoundPlaybackClose()
            advanceUntilIdle()

            assertEquals(if (notifications) listOf(3 to 3) else emptyList(), notifier.finishedHoles)
        }
    }

    @Test
    fun aCompleteRoundPlaysThrowByThrowAndSendsSavesAndCountsNothing() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(0, 200, landedAnswer("t-1", 50.0, 31.0))
        advanceUntilIdle()
        viewModel.onRoundPlay()
        assertNull(viewModel.uiState.value.roundPlayback)
        viewModel.throwOnce()
        advanceUntilIdle()
        client.answer(1, 200, landedAnswer("t-2", 55.2, 0.0))
        advanceUntilIdle()
        val round = viewModel.round
        viewModel.onPlaybackOpen()

        viewModel.onRoundPlay()

        val playback = viewModel.uiState.value.roundPlayback!!
        assertEquals(listOf("t-1", "t-2"), playback.throws.map { it.throwId })
        assertEquals(round.throws.values.toList(), playback.throws.map { it.hole })
        assertEquals(listOf(true, false), playback.throws.map { it.hole!!.penalty })
        assertNull(playback.readMs)
        assertNull(viewModel.uiState.value.playback)
        assertEquals(CapturePhase.Idle, viewModel.capture.phase)
        assertFalse(viewModel.onThrowKey(ThrowKey.Down(5_000, repeatCount = 0)))

        viewModel.onRoundPlaybackClose()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.roundPlayback)
        assertSame(round, viewModel.round)
        assertEquals(2, client.requests.size)
        viewModel.onNewRound()
        assertEquals(emptyList<SendState.Computed>(), viewModel.uiState.value.roundThrows)
        viewModel.onRoundPlay()
        assertNull(viewModel.uiState.value.roundPlayback)
    }

    /** Returns the stored save of the mock throw [throwId], the throw [number] of the round "old-round". */
    private fun savedOnHole(throwId: String, number: Int) = ResultsApi.saveBody(
        throwId, "s", PowerMode.APPROACH, SaveClient("0.5.0", Route.CLOUD, 120.5, 900.0, 47000, 2100), computedAnswer(throwId),
        HoleThrow(
            "old-round", Hole.FLAT_55, number, GroundPoint(0.0, 0.0), GroundPoint(17.732, 2.492),
            penalty = false, tapIn = false, hitTimeS = null, completed = false, strokes = number,
        ),
    )

    /** Returns the list answer of the round "old-round" with the mock throws "old-2" and "old-1", the newest first. */
    private val savedRoundList = listOf(2, 1).joinToString(",", """{"apiVersion":1,"results":[""", "]}") {
        """{"throwId":"old-$it","sessionId":"s","mode":"hole","powerMode":"approach","tier":"edge","distanceM":17.9,"flightTimeS":1.06,""" +
            """"createdAt":"2026-12-16T18:42:25.390Z","hole":{"roundId":"old-round","throwNumber":$it,"strokes":$it,"par":3,"completed":false}}"""
    }

    @Test
    fun aSavedRoundIsReadThrowByThrowInItsOrderAndPlayed() = runTest {
        var now = 0L
        val client = FakeThrowClient()
        val saves = FakeSaveStore()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, clockNs = { now }, cloud = cloud, tokens = FakeTokens(), saveStore = saves)
        runCurrent()
        viewModel.onSavedOpen()
        runCurrent()
        client.answer(0, 200, savedRoundList)
        runCurrent()

        viewModel.onSavedRoundOpen("another-round")
        runCurrent()
        assertEquals(1, client.requests.size)
        viewModel.onSavedRoundOpen("old-round")
        for (number in 1..2) {
            runCurrent()
            assertEquals("old-round", viewModel.uiState.value.saved!!.reading)
            assertEquals(number + 1, client.requests.size)
            assertEquals("http://10.0.2.2:8000/v1/results/old-$number", client.requests[number].url)
            now += 40_000_000
            client.answer(number, 200, savedOnHole("old-$number", number))
        }
        advanceUntilIdle()

        val playback = viewModel.uiState.value.roundPlayback!!
        assertEquals(listOf("old-1", "old-2"), playback.throws.map { it.throwId })
        assertEquals(listOf(1, 2), playback.throws.map { it.hole!!.number })
        assertEquals(80.0, playback.readMs!!, 1e-9)
        assertNull(viewModel.uiState.value.saved!!.reading)
        assertNull(viewModel.uiState.value.hole.round)
        assertTrue(saves.puts.isEmpty())
        assertEquals(3, client.requests.size)

        viewModel.onRoundPlaybackClose()
        assertNotNull(viewModel.uiState.value.saved)
    }

    @Test
    fun aSavedRoundWithAThrowThatCantBeReadShowsWhyAndOpensNothing() = runTest {
        val client = FakeThrowClient()
        val viewModel = viewModel(settings = FakeSettings(edge), client = client, cloud = cloud, tokens = FakeTokens())
        runCurrent()
        viewModel.onSavedOpen()
        runCurrent()
        client.answer(0, 200, savedRoundList)
        runCurrent()
        viewModel.onSavedRoundOpen("old-round")
        runCurrent()
        client.answer(1, 200, savedOnHole("old-1", 1))
        runCurrent()
        client.fail(2, SocketTimeoutException("timeout"))
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.roundPlayback)
        assertNull(viewModel.uiState.value.saved!!.reading)
        assertEquals(SavedFailure("SocketTimeoutException: timeout", canLoadAgain = true), viewModel.uiState.value.saved!!.readFailure)
    }

    @Test
    fun aNewRoundAbandonsAThrowThatIsNotComputed() = runTest {
        val client = FakeThrowClient()
        val saves = FakeSaveStore()
        val viewModel = holeViewModel(client, FakeTokens(), saves)
        viewModel.throwOnce()
        advanceUntilIdle()

        viewModel.onNewRound()
        client.answer(0, 200, landedAnswer("t-1", 40.0, 0.0))
        advanceUntilIdle()

        assertNull(viewModel.send)
        assertEquals("round-2", viewModel.round.id)
        assertEquals(0, viewModel.round.strokes)
        assertTrue(saves.puts.isEmpty())
        viewModel.onSendAgain()
        runCurrent()
        assertEquals(1, client.requests.size)
    }

    @Test
    fun theRangeAndTheHoleKeepTheirOwnThrows() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client)
        viewModel.throwOnce()
        viewModel.onPlayHole(false)
        assertTrue(viewModel.uiState.value.hole.playing)
        advanceUntilIdle()
        client.answer(0, 200, landedAnswer("t-1", 40.0, 0.0))
        advanceUntilIdle()
        val round = viewModel.round

        viewModel.onPlayHole(false)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(launch(0.0, 0.0, 0.0), client.requests[1].json["launch"])
        client.answer(1, 200, computedAnswer("t-2"))
        advanceUntilIdle()
        assertNull((viewModel.send as SendState.Computed).hole)
        assertEquals(1, viewModel.uiState.value.stats.of(PowerMode.ENHANCED).attempts)
        assertSame(round, viewModel.round)
        assertEquals(listOf("t-1"), viewModel.uiState.value.roundThrows.map { it.throwId })

        viewModel.onPlayHole(true)
        viewModel.throwOnce()
        advanceUntilIdle()
        assertEquals(launch(40.0, 0.0, 0.0), client.requests[2].json["launch"])
    }

    @Test
    fun aSavedThrowOnTheHolePlaysWithItsStopAndScoreAndLeavesTheRoundAlone() = runTest {
        val client = FakeThrowClient()
        val viewModel = holeViewModel(client, FakeTokens(), FakeSaveStore())
        val round = viewModel.round
        val hit = HoleThrow(
            "old-round", Hole.FLAT_55, 2, GroundPoint(41.2, -3.5), GroundPoint(55.0, 0.0),
            penalty = false, tapIn = false, hitTimeS = 0.9, completed = true, strokes = 2,
        )
        viewModel.onSavedOpen()
        runCurrent()
        client.answer(0, 200, savedList("old-id"))
        runCurrent()
        viewModel.onSavedThrowOpen("old-id")
        runCurrent()
        val figures = SaveClient("0.5.0", Route.CLOUD, 120.5, 900.0, 47000, 2100)
        client.answer(1, 200, ResultsApi.saveBody("old-id", "s", PowerMode.APPROACH, figures, computedAnswer("old-id"), hit))
        advanceUntilIdle()

        assertEquals(hit, viewModel.uiState.value.playback!!.hole)
        assertEquals(PowerMode.APPROACH, viewModel.uiState.value.playback!!.mode)
        assertSame(round, viewModel.round)
        assertEquals(2, client.requests.size)
    }
}
