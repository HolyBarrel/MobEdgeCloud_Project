package sapienz.allison.disclab

import kotlinx.coroutines.flow.MutableStateFlow
import sapienz.allison.disclab.settings.RangeSettings
import sapienz.allison.disclab.settings.SettingsStore

/**
 * Mock [SettingsStore] that keeps the edge address in [address], [initialAddress] at first, and the
 * range's settings in [range], [initialRange] at first.
 */
class FakeSettings(initialAddress: String = "", initialRange: RangeSettings = RangeSettings()) : SettingsStore {
    /** The saved edge address. */
    val address = MutableStateFlow(initialAddress)

    /** The saved settings of the range. */
    val range = MutableStateFlow(initialRange)

    override val edgeAddress = address

    override val rangeSettings = range

    override suspend fun setEdgeAddress(address: String) {
        this.address.value = address
    }

    override suspend fun setRangeSettings(settings: RangeSettings) {
        range.value = settings
    }
}
