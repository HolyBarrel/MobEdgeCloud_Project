package sapienz.allison.disclab.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests the save body, the result URLs and the description of an answer. */
class ResultsApiTest {
    private val answer = """{"apiVersion":1,"throwId":"t-1","tier":"edge","flight":{"distanceM":61.4,"samples":[[0.0,0.0,0.0,1.0]]}}"""

    private val client = SaveClient("0.4.0", Route.EDGE, roundTripMs = 41.5, releaseToResultMs = 512.25, requestBytes = 47240, responseBytes = 6380)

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
}
