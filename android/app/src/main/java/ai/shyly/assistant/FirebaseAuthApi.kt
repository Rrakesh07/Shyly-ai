package ai.shyly.assistant

import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

internal data class FirebaseUserSession(val idToken: String, val localId: String)

internal class FirebaseAuthApi(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val baseUrl: HttpUrl = IDENTITY_TOOLKIT_URL.toHttpUrl(),
) {
    fun signIn(email: String, password: String, callback: (FirebaseUserSession?, String?) -> Unit): Call =
        authenticate("accounts:signInWithPassword", email, password, callback)

    fun signUp(email: String, password: String, callback: (FirebaseUserSession?, String?) -> Unit): Call =
        authenticate("accounts:signUp", email, password, callback)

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
                            val idToken = json?.optString("idToken").orEmpty()
                            val localId = json?.optString("localId").orEmpty()
                            if (idToken.isBlank() || localId.isBlank()) {
                                null to "Firebase returned an incomplete authentication response. Please try again."
                            } else {
                                FirebaseUserSession(idToken, localId) to null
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

    private companion object {
        const val IDENTITY_TOOLKIT_URL = "https://identitytoolkit.googleapis.com/v1/"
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
