package sapienz.allison.disclab.wind

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.calibration.openAppSettings
import sapienz.allison.disclab.settings.SpeedUnit

/** Returns [wind] as text: its speed in [unit], and the direction it comes from as a compass point and in degrees. */
@Composable
internal fun windText(wind: Wind, unit: SpeedUnit): String =
    stringResource(R.string.wind_text, speedText(wind.speedMps, unit), stringArrayResource(R.array.compass_points)[wind.compassPoint], wind.fromDeg)

/** Returns the speed [mps] in m/s as text in [unit]. */
@Composable
private fun speedText(mps: Double, unit: SpeedUnit): String =
    stringResource(if (unit == SpeedUnit.KMH) R.string.value_speed_kmh else R.string.value_speed, unit.of(mps))

/** Returns the text that says that a wind was raised from [measuredMps] m/s, in [unit]. */
@Composable
private fun raisedText(measuredMps: Double, unit: SpeedUnit): String = stringResource(R.string.wind_raised, speedText(measuredMps, unit))

/** Shows an arrow in [color] that points where [wind] blows toward, on a view with north up. */
@Composable
internal fun WindArrow(wind: Wind, color: Color, modifier: Modifier = Modifier) {
    val toward = Wind(wind.speedMps, wind.towardDeg).compassPoint
    val description = stringResource(R.string.wind_arrow, stringArrayResource(R.array.compass_points)[toward])
    Canvas(
        modifier = modifier
            .size(ARROW_DP.dp)
            .rotate(wind.towardDeg.toFloat())
            .semantics { contentDescription = description },
    ) {
        val width = 2.dp.toPx()
        val tip = Offset(size.width / 2f, width)
        val head = size.width * HEAD_FRACTION
        drawLine(color, Offset(tip.x, size.height - width), tip, width, StrokeCap.Round)
        drawLine(color, tip, Offset(tip.x - head, tip.y + head), width, StrokeCap.Round)
        drawLine(color, tip, Offset(tip.x + head, tip.y + head), width, StrokeCap.Round)
    }
}

/**
 * Shows the [wind] that a throw flew in, with its speed in [unit] and its arrow, the key to the line
 * of the flight without it, drawn in [calmColor], and the source of the wind.
 */
@Composable
internal fun WindCard(wind: Wind, unit: SpeedUnit, calmColor: Color, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelSmall
    Row(
        modifier = modifier
            .background(colors.surface, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WindArrow(wind, colors.onSurface)
        Column {
            Text(text = windText(wind, unit), style = style)
            wind.measuredMps?.let { Text(text = raisedText(it, unit), style = style, color = colors.tertiary) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Canvas(modifier = Modifier.size(width = KEY_DP.dp, height = KEY_DP.dp / 2)) {
                    val y = size.height / 2f
                    drawLine(calmColor, Offset(0f, y), Offset(size.width, y), CALM_LINE_DP.dp.toPx(), StrokeCap.Round)
                }
                Text(text = stringResource(R.string.wind_without), style = style)
            }
            Text(text = stringResource(R.string.wind_credit), style = style, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * Shows the session's wind [state] with its speed in [unit], and the switch that turns it on and off
 * through [onChange] while [enabled]. Before the session's wind is looked up, turning it on asks for
 * the location permissions that the GPS receiver needs, and calls [onRefused] when the player grants
 * neither the precise nor the approximate one. While it is on, the player can raise its speed, which
 * goes to [onRaise] in m/s, with null for the measured one.
 */
@Composable
internal fun LocalWind(
    state: WindState,
    unit: SpeedUnit,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    onRefused: () -> Unit,
    onRaise: (Double?) -> Unit,
) {
    val context = LocalContext.current
    val small = MaterialTheme.typography.bodySmall
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) onChange(true) else onRefused()
    }
    val change: (Boolean) -> Unit = { on ->
        if (on && state.wind == null && !context.mayUseGps()) request.launch(LOCATION_PERMISSIONS) else onChange(on)
    }
    val checked = state.on || state.searching
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = stringResource(R.string.wind_title), style = MaterialTheme.typography.titleSmall)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
    val wind = state.inForce
    if (wind != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WindArrow(wind, MaterialTheme.colorScheme.onSurface)
            Column {
                Text(text = windText(wind, unit))
                wind.measuredMps?.let { Text(text = raisedText(it, unit), style = small, color = MaterialTheme.colorScheme.tertiary) }
                Text(text = stringResource(if (state.fromGps) R.string.wind_credit_gps else R.string.wind_credit_network), style = small)
            }
        }
        if (state.raises.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.raisedMps == null,
                    onClick = { onRaise(null) },
                    label = { Text(text = stringResource(R.string.wind_as_measured)) },
                    enabled = enabled,
                )
                for (speedMps in state.raises) {
                    FilterChip(
                        selected = state.raisedMps == speedMps,
                        onClick = { onRaise(speedMps) },
                        label = { Text(text = speedText(speedMps, unit)) },
                        enabled = enabled,
                    )
                }
            }
        }
        return
    }
    val reason = state.reason
    Text(
        text = stringResource(
            when {
                state.searching -> R.string.wind_searching
                reason != null -> reasonText(reason)
                state.wind != null -> R.string.wind_off
                else -> R.string.wind_offer
            },
        ),
        color = if (reason != null) MaterialTheme.colorScheme.error else Color.Unspecified,
        style = small,
    )
    if (reason == NoWind.REFUSED) {
        TextButton(onClick = context::openAppSettings) {
            Text(text = stringResource(R.string.edge_open_settings))
        }
    }
}

/** Returns the string resource that says why there is no wind. */
@StringRes
private fun reasonText(reason: NoWind) = when (reason) {
    NoWind.REFUSED -> R.string.wind_none_refused
    NoWind.LOCATION_OFF -> R.string.wind_none_location_off
    NoWind.NO_FIX -> R.string.wind_none_no_fix
    NoWind.NO_NETWORK -> R.string.wind_none_no_network
    NoWind.TIMEOUT -> R.string.wind_none_timeout
    NoWind.BAD_ANSWER -> R.string.wind_none_bad_answer
}

/** The location permissions, asked for together, of which the player can grant the approximate one alone from Android 12. */
private val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Width in dp of the line of a flight without its wind. */
internal const val CALM_LINE_DP = 1.5f

/** Size in dp of the wind's arrow. */
private const val ARROW_DP = 24

/** Width in dp of the key to the line of the flight without the wind. */
private const val KEY_DP = 16

/** Length of the arrow's head as a fraction of the arrow's size. */
private const val HEAD_FRACTION = 0.28f
