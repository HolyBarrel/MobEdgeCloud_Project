package sapienz.allison.disclab

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import sapienz.allison.disclab.calibration.AimReadout
import sapienz.allison.disclab.calibration.openAppSettings
import sapienz.allison.disclab.capture.CancelReason
import sapienz.allison.disclab.capture.CaptureMachine
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.MotionStream
import sapienz.allison.disclab.capture.RecordingSummary
import sapienz.allison.disclab.capture.SensorInfo
import sapienz.allison.disclab.capture.StreamSummary
import sapienz.allison.disclab.capture.ThrowOutcome
import sapienz.allison.disclab.evaluation.EvaluationRun
import sapienz.allison.disclab.evaluation.EvaluationState
import sapienz.allison.disclab.evaluation.RouteFigures
import sapienz.allison.disclab.evaluation.RunKind
import sapienz.allison.disclab.evaluation.ThrowLabel
import sapienz.allison.disclab.hole.Game
import sapienz.allison.disclab.network.EdgeAddress
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.saves.SaveState
import sapienz.allison.disclab.saves.SaveSummary
import sapienz.allison.disclab.network.ThrowApi
import sapienz.allison.disclab.notices.mayPostNotifications
import sapienz.allison.disclab.ui.theme.DiscLabTheme
import sapienz.allison.disclab.wind.LocalWind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs

/**
 * Renders [state] and forwards button taps to [onSettings], [onSavedThrows], [onCalibrate], [onAimAgain], [onArm], [onDisarm],
 * [onFindEdge], [onPlay], [onSendAgain], [onRetrySaves], [onExport], [onSendNewestExport], [onCompareLastThrow],
 * [onTimeReads] and [onEvaluationStop], the export switch to [onExportEnabledChange], a saved edge address to
 * [onEdgeAddressSave], and the measured comparison's label and after-idle switch to [onEvaluationLabelChange] and
 * [onEvaluationAfterIdleChange]. The local wind's switch goes to [onWindChange], and a refused location permission to
 * [onWindRefused], and the speed it is raised to to [onWindRaise]. The choice between the range and the hole goes to [onPlayHole], the hole's power to
 * [onHolePowerChange], its "New round" to [onNewRound] and its "Play round" to [onPlayRound].
 */
