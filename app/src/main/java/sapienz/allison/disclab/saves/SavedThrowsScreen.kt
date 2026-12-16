package sapienz.allison.disclab.saves

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.hole.scoreText
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.ResultsApi
import sapienz.allison.disclab.network.SavedSummary
import sapienz.allison.disclab.range.powerModeName
import java.time.ZoneId

/**
 * Full-screen list of the player's saved throws in [state], the newest first. A tap on a throw calls
 * [onOpen] with its ID. The throws of a round on a hole are one row, whose tap calls [onOpenRound]
 * with the round's ID, "Load more" below the entries shown calls [onShowMore], and "Load again" calls [onLoadAgain]. Above the list stand the [saves] that wait
 * on the phone, with the button that calls [onRetrySaves], and the refused ones. The system back calls
 * [onBack].
 */
@Composable
fun SavedThrowsScreen(
    state: SavedThrowsState,
    saves: SaveSummary,
    onRetrySaves: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenRound: (String) -> Unit,
    onShowMore: () -> Unit,
    onLoadAgain: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    // Gives the screen's text the theme's color on its surface, light or dark.
    Surface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = stringResource(R.string.saved_title), style = MaterialTheme.typography.titleLarge)
                WaitingSaves(saves, onRetrySaves)
                when (val list = state.list) {
                    SavedList.Loading -> Text(text = stringResource(R.string.saved_loading))
                    is SavedList.Failed -> {
                        Text(text = stringResource(R.string.saved_failed, list.failure.message))
                        if (list.failure.canLoadAgain) LoadAgain(onLoadAgain)
                    }

                    is SavedList.Loaded -> {
                        Text(
                            text = pluralStringResource(R.plurals.saved_loaded, list.throws.size, list.throws.size, list.roundTripMs),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LoadAgain(onLoadAgain)
                        if (list.throws.isEmpty()) Text(text = stringResource(R.string.saved_empty))
                    }
                }
                state.readFailure?.let { Text(text = stringResource(R.string.saved_read_failed, it.message)) }
            }
            val throws = (state.list as? SavedList.Loaded)?.throws.orEmpty()
            val entries = remember(throws) { savedEntries(throws) }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(entries.take(state.shown), key = { if (it is SavedEntry.Round) it.roundId else (it as SavedEntry.Single).saved.throwId }) { entry ->
                    when (entry) {
                        is SavedEntry.Single -> SavedRow(entry.saved, reading = state.reading == entry.saved.throwId, onOpen = onOpen)
                        is SavedEntry.Round -> RoundRow(entry, reading = state.reading == entry.roundId, onOpen = onOpenRound)
                    }
                    HorizontalDivider()
                }
                val hidden = entries.size - state.shown
                if (hidden > 0) {
                    item {
                        OutlinedButton(onClick = onShowMore, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                            Text(text = stringResource(R.string.saved_load_more, hidden))
                        }
                    }
                }
            }
        }
    }
}

/** Shows how many of [saves] wait on the phone, with the button that calls [onRetry], and how many were refused. */
@Composable
private fun WaitingSaves(saves: SaveSummary, onRetry: () -> Unit) {
    if (saves.pending > 0) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text = pluralStringResource(R.plurals.saves_pending, saves.pending, saves.pending), modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onRetry) {
                Text(text = stringResource(R.string.saves_retry))
            }
        }
    }
    if (saves.failed > 0) {
        Text(
            text = pluralStringResource(R.plurals.saves_failed, saves.failed, saves.failed),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** The "Load again" button, which calls [onClick]. */
@Composable
private fun LoadAgain(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Text(text = stringResource(R.string.saved_load_again))
    }
}

/**
 * One row of the list for the [round] on a hole, with its number of throws, the time of its last one
 * and its score, which calls [onOpen] with its ID on a tap and says when it is [reading].
 */
@Composable
private fun RoundRow(round: SavedEntry.Round, reading: Boolean, onOpen: (String) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val last = round.last
    val time = remember(last.createdAt, locale) { savedWhen(last.createdAt, ZoneId.systemDefault(), locale) }
    val count = round.throws.size
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(round.roundId) }
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            text = if (count == round.thrown) {
                pluralStringResource(R.plurals.saved_round, count, count)
            } else {
                stringResource(R.string.saved_round_part, "$count", "${round.thrown}")
            },
            style = MaterialTheme.typography.titleMedium,
        )
        last.hole?.let {
            Text(
                text = stringResource(R.string.saved_round_detail, time, scoreText(it.strokes, it.par, it.completed)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (reading) Text(text = stringResource(R.string.saved_reading_round), style = MaterialTheme.typography.bodySmall)
    }
}

/** One row of the list for [saved], which calls [onOpen] with its ID on a tap and says when it is [reading]. */
@Composable
private fun SavedRow(saved: SavedSummary, reading: Boolean, onOpen: (String) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val time = remember(saved.createdAt, locale) { savedWhen(saved.createdAt, ZoneId.systemDefault(), locale) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(saved.throwId) }
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            text = stringResource(R.string.saved_item, saved.distanceM, saved.flightTimeS),
            style = MaterialTheme.typography.titleMedium,
        )
        val onHole = saved.mode == ResultsApi.MODE_HOLE
        val power = PowerMode.entries.firstOrNull { it.name.lowercase() == saved.powerMode }
        Text(
            text = stringResource(
                if (onHole) R.string.saved_item_hole else R.string.saved_item_detail,
                time,
                power?.let { powerModeName(it, onHole) } ?: saved.powerMode,
                saved.tier,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (reading) Text(text = stringResource(R.string.saved_reading), style = MaterialTheme.typography.bodySmall)
    }
}
