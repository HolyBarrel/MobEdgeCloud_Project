package sapienz.allison.disclab.capture

/** Phase of the throw button. */
sealed interface CapturePhase {
    /** Capture is off and volume-down is passed to the system. */
    data object Idle : CapturePhase

    /** Capture is armed and the next volume-down press starts a throw. */
    data object Ready : CapturePhase

    /** Volume-down is held; [pressTimeMs] is the key-down time in ms (uptimeMillis base). */
    data class Recording(val pressTimeMs: Long) : CapturePhase

    /**
     * Volume-down was released at [releaseTimeMs] and the tail is being recorded; both times are
     * in ms (uptimeMillis base).
     */
    data class Finalizing(val pressTimeMs: Long, val releaseTimeMs: Long) : CapturePhase
}

/** Result of an ended throw; times are in ms (uptimeMillis base). */
sealed interface ThrowOutcome {
    /** Key-down time in ms. */
    val pressTimeMs: Long

    /** Throw released by a key-up at [releaseTimeMs] and recorded to the end of its tail. */
    data class Captured(override val pressTimeMs: Long, val releaseTimeMs: Long) : ThrowOutcome {
        /** Time from press to release in ms. */
        val heldMs: Long get() = releaseTimeMs - pressTimeMs
    }

    /** Throw ended without a release, for [reason]. */
    data class Cancelled(override val pressTimeMs: Long, val reason: CancelReason) : ThrowOutcome
}

/** Cause of a cancelled throw. */
enum class CancelReason {
    /** The key-up had `FLAG_CANCELED` set. */
    KEY_CANCELED,

    /** The Activity paused. */
    APP_PAUSED,

    /** The window lost focus. */
    FOCUS_LOST,

    /** The key was held longer than [CaptureMachine.MAX_HOLD_MS]. */
    HELD_TOO_LONG,
}

/** Current [phase] and the outcome of the most recent throw, [lastThrow]. */
data class CaptureState(
    val phase: CapturePhase = CapturePhase.Idle,
    val lastThrow: ThrowOutcome? = null,
)

/** Input to [CaptureMachine.transition]. */
sealed interface CaptureEvent {
    /** The user armed capture. */
    data object Arm : CaptureEvent

    /** The user disarmed capture. */
    data object Disarm : CaptureEvent

    /** The Activity paused or lost focus, as given by [reason]. */
    data class Interrupted(val reason: CancelReason) : CaptureEvent

    /** The hold timer for the press at [pressTimeMs] expired. */
    data class HoldTimedOut(val pressTimeMs: Long) : CaptureEvent

    /** The tail timer for the press at [pressTimeMs] expired. */
    data class TailElapsed(val pressTimeMs: Long) : CaptureEvent
}

/** A volume-down key event. */
sealed interface ThrowKey : CaptureEvent {
    /** `KeyEvent.getEventTime()` in ms (uptimeMillis base). */
    val eventTimeMs: Long

    /** `ACTION_DOWN`; [repeatCount] is `KeyEvent.getRepeatCount()`. */
    data class Down(override val eventTimeMs: Long, val repeatCount: Int) : ThrowKey

    /** `ACTION_UP`; [canceled] is `KeyEvent.isCanceled()`. */
    data class Up(override val eventTimeMs: Long, val canceled: Boolean) : ThrowKey
}

/** Transition function of the throw button's state machine. */
object CaptureMachine {
    /** Longest accepted hold in ms. */
    const val MAX_HOLD_MS = 5_000L

    /** Returns true when volume-down is consumed in [phase]. */
    fun consumesThrowKey(phase: CapturePhase): Boolean = phase != CapturePhase.Idle

    /** Returns the state after [event], or [state] when [event] does not apply. */
    fun transition(state: CaptureState, event: CaptureEvent): CaptureState {
        val phase = state.phase
        return when (event) {
            CaptureEvent.Arm ->
                if (phase == CapturePhase.Idle) state.copy(phase = CapturePhase.Ready) else state

            // Disarm is ignored while recording or finalizing.
            CaptureEvent.Disarm ->
                if (phase == CapturePhase.Ready) state.copy(phase = CapturePhase.Idle) else state

            // Only a first key-down (repeatCount 0) in Ready starts a throw.
            is ThrowKey.Down ->
                if (phase == CapturePhase.Ready && event.repeatCount == 0) {
                    state.copy(phase = CapturePhase.Recording(pressTimeMs = event.eventTimeMs))
                } else {
                    state
                }

            is ThrowKey.Up -> when {
                phase !is CapturePhase.Recording -> state
                event.canceled -> state.endWith(cancelled(phase, CancelReason.KEY_CANCELED))
                event.eventTimeMs - phase.pressTimeMs > MAX_HOLD_MS ->
                    state.endWith(cancelled(phase, CancelReason.HELD_TOO_LONG))
                else -> state.copy(
                    phase = CapturePhase.Finalizing(phase.pressTimeMs, releaseTimeMs = event.eventTimeMs),
                )
            }

            // An interruption after the release is ignored.
            is CaptureEvent.Interrupted ->
                if (phase is CapturePhase.Recording) {
                    state.endWith(cancelled(phase, event.reason))
                } else {
                    state
                }

            // A timeout for a different press time is ignored.
            is CaptureEvent.HoldTimedOut ->
                if (phase is CapturePhase.Recording && phase.pressTimeMs == event.pressTimeMs) {
                    state.endWith(cancelled(phase, CancelReason.HELD_TOO_LONG))
                } else {
                    state
                }

            // A tail timeout for a different press time is ignored.
            is CaptureEvent.TailElapsed ->
                if (phase is CapturePhase.Finalizing && phase.pressTimeMs == event.pressTimeMs) {
                    state.endWith(ThrowOutcome.Captured(phase.pressTimeMs, phase.releaseTimeMs))
                } else {
                    state
                }
        }
    }

    /** Returns a cancelled outcome for [recording]. */
    private fun cancelled(recording: CapturePhase.Recording, reason: CancelReason) =
        ThrowOutcome.Cancelled(recording.pressTimeMs, reason)

    /** Returns this state in Ready with [outcome] as the last throw. */
    private fun CaptureState.endWith(outcome: ThrowOutcome) =
        copy(phase = CapturePhase.Ready, lastThrow = outcome)
}
