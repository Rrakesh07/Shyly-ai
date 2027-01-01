package ai.shyly.assistant

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class SocialProvider(val label: String, val firebaseId: String) {
    GOOGLE("Google", "google.com"),
    GITHUB("GitHub", "github.com"),
    FACEBOOK("Facebook", "facebook.com"),
}

/** Pure, unit-testable social-auth decisions. No secrets live here:
 *  the public Google Web client ID is baked into BuildConfig as the
 *  default (build env can override it); GitHub/Facebook client IDs come
 *  from the build environment and stay empty until enabled
 *  (see docs/SOCIAL_LOGIN.md). */
internal object SocialAuthPolicy {
    fun isConfigured(provider: SocialProvider): Boolean = when (provider) {
        SocialProvider.GOOGLE -> BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()
        SocialProvider.GITHUB -> BuildConfig.GITHUB_CLIENT_ID.isNotBlank()
        SocialProvider.FACEBOOK -> BuildConfig.FACEBOOK_APP_ID.isNotBlank()
    }

    fun setupMessage(provider: SocialProvider): String =
        "${provider.label} sign-in needs setup. Email sign-in works now."

    /** Exact owner steps to switch a provider on; shown in the setup sheet. */
    fun setupSteps(provider: SocialProvider): List<String> = when (provider) {
        SocialProvider.GOOGLE -> listOf(
            "Firebase Console > Authentication > Sign-in method > enable Google.",
            "Add the app SHA-1 fingerprint in Firebase project settings.",
            "Put the Google Web client ID in the build, then install the new build.",
        )
        SocialProvider.GITHUB -> listOf(
            "Firebase Console > Authentication > Sign-in method > enable GitHub.",
            "Create a GitHub OAuth app and enable Device Flow on it.",
            "Put the GitHub client ID in the build, then install the new build.",
        )
        SocialProvider.FACEBOOK -> listOf(
            "Firebase Console > Authentication > Sign-in method > enable Facebook.",
            "Create a Facebook app with Android platform and the shyly://auth/facebook redirect.",
            "Put the Facebook app ID in the build, then install the new build.",
        )
    }

    fun postBody(provider: SocialProvider, credential: String): String {
        val key = if (provider == SocialProvider.GOOGLE) "id_token" else "access_token"
        return "$key=${URLEncoder.encode(credential, "UTF-8")}&providerId=${provider.firebaseId}"
    }

    fun readableError(provider: SocialProvider, rawCode: String): String =
        when (rawCode.substringBefore(':').trim()) {
            "OPERATION_NOT_ALLOWED" ->
                "${provider.label} sign-in isn't enabled in Firebase yet. Enable it in Firebase Console > Authentication > Sign-in method."
            "INVALID_IDP_RESPONSE", "INVALID_CREDENTIAL" ->
                "${provider.label} sign-in was rejected. Please try again."
            "ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" ->
                "An account already exists with this email using a different sign-in method. Sign in with email first."
            "USER_DISABLED" -> "This account has been disabled. Contact support for help."
            "TOO_MANY_ATTEMPTS_TRY_LATER" -> "Too many attempts. Wait a little while and try again."
            else -> "${provider.label} sign-in failed. Please try again."
        }

    /** Facebook OAuth dialog (implicit token) returning to shyly://auth/facebook. */
    fun facebookAuthUrl(appId: String): String =
        "https://www.facebook.com/v21.0/dialog/oauth?client_id=$appId" +
            "&redirect_uri=${URLEncoder.encode("shyly://auth/facebook", "UTF-8")}" +
            "&response_type=token&scope=email,public_profile"

    /** Extract access_token from shyly://auth/facebook#access_token=... */
    fun facebookTokenFrom(uri: Uri?): String? {
        if (uri == null || uri.scheme != "shyly" || uri.host != "auth") return null
        val fragment = uri.fragment ?: return uri.getQueryParameter("access_token")
        return fragment.split('&').firstNotNullOfOrNull { part ->
            val kv = part.split('=', limit = 2)
            if (kv.size == 2 && kv[0] == "access_token") Uri.decode(kv[1]) else null
        }
    }
}

