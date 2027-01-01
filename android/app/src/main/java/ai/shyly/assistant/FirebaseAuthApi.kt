package ai.shyly.assistant

import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

/**
 * A Firebase session. [refreshToken] and [expiresAtEpochMs] come from the
 * Identity Toolkit `refreshToken`/`expiresIn` fields (or the secure-token
 * endpoint's snake_case equivalents) so the session can be persisted in
 * encrypted storage and refreshed instead of dying at the ~1h ID-token expiry.
 * Tokens must never be logged or written to plain preferences.
 */
internal data class FirebaseUserSession(
    val idToken: String,
    val localId: String,
    val refreshToken: String = "",
    val expiresAtEpochMs: Long = 0L,
    val email: String = "",
    val displayName: String = "",
) {
    /** True when the ID token is expired or within [skewMs] of expiring. */
    fun needsRefresh(nowMs: Long, skewMs: Long = SessionRefreshPolicy.REFRESH_SKEW_MS): Boolean =
        SessionRefreshPolicy.needsRefresh(expiresAtEpochMs, nowMs, skewMs)
}

/** Pure expiry decisions, kept separate so they are directly unit-testable. */
internal object SessionRefreshPolicy {
    /** Refresh this long before the ID token actually expires. */
    const val REFRESH_SKEW_MS = 5 * 60 * 1000L

    /** Unknown expiry (0) is treated as needing a refresh. */
    fun needsRefresh(expiresAtEpochMs: Long, nowMs: Long, skewMs: Long = REFRESH_SKEW_MS): Boolean =
        expiresAtEpochMs <= 0L || nowMs >= expiresAtEpochMs - skewMs

    /** Delay until a proactive refresh is due; never negative. */
    fun refreshDelayMs(expiresAtEpochMs: Long, nowMs: Long, skewMs: Long = REFRESH_SKEW_MS): Long =
        if (expiresAtEpochMs <= 0L) 0L else (expiresAtEpochMs - skewMs - nowMs).coerceAtLeast(0L)

    fun expiresAt(nowMs: Long, expiresInSeconds: Long): Long =
        if (expiresInSeconds <= 0L) 0L else nowMs + expiresInSeconds * 1000L
}

