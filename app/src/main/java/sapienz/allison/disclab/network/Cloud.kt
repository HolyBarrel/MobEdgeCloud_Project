package sapienz.allison.disclab.network

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Where a throw is computed: on the edge PC over the local network, in the cloud, or chosen per throw. */
enum class Route {
    /** The edge PC when it answers, else the cloud, with one fallback to the cloud per throw. */
    AUTO,

    /** The edge PC at its found or typed address, without a token. */
    EDGE,

    /** The cloud at the build's address, with the player's sign-in token. */
    CLOUD,
}

/** The cloud's [baseUrl], such as "https://disclab-api-….run.app", and Firebase's web [apiKey] for the sign-in. */
data class CloudConfig(val baseUrl: String, val apiKey: String) {
    /** URL of the throw endpoint. */
    val throwsUrl: String get() = baseUrl.trimEnd('/') + ThrowApi.PATH

    /** The cloud's host, as the screen names it. */
    val host: String get() = baseUrl.substringAfter("://").substringBefore('/')

    companion object {
        /** Returns the configuration of [baseUrl] and [apiKey], or null when either is blank. */
        fun of(baseUrl: String, apiKey: String): CloudConfig? =
            if (baseUrl.isBlank() || apiKey.isBlank()) null else CloudConfig(baseUrl.trim(), apiKey.trim())
    }
}

/**
 * The player's anonymous Firebase sign-in: the ID token [idToken] that the cloud checks, the
 * [refreshToken] that renews it, the Firebase user [userId], and the time [expiresAtMs] in ms since
 * the Unix epoch when [idToken] expires.
 */
@Serializable
data class AuthSession(val idToken: String, val refreshToken: String, val userId: String, val expiresAtMs: Long) {
    /** Returns true when [idToken] is still valid [FirebaseAuthApi.RENEW_MARGIN_MS] after [nowMs]. */
    fun isFreshAt(nowMs: Long) = nowMs + FirebaseAuthApi.RENEW_MARGIN_MS < expiresAtMs

    /** Returns the session without its tokens, as a log or a screen may show it. */
    override fun toString() = "AuthSession(userId=$userId, expiresAtMs=$expiresAtMs)"
}

/**
 * Firebase Auth refused a sign-in or a renewal with the HTTP status [status], its [message] and the
 * error code that leads the message, such as "INVALID_REFRESH_TOKEN" ([code], empty without one).
 */
class SignInRefused(val status: Int, message: String, val code: String = "") : Exception(message) {
    /** Whether the refusal says that the session can't be renewed any more, so only a new sign-in helps. */
    val endsSession: Boolean get() = status == 400 && code in FirebaseAuthApi.SESSION_ENDED_CODES
}

/** Firebase Auth answered a sign-in or a renewal with a temporary failure: the HTTP status [status], 429 or 5xx. */
class SignInUnavailable(val status: Int, message: String) : IOException(message)

/**
 * Firebase Auth's REST API for an anonymous sign-in: the request bodies and the decoding of the
 * answers of `accounts:signUp` and of the token renewal.
 */
object FirebaseAuthApi {
    /** Time in ms before an ID token's expiry from which it is renewed. */
    const val RENEW_MARGIN_MS = 5 * 60_000L

    /** Error codes of a renewal whose session has ended: the refresh token is invalid or expired, or its user is gone. */
    val SESSION_ENDED_CODES = setOf("INVALID_REFRESH_TOKEN", "TOKEN_EXPIRED", "USER_NOT_FOUND")

    /** An error code: capital letters and underscores. */
    private val ERROR_CODE = Regex("[A-Z_]+")

    private val json = Json { ignoreUnknownKeys = true }

    /** Returns the URL of the anonymous sign-up with [apiKey]. */
    fun signUpUrl(apiKey: String) = "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey"

    /** Returns the URL of the token renewal with [apiKey]. */
    fun refreshUrl(apiKey: String) = "https://securetoken.googleapis.com/v1/token?key=$apiKey"

    /** Request body of an anonymous sign-up. */
    fun signUpBody(): ByteArray = """{"returnSecureToken":true}""".encodeToByteArray()

    /** Request body of the renewal of the session whose refresh token is [refreshToken]. */
    fun refreshBody(refreshToken: String): ByteArray =
        json.encodeToString(RefreshRequest.serializer(), RefreshRequest("refresh_token", refreshToken)).encodeToByteArray()

    /**
     * Returns the session of a sign-up answer with the HTTP status [status] and the [body], received
     * at [nowMs] in ms since the Unix epoch; throws [SignInRefused] for an error answer or one that
     * can't be read.
     */
    fun decodeSignUp(status: Int, body: String, nowMs: Long): AuthSession = decode(status, body) {
        val answer = json.decodeFromString(SignUpAnswer.serializer(), body)
        AuthSession(answer.idToken, answer.refreshToken, answer.localId, nowMs + answer.expiresIn.toLong() * 1000)
    }

    /**
     * Returns the session of a renewal answer with the HTTP status [status] and the [body], received
     * at [nowMs] in ms since the Unix epoch; throws [SignInRefused] for an error answer or one that
     * can't be read.
     */
    fun decodeRefresh(status: Int, body: String, nowMs: Long): AuthSession = decode(status, body) {
        val answer = json.decodeFromString(RefreshAnswer.serializer(), body)
        AuthSession(answer.idToken, answer.refreshToken, answer.userId, nowMs + answer.expiresIn.toLong() * 1000)
    }

