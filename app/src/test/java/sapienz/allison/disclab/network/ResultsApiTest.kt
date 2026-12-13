package sapienz.allison.disclab.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun theListUrlAsksForTheNewest20() {
        assertEquals("https://a.run.app/v1/results?limit=20", ResultsApi.listUrl("https://a.run.app/"))
        assertEquals("http://10.0.2.2:8000/v1/results?limit=5", ResultsApi.listUrl("http://10.0.2.2:8000", 5))
    }

    @Test
    fun aListIsDecodedInItsOrderWithItsSummaries() {
        val body = """{"apiVersion":1,"results":[${summary("t-2", "cloud", 54.5)},${summary("t-1", "edge", 44.8)}],"more":true}"""

        val list = ResultsApi.decodeList(body)!!

        assertEquals(listOf("t-2", "t-1"), list.map { it.throwId })
        assertEquals(SavedSummary("t-2", "enhanced", "cloud", 54.5, 3.1, "2026-12-13T10:43:35.159Z"), list[0])
        assertEquals(emptyList<SavedSummary>(), ResultsApi.decodeList("""{"apiVersion":1,"results":[]}"""))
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
