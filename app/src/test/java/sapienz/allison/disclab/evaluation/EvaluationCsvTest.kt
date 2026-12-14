package sapienz.allison.disclab.evaluation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import java.io.File
import java.io.IOException
import java.util.Locale

/** Tests [EvaluationCsv]'s lines, [RouteFigures] on mock rows, and [FileEvaluationLog] in a temporary folder. */
class EvaluationCsvTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    /** A computed replay of the second pair's cloud request. */
    private val computed = EvaluationRow(
        run = 2,
        timeUtc = "2026-12-15T10:00:00.250Z",
        label = ThrowLabel.HARD,
        throwId = "4f0c9a2e-throw",
        operation = Operation.COMPUTE,
        route = Route.CLOUD,
        tier = "cloud",
        mode = PowerMode.ENHANCED,
        pair = 2,
        order = 1,
        state = RunState.WARM,
        attempt = 7,
        outcome = Outcome.OK,
        httpStatus = 200,
        roundTripMs = 131.25,
        motionMs = 3.7346,
        flightMs = 0.8,
        totalMs = 5.7216,
        requestBytes = 64_211,
        responseBytes = 3_742,
        sameFlight = true,
    )

    @Test
    fun theHeaderHoldsTheColumnsInOrderWithoutALocationOrAToken() {
        assertEquals(
            "run,time,label,throwId,operation,route,tier,mode,pair,order,state,attempt,retryOf,status,httpStatus,error," +
                "roundTripMs,releaseToResultMs,motionMs,flightMs,totalMs,requestBytes,responseBytes,sameFlight",
            EvaluationCsv.HEADER,
        )
        for (column in EvaluationCsv.COLUMNS) {
            for (private in listOf("lat", "lon", "location", "token", "auth", "sensor")) {
                assertFalse(column, column.lowercase().contains(private))
            }
        }
    }

    @Test
    fun aComputedRowWritesEveryColumnWithDurationsToAThousandthOfAMillisecond() {
        assertEquals(
            "2,2026-12-15T10:00:00.250Z,hard,4f0c9a2e-throw,compute,cloud,cloud,enhanced,2,1,warm,7,,ok,200,," +
                "131.250,,3.735,0.800,5.722,64211,3742,true",
            EvaluationCsv.line(computed),
        )
    }

    @Test
    fun aFailedRetryLeavesItsMissingValuesEmptyAndKeepsItsLinkAndError() {
        val timeout = EvaluationRow(
            run = null,
            timeUtc = "2026-12-15T10:01:00Z",
            label = null,
            throwId = "t9",
            operation = Operation.LIVE,
            route = Route.EDGE,
            mode = PowerMode.REALISTIC,
            attempt = 12,
            retryOf = 11,
            outcome = Outcome.TIMEOUT,
            error = "SocketTimeoutException",
            roundTripMs = 3000.0004,
            requestBytes = 1,
        )

        assertEquals(
            ",2026-12-15T10:01:00Z,,t9,live,edge,,realistic,,,,12,11,timeout,,SocketTimeoutException,3000.000,,,,,1,,",
            EvaluationCsv.line(timeout),
        )
        assertEquals(EvaluationCsv.COLUMNS.size, EvaluationCsv.line(timeout).split(",").size)
        val idle = computed.copy(state = RunState.AFTER_IDLE, pair = null, order = null, sameFlight = false)
        assertEquals("afterIdle", EvaluationCsv.line(idle).split(",")[10])
        assertEquals("false", EvaluationCsv.line(idle).split(",").last())
        assertEquals("warmup", EvaluationCsv.line(computed.copy(state = RunState.WARMUP)).split(",")[10])
    }

    @Test
    fun fieldsWithACommaAQuoteOrALineBreakAreQuotedWithTheirQuotesDoubled() {
        assertEquals("plain", EvaluationCsv.escape("plain"))
        assertEquals("\"a,b\"", EvaluationCsv.escape("a,b"))
        assertEquals("\"say \"\"no\"\"\"", EvaluationCsv.escape("say \"no\""))
        assertEquals("\"two\nlines\"", EvaluationCsv.escape("two\nlines"))
        assertEquals("\"cr\r\"", EvaluationCsv.escape("cr\r"))
        val line = EvaluationCsv.line(computed.copy(outcome = Outcome.FAILED, error = "bad, \"odd\" kind"))
        assertEquals(true, line.contains(",\"bad, \"\"odd\"\" kind\","))
    }

    @Test
    fun theDecimalSeparatorIsAPointInEveryLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals(true, EvaluationCsv.line(computed).contains(",131.250,,3.735,0.800,5.722,"))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun theFileNameAndTheTimeAreInUtc() {
        assertEquals("evaluation-19700101T000000Z.csv", EvaluationCsv.fileName(0L))
        assertEquals("evaluation-20261215T100000250Z.csv", EvaluationCsv.fileName(1_797_328_800_250L))
        assertEquals("2026-12-15T10:00:00.250Z", EvaluationCsv.time(1_797_328_800_250L))
    }

    @Test
    fun aRoutesFiguresLeaveOutTheRequestsOutsideTheSampleAndTakeTheMedianOfTheAnswered() {
        val rows = listOf(
            computed.copy(route = Route.EDGE, state = RunState.WARMUP, roundTripMs = 900.0),
            computed.copy(route = Route.EDGE, roundTripMs = 40.0),
            computed.copy(route = Route.EDGE, roundTripMs = 30.0),
            computed.copy(route = Route.EDGE, roundTripMs = 3000.0, outcome = Outcome.TIMEOUT),
            computed.copy(route = Route.EDGE, roundTripMs = 50.0),
            computed.copy(state = RunState.AFTER_IDLE, roundTripMs = 5000.0),
            computed.copy(roundTripMs = 120.0),
            computed.copy(roundTripMs = 130.0),
            computed.copy(operation = Operation.READ, state = null, roundTripMs = 200.0),
            computed.copy(roundTripMs = 1.0, outcome = Outcome.FAILED),
        )

        assertEquals(RouteFigures(attempted = 4, succeeded = 3, medianMs = 40.0), RouteFigures.of(rows, Route.EDGE))
        assertEquals(RouteFigures(attempted = 4, succeeded = 3, medianMs = 130.0), RouteFigures.of(rows, Route.CLOUD))
        assertEquals(125.0, RouteFigures.of(rows.take(8), Route.CLOUD).medianMs!!, 0.0)
        assertNull(RouteFigures.of(rows.take(1), Route.EDGE).medianMs)
    }

    @Test
    fun theLogStartsAFileWithTheHeaderAndAppendsToIt() {
        val log = FileEvaluationLog { temporaryFolder.root }

        val path = log.append("evaluation-x.csv", "a,b", listOf("1,2"))
        log.append("evaluation-x.csv", "a,b", listOf("3,4", "5,6"))

        val file = File(temporaryFolder.root, "evaluation/evaluation-x.csv")
        assertEquals(file.path, path)
        assertEquals("a,b\n1,2\n3,4\n5,6\n", file.readText())
    }

    @Test
    fun aLogWithoutStorageFailsTheWrite() {
        val log = FileEvaluationLog { null }

        assertThrows(IOException::class.java) { log.append("evaluation-x.csv", "a,b", listOf("1,2")) }
    }
}
