package sapienz.allison.disclab.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Vibrations that mark a throw's moments. */
interface Haptics {
    /** Confirms that a throw's release was recorded. */
    fun releaseRecorded()

    /** Says that a throw's result is ready. */
    fun resultReady()
}

/** [Haptics] on [vibrator]: one short pulse for the release and two for the result; does nothing without a vibrator. */
class VibratorHaptics(private val vibrator: Vibrator?) : Haptics {
    override fun releaseRecorded() = vibrate(VibrationEffect.createOneShot(PULSE_MS, VibrationEffect.DEFAULT_AMPLITUDE))

    override fun resultReady() = vibrate(VibrationEffect.createWaveform(longArrayOf(0, PULSE_MS, PAUSE_MS, PULSE_MS), -1))

    /** Plays [effect] when the device can vibrate. */
    private fun vibrate(effect: VibrationEffect) {
        val device = vibrator ?: return
        if (device.hasVibrator()) device.vibrate(effect)
    }

    companion object {
        /** Length of a pulse in ms. */
        private const val PULSE_MS = 40L

        /** Length of the pause between two pulses in ms. */
        private const val PAUSE_MS = 90L

        /** Returns the haptics on the default vibrator of [context]. */
        fun of(context: Context): VibratorHaptics = VibratorHaptics(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                context.getSystemService(Vibrator::class.java)
            },
        )
    }
}
