package sapienz.allison.disclab.hole

import sapienz.allison.disclab.network.FlightResult
import sapienz.allison.disclab.network.GroundPoint
import sapienz.allison.disclab.network.PowerMode

/**
 * What an accepted throw did in the round [roundId] on [hole]. It is the round's throw [number],
 * from 1, played from [lieBeforeM]. The disc hit the basket [hitTimeS] s after its release, or
 * missed it (null). A landing out of bounds costs a [penalty] stroke, and one near the basket a
 * [tapIn] stroke. [lieAfterM] is the next lie, which is the basket once the throw [completed] the
 * hole. [strokes] are the round's after the throw.
 */
data class HoleThrow(
    val roundId: String,
    val hole: Hole,
    val number: Int,
    val lieBeforeM: GroundPoint,
    val lieAfterM: GroundPoint,
    val penalty: Boolean,
    val tapIn: Boolean,
    val hitTimeS: Double?,
    val completed: Boolean,
    val strokes: Int,
) {
    /** The strokes above (positive) or below par. */
    val toPar: Int get() = strokes - hole.par
}

/** A round on [hole] with the ID [id]: its accepted [throws] by throw ID, in the order they were accepted. */
data class Round(val id: String, val hole: Hole, val throws: Map<String, HoleThrow> = emptyMap()) {
    /** The last accepted throw; null before the first. */
    val last: HoleThrow? get() = throws.values.lastOrNull()

    /** The lie that the next throw is played from: the tee at first. */
    val lieM: GroundPoint get() = last?.lieAfterM ?: hole.teeM

    /** The strokes so far, with the penalties and the tap-in. */
    val strokes: Int get() = last?.strokes ?: 0

    /** Whether the hole is complete. */
    val completed: Boolean get() = last?.completed == true

    /** The distance in m from the lie to the basket. */
    val remainingM: Double get() = hole.remainingM(lieM)

    /**
     * Returns this round with the throw [throwId], accepted as [flight] from the round's lie; returns
     * it unchanged when [throwId] counts already or the hole is complete. The throw adds a stroke.
     * One that hits the basket completes the hole. Otherwise its landing decides: out of bounds it
     * adds a penalty stroke and the lie stays, within [Hole.TAP_IN_M] of the basket it completes the
     * hole with a tap-in stroke, and anywhere else it is the next lie.
     */
    fun with(throwId: String, flight: FlightResult): Round {
        if (completed || throwId in throws) return this
        val hitTimeS = hole.hitTimeS(flight.samples)
        val landingM = flight.samples.last().let { GroundPoint(it.xM, it.yM) }
        val penalty = hitTimeS == null && landingM !in hole
        val tapIn = hitTimeS == null && !penalty && hole.remainingM(landingM) <= Hole.TAP_IN_M
        val completes = hitTimeS != null || tapIn
        val played = HoleThrow(
            roundId = id,
            hole = hole,
            number = throws.size + 1,
            lieBeforeM = lieM,
            lieAfterM = if (completes) hole.basketM else if (penalty) lieM else landingM,
            penalty = penalty,
            tapIn = tapIn,
            hitTimeS = hitTimeS,
            completed = completes,
            strokes = strokes + if (penalty || tapIn) 2 else 1,
        )
        return copy(throws = throws + (throwId to played))
    }
}

/**
 * The player's game on the hole: whether the next throws play it in place of the driving range
 * ([playing]), the [round], which stays while the range is chosen (null before the first), and the
 * power mode [chosenPower] that the player chose for the next throw (null for the suggested one).
 */
data class HoleState(
    val playing: Boolean = false,
    val round: Round? = null,
    val chosenPower: PowerMode? = null,
) {
    /** The power mode suggested for the next throw; null without a round. */
    val suggestedPower: PowerMode? get() = round?.let { Hole.suggestedPower(it.remainingM) }

    /** The power mode of the next throw; null without a round. */
    val power: PowerMode? get() = chosenPower.takeIf { round != null } ?: suggestedPower
}