internal class FirebaseAuthApi(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val baseUrl: HttpUrl = IDENTITY_TOOLKIT_URL.toHttpUrl(),
    private val secureTokenBaseUrl: HttpUrl = SECURE_TOKEN_URL.toHttpUrl(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    fun signIn(email: String, password: String, callback: (FirebaseUserSession?, String?) -> Unit): Call =
        authenticate("accounts:signInWithPassword", email, password, callback)

    fun signUp(email: String, password: String, callback: (FirebaseUserSession?, String?) -> Unit): Call =
        authenticate("accounts:signUp", email, password, callback)

    /**
     * Firebase signInWithIdp: exchange a provider credential for a Firebase
     * session. Google uses an ID token; GitHub/Facebook use an access
     * token. The provider must be enabled in the Firebase console or
     * Firebase returns OPERATION_NOT_ALLOWED, surfaced honestly below.
     */
    fun signInWithIdp(
        provider: SocialProvider,
        credential: String,
        callback: (FirebaseUserSession?, String?) -> Unit,
    ): Call {
        val postBody = SocialAuthPolicy.postBody(provider, credential)
        val payload = JSONObject()
            .put("postBody", postBody)
            .put("requestUri", "http://localhost")
            .put("returnIdpCredential", true)
            .put("returnSecureToken", true)
        val url = baseUrl.newBuilder().addPathSegment("accounts:signInWithIdp")
            .addQueryParameter("key", apiKey).build()
        val call = client.newCall(
            Request.Builder().url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType())).build(),
        )
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(null, "Couldn't connect. Check your internet connection and try again.")
            }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        val json = runCatching { JSONObject(it.body?.string().orEmpty()) }.getOrNull()
                        if (!it.isSuccessful) {
                            null to SocialAuthPolicy.readableError(
                                provider,
                                json?.optJSONObject("error")?.optString("message").orEmpty(),
                            )
                        } else {
                            val session = parseAuthResponse(json, nowMs())
                            if (session == null) null to "Firebase returned an incomplete sign-in response. Please try again."
                            else session to null
                        }
                    }
                }.getOrElse { null to "Couldn't read Firebase's response. Please try again." }
                callback(result.first, result.second)
            }
        })
        return call
    }

    /**
     * Sends Firebase's password-reset email (accounts:sendOobCode). The
     * callback receives null on success or a user-safe error message.
     * Firebase returns success even for unknown emails when email
     * enumeration protection is on, so the UI must not claim the account
     * exists.
     */
    fun sendPasswordReset(email: String, callback: (String?) -> Unit): Call {
        val payload = JSONObject()
            .put("requestType", "PASSWORD_RESET")
            .put("email", email.trim())
        val url = baseUrl.newBuilder().addPathSegment("accounts:sendOobCode")
            .addQueryParameter("key", apiKey).build()
        val request = Request.Builder().url(url)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback("Couldn't connect to send the reset email. Check your internet connection and try again.")
            }

            override fun onResponse(call: Call, response: Response) {
                val error = runCatching {
                    response.use {
                        if (it.isSuccessful) null
                        else {
                            val code = runCatching { JSONObject(it.body?.string().orEmpty()) }.getOrNull()
                                ?.optJSONObject("error")?.optString("message").orEmpty()
                                .substringBefore(':').trim()
                            when (code) {
                                "INVALID_EMAIL" -> "That email address doesn't look valid."
                                "EMAIL_NOT_FOUND" -> "No account was found for that email."
                                "TOO_MANY_ATTEMPTS_TRY_LATER" ->
                                    "Too many attempts. Please wait a while and try again."
                                else -> "Couldn't send the reset email. Please try again."
                            }
                        }
                    }
                }.getOrDefault("Couldn't read Firebase's response. Please try again.")
                callback(error)
            }
        })
        return call
    }

    /**
     * Exchanges a refresh token for a fresh ID token via the secure-token
     * endpoint. The callback's third value is true only for permanent
     * failures (revoked/expired refresh token, disabled/deleted user) where
     * the stored session must be discarded; transient network/server
     * failures keep the stored session for a later retry.
     */
    fun refresh(
        refreshToken: String,
        callback: (session: FirebaseUserSession?, error: String?, permanentFailure: Boolean) -> Unit,
    ): Call {
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()
        val url = secureTokenBaseUrl.newBuilder().addPathSegment("token")
            .addQueryParameter("key", apiKey).build()
        val call = client.newCall(Request.Builder().url(url).post(body).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(null, "Couldn't connect to refresh your session. Check your internet connection and try again.", false)
            }

            override fun onResponse(call: Call, response: Response) {
                var session: FirebaseUserSession? = null
                var error: String? = null
                var permanent = false
                runCatching {
                    response.use {
                        val json = runCatching { JSONObject(it.body?.string().orEmpty()) }.getOrNull()
                        if (!it.isSuccessful) {
                            val code = json?.optJSONObject("error")?.optString("message").orEmpty()
                                .substringBefore(':').trim()
                            permanent = code in PERMANENT_REFRESH_ERRORS
                            error = if (permanent) {
                                "Your session has expired. Sign in again."
                            } else {
                                "Couldn't refresh your session. Please try again."
                            }
                        } else {
                            session = parseRefreshResponse(json, nowMs())
                            if (session == null) error = "Firebase returned an incomplete session response. Please try again."
                        }
                    }
                }.onFailure {
                    session = null
                    error = "Couldn't read Firebase's response. Please try again."
                    permanent = false
                }
                callback(session, error, permanent)
            }
        })
        return call
    }

    private fun authenticate(
        endpoint: String,
        email: String,
        password: String,
        callback: (FirebaseUserSession?, String?) -> Unit,
    ): Call {
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("returnSecureToken", true)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val url = baseUrl.newBuilder().addPathSegment(endpoint).addQueryParameter("key", apiKey).build()
        val call = client.newCall(Request.Builder().url(url).post(body).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(null, "Couldn't connect to Firebase Authentication. Check your internet connection and try again.")
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        val responseBody = it.body?.string().orEmpty()
                        val json = runCatching { JSONObject(responseBody) }.getOrNull()
                        if (!it.isSuccessful) {
                            null to readableError(json?.optJSONObject("error")?.optString("message").orEmpty(), endpoint)
                        } else {
                            val session = parseAuthResponse(json, nowMs())
                            if (session == null) {
                                null to "Firebase returned an incomplete authentication response. Please try again."
                            } else {
                                session to null
                            }
                        }
                    }
                }.getOrElse {
                    null to "Couldn't read Firebase's response. Please try again."
                }
                callback(result.first, result.second)
            }
        })
        return call
    }

    private fun readableError(rawCode: String, endpoint: String): String = when (rawCode.substringBefore(':').trim()) {
        "EMAIL_EXISTS" -> "An account with this email already exists. Sign in instead."
        "INVALID_EMAIL" -> "Enter a valid email address."
        "WEAK_PASSWORD" -> "Choose a stronger password with at least 6 characters."
        "EMAIL_NOT_FOUND", "INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS" -> "Email or password is incorrect."
        "USER_DISABLED" -> "This account has been disabled. Contact support for help."
        "TOO_MANY_ATTEMPTS_TRY_LATER" -> "Too many attempts. Wait a little while and try again."
        "OPERATION_NOT_ALLOWED" -> "Email and password accounts aren't enabled for this app."
        "API_KEY_INVALID", "INVALID_API_KEY" -> "Firebase Authentication isn't configured correctly."
        else -> if (endpoint == "accounts:signUp") "Couldn't create your account. Please try again."
        else "Sign-in failed. Check your email and password, then try again."
    }

    companion object {
        private const val IDENTITY_TOOLKIT_URL = "https://identitytoolkit.googleapis.com/v1/"
        private const val SECURE_TOKEN_URL = "https://securetoken.googleapis.com/v1/"

        private val PERMANENT_REFRESH_ERRORS = setOf(
            "TOKEN_EXPIRED",
            "INVALID_REFRESH_TOKEN",
            "USER_DISABLED",
            "USER_NOT_FOUND",
            "INVALID_GRANT",
        )

        /** Identity Toolkit shape: idToken/localId/refreshToken/expiresIn (string seconds). */
        internal fun parseAuthResponse(json: JSONObject?, nowMs: Long): FirebaseUserSession? {
            if (json == null) return null
            val idToken = json.optString("idToken")
            val localId = json.optString("localId")
            if (idToken.isBlank() || localId.isBlank()) return null
            return FirebaseUserSession(
                idToken = idToken,
                localId = localId,
                refreshToken = json.optString("refreshToken"),
                expiresAtEpochMs = SessionRefreshPolicy.expiresAt(nowMs, parseExpiresIn(json.opt("expiresIn"))),
                email = json.optString("email"),
                displayName = json.optString("displayName"),
            )
        }

        /** Secure-token shape: id_token/user_id/refresh_token/expires_in (string seconds). */
        internal fun parseRefreshResponse(json: JSONObject?, nowMs: Long): FirebaseUserSession? {
            if (json == null) return null
            val idToken = json.optString("id_token")
            val localId = json.optString("user_id")
            if (idToken.isBlank() || localId.isBlank()) return null
            return FirebaseUserSession(
                idToken = idToken,
                localId = localId,
                refreshToken = json.optString("refresh_token"),
                expiresAtEpochMs = SessionRefreshPolicy.expiresAt(nowMs, parseExpiresIn(json.opt("expires_in"))),
            )
        }

        /** Firebase sends expiresIn as a string; accept a JSON number too. */
        internal fun parseExpiresIn(raw: Any?): Long = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull() ?: 0L
            else -> 0L
        }
    }
}

internal object AuthValidation {
    fun error(email: String, password: String): String? {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isEmpty()) return "Enter your email address."
        if (!trimmedEmail.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))) {
            return "Enter a valid email address."
        }
        if (password.isEmpty()) return "Enter your password."
        if (password.length < 6) return "Your password must be at least 6 characters."
        return null
    }
}
