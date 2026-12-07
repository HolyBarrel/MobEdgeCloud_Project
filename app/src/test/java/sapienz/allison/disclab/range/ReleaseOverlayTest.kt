package sapienz.allison.disclab.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.FlightSample
import sapienz.allison.disclab.network.ReleaseResult
import sapienz.allison.disclab.network.ServerTimings
import sapienz.allison.disclab.network.ThrowResult
import sapienz.allison.disclab.settings.SpeedUnit
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Tests [ReleaseOverlay] on mock computed throws, with the patterns of the app's string resources. */
class ReleaseOverlayTest {
    /** The app's string resources by name. */
    private val strings: Map<String, String> = run {
        // The path is relative to the module directory.
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        (0 until nodes.length).associate { index ->
            val node = nodes.item(index) as Element
            node.getAttribute("name") to node.textContent
        }
    }

    /** Returns a mock computed throw with [clippedSamples] accelerometer samples at the sensor's limit. */
    private fun computed(clippedSamples: Int = 0) = ThrowResult(
        apiVersion = 1,
        throwId = "mock-id",
        tier = "edge",
        release = ReleaseResult(
            alpha = 0.0,
            peakSpeedMps = 3.16,
            virtualSpeedMps = 19.64,
            directionVsAimDeg = 8.0,
            launchAngleDeg = 14.0,
            bankVsGripDeg = -21.5,
            discLaunchAngleDeg = 5.6,
            discBankDeg = -10.75,
            spinRadS = -62.0,
            clippedSamples = clippedSamples,
        ),
        flight = FlightResult(
            distanceM = 48.2,
            flightTimeS = 3.1,
            maxHeightM = 4.2,
            samples = listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(3.1, 48.1, 2.5, 0.0)),
        ),
        timings = ServerTimings(motionMs = 3.7, flightMs = 0.8, totalMs = 5.7),
    )

    /** Returns the overlay of [result] with the app's patterns and power mode, in [unit] and formatted for [locale]. */
    private fun overlay(result: ThrowResult, locale: Locale = Locale.US, unit: SpeedUnit = SpeedUnit.MPS) = ReleaseOverlay.of(
        result,
        strings.getValue(if (unit == SpeedUnit.KMH) "playback_release_speed_kmh" else "playback_release_speed"),
        strings.getValue("playback_release_caption"),
        strings.getValue("power_mode_enhanced"),
        unit,
        locale,
    )

    @Test
    fun theOverlayShowsTheDiscsReleaseSpeedAndThePowerMode() {
        val overlay = overlay(computed())

        assertEquals("19.6 m/s", overlay.speed)
        assertEquals("Release speed · Enhanced", overlay.caption)
        assertFalse(overlay.clipped)
    }

    @Test
    fun theSpeedHasTheLocalesDecimalSeparator() {
        assertEquals("19,6 m/s", overlay(computed(), Locale.ITALY).speed)
    }

    @Test
    fun inKilometersPerHourTheSpeedIsThreePointSixTimesItsValueInMetersPerSecond() {
        assertEquals("70.7 km/h", overlay(computed(), unit = SpeedUnit.KMH).speed)
        assertEquals("70,7 km/h", overlay(computed(), Locale.ITALY, SpeedUnit.KMH).speed)
    }

    @Test
    fun aClippedThrowIsMarked() {
        assertTrue(overlay(computed(clippedSamples = 26)).clipped)
    }
}
