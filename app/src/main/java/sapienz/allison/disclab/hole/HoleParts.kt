package sapienz.allison.disclab.hole

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.SendState
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.range.RangeView
import sapienz.allison.disclab.range.Trajectory
import sapienz.allison.disclab.range.ViewArea
import sapienz.allison.disclab.range.flownTrajectory
import sapienz.allison.disclab.range.isDarkSurface
import sapienz.allison.disclab.range.offset
import sapienz.allison.disclab.range.powerModeName

/**
 * Shows the choice between the driving range and the hole, which goes to [onPlayHole], and while the
 * hole is played its [state]: the map with the round's [throws], the distance to the basket, the
 * score, the throw sent last ([send]) with the button that calls [onPlay], the power of the next
 * throw, which goes to [onPowerChange], and the button that calls [onNewRound]. Once the hole is
 * complete, another button calls [onPlayRound]. All of it reacts only while [enabled].
 */
@Composable
internal fun Game(
    state: HoleState,
    throws: List<SendState.Computed>,
    send: SendState?,
    enabled: Boolean,
    onPlayHole: (Boolean) -> Unit,
    onPowerChange: (PowerMode) -> Unit,
    onNewRound: () -> Unit,
    onPlay: () -> Unit,
    onPlayRound: () -> Unit,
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
        HoleMap(round, throws, Modifier.size(width = MAP_WIDTH_DP.dp, height = MAP_HEIGHT_DP.dp))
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
            if (round.completed) {
                OutlinedButton(onClick = onPlayRound, enabled = enabled) {
                    Text(text = stringResource(R.string.round_play))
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
internal fun scoreText(played: HoleThrow): String = scoreText(played.strokes, played.hole.par, played.completed)

/** Returns the score of a round with [strokes] on a hole of [par]: the strokes so far, or once it is [completed] the strokes against par. */
@Composable
internal fun scoreText(strokes: Int, par: Int, completed: Boolean): String {
    if (!completed) return pluralStringResource(R.plurals.hole_score, strokes, strokes, par)
    val toPar = strokes - par
    val against = when {
        toPar < 0 -> stringResource(R.string.hole_under_par, "${-toPar}")
        toPar > 0 -> stringResource(R.string.hole_over_par, "$toPar")
        else -> stringResource(R.string.hole_even_par)
    }
    return pluralStringResource(R.plurals.hole_finished, strokes, strokes, against)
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

/**
 * Shows the hole of [round] from above, x up and y to the left: the flights of its [throws] so far with
 * their landings, one out of bounds in its own color, the disc at the lie, and until the hole is
 * complete the straight line to the basket with the meters left.
 */
@Composable
private fun HoleMap(round: Round, throws: List<SendState.Computed>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val basket = basketColor()
    val description = stringResource(R.string.hole_map, round.remainingM)
    val flights = remember(throws) { throws.map { flownTrajectory(it.result.flight, it.hole?.hitTimeS) } }
    val area = remember(round.hole, flights) { mapArea(round.hole, flights) }
    val measurer = rememberTextMeasurer()
    val distance = stringResource(R.string.playback_distance, round.remainingM)
    val distanceStyle = MaterialTheme.typography.labelLarge.copy(color = basket, fontWeight = FontWeight.Bold)
    Canvas(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(colors.surfaceContainerHighest)
            .border(1.dp, colors.outline, MaterialTheme.shapes.small)
            .semantics { contentDescription = description },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val view = RangeView(size.width, size.height, area)
        drawBounds(view, round.hole, colors)
        drawHole(view, round.hole, round.lieM, colors, basket, MAP_MARK_SCALE)
        for ((flight, played) in flights.zip(throws)) {
            val color = if (played.hole?.penalty == true) colors.error else colors.primary
            val points = flight.samples.map { view.toScreen(it.xM, it.yM).offset }
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(color, radius = 3.dp.toPx(), center = points.last())
        }
        val lie = view.toScreen(round.lieM.xM, round.lieM.yM).offset
        drawCircle(colors.surface, radius = 7.dp.toPx(), center = lie)
        drawCircle(colors.primary, radius = 5.dp.toPx(), center = lie)
        if (!round.completed) {
            val center = view.toScreen(round.hole.basketM.xM, round.hole.basketM.yM).offset
            drawDistance(measurer.measure(distance, distanceStyle), (lie + center) / 2f, colors.surface)
        }
    }
}

/** Draws the distance [label] on a ground of [color] beside the point [at], on its right side or on its left where it would leave the canvas. */
private fun DrawScope.drawDistance(label: TextLayoutResult, at: Offset, color: Color) {
    val gap = 10.dp.toPx()
    val pad = 4.dp.toPx()
    val width = label.size.width
    val x = if (at.x + gap + width + pad <= size.width) at.x + gap else at.x - gap - width
    val y = at.y - label.size.height / 2f
    drawRoundRect(color, Offset(x - pad, y), Size(width + 2 * pad, label.size.height.toFloat()), CornerRadius(pad), alpha = LABEL_GROUND_ALPHA)
    drawText(label, topLeft = Offset(x, y))
}

/** Returns the area of the map of [hole] that holds its tee, its basket with the circle of the tap-in, and every one of [flights]. */
internal fun mapArea(hole: Hole, flights: List<Trajectory>): ViewArea {
    val basket = listOf(-Hole.TAP_IN_M, Hole.TAP_IN_M).map { GroundPoint(hole.basketM.xM + it, hole.basketM.yM + it) }
    return ViewArea.holding(basket + hole.teeM + flights.flatMap { it.samples }.map { GroundPoint(it.xM, it.yM) })
}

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
    drawLine(basket, view.toScreen(lieM.xM, lieM.yM).offset, center, strokeWidth = 2 * line, pathEffect = dash)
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
private const val MAP_WIDTH_DP = 150

/** Height in dp of the hole's map. */
private const val MAP_HEIGHT_DP = 230

/** Opacity of the ground behind the distance on the hole's map. */
private const val LABEL_GROUND_ALPHA = 0.85f

/** Size of the marks on the hole's map as a fraction of their size on the playback. */
private const val MAP_MARK_SCALE = 0.6f

/** Smallest radius in dp of the basket's mark. */
private const val BASKET_MARK_DP = 6

/** Opacity of the basket's fill inside its rim. */
private const val BASKET_FILL_ALPHA = 0.35f
