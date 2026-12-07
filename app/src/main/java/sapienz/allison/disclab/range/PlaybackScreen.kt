package sapienz.allison.disclab.range

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.SendState

/**
 * Full-screen top-down playback of the computed throw [computed] on the range, with the session's
 * statistics [stats] of its power mode. A tap on the range, Play or Replay flies the disc from the
 * release in real time by the trajectory's sample times and draws its path; after the landing the
 * landing marker shows the distance, and the sheet below the range shows the result, whose details
 * open above the sheet. An overlay at the top of the range shows the disc's release speed and the
 * power mode before, during and after every play, and the flight is drawn below it. Back and the
 * system back call [onBack], and Next throw calls [onNextThrow]. Playing never sends anything.
 */
@Composable
fun PlaybackScreen(
    computed: SendState.Computed,
    stats: ModeStats,
    onBack: () -> Unit,
    onNextThrow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val flight = computed.result.flight
    val trajectory = remember(flight) { Trajectory(flight.samples) }
    val figures = remember(computed.result) { ResultFigures.of(computed.result) }
    // Number of plays started; each one restarts the flight from the release.
    var plays by remember { mutableIntStateOf(0) }
    var timeS by remember { mutableDoubleStateOf(0.0) }
    // Whether the result's details show above the sheet.
    var expanded by remember { mutableStateOf(false) }
    val onExpandedChange: (Boolean) -> Unit = remember { { expanded = it } }
    LaunchedEffect(plays) {
        if (plays == 0) return@LaunchedEffect
        expanded = false
        timeS = 0.0
        val startNs = withFrameNanos { it }
        while (timeS < trajectory.endS) {
            timeS = withFrameNanos { (it - startNs) / 1e9 }.coerceAtMost(trajectory.endS)
        }
    }
    BackHandler(onBack = onBack)
    val flying = plays > 0 && timeS < trajectory.endS
    val landed = plays > 0 && !flying
    val mode = powerModeName(computed.mode)
    val overlay = ReleaseOverlay.of(
        computed.result,
        stringResource(R.string.playback_release_speed),
        stringResource(R.string.playback_release_caption),
        mode,
        LocalConfiguration.current.locales[0],
    )
    // Height in px of the overlay with its padding, which the flight's area stays below.
    var overlayHeightPx by remember { mutableIntStateOf(0) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) {
                Text(text = stringResource(R.string.playback_back))
            }
            Text(
                text = stringResource(R.string.playback_title, computed.throwId.take(8)),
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
                distanceM = flight.distanceM,
                topInsetPx = overlayHeightPx.toFloat(),
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { plays++ } },
            )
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
                onExpandedChange = onExpandedChange,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        ResultSheet(
            line = when {
                landed -> landingText(flight.distanceM, flight.flightTimeS, trajectory.samples.last().yM)
                flying -> stringResource(R.string.playback_flying, timeS, trajectory.positionAt(timeS).zM)
                else -> stringResource(R.string.playback_hint)
            },
            stats = stats,
            mode = mode,
            landed = landed,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            playLabel = stringResource(if (plays == 0) R.string.playback_play else R.string.playback_replay),
            canPlay = !flying,
            onPlay = { plays++ },
            onNextThrow = onNextThrow,
        )
    }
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
 * Draws the range with the grid, the tee and the forward line, the path of [trajectory] flown by
 * [timeS] with the disc at its end, and once [landed] the landing marker labeled with [distanceM].
 * The flight's area lies below the canvas's top [topInsetPx] px.
 */
@Composable
private fun RangeCanvas(
    trajectory: Trajectory,
    timeS: Double,
    landed: Boolean,
    distanceM: Double,
    topInsetPx: Float,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val landingStyle = MaterialTheme.typography.labelLarge.copy(color = colors.error)
    val textMeasurer = rememberTextMeasurer()
    val gridLabel = stringResource(R.string.playback_grid)
    val landingLabel = stringResource(R.string.playback_distance, distanceM)
    Canvas(modifier = modifier.background(colors.surfaceContainerLow)) {
        if (size.width <= 0f || size.height <= topInsetPx) return@Canvas
        val view = RangeView(size.width, size.height, trajectory, topInsetPx)
        val line = 1.dp.toPx()
        for (xM in view.gridAcrossM()) {
            val y = view.toScreen(xM, 0.0).y
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), strokeWidth = line)
            drawText(textMeasurer, gridLabel.format(xM.toInt()), Offset(4.dp.toPx(), y + 2.dp.toPx()), labelStyle)
        }
        for (yM in view.gridAlongM()) {
            val x = view.toScreen(0.0, yM).x
            drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, size.height), strokeWidth = line)
        }
        val tee = view.toScreen(0.0, 0.0).offset
        val dash = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()))
        drawLine(colors.outline, tee, Offset(tee.x, 0f), strokeWidth = 2 * line, pathEffect = dash)
        drawRect(colors.onSurface, topLeft = tee - Offset(8.dp.toPx(), 3.dp.toPx()), size = Size(16.dp.toPx(), 6.dp.toPx()))

        val path = Path()
        trajectory.pathUntil(timeS).forEachIndexed { i, sample ->
            val point = view.toScreen(sample.xM, sample.yM)
            if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(path, colors.primary, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        if (landed) {
            val landing = trajectory.samples.last()
            val mark = view.toScreen(landing.xM, landing.yM).offset
            drawCircle(colors.error, radius = 10.dp.toPx(), center = mark, style = Stroke(width = 2 * line))
            val label = textMeasurer.measure(landingLabel, landingStyle)
            // Puts the label right of the marker, or left of it where it would leave the canvas.
            val gap = 14.dp.toPx()
            val x = if (mark.x + gap + label.size.width <= size.width) mark.x + gap else mark.x - gap - label.size.width
            drawText(label, topLeft = Offset(x, mark.y - label.size.height / 2f))
        }
        val disc = trajectory.positionAt(timeS)
        drawCircle(colors.primary, radius = 7.dp.toPx(), center = view.toScreen(disc.xM, disc.yM).offset)
    }
}

/** This point as an [Offset]. */
private val ScreenPoint.offset get() = Offset(x, y)

/** Largest distance in m from the forward line at which a landing counts as on it. */
private const val ON_LINE_M = 0.05
