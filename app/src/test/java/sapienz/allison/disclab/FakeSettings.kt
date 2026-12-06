package sapienz.allison.disclab

import kotlinx.coroutines.flow.MutableStateFlow
import sapienz.allison.disclab.settings.SettingsStore

/** Mock [SettingsStore] that keeps the edge address in [address], [initialAddress] at first. */
class FakeSettings(initialAddress: String = "") : SettingsStore {
    /** The saved edge address. */
    val address = MutableStateFlow(initialAddress)

    override val edgeAddress = address

    override suspend fun setEdgeAddress(address: String) {
        this.address.value = address
    }
}
