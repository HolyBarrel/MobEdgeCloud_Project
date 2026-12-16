package sapienz.allison.disclab.wind

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The app session's wind: the [wind] found, null before, whether throws fly in it ([on]), whether it
 * is being looked up ([searching]), why the last lookup found none ([reason]), the speed in m/s
 * that the player raised it to ([raisedMps]), null for the measured one, and whether the GPS
 * receiver found the wind's place ([fromGps]).
 */
data class WindState(
    val on: Boolean = false,
    val wind: Wind? = null,
    val searching: Boolean = false,
    val reason: NoWind? = null,
    val raisedMps: Double? = null,
    val fromGps: Boolean = false,
) {
    /** The wind that a throw sent now flies in; null for calm air. */
    val inForce: Wind? get() = wind.takeIf { on }?.let { found -> raisedMps?.let(found::raisedTo) ?: found }

    /** The speeds in m/s that the wind found can be raised to. */
    val raises: List<Double> get() = wind?.let { found -> Wind.RAISED_MPS.filter { it > found.speedMps } }.orEmpty()
}

/**
 * Keeps the app session's wind. The first time it is turned on, it looks the wind up from [source]
 * in [scope]; the wind found stays the same for the whole session, however often it is turned off
 * and on. A lookup that finds none leaves the air calm, and turning it on again looks it up again.
 */
class WindSession(private val source: WindSource, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(WindState())

    /** The session's wind. */
    val state: StateFlow<WindState> = _state.asStateFlow()

    /** The running lookup; null before the first. */
    private var lookup: Job? = null

    /** Turns the wind on, looking it up first when the session has none yet; does nothing while it is on or looked up. */
    fun turnOn() {
        val before = _state.value
        if (before.on || before.searching) return
        if (before.wind != null) {
            _state.value = before.copy(on = true, reason = null)
            return
        }
        _state.value = WindState(searching = true)
        lookup = scope.launch {
            _state.value = when (val result = source.current()) {
                is WindResult.Found -> WindState(on = true, wind = result.wind, fromGps = result.fromGps)
                is WindResult.None -> WindState(reason = result.reason)
            }
        }
    }

    /** Raises the wind to [speedMps] m/s for the throws from now on, or puts it back to the measured speed for null. */
    fun raiseTo(speedMps: Double?) = _state.update { it.copy(raisedMps = speedMps) }

    /** Turns the wind off for [reason], null when the player chose it, and drops a running lookup. */
    fun turnOff(reason: NoWind? = null) {
        lookup?.cancel()
        _state.update { it.copy(on = false, searching = false, reason = reason) }
    }
}
