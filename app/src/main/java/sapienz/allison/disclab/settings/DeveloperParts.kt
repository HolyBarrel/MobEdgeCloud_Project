package sapienz.allison.disclab.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.ExportStatus
import sapienz.allison.disclab.MainUiState
import sapienz.allison.disclab.R
import sapienz.allison.disclab.evaluation.EvaluationRun
import sapienz.allison.disclab.evaluation.EvaluationState
import sapienz.allison.disclab.evaluation.RouteFigures
import sapienz.allison.disclab.evaluation.RunKind
import sapienz.allison.disclab.evaluation.ThrowLabel
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.saves.SaveState

/**
 * Shows the developer export of [state], and while it is switched on the measured comparison, whose
 * runs need both tiers, and the button that calls [onReadingsOpen] for the sensor readings. The other
 * buttons and switches pass on their taps and changes.
 */
@Composable
internal fun DeveloperTools(
    state: MainUiState,
    onReadingsOpen: () -> Unit,
    onExportEnabledChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onSendNewestExport: () -> Unit,
    onEvaluationLabelChange: (ThrowLabel) -> Unit,
    onEvaluationAfterIdleChange: (Boolean) -> Unit,
    onCompareLastThrow: () -> Unit,
    onTimeReads: () -> Unit,
    onEvaluationStop: () -> Unit,
) {
    OutlinedButton(onClick = onReadingsOpen) {
        Text(text = stringResource(R.string.readings_title))
    }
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
    if (!state.exportEnabled) return
    Evaluation(
        state = state.evaluation,
        canRun = state.edgeAddress.isNotEmpty() && state.cloudHost != null,
        hasSaved = state.saves.states.values.any { it is SaveState.Saved },
        onLabelChange = onEvaluationLabelChange,
        onAfterIdleChange = onEvaluationAfterIdleChange,
        onCompare = onCompareLastThrow,
        onTimeReads = onTimeReads,
        onStop = onEvaluationStop,
    )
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
