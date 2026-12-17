package sapienz.allison.disclab.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route
import java.io.File

/** Tests [PreferencesSettingsStore] on a DataStore file in a temporary folder. */
class SettingsStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val file get() = File(temporaryFolder.root, "settings.preferences_pb")

    /** Returns a store on [file] whose DataStore runs in a scope with [job]. */
    private fun store(job: Job) = PreferencesSettingsStore(
        PreferenceDataStoreFactory.create(
            corruptionHandler = settingsCorruptionHandler,
            scope = CoroutineScope(Dispatchers.IO + job),
        ) { file },
    )

    @Test
    fun theAddressIsReadBackFromTheFile() = runTest {
        val writer = Job()
        store(writer).setEdgeAddress("10.0.2.2:8000")
        writer.cancelAndJoin()

        assertEquals("10.0.2.2:8000", store(Job()).edgeAddress.first())
    }

    @Test
    fun withoutAnAddressItIsEmptyAndAnEmptyAddressClearsIt() = runTest {
        val store = store(Job())
        assertEquals("", store.edgeAddress.first())

        store.setEdgeAddress("10.0.2.2:8000")
        store.setEdgeAddress("")

        assertEquals("", store.edgeAddress.first())
    }

    @Test
    fun anUnreadableFileCountsAsEmpty() = runTest {
        file.writeBytes(byteArrayOf(-1, -1, -1, -1))

        val store = store(Job())
        assertEquals("", store.edgeAddress.first())
        assertEquals(RangeSettings(), store.rangeSettings.first())
    }

    @Test
    fun aDamagedFileIsReplacedSoSavingStillWorks() = runTest {
        file.writeBytes(byteArrayOf(-1, -1, -1, -1))
        val store = store(Job())

        store.setEdgeAddress("10.0.2.2:8000")
        store.setRangeSettings(RangeSettings(trail = false))

        assertEquals("10.0.2.2:8000", store.edgeAddress.first())
        assertEquals(RangeSettings(trail = false), store.rangeSettings.first())
    }

    @Test
    fun withoutSavedRangeSettingsTheyAreTheDefaultsWithTheAutoRoute() = runTest {
        val settings = store(Job()).rangeSettings.first()

        assertEquals(RangeSettings(PowerMode.ENHANCED, SpeedUnit.MPS, trail = true, haptics = true, route = Route.AUTO), settings)
    }

    @Test
    fun theNotificationsSwitchIsSavedUnderItsOwnKeyAndOnByDefault() = runTest {
        val first = Job()
        assertTrue(store(first).rangeSettings.first().notifications)
        first.cancelAndJoin()
        val writer = Job()
        store(writer).setRangeSettings(RangeSettings(notifications = false))
        writer.cancelAndJoin()

        val reader = Job()
        assertFalse(store(reader).rangeSettings.first().notifications)
        reader.cancelAndJoin()
    }

    @Test
    fun aSavedRouteStaysWhatWasChosen() = runTest {
        for (route in Route.entries) {
            val writer = Job()
            store(writer).setRangeSettings(RangeSettings(route = route))
            writer.cancelAndJoin()

            val reader = Job()
            assertEquals(route, store(reader).rangeSettings.first().route)
            reader.cancelAndJoin()
        }
    }

    @Test
    fun eachRangeSettingIsReadBackFromTheFileBesideTheAddress() = runTest {
        val changed = RangeSettings(PowerMode.REALISTIC, SpeedUnit.KMH, trail = false, haptics = true, route = Route.CLOUD)
        val writer = Job()
        val writing = store(writer)
        writing.setEdgeAddress("10.0.2.2:8000")
        writing.setRangeSettings(changed)
        writer.cancelAndJoin()

        val reader = store(Job())
        assertEquals(changed, reader.rangeSettings.first())
        assertEquals("10.0.2.2:8000", reader.edgeAddress.first())
    }

    @Test
    fun theTrailAndTheHapticsAreSavedUnderTheirOwnKeys() = runTest {
        val changed = RangeSettings(PowerMode.ENHANCED, SpeedUnit.MPS, trail = true, haptics = false)
        val writer = Job()
        store(writer).setRangeSettings(changed)
        writer.cancelAndJoin()

        assertEquals(changed, store(Job()).rangeSettings.first())
    }

    @Test
    fun anUnknownPowerModeUnitOrRouteInTheFileIsTheDefault() = runTest {
        val writer = Job()
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + writer)) { file }.edit {
            it[stringPreferencesKey("powerMode")] = "TURBO"
            it[stringPreferencesKey("speedUnit")] = "MPH"
            it[stringPreferencesKey("route")] = "SATELLITE"
            it[booleanPreferencesKey("trail")] = false
        }
        writer.cancelAndJoin()

        assertEquals(RangeSettings(trail = false), store(Job()).rangeSettings.first())
    }
}
