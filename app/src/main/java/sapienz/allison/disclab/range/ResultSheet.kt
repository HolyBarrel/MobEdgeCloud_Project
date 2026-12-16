package sapienz.allison.disclab.range

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.settings.SpeedUnit
import sapienz.allison.disclab.wind.windText

/** A button of the result sheet with its [label], which calls [onClick] while it is [enabled]. */
internal class SheetAction(val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

/**
 * The sheet below the range. It shows [line], which is the hint before a play, the time and height
 * in flight, or the result after the landing, the throw's [save] state, and the [summary] of the
 * session or the round. While [landed], its handle shows or hides the details: a tap toggles [expanded], and a
 * swipe up or down on the sheet passes true or false to [onExpandedChange]. Its buttons are
 * [actions], the first one filled. The sheet's height is the same in every state with the same buttons.
 */
@Composable
internal fun ResultSheet(
    line: String,
    save: String,
    summary: String,
    landed: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    actions: List<SheetAction>,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalSwipe(landed, onExpandedChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // Keeps the handle's space while it is hidden, so the sheet's height never changes.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (landed) 1f else 0f)
                .clickable(enabled = landed) { onExpandedChange(!expanded) }
                .padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 32.dp, height = 4.dp)
                    .background(colors.outline, RoundedCornerShape(2.dp)),
            )
            Text(
                text = stringResource(if (expanded) R.string.sheet_hide_details else R.string.sheet_show_details),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = line, minLines = 2, maxLines = 2)
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    minLines = 2,
                    maxLines = 2,
                )
                Text(
                    text = save,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    minLines = 1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val main = actions.first()
                Button(onClick = main.onClick, enabled = main.enabled) {
                    Text(text = main.label)
                }
                for (action in actions.drop(1)) {
                    OutlinedButton(onClick = action.onClick, enabled = action.enabled) {
                        Text(text = action.label)
                    }
                }
            }
        }
    }
}

/**
 * The details of a computed throw's [figures] in the power mode named [mode], computed on the
 * [tier], with speeds in [unit], while [visible]: the phone's measured release beside the simulated
 * disc's, then the flight with its wind and its distance without it, the power and the tier. They
 * slide in from the bottom, and a swipe down passes false to [onExpandedChange].
 */
@Composable
internal fun ResultDetails(
    visible: Boolean,
    figures: ResultFigures,
    mode: String,
    tier: String,
    unit: SpeedUnit,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) = AnimatedVisibility(
    visible = visible,
    modifier = modifier,
    enter = slideInVertically { it },
    exit = slideOutVertically { it },
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .verticalSwipe(true, onExpandedChange),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = stringResource(R.string.sheet_release),
                    modifier = Modifier.weight(LABEL_WEIGHT),
                    style = MaterialTheme.typography.titleSmall,
                )
                for (column in listOf(R.string.sheet_phone, R.string.sheet_disc)) {
                    Text(
                        text = stringResource(column),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.End,
                    )
                }
            }
            val direction = directionText(figures.direction)
            Compared(R.string.sheet_speed, speedText(figures.peakSpeedMps, unit, precise = true), speedText(figures.discSpeedMps, unit))
            Compared(R.string.sheet_direction, direction, direction)
            Compared(R.string.sheet_bank, bankText(figures.phoneBank), bankText(figures.discBank))
            Compared(
                R.string.sheet_launch,
                stringResource(R.string.value_angle, figures.phoneLaunchDeg),
                stringResource(R.string.value_angle, figures.discLaunchDeg),
            )
            HorizontalDivider()
            Figure(R.string.sheet_max_height, stringResource(R.string.value_height, figures.maxHeightM))
            figures.wind?.let { Figure(R.string.sheet_wind, windText(it, unit)) }
            figures.calmDistanceM?.let { Figure(R.string.sheet_calm_distance, stringResource(R.string.value_height, it)) }
            Figure(R.string.sheet_power, stringResource(R.string.power_amplified, mode, figures.amplification))
            Figure(R.string.sheet_tier, tier)
        }
    }
}

/** Returns the session's statistics [stats] of the power mode named [mode] as text, empty before its first throw. */
@Composable
internal fun sessionText(stats: ModeStats, mode: String): String {
    val best = stats.bestM ?: return ""
    return pluralStringResource(R.plurals.sheet_session, stats.attempts, mode, stats.attempts, best)
}

/** Returns the name of the power mode [mode]: on a hole Drive, Approach or Putt, and otherwise as the settings call it. */
@Composable
internal fun powerModeName(mode: PowerMode, onHole: Boolean = false): String = stringResource(
    when (mode) {
        PowerMode.ENHANCED -> if (onHole) R.string.power_drive else R.string.power_mode_enhanced
        PowerMode.REALISTIC -> if (onHole) R.string.power_putt else R.string.power_mode_realistic
        PowerMode.APPROACH -> R.string.power_approach
    },
)

/** Returns the speed [mps] in m/s as text in [unit], with two decimals in m/s when [precise]. */
@Composable
private fun speedText(mps: Double, unit: SpeedUnit, precise: Boolean = false): String = when (unit) {
    SpeedUnit.MPS -> stringResource(if (precise) R.string.value_speed_precise else R.string.value_speed, mps)
    SpeedUnit.KMH -> stringResource(R.string.value_speed_kmh, unit.of(mps))
}

/** Shows one figure of the release: its [label], the [phone]'s measured value and the simulated [disc]'s. */
@Composable
private fun Compared(@StringRes label: Int, phone: String, disc: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(label),
            modifier = Modifier.weight(LABEL_WEIGHT),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (value in listOf(phone, disc)) {
            Text(text = value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
        }
    }
}

/** Shows one figure: its [label] and its [value]. */
@Composable
private fun Figure(@StringRes label: Int, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(label),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Returns [direction] as text against the aim. */
@Composable
private fun directionText(direction: Direction): String = when (direction.side) {
    Side.LEFT -> stringResource(R.string.direction_left, direction.deg)
    Side.RIGHT -> stringResource(R.string.direction_right, direction.deg)
    Side.STRAIGHT -> stringResource(R.string.direction_straight)
}

/** Returns [bank] as text with its tilt. */
@Composable
private fun bankText(bank: Bank): String = when (bank.tilt) {
    Tilt.HYZER -> stringResource(R.string.bank_hyzer, bank.deg)
    Tilt.ANHYZER -> stringResource(R.string.bank_anhyzer, bank.deg)
    Tilt.FLAT -> stringResource(R.string.bank_flat)
}

/**
 * Passes true to [onExpandedChange] after a swipe up and false after a swipe down of at least
 * [SWIPE_DP] dp, while [enabled].
 */
private fun Modifier.verticalSwipe(enabled: Boolean, onExpandedChange: (Boolean) -> Unit) =
    pointerInput(enabled, onExpandedChange) {
        if (!enabled) return@pointerInput
        // Distance in px dragged since the drag started, negative upward.
        var draggedPx = 0f
        detectVerticalDragGestures(
            onDragStart = { draggedPx = 0f },
            onDragEnd = {
                val swipePx = SWIPE_DP.dp.toPx()
                if (draggedPx <= -swipePx) onExpandedChange(true) else if (draggedPx >= swipePx) onExpandedChange(false)
            },
            onVerticalDrag = { _, dragPx -> draggedPx += dragPx },
        )
    }

/** Width of the labels of the release's figures as a multiple of a value's column. */
private const val LABEL_WEIGHT = 1.1f

/** Shortest vertical drag in dp that counts as a swipe. */
private const val SWIPE_DP = 24
