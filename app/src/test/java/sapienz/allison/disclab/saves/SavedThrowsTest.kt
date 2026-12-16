package sapienz.allison.disclab.saves

import org.junit.Assert.assertEquals
import org.junit.Test
import sapienz.allison.disclab.network.SavedHole
import sapienz.allison.disclab.network.SavedSummary
import java.time.ZoneId
import java.util.Locale

/** Tests the time of a saved throw as the list shows it, and the list's entries. */
class SavedThrowsTest {
    /** Returns the mock summary of the throw [throwId] on the range. */
    private fun onRange(throwId: String) = SavedSummary(throwId, "range", "enhanced", "edge", 54.5, 3.1, "2026-12-16T18:00:00Z")

    /** Returns the mock summary of the throw [throwId], the throw [number] of the round [roundId]. */
    private fun onHole(throwId: String, roundId: String, number: Int) =
        onRange(throwId).copy(mode = "hole", hole = SavedHole(roundId, number, strokes = number, par = 3, completed = false))

    @Test
    fun theThrowsOfARoundAreOneEntryInTheOrderTheyWereThrown() {
        val list = listOf(onRange("r-2"), onHole("b-2", "B", 2), onHole("b-1", "B", 1), onRange("r-1"), onHole("a-1", "A", 1))

        val entries = savedEntries(list)

        assertEquals(
            listOf(
                SavedEntry.Single(list[0]),
                SavedEntry.Round("B", listOf(list[2], list[1])),
                SavedEntry.Single(list[3]),
                SavedEntry.Round("A", listOf(list[4])),
            ),
            entries,
        )
        assertEquals("b-2", (entries[1] as SavedEntry.Round).last.throwId)
        assertEquals(2, (entries[1] as SavedEntry.Round).thrown)
        assertEquals(emptyList<SavedEntry>(), savedEntries(emptyList()))
    }

    @Test
    fun aRoundWithThrowsBetweenItsOwnStaysOneEntryAtItsNewest() {
        val list = listOf(onHole("a-3", "A", 3), onRange("r-1"), onHole("a-1", "A", 1))

        val entries = savedEntries(list)

        assertEquals(listOf(SavedEntry.Round("A", listOf(list[2], list[0])), SavedEntry.Single(list[1])), entries)
        // The round's second throw isn't in the list, but it counts.
        assertEquals(3, (entries[0] as SavedEntry.Round).thrown)
    }

    @Test
    fun aThrowOnAHoleWhoseRoundTheServerDoesNotNameStaysASingleEntry() {
        val unnamed = onRange("h-1").copy(mode = "hole")

        assertEquals(listOf(SavedEntry.Single(unnamed)), savedEntries(listOf(unnamed)))
    }

    @Test
    fun aSavedTimeShowsInTheLocalZone() {
        assertEquals("13 Dec, 11:43", savedWhen("2026-12-13T10:43:35.159Z", ZoneId.of("Europe/Rome"), Locale.UK))
        assertEquals("13 Dec, 10:43", savedWhen("2026-12-13T10:43:35+00:00", ZoneId.of("UTC"), Locale.UK))
    }

    @Test
    fun anUnreadableTimeShowsAsItIs() {
        assertEquals("yesterday", savedWhen("yesterday", ZoneId.of("UTC"), Locale.UK))
    }
}
