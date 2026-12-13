package sapienz.allison.disclab.saves

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

/** Tests the time of a saved throw as the list shows it. */
class SavedThrowsTest {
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
