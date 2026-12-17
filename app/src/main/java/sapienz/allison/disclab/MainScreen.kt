package sapienz.allison.disclab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.calibration.AimReadout
import sapienz.allison.disclab.capture.CaptureMachine
import sapienz.allison.disclab.capture.CapturePhase
import sapienz.allison.disclab.capture.CaptureState
import sapienz.allison.disclab.capture.ThrowOutcome
import sapienz.allison.disclab.hole.GameChoice
import sapienz.allison.disclab.hole.HoleCard
import sapienz.allison.disclab.network.EdgeAddress
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.range.flownDistanceM
import sapienz.allison.disclab.saves.SaveState
import sapienz.allison.disclab.ui.theme.DiscLabTheme
import sapienz.allison.disclab.wind.LocalWind

/**
 * The place to play, rendered from [state]. At the top the player chooses the range or the hole and
 * calibrates, and below them lie the hole's card and the local wind; their taps go to [onPlayHole],
 * [onCalibrate], [onAimAgain], [onHolePowerChange], [onNewRound], [onPlayRound], [onWindChange],
 * [onWindRefused] and [onWindRaise]. Always in view at the bottom are the last throw, with the button
 * that calls [onPlay] or [onSendAgain], and the capture's state with the button that calls [onArm] or
 * [onDisarm].
 */
@Composable
fun MainScreen(
    state: MainUiState,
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
    onPlay: () -> Unit,
    onSendAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val phase = state.capture.phase
    // Nothing reacts to taps while a throw is recorded or finalized.
    val enabled = phase == CapturePhase.Idle || phase == CapturePhase.Ready
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                GameChoice(playing = state.hole.playing, enabled = enabled, onPlayHole = onPlayHole)
            }
            Calibration(state = state, enabled = enabled, onCalibrate = onCalibrate, onAimAgain = onAimAgain)
            HoleCard(
                state = state.hole,
                throws = state.roundThrows,
                enabled = enabled,
                onPowerChange = onHolePowerChange,
                onNewRound = onNewRound,
                onPlayRound = onPlayRound,
            )
            LocalWind(
                state = state.wind,
                unit = state.rangeSettings.speedUnit,
                enabled = enabled,
                onChange = onWindChange,
                onRefused = onWindRefused,
                onRaise = onWindRaise,
            )
        }
        HorizontalDivider()
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.send?.let { send ->
                LastThrow(
                    send = send,
                    save = (send as? SendState.Computed)?.let { state.saves.states[it.throwId] },
                    enabled = enabled,
                    onPlay = onPlay,
                    onSendAgain = onSendAgain,
                )
            }
            CaptureControl(phase = phase, destination = destinationText(state), onArm = onArm, onDisarm = onDisarm)
        }
    }
}

/**
 * Shows in short whether the calibration of [state] is set, the aim's age with the readout against it,
 * and the prompt for a new aim, beside the buttons that call [onAimAgain] and [onCalibrate], which
 * are enabled when [enabled].
 */
@Composable
private fun Calibration(state: MainUiState, enabled: Boolean, onCalibrate: () -> Unit, onAimAgain: () -> Unit) {
    val aim = state.aim
    val grip = state.grip
    val small = MaterialTheme.typography.bodySmall
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(
                    when {
                        aim != null && grip != null -> R.string.calibration_done
                        aim != null -> R.string.calibration_aim_only
                        else -> R.string.calibration_none
                    },
                ),
                style = MaterialTheme.typography.titleSmall,
            )
            val readout = state.readout
            if (readout != null) {
                Text(text = stringResource(R.string.aim_age, readout.ageS / 60, readout.ageS % 60), style = small)
                val heading = readout.headingDeg
                Text(
                    text = if (heading != null) {
                        stringResource(R.string.readout_heading, heading)
                    } else {
                        stringResource(R.string.readout_not_upright)
                    },
                    style = small,
                )
            } else if (aim == null) {
                Text(
                    text = stringResource(if (state.calibrationLost) R.string.calibration_lost else R.string.calibration_offer),
                    style = small,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (aim != null) {
                FilledTonalButton(onClick = onAimAgain, enabled = enabled) {
                    Text(text = stringResource(R.string.aim_again))
                }
                TextButton(onClick = onCalibrate, enabled = enabled) {
                    Text(text = stringResource(R.string.calibrate_again))
                }
            } else {
                FilledTonalButton(onClick = onCalibrate, enabled = enabled) {
                    Text(text = stringResource(R.string.calibrate))
                }
            }
        }
    }
    if (state.readout?.refreshDue == true) {
        val refreshS = AimReadout.REFRESH_NS / 1_000_000_000L
        Text(
            text = stringResource(R.string.aim_refresh_due, refreshS / 60, refreshS % 60),
            color = MaterialTheme.colorScheme.error,
            style = small,
        )
    }
}

