package sapienz.allison.disclab

import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource

/** A place of the app that the navigation bar leads to. */
enum class Place {
    /** The settings, with the connection, the developer tools and the sensor readings. */
    SETTINGS,

    /** The driving range and the hole. */
    PLAY,

    /** The list of the saved throws and rounds. */
    SAVED,
}

/**
 * The navigation bar with an icon for each [Place], [place] being the one on screen. A tap calls
 * [onChange] while [enabled]. The saved throws need a cloud ([savedAvailable]), and their icon shows
 * the number of saves that wait on the phone ([waiting]).
 */
@Composable
internal fun PlaceBar(
    place: Place,
    enabled: Boolean,
    savedAvailable: Boolean,
    waiting: Int,
    onChange: (Place) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(modifier = modifier) {
        for (target in Place.entries) {
            NavigationBarItem(
                selected = target == place,
                onClick = { onChange(target) },
                enabled = enabled && (target != Place.SAVED || savedAvailable),
                icon = {
                    BadgedBox(badge = { if (target == Place.SAVED && waiting > 0) Badge { Text(text = "$waiting") } }) {
                        Icon(
                            painter = painterResource(
                                when (target) {
                                    Place.SETTINGS -> R.drawable.ic_settings
                                    Place.PLAY -> R.drawable.ic_basket
                                    Place.SAVED -> R.drawable.ic_saved_throws
                                },
                            ),
                            // The label below names the place.
                            contentDescription = null,
                        )
                    }
                },
                label = {
                    Text(
                        text = stringResource(
                            when (target) {
                                Place.SETTINGS -> R.string.place_settings
                                Place.PLAY -> R.string.place_play
                                Place.SAVED -> R.string.place_saved
                            },
                        ),
                    )
                },
            )
        }
    }
}
