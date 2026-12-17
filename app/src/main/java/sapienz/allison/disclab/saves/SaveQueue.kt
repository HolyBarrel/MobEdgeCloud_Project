package sapienz.allison.disclab.saves

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sapienz.allison.disclab.network.ResultsApi
import sapienz.allison.disclab.network.SignInRefused
import sapienz.allison.disclab.network.ThrowClient
import sapienz.allison.disclab.network.TokenSource
import java.io.IOException

/** Where a save of one throw stands. */
sealed interface SaveState {
    /** The save is being sent. */
    data object Saving : SaveState

    /** The cloud has the save; its last request's round trip took [roundTripMs]. */
    data class Saved(val roundTripMs: Double) : SaveState

    /** The save waits on the phone to be sent again, as [reason] says, or without a reason after a restart. */
    data class Pending(val reason: String?) : SaveState

    /** The save was refused for good, as [reason] says, and is never sent again. */
    data class Failed(val reason: String) : SaveState
}

/**
 * One PUT of a save: the save's [throwId], the server's base URL [baseUrl], the HTTP [status] of the
 * answer and its body's size [responseBytes] (both null without an answer), the [failure] that
 * ended a PUT without an answer, whether the server [stored] the save, the round trip [roundTripMs]
 * in ms without the sign-in (to the failure without an answer) and the body's size [requestBytes].
 */
data class SavePut(
    val throwId: String,
    val baseUrl: String,
    val status: Int?,
    val responseBytes: Int?,
    val failure: Exception?,
    val stored: Boolean,
    val roundTripMs: Double,
    val requestBytes: Int,
)

/** The saves' [states] by throw ID, and the number of saves that are [pending] or [failed] on the phone. */
data class SaveSummary(
    val states: Map<String, SaveState> = emptyMap(),
    val pending: Int = 0,
    val failed: Int = 0,
)

/**
 * Keeps each accepted throw's save in [store] before sending it, and delivers the kept saves in
 * [scope]: one at a time, the oldest first, each throw ID once per run, with `PUT` through [client]
 * to the server whose base URL [target] gives for the route in force (null without one), with
 * [tokens]' sign-in token, renewed once after a 401.
 *
 * A 200 removes the save, and a 400, 409 or 413 marks it as failed for good. Any other answer, a
 * failed connection, a timeout, a sign-in that can't be made or no target leaves it pending and
 * ends the run. A request's round trip, without the sign-in, is measured on [elapsedRealtimeNs] in
 * ns, and a save's time of keeping on [wallClockMs] in ms since the Unix epoch. The store is read
 * and written on [ioDispatcher]. Each PUT is passed to [onPut]. At the end of a delivery that saved
 * throws whose saves had waited (left pending, or kept from an earlier run), it passes their number
 * to [onWaitingSaved], counting each throw once.
 */
