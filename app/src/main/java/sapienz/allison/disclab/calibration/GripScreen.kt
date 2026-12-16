package sapienz.allison.disclab.calibration

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.ui.theme.NavyDeep
import sapienz.allison.disclab.ui.theme.NavyTop

/** Background of the grip step, the same as the app icon's. */
private val GripBackground = Brush.verticalGradient(listOf(NavyTop, NavyDeep))

/**
 * Full-screen grip step: a flat disc as a guide, and below it [step]'s status and a confirm
 * button. Forwards the confirm button to [onConfirm] and the cancel button and back to [onCancel].
 */
@Composable
fun GripScreen(step: CalibrationStep, onConfirm: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onCancel)
    Box(modifier = modifier.fillMaxSize().background(GripBackground)) {
        FlatDisc(ready = step.status == StepStatus.READY, modifier = Modifier.align(Alignment.Center).size(260.dp, 120.dp))
        StepTopBar(step = step, onCancel = onCancel, modifier = Modifier.align(Alignment.TopCenter))
        StepBottomPanel(
            step = step,
            hint = stringResource(R.string.grip_hint),
            confirmLabel = stringResource(R.string.grip_confirm),
            onConfirm = onConfirm,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/** Draws a disc lying flat, seen slightly from above, with a rim that turns green while [ready]. */
@Composable
private fun FlatDisc(ready: Boolean, modifier: Modifier = Modifier) {
    val rim by animateColorAsState(if (ready) ReadyColor else Color.White.copy(alpha = 0.8f), label = "rim")
    Canvas(modifier = modifier) {
        val stroke = 2.dp.toPx()
        // Draws the disc's edge below its top face, then the top face, the rim and the flight plate.
        val faceHeight = size.height * 0.6f
        val edge = 10.dp.toPx()
        drawOval(color = Color.White.copy(alpha = 0.12f), topLeft = Offset(0f, edge), size = Size(size.width, faceHeight))
        drawOval(
            brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.10f))),
            topLeft = Offset.Zero,
            size = Size(size.width, faceHeight),
        )
        drawOval(color = rim, topLeft = Offset.Zero, size = Size(size.width, faceHeight), style = Stroke(stroke))
        val inset = size.width * 0.18f
        drawOval(
            color = Color.White.copy(alpha = 0.3f),
            topLeft = Offset(inset, faceHeight * 0.18f),
            size = Size(size.width - 2 * inset, faceHeight * 0.64f),
            style = Stroke(stroke / 2),
        )
    }
}