/**
 * Runs provider flows and returns a credential for Firebase signInWithIdp,
 * or a user-safe error. Never fakes success: missing config, cancellation
 * and provider rejection all come back as honest errors.
 */
internal class SocialAuthController(private val activity: Activity) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    suspend fun googleIdToken(): Result<String> {
        if (!SocialAuthPolicy.isConfigured(SocialProvider.GOOGLE)) {
            return Result.failure(IllegalStateException(SocialAuthPolicy.setupMessage(SocialProvider.GOOGLE)))
        }
        return try {
            val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val result = CredentialManager.create(activity).getCredential(activity, request)
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                Result.success(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                Result.failure(IllegalStateException("Google sign-in returned an unexpected credential."))
            }
        } catch (e: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Google sign-in cancelled."))
        } catch (e: NoCredentialException) {
            Result.failure(IllegalStateException("No Google account is available on this phone. Add one in Android Settings, then try again."))
        } catch (e: GetCredentialException) {
            Result.failure(IllegalStateException("Google sign-in failed. Check the Google provider and SHA-1 fingerprint in Firebase, then try again."))
        }
    }

    /**
     * GitHub device flow: no client secret needed in the app. Opens the
     * verification page, shows the user code via [onUserCode], polls for
     * the access token. Requires "Enable Device Flow" on the GitHub OAuth app.
     */
    suspend fun githubAccessToken(onUserCode: (String) -> Unit): Result<String> {
        if (!SocialAuthPolicy.isConfigured(SocialProvider.GITHUB)) {
            return Result.failure(IllegalStateException(SocialAuthPolicy.setupMessage(SocialProvider.GITHUB)))
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val device = postForm(
                    "https://github.com/login/device/code",
                    mapOf("client_id" to BuildConfig.GITHUB_CLIENT_ID, "scope" to "read:user user:email"),
                )
                val deviceCode = device.getString("device_code")
                val userCode = device.getString("user_code")
                val verifyUri = device.optString("verification_uri", "https://github.com/login/device")
                var intervalMs = device.optLong("interval", 5L) * 1000L
                val expiresAt = System.currentTimeMillis() + device.optLong("expires_in", 900L) * 1000L
                withContext(Dispatchers.Main) {
                    onUserCode(userCode)
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(verifyUri)))
                }
                while (System.currentTimeMillis() < expiresAt) {
                    delay(intervalMs)
                    val token = postForm(
                        "https://github.com/login/oauth/access_token",
                        mapOf(
                            "client_id" to BuildConfig.GITHUB_CLIENT_ID,
                            "device_code" to deviceCode,
                            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                        ),
                    )
                    val access = token.optString("access_token")
                    if (access.isNotBlank()) return@runCatching access
                    when (token.optString("error")) {
                        "authorization_pending" -> Unit
                        "slow_down" -> intervalMs += 5000L
                        "expired_token" -> error("GitHub code expired. Tap GitHub again for a new code.")
                        "access_denied" -> error("GitHub sign-in was denied.")
                        else -> error("GitHub sign-in failed. Please try again.")
                    }
                }
                error("GitHub sign-in timed out. Please try again.")
            }
        }
    }

    /** Opens Facebook login in the browser; result returns via deep link. */
    fun startFacebook(): Result<Unit> {
        if (!SocialAuthPolicy.isConfigured(SocialProvider.FACEBOOK)) {
            return Result.failure(IllegalStateException(SocialAuthPolicy.setupMessage(SocialProvider.FACEBOOK)))
        }
        activity.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(SocialAuthPolicy.facebookAuthUrl(BuildConfig.FACEBOOK_APP_ID))),
        )
        return Result.success(Unit)
    }

    private fun postForm(url: String, fields: Map<String, String>): JSONObject {
        val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        val request = Request.Builder().url(url).post(body)
            .header("Accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            return runCatching { JSONObject(text) }.getOrElse {
                error("Couldn't read the sign-in response. Please try again.")
            }
        }
    }

    companion object {
        fun from(context: Context): SocialAuthController? =
            (context as? Activity)?.let { SocialAuthController(it) }
    }
}
