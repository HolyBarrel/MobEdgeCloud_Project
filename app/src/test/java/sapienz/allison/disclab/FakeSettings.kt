package sapienz.allison.disclab

import kotlinx.coroutines.flow.MutableStateFlow
import sapienz.allison.disclab.network.Route
import sapienz.allison.disclab.settings.RangeSettings
import sapienz.allison.disclab.settings.SettingsStore

/**
 * Mock [SettingsStore] that keeps the edge address in [address], [initialAddress] at first, and the
 * range's settings in [range], [initialRange] at first, which by default force the edge route. Each saved range setting is added to
 * [writes], and it reaches [range] only while [emitsWrites], as a store that hasn't emitted yet.
 */
class FakeSettings(
    initialAddress: String = "",
    initialRange: RangeSettings = RangeSettings(route = Route.EDGE),
    private val emitsWrites: Boolean = true,
) : SettingsStore {
    /** The saved edge address. */
    val address = MutableStateFlow(initialAddress)

    /** The saved settings of the range. */
    val range = MutableStateFlow(initialRange)

    /** The range's settings saved so far, in order. */
    val writes = mutableListOf<RangeSettings>()

    override val edgeAddress = address

    override val rangeSettings = range

    override suspend fun setEdgeAddress(address: String) {
        this.address.value = address
    }

    override suspend fun setRangeSettings(settings: RangeSettings) {
        writes += settings
        if (emitsWrites) range.value = settings
    }
}
