package sapienz.allison.disclab.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Tests [PreferencesSettingsStore] on a DataStore file in a temporary folder. */
class SettingsStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val file get() = File(temporaryFolder.root, "settings.preferences_pb")

    /** Returns a store on [file] whose DataStore runs in a scope with [job]. */
    private fun store(job: Job) = PreferencesSettingsStore(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file },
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

        assertEquals("", store(Job()).edgeAddress.first())
    }
}
