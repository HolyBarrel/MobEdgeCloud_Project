package sapienz.allison.disclab.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** The app's saved settings. */
interface SettingsStore {
    /** The edge PC's address as "host:port"; empty when none is set. */
    val edgeAddress: Flow<String>

    /** Saves [address] as the edge PC's address; an empty one clears it. */
    suspend fun setEdgeAddress(address: String)
}

/** [SettingsStore] in [dataStore]; a file that can't be read counts as empty. */
class PreferencesSettingsStore(private val dataStore: DataStore<Preferences>) : SettingsStore {
    override val edgeAddress: Flow<String> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[EDGE_ADDRESS].orEmpty() }

    override suspend fun setEdgeAddress(address: String) {
        dataStore.edit { if (address.isEmpty()) it.remove(EDGE_ADDRESS) else it[EDGE_ADDRESS] = address }
    }

    private companion object {
        /** Key of the edge PC's address. */
        val EDGE_ADDRESS = stringPreferencesKey("edgeAddress")
    }
}

/** The app's settings file, `datastore/settings.preferences_pb` in the app's files directory. */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")
