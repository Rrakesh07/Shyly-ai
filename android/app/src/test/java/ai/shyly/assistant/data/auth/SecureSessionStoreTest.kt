package ai.shyly.assistant.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Keystore encryption itself needs a device; the payload codec that
 * rides inside the ciphertext is pure and covered here.
 */
class SecureSessionStoreTest {
    @Test
    fun payloadRoundTripsSessionFields() {
        val session = StoredSession(
            email = "person@example.test",
            localId = "test-user-id",
            idToken = "test-id-token",
            refreshToken = "test-refresh-token",
            expiresAtEpochMs = 1_700_000_000_000L,
        )
        assertEquals(session, SessionPayloadCodec.decode(SessionPayloadCodec.encode(session)))
    }

    @Test
    fun incompleteOrCorruptPayloadsAreRejected() {
        assertNull(SessionPayloadCodec.decode(null))
        assertNull(SessionPayloadCodec.decode("not json"))
        assertNull(SessionPayloadCodec.decode("{}"))
        // No refresh token means no restorable session.
        assertNull(
            SessionPayloadCodec.decode(
                """{"email":"person@example.test","localId":"u","idToken":"t"}""",
            ),
        )
    }
}
