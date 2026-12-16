package sapienz.allison.disclab.range

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sapienz.allison.disclab.R
import sapienz.allison.disclab.hole.HoleThrow
import sapienz.allison.disclab.hole.basketColor
import sapienz.allison.disclab.hole.drawBounds
import sapienz.allison.disclab.hole.drawHole
import sapienz.allison.disclab.hole.endText
import sapienz.allison.disclab.hole.scoreText
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.saveText
import sapienz.allison.disclab.saves.SaveState
import sapienz.allison.disclab.SendState
import sapienz.allison.disclab.settings.SpeedUnit
import sapienz.allison.disclab.wind.CALM_LINE_DP
import sapienz.allison.disclab.wind.WindCard

/**
 * Full-screen top-down playback of the computed throw [computed] on the range, with its [save] state and the session's
 * statistics [stats] of its power mode, speeds in [unit], and the trail drawn while [showTrail].
 * A tap on the range, Play or Replay flies the disc from the
 * release in real time by the trajectory's sample times and draws its path; after the landing the
 * landing marker shows the distance, and the sheet below the range shows the result, whose details
 * open above the sheet. An overlay at the top of the range shows the disc's release speed and the
 * power mode before, during and after every play, and the flight is drawn below it. A throw in a
 * wind also shows the wind and a thin line that flies it without the wind beside the disc. Back and the system back call [onBack], and Next throw calls [onNextThrow]. Playing never sends anything.
 *
 * A throw on a hole flies from its lie over the hole's bounds, tee and basket, and stops where it hit
 * the basket. After the landing the sheet shows what it did there and the round's score, and for
 * a throw of this run that completed the hole, Play round calls [onPlayRound] and Finish [onFinish]
 * in place of Next throw.
 *
 * As the [step] of a round that plays throw by throw, the throw starts by itself. A moment after its
 * landing the round goes on to the next throw, unless the details are open, and the sheet's buttons
 * start the round again or go on at once.
 */
