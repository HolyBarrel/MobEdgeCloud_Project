package sapienz.allison.disclab.hole

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.SendState
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.range.RangeView
import sapienz.allison.disclab.range.ViewArea
import sapienz.allison.disclab.range.isDarkSurface
import sapienz.allison.disclab.range.offset
import sapienz.allison.disclab.range.powerModeName

/**
 * Shows the choice between the driving range and the hole, which goes to [onPlayHole], and while the
 * hole is played its [state]: the map, the distance to the basket, the score, the throw sent last
 * ([send]) with the button that calls [onPlay], the power of the next throw, which goes to
 * [onPowerChange], and the button that calls [onNewRound]. All of it reacts only while [enabled].
 */
@Composable
internal fun Game(
    state: HoleState,
    send: SendState?,
    enabled: Boolean,
    onPlayHole: (Boolean) -> Unit,
    onPowerChange: (PowerMode) -> Unit,
    onNewRound: () -> Unit,
    onPlay: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !state.playing,
            onClick = { onPlayHole(false) },
            label = { Text(text = stringResource(R.string.play_range)) },
            enabled = enabled,
        )
        FilterChip(
            selected = state.playing,
            onClick = { onPlayHole(true) },
            label = { Text(text = stringResource(R.string.play_hole)) },
            enabled = enabled,
        )
    }
    val round = state.round
    if (!state.playing || round == null) return
    val small = MaterialTheme.typography.bodySmall
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        HoleMap(round, Modifier.size(width = MAP_WIDTH_DP.dp, height = MAP_HEIGHT_DP.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.hole_title, round.hole.remainingM(round.hole.teeM), round.hole.par),
                style = small,
            )
            val last = round.last
            Text(
                text = if (last != null && last.completed) {
                    scoreText(last)
                } else {
                    stringResource(R.string.hole_next, round.throws.size + 1, round.remainingM)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            if (last != null && !last.completed) Text(text = scoreText(last), style = small)
            if (last?.penalty == true) Text(text = stringResource(R.string.hole_penalty), style = small)
            if (send is SendState.Computed && send.hole?.roundId == round.id) {
                Button(onClick = onPlay, enabled = enabled) {
                    Text(text = stringResource(R.string.send_play))
                }
            }
            OutlinedButton(onClick = onNewRound, enabled = enabled && last != null) {
                Text(text = stringResource(R.string.hole_new_round))
            }
        }
    }
    when (send) {
        is SendState.Sending -> Text(text = stringResource(R.string.hole_computing), style = small)
        is SendState.Refused ->
            Text(text = stringResource(R.string.hole_not_counted, send.reason), style = small, color = MaterialTheme.colorScheme.error)

        is SendState.Failed ->
            Text(text = stringResource(R.string.hole_not_counted, send.message), style = small, color = MaterialTheme.colorScheme.error)

        else -> Unit
    }
    val suggested = state.suggestedPower
    if (round.completed || suggested == null) return
    Text(text = stringResource(R.string.hole_power, powerModeName(suggested, onHole = true)), style = small)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in listOf(PowerMode.ENHANCED, PowerMode.APPROACH, PowerMode.REALISTIC)) {
            FilterChip(
                selected = state.power == mode,
                onClick = { onPowerChange(mode) },
                label = { Text(text = powerModeName(mode, onHole = true)) },
                enabled = enabled,
            )
        }
    }
    Text(text = stringResource(R.string.hole_aim_note), style = small)
}

/** Returns the round's score after the throw [played]: the strokes so far, or the finished round against par. */
@Composable
internal fun scoreText(played: HoleThrow): String {
    if (!played.completed) return pluralStringResource(R.plurals.hole_score, played.strokes, played.strokes, played.hole.par)
    val toPar = when {
        played.toPar < 0 -> stringResource(R.string.hole_under_par, "${-played.toPar}")
        played.toPar > 0 -> stringResource(R.string.hole_over_par, "${played.toPar}")
        else -> stringResource(R.string.hole_even_par)
    }
    return pluralStringResource(R.plurals.hole_finished, played.strokes, played.strokes, toPar)
}

/** Returns where the throw [played] ended, [distanceM] m from its lie and [landingM] on the ground. */
@Composable
internal fun endText(played: HoleThrow, distanceM: Double, landingM: GroundPoint): String {
    val hitTimeS = played.hitTimeS
    return when {
        hitTimeS != null -> stringResource(R.string.hole_hit, distanceM, hitTimeS)
        played.tapIn -> stringResource(R.string.hole_tap_in, distanceM, played.hole.remainingM(landingM))
        played.penalty -> stringResource(R.string.hole_out, distanceM)
        else -> stringResource(R.string.hole_left, distanceM, played.hole.remainingM(landingM))
    }
}

