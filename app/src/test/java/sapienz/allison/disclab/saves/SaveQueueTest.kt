package sapienz.allison.disclab.saves

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sapienz.allison.disclab.FakeSaveStore
import sapienz.allison.disclab.FakeThrowClient
import sapienz.allison.disclab.FakeTokens
import sapienz.allison.disclab.network.SignInRefused
import java.io.IOException
import java.net.SocketTimeoutException

/** Tests [SaveQueue] with a [FakeSaveStore], a [FakeThrowClient] and [FakeTokens]. */
@OptIn(ExperimentalCoroutinesApi::class)
class SaveQueueTest {
    private val cloud = "https://disclab-api.example.run.app"

    /** Time in ns on the mock sample clock. */
    private var nowNs = 0L

    /** Time in ms on the mock wall clock, one ms later at each reading. */
    private var wallMs = 0L

    /** The base URL that the queue sends to; null for a route without a server. */
    private var target: String? = cloud

    /** The counts that the queue passed on for saves that had waited, in order. */
    private val waitingSaved = mutableListOf<Int>()

    /** The PUTs that the queue passed on, in order. */
    private val puts = mutableListOf<SavePut>()

    private fun TestScope.queue(store: FakeSaveStore, client: FakeThrowClient, tokens: FakeTokens = FakeTokens()) = SaveQueue(
        store = store,
        client = client,
        tokens = tokens,
        target = { target },
        elapsedRealtimeNs = { nowNs },
        wallClockMs = { wallMs++ },
        scope = backgroundScope,
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        onWaitingSaved = { waitingSaved += it },
        onPut = { puts += it },
    )

    private val SaveQueue.states get() = summary.value.states

    @Test
    fun aSaveIsKeptBeforeItIsSentAndRemovedOnA200() = runTest {
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val queue = queue(store, client)

        queue.enqueue("t1", "{\"throwId\":\"t1\"}")
        runCurrent()

        val request = client.requests.single()
        assertEquals("PUT", request.method)
        assertEquals("$cloud/v1/results/t1", request.url)
        assertEquals("token-1", request.token)
        assertArrayEquals("{\"throwId\":\"t1\"}".encodeToByteArray(), request.body)
        assertEquals(listOf("t1"), store.saves.keys.toList())
        assertEquals(SaveState.Saving, queue.states["t1"])
        assertEquals(0, queue.summary.value.pending)

        nowNs += 245_000_000
        client.answer(0, 200, "{\"apiVersion\":1,\"throwId\":\"t1\",\"stored\":true}")
        runCurrent()

        assertTrue(store.saves.isEmpty())
        assertEquals(SaveState.Saved(245.0), queue.states["t1"])
        assertEquals(0, queue.summary.value.pending)
    }

    @Test
    fun aFailedConnectionOrAnOverloadedServerLeavesTheSavePending() = runTest {
        val answers = listOf(429 to "Rate exceeded.", 502 to "", 503 to "Service Unavailable", 504 to "<html>Gateway Timeout</html>", 500 to "oops")
        for ((status, body) in answers) {
            val store = FakeSaveStore()
            val client = FakeThrowClient()
            val queue = queue(store, client)
            queue.enqueue("t1", "{}")
            runCurrent()

            client.answer(0, status, body)
            runCurrent()

            assertEquals("$status", listOf("t1"), store.saves.keys.toList())
            val pending = queue.states["t1"] as SaveState.Pending
            assertTrue("$status", pending.reason!!.startsWith("HTTP $status"))
            assertEquals("$status", 1, queue.summary.value.pending)
        }
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val queue = queue(store, client)
        queue.enqueue("t1", "{}")
        runCurrent()
        client.fail(0, IOException("timeout"))
        runCurrent()
        assertEquals(SaveState.Pending("IOException: timeout"), queue.states["t1"])
        assertEquals(1, store.saves.size)
    }

    @Test
    fun aPendingSaveGoesAgainWithTheNextSaveTheOldestFirstAndEachOnce() = runTest {
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val queue = queue(store, client)
        queue.enqueue("t1", "{\"n\":1}")
        runCurrent()
        client.fail(0, IOException("offline"))
        runCurrent()

        queue.enqueue("t2", "{\"n\":2}")
        runCurrent()
        assertEquals("$cloud/v1/results/t1", client.requests[1].url)
        client.answer(1, 200, stored("t1"))
        runCurrent()
        assertEquals("$cloud/v1/results/t2", client.requests[2].url)
        client.answer(2, 200, stored("t2"))
        runCurrent()

        assertEquals(3, client.requests.size)
        assertTrue(store.saves.isEmpty())
        assertTrue(queue.states["t1"] is SaveState.Saved)
        assertTrue(queue.states["t2"] is SaveState.Saved)
    }

