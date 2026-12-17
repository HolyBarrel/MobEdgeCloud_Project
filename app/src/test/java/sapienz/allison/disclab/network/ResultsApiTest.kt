package sapienz.allison.disclab.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.hole.Hole
import sapienz.allison.disclab.hole.HoleThrow

/** Tests the save body, the result URLs, the description of an answer, and the decoding of a list and of a saved throw. */
class ResultsApiTest {
    private val answer = """{"apiVersion":1,"throwId":"t-1","tier":"edge","flight":{"distanceM":61.4,"samples":[[0.0,0.0,0.0,1.0]]}}"""

    private val client = SaveClient("0.4.0", Route.EDGE, roundTripMs = 41.5, releaseToResultMs = 512.25, requestBytes = 47240, responseBytes = 6380)


    private val computed = """
        {"apiVersion":1,"throwId":"t-1","tier":"cloud",
         "release":{"alpha":0.0,"peakSpeedMps":4.37,"virtualSpeedMps":21.247,"directionVsAimDeg":8.0,
          "launchAngleDeg":14.0,"bankVsGripDeg":-21.5,"discLaunchAngleDeg":5.6,"discBankDeg":-10.75,"spinRadS":-62.0},
         "flight":{"distanceM":17.906,"flightTimeS":1.0557,"maxHeightM":1.912,
          "samples":[[0.0,0.0,0.0,1.0],[0.5,8.4,1.2,1.9],[1.0557,17.732,2.492,0.0]]},
         "timings":{"motionMs":3.73,"flightMs":0.8,"totalMs":5.72}}
    """.trimIndent()

    private fun summary(throwId: String, tier: String, distanceM: Double) =
        """{"throwId":"$throwId","sessionId":"s","mode":"range","powerMode":"enhanced","tier":"$tier","distanceM":$distanceM,"flightTimeS":3.1,"createdAt":"2026-12-13T10:43:35.159Z"}"""

    @Test
    fun theSaveBodyHoldsTheAnswerVerbatimAndThePhonesFigures() {
        val body = ResultsApi.saveBody("t-1", "session-1", PowerMode.ENHANCED, client, answer)
        val json = Json.parseToJsonElement(body).jsonObject

        assertTrue(body.contains(",\"result\":$answer}"))
        assertEquals(Json.parseToJsonElement(answer), json["result"])
        assertEquals("t-1", json["throwId"]!!.jsonPrimitive.content)
        assertEquals("session-1", json["sessionId"]!!.jsonPrimitive.content)
        assertEquals("range", json["mode"]!!.jsonPrimitive.content)
        assertEquals("enhanced", json["powerMode"]!!.jsonPrimitive.content)
        val figures = json["client"]!!.jsonObject
        assertEquals("0.4.0", figures["appVersion"]!!.jsonPrimitive.content)
        assertEquals("edge", figures["route"]!!.jsonPrimitive.content)
        assertEquals("41.5", figures["roundTripMs"]!!.jsonPrimitive.content)
        assertEquals("512.25", figures["releaseToResultMs"]!!.jsonPrimitive.content)
        assertEquals("47240", figures["requestBytes"]!!.jsonPrimitive.content)
        assertEquals("6380", figures["responseBytes"]!!.jsonPrimitive.content)
    }

    @Test
    fun aRecordingFromAFileHasNoReleaseToResultTimeAndTheRealisticModeItsName() {
        val body = ResultsApi.saveBody("t-1", "s", PowerMode.REALISTIC, client.copy(releaseToResultMs = null, route = Route.CLOUD), answer)
        val json = Json.parseToJsonElement(body).jsonObject

        assertEquals(JsonNull, json["client"]!!.jsonObject["releaseToResultMs"])
        assertEquals("cloud", json["client"]!!.jsonObject["route"]!!.jsonPrimitive.content)
        assertEquals("realistic", json["powerMode"]!!.jsonPrimitive.content)
    }

