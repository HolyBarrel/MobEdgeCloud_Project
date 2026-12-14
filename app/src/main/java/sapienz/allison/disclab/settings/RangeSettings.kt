package sapienz.allison.disclab.settings

import sapienz.allison.disclab.network.PowerMode
import sapienz.allison.disclab.network.Route

/**
 * The player's settings of the range: the [powerMode] that each throw's request freezes, the
 * [speedUnit] of the shown speeds, whether the height-colored [trail] shows, whether [haptics]
 * vibrate, the [route] that each throw's request freezes, and whether [notifications] are posted.
 */
data class RangeSettings(
    val powerMode: PowerMode = PowerMode.ENHANCED,
    val speedUnit: SpeedUnit = SpeedUnit.MPS,
    val trail: Boolean = true,
    val haptics: Boolean = true,
    val route: Route = Route.AUTO,
    val notifications: Boolean = true,
)

/** A unit of the speeds on screen, [perMps] of it to 1 m/s; the requests and the answers stay in m/s. */
enum class SpeedUnit(val perMps: Double) {
    /** Meters per second. */
    MPS(1.0),

    /** Kilometers per hour. */
    KMH(3.6),
    ;

    /** Returns the speed [mps] in m/s in this unit. */
    fun of(mps: Double) = mps * perMps
}
