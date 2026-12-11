package ai.shyly.assistant

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class FirebaseAuthApiTest {
    @Test fun signUpUsesIdentityToolkitSignUpAndReturnsSession() {
        val result = makeRequest(signUp = true)

        assertEquals("/v1/accounts:signUp", result.request.url.encodedPath)
        assertEquals("test-api-key", result.request.url.queryParameter("key"))
        assertEquals("person@example.test", result.body.getString("email"))
        assertEquals("password123", result.body.getString("password"))
        assertTrue(result.body.getBoolean("returnSecureToken"))
        assertEquals("test-id-token", result.session?.idToken)
        assertEquals("test-user-id", result.session?.localId)
        assertNull(result.error)
    }

    @Test fun signInKeepsIdentityToolkitPasswordEndpoint() {
        val result = makeRequest(signUp = false)

        assertEquals("/v1/accounts:signInWithPassword", result.request.url.encodedPath)
        assertEquals("person@example.test", result.body.getString("email"))
        assertNotNull(result.session)
        assertNull(result.error)
    }

    @Test fun signUpTurnsExistingEmailErrorIntoReadableMessage() {
        val result = makeRequest(signUp = true, responseCode = 400, responseJson = """{"error":{"message":"EMAIL_EXISTS"}}""")
        assertNull(result.session)
        assertEquals("An account with this email already exists. Sign in instead.", result.error)
    }

    @Test fun signUpRecognizesFirebaseWeakPasswordDetailSuffix() {
        val result = makeRequest(signUp = true, responseCode = 400,
            responseJson = """{"error":{"message":"WEAK_PASSWORD : Password should be at least 6 characters"}}""")
        assertEquals("Choose a stronger password with at least 6 characters.", result.error)
    }

    @Test fun validatesEmailAndPasswordBeforeRequest() {
        assertEquals("Enter your email address.", AuthValidation.error("  ", "password123"))
        assertEquals("Enter a valid email address.", AuthValidation.error("not-an-email", "password123"))
        assertEquals("Enter your password.", AuthValidation.error("person@example.test", ""))
        assertEquals("Your password must be at least 6 characters.", AuthValidation.error("person@example.test", "12345"))
        assertNull(AuthValidation.error(" person@example.test ", "password123"))
    }

    private fun makeRequest(signUp: Boolean, responseCode: Int = 200, responseJson: String = SUCCESS): AuthResult {
        val capturedRequest = AtomicReference<okhttp3.Request>()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            capturedRequest.set(chain.request())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(responseCode)
                .message(if (responseCode == 200) "OK" else "Bad Request")
                .body(responseJson.toResponseBody("application/json".toMediaType()))
                .build()
        }).build()
        val api = FirebaseAuthApi(client, "test-api-key", "https://auth.test/v1/".toHttpUrl())
        val latch = CountDownLatch(1)
        val session = AtomicReference<FirebaseUserSession?>()
        val error = AtomicReference<String?>()
        if (signUp) {
            api.signUp(" person@example.test ", "password123") { user, message ->
                session.set(user); error.set(message); latch.countDown()
            }
        } else {
            api.signIn(" person@example.test ", "password123") { user, message ->
                session.set(user); error.set(message); latch.countDown()
            }
        }
        assertTrue("Firebase auth callback timed out", latch.await(3, TimeUnit.SECONDS))
        val request = requireNotNull(capturedRequest.get())
        val requestBuffer = okio.Buffer().also { request.body!!.writeTo(it) }
        return AuthResult(request, JSONObject(requestBuffer.readUtf8()), session.get(), error.get())
    }

    private data class AuthResult(
        val request: okhttp3.Request,
        val body: JSONObject,
        val session: FirebaseUserSession?,
        val error: String?,
    )

    private companion object {
        const val SUCCESS = """{"idToken":"test-id-token","localId":"test-user-id"}"""
    }
}
