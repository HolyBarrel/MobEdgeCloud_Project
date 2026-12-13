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

/** The saved throws screen: its [list], the throw [reading] that is being read, and the failure [readFailure] of the last read. */
data class SavedThrowsState(
    val list: SavedList,
    val reading: String? = null,
    val readFailure: SavedFailure? = null,
)

/** Returns the time [createdAt] (ISO 8601) as day, month and time in [zone] for [locale], or [createdAt] itself when it can't be read. */
fun savedWhen(createdAt: String, zone: ZoneId, locale: Locale): String = try {
    DateTimeFormatter.ofPattern("d MMM, HH:mm", locale).format(OffsetDateTime.parse(createdAt).atZoneSameInstant(zone))
} catch (_: DateTimeException) {
    createdAt
}