@Composable
fun PlaybackScreen(
    computed: SendState.Computed,
    save: SaveState?,
    readMs: Double?,
    stats: ModeStats,
    unit: SpeedUnit,
    showTrail: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onNextThrow: () -> Unit = {},
    onPlayRound: () -> Unit = {},
    onFinish: () -> Unit = {},
    step: RoundStep? = null,
) {
    val flight = computed.result.flight
    val hole = computed.hole
    val trajectory = remember(flight, hole) { flownTrajectory(flight, hole?.hitTimeS) }
    // The server's distance is that of the free flight, which a hit ends early.
    val distanceM = if (hole?.hitTimeS != null) trajectory.distanceM else flight.distanceM
    val calm = remember(flight) { calmTrajectory(flight) }
    // The play ends once the disc and its flight without the wind have landed.
    val endS = maxOf(trajectory.endS, calm?.endS ?: 0.0)
    val figures = remember(computed.result) { ResultFigures.of(computed.result) }
    // Number of plays started; each one restarts the flight from the release.
    var plays by remember { mutableIntStateOf(if (step == null) 0 else 1) }
    var timeS by remember { mutableDoubleStateOf(0.0) }
    // Whether the result's details show above the sheet.
    var expanded by remember { mutableStateOf(false) }
    val onExpandedChange: (Boolean) -> Unit = remember { { expanded = it } }
    LaunchedEffect(plays) {
        if (plays == 0) return@LaunchedEffect
        expanded = false
        timeS = 0.0
        val startNs = withFrameNanos { it }
        while (timeS < endS) {
            timeS = withFrameNanos { (it - startNs) / 1e9 }.coerceAtMost(endS)
        }
    }
    val ended = plays > 0 && timeS >= endS
    if (step != null && !step.isLast) {
        LaunchedEffect(ended, expanded) {
            if (!ended || expanded) return@LaunchedEffect
            delay(STEP_PAUSE_MS)
            step.onNext()
        }
    }
    BackHandler(onBack = onBack)
    val flying = plays > 0 && timeS < trajectory.endS
    val landed = plays > 0 && !flying
    val mode = powerModeName(computed.mode, onHole = hole != null)
    val overlay = ReleaseOverlay.of(
        computed.result,
        stringResource(if (unit == SpeedUnit.KMH) R.string.playback_release_speed_kmh else R.string.playback_release_speed),
        stringResource(R.string.playback_release_caption),
        mode,
        unit,
        LocalConfiguration.current.locales[0],
    )
    // Heights in px of the overlay and of the wind's card with the legend above it, with their padding, which the flight's area stays below.
    var overlayHeightPx by remember { mutableIntStateOf(0) }
    var windHeightPx by remember { mutableIntStateOf(0) }
    val wind = flight.wind
    val calmColor = calmLineColor()
    // Gives the screen's text the theme's color on its surface, light or dark.
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) {
                    Text(text = stringResource(R.string.playback_back))
                }
                Text(
                    text = when {
                        step != null -> stringResource(R.string.round_playback_title, step.number, step.count)
                        hole != null -> stringResource(R.string.hole_playback_title, hole.number)
                        else -> stringResource(R.string.playback_title, computed.throwId.take(8))
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                RangeCanvas(
                    trajectory = trajectory,
                    timeS = timeS,
                    landed = landed,
                    distanceM = distanceM,
                    showTrail = showTrail,
                    hole = hole,
                    calm = calm,
                    calmColor = calmColor,
                    topInsetPx = maxOf(overlayHeightPx, windHeightPx).toFloat(),
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { plays++ } },
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .onSizeChanged { windHeightPx = if (wind != null) it.height else 0 }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showTrail) HeightLegend(stops = heightStops())
                    if (wind != null) WindCard(wind, unit, calmColor)
                }
                ReleaseSpeed(
                    overlay = overlay,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .onSizeChanged { overlayHeightPx = it.height }
                        .padding(12.dp),
                )
                ResultDetails(
                    visible = landed && expanded,
                    figures = figures,
                    mode = mode,
                    tier = if (computed.fellBack) {
                        stringResource(R.string.sheet_tier_fell_back, computed.result.tier)
                    } else {
                        computed.result.tier
                    },
                    unit = unit,
                    onExpandedChange = onExpandedChange,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            val end = trajectory.samples.last()
            val replay = SheetAction(stringResource(if (plays == 0) R.string.playback_play else R.string.playback_replay), enabled = !flying) { plays++ }
            ResultSheet(
                line = when {
                    landed && hole != null -> endText(hole, distanceM, GroundPoint(end.xM, end.yM))
                    landed -> landingText(flight.distanceM, flight.flightTimeS, end.yM)
                    flying -> stringResource(R.string.playback_flying, timeS, trajectory.positionAt(timeS).zM)
                    else -> stringResource(R.string.playback_hint)
                },
                save = readMs?.let { stringResource(R.string.saved_read, it) } ?: save?.let { saveText(it) }.orEmpty(),
                // The score shows after the landing, so it doesn't tell the flight's end.
                summary = if (hole == null) sessionText(stats, mode) else if (landed) scoreText(hole) else "",
                landed = landed,
                expanded = expanded,
                onExpandedChange = onExpandedChange,
                actions = when {
                    step != null -> listOf(
                        SheetAction(stringResource(R.string.round_replay), onClick = step.onRestart),
                        SheetAction(stringResource(if (step.isLast) R.string.round_done else R.string.round_next), onClick = step.onNext),
                    )

                    hole?.completed == true && readMs == null -> listOf(
                        replay,
                        SheetAction(stringResource(R.string.round_play), onClick = onPlayRound),
                        SheetAction(stringResource(R.string.hole_finish), onClick = onFinish),
                    )

                    else -> listOf(replay, SheetAction(stringResource(R.string.playback_next_throw), onClick = onNextThrow))
                },
            )
        }
    }
}

/**
 * The place of a throw in a round that plays throw by throw: the round's throw [number], of which the
 * last is [count]. [onNext] goes on to the next throw, or ends the round after the last, and
 * [onRestart] starts the round again.
 */
class RoundStep(val number: Int, val count: Int, val onNext: () -> Unit, val onRestart: () -> Unit) {
    /** Whether this is the round's last throw. */
    val isLast: Boolean get() = number == count
}

