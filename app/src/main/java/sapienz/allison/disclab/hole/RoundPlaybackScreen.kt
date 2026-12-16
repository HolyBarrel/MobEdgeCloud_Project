package sapienz.allison.disclab.hole

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import sapienz.allison.disclab.RoundPlayback
import sapienz.allison.disclab.range.ModeStats
import sapienz.allison.disclab.range.PlaybackScreen
import sapienz.allison.disclab.range.RoundStep
import sapienz.allison.disclab.saves.SaveState
import sapienz.allison.disclab.settings.SpeedUnit

/**
 * Full-screen playback of the round [playback], throw by throw from its first one, with each throw's
 * state in [saves], speeds in [unit], and the trail drawn while [showTrail]. Back, and Done after the
 * last throw, call [onClose].
 */
@Composable
fun RoundPlaybackScreen(
    playback: RoundPlayback,
    saves: Map<String, SaveState>,
    unit: SpeedUnit,
    showTrail: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Place of the throw on screen in the round, from 0.
    var index by remember { mutableIntStateOf(0) }
    // Number of times the round was started again, which restarts its first throw also while it shows.
    var restarts by remember { mutableIntStateOf(0) }
    val computed = playback.throws[index]
    // Gives each throw a screen of its own, which starts at its release.
    key(restarts, index) {
        PlaybackScreen(
            computed = computed,
            save = saves[computed.throwId],
            readMs = playback.readMs,
            stats = ModeStats(),
            unit = unit,
            showTrail = showTrail,
            onBack = onClose,
            modifier = modifier,
            step = RoundStep(
                number = computed.hole?.number ?: (index + 1),
                count = playback.throws.last().hole?.number ?: playback.throws.size,
                onNext = { if (index < playback.throws.lastIndex) index++ else onClose() },
                onRestart = {
                    index = 0
                    restarts++
                },
            ),
        )
    }
}
