package sapienz.allison.disclab

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import sapienz.allison.disclab.notices.AndroidNotifier
import sapienz.allison.disclab.notices.RouteNotice

/** Tests on a device that [AndroidNotifier]'s notifications reach the shade and expand to their whole text. */
@RunWith(AndroidJUnit4::class)
class AndroidNotifierTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        manager.cancelAll()
    }

    @After
    fun clear() = manager.cancelAll()

    /** Returns the app's notification [id] from the shade, waiting up to 5 s for it. */
    private fun posted(id: Int): Notification {
        val end = SystemClock.elapsedRealtime() + 5_000
        while (SystemClock.elapsedRealtime() < end) {
            manager.activeNotifications.firstOrNull { it.id == id }?.let { return it.notification }
            SystemClock.sleep(100)
        }
        throw AssertionError("notification $id didn't reach the shade")
    }

    /** Checks that the notification [id] shows the text [text] and expands to it. */
    private fun assertExpandsTo(id: Int, @StringRes text: Int) {
        val extras = posted(id).extras
        val expected = context.getString(text)
        assertEquals(expected, extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(expected, extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(Notification.BigTextStyle::class.java.name, extras.getString(Notification.EXTRA_TEMPLATE))
    }

    @Test
    fun everyNotificationExpandsToItsWholeText() {
        val notifier = AndroidNotifier(context)

        notifier.routeChanged(RouteNotice.EDGE_LOST)
        assertExpandsTo(id = 1, R.string.notify_edge_lost_text)
        notifier.routeChanged(RouteNotice.EDGE_BACK)
        SystemClock.sleep(500)
        assertExpandsTo(id = 1, R.string.notify_edge_back_text)
        notifier.waitingSavesSaved(3)
        assertExpandsTo(id = 2, R.string.notify_saves_text)
        notifier.holeFinished(strokes = 5, par = 3)
        assertExpandsTo(id = 3, R.string.notify_hole_text)
        assertEquals("Finished in 5 strokes: 2 over par", posted(3).extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }
}
