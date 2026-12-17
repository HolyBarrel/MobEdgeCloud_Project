package sapienz.allison.disclab.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import sapienz.allison.disclab.EdgeStatus
import sapienz.allison.disclab.R
import sapienz.allison.disclab.SearchState
import sapienz.allison.disclab.calibration.openAppSettings
import sapienz.allison.disclab.network.EdgeAddress
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.notices.mayPostNotifications

/**
 * Shows how throws reach their tier: on the Auto [route] the tier it uses by the edge PC's status
 * [edge], the cloud's host [cloudHost] with the sign-in [signedInAs], the edge PC's [address], which a
 * valid or blank new one replaces through [onSave], and the button that calls [onFind], with the
 * [search]'s progress or result. Asks for the local network permission when an address is saved or
 * a search is started without it, starts a search once it is granted, and offers to ask again or to
 * open the app's settings while it is missing.
 */
@Composable
internal fun Connection(
    address: String,
    route: Route,
    edge: EdgeStatus,
    cloudHost: String?,
    signedInAs: String?,
    search: SearchState?,
    onSave: (String) -> Unit,
    onFind: () -> Unit,
) {
    // Restarts from the saved address whenever it changes.
    var draft by rememberSaveable(address) { mutableStateOf(address) }
    val parsed = if (draft.isBlank()) "" else EdgeAddress.parse(draft)?.toString()
    val context = LocalContext.current
    var localNetwork by remember { mutableStateOf(context.hasLocalNetworkAccess()) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        localNetwork = granted
        if (granted) onFind()
    }
    // Picks up a permission granted in the system settings.
    LifecycleResumeEffect(Unit) {
        localNetwork = context.hasLocalNetworkAccess()
        onPauseOrDispose { }
    }
    val focusManager = LocalFocusManager.current
    val save = {
        focusManager.clearFocus()
        onSave(draft)
        if (!parsed.isNullOrEmpty() && !localNetwork) request.launch(LOCAL_NETWORK_PERMISSION)
    }
    val find = { if (localNetwork) onFind() else request.launch(LOCAL_NETWORK_PERMISSION) }
    // The edge PC's status counts only for the address it was checked at.
    val checked = edge.takeIf { it.address == EdgeAddress.parse(address)?.toString() }
    if (route == Route.AUTO) {
        Text(
            text = when {
                checked is EdgeStatus.Answering -> stringResource(R.string.connection_auto_edge, clockTime(checked.atMs))
                cloudHost == null -> stringResource(R.string.connection_auto_edge_only)
                checked is EdgeStatus.NotAnswering -> stringResource(R.string.connection_auto_lost, clockTime(checked.sinceMs))
                else -> stringResource(R.string.connection_auto_unchecked)
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Text(
        text = when {
            cloudHost == null -> stringResource(R.string.connection_no_cloud)
            signedInAs == null -> stringResource(R.string.connection_cloud, cloudHost)
            else -> stringResource(R.string.connection_cloud_signed_in, cloudHost, signedInAs.take(8))
        },
        style = MaterialTheme.typography.bodySmall,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.weight(1f),
            label = { Text(text = stringResource(R.string.edge_address_label)) },
            placeholder = { Text(text = stringResource(R.string.edge_address_example)) },
            isError = parsed == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (parsed != null) save() }),
            singleLine = true,
        )
        Button(onClick = save, enabled = parsed != null && parsed != address) {
            Text(text = stringResource(R.string.edge_save))
        }
    }
    val small = MaterialTheme.typography.bodySmall
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = find, enabled = search != SearchState.Searching) {
            Text(text = stringResource(R.string.edge_find))
        }
        if (search != null) {
            Text(
                text = when (search) {
                    SearchState.Searching -> stringResource(R.string.search_searching)
                    is SearchState.Found -> stringResource(R.string.search_found, search.address)
                    SearchState.NotFound -> stringResource(R.string.search_not_found)
                    is SearchState.Failed -> stringResource(R.string.search_failed, search.message)
                },
                style = small,
                modifier = Modifier.weight(1f),
            )
        }
    }
    if (!localNetwork) {
        Text(text = stringResource(R.string.edge_local_network_denied), color = MaterialTheme.colorScheme.error)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { request.launch(LOCAL_NETWORK_PERMISSION) }) {
                Text(text = stringResource(R.string.edge_allow_local_network))
            }
            TextButton(onClick = context::openAppSettings) {
                Text(text = stringResource(R.string.edge_open_settings))
            }
        }
    }
}

/** Returns the time [ms] in ms since the Unix epoch as hours and minutes in the phone's zone and locale. */
@Composable
private fun clockTime(ms: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(ms, locale) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }
}

/** Returns true when the app may reach the local network: below API 37, or with the local network permission. */
private fun Context.hasLocalNetworkAccess() = Build.VERSION.SDK_INT < LOCAL_NETWORK_PERMISSION_SDK ||
    ContextCompat.checkSelfPermission(this, LOCAL_NETWORK_PERMISSION) ==
    PackageManager.PERMISSION_GRANTED

/** The first API level whose apps need the local network permission to reach the local network. */
private const val LOCAL_NETWORK_PERMISSION_SDK = 37

/** Name of the local network permission. */
private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/**
 * Says that the app's notifications are off while they are [enabled] in the settings but Android
 * doesn't let the app post them, with a button that asks for the permission where Android needs it
 * and one that opens the app's settings; a change made in the settings is picked up on resume.
 */
@Composable
internal fun NotificationsNotice(enabled: Boolean) {
    val context = LocalContext.current
    val allowedNow = { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    var allowed by remember { mutableStateOf(allowedNow()) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = allowedNow() }
    // Picks up notifications allowed in the system settings.
    LifecycleResumeEffect(Unit) {
        allowed = allowedNow()
        onPauseOrDispose { }
    }
    if (!enabled || allowed) return
    Text(text = stringResource(R.string.notify_off), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!context.mayPostNotifications()) {
            OutlinedButton(onClick = { request.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text(text = stringResource(R.string.notify_allow))
            }
        }
        TextButton(onClick = context::openAppSettings) {
            Text(text = stringResource(R.string.edge_open_settings))
        }
    }
}
