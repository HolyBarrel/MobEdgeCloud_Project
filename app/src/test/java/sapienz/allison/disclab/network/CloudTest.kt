package sapienz.allison.disclab.network

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sapienz.allison.disclab.FakeThrowClient
import java.io.File
import java.io.IOException

/** Tests the cloud's configuration, Firebase Auth's answers and the [Authenticator] on mock answers. */
@OptIn(ExperimentalCoroutinesApi::class)
class CloudTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val config = CloudConfig("https://disclab-api.example.run.app/", "test-key")

    /** A sign-up answer for "user-1" with the ID token [idToken], valid for an hour. */
    private fun signUpAnswer(idToken: String = "id-1") =
        """{"kind":"identitytoolkit#SignupNewUserResponse","idToken":"$idToken","refreshToken":"refresh-1","expiresIn":"3600","localId":"user-1"}"""

    /** A renewal answer for "user-1" with the ID token [idToken], valid for an hour. */
    private fun refreshAnswer(idToken: String) =
        """{"access_token":"$idToken","expires_in":"3600","token_type":"Bearer","refresh_token":"refresh-2","id_token":"$idToken","user_id":"user-1","project_id":"123"}"""

    /** A Firebase Auth error answer with [message]. */
    private fun errorAnswer(message: String) =
        """{"error":{"code":400,"message":"$message","status":"INVALID_ARGUMENT"}}"""

    /** [SessionStore] in memory that counts its saves. */
    private class MemoryStore(var session: AuthSession? = null) : SessionStore {
        var saves = 0

        override fun load() = session

        override fun save(session: AuthSession) {
            saves++
            this.session = session
        }
    }

    @Test
    fun theConfigurationNeedsAnAddressAndAKey() {
        assertNull(CloudConfig.of("", "key"))
        assertNull(CloudConfig.of("https://a.run.app", " "))
        val config = CloudConfig.of(" https://a.run.app/ ", "key")!!
        assertEquals("https://a.run.app/v1/throws", config.throwsUrl)
        assertEquals("a.run.app", config.host)
    }

    @Test
    fun aSignUpAnswerBecomesASessionThatExpiresAnHourLater() {
        val session = FirebaseAuthApi.decodeSignUp(200, signUpAnswer(), nowMs = 1_000)

        assertEquals(AuthSession("id-1", "refresh-1", "user-1", 3_601_000), session)
        assertTrue(session.isFreshAt(3_601_000 - FirebaseAuthApi.RENEW_MARGIN_MS - 1))
        assertFalse(session.isFreshAt(3_601_000 - FirebaseAuthApi.RENEW_MARGIN_MS))
    }

    @Test
    fun aRenewalAnswerIsReadFromItsSnakeCaseFields() {
        assertEquals(
            AuthSession("id-2", "refresh-2", "user-1", 3_600_000),
            FirebaseAuthApi.decodeRefresh(200, refreshAnswer("id-2"), nowMs = 0),
        )
    }

    @Test
    fun anErrorAnswerOrAnAnswerWithoutASessionIsARefusal() {
        val refused = assertThrows(SignInRefused::class.java) {
            FirebaseAuthApi.decodeSignUp(400, errorAnswer("ADMIN_ONLY_OPERATION"), nowMs = 0)
        }
        assertEquals(400, refused.status)
        assertTrue(refused.message!!.contains("ADMIN_ONLY_OPERATION"))
        assertThrows(SignInRefused::class.java) { FirebaseAuthApi.decodeRefresh(503, "Service Unavailable", nowMs = 0) }
        assertThrows(SignInRefused::class.java) { FirebaseAuthApi.decodeSignUp(200, """{"idToken":"x"}""", nowMs = 0) }
    }

    @Test
    fun theRenewalSendsItsRefreshToken() {
        val body = Json.parseToJsonElement(FirebaseAuthApi.refreshBody("refresh-1").decodeToString()).jsonObject

        assertEquals("refresh_token", body["grant_type"]!!.jsonPrimitive.content)
        assertEquals("refresh-1", body["refresh_token"]!!.jsonPrimitive.content)
    }

    @Test
    fun theSessionIsNotPrintedWithItsTokens() {
        val text = AuthSession("secret-id", "secret-refresh", "user-1", 0).toString()

        assertFalse(text.contains("secret"))
    }

    @Test
    fun theFirstTokenSignsUpAndKeepsTheSession() = runTest {
        val client = FakeThrowClient()
        val store = MemoryStore()
        val auth = Authenticator(config, client, store, nowMs = { 0L }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))

        val token = async { auth.token(renew = false) }
        runCurrent()
        client.answer(0, 200, signUpAnswer())

        assertEquals("id-1", token.await())
        assertEquals("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=test-key", client.requests.single().url)
        assertNull(client.requests.single().token)
        assertEquals("user-1", auth.userId)
        assertEquals("id-1", store.session!!.idToken)
    }

    @Test
    fun aFreshTokenIsReusedWithoutARequest() = runTest {
        val client = FakeThrowClient()
        val store = MemoryStore(AuthSession("id-1", "refresh-1", "user-1", expiresAtMs = 3_600_000))
        val auth = Authenticator(config, client, store, nowMs = { 0L }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))

        assertEquals("id-1", auth.token(renew = false))
        assertEquals("id-1", auth.token(renew = false))
        assertTrue(client.requests.isEmpty())
        assertEquals(0, store.saves)
    }

    @Test
    fun aTokenNearItsExpiryOrAskedToRenewIsRenewed() = runTest {
        val client = FakeThrowClient()
        var nowMs = 3_600_000 - FirebaseAuthApi.RENEW_MARGIN_MS
        val store = MemoryStore(AuthSession("id-1", "refresh-1", "user-1", expiresAtMs = 3_600_000))
        val auth = Authenticator(config, client, store, nowMs = { nowMs }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))

        val nearExpiry = async { auth.token(renew = false) }
        runCurrent()
        client.answer(0, 200, refreshAnswer("id-2"))
        assertEquals("id-2", nearExpiry.await())
        assertEquals("https://securetoken.googleapis.com/v1/token?key=test-key", client.requests[0].url)
        assertTrue(client.requests[0].body.decodeToString().contains("refresh-1"))

        nowMs = 0
        val renewed = async { auth.token(renew = true) }
        runCurrent()
        client.answer(1, 200, refreshAnswer("id-3"))
        assertEquals("id-3", renewed.await())
        assertTrue(client.requests[1].body.decodeToString().contains("refresh-2"))
        assertEquals("id-3", store.session!!.idToken)
    }

    @Test
    fun aRefusedRenewalStartsANewSignIn() = runTest {
        val client = FakeThrowClient()
        val store = MemoryStore(AuthSession("id-1", "refresh-1", "user-1", expiresAtMs = 3_600_000))
        val auth = Authenticator(config, client, store, nowMs = { 0L }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))

        val token = async { auth.token(renew = true) }
        runCurrent()
        client.answer(0, 400, errorAnswer("INVALID_REFRESH_TOKEN"))
        runCurrent()
        client.answer(1, 200, signUpAnswer("id-new"))

        assertEquals("id-new", token.await())
        assertTrue(client.requests[1].url.contains("accounts:signUp"))
    }

    @Test
    fun aRefusedSignUpIsThrownAndNothingIsKept() = runTest {
        val client = FakeThrowClient()
        val store = MemoryStore()
        val auth = Authenticator(config, client, store, nowMs = { 0L }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))

        val token = async { runCatching { auth.token(renew = false) } }
        runCurrent()
        client.answer(0, 400, errorAnswer("ADMIN_ONLY_OPERATION"))

        assertTrue(token.await().exceptionOrNull() is SignInRefused)
        assertNull(store.session)
        assertNull(auth.userId)
    }

    @Test
    fun aSignInThatCannotReachFirebaseThrowsTheIoException() = runTest {
        val client = FakeThrowClient()
        val auth = Authenticator(config, client, MemoryStore(), nowMs = { 0L }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))

        val token = async { runCatching { auth.token(renew = false) } }
        runCurrent()
        client.fail(0, IOException("offline"))

        assertTrue(token.await().exceptionOrNull() is IOException)
    }

    @Test
    fun theSessionFileIsReadBackAndAnUnreadableOneIsNoSession() {
        val file = File(temporaryFolder.root, "session.json")
        val store = FileSessionStore(file)
        assertNull(store.load())

        store.save(AuthSession("id-1", "refresh-1", "user-1", 42))
        store.save(AuthSession("id-2", "refresh-2", "user-1", 43))
        assertEquals(AuthSession("id-2", "refresh-2", "user-1", 43), FileSessionStore(file).load())

        file.writeText("{not json")
        assertNull(store.load())
    }
}
