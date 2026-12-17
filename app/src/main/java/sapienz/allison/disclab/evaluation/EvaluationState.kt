package sapienz.allison.disclab.evaluation

/** The kind of a run of the measured comparison's tool. */
enum class RunKind {
    /** Replays of the last computed throw on both tiers. */
    COMPARE,

    /** Reads of the session's saved throws through both paths. */
    READS,
}

/**
 * A run of the measured comparison's tool: its [number] in the app session, its [kind], the
 * replayed throw [throwId] and its [label] (both null for reads), the number of [planned] requests,
 * the [rows] written so far, whether it is [running], and how many computed flights differ from the
 * run's first ([flightsDiffering]), with the largest distance in m between their landings
 * ([largestGapM]).
 */
data class EvaluationRun(
    val number: Int,
    val kind: RunKind,
    val throwId: String?,
    val label: ThrowLabel?,
    val planned: Int,
    val rows: List<EvaluationRow> = emptyList(),
    val running: Boolean = true,
    val flightsDiffering: Int = 0,
    val largestGapM: Double = 0.0,
)

/**
 * The measured comparison's tool: the [label] of the throw that the next comparison run replays,
 * whether that run's first request goes to the cloud after an idle period ([afterIdle]), the throw
 * ID [comparable] of the last computed throw (null before one), the [run] on screen, and the
 * evaluation file's [file] path or the [fileFailure] of its last write.
 */
data class EvaluationState(
    val label: ThrowLabel = ThrowLabel.NEUTRAL,
    val afterIdle: Boolean = false,
    val comparable: String? = null,
    val run: EvaluationRun? = null,
    val file: String? = null,
    val fileFailure: String? = null,
)
