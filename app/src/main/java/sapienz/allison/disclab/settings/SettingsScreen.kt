package sapienz.allison.disclab.settings

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.notices.mayPostNotifications

/**
 * The settings: the route with the [connection] below it, the power mode, the speed unit, the trail, the
 * haptics and the notifications of [settings], and the [developerTools]; the cloud route can be chosen
 * only when [cloudAvailable]. Each change passes the changed settings to [onChange]; switching the
 * notifications on asks for their permission where Android needs it. The system back calls [onBack].
 */
@Composable
fun SettingsScreen(
    settings: RangeSettings,
    cloudAvailable: Boolean,
    onChange: (RangeSettings) -> Unit,
    onBack: () -> Unit,
    connection: @Composable () -> Unit,
    developerTools: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    // Gives the screen's text the theme's color on its surface, light or dark.
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge)
                Heading(R.string.settings_route, R.string.settings_route_note)
                Choice(
                    selected = settings.route == Route.AUTO,
                    label = R.string.route_auto,
                    detail = if (cloudAvailable) R.string.settings_route_auto_detail else R.string.settings_route_auto_no_cloud,
                ) { onChange(settings.copy(route = Route.AUTO)) }
                Choice(
                    selected = settings.route == Route.EDGE,
                    label = R.string.route_edge,
                    detail = R.string.settings_route_edge_detail,
                ) { onChange(settings.copy(route = Route.EDGE)) }
                Choice(
                    selected = settings.route == Route.CLOUD,
                    label = R.string.route_cloud,
                    detail = if (cloudAvailable) R.string.settings_route_cloud_detail else R.string.settings_route_cloud_missing,
                    enabled = cloudAvailable,
                ) { onChange(settings.copy(route = Route.CLOUD)) }
                Heading(R.string.edge_title)
                connection()
                Heading(R.string.settings_power_mode, R.string.settings_power_note)
                Choice(
                    selected = settings.powerMode == PowerMode.ENHANCED,
                    label = R.string.power_mode_enhanced,
                    detail = R.string.settings_enhanced_detail,
                ) { onChange(settings.copy(powerMode = PowerMode.ENHANCED)) }
                Choice(
                    selected = settings.powerMode == PowerMode.REALISTIC,
                    label = R.string.power_mode_realistic,
                    detail = R.string.settings_realistic_detail,
                ) { onChange(settings.copy(powerMode = PowerMode.REALISTIC)) }
                Heading(R.string.settings_speed_unit)
                Choice(selected = settings.speedUnit == SpeedUnit.MPS, label = R.string.settings_mps) {
                    onChange(settings.copy(speedUnit = SpeedUnit.MPS))
                }
                Choice(selected = settings.speedUnit == SpeedUnit.KMH, label = R.string.settings_kmh) {
                    onChange(settings.copy(speedUnit = SpeedUnit.KMH))
                }
                Heading(R.string.settings_playback)
                Toggle(label = R.string.settings_trail, checked = settings.trail) { onChange(settings.copy(trail = it)) }
                Toggle(label = R.string.settings_haptics, checked = settings.haptics) { onChange(settings.copy(haptics = it)) }
                Heading(R.string.settings_notifications, R.string.settings_notifications_note)
                Toggle(label = R.string.settings_notifications_switch, checked = settings.notifications) { on ->
                    onChange(settings.copy(notifications = on))
                    if (on && !context.mayPostNotifications()) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                NotificationsNotice(enabled = settings.notifications)
                Heading(R.string.settings_developer, R.string.settings_developer_note)
                developerTools()
                Heading(R.string.app_name, R.string.tagline)
            }
        }
    }
}

/** Shows a group's [title], with the [note] below it when there is one. */
@Composable
private fun Heading(@StringRes title: Int, @StringRes note: Int? = null) {
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(text = stringResource(title), style = MaterialTheme.typography.titleSmall)
        if (note != null) {
            Text(
                text = stringResource(note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Shows one choice of a group, [selected] or not, with its [label] and an optional [detail]; a tap
 * calls [onSelect] while it is [enabled].
 */
@Composable
private fun Choice(
    selected: Boolean,
    @StringRes label: Int,
    @StringRes detail: Int? = null,
    enabled: Boolean = true,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, onClick = onSelect, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(text = stringResource(label))
            if (detail != null) {
                Text(
                    text = stringResource(detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Shows a switch with its [label], [checked] or not; a tap passes the new value to [onCheckedChange]. */
@Composable
private fun Toggle(@StringRes label: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stringResource(label), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
