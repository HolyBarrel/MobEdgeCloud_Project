package sapienz.allison.disclab.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Tests that the dark theme continues the launch screen and that both themes keep their texts readable. */
class ThemeTest {
    /** Returns the WCAG contrast ratio of [a] and [b], from 1 to 21. */
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    /** Returns each text color of [scheme] with the grounds it stands on. */
    private fun texts(scheme: ColorScheme) = with(scheme) {
        val grounds = listOf(background, surface, surfaceContainerLow, surfaceContainer, surfaceContainerHigh)
        listOf(onSurface, onSurfaceVariant, primary, tertiary, error).map { it to grounds } + listOf(
            onPrimary to listOf(primary),
            onPrimaryContainer to listOf(primaryContainer),
            onSecondary to listOf(secondary),
            onSecondaryContainer to listOf(secondaryContainer),
            onTertiary to listOf(tertiary),
            onTertiaryContainer to listOf(tertiaryContainer),
            onError to listOf(error),
        )
    }

    @Test
    fun theDarkBackgroundIsTheLaunchScreens() {
        // The path is relative to the module directory.
        val colors = File("src/main/res/values/colors.xml").readText()
        val launch = checkNotNull(Regex("""name="splash_background">#([0-9A-F]{8})<""").find(colors)).groupValues[1]

        assertEquals(launch, "%08X".format(DarkColorScheme.background.toArgb()))
        assertEquals(DarkColorScheme.background, DarkColorScheme.surface)
    }

    @Test
    fun everyTextHasAContrastOfAtLeastFourAndAHalfInBothThemes() {
        for ((name, scheme) in listOf("dark" to DarkColorScheme, "light" to LightColorScheme)) {
            for ((text, grounds) in texts(scheme)) {
                for (ground in grounds) {
                    assertTrue("$name: $text on $ground has ${contrast(text, ground)}", contrast(text, ground) >= 4.5f)
                }
            }
        }
    }
}
