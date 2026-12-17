package sapienz.allison.disclab

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import sapienz.allison.disclab.capture.ThrowRecording

/** Tests [MainActivity] with injected volume-down events and real sensors. */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun armsAndCapturesAVolumeDownPress() {
        composeRule.onNodeWithText("DiscLab").assertExists()

        // The hole shows its first throw, and the range hides it again.
        composeRule.onNodeWithText("Hole").performClick()
        composeRule.onNodeWithText("Throw 1:", substring = true).assertExists()
        composeRule.onNodeWithText("Driving range").performClick()
        composeRule.onNodeWithText("Throw 1:", substring = true).assertDoesNotExist()

        // The settings hold the connection and lead to the sensor readings.
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Connection").assertExists()
        composeRule.onNodeWithText("Sensor readings").performScrollTo().performClick()
        composeRule.onNodeWithText("No throws yet.").assertExists()
        composeRule.onNodeWithText("Sensors on", substring = true).assertExists()
        composeRule.onNodeWithText("while in the background: 0", substring = true).assertExists()
        composeRule.onNodeWithText("Play").performClick()

        composeRule.onNodeWithText("Arm capture").performClick()
        composeRule.onNodeWithText("Disarm").assertIsEnabled()

        // Waits for the window focus that routes key events to the Activity.
        composeRule.waitUntil(timeoutMillis = 5_000) { composeRule.activity.hasWindowFocus() }

        val pressTime = SystemClock.uptimeMillis()
        sendVolumeDown(KeyEvent.ACTION_DOWN, pressTime)
        composeRule.onNodeWithText("Disarm").assertIsNotEnabled()
        composeRule.onNodeWithText("Settings").assertIsNotEnabled()
        SystemClock.sleep(250)
        sendVolumeDown(KeyEvent.ACTION_UP, pressTime)

        // The throw is captured when the tail ends, and the capture is ready again.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasText("Disarm") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Disarm").performClick()
        composeRule.onNodeWithText("Arm capture").assertExists()

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Sensor readings").performScrollTo().performClick()
        composeRule.onNodeWithText("Last throw: captured").assertExists()
        composeRule.onNodeWithText("Held for", substring = true).assertExists()
        composeRule.onNodeWithText("format ${ThrowRecording.FORMAT_VERSION}", substring = true).assertExists()
        composeRule.onAllNodesWithText("samples", substring = true).onFirst().assertExists()
        composeRule.onAllNodesWithText("requested", substring = true).onFirst().assertExists()
        composeRule.onAllNodesWithText("pre-roll", substring = true).onFirst().assertExists()
        composeRule.onAllNodesWithText("largest gap", substring = true).onFirst().assertExists()
        composeRule.onAllNodesWithText("timestamps increasing: yes", substring = true).onFirst().assertExists()
        composeRule.onNodeWithText("Press and release inside every stream: yes").assertExists()

        composeRule.onNodeWithText("Back").performClick()

        // The export button appears with the switch and writes the recording to a file.
        composeRule.onNodeWithText("Export last recording").assertDoesNotExist()
        composeRule.onNodeWithText("Developer export").performScrollTo().performClick()
        composeRule.onNodeWithText("Export last recording").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Exported to", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("/recordings/throw-", substring = true).assertExists()
    }

    /** Injects a volume-down [action] with [downTime] and the current event time, and waits for it. */
    private fun sendVolumeDown(action: Int, downTime: Long) {
        val event = KeyEvent(
            downTime,
            SystemClock.uptimeMillis(),
            action,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            0,
        )
        InstrumentationRegistry.getInstrumentation().sendKeySync(event)
    }
}
