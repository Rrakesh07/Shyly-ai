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
        assertEquals("test-refresh-token", result.session?.refreshToken)
        assertTrue((result.session?.expiresAtEpochMs ?: 0L) > System.currentTimeMillis())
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

    @Test fun refreshUsesSecureTokenEndpointWithFormBodyAndParsesSnakeCase() {
        val captured = AtomicReference<okhttp3.Request>()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            captured.set(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(
                    """{"id_token":"fresh-id","user_id":"test-user-id","refresh_token":"rotated","expires_in":"3600"}"""
                        .toResponseBody("application/json".toMediaType()),
                ).build()
        }).build()
        val api = FirebaseAuthApi(
            client, "test-api-key",
            "https://auth.test/v1/".toHttpUrl(), "https://securetoken.test/v1/".toHttpUrl(),
            nowMs = { 1_000_000L },
        )
        val latch = CountDownLatch(1)
        val session = AtomicReference<FirebaseUserSession?>()
        val permanent = AtomicReference<Boolean>()
        api.refresh("old-refresh") { user, _, isPermanent ->
            session.set(user); permanent.set(isPermanent); latch.countDown()
        }
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        val request = requireNotNull(captured.get())
        assertEquals("/v1/token", request.url.encodedPath)
        assertEquals("test-api-key", request.url.queryParameter("key"))
        val buffer = okio.Buffer().also { request.body!!.writeTo(it) }
        val form = buffer.readUtf8()
        assertTrue(form.contains("grant_type=refresh_token"))
        assertTrue(form.contains("refresh_token=old-refresh"))
        assertEquals("fresh-id", session.get()?.idToken)
        assertEquals("rotated", session.get()?.refreshToken)
        assertEquals(1_000_000L + 3_600_000L, session.get()?.expiresAtEpochMs)
        assertEquals(false, permanent.get())
    }

    @Test fun refreshDistinguishesPermanentFromTransientFailure() {
        fun outcome(code: Int, json: String): Boolean {
            val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("Error")
                    .body(json.toResponseBody("application/json".toMediaType())).build()
            }).build()
            val api = FirebaseAuthApi(
                client, "k", "https://auth.test/v1/".toHttpUrl(), "https://securetoken.test/v1/".toHttpUrl(),
            )
            val latch = CountDownLatch(1)
            val permanent = AtomicReference<Boolean>()
            api.refresh("r") { _, _, isPermanent -> permanent.set(isPermanent); latch.countDown() }
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            return permanent.get()
        }
        assertTrue(outcome(400, """{"error":{"message":"TOKEN_EXPIRED"}}"""))
        assertTrue(outcome(400, """{"error":{"message":"INVALID_REFRESH_TOKEN"}}"""))
        assertEquals(false, outcome(500, """{"error":{"message":"INTERNAL"}}"""))
    }

    @Test fun parsesAuthAndRefreshShapesAndExpiryForms() {
        val auth = FirebaseAuthApi.parseAuthResponse(
            JSONObject("""{"idToken":"a","localId":"u","refreshToken":"r","expiresIn":"3600"}"""), 5_000L,
        )
        assertEquals("r", auth?.refreshToken)
        assertEquals(5_000L + 3_600_000L, auth?.expiresAtEpochMs)
        val numeric = FirebaseAuthApi.parseAuthResponse(
            JSONObject("""{"idToken":"a","localId":"u","expiresIn":60}"""), 5_000L,
        )
        assertEquals(65_000L, numeric?.expiresAtEpochMs)
        assertNull(FirebaseAuthApi.parseAuthResponse(JSONObject("""{"idToken":"a"}"""), 0L))
        assertNull(FirebaseAuthApi.parseRefreshResponse(null, 0L))
        assertEquals(0L, FirebaseAuthApi.parseExpiresIn("soon"))
        assertEquals(0L, FirebaseAuthApi.parseExpiresIn(null))
    }

    @Test fun refreshPolicyRefreshesNearExpiryAndUnknownExpiry() {
        val expiry = 10_000_000L
        assertEquals(false, SessionRefreshPolicy.needsRefresh(expiry, expiry - 600_000L))
        assertTrue(SessionRefreshPolicy.needsRefresh(expiry, expiry - 60_000L))
        assertTrue(SessionRefreshPolicy.needsRefresh(expiry, expiry + 1L))
        assertTrue(SessionRefreshPolicy.needsRefresh(0L, 123L))
        assertEquals(0L, SessionRefreshPolicy.refreshDelayMs(expiry, expiry))
        assertEquals(300_000L, SessionRefreshPolicy.refreshDelayMs(expiry, expiry - 600_000L))
    }

    private companion object {
        const val SUCCESS =
            """{"idToken":"test-id-token","localId":"test-user-id","refreshToken":"test-refresh-token","expiresIn":"3600"}"""
    }
}
