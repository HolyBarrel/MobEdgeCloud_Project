package sapienz.allison.disclab

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import sapienz.allison.disclab.calibration.AimStatus
import sapienz.allison.disclab.calibration.AimStep
import sapienz.allison.disclab.calibration.mockPose
import sapienz.allison.disclab.capture.AppInfo
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CaptureMachine.MAX_HOLD_MS
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.DeviceInfo
import sapienz.allison.disclab.capture.MOCK_OFFSET_NS
import sapienz.allison.disclab.capture.MOCK_PRESS_MS
import sapienz.allison.disclab.capture.MOCK_PRESS_NS
import sapienz.allison.disclab.capture.MOCK_RELEASE_MS
import sapienz.allison.disclab.capture.MOCK_RELEASE_NS
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.RecordingJson
import sapienz.allison.disclab.capture.RotationSample
import sapienz.allison.disclab.capture.ThrowKey
import sapienz.allison.disclab.capture.ThrowOutcome
import sapienz.allison.disclab.capture.mockSamples
import java.io.IOException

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

    private fun viewModel(recorder: FakeRecorder = FakeRecorder(), store: FakeStore = FakeStore()) =
        MainViewModel(
            recorder = recorder,
            store = store,
            app = app,
            device = device,
            newRecordingId = { "mock-id" },
            wallClockMs = { 0L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )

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
    private fun aimingRecorder() = FakeRecorder(MotionStream.ACCELEROMETER, MotionStream.GAME_ROTATION_VECTOR)

    /** Gives [recorder] the sample [poseAt] returns every 10 ms from [fromMs] through [toMs], and ticks the aim step after each. */
    private fun MainViewModel.tickAim(recorder: FakeRecorder, fromMs: Long, toMs: Long, poseAt: (Long) -> RotationSample) {
        for (t in fromMs..toMs step 10) {
            recorder.rotation = poseAt(t)
            onAimTick()
        }
    }

    @Test
    fun aimingOpensTheAimStepAndDisarmsCapture() {
        val viewModel = viewModel(aimingRecorder())
        viewModel.onArm()

        viewModel.onAimStart()

        assertEquals(CapturePhase.Idle, viewModel.capture.phase)
        assertEquals(AimStep(AimStatus.WAITING), viewModel.uiState.value.aimStep)
    }

    @Test
    fun aimingIsIgnoredWhileAThrowIsRecorded() {
        val viewModel = viewModel(aimingRecorder())
        viewModel.onArm()
        viewModel.onThrowKey(ThrowKey.Down(MOCK_PRESS_MS, repeatCount = 0))

        viewModel.onAimStart()

        assertTrue(viewModel.capture.phase is CapturePhase.Recording)
        assertNull(viewModel.uiState.value.aimStep)
    }

    @Test
    fun aSteadyUprightPhoneSetsTheAimAndClosesTheStep() {
        val recorder = aimingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onAimStart()

        viewModel.tickAim(recorder, 0, 500) { mockPose(120.0, timeMs = it) }

        assertEquals(AimStep(AimStatus.READY, canConfirm = true), viewModel.uiState.value.aimStep)
        viewModel.onAimConfirm()
        val state = viewModel.uiState.value
        assertNull(state.aimStep)
        assertEquals(120.0, state.aim!!.headingDeg, 1e-3)
        assertEquals(0.0, state.aim!!.elevationDeg, 1e-3)
        assertEquals(500_000_000L, state.aim!!.takenAtNs)
    }

    @Test
    fun aConfirmBeforeThePhoneIsSteadyChangesNothing() {
        val recorder = aimingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onAimStart()
        viewModel.tickAim(recorder, 0, 200) { mockPose(120.0, timeMs = it) }

        viewModel.onAimConfirm()

        assertEquals(AimStep(AimStatus.UNSTEADY), viewModel.uiState.value.aimStep)
        assertNull(viewModel.uiState.value.aim)
    }

    @Test
    fun aPhoneLyingFlatIsAskedToStandUpAndCannotConfirm() {
        val recorder = aimingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onAimStart()
        viewModel.tickAim(recorder, 0, 1000) { RotationSample(it * 1_000_000, 0f, 0f, 0f, 1f) }

        viewModel.onAimConfirm()

        assertEquals(AimStep(AimStatus.NOT_UPRIGHT), viewModel.uiState.value.aimStep)
        assertNull(viewModel.uiState.value.aim)
    }

    @Test
    fun cancellingClosesTheStepAndKeepsThePreviousAim() {
        val recorder = aimingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onAimStart()
        viewModel.tickAim(recorder, 0, 500) { mockPose(120.0, timeMs = it) }
        viewModel.onAimConfirm()
        viewModel.onAimStart()
        viewModel.tickAim(recorder, 1_000, 1_500) { mockPose(60.0, timeMs = it) }

        viewModel.onAimCancel()

        assertNull(viewModel.uiState.value.aimStep)
        assertEquals(120.0, viewModel.uiState.value.aim!!.headingDeg, 1e-3)
    }

    @Test
    fun stoppingTheScreenRestartsTheAimStep() {
        val recorder = aimingRecorder()
        val viewModel = viewModel(recorder)
        viewModel.onAimStart()
        viewModel.tickAim(recorder, 0, 500) { mockPose(120.0, timeMs = it) }

        viewModel.onScreenStopped()
        viewModel.onAimConfirm()

        assertEquals(AimStep(AimStatus.WAITING), viewModel.uiState.value.aimStep)
        assertNull(viewModel.uiState.value.aim)
    }

    @Test
    fun withoutARotationSensorTheAimStepSaysSo() {
        val viewModel = viewModel()

        viewModel.onAimStart()
        viewModel.onAimTick()

        assertEquals(AimStep(AimStatus.NO_SENSOR), viewModel.uiState.value.aimStep)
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
}
