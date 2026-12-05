package sapienz.allison.disclab.calibration

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R

/** Color of the reticle and the status dot while the pose is steady. */
internal val ReadyColor = Color(0xFF4ADE80)

/** Color of the status dot while the pose is not yet steady. */
private val SettlingColor = Color(0xFFFBBF24)

/** Color of the status dot when the device can't calibrate. */
private val FailedColor = Color(0xFFF87171)

/** Shadow under the text of the steps, which keeps it legible on bright scenes. */
private val TextShadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 1f), blurRadius = 6f)

/** Returns this style with [TextShadow]. */
private fun TextStyle.shadowed() = copy(shadow = TextShadow)

/** Shows [step]'s title and number and a cancel button over a dark gradient below the status bar. */
@Composable
internal fun StepTopBar(step: CalibrationStep, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val name = stringResource(if (step.kind == StepKind.AIM) R.string.aim_title else R.string.grip_title)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.7f),
                    0.6f to Color.Black.copy(alpha = 0.45f),
                    1f to Color.Transparent,
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        TextButton(
            onClick = onCancel,
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Text(text = stringResource(R.string.step_cancel), style = MaterialTheme.typography.labelLarge.shadowed())
        }
        Text(
            text = if (step.count > 1) stringResource(R.string.step_title, name, step.number, step.count) else name,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.shadowed(),
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

/**
 * Shows [step]'s status, [hint] and the confirm button labeled [confirmLabel], enabled when [step]
 * allows a confirm, over a dark gradient above the navigation bar.
 */
@Composable
internal fun StepBottomPanel(
    step: CalibrationStep,
    hint: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (step.status) {
        StepStatus.READY -> ReadyColor
        StepStatus.NO_SENSOR -> FailedColor
        StepStatus.WAITING -> Color.White.copy(alpha = 0.6f)
        StepStatus.NOT_UPRIGHT, StepStatus.UNSTEADY -> SettlingColor
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.3f to Color.Black.copy(alpha = 0.6f),
                    1f to Color.Black.copy(alpha = 0.85f),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(10.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(step.statusLabel()),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.shadowed(),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = hint,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyMedium.shadowed(),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onConfirm,
            enabled = step.canConfirm,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = Color.Black,
                disabledContainerColor = Color.White.copy(alpha = 0.2f),
                disabledContentColor = Color.White.copy(alpha = 0.5f),
            ),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(text = confirmLabel, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Shows [text] centered in white. */
@Composable
internal fun StepMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = modifier.padding(horizontal = 32.dp),
    )
}

@StringRes
private fun CalibrationStep.statusLabel(): Int = when (status) {
    StepStatus.NO_SENSOR -> R.string.step_status_no_sensor
    StepStatus.WAITING -> R.string.step_status_waiting
    StepStatus.NOT_UPRIGHT -> R.string.step_status_not_upright
    StepStatus.UNSTEADY -> if (kind == StepKind.AIM) R.string.aim_status_unsteady else R.string.grip_status_unsteady
    StepStatus.READY -> R.string.step_status_ready
}
