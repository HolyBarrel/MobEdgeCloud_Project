package sapienz.allison.disclab.capture

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import sapienz.allison.disclab.capture.MotionStream.ACCELEROMETER
import sapienz.allison.disclab.capture.MotionStream.GAME_ROTATION_VECTOR

/** Tests [RecordingJson] on a mock recording; see [mockRecording] for the throw's times. */
class RecordingJsonTest {
    private val ms = 1_000_000L

    /** Mock recording with two streams, one missing stream and one non-finite value. */
    private val recording = mockRecording(
        sensors = mockSensors(ACCELEROMETER, GAME_ROTATION_VECTOR),
        samples = listOf(
            mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 4 * ms),
            StreamSamples(
                stream = GAME_ROTATION_VECTOR,
                timestampsNs = longArrayOf(MOCK_PRESS_NS, MOCK_RELEASE_NS),
                values = floatArrayOf(0f, 0f, 0.70710677f, 0.70710677f, 0f, Float.NaN, 0f, 1f),
                dropped = 1,
                meanLagMs = null,
                maxLagMs = null,
            ),
        ),
    )

    private val json: JsonObject = Json.parseToJsonElement(RecordingJson.encode(recording)).jsonObject

    /** The mock recording with [MOCK_CALIBRATION]. */
    private val calibrated = mockRecording(
        sensors = mockSensors(ACCELEROMETER),
        samples = listOf(mockSamples(ACCELEROMETER, MOCK_PRESS_NS - 500 * ms, MOCK_RELEASE_NS + 200 * ms, 4 * ms)),
        calibration = MOCK_CALIBRATION,
    )

    private val calibratedJson: JsonObject = Json.parseToJsonElement(RecordingJson.encode(calibrated)).jsonObject

    @Test
    fun aRecordingSurvivesTheRoundTrip() {
        assertEquals(recording, RecordingJson.decode(RecordingJson.encode(recording)))
    }

    @Test
    fun aCalibratedRecordingSurvivesTheRoundTrip() {
        assertEquals(calibrated, RecordingJson.decode(RecordingJson.encode(calibrated)))
    }

    @Test
    fun theCalibrationIsWrittenAsPlainNumbers() {
        val calibration = calibratedJson.getValue("calibration").jsonObject
        val aim = calibration.getValue("aim").jsonObject
        val grip = calibration.getValue("grip").jsonObject

        assertEquals(setOf("aim", "grip"), calibration.keys)
        assertEquals(setOf("headingDeg", "elevationDeg", "takenAtNs"), aim.keys)
        assertEquals(91.5, aim.getValue("headingDeg").jsonPrimitive.double, 0.0)
        assertEquals(MOCK_PRESS_NS - 5_000_000_000, aim.getValue("takenAtNs").jsonPrimitive.long)
        assertEquals(setOf("x", "y", "z", "w", "takenAtNs"), grip.keys)
        assertEquals(-0.5, grip.getValue("y").jsonPrimitive.double, 0.0)
    }

    @Test
    fun decodingFailsWhenACalibrationFieldIsMissingOrUnknown() {
        val calibration = calibratedJson.getValue("calibration").jsonObject
        val aim = calibration.getValue("aim").jsonObject
        val broken = listOf(
            JsonObject(calibration - "grip"),
            JsonObject(calibration + ("aim" to JsonObject(aim - "takenAtNs"))),
            JsonObject(calibration + ("aim" to JsonObject(aim + ("rollDeg" to JsonPrimitive(3.0))))),
        )
        for (change in broken) {
            val text = JsonObject(calibratedJson + ("calibration" to change)).toString()

            assertThrows(change.toString(), SerializationException::class.java) { RecordingJson.decode(text) }
        }
    }

    @Test
    fun theJsonHasEveryFieldOfTheFormat() {
        assertEquals(
            setOf(
                "formatVersion", "recordingId", "createdAtUtc", "app", "device", "timeBase",
                "pressTimeNs", "releaseTimeNs", "preRollNs", "tailNs", "streams", "missingStreams",
                "calibration",
            ),
            json.keys,
        )
        assertEquals(setOf("versionName", "versionCode"), json.getValue("app").jsonObject.keys)
        assertEquals(
            setOf("manufacturer", "model", "androidRelease", "sdkInt"),
            json.getValue("device").jsonObject.keys,
        )
        assertEquals(
            setOf("clock", "unit", "keyClock", "keyClockOffsetNs"),
            json.getValue("timeBase").jsonObject.keys,
        )
        val stream = json.getValue("streams").jsonArray.first().jsonObject
        assertEquals(
            setOf("stream", "unit", "components", "sensor", "droppedSamples", "timestampsNs", "values"),
            stream.keys,
        )
        assertEquals(
            setOf(
                "type", "name", "vendor", "version", "resolution", "maximumRange", "minDelayUs",
                "requestedPeriodUs",
            ),
            stream.getValue("sensor").jsonObject.keys,
        )
    }

    @Test
    fun theJsonCarriesTheVersionTheTimesAndAnEmptyCalibration() {
        assertEquals(2, json.getValue("formatVersion").jsonPrimitive.int)
        assertEquals(MOCK_PRESS_NS, json.getValue("pressTimeNs").jsonPrimitive.long)
        assertEquals(MOCK_RELEASE_NS, json.getValue("releaseTimeNs").jsonPrimitive.long)
        assertEquals(JsonObject(mapOf("aim" to JsonNull, "grip" to JsonNull)), json.getValue("calibration"))
        assertEquals(listOf(JsonPrimitive("gyroscope")), json.getValue("missingStreams").jsonArray.toList())
    }

    @Test
    fun timesAndValuesArePlainNumbersAndANonFiniteValueIsNull() {
        val rotation = json.getValue("streams").jsonArray[1].jsonObject
        val firstTime = rotation.getValue("timestampsNs").jsonArray.first().jsonPrimitive
        val values = rotation.getValue("values").jsonArray

        assertFalse(firstTime.isString)
        assertEquals(MOCK_PRESS_NS, firstTime.long)
        assertEquals("[0.0,0.0,0.70710677,0.70710677]", values[0].toString())
        assertEquals("[0.0,null,0.0,1.0]", values[1].toString())
    }

    @Test
    fun aSensorFigureThatIsNotFiniteIsWrittenAsNull() {
        val details = SensorDetails.of(
            type = "android.sensor.accelerometer",
            name = "Mock accelerometer",
            vendor = "Mock",
            version = 1,
            resolution = Float.NaN,
            maximumRange = Float.POSITIVE_INFINITY,
            minDelayUs = 2_500,
            requestedPeriodUs = 5_000,
        )
        val odd = mockRecording(
            sensors = MotionStream.entries.map { SensorInfo(it, if (it == ACCELEROMETER) details else null) },
            samples = listOf(mockSamples(ACCELEROMETER, listOf(MOCK_PRESS_NS, MOCK_RELEASE_NS))),
        )

        val text = RecordingJson.encode(odd)

        val sensor = Json.parseToJsonElement(text).jsonObject.getValue("streams").jsonArray[0]
            .jsonObject.getValue("sensor").jsonObject
        assertEquals(JsonNull, sensor.getValue("resolution"))
        assertEquals(JsonNull, sensor.getValue("maximumRange"))
        assertEquals(odd, RecordingJson.decode(text))
    }

    @Test
    fun decodingFailsWhenAFieldIsMissing() {
        for (field in json.keys) {
            val incomplete = JsonObject(json - field).toString()

            assertThrows(field, SerializationException::class.java) { RecordingJson.decode(incomplete) }
        }
    }

    @Test
    fun decodingFailsOnAnUnknownField() {
        val extended = JsonObject(json + ("spin" to JsonPrimitive(12.5))).toString()

        assertThrows(SerializationException::class.java) { RecordingJson.decode(extended) }
    }

    @Test
    fun decodingFailsOnAnotherFormatVersion() {
        for (version in listOf(1, 3)) {
            val other = JsonObject(json + ("formatVersion" to JsonPrimitive(version))).toString()

            assertThrows(IllegalArgumentException::class.java) { RecordingJson.decode(other) }
        }
    }
}