class SaveQueue(
    private val store: SaveStore,
    private val client: ThrowClient,
    private val tokens: TokenSource,
    private val target: suspend () -> String?,
    private val elapsedRealtimeNs: () -> Long,
    private val wallClockMs: () -> Long,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val onWaitingSaved: (count: Int) -> Unit = {},
    private val onPut: (SavePut) -> Unit = {},
) {
    private val _summary = MutableStateFlow(SaveSummary())

    /** The saves' states and counts. */
    val summary: StateFlow<SaveSummary> = _summary.asStateFlow()

    /** The running delivery; null before the first. */
    private var run: Job? = null

    /** Whether a delivery was asked for while one ran. */
    private var again = false

    /** Throw IDs whose saves waited on the phone and aren't saved yet. */
    private val waited = mutableSetOf<String>()

    /** Number of saves that had waited and were saved in the running delivery. */
    private var waitedAndSaved = 0

    /** Keeps the save of [throwId] with [body] and then delivers every kept save; does nothing for a throw ID it already has. */
    fun enqueue(throwId: String, body: String) {
        if (throwId in _summary.value.states) return
        setState(throwId, SaveState.Saving)
        scope.launch {
            val kept = try {
                withContext(ioDispatcher) { store.put(StoredSave(throwId, body, wallClockMs())) }
                true
            } catch (e: IOException) {
                setState(throwId, SaveState.Failed("it can't be kept on the phone: ${e.message}"))
                false
            }
            if (kept) deliver()
        }
    }

    /** Delivers every kept save that hasn't failed; a delivery that runs already runs once more afterwards. */
    fun deliver() {
        if (run?.isActive == true) {
            again = true
            return
        }
        run = scope.launch {
            waitedAndSaved = 0
            do {
                again = false
                deliverOnce()
            } while (again)
            if (waitedAndSaved > 0) onWaitingSaved(waitedAndSaved)
        }
    }

    /** Delivers the kept saves, the oldest first, until one stays pending, and marks the ones after it as waiting. */
    private suspend fun deliverOnce() {
        val saves = withContext(ioDispatcher) { store.all() }
        count(saves)
        val waiting = saves.filter { it.error == null }
        for ((index, save) in waiting.withIndex()) {
            if (!deliverOne(save)) {
                waiting.drop(index + 1)
                    .filter { _summary.value.states[it.throwId] == SaveState.Saving }
                    .forEach {
                        waited += it.throwId
                        setState(it.throwId, SaveState.Pending(null))
                    }
                break
            }
        }
        count(withContext(ioDispatcher) { store.all() })
    }

    /** Sends [save] once, passes the PUT to [onPut], and returns false when the save stays pending. */
    private suspend fun deliverOne(save: StoredSave): Boolean {
        val base = target() ?: return pending(save, "the route in force has no server")
        setState(save.throwId, SaveState.Saving)
        val url = ResultsApi.resultUrl(base, save.throwId)
        val bytes = save.body.encodeToByteArray()
        var startNs = elapsedRealtimeNs()
        val reply = try {
            val token = tokens.token(renew = false)
            startNs = elapsedRealtimeNs()
            var reply = client.send("PUT", url, bytes, token)
            if (reply.status == HTTP_UNAUTHORIZED) {
                val renewed = tokens.token(renew = true)
                startNs = elapsedRealtimeNs()
                reply = client.send("PUT", url, bytes, renewed)
            }
            reply
        } catch (e: IOException) {
            return unsent(save, base, bytes, startNs, e, "${e.javaClass.simpleName}: ${e.message}")
        } catch (e: SignInRefused) {
            return unsent(save, base, bytes, startNs, e, "Sign-in refused: ${e.message}")
        } catch (e: IllegalArgumentException) {
            return unsent(save, base, bytes, startNs, e, e.message ?: e.toString())
        }
        val roundTripMs = (elapsedRealtimeNs() - startNs) / 1e6
        val text = reply.body.decodeToString()
        val stored = reply.status == HTTP_OK && ResultsApi.isStored(text, save.throwId)
        onPut(SavePut(save.throwId, base, reply.status, reply.body.size, failure = null, stored, roundTripMs, bytes.size))
        return when (reply.status) {
            // A 200 that isn't the server's stored answer, such as a captive portal's page, leaves the save pending.
            HTTP_OK if !stored -> pending(save, ResultsApi.describe(reply.status, text))

            HTTP_OK -> {
                try {
                    withContext(ioDispatcher) { store.remove(save.throwId) }
                } catch (_: IOException) {
                    // The kept copy is sent again later, and the cloud answers a repeated save with 200.
                }
                if (waited.remove(save.throwId)) waitedAndSaved++
                setState(save.throwId, SaveState.Saved(roundTripMs))
                true
            }

            in FAILED_STATUSES -> {
                val reason = ResultsApi.describe(reply.status, text)
                try {
                    withContext(ioDispatcher) { store.put(save.copy(error = reason)) }
                } catch (_: IOException) {
                    // The save stays pending in the store and is refused again on its next run.
                }
                setState(save.throwId, SaveState.Failed(reason))
                true
            }

            else -> pending(save, ResultsApi.describe(reply.status, text))
        }
    }

    /**
     * Passes the PUT of [save]'s [bytes] to [base], started at [startNs] and ended by [failure]
     * without an answer, to [onPut], and marks the save as pending for [reason]; returns false.
     */
    private fun unsent(save: StoredSave, base: String, bytes: ByteArray, startNs: Long, failure: Exception, reason: String): Boolean {
        val roundTripMs = (elapsedRealtimeNs() - startNs) / 1e6
        onPut(SavePut(save.throwId, base, status = null, responseBytes = null, failure, stored = false, roundTripMs, bytes.size))
        return pending(save, reason)
    }

    /** Marks [save] as pending for [reason], as a save that waits, and returns false. */
    private fun pending(save: StoredSave, reason: String): Boolean {
        waited += save.throwId
        setState(save.throwId, SaveState.Pending(reason))
        return false
    }

    /** Publishes [state] as the state of the save of [throwId]. */
    private fun setState(throwId: String, state: SaveState) =
        _summary.update { it.copy(states = it.states + (throwId to state)) }

    /**
     * Publishes the counts of the kept [saves], without the one being sent among the pending ones,
     * and a state for each kept save that has none, which was kept from an earlier run and waits.
     */
    private fun count(saves: List<StoredSave>) = _summary.update { summary ->
        val known = saves.filter { it.throwId !in summary.states }.associate { save ->
            if (save.error == null) waited += save.throwId
            save.throwId to (save.error?.let { SaveState.Failed(it) } ?: SaveState.Pending(null))
        }
        val states = summary.states + known
        summary.copy(
            states = states,
            pending = saves.count { it.error == null && states[it.throwId] != SaveState.Saving },
            failed = saves.count { it.error != null },
        )
    }

    private companion object {
        /** HTTP status of a stored save. */
        const val HTTP_OK = 200

        /** HTTP status of a request without a valid sign-in token. */
        const val HTTP_UNAUTHORIZED = 401

        /** HTTP statuses that refuse a save for good: a malformed body, another body under its throw ID, and a body too large. */
        val FAILED_STATUSES = setOf(400, 409, 413)
    }
}
