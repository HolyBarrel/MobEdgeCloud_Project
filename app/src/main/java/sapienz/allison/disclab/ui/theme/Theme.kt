package sapienz.allison.disclab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Colors on a dark theme: the app icon's navy for the surfaces, with the launch screen's as the
 * background, its disc's whites for the text, purple for the actions, and its rim's cyan for what is
 * selected or stands out.
 */
internal val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B),
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = RimPale,
    onSecondary = NavyShadow,
    secondaryContainer = RimNavy,
    onSecondaryContainer = RimPale,
    tertiary = RimLight,
    onTertiary = NavyShadow,
    tertiaryContainer = RimNavy,
    onTertiaryContainer = RimPale,
    background = Navy,
    onBackground = DiscPlate,
    surface = Navy,
    onSurface = DiscPlate,
    surfaceVariant = NavyHigh,
    onSurfaceVariant = DiscShade,
    surfaceContainerLowest = NavyDeep,
    surfaceContainerLow = NavyShadow,
    surfaceContainer = NavyTop,
    surfaceContainerHigh = NavyRaised,
    surfaceContainerHighest = NavyHigh,
    outline = Color(0xFF7896A5),
    outlineVariant = NavyLine,
)

/**
 * Colors on a light theme: the app icon's disc for the surfaces, its navy for the text, purple for the
 * actions, and its rim's cyan for what is selected or stands out.
 */
internal val LightColorScheme = lightColorScheme(
    primary = Purple40,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEADDFF),
    onPrimaryContainer = Color(0xFF21005D),
    secondary = RimDeep,
    onSecondary = Color.White,
    secondaryContainer = RimWash,
    onSecondaryContainer = NavyShadow,
    tertiary = RimDeep,
    onTertiary = Color.White,
    tertiaryContainer = RimWash,
    onTertiaryContainer = NavyShadow,
    background = DiscWhite,
    onBackground = NavyShadow,
    surface = DiscWhite,
    onSurface = NavyShadow,
    surfaceVariant = DiscEdge,
    onSurfaceVariant = Color(0xFF3C5663),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = DiscPlate,
    surfaceContainer = DiscPale,
    surfaceContainerHigh = DiscGrey,
    surfaceContainerHighest = DiscEdge,
    outline = Color(0xFF6A8492),
    outlineVariant = DiscShade,
)

/** Shows [content] in the app's colors, the same on every phone: [DarkColorScheme] with [darkTheme], else [LightColorScheme]. */
@Composable
fun DiscLabTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
    typography = Typography,
    content = content,
)
