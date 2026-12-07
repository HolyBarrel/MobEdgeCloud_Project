package sapienz.allison.disclab.range

import sapienz.allison.disclab.network.PowerMode

/**
 * One power mode's statistics of a session on the range: the number of computed throws
 * [attempts], and the [lastM] and the [bestM] distance in m, null before the first throw.
 */
data class ModeStats(val attempts: Int = 0, val lastM: Double? = null, val bestM: Double? = null)

/** A session's statistics on the range, kept per power mode, that count each throw ID once. */
class RangeStats private constructor(
    private val byMode: Map<PowerMode, ModeStats>,
    private val counted: Set<String>,
) {
    /** Statistics without any throw. */
    constructor() : this(emptyMap(), emptySet())

    /** Returns the statistics of [mode]. */
    fun of(mode: PowerMode): ModeStats = byMode[mode] ?: ModeStats()

    /** Returns these statistics with the throw [throwId] of [mode] that flew [distanceM] m; returns them unchanged when [throwId] counts already. */
    fun with(throwId: String, mode: PowerMode, distanceM: Double): RangeStats {
        if (throwId in counted) return this
        val stats = of(mode)
        val best = maxOf(stats.bestM ?: distanceM, distanceM)
        return RangeStats(byMode + (mode to ModeStats(stats.attempts + 1, distanceM, best)), counted + throwId)
    }
}