    /** A mock second throw of a round, from (41.2, -3.5), that hit the basket 1.32 s after its release. */
    private val hit = HoleThrow(
        roundId = "round-1", hole = Hole.FLAT_55, number = 2, lieBeforeM = GroundPoint(41.2, -3.5), lieAfterM = GroundPoint(55.0, 0.0),
        penalty = false, tapIn = false, hitTimeS = 1.32, completed = true, strokes = 2,
    )

    @Test
    fun aThrowOnAHoleIsSavedWithWhatItDidThere() {
        val body = ResultsApi.saveBody("t-1", "s", PowerMode.APPROACH, client, computed, hit)
        val json = Json.parseToJsonElement(body).jsonObject

        assertEquals("hole", json["mode"]!!.jsonPrimitive.content)
        assertEquals("approach", json["powerMode"]!!.jsonPrimitive.content)
        assertEquals(
            Json.parseToJsonElement(
                """{"roundId":"round-1","holeId":"flat-55","holeVersion":1,"throwNumber":2,"lieBeforeM":[41.2,-3.5],"lieAfterM":[55.0,0.0],
                "penalty":false,"tapIn":false,"hitTimeS":1.32,"completed":true,"strokes":2,"par":3}""",
            ),
            json["hole"],
        )
        assertTrue(body.endsWith(",\"result\":$computed}"))
        // A throw that missed the basket names its missing hit, and one on the range has no hole.
        val missed = ResultsApi.saveBody("t-1", "s", PowerMode.APPROACH, client, computed, hit.copy(hitTimeS = null))
        assertEquals(JsonNull, Json.parseToJsonElement(missed).jsonObject["hole"]!!.jsonObject["hitTimeS"])
        assertNull(Json.parseToJsonElement(ResultsApi.saveBody("t-1", "s", PowerMode.ENHANCED, client, computed)).jsonObject["hole"])
    }

    @Test
    fun aSavedThrowOnAHoleIsReadBackWithItsStopAndScore() {
        val saved = ResultsApi.decodeSaved(ResultsApi.saveBody("t-1", "s", PowerMode.APPROACH, client, computed, hit), "t-1")!!

        assertEquals(hit, saved.hole)
        assertEquals(PowerMode.APPROACH, saved.mode)
        assertNull(ResultsApi.decodeSaved(ResultsApi.saveBody("t-1", "s", PowerMode.ENHANCED, client, computed), "t-1")!!.hole)
    }

    @Test
    fun aSavedThrowOfAnUnknownHoleOrWithAHoleOutOfPlaceIsNull() {
        val body = ResultsApi.saveBody("t-1", "s", PowerMode.APPROACH, client, computed, hit)

        assertNull(ResultsApi.decodeSaved(body.replace("flat-55", "hilly-80"), "t-1"))
        assertNull(ResultsApi.decodeSaved(body.replace("\"holeVersion\":1", "\"holeVersion\":2"), "t-1"))
        assertNull(ResultsApi.decodeSaved(body.replace("\"mode\":\"hole\"", "\"mode\":\"range\""), "t-1"))
        val range = ResultsApi.saveBody("t-1", "s", PowerMode.ENHANCED, client, computed)
        assertNull(ResultsApi.decodeSaved(range.replace("\"mode\":\"range\"", "\"mode\":\"hole\""), "t-1"))
    }

    @Test
    fun theResultUrlJoinsTheServerAndTheEncodedThrowId() {
        assertEquals("http://10.0.2.2:8000/v1/results/t-1", ResultsApi.resultUrl("http://10.0.2.2:8000", "t-1"))
        assertEquals("https://a.run.app/v1/results/a%20b%2Fc", ResultsApi.resultUrl("https://a.run.app/", "a b/c"))
    }

    @Test
    fun anAnswerIsDescribedByItsErrorOrItsStart() {
        assertEquals(
            "HTTP 409 conflict: another body",
            ResultsApi.describe(409, """{"apiVersion":1,"throwId":"t","error":{"kind":"conflict","reason":"another body"}}"""),
        )
        assertEquals("HTTP 503 Service Unavailable", ResultsApi.describe(503, "Service Unavailable\n"))
        assertEquals("HTTP 502", ResultsApi.describe(502, ""))
        assertEquals("HTTP 500 [1,2]", ResultsApi.describe(500, "[1,2]"))
    }

