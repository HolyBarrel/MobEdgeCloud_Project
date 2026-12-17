package sapienz.allison.disclab.capture

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import sapienz.allison.disclab.MainUiState
import sapienz.allison.disclab.R
import sapienz.allison.disclab.SendState
import sapienz.allison.disclab.network.ThrowApi

/**
 * Full-screen technical figures of [state]: the calibration's poses, the last computed throw's speeds,
 * angles, timings and sizes, the press and the release, the recording and the sensors. Back and the
 * system back call [onBack].
 */
@Composable
fun ReadingsScreen(state: MainUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val small = MaterialTheme.typography.bodySmall
    // Gives the screen's text the theme's color on its surface, light or dark.
    Surface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) {
                    Text(text = stringResource(R.string.playback_back))
                }
                Text(text = stringResource(R.string.readings_title), style = MaterialTheme.typography.titleMedium)
            }
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                (state.send as? SendState.Computed)?.let { Column { Computed(it) } }
                Column {
                    LastThrow(state.capture.lastThrow)
                    state.aim?.let { Text(text = stringResource(R.string.aim_set, it.headingDeg, it.elevationDeg), style = small) }
                    state.grip?.let { Text(text = stringResource(R.string.grip_set, it.screenTiltDeg), style = small) }
                }
                state.lastRecording?.let { Column { Recording(it) } }
                Column { Sensors(state.deviceModel, state.sensors, state.eventsWhileStopped) }
            }
        }
    }
}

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
