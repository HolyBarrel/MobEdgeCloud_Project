package sapienz.allison.disclab.evaluation

import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import java.time.Instant
import java.util.Locale

/** The kind of request that a row of the evaluation file measures. */
enum class Operation {
    /** A throw replayed in a comparison run. */
    COMPUTE,

    /** A fresh capture's throw. */
    LIVE,

    /** The PUT of a save. */
    SAVE,

    /** The read of a saved throw in a run of reads. */
    READ,
}

/** How a request ended. */
enum class Outcome {
    /** The server answered with 200 and its answer reads as expected. */
    OK,

    /** The connection or the call timed out. */
    TIMEOUT,

    /** The request failed otherwise, or its answer was an error or unreadable. */
    FAILED,
}

/**
 * One row of the evaluation file: one request of a throw, a save or a read, as the phone measured
 * it. Durations are in ms, on the phone's monotonic clock except the server's [motionMs],
 * [flightMs] and [totalMs], which are on its own clock.
 */
data class EvaluationRow(
    /** The comparison run or the run of reads; null for live throws and saves. */
    val run: Int?,
    /** The wall-clock time when the request ended (ISO 8601, UTC). */
    val timeUtc: String,
    /** The label of the replayed throw; null outside a comparison run. */
    val label: ThrowLabel?,
    val throwId: String,
    val operation: Operation,
    /** The route that the request went by: [Route.EDGE] or [Route.CLOUD]. */
    val route: Route,
    /** The tier in a computed answer; null otherwise. */
    val tier: String? = null,
    /** The power mode of a throw; null for saves and reads. */
    val mode: PowerMode? = null,
    /** The pair from 1; null outside a pair. */
    val pair: Int? = null,
    /** The order in the pair, 1 or 2; null outside a pair. */
    val order: Int? = null,
    /** Where a comparison run's request stands against the sample; null outside a comparison run. */
    val state: RunState? = null,
    /** The attempt's number in the file, from 1. */
    val attempt: Int,
    /** The number of the attempt that this one repeats; null for a first attempt. */
    val retryOf: Int? = null,
    val outcome: Outcome,
    /** The HTTP status of the answer; null without one. */
    val httpStatus: Int? = null,
    /** What ended a request that didn't succeed: the exception's class or the error's kind; null otherwise. */
    val error: String? = null,
    /** Time from the request's start to its answer, or to its failure without one. */
    val roundTripMs: Double,
    /** Time from a live throw's key-up to its result; null otherwise. */
    val releaseToResultMs: Double? = null,
    val motionMs: Double? = null,
    val flightMs: Double? = null,
    val totalMs: Double? = null,
    /** Size in bytes of the request's body, 0 without one. */
    val requestBytes: Int,
    /** Size in bytes of the answer's body; null without an answer. */
    val responseBytes: Int? = null,
    /** Whether a replayed throw's flight is the same as the run's first computed flight; null for other rows and failed requests. */
    val sameFlight: Boolean? = null,
)

/**
 * A route's figures in a run's sample, the pairs of a comparison or the reads: the [attempted]
 * requests, the [succeeded] ones and their median round trip [medianMs], null without one.
 */
data class RouteFigures(val attempted: Int, val succeeded: Int, val medianMs: Double?) {
    companion object {
        /** Returns the figures of the requests by [route] among [rows], leaving out the requests outside the sample. */
        fun of(rows: List<EvaluationRow>, route: Route): RouteFigures {
            val sample = rows.filter { it.route == route && (it.state == null || it.state == RunState.WARM) }
            val times = sample.filter { it.outcome == Outcome.OK }.map { it.roundTripMs }.sorted()
            val median = when {
                times.isEmpty() -> null
                times.size % 2 == 1 -> times[times.size / 2]
                else -> (times[times.size / 2 - 1] + times[times.size / 2]) / 2
            }
            return RouteFigures(sample.size, times.size, median)
        }
    }
}

/** The CSV format of the evaluation files: a header line and one line per [EvaluationRow], with fields quoted as RFC 4180 quotes them. */
object EvaluationCsv {
    /** Folder of the evaluation files in the app's external files directory. */
    const val FOLDER = "evaluation"

    /** The columns in their order. */
    val COLUMNS = listOf(
        "run", "time", "label", "throwId", "operation", "route", "tier", "mode", "pair", "order", "state",
        "attempt", "retryOf", "status", "httpStatus", "error", "roundTripMs", "releaseToResultMs",
        "motionMs", "flightMs", "totalMs", "requestBytes", "responseBytes", "sameFlight",
    )

    /** The header line. */
    val HEADER = COLUMNS.joinToString(",")

    /** Returns the line of [row] without a line break, with durations to 0.001 ms. */
    fun line(row: EvaluationRow): String = listOf(
        row.run?.toString(),
        row.timeUtc,
        row.label?.name?.lowercase(),
        row.throwId,
        row.operation.name.lowercase(),
        row.route.name.lowercase(),
        row.tier,
        row.mode?.name?.lowercase(),
        row.pair?.toString(),
        row.order?.toString(),
        row.state?.let(::stateName),
        row.attempt.toString(),
        row.retryOf?.toString(),
        row.outcome.name.lowercase(),
        row.httpStatus?.toString(),
        row.error,
        ms(row.roundTripMs),
        row.releaseToResultMs?.let(::ms),
        row.motionMs?.let(::ms),
        row.flightMs?.let(::ms),
        row.totalMs?.let(::ms),
        row.requestBytes.toString(),
        row.responseBytes?.toString(),
        row.sameFlight?.toString(),
    ).joinToString(",") { escape(it.orEmpty()) }

    /** Returns [value] as a field: in quotes, with its quotes doubled, when it holds a comma, a quote or a line break. */
    fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

    /** Returns the file name of the app session that started at [startMs] in ms since the Unix epoch: "evaluation-", the letters and digits of its UTC time and ".csv". */
    fun fileName(startMs: Long): String =
        "evaluation-" + Instant.ofEpochMilli(startMs).toString().filter { it.isLetterOrDigit() } + ".csv"

    /** Returns the time [ms] in ms since the Unix epoch as ISO 8601 in UTC. */
    fun time(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    /** Returns the column value of [state]. */
    private fun stateName(state: RunState) = when (state) {
        RunState.AFTER_IDLE -> "afterIdle"
        RunState.WARMUP -> "warmup"
        RunState.WARM -> "warm"
    }

    /** Returns the duration [value] in ms with three decimals and a decimal point. */
    private fun ms(value: Double) = String.format(Locale.ROOT, "%.3f", value)
}