    @Test
    fun theListUrlAsksForTheNewest50() {
        assertEquals("https://a.run.app/v1/results?limit=50", ResultsApi.listUrl("https://a.run.app/"))
        assertEquals("http://10.0.2.2:8000/v1/results?limit=5", ResultsApi.listUrl("http://10.0.2.2:8000", 5))
    }

    @Test
    fun aListIsDecodedInItsOrderWithItsSummaries() {
        val body = """{"apiVersion":1,"results":[${summary("t-2", "cloud", 54.5)},${summary("t-1", "edge", 44.8)}],"more":true}"""

        val list = ResultsApi.decodeList(body)!!

        assertEquals(listOf("t-2", "t-1"), list.map { it.throwId })
        assertEquals(SavedSummary("t-2", "range", "enhanced", "cloud", 54.5, 3.1, "2026-12-13T10:43:35.159Z"), list[0])
        assertEquals(emptyList<SavedSummary>(), ResultsApi.decodeList("""{"apiVersion":1,"results":[]}"""))
    }

    @Test
    fun aListedThrowOnAHoleHasItsPlaceInTheRound() {
        val row = summary("t-3", "cloud", 8.1).replace("\"mode\":\"range\"", "\"mode\":\"hole\"")
            .replace("\"createdAt\"", "\"hole\":{\"roundId\":\"round-1\",\"throwNumber\":3,\"strokes\":4,\"par\":3,\"completed\":true},\"createdAt\"")

        val list = ResultsApi.decodeList("""{"apiVersion":1,"results":[$row,${summary("t-1", "edge", 44.8)}]}""")!!

        assertEquals(SavedHole("round-1", throwNumber = 3, strokes = 4, par = 3, completed = true), list[0].hole)
        assertEquals("hole", list[0].mode)
        assertNull(list[1].hole)
    }

    @Test
    fun aListOfAnotherVersionOrWithMissingFieldsIsNull() {
        assertNull(ResultsApi.decodeList("""{"apiVersion":2,"results":[]}"""))
        assertNull(ResultsApi.decodeList("""{"apiVersion":1}"""))
        assertNull(ResultsApi.decodeList("""{"apiVersion":1,"results":[{"throwId":"t-1"}]}"""))
        assertNull(ResultsApi.decodeList("Service Unavailable"))
    }

    @Test
    fun aSavedThrowIsReadBackFromItsSaveBody() {
        val body = ResultsApi.saveBody("t-1", "s", PowerMode.REALISTIC, client, computed)

        val saved = ResultsApi.decodeSaved(body, "t-1")!!

        assertEquals("t-1", saved.result.throwId)
        assertEquals("cloud", saved.result.tier)
        assertEquals(17.906, saved.result.flight.distanceM, 0.0)
        assertEquals(3, saved.result.flight.samples.size)
        assertEquals(PowerMode.REALISTIC, saved.mode)
        assertEquals(client, saved.client)
        assertNull(ResultsApi.decodeSaved(ResultsApi.saveBody("t-1", "s", PowerMode.ENHANCED, client.copy(releaseToResultMs = null), computed), "t-1")!!.client.releaseToResultMs)
    }

    @Test
    fun aSavedThrowOfAnotherThrowAnUnknownModeOrRouteOrAnUncomputedResultIsNull() {
        val body = ResultsApi.saveBody("t-1", "s", PowerMode.ENHANCED, client, computed)

        assertNull(ResultsApi.decodeSaved(body, "t-2"))
        assertNull(ResultsApi.decodeSaved(body.replace("\"powerMode\":\"enhanced\"", "\"powerMode\":\"turbo\""), "t-1"))
        assertNull(ResultsApi.decodeSaved(body.replace("\"route\":\"edge\"", "\"route\":\"moon\""), "t-1"))
        assertNull(ResultsApi.decodeSaved(ResultsApi.saveBody("t-1", "s", PowerMode.ENHANCED, client, """{"apiVersion":1,"throwId":"t-1","tier":"edge"}"""), "t-1"))
        assertNull(ResultsApi.decodeSaved("[]", "t-1"))
    }
}