@Composable
fun MainScreen(
    state: MainUiState,
    onSettings: () -> Unit,
    onSavedThrows: () -> Unit,
    onPlayHole: (Boolean) -> Unit,
    onHolePowerChange: (PowerMode) -> Unit,
    onNewRound: () -> Unit,
    onPlayRound: () -> Unit,
    onCalibrate: () -> Unit,
    onAimAgain: () -> Unit,
    onWindChange: (Boolean) -> Unit,
    onWindRefused: () -> Unit,
    onWindRaise: (Double?) -> Unit,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    onEdgeAddressSave: (String) -> Unit,
    onFindEdge: () -> Unit,
    onPlay: () -> Unit,
    onSendAgain: () -> Unit,
    onRetrySaves: () -> Unit,
    onExportEnabledChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onSendNewestExport: () -> Unit,
    onEvaluationLabelChange: (ThrowLabel) -> Unit,
    onEvaluationAfterIdleChange: (Boolean) -> Unit,
    onCompareLastThrow: () -> Unit,
    onTimeReads: () -> Unit,
    onEvaluationStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val capture = state.capture
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(
            text = stringResource(R.string.tagline),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        // Opening the settings and the saved throws is disabled while recording or finalizing.
        val canLeave = capture.phase == CapturePhase.Idle || capture.phase == CapturePhase.Ready
        Row {
            TextButton(onClick = onSettings, enabled = canLeave) {
                Text(text = stringResource(R.string.settings_open))
            }
            // The saved throws are in the cloud, so they need a build with a cloud.
            if (state.cloudHost != null) {
                TextButton(onClick = onSavedThrows, enabled = canLeave) {
                    Text(text = stringResource(R.string.saved_open))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Game(
                state = state.hole,
                throws = state.roundThrows,
                send = state.send,
                enabled = canLeave,
                onPlayHole = onPlayHole,
                onPowerChange = onHolePowerChange,
                onNewRound = onNewRound,
                onPlay = onPlay,
                onPlayRound = onPlayRound,
            )
        }
        Spacer(Modifier.height(16.dp))
        // Calibrating is disabled while recording or finalizing.
        Calibration(
            state = state,
            enabled = capture.phase == CapturePhase.Idle || capture.phase == CapturePhase.Ready,
            onCalibrate = onCalibrate,
            onAimAgain = onAimAgain,
        )
        Spacer(Modifier.height(24.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            LocalWind(
                state = state.wind,
                unit = state.rangeSettings.speedUnit,
                enabled = canLeave,
                onChange = onWindChange,
                onRefused = onWindRefused,
                onRaise = onWindRaise,
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = when (capture.phase) {
                CapturePhase.Idle -> stringResource(R.string.phase_idle)
                CapturePhase.Ready ->
                    stringResource(R.string.phase_ready, CaptureMachine.MAX_HOLD_MS / 1000)
                is CapturePhase.Recording -> stringResource(R.string.phase_recording)
                is CapturePhase.Finalizing -> stringResource(R.string.phase_finalizing)
            },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        if (capture.phase == CapturePhase.Idle) {
            Button(onClick = onArm) {
                Text(text = stringResource(R.string.arm_capture))
            }
        } else {
            // Disarm is disabled while recording or finalizing.
            OutlinedButton(onClick = onDisarm, enabled = capture.phase == CapturePhase.Ready) {
                Text(text = stringResource(R.string.disarm_capture))
            }
        }
        Spacer(Modifier.height(32.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            Edge(
                address = state.edgeAddress,
                route = state.rangeSettings.route,
                edge = state.edge,
                cloudHost = state.cloudHost,
                signedInAs = state.signedInAs,
                search = state.search,
                send = state.send,
                onSave = onEdgeAddressSave,
                onFind = onFindEdge,
                // Playing is disabled while recording or finalizing.
                canPlay = capture.phase == CapturePhase.Idle || capture.phase == CapturePhase.Ready,
                onPlay = onPlay,
                onSendAgain = onSendAgain,
                saves = state.saves,
                onRetrySaves = onRetrySaves,
            )
            NotificationsNotice(enabled = state.rangeSettings.notifications)
        }
        Spacer(Modifier.height(32.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            LastThrow(capture.lastThrow)
            state.lastRecording?.let {
                Spacer(Modifier.height(16.dp))
                Recording(it)
            }
            Spacer(Modifier.height(16.dp))
            Sensors(state.deviceModel, state.sensors, state.eventsWhileStopped)
            Spacer(Modifier.height(16.dp))
            Export(
                enabled = state.exportEnabled,
                hasRecording = state.lastRecording != null,
                hasAddress = when (state.rangeSettings.route) {
                    Route.AUTO -> state.edgeAddress.isNotEmpty() || state.cloudHost != null
                    Route.EDGE -> state.edgeAddress.isNotEmpty()
                    Route.CLOUD -> state.cloudHost != null
                },
                status = state.exportStatus,
                onEnabledChange = onExportEnabledChange,
                onExport = onExport,
                onSendNewest = onSendNewestExport,
            )
            if (state.exportEnabled) {
                Spacer(Modifier.height(16.dp))
                Evaluation(
                    state = state.evaluation,
                    // A run needs both tiers and no throw being recorded or finalized.
                    canRun = canLeave && state.edgeAddress.isNotEmpty() && state.cloudHost != null,
                    hasSaved = state.saves.states.values.any { it is SaveState.Saved },
                    onLabelChange = onEvaluationLabelChange,
                    onAfterIdleChange = onEvaluationAfterIdleChange,
                    onCompare = onCompareLastThrow,
                    onTimeReads = onTimeReads,
                    onStop = onEvaluationStop,
                )
            }
        }
    }
}

/**
 * Shows the calibration's state, the aim and the grip, the readout against the aim and the
 * calibrate and aim-again buttons, which are enabled when [enabled].
 */
@Composable
private fun Calibration(state: MainUiState, enabled: Boolean, onCalibrate: () -> Unit, onAimAgain: () -> Unit) {
    val aim = state.aim
    val grip = state.grip
    val small = MaterialTheme.typography.bodySmall
    Text(
        text = stringResource(
            when {
                aim != null && grip != null -> R.string.calibration_done
                aim != null -> R.string.calibration_aim_only
                else -> R.string.calibration_none
            },
        ),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    if (state.calibrationLost) {
        Text(text = stringResource(R.string.calibration_lost), style = small, textAlign = TextAlign.Center)
    }
    if (aim != null) Text(text = stringResource(R.string.aim_set, aim.headingDeg, aim.elevationDeg), style = small)
    if (grip != null) Text(text = stringResource(R.string.grip_set, grip.screenTiltDeg), style = small)
    state.readout?.let { readout ->
        Text(text = stringResource(R.string.aim_age, readout.ageS / 60, readout.ageS % 60), style = small)
        val heading = readout.headingDeg
        Text(
            text = if (heading != null) {
                stringResource(R.string.readout_heading, heading)
            } else {
                stringResource(R.string.readout_not_upright)
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        if (readout.refreshDue) {
            val refreshS = AimReadout.REFRESH_NS / 1_000_000_000L
            Text(
                text = stringResource(R.string.aim_refresh_due, refreshS / 60, refreshS % 60),
                color = MaterialTheme.colorScheme.error,
                style = small,
                textAlign = TextAlign.Center,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onCalibrate, enabled = enabled) {
            Text(text = stringResource(if (aim == null && grip == null) R.string.calibrate else R.string.calibrate_again))
        }
        if (aim != null) {
            OutlinedButton(onClick = onAimAgain, enabled = enabled) {
                Text(text = stringResource(R.string.aim_again))
            }
        }
    }
}

/**
 * Shows the [route] with the cloud's host [cloudHost] and the sign-in [signedInAs], on the Auto
 * route the tier it uses by the edge PC's status [edge], the edge
 * address field, which saves a valid or blank address through [onSave], the find
 * button, which calls [onFind], with the [search]'s progress or result, and the progress or result
 * [send] of the throw sent last, with a button that calls [onPlay] for a computed throw, enabled
 * when [canPlay], and one that calls [onSendAgain] after a failed connection or a timeout. Asks for the local network permission when an address is saved or a search is started
 * without it, starts a search once it is granted, and offers to ask again or to open the app's
 * settings while it is missing.
 */
@Composable
private fun Edge(
    address: String,
    route: Route,
    edge: EdgeStatus,
    cloudHost: String?,
    signedInAs: String?,
    search: SearchState?,
    send: SendState?,
    onSave: (String) -> Unit,
    onFind: () -> Unit,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onSendAgain: () -> Unit,
    saves: SaveSummary,
    onRetrySaves: () -> Unit,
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
    Text(text = stringResource(R.string.edge_title), style = MaterialTheme.typography.titleSmall)
    Text(
        text = when (route) {
            Route.AUTO -> stringResource(R.string.connection_route, stringResource(R.string.route_auto))
            Route.EDGE -> stringResource(R.string.connection_route, stringResource(R.string.route_edge))
            Route.CLOUD -> stringResource(R.string.connection_route, stringResource(R.string.route_cloud))
        },
    )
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
    when (send) {
        null -> Text(
            text = when {
                route == Route.AUTO && checked is EdgeStatus.Answering -> stringResource(R.string.edge_ready, address)
                route == Route.AUTO && cloudHost != null -> stringResource(R.string.edge_ready, cloudHost)
                route == Route.CLOUD && cloudHost != null -> stringResource(R.string.edge_ready, cloudHost)
                route == Route.CLOUD -> stringResource(R.string.connection_no_cloud)
                address.isEmpty() -> stringResource(R.string.edge_none)
                else -> stringResource(R.string.edge_ready, address)
            },
            style = small,
        )

        is SendState.Sending -> Text(text = stringResource(R.string.send_sending, send.throwId.take(8), send.address))
        is SendState.Computed -> {
            Computed(send)
            saves.states[send.throwId]?.let { Text(text = saveText(it), style = small) }
            Button(onClick = onPlay, enabled = canPlay) {
                Text(text = stringResource(R.string.send_play))
            }
        }
        is SendState.Refused -> Text(
            text = stringResource(R.string.send_refused, send.throwId.take(8), send.kind, send.reason),
            color = MaterialTheme.colorScheme.error,
        )

        is SendState.Failed -> {
            val throwId = send.throwId
            Text(
                text = if (throwId != null) {
                    stringResource(R.string.send_failed, throwId.take(8), send.message)
                } else {
                    stringResource(R.string.send_failed_file, send.message)
                },
                color = MaterialTheme.colorScheme.error,
            )
            if (send.canSendAgain) {
                OutlinedButton(onClick = onSendAgain) {
                    Text(text = stringResource(R.string.send_again))
                }
            }
        }
    }
    if (saves.pending > 0) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text = pluralStringResource(R.plurals.saves_pending, saves.pending, saves.pending), modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onRetrySaves) {
                Text(text = stringResource(R.string.saves_retry))
            }
        }
    }
    if (saves.failed > 0) {
        Text(
            text = pluralStringResource(R.plurals.saves_failed, saves.failed, saves.failed),
            color = MaterialTheme.colorScheme.error,
            style = small,
        )
    }
}

/**
 * Says that the app's notifications are off while they are [enabled] in the settings but Android
 * doesn't let the app post them, with a button that asks for the permission where Android needs it
 * and one that opens the app's settings; a change made in the settings is picked up on resume.
 */
@Composable
private fun NotificationsNotice(enabled: Boolean) {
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

/** Returns the text of the save state [save] of a throw. */
@Composable
internal fun saveText(save: SaveState): String = when (save) {
    SaveState.Saving -> stringResource(R.string.save_saving)
    is SaveState.Saved -> stringResource(R.string.save_saved, save.roundTripMs)
    is SaveState.Pending -> stringResource(R.string.save_pending, save.reason ?: stringResource(R.string.save_waiting))
    is SaveState.Failed -> stringResource(R.string.save_failed, save.reason)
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

/** Shows the flight, the release and the timings of the computed throw [send]. */
@Composable
private fun Computed(send: SendState.Computed) {
    val result = send.result
    val release = result.release
    val flight = result.flight
    val timings = send.timings
    val small = MaterialTheme.typography.bodySmall
    Text(text = stringResource(R.string.send_computed, send.throwId.take(8), result.tier))
    if (send.fellBack) Text(text = stringResource(R.string.send_fell_back), style = small)
    Text(
        text = stringResource(R.string.send_flight, flight.distanceM, flight.flightTimeS, flight.maxHeightM),
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        text = stringResource(R.string.send_speeds, release.virtualSpeedMps, release.peakSpeedMps, release.alpha),
        style = small,
    )
    if (release.clippedSamples > 0) {
        Text(
            text = stringResource(R.string.send_clipped, release.clippedSamples, release.peakTurnRadS),
            style = small,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
    when (release.stillWindow) {
        ThrowApi.STILL_IN_PRE_ROLL -> Text(text = stringResource(R.string.send_still_pre_roll), style = small)
        ThrowApi.CALMEST -> Text(
            text = stringResource(R.string.send_never_still),
            style = small,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
    Text(
        text = stringResource(
            R.string.send_angles,
            release.directionVsAimDeg,
            release.bankVsGripDeg,
            release.launchAngleDeg,
        ),
        style = small,
    )
    Text(
        text = stringResource(
            R.string.send_disc,
            release.discLaunchAngleDeg,
            release.discBankDeg,
            abs(release.spinRadS),
            stringResource(if (release.spinRadS < 0.0) R.string.spin_clockwise else R.string.spin_counterclockwise),
        ),
        style = small,
    )
    val releaseToResultMs = timings.releaseToResultMs
    Text(
        text = if (releaseToResultMs != null) {
            stringResource(R.string.send_round_trip_from_release, timings.roundTripMs, releaseToResultMs)
        } else {
            stringResource(R.string.send_round_trip, timings.roundTripMs)
        },
        style = small,
    )
    Text(
        text = stringResource(
            R.string.send_server_times,
            result.timings.motionMs,
            result.timings.flightMs,
            result.timings.totalMs,
        ),
        style = small,
    )
    Text(text = stringResource(R.string.send_sizes, timings.requestBytes, timings.responseBytes), style = small)
}

/**
 * Shows the developer export switch and, while [enabled], the export button, [status] and the
 * button that calls [onSendNewest]; the export button is enabled when [hasRecording] is true and no
 * export is running, and the send button when [hasAddress] is true.
 */
@Composable
private fun Export(
    enabled: Boolean,
    hasRecording: Boolean,
    hasAddress: Boolean,
    status: ExportStatus?,
    onEnabledChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onSendNewest: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onEnabledChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.developer_export),
            style = MaterialTheme.typography.titleSmall,
        )
        Switch(checked = enabled, onCheckedChange = null)
    }
    if (!enabled) return
    OutlinedButton(onClick = onExport, enabled = hasRecording && status != ExportStatus.Running) {
        Text(text = stringResource(R.string.export_last_recording))
    }
    OutlinedButton(onClick = onSendNewest, enabled = hasAddress) {
        Text(text = stringResource(R.string.send_newest_export))
    }
    val statusText = when (status) {
        null -> return
        ExportStatus.Running -> stringResource(R.string.export_running)
        is ExportStatus.Saved -> stringResource(R.string.export_saved, status.path)
        is ExportStatus.Failed -> stringResource(R.string.export_failed, status.message)
    }
    Text(text = statusText, style = MaterialTheme.typography.bodySmall)
}

/**
 * Shows the measured comparison's tool [state]: the label of the last throw, which calls
 * [onLabelChange], the after-idle switch, which calls [onAfterIdleChange], and the buttons that call
 * [onCompare], enabled with a computed throw, and [onTimeReads], enabled when [hasSaved] is
 * true, both when [canRun] is true and no run runs; while a run runs, the button that calls
 * [onStop]; then the run's progress and figures and the evaluation file's path or failure.
 */
@Composable
private fun Evaluation(
    state: EvaluationState,
    canRun: Boolean,
    hasSaved: Boolean,
    onLabelChange: (ThrowLabel) -> Unit,
    onAfterIdleChange: (Boolean) -> Unit,
    onCompare: () -> Unit,
    onTimeReads: () -> Unit,
    onStop: () -> Unit,
) {
    val small = MaterialTheme.typography.bodySmall
    val running = state.run?.running == true
    Text(text = stringResource(R.string.evaluation_title), style = MaterialTheme.typography.titleSmall)
    Text(text = stringResource(R.string.evaluation_note), style = small)
    Spacer(Modifier.height(8.dp))
    Text(text = stringResource(R.string.evaluation_label), style = small)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThrowLabel.entries.forEach { label ->
            FilterChip(
                selected = state.label == label,
                onClick = { onLabelChange(label) },
                label = { Text(text = stringResource(labelText(label))) },
                enabled = !running,
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = state.afterIdle, enabled = !running, role = Role.Checkbox, onValueChange = onAfterIdleChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = state.afterIdle, onCheckedChange = null, enabled = !running)
        Text(text = stringResource(R.string.evaluation_after_idle), style = MaterialTheme.typography.bodyMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onCompare, enabled = canRun && !running && state.comparable != null) {
            Text(text = stringResource(R.string.evaluation_compare))
        }
        OutlinedButton(onClick = onTimeReads, enabled = canRun && !running && hasSaved) {
            Text(text = stringResource(R.string.evaluation_reads))
        }
    }
    if (running) {
        OutlinedButton(onClick = onStop) {
            Text(text = stringResource(R.string.evaluation_stop))
        }
    }
    Text(
        text = state.comparable?.let { stringResource(R.string.evaluation_comparable, it.take(8)) }
            ?: stringResource(R.string.evaluation_no_throw),
        style = small,
    )
    state.run?.let { RunFigures(it) }
    val fileFailure = state.fileFailure
    val file = state.file
    when {
        fileFailure != null -> Text(
            text = stringResource(R.string.evaluation_file_failed, fileFailure),
            color = MaterialTheme.colorScheme.error,
            style = small,
        )

        file != null -> Text(text = stringResource(R.string.evaluation_file, file), style = small)
    }
}

/**
 * Shows [run]'s progress, whether it was stopped, each route's answered requests and median round
 * trip in its sample, and for a comparison whether its flights are the same as its first.
 */
@Composable
private fun RunFigures(run: EvaluationRun) {
    val small = MaterialTheme.typography.bodySmall
    val locale = LocalConfiguration.current.locales[0]
    val done = run.rows.size
    Text(
        text = when (run.kind) {
            RunKind.COMPARE -> stringResource(
                R.string.evaluation_compare_progress,
                run.number,
                stringResource(labelText(run.label ?: ThrowLabel.NEUTRAL)),
                run.throwId.orEmpty().take(8),
                done,
                run.planned,
            )

            RunKind.READS -> stringResource(R.string.evaluation_reads_progress, run.number, done, run.planned)
        },
        style = small,
    )
    if (!run.running && done < run.planned) Text(text = stringResource(R.string.evaluation_stopped), style = small)
    for ((route, name) in listOf(Route.EDGE to R.string.evaluation_edge, Route.CLOUD to R.string.evaluation_cloud)) {
        val figures = RouteFigures.of(run.rows, route)
        Text(
            text = stringResource(
                R.string.evaluation_route_figures,
                stringResource(name),
                figures.succeeded,
                figures.attempted,
                figures.medianMs?.let { String.format(locale, "%.1f", it) } ?: "–",
            ),
            style = small,
        )
    }
    if (run.kind == RunKind.COMPARE && run.rows.any { it.sameFlight != null }) {
        if (run.flightsDiffering == 0) {
            Text(text = stringResource(R.string.evaluation_flights_same), style = small)
        } else {
            Text(
                text = pluralStringResource(R.plurals.evaluation_flights_differ, run.flightsDiffering, run.flightsDiffering, run.largestGapM),
                color = MaterialTheme.colorScheme.error,
                style = small,
            )
        }
    }
}

/** Returns the string resource of [label]. */
@StringRes
private fun labelText(label: ThrowLabel) = when (label) {
    ThrowLabel.GENTLE -> R.string.evaluation_label_gentle
    ThrowLabel.NEUTRAL -> R.string.evaluation_label_neutral
    ThrowLabel.HARD -> R.string.evaluation_label_hard
}

/**
 * Shows the ID, format version, JSON size, hold time, clock offset and calibration of [summary],
 * the figures of each of its streams, and whether the press and the release lie inside every
 * stream.
 */
@Composable
private fun Recording(summary: RecordingSummary) {
    val small = MaterialTheme.typography.bodySmall
    Text(
        text = stringResource(
            R.string.recording_id,
            summary.recordingId.take(8),
            summary.formatVersion,
            summary.jsonBytes,
        ),
        style = small,
    )
    Text(text = stringResource(R.string.held_for, summary.heldMs), style = small)
    Text(text = stringResource(R.string.recording_clock_offset, summary.keyClockOffsetMs), style = small)
    Text(
        text = stringResource(
            when {
                summary.hasAim && summary.hasGrip -> R.string.recording_calibration_done
                summary.hasAim -> R.string.recording_calibration_aim
                else -> R.string.recording_calibration_none
            },
        ),
        style = small,
    )
    for (stream in summary.streams) {
        Spacer(Modifier.height(8.dp))
        Text(text = samplingLine(stream), style = small)
        Text(
            text = stringResource(
                R.string.stream_spans,
                stream.preRollMs,
                summary.preRollLimitMs,
                stream.beforePress,
                stream.tailMs,
                summary.tailLimitMs,
                stream.afterRelease,
            ),
            style = small,
        )
        Text(text = timingLine(stream), style = small)
        if (stream.dropped > 0) {
            Text(
                text = stringResource(
                    R.string.stream_dropped,
                    stringResource(stream.stream.label()),
                    stream.dropped,
                ),
                style = small,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = stringResource(
            R.string.recording_press_release_inside,
            stringResource(if (summary.pressAndReleaseInsideEveryStream) R.string.yes else R.string.no),
        ),
        style = small,
    )
}

/** Returns the name, sample count, measured rate and requested rate of [stream] as one line. */
@Composable
private fun samplingLine(stream: StreamSummary): String = listOfNotNull(
    stringResource(R.string.stream_samples, stringResource(stream.stream.label()), stream.samples),
    stream.rateHz?.let { stringResource(R.string.stream_rate, it) },
    stream.requestedRateHz?.let { stringResource(R.string.stream_requested_rate, it) },
).joinToString(", ")

/** Returns the sample gaps, delivery lag and timestamp order of [stream] as one line. */
@Composable
private fun timingLine(stream: StreamSummary): String {
    val maxGapMs = stream.maxGapMs
    val meanGapMs = stream.meanGapMs
    val meanLagMs = stream.meanLagMs
    val maxLagMs = stream.maxLagMs
    return listOfNotNull(
        if (maxGapMs != null && meanGapMs != null) {
            stringResource(R.string.stream_gaps, maxGapMs, meanGapMs)
        } else {
            null
        },
        if (meanLagMs != null && maxLagMs != null) {
            stringResource(R.string.stream_lag, meanLagMs, maxLagMs)
        } else {
            null
        },
        stringResource(
            R.string.stream_increasing,
            stringResource(if (stream.increasing) R.string.yes else R.string.no),
        ),
    ).joinToString(", ")
}

/** Shows [deviceModel], each sensor's name and vendor or "missing", and [eventsWhileStopped]. */
@Composable
private fun Sensors(deviceModel: String, sensors: List<SensorInfo>, eventsWhileStopped: Int) {
    Text(
        text = stringResource(R.string.sensors_on, deviceModel),
        style = MaterialTheme.typography.titleSmall,
    )
    for (sensor in sensors) {
        val label = stringResource(sensor.stream.label())
        val details = sensor.details
        Text(
            text = if (details != null) {
                stringResource(R.string.sensor_available, label, details.name, details.vendor)
            } else {
                stringResource(R.string.sensor_missing, label)
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Text(
        text = stringResource(R.string.events_while_stopped, eventsWhileStopped),
        style = MaterialTheme.typography.bodySmall,
    )
}

@StringRes
private fun MotionStream.label(): Int = when (this) {
    MotionStream.ACCELEROMETER -> R.string.stream_accelerometer
    MotionStream.GYROSCOPE -> R.string.stream_gyroscope
    MotionStream.GAME_ROTATION_VECTOR -> R.string.stream_game_rotation_vector
}

/** Shows the press and release times of [outcome], or its cancel reason. */
@Composable
private fun LastThrow(outcome: ThrowOutcome?) {
    when (outcome) {
        null -> Text(text = stringResource(R.string.no_throws_yet))

        is ThrowOutcome.Captured -> {
            Text(text = stringResource(R.string.last_throw_captured))
            Text(
                text = stringResource(
                    R.string.press_and_release,
                    outcome.pressTimeMs,
                    outcome.releaseTimeMs,
                ),
            )
        }

        is ThrowOutcome.Cancelled -> {
            Text(
                text = stringResource(
                    R.string.last_throw_cancelled,
                    stringResource(outcome.reason.label()),
                ),
            )
            Text(text = stringResource(R.string.press_only, outcome.pressTimeMs))
        }
    }
    if (outcome != null) {
        Text(
            text = stringResource(R.string.time_base),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@StringRes
private fun CancelReason.label(): Int = when (this) {
    CancelReason.KEY_CANCELED -> R.string.cancel_key_canceled
    CancelReason.APP_PAUSED -> R.string.cancel_app_paused
    CancelReason.FOCUS_LOST -> R.string.cancel_focus_lost
    CancelReason.HELD_TOO_LONG -> R.string.cancel_held_too_long
}

@Preview(showBackground = true)
@Composable
private fun MainScreenPreview() {
    DiscLabTheme {
        MainScreen(
            state = MainUiState(
                capture = CaptureState(
                    phase = CapturePhase.Ready,
                    lastThrow = ThrowOutcome.Captured(pressTimeMs = 812_400, releaseTimeMs = 813_040),
                ),
            ),
            onSettings = {},
            onSavedThrows = {},
            onPlayHole = {},
            onHolePowerChange = {},
            onNewRound = {},
            onPlayRound = {},
            onCalibrate = {},
            onAimAgain = {},
            onWindChange = {},
            onWindRefused = {},
            onWindRaise = {},
            onArm = {},
            onDisarm = {},
            onEdgeAddressSave = {},
            onFindEdge = {},
            onPlay = {},
            onSendAgain = {},
            onRetrySaves = {},
            onExportEnabledChange = {},
            onExport = {},
            onSendNewestExport = {},
            onEvaluationLabelChange = {},
            onEvaluationAfterIdleChange = {},
            onCompareLastThrow = {},
            onTimeReads = {},
            onEvaluationStop = {},
        )
    }
}
