package sapienz.allison.disclab.wind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Tests [OpenMeteo]'s URL and the decoding of its answers. */
class OpenMeteoTest {
    /** Returns an answer with the wind's [speed] and [direction] as JSON text, among the fields that Open-Meteo sends. */
    private fun answer(speed: String, direction: String) = """
        {"latitude":41.895107,"longitude":12.526347,"elevation":58.0,"current_units":{"wind_speed_10m":"m/s","wind_direction_10m":"°"},
         "current":{"time":"2026-12-15T16:45","interval":900,"wind_speed_10m":$speed,"wind_direction_10m":$direction}}
    """.trimIndent()

    @Test
    fun theUrlAsksForTheCurrentWindWithTheCoordinatesRoundedToAHundredthOfADegree() {
        assertEquals(
            "https://api.open-meteo.com/v1/forecast?latitude=41.90&longitude=12.50" +
                "&current=wind_speed_10m,wind_direction_10m&wind_speed_unit=ms",
            OpenMeteo.url(Coordinates(41.8967, 12.4964)),
        )
    }

    @Test
    fun theCoordinatesHaveADecimalPointInEveryLocaleAndKeepTheirSign() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val url = OpenMeteo.url(Coordinates(-33.8688, -0.004))
            assertEquals("latitude=-33.87&longitude=0.00", url.substringAfter('?').substringBefore("&current"))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun anAnswerGivesTheSpeedAndTheDirectionTheWindComesFrom() {
        assertEquals(Wind(0.58, 59.0), OpenMeteo.wind(200, answer("0.58", "59")))
        assertEquals(Wind(0.0, 0.0), OpenMeteo.wind(200, answer("0", "360")))
        assertEquals(Wind(50.0, 359.5), OpenMeteo.wind(200, answer("50.0", "359.5")))
    }

    @Test
    fun anAnswerThatDoesNotCheckGivesNoWind() {
        val bodies = mapOf(
            "a negative speed" to answer("-0.1", "59"),
            "a wind the throw API refuses" to answer("50.1", "59"),
            "a speed that is too large to be finite" to answer("1e400", "59"),
            "NaN" to answer("NaN", "59"),
            "a missing speed" to answer("null", "59"),
            "a negative direction" to answer("4.0", "-1"),
            "a direction past a full turn" to answer("4.0", "360.5"),
            "no current weather" to """{"latitude":41.9}""",
            "a page" to "<html>Sign in to the Wi-Fi</html>",
        )

        for ((name, body) in bodies) assertNull(name, OpenMeteo.wind(200, body))
        assertNull(OpenMeteo.wind(503, answer("4.0", "59")))
    }
}
