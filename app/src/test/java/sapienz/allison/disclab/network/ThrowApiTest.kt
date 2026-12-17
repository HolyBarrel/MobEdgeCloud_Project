package sapienz.allison.disclab.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.wind.Wind

/** Tests [ThrowApi]'s request body and answer decoding, and [EdgeAddress.parse], on mock JSON texts. */
class ThrowApiTest {
    /** A mock recording's JSON text. */
    private val recordingJson = """{"formatVersion":2,"recordingId":"mock-id","values":[[0.5,null,-1.25E-4]]}"""

    /** The documented answer to a computed throw, with fields the app doesn't read. */
    private val computed = """
        {"apiVersion":1,"throwId":"mock-id","tier":"edge",
         "release":{"alpha":0.25,"peakSpeedMps":4.37,"effectiveSpeedMps":4.31,"virtualSpeedMps":17.481,
          "directionVsAimDeg":8.0,"launchAngleDeg":14.0,"bankVsGripDeg":-21.5,"peakTimeMs":-80.0,"effectiveTimeMs":-60.0,
          "discLaunchAngleDeg":5.6,"discBankDeg":-10.75,"handTurnRadS":-6.2,"spinRadS":-62.0,
          "clippedSamples":0,"peakSpeedFrom":"velocity","peakTurnRadS":8.4,"stillWindow":"hold"},
         "flight":{"model":"ballistic-1","launchHeadingDeg":8.0,"sampleIntervalMs":20,
          "samples":[[0.0,0.0,0.0,1.0],[1.0557,17.732,2.492,0.0]],"landingM":[17.732,2.492],
          "distanceM":17.906,"flightTimeS":1.0557,"maxHeightM":1.912},
         "timings":{"motionMs":3.73,"flightMs":0.8,"totalMs":5.72}}
    """.trimIndent()