/** Shows the release overlay [overlay]: the speed in large figures above its caption, and a line for a clipped throw. */
@Composable
private fun ReleaseSpeed(overlay: ReleaseOverlay, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier = modifier
            .background(colors.surface, shape)
            .border(1.dp, colors.outlineVariant, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = overlay.speed,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.primary,
        )
        Text(text = overlay.caption, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        if (overlay.clipped) {
            Text(
                text = stringResource(R.string.playback_clipped),
                style = MaterialTheme.typography.labelMedium,
                color = colors.tertiary,
            )
        }
    }
}

/**
 * Shows the scale of the trail's colors, [stops] from the ground to [HeightStyle.TOP_M] and above,
 * with its heights.
 */
@Composable
private fun HeightLegend(stops: List<Int>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall
    Column(
        modifier = modifier
            .background(colors.surface, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(text = stringResource(R.string.legend_height), style = style, color = colors.onSurfaceVariant)
        Box(
            modifier = Modifier
                .padding(vertical = 2.dp)
                .size(width = LEGEND_WIDTH_DP.dp, height = 8.dp)
                .background(Brush.horizontalGradient(stops.map { Color(it) }), RoundedCornerShape(4.dp)),
        )
        Box(modifier = Modifier.width(LEGEND_WIDTH_DP.dp)) {
            val top = HeightStyle.TOP_M.toInt()
            Text(text = stringResource(R.string.legend_tick, 0), style = style, modifier = Modifier.align(Alignment.CenterStart))
            Text(text = stringResource(R.string.legend_tick, top / 2), style = style, modifier = Modifier.align(Alignment.Center))
            Text(text = stringResource(R.string.legend_top, top), style = style, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** Returns true when the theme's surface is dark. */
@Composable
internal fun isDarkSurface(): Boolean = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE

/** Returns the trail's color stops for the theme's surface: dark to light on a dark one, light to dark otherwise. */
@Composable
private fun heightStops(): List<Int> = if (isDarkSurface()) HeightStyle.DARK_STOPS else HeightStyle.LIGHT_STOPS

/** Returns the color of the line of the flight without its wind: white on a dark surface and dark gray on a light one. */
@Composable
private fun calmLineColor(): Color = if (isDarkSurface()) Color.White else Color.DarkGray

/**
 * Returns where the disc landed: [distanceM] from the tee after [flightTimeS] s, and [sideM] to the
 * left (positive) or right of the forward line.
 */
@Composable
private fun landingText(distanceM: Double, flightTimeS: Double, sideM: Double): String = when {
    sideM >= ON_LINE_M -> stringResource(R.string.playback_landed_left, distanceM, flightTimeS, sideM)
    sideM <= -ON_LINE_M -> stringResource(R.string.playback_landed_right, distanceM, flightTimeS, -sideM)
    else -> stringResource(R.string.playback_landed_on_line, distanceM, flightTimeS)
}

/**
 * Draws the range with the grid, the tee and the forward line, the trail of [trajectory] flown by
 * [timeS] while [showTrail] with the disc at its end, and once [landed] the landing marker labeled
 * with [distanceM].
 * The trail's color follows the height on the scale of [HeightStyle], and its width grows from the
 * release height to the flight's highest point. A thin line in [calmColor] with a dot at its end
 * flies [calm], the flight without its wind, by the same [timeS]. The flight's area lies below the canvas's top
 * [topInsetPx] px. For a throw on a [hole], its bounds, tee and basket take the place of the range's
 * tee and forward line.
 */
@Composable
private fun RangeCanvas(
    trajectory: Trajectory,
    timeS: Double,
    landed: Boolean,
    distanceM: Double,
    showTrail: Boolean,
    hole: HoleThrow?,
    calm: Trajectory?,
    calmColor: Color,
    topInsetPx: Float,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val landingStyle = MaterialTheme.typography.labelLarge.copy(color = colors.error)
    val textMeasurer = rememberTextMeasurer()
    val gridLabel = stringResource(R.string.playback_grid)
    val landingLabel = stringResource(R.string.playback_distance, distanceM)
    val stops = heightStops()
    val releaseM = trajectory.samples.first().zM
    val highestM = remember(trajectory) { trajectory.samples.maxOf { it.zM } }
    val basket = basketColor()
    Canvas(
        // Keeps a hole's bounds, which can lie outside the view, off the rest of the screen.
        modifier = modifier.clipToBounds().background(if (hole == null) colors.surfaceContainerLow else colors.surfaceContainerHighest),
    ) {
        if (size.width <= 0f || size.height <= topInsetPx) return@Canvas
        val view = RangeView(size.width, size.height, trajectory, topInsetPx, calm, hole?.hole?.basketM)
        val line = 1.dp.toPx()
        if (hole != null) drawBounds(view, hole.hole, colors)
        for (xM in view.gridAcrossM()) {
            val y = view.toScreen(xM, 0.0).y
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), strokeWidth = line)
            // Leaves out the labels in the top band, which the legend and the release overlay cover.
            if (y >= topInsetPx) drawText(textMeasurer, gridLabel.format(xM.toInt()), Offset(4.dp.toPx(), y + 2.dp.toPx()), labelStyle)
        }
        // A hole has no forward line in the place of the grid line at y = 0.
        for (yM in view.gridAlongM() + if (hole != null) listOf(0.0) else emptyList()) {
            val x = view.toScreen(0.0, yM).x
            drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, size.height), strokeWidth = line)
        }
        if (hole != null) {
            drawHole(view, hole.hole, hole.lieBeforeM, colors, basket)
        } else {
            val tee = view.toScreen(0.0, 0.0).offset
            val dash = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()))
            drawLine(colors.outline, tee, Offset(tee.x, 0f), strokeWidth = 2 * line, pathEffect = dash)
            drawRect(colors.onSurface, topLeft = tee - Offset(8.dp.toPx(), 3.dp.toPx()), size = Size(16.dp.toPx(), 6.dp.toPx()))
        }

        if (calm != null && timeS > 0.0) {
            val points = calm.pathUntil(timeS).map { view.toScreen(it.xM, it.yM).offset }
            val line = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(line, calmColor, style = Stroke(CALM_LINE_DP.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(calmColor, radius = 3.dp.toPx(), center = points.last())
        }

        val narrowPx = TRAIL_NARROW_DP.dp.toPx()
        val extraPx = (TRAIL_WIDE_DP - TRAIL_NARROW_DP).dp.toPx()
        val trail = if (showTrail) trailOf(trajectory.pathUntil(timeS), releaseM, highestM) else emptyList()
        for (segment in trail) {
            drawLine(
                color = Color(HeightStyle.colorAt(segment.heightM, stops)),
                start = view.toScreen(segment.from.xM, segment.from.yM).offset,
                end = view.toScreen(segment.to.xM, segment.to.yM).offset,
                strokeWidth = narrowPx + extraPx * segment.widthFraction.toFloat(),
                cap = StrokeCap.Round,
            )
        }

        if (landed) {
            val landing = trajectory.samples.last()
            val mark = view.toScreen(landing.xM, landing.yM).offset
            drawCircle(colors.error, radius = 10.dp.toPx(), center = mark, style = Stroke(width = 2 * line))
            // A disc in the basket has no label, which would cover the basket.
            if (hole?.hitTimeS == null) {
                val label = textMeasurer.measure(landingLabel, landingStyle)
                // Puts the label right of the marker, or left of it where it would leave the canvas.
                val gap = 14.dp.toPx()
                val x = if (mark.x + gap + label.size.width <= size.width) mark.x + gap else mark.x - gap - label.size.width
                drawText(label, topLeft = Offset(x, mark.y - label.size.height / 2f))
            }
        }
        val disc = trajectory.positionAt(timeS)
        drawCircle(colors.primary, radius = 7.dp.toPx(), center = view.toScreen(disc.xM, disc.yM).offset)
    }
}

/** This point as an [Offset]. */
internal val ScreenPoint.offset get() = Offset(x, y)

/** Time in ms from the end of a throw's flight to the round's next throw. */
private const val STEP_PAUSE_MS = 2_000L

/** Largest distance in m from the forward line at which a landing counts as on it. */
private const val ON_LINE_M = 0.05

/** Width in dp of the trail at and below the release height. */
private const val TRAIL_NARROW_DP = 3f

/** Width in dp of the trail at the flight's highest point. */
private const val TRAIL_WIDE_DP = 7f

/** Width in dp of the legend's color bar. */
private const val LEGEND_WIDTH_DP = 96

/** Luminance below which a surface counts as dark. */
private const val DARK_LUMINANCE = 0.5f
