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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import sapienz.allison.disclab.R

/** Whether the app may use the camera, as far as the aim step knows. */
private enum class CameraAccess { ASKING, GRANTED, DENIED }

/**
 * Full-screen aim step: the back camera's preview with a crosshair at its center, and below it
 * [step]'s status and a confirm button. Asks for the camera permission when it opens, reports to
 * [onPreviewChange] whether the preview is shown, and forwards the confirm button to [onConfirm]
 * and the cancel button and back to [onCancel]. The camera is open only while this composable is
 * shown and the screen is started.
 */
@Composable
fun AimScreen(
    step: CalibrationStep,
    onPreviewChange: (Boolean) -> Unit,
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
    BackHandler(onBack = onCancel)

    val previewShown = access == CameraAccess.GRANTED && !cameraFailed
    val previewChange by rememberUpdatedState(onPreviewChange)
    // Reports the preview's state, and that it is gone when the aim step closes.
    DisposableEffect(previewShown) {
        previewChange(previewShown)
        onDispose { previewChange(false) }
    }
    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        when {
            access == CameraAccess.DENIED -> CameraDenied(
                onAllow = { request.launch(Manifest.permission.CAMERA) },
                onOpenSettings = context::openAppSettings,
                modifier = Modifier.align(Alignment.Center),
            )

            cameraFailed -> StepMessage(
                text = stringResource(R.string.aim_camera_unavailable),
                modifier = Modifier.align(Alignment.Center),
            )

            access == CameraAccess.GRANTED -> {
                CameraPreview(onUnavailable = { cameraFailed = true }, modifier = Modifier.fillMaxSize())
                Crosshair(ready = step.status == StepStatus.READY, modifier = Modifier.fillMaxSize())
            }
        }
        StepTopBar(step = step, onCancel = onCancel, modifier = Modifier.align(Alignment.TopCenter))
        if (previewShown) {
            StepBottomPanel(
                step = step,
                hint = stringResource(R.string.aim_hint),
                confirmLabel = stringResource(R.string.aim_confirm),
                onConfirm = onConfirm,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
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

/** Explains why the camera is needed and offers to ask again or to open the app's settings. */
@Composable
private fun CameraDenied(onAllow: () -> Unit, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        StepMessage(text = stringResource(R.string.aim_camera_denied))
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAllow) {
            Text(text = stringResource(R.string.aim_allow_camera))
        }
        TextButton(onClick = onOpenSettings, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text(text = stringResource(R.string.aim_open_settings))
        }
    }
}

/** Returns true when the app holds the camera permission. */
private fun Context.hasCameraPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Opens this app's page in the system settings. */
internal fun Context.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)