    @Test
    fun theRequestHoldsTheRecordingVerbatimWithTheRangeSettings() {
        val body = ThrowApi.requestBody("mock-id", recordingJson, PowerMode.ENHANCED)

        assertTrue(body.contains("\"recording\":$recordingJson,"))
        val expected = """
            {"throwId":"mock-id","recording":$recordingJson,
             "release":{"alpha":0.0,"launchScale":0.4,"launchLimitsDeg":[-5.0,20.0],"bankScale":0.5},
             "power":{"knots":[[2.0,15.0],[3.0,19.0],[4.5,22.0],[6.0,24.0]]},
             "launch":{"teeM":[0.0,0.0],"forwardHeadingDeg":0.0,"releaseHeightM":1.0}}
        """.trimIndent()
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(body))
    }

    @Test
    fun aRealisticRequestHoldsTheIdentityAsKnots() {
        val body = Json.parseToJsonElement(ThrowApi.requestBody("mock-id", recordingJson, PowerMode.REALISTIC))

        val knots = body.jsonObject["power"]!!.jsonObject["knots"]
        assertEquals(Json.parseToJsonElement("[[0.0,0.0],[50.0,50.0]]"), knots)
    }

    @Test
    fun aThrowOnAHoleIsLaunchedFromItsLieTowardTheBasket() {
        val body = ThrowApi.requestBody("mock-id", recordingJson, PowerMode.APPROACH, fromM = GroundPoint(41.2, -3.5), headingDeg = 14.25)

        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals(Json.parseToJsonElement("""{"teeM":[41.2,-3.5],"forwardHeadingDeg":14.25,"releaseHeightM":1.0}"""), json["launch"])
        assertEquals(Json.parseToJsonElement("[[0.0,0.0],[6.0,15.0]]"), json["power"]!!.jsonObject["knots"])
    }

    @Test
    fun theThrowIdIsAJsonString() {
        val body = ThrowApi.requestBody("a\"b\\c", "{}", PowerMode.ENHANCED)

        assertEquals(JsonPrimitive("a\"b\\c"), Json.parseToJsonElement(body).jsonObject["throwId"])
    }

    @Test
    fun aRequestHoldsItsWindAndNoneInCalmAir() {
        val windy = Json.parseToJsonElement(ThrowApi.requestBody("mock-id", recordingJson, PowerMode.ENHANCED, Wind(4.2, 315.0))).jsonObject

        assertEquals(Json.parseToJsonElement("""{"speedMps":4.2,"fromDeg":315.0}"""), windy["wind"])
        val calm = Json.parseToJsonElement(ThrowApi.requestBody("mock-id", recordingJson, PowerMode.ENHANCED)).jsonObject
        assertEquals(calm, windy - "wind")
    }

    @Test
    fun aRaisedWindIsSentAndReadBackWithItsMeasuredSpeed() {
        val raised = Wind(10.0, 60.0, measuredMps = 0.8)
        val wind = """{"speedMps":10.0,"fromDeg":60.0,"measuredMps":0.8}"""

        val request = Json.parseToJsonElement(ThrowApi.requestBody("mock-id", recordingJson, PowerMode.ENHANCED, raised)).jsonObject
        assertEquals(Json.parseToJsonElement(wind), request["wind"])
        val answer = ThrowApi.decode(200, computed.replace("\"maxHeightM\":1.912}", "\"maxHeightM\":1.912,\"wind\":$wind}"), "mock-id")
        assertEquals(raised, (answer as Answer.Computed).result.flight.wind)
    }

    @Test
    fun aWindyAnswerIsDecodedWithItsWindAndItsPathWithoutIt() {
        val windy = computed.replace(
            "\"maxHeightM\":1.912}",
            "\"maxHeightM\":1.912,\"wind\":{\"speedMps\":4.2,\"fromDeg\":315.0}," +
                "\"calm\":{\"distanceM\":16.5,\"landingM\":[16.4,1.8],\"pathM\":[[0.0,0.0],[16.4,1.8]]}}",
        )
        fun flight(body: String) = (ThrowApi.decode(200, body, "mock-id") as Answer.Computed).result.flight

        assertEquals(Wind(4.2, 315.0), flight(windy).wind)
        assertEquals(CalmFlight(16.5, listOf(GroundPoint(0.0, 0.0), GroundPoint(16.4, 1.8))), flight(windy).calm)
        assertNull(flight(computed).wind)
        assertNull(flight(computed).calm)
    }

    @Test
    fun aComputedThrowIsDecodedWithItsFigures() {
        val expected = ThrowResult(
            apiVersion = 1,
            throwId = "mock-id",
            tier = "edge",
            release = ReleaseResult(
                alpha = 0.25,
                peakSpeedMps = 4.37,
                virtualSpeedMps = 17.481,
                directionVsAimDeg = 8.0,
                launchAngleDeg = 14.0,
                bankVsGripDeg = -21.5,
                discLaunchAngleDeg = 5.6,
                discBankDeg = -10.75,
                spinRadS = -62.0,
                clippedSamples = 0,
                peakTurnRadS = 8.4,
                stillWindow = "hold",
            ),
            flight = FlightResult(
                distanceM = 17.906,
                flightTimeS = 1.0557,
                maxHeightM = 1.912,
                samples = listOf(FlightSample(0.0, 0.0, 0.0, 1.0), FlightSample(1.0557, 17.732, 2.492, 0.0)),
            ),
            timings = ServerTimings(motionMs = 3.73, flightMs = 0.8, totalMs = 5.72),
        )

        assertEquals(Answer.Computed(expected), ThrowApi.decode(200, computed, "mock-id"))
    }

    @Test
    fun aClippedThrowIsDecodedWithItsClippingAndItsStillWindow() {
        val clipped = computed.replace(
            "\"clippedSamples\":0,\"peakSpeedFrom\":\"velocity\",\"peakTurnRadS\":8.4,\"stillWindow\":\"hold\"",
            "\"clippedSamples\":26,\"peakSpeedFrom\":\"turnRate\",\"peakTurnRadS\":18.8,\"stillWindow\":\"calmest\"",
        )

        val release = (ThrowApi.decode(200, clipped, "mock-id") as Answer.Computed).result.release

        assertEquals(26, release.clippedSamples)
        assertEquals(18.8, release.peakTurnRadS, 0.0)
        assertEquals(ThrowApi.CALMEST, release.stillWindow)
    }

    @Test
    fun anAnswerWithoutTheClippingFieldsIsAnUnclippedThrowThatRestedInTheHold() {
        val older = computed.replace(Regex(""",\s*"clippedSamples".*"stillWindow":"hold""""), "")

        val release = (ThrowApi.decode(200, older, "mock-id") as Answer.Computed).result.release

        assertTrue(!older.contains("clippedSamples") && !older.contains("stillWindow"))
        assertEquals(0, release.clippedSamples)
        assertEquals(0.0, release.peakTurnRadS, 0.0)
        assertEquals("hold", release.stillWindow)
    }

    @Test
    fun anAnswerForAnotherThrowOrApiVersionIsUnreadable() {
        val otherVersion = computed.replace("\"apiVersion\":1", "\"apiVersion\":2")

        assertEquals(Answer.Unreadable("HTTP 200 for the throw mock-id"), ThrowApi.decode(200, computed, "other-id"))
        assertEquals(Answer.Unreadable("HTTP 200 with API version 2"), ThrowApi.decode(200, otherVersion, "mock-id"))
    }

    @Test
    fun aRefusalIsDecodedWithItsKindAndReason() {
        val tooSmall = """
            {"apiVersion":1,"throwId":"mock-id",
             "error":{"kind":"tooSmall","reason":"the peak speed of 1.40 m/s is below 1.5 m/s"}}
        """.trimIndent()
        val badRequest = """{"apiVersion":1,"throwId":null,"error":{"kind":"badRequest","reason":"not JSON"}}"""

        assertEquals(
            Answer.Refused(422, "tooSmall", "the peak speed of 1.40 m/s is below 1.5 m/s"),
            ThrowApi.decode(422, tooSmall, "mock-id"),
        )
        assertEquals(Answer.Refused(400, "badRequest", "not JSON"), ThrowApi.decode(400, badRequest, "mock-id"))
    }

    @Test
    fun anAnswerOutsideTheApiIsUnreadable() {
        val serverError = ThrowApi.decode(500, "Internal Server Error", "mock-id")
        val missingFields = ThrowApi.decode(200, """{"apiVersion":1,"throwId":"mock-id"}""", "mock-id")

        assertTrue(serverError is Answer.Unreadable && serverError.message.startsWith("HTTP 500: "))
        assertTrue(missingFields is Answer.Unreadable && missingFields.message.startsWith("HTTP 200: "))
    }

    @Test
    fun aFlightWithoutUsableSamplesIsUnreadable() {
        val samples = "[[0.0,0.0,0.0,1.0],[1.0557,17.732,2.492,0.0]]"
        val broken = listOf("[]", "[[0.0,0.0,1.0],[1.0557,17.732,2.492,0.0]]", "[[1.0557,17.732,2.492,0.0],[0.0,0.0,0.0,1.0]]")

        for (replacement in broken) {
            val answer = ThrowApi.decode(200, computed.replace(samples, replacement), "mock-id")
            assertTrue(replacement, answer is Answer.Unreadable)
        }
    }

    @Test
    fun onlyAnEdgePcsHealthAnswerOfTheApisVersionConfirmsTheEdge() {
        assertTrue(ThrowApi.isEdgeHealth(200, """{"apiVersion":1,"status":"ok","tier":"edge"}"""))
        assertTrue(ThrowApi.isEdgeHealth(200, """{"apiVersion":1,"tier":"edge","build":"x"}"""))
        assertFalse(ThrowApi.isEdgeHealth(200, """{"apiVersion":1,"status":"ok","tier":"cloud"}"""))
        assertFalse(ThrowApi.isEdgeHealth(200, """{"apiVersion":2,"status":"ok","tier":"edge"}"""))
        assertFalse(ThrowApi.isEdgeHealth(200, """{"status":"ok","tier":"edge"}"""))
        assertFalse(ThrowApi.isEdgeHealth(503, """{"apiVersion":1,"status":"ok","tier":"edge"}"""))
        assertFalse(ThrowApi.isEdgeHealth(200, "<html>Sign in to the Wi-Fi</html>"))
    }

    @Test
    fun anAddressIsAHostWithAnOptionalPort() {
        assertEquals(EdgeAddress("192.168.5.200", 8000), EdgeAddress.parse("192.168.5.200:8000"))
        assertEquals(EdgeAddress("10.0.2.2", 8000), EdgeAddress.parse(" 10.0.2.2 "))
        assertEquals(EdgeAddress("my-pc.local", 65_535), EdgeAddress.parse("my-pc.local:65535"))
        assertEquals("10.0.2.2:8000", EdgeAddress("10.0.2.2", 8000).toString())
        assertEquals("http://10.0.2.2:8000/v1/throws", EdgeAddress("10.0.2.2", 8000).throwsUrl)
        assertEquals("http://10.0.2.2:8000/v1/health", EdgeAddress("10.0.2.2", 8000).healthUrl)
    }

    @Test
    fun otherTextIsNoAddress() {
        val texts = listOf(
            "", " ", ":8000", "10.0.2.2:", "10.0.2.2:0", "10.0.2.2:65536", "10.0.2.2:123456", "10.0.2.2:80a",
            "http://10.0.2.2:8000", "10.0.2.2/v1", "10..0.2.2", ".10.0.2.2", "my pc:8000", "[::1]:8000",
        )

        for (text in texts) assertNull(text, EdgeAddress.parse(text))
    }
}
