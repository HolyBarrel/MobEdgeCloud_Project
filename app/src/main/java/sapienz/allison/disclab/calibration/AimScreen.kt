package sapienz.allison.disclab.calibration

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import sapienz.allison.disclab.R

/** Color of the crosshair and the status dot while the phone is upright and steady. */
private val ReadyColor = Color(0xFF4ADE80)

/** Color of the status dot while the phone is not yet upright and steady. */
private val SettlingColor = Color(0xFFFBBF24)

/** Color of the status dot when the device can't aim. */
private val FailedColor = Color(0xFFF87171)

/** Shadow under the text drawn over the preview, which keeps it legible on bright scenes. */
private val OverPreview = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 1f), blurRadius = 6f)

/** Returns this style with [OverPreview]'s shadow. */
private fun TextStyle.overPreview() = copy(shadow = OverPreview)

/** Whether the app may use the camera, as far as the aim step knows. */
private enum class CameraAccess { ASKING, GRANTED, DENIED }

/**
 * Full-screen aim step: the back camera's preview with a crosshair at its center, and below it
 * [step]'s status and a confirm button. Asks for the camera permission when it opens, calls
 * [onTick] once per frame, and forwards the confirm button to [onConfirm] and the cancel button
 * and back to [onCancel]. The camera is open only while this composable is shown and the screen
 * is started.
 */
@Composable
fun AimScreen(
    step: AimStep,
    onTick: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var access by rememberSaveable {
        mutableStateOf(if (context.hasCameraPermission()) CameraAccess.GRANTED else CameraAccess.ASKING)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    var cameraFailed by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        access = if (granted) CameraAccess.GRANTED else CameraAccess.DENIED
    }
    LaunchedEffect(Unit) {
        if (access != CameraAccess.GRANTED && !asked) {
            asked = true
            request.launch(Manifest.permission.CAMERA)
        }
    }
    // Picks up a permission granted in the system settings.
    LifecycleResumeEffect(Unit) {
        if (context.hasCameraPermission()) access = CameraAccess.GRANTED
        onPauseOrDispose { }
    }
    val tick by rememberUpdatedState(onTick)
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            tick()
        }
    }
    BackHandler(onBack = onCancel)

    val ready = step.status == AimStatus.READY
    val previewShown = access == CameraAccess.GRANTED && !cameraFailed
    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        when {
            access == CameraAccess.DENIED -> CameraDenied(
                onAllow = { request.launch(Manifest.permission.CAMERA) },
                onOpenSettings = context::openAppSettings,
                modifier = Modifier.align(Alignment.Center),
            )

            cameraFailed -> Message(
                text = stringResource(R.string.aim_camera_unavailable),
                modifier = Modifier.align(Alignment.Center),
            )

            access == CameraAccess.GRANTED -> {
                CameraPreview(onUnavailable = { cameraFailed = true }, modifier = Modifier.fillMaxSize())
                Crosshair(ready = ready, modifier = Modifier.fillMaxSize())
            }
        }
        TopBar(onCancel = onCancel, modifier = Modifier.align(Alignment.TopCenter))
        if (previewShown) {
            BottomPanel(step = step, onConfirm = onConfirm, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

/**
 * Shows the back camera's preview, centered and cropped to fill [modifier]'s box, so the box's
 * center lies on the camera axis; calls [onUnavailable] when the camera can't be bound. The
 * preview is drawn in the app's own window.
 */
@Composable
private fun CameraPreview(onUnavailable: () -> Unit, modifier: Modifier = Modifier) {
    val appContext = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val surfaceRequest = remember { mutableStateOf<SurfaceRequest?>(null) }
    val preview = remember {
        Preview.Builder().build().apply { setSurfaceProvider { surfaceRequest.value = it } }
    }
    val unavailable by rememberUpdatedState(onUnavailable)
    LaunchedEffect(lifecycleOwner) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(appContext).also {
                it.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unavailable()
            return@LaunchedEffect
        }
        // Unbinds the preview, which closes the camera, when this composable leaves the screen.
        try {
            awaitCancellation()
        } finally {
            provider.unbind(preview)
        }
    }
    surfaceRequest.value?.let {
        CameraXViewfinder(surfaceRequest = it, implementationMode = ImplementationMode.EMBEDDED, modifier = modifier)
    }
}

/** Draws a reticle at the center of [modifier]'s box, white or, while [ready], green. */
@Composable
private fun Crosshair(ready: Boolean, modifier: Modifier = Modifier) {
    val color by animateColorAsState(if (ready) ReadyColor else Color.White, label = "crosshair")
    Canvas(modifier = modifier) {
        val stroke = 2.dp.toPx()
        // Draws a dark outline under the reticle so it stays visible on bright scenes.
        reticle(Color.Black.copy(alpha = 0.35f), stroke + 2.dp.toPx(), 4.dp.toPx())
        reticle(color, stroke, 3.dp.toPx())
    }
}

/** Draws a ring, four ticks outside it and a center dot of radius [dotRadius], with lines [width] wide. */
private fun DrawScope.reticle(color: Color, width: Float, dotRadius: Float) {
    val ring = 30.dp.toPx()
    val tickStart = 38.dp.toPx()
    val tickEnd = 54.dp.toPx()
    drawCircle(color = color, radius = ring, center = center, style = Stroke(width))
    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
        drawLine(
            color = color,
            start = center + Offset(dx * tickStart, dy * tickStart),
            end = center + Offset(dx * tickEnd, dy * tickEnd),
            strokeWidth = width,
            cap = StrokeCap.Round,
        )
    }
    drawCircle(color = color, radius = dotRadius, center = center)
}

