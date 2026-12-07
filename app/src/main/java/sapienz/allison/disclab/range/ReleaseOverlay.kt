package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.ThrowResult
import sapienz.allison.disclab.settings.SpeedUnit
import java.util.Locale

/**
 * The playback's overlay of a computed throw's release: [speed] is the disc's release speed as
 * text and [caption] names the figure and the power mode. [clipped] marks a throw whose power
 * comes from the turn rate.
 */
data class ReleaseOverlay(val speed: String, val caption: String, val clipped: Boolean) {
    companion object {
        /**
         * Returns the overlay of [result]: [speedPattern] filled with the disc's release speed in
         * [unit] and [captionPattern] with [powerMode], the name of the power mode, both formatted
         * for [locale].
         */
        fun of(
            result: ThrowResult,
            speedPattern: String,
            captionPattern: String,
            powerMode: String,
            unit: SpeedUnit,
            locale: Locale,
        ) = ReleaseOverlay(
            speed = String.format(locale, speedPattern, unit.of(result.release.virtualSpeedMps)),
            caption = String.format(locale, captionPattern, powerMode),
            clipped = result.release.clippedSamples > 0,
        )
    }
}
