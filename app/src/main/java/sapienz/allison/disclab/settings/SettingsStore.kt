package sapienz.allison.disclab.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import java.io.IOException

/** The app's saved settings. */
interface SettingsStore {
    /** The edge PC's address as "host:port"; empty when none is set. */
    val edgeAddress: Flow<String>

    /** The range's settings, with the defaults of [RangeSettings] for those not saved. */
    val rangeSettings: Flow<RangeSettings>

    /** Saves [address] as the edge PC's address; an empty one clears it. */
    suspend fun setEdgeAddress(address: String)

    /** Saves [settings] as the range's settings. */
    suspend fun setRangeSettings(settings: RangeSettings)
}

/** [SettingsStore] in [dataStore]; a file that can't be read counts as empty. */
class PreferencesSettingsStore(private val dataStore: DataStore<Preferences>) : SettingsStore {
    private val preferences: Flow<Preferences> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    override val edgeAddress: Flow<String> = preferences.map { it[EDGE_ADDRESS].orEmpty() }

    override val rangeSettings: Flow<RangeSettings> = preferences.map {
        val defaults = RangeSettings()
        RangeSettings(
            powerMode = PowerMode.entries.firstOrNull { mode -> mode.name == it[POWER_MODE] } ?: defaults.powerMode,
            speedUnit = SpeedUnit.entries.firstOrNull { unit -> unit.name == it[SPEED_UNIT] } ?: defaults.speedUnit,
            trail = it[TRAIL] ?: defaults.trail,
            haptics = it[HAPTICS] ?: defaults.haptics,
            route = Route.entries.firstOrNull { route -> route.name == it[ROUTE] } ?: defaults.route,
            notifications = it[NOTIFICATIONS] ?: defaults.notifications,
        )
    }

    override suspend fun setEdgeAddress(address: String) {
        dataStore.edit { if (address.isEmpty()) it.remove(EDGE_ADDRESS) else it[EDGE_ADDRESS] = address }
    }

    override suspend fun setRangeSettings(settings: RangeSettings) {
        dataStore.edit {
            it[POWER_MODE] = settings.powerMode.name
            it[SPEED_UNIT] = settings.speedUnit.name
            it[TRAIL] = settings.trail
            it[HAPTICS] = settings.haptics
            it[ROUTE] = settings.route.name
            it[NOTIFICATIONS] = settings.notifications
        }
    }

    private companion object {
        /** Key of the edge PC's address. */
        val EDGE_ADDRESS = stringPreferencesKey("edgeAddress")

        /** Key of the power mode's name. */
        val POWER_MODE = stringPreferencesKey("powerMode")

        /** Key of the speed unit's name. */
        val SPEED_UNIT = stringPreferencesKey("speedUnit")

        /** Key of whether the trail shows. */
        val TRAIL = booleanPreferencesKey("trail")

        /** Key of whether the haptics vibrate. */
        val HAPTICS = booleanPreferencesKey("haptics")

        /** Key of the route's name. */
        val ROUTE = stringPreferencesKey("route")

        /** Key of whether notifications are posted. */
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
    }
}

/** Replaces a settings file that can't be parsed with empty settings. */
val settingsCorruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }

/** The app's settings file, `datastore/settings.preferences_pb` in the app's files directory. */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = settingsCorruptionHandler,
)