/** Shows the title and a cancel button over a dark gradient below the status bar. */
@Composable
private fun TopBar(onCancel: () -> Unit, modifier: Modifier = Modifier) {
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
            Text(text = stringResource(R.string.aim_cancel), style = MaterialTheme.typography.labelLarge.overPreview())
        }
        Text(
            text = stringResource(R.string.aim_title),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.overPreview(),
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

/**
 * Shows [step]'s status, the hint and the confirm button, enabled when [step] allows a confirm,
 * over a dark gradient above the navigation bar.
 */
@Composable
private fun BottomPanel(step: AimStep, onConfirm: () -> Unit, modifier: Modifier = Modifier) {
    val dotColor = when (step.status) {
        AimStatus.READY -> ReadyColor
        AimStatus.NO_SENSOR -> FailedColor
        AimStatus.WAITING -> Color.White.copy(alpha = 0.6f)
        AimStatus.NOT_UPRIGHT, AimStatus.UNSTEADY -> SettlingColor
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
                text = stringResource(step.status.label()),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.overPreview(),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.aim_hint),
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyMedium.overPreview(),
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
            Text(text = stringResource(R.string.aim_confirm), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Explains why the camera is needed and offers to ask again or to open the app's settings. */
@Composable
private fun CameraDenied(onAllow: () -> Unit, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Message(text = stringResource(R.string.aim_camera_denied))
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAllow) {
            Text(text = stringResource(R.string.aim_allow_camera))
        }
        TextButton(onClick = onOpenSettings, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text(text = stringResource(R.string.aim_open_settings))
        }
    }
}

/** Shows [text] centered in white. */
@Composable
private fun Message(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = modifier.padding(horizontal = 32.dp),
    )
}

@StringRes
private fun AimStatus.label(): Int = when (this) {
    AimStatus.NO_SENSOR -> R.string.aim_status_no_sensor
    AimStatus.WAITING -> R.string.aim_status_waiting
    AimStatus.NOT_UPRIGHT -> R.string.aim_status_not_upright
    AimStatus.UNSTEADY -> R.string.aim_status_unsteady
    AimStatus.READY -> R.string.aim_status_ready
}

/** Returns true when the app holds the camera permission. */
private fun Context.hasCameraPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Opens this app's page in the system settings. */
private fun Context.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)