/**
 * Shows the throw sent last, [send]: that it is being computed, its distance with the tier that
 * computed it and its [save] beside the button that calls [onPlay] while [enabled], or why it doesn't
 * count, with the button that calls [onSendAgain] where it can be sent again.
 */
@Composable
private fun LastThrow(send: SendState, save: SaveState?, enabled: Boolean, onPlay: () -> Unit, onSendAgain: () -> Unit) {
    val small = MaterialTheme.typography.bodySmall
    val error = MaterialTheme.colorScheme.error
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when (send) {
            is SendState.Sending -> Text(text = stringResource(R.string.throw_computing), modifier = Modifier.weight(1f))
            is SendState.Computed -> {
                val flight = send.result.flight
                val hitTimeS = send.hole?.hitTimeS
                val tier = send.result.tier
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.throw_flight, flownDistanceM(flight, hitTimeS), hitTimeS ?: flight.flightTimeS),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.throw_tier,
                            if (send.fellBack) stringResource(R.string.sheet_tier_fell_back, tier) else tier,
                        ),
                        style = small,
                    )
                    save?.let { Text(text = saveText(it), style = small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Button(onClick = onPlay, enabled = enabled) {
                    Text(text = stringResource(R.string.send_play))
                }
            }

            is SendState.Refused ->
                Text(text = stringResource(R.string.throw_not_counted, send.reason), style = small, color = error, modifier = Modifier.weight(1f))

            is SendState.Failed -> {
                Text(text = stringResource(R.string.throw_not_counted, send.message), style = small, color = error, modifier = Modifier.weight(1f))
                if (send.canSendAgain) {
                    OutlinedButton(onClick = onSendAgain, enabled = enabled) {
                        Text(text = stringResource(R.string.send_again))
                    }
                }
            }
        }
    }
}

/**
 * Shows the capture's [phase], or the [destination] of the throws while it is off, above the large
 * button that calls [onArm], or [onDisarm] while the capture is ready.
 */
@Composable
private fun CaptureControl(phase: CapturePhase, destination: String, onArm: () -> Unit, onDisarm: () -> Unit) {
    Text(
        text = when (phase) {
            CapturePhase.Idle -> destination
            CapturePhase.Ready -> stringResource(R.string.phase_ready, CaptureMachine.MAX_HOLD_MS / 1000)
            is CapturePhase.Recording -> stringResource(R.string.phase_recording)
            is CapturePhase.Finalizing -> stringResource(R.string.phase_finalizing)
        },
        modifier = Modifier.fillMaxWidth(),
        style = if (phase == CapturePhase.Idle) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
        textAlign = TextAlign.Center,
    )
    val large = Modifier.fillMaxWidth().height(CAPTURE_BUTTON_DP.dp)
    if (phase == CapturePhase.Idle) {
        Button(onClick = onArm, modifier = large) {
            Text(text = stringResource(R.string.arm_capture), style = MaterialTheme.typography.titleMedium)
        }
    } else {
        // Disarm is disabled while recording or finalizing.
        OutlinedButton(onClick = onDisarm, modifier = large, enabled = phase == CapturePhase.Ready) {
            Text(text = stringResource(R.string.disarm_capture), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Returns where the next throw of [state] goes by the route in force, or that it stays on the phone. */
@Composable
private fun destinationText(state: MainUiState): String {
    val address = EdgeAddress.parse(state.edgeAddress)?.toString()
    val confirmed = address != null && state.edge is EdgeStatus.Answering && state.edge.address == address
    val toEdge = when (state.rangeSettings.route) {
        Route.AUTO -> confirmed || (state.cloudHost == null && address != null)
        Route.EDGE -> address != null
        Route.CLOUD -> false
    }
    return when {
        toEdge -> stringResource(R.string.destination_edge, address.orEmpty())
        state.rangeSettings.route != Route.EDGE && state.cloudHost != null -> stringResource(R.string.destination_cloud)
        else -> stringResource(R.string.destination_none)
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
            onPlay = {},
            onSendAgain = {},
        )
    }
}

/** Height in dp of the button that arms or disarms the capture. */
private const val CAPTURE_BUTTON_DP = 56
