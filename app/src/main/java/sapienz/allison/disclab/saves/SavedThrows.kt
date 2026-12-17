package sapienz.allison.disclab.saves

import sapienz.allison.disclab.network.SavedSummary
import java.time.DateTimeException
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The list of the saved throws on their screen. */
sealed interface SavedList {
    /** The list is being read. */
    data object Loading : SavedList

    /** The list holds [throws], the newest first, read in [roundTripMs] on the phone's monotonic clock. */
    data class Loaded(val throws: List<SavedSummary>, val roundTripMs: Double) : SavedList

    /** The list couldn't be read, as [failure] says. */
    data class Failed(val failure: SavedFailure) : SavedList
}

/**
 * Why a read of the saved throws failed, as [message] says; [canLoadAgain] is true after a failed
 * connection, a timeout, an HTTP 429, 502, 503 or 504, or a sign-in that can't reach Firebase.
 */
data class SavedFailure(val message: String, val canLoadAgain: Boolean)

/** The saved throws screen: its [list], the ID [reading] of the throw or the round that is being read, the failure [readFailure] of the last read, and the number of the list's entries [shown], from the newest. */
data class SavedThrowsState(
    val list: SavedList,
    val reading: String? = null,
    val readFailure: SavedFailure? = null,
    val shown: Int = PAGE,
) {
    companion object {
        /** Number of entries that the list shows at first, and adds each time more are asked for. */
        const val PAGE = 5
    }
}

/** An entry of the saved throws' list. */
sealed interface SavedEntry {
    /** One throw [saved] on the range, or on a hole when the server doesn't name its round. */
    data class Single(val saved: SavedSummary) : SavedEntry

    /** The saved [throws] of the round [roundId] on a hole, in the order they were thrown. */
    data class Round(val roundId: String, val throws: List<SavedSummary>) : SavedEntry {
        /** The round's last saved throw, whose strokes are the round's. */
        val last: SavedSummary get() = throws.last()

        /** Number of throws in the round up to its last saved one, with those that the list doesn't hold. */
        val thrown: Int get() = last.hole?.throwNumber ?: throws.size
    }
}

/** Returns the entries of [throws], which are in the list's order: a round's throws are one entry, at the place of the first of them. */
fun savedEntries(throws: List<SavedSummary>): List<SavedEntry> {
    val rounds = throws.filter { it.hole != null }.groupBy { it.hole?.roundId.orEmpty() }
    return throws.mapNotNull { saved ->
        val roundId = saved.hole?.roundId ?: return@mapNotNull SavedEntry.Single(saved)
        val round = rounds.getValue(roundId)
        if (round.first() === saved) SavedEntry.Round(roundId, round.sortedBy { it.hole?.throwNumber }) else null
    }
}

/** Returns the time [createdAt] (ISO 8601) as day, month and time in [zone] for [locale], or [createdAt] itself when it can't be read. */
fun savedWhen(createdAt: String, zone: ZoneId, locale: Locale): String = try {
    DateTimeFormatter.ofPattern("d MMM, HH:mm", locale).format(OffsetDateTime.parse(createdAt).atZoneSameInstant(zone))
} catch (_: DateTimeException) {
    createdAt
}