/** Shows the hole of [round] from above, x up and y to the left, with the way from lie to lie and the disc at the current one. */
@Composable
private fun HoleMap(round: Round, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val basket = basketColor()
    val description = stringResource(R.string.hole_map, round.remainingM)
    Canvas(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(colors.surfaceContainerHighest)
            .semantics { contentDescription = description },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val view = RangeView(size.width, size.height, round.hole.viewArea())
        drawBounds(view, round.hole, colors)
        drawHole(view, round.hole, round.lieM, colors, basket, MAP_MARK_SCALE)
        for (played in round.throws.values) {
            drawLine(
                color = colors.onSurfaceVariant,
                start = view.toScreen(played.lieBeforeM.xM, played.lieBeforeM.yM).offset,
                end = view.toScreen(played.lieAfterM.xM, played.lieAfterM.yM).offset,
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        drawCircle(colors.primary, radius = 4.dp.toPx(), center = view.toScreen(round.lieM.xM, round.lieM.yM).offset)
    }
}

/** Returns the area of a view of the whole hole. */
private fun Hole.viewArea() = ViewArea(minM.xM, maxM.xM, minM.yM, maxM.yM)

/** Draws the ground in bounds of [hole] through [view], with its edge, over a canvas that shows the ground out of bounds. */
internal fun DrawScope.drawBounds(view: RangeView, hole: Hole, colors: ColorScheme) {
    // The corner of the largest x and y lies at the top left.
    val topLeft = view.toScreen(hole.maxM.xM, hole.maxM.yM).offset
    val bottomRight = view.toScreen(hole.minM.xM, hole.minM.yM).offset
    val area = Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y)
    drawRect(colors.surfaceContainerLow, topLeft, area)
    drawRect(colors.outline, topLeft, area, style = Stroke(2.dp.toPx()))
}

/**
 * Draws the marks of [hole] through [view]: the tee, the line from the lie [lieM] to the basket, the
 * circle within which a landing is tapped in, and the basket in [basket], at least as large as its mark.
 * The marks' sizes are multiplied by [scale].
 */
internal fun DrawScope.drawHole(
    view: RangeView,
    hole: Hole,
    lieM: GroundPoint,
    colors: ColorScheme,
    basket: Color,
    scale: Float = 1f,
) {
    val line = 1.dp.toPx()
    val tee = view.toScreen(hole.teeM.xM, hole.teeM.yM).offset
    val center = view.toScreen(hole.basketM.xM, hole.basketM.yM).offset
    val pad = Size(16.dp.toPx() * scale, 6.dp.toPx() * scale)
    drawRect(colors.onSurface, topLeft = tee.copy(x = tee.x - pad.width / 2, y = tee.y - pad.height / 2), size = pad)
    val dash = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx() * scale, 6.dp.toPx() * scale))
    drawLine(colors.outline, view.toScreen(lieM.xM, lieM.yM).offset, center, strokeWidth = 2 * line, pathEffect = dash)
    val basketPx = maxOf(Hole.BASKET_RADIUS_M.toFloat() * view.pxPerM, BASKET_MARK_DP.dp.toPx() * scale)
    val tapInPx = Hole.TAP_IN_M.toFloat() * view.pxPerM
    if (tapInPx > basketPx + 2 * line) {
        drawCircle(basket, radius = tapInPx, center = center, style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * line, 4 * line))))
    }
    drawCircle(basket, radius = basketPx, center = center, alpha = BASKET_FILL_ALPHA)
    drawCircle(basket, radius = basketPx, center = center, style = Stroke(2 * line))
}

/** Returns the basket's color for the theme's surface: light green on a dark one and dark green otherwise. */
@Composable
internal fun basketColor(): Color = if (isDarkSurface()) Color(0xFF7BD88F) else Color(0xFF1E7B34)

/** Width in dp of the hole's map. */
private const val MAP_WIDTH_DP = 120

/** Height in dp of the hole's map, which fits the bundled hole's bounds at the map's width. */
private const val MAP_HEIGHT_DP = 195

/** Size of the marks on the hole's map as a fraction of their size on the playback. */
private const val MAP_MARK_SCALE = 0.6f

/** Smallest radius in dp of the basket's mark. */
private const val BASKET_MARK_DP = 6

/** Opacity of the basket's fill inside its rim. */
private const val BASKET_FILL_ALPHA = 0.35f