    @Test
    fun aPendingSaveStopsTheRunAndATapSendsItAgain() = runTest {
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val queue = queue(store, client)
        queue.enqueue("t1", "{}")
        runCurrent()
        client.fail(0, IOException("offline"))
        runCurrent()
        queue.enqueue("t2", "{}")
        runCurrent()
        client.fail(1, IOException("offline"))
        runCurrent()
        assertEquals(listOf("$cloud/v1/results/t1", "$cloud/v1/results/t1"), client.requests.map { it.url })
        assertEquals(2, queue.summary.value.pending)
        assertEquals(SaveState.Pending(null), queue.summary.value.states["t2"])

        queue.deliver()
        runCurrent()
        assertEquals("$cloud/v1/results/t1", client.requests[2].url)
    }

    @Test
    fun aRefusedSaveFailsForGoodAndIsNotSentAgain() = runTest {
        for (status in listOf(400, 409, 413)) {
            val store = FakeSaveStore()
            val client = FakeThrowClient()
            val queue = queue(store, client)
            queue.enqueue("t1", "{}")
            runCurrent()

            client.answer(0, status, """{"apiVersion":1,"throwId":"t1","error":{"kind":"conflict","reason":"another body"}}""")
            runCurrent()
            queue.deliver()
            runCurrent()

            assertEquals("$status", 1, client.requests.size)
            assertEquals("$status", SaveState.Failed("HTTP $status conflict: another body"), queue.states["t1"])
            assertEquals("$status", "HTTP $status conflict: another body", store.saves.getValue("t1").error)
            assertEquals("$status", 1, queue.summary.value.failed)
            assertEquals("$status", 0, queue.summary.value.pending)
        }
    }

    @Test
    fun a401RenewsTheTokenOnceAndRepeatsTheSave() = runTest {
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val tokens = FakeTokens()
        val queue = queue(store, client, tokens)
        queue.enqueue("t1", "{}")
        runCurrent()

        client.answer(0, 401, "{\"apiVersion\":1,\"throwId\":null,\"error\":{\"kind\":\"unauthorized\",\"reason\":\"expired\"}}")
        runCurrent()
        assertEquals(listOf(false, true), tokens.calls)
        assertEquals("token-2", client.requests[1].token)

        client.answer(1, 401, "{}")
        runCurrent()
        assertEquals(2, client.requests.size)
        assertTrue(queue.states["t1"] is SaveState.Pending)
        assertEquals(1, store.saves.size)
    }

    @Test
    fun aSignInThatCannotBeMadeOrNoServerLeavesTheSavePendingWithoutARequest() = runTest {
        val failures = listOf(IOException("offline"), SignInRefused(400, "HTTP 400: USER_DISABLED"))
        for (failure in failures) {
            val store = FakeSaveStore()
            val client = FakeThrowClient()
            val queue = queue(store, client, FakeTokens(failure = failure))
            queue.enqueue("t1", "{}")
            runCurrent()

            assertTrue(client.requests.isEmpty())
            assertTrue("$failure", queue.states["t1"] is SaveState.Pending)
            assertEquals(1, store.saves.size)
        }
        target = null
        val client = FakeThrowClient()
        val queue = queue(FakeSaveStore(), client)
        queue.enqueue("t1", "{}")
        runCurrent()
        assertTrue(client.requests.isEmpty())
        assertEquals(SaveState.Pending("the route in force has no server"), queue.states["t1"])
    }

    @Test
    fun eachRunSendsToTheServerOfTheRouteInForce() = runTest {
        target = "http://10.0.2.2:8000"
        val client = FakeThrowClient()
        val queue = queue(FakeSaveStore(), client)
        queue.enqueue("t1", "{}")
        runCurrent()
        assertEquals("http://10.0.2.2:8000/v1/results/t1", client.requests[0].url)
        client.fail(0, IOException("the PC is off"))
        runCurrent()

        target = cloud
        queue.deliver()
        runCurrent()
        assertEquals("$cloud/v1/results/t1", client.requests[1].url)
    }

    @Test
    fun aThrowIsKeptAndSentOnce() = runTest {
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val queue = queue(store, client)

        queue.enqueue("t1", "{\"n\":1}")
        queue.enqueue("t1", "{\"n\":2}")
        runCurrent()
        client.answer(0, 200, stored("t1"))
        runCurrent()
        queue.enqueue("t1", "{\"n\":3}")
        runCurrent()

        assertEquals(1, store.puts.size)
        assertEquals(1, client.requests.size)
    }

    @Test
    fun keptSavesAreCountedAndOnlyThePendingOnesSent() = runTest {
        val store = FakeSaveStore(
            listOf(StoredSave("old", "{}", queuedAtMs = 1), StoredSave("refused", "{}", queuedAtMs = 2, error = "HTTP 409 conflict")),
        )
        val client = FakeThrowClient()
        val queue = queue(store, client)

        queue.deliver()
        runCurrent()
        assertEquals(1, queue.summary.value.pending)
        assertEquals(1, queue.summary.value.failed)
        assertEquals(SaveState.Failed("HTTP 409 conflict"), queue.states["refused"])
        assertEquals("$cloud/v1/results/old", client.requests.single().url)

        client.answer(0, 200, stored("old"))
        runCurrent()
        assertEquals(0, queue.summary.value.pending)
        assertEquals(1, queue.summary.value.failed)
    }