    /**
     * Returns [read]'s session for a 200 answer; throws [SignInUnavailable] for a 429 or a 5xx, and
     * [SignInRefused] with the answer's message and error code for any other status.
     */
    private fun decode(status: Int, body: String, read: () -> AuthSession): AuthSession {
        if (status != 200) {
            val message = try {
                json.decodeFromString(ErrorAnswer.serializer(), body).error.message
            } catch (_: IllegalArgumentException) {
                body.take(200)
            }
            if (status == 429 || status >= 500) throw SignInUnavailable(status, "HTTP $status: $message")
            val code = message.substringBefore(' ').substringBefore(':').takeIf { ERROR_CODE.matches(it) }.orEmpty()
            throw SignInRefused(status, "HTTP $status: $message", code)
        }
        return try {
            read()
        } catch (e: IllegalArgumentException) {
            throw SignInRefused(status, "HTTP 200 without a session: ${e.message?.take(200)}")
        }
    }

    @Serializable
    private data class RefreshRequest(
        @SerialName("grant_type") val grantType: String,
        @SerialName("refresh_token") val refreshToken: String,
    )

    @Serializable
    private data class SignUpAnswer(val idToken: String, val refreshToken: String, val expiresIn: String, val localId: String)

    @Serializable
    private data class RefreshAnswer(
        @SerialName("id_token") val idToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_in") val expiresIn: String,
        @SerialName("user_id") val userId: String,
    )

    @Serializable
    private data class ErrorAnswer(val error: ErrorDetails)

    @Serializable
    private data class ErrorDetails(val message: String)
}

/** Keeps the player's sign-in between app starts. */
interface SessionStore {
    /** Returns the kept session, or null without one or when it can't be read. */
    fun load(): AuthSession?

    /** Keeps [session] in place of the kept one; throws [IOException] when it can't be written. */
    fun save(session: AuthSession)
}

/**
 * [SessionStore] in [file], which lies in the app's no-backup files and holds the session as JSON. A
 * save writes a file beside it, synced to the disk, and renames it over [file].
 */
class FileSessionStore(private val file: File) : SessionStore {
    override fun load(): AuthSession? = try {
        Json.decodeFromString(AuthSession.serializer(), file.readText())
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    override fun save(session: AuthSession) {
        val partial = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(partial).use { out ->
            out.write(Json.encodeToString(AuthSession.serializer(), session).encodeToByteArray())
            out.fd.sync()
        }
        if (!partial.renameTo(file)) {
            file.delete()
            if (!partial.renameTo(file)) throw IOException("the session file ${file.name} can't be replaced")
        }
    }
}

/** Gives the cloud's requests the player's ID token. */
interface TokenSource {
    /** The Firebase user of the current sign-in, or null before the first. */
    val userId: String?

    /**
     * Returns a valid ID token, signing in or renewing as needed, and a renewed one when [renew] is
     * true; throws [IOException] when Firebase can't be reached or fails for a while
     * ([SignInUnavailable]), and [SignInRefused] when it refuses.
     */
    suspend fun token(renew: Boolean): String
}

/**
 * [TokenSource] that signs in anonymously at the first need through [client] with [config]'s key,
 * renews the ID token before it expires, keeps the session in [store] and reads the time from
 * [nowMs] in ms since the Unix epoch. Only a renewal refused because the session has ended
 * ([SignInRefused.endsSession]) starts a new sign-in; any other failed renewal keeps the session
 * and is thrown. The store is read and written on [ioDispatcher].
 */
class Authenticator(
    private val config: CloudConfig,
    private val client: ThrowClient,
    private val store: SessionStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TokenSource {
    private val lock = Mutex()
    private var session: AuthSession? = null
    private var loaded = false

    override val userId: String? get() = session?.userId

    override suspend fun token(renew: Boolean): String = lock.withLock {
        if (!loaded) {
            session = withContext(ioDispatcher) { store.load() }
            loaded = true
        }
        val current = session
        val fresh = when {
            current == null -> signUp()
            renew || !current.isFreshAt(nowMs()) -> try {
                refresh(current)
            } catch (e: SignInRefused) {
                if (!e.endsSession) throw e
                signUp()
            }

            else -> return@withLock current.idToken
        }
        session = fresh
        try {
            withContext(ioDispatcher) { store.save(fresh) }
        } catch (_: IOException) {
            // The session stays in memory for this run of the app.
        }
        fresh.idToken
    }

    /** Returns a new anonymous session. */
    private suspend fun signUp(): AuthSession {
        val reply = client.post(FirebaseAuthApi.signUpUrl(config.apiKey), FirebaseAuthApi.signUpBody(), token = null)
        return FirebaseAuthApi.decodeSignUp(reply.status, reply.body.decodeToString(), nowMs())
    }

    /** Returns [current] with a renewed ID token. */
    private suspend fun refresh(current: AuthSession): AuthSession {
        val reply = client.post(
            FirebaseAuthApi.refreshUrl(config.apiKey),
            FirebaseAuthApi.refreshBody(current.refreshToken),
            token = null,
        )
        return FirebaseAuthApi.decodeRefresh(reply.status, reply.body.decodeToString(), nowMs())
    }
}
