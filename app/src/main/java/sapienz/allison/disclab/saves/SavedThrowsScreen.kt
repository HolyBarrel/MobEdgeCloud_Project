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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sapienz.allison.disclab.R
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.ResultsApi
import sapienz.allison.disclab.network.SavedSummary
import sapienz.allison.disclab.range.powerModeName
import java.time.ZoneId

/**
 * Full-screen list of the player's saved throws in [state], the newest first. A tap on a throw calls
 * [onOpen] with its ID, "Load again" calls [onLoadAgain], and Back calls [onBack].
 */
@Composable
fun SavedThrowsScreen(
    state: SavedThrowsState,
    onOpen: (String) -> Unit,
    onLoadAgain: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    // Gives the screen's text the theme's color on its surface, light or dark.
    Surface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) {
                    Text(text = stringResource(R.string.playback_back))
                }
                Text(text = stringResource(R.string.saved_title), style = MaterialTheme.typography.titleMedium)
            }
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(throws, key = { it.throwId }) { saved ->
                    SavedRow(saved, reading = state.reading == saved.throwId, onOpen = onOpen)
                    HorizontalDivider()
                }
            }
        }
    }
}

/** The "Load again" button, which calls [onClick]. */
@Composable
private fun LoadAgain(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Text(text = stringResource(R.string.saved_load_again))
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