    @Test
    fun aSaveThatCannotBeKeptFailsWithoutBeingSent() = runTest {
        val client = FakeThrowClient()
        val queue = queue(FakeSaveStore(failWrites = true), client)

        queue.enqueue("t1", "{}")
        runCurrent()

        assertTrue(client.requests.isEmpty())
        assertTrue(queue.states["t1"] is SaveState.Failed)
    }

    /** Returns the server's answer that the save of [throwId] is stored. */
    private fun stored(throwId: String) = """{"apiVersion":1,"throwId":"$throwId","stored":true,"createdAt":"2026-12-13T10:42:25.390Z"}"""

    @Test
    fun a200ThatIsntTheStoredAnswerLeavesTheSavePendingAndKept() = runTest {
        for (body in listOf("<html>Sign in to the Wi-Fi</html>", "{}", stored("t2"), stored("t1").replace("true", "false"))) {
            val store = FakeSaveStore()
            val client = FakeThrowClient()
            val queue = queue(store, client)
            queue.enqueue("t1", "{}")
            runCurrent()

            client.answer(0, 200, body)
            runCurrent()

            assertEquals(body, listOf("t1"), store.saves.keys.toList())
            assertTrue(body, queue.summary.value.states["t1"] is SaveState.Pending)
            assertEquals(body, 1, queue.summary.value.pending)
        }
    }

    @Test
    fun aSaveThatGoesOutAtOncePassesOnNothing() = runTest {
        val client = FakeThrowClient()
        val queue = queue(FakeSaveStore(), client)
        queue.enqueue("t1", "{}")
        runCurrent()

        client.answer(0, 200, stored("t1"))
        runCurrent()

        assertTrue(queue.states["t1"] is SaveState.Saved)
        assertEquals(emptyList<Int>(), waitingSaved)
    }

    @Test
    fun savesThatWaitedArePassedOnOncePerDeliveryWithTheirCount() = runTest {
        val client = FakeThrowClient()
        val queue = queue(FakeSaveStore(), client)
        queue.enqueue("t1", "{}")
        runCurrent()
        client.fail(0, IOException("offline"))
        runCurrent()
        queue.enqueue("t2", "{}")
        runCurrent()
        client.fail(1, IOException("offline"))
        runCurrent()
        assertEquals(emptyList<Int>(), waitingSaved)

        queue.deliver()
        runCurrent()
        client.answer(2, 200, stored("t1"))
        runCurrent()
        client.answer(3, 200, stored("t2"))
        runCurrent()

        assertEquals(listOf(2), waitingSaved)
        queue.deliver()
        runCurrent()
        assertEquals(listOf(2), waitingSaved)
    }

    @Test
    fun aSaveKeptFromAnEarlierRunCountsAsWaitingButOneThatFailedForGoodDoesNot() = runTest {
        val client = FakeThrowClient()
        val store = FakeSaveStore(listOf(StoredSave("old", "{}", queuedAtMs = 1), StoredSave("refused", "{}", queuedAtMs = 2)))
        val queue = queue(store, client)
        queue.deliver()
        runCurrent()

        client.answer(0, 200, stored("old"))
        runCurrent()
        client.answer(1, 409, """{"apiVersion":1,"throwId":"refused","error":{"kind":"conflict","reason":"another body"}}""")
        runCurrent()

        assertEquals(listOf(1), waitingSaved)
    }

    @Test
    fun eachPutIsPassedOnWithItsAnswerOrFailureAndItsRoundTrip() = runTest {
        val store = FakeSaveStore()
        val client = FakeThrowClient()
        val queue = queue(store, client)
        val body = "{\"throwId\":\"t1\"}"

        queue.enqueue("t1", body)
        runCurrent()
        nowNs += 2_000_000_000
        val timeout = SocketTimeoutException("timeout")
        client.fail(0, timeout)
        runCurrent()
        queue.deliver()
        runCurrent()
        nowNs += 120_000_000
        client.answer(1, 409, "{\"error\":{\"kind\":\"conflict\",\"reason\":\"another body\"}}")
        runCurrent()
        queue.enqueue("t2", body)
        runCurrent()
        client.answer(2, 200, "<html>Sign in to the Wi-Fi</html>")
        runCurrent()

        assertEquals(
            listOf(
                SavePut("t1", cloud, null, null, timeout, stored = false, 2000.0, body.length),
                SavePut("t1", cloud, 409, 53, null, stored = false, 120.0, body.length),
                SavePut("t2", cloud, 200, 33, null, stored = false, 0.0, body.length),
            ),
            puts,
        )
        queue.deliver()
        runCurrent()
        client.answer(3, 200, "{\"apiVersion\":1,\"throwId\":\"t2\",\"stored\":true}")
        runCurrent()
        assertEquals(true, puts.last().stored)
    }
}
