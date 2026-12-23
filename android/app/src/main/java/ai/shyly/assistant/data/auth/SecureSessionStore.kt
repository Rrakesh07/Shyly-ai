package ai.shyly.assistant.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The persisted part of a Firebase session. The refresh token (and the
 * current ID token, so an unexpired session can restore without a network
 * round-trip) only ever exist on disk inside the AES-GCM ciphertext written
 * by [SecureSessionStore]; email/localId ride inside the same ciphertext,
 * never in plain preferences.
 */
internal data class StoredSession(
    val email: String,
    val localId: String,
    val idToken: String,
    val refreshToken: String,
    val expiresAtEpochMs: Long,
)

/** Pure JSON codec for the session payload, unit-testable without Android. */
internal object SessionPayloadCodec {
    fun encode(session: StoredSession): String = JSONObject()
        .put("email", session.email)
        .put("localId", session.localId)
        .put("idToken", session.idToken)
        .put("refreshToken", session.refreshToken)
        .put("expiresAtEpochMs", session.expiresAtEpochMs)
        .toString()

    fun decode(raw: String?): StoredSession? = runCatching {
        val json = JSONObject(raw ?: return null)
        val email = json.optString("email")
        val localId = json.optString("localId")
        val refreshToken = json.optString("refreshToken")
        if (email.isBlank() || localId.isBlank() || refreshToken.isBlank()) return null
        StoredSession(
            email = email,
            localId = localId,
            idToken = json.optString("idToken"),
            refreshToken = refreshToken,
            expiresAtEpochMs = json.optLong("expiresAtEpochMs", 0L),
        )
    }.getOrNull()
}

/**
 * Keystore-backed encrypted session storage with no extra dependencies:
 * an AES-256-GCM key generated inside AndroidKeyStore (non-exportable)
 * encrypts the session JSON; only Base64(iv || ciphertext) is stored in a
 * dedicated preferences file. Sign-out removes the ciphertext and deletes
 * the key, so the refresh token is unrecoverable afterwards.
 */
internal class SecureSessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Synchronous commit: a session that only reached apply() could be lost on process death. */
    fun save(session: StoredSession): Boolean {
        if (saveOnce(session)) return true
        // Key may have been invalidated (lock-screen/biometric change):
        // destroy ciphertext + key and retry once with a fresh key instead
        // of failing silently on every restart forever.
        clear()
        return saveOnce(session)
    }

    private fun saveOnce(session: StoredSession): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(createIfMissing = true))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(SessionPayloadCodec.encode(session).toByteArray(Charsets.UTF_8))
        val blob = ByteArray(1 + iv.size + ciphertext.size)
        blob[0] = iv.size.toByte()
        iv.copyInto(blob, 1)
        ciphertext.copyInto(blob, 1 + iv.size)
        prefs.edit().putString(KEY_CIPHERTEXT, Base64.encodeToString(blob, Base64.NO_WRAP)).commit()
    }.getOrDefault(false)

    fun load(): StoredSession? {
        val loaded = loadOnce()
        if (loaded == null && prefs.contains(KEY_CIPHERTEXT)) {
            // Undecryptable ciphertext (invalidated key / corruption) can
            // never become readable again; clear it so the next sign-in
            // persists with a fresh key.
            clear()
        }
        return loaded
    }

    private fun loadOnce(): StoredSession? = runCatching {
        val encoded = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val blob = Base64.decode(encoded, Base64.NO_WRAP)
        if (blob.size < 2) return null
        val ivLength = blob[0].toInt()
        if (ivLength <= 0 || blob.size <= 1 + ivLength) return null
        val iv = blob.copyOfRange(1, 1 + ivLength)
        val ciphertext = blob.copyOfRange(1 + ivLength, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(createIfMissing = false), GCMParameterSpec(GCM_TAG_BITS, iv))
        SessionPayloadCodec.decode(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
    }.getOrNull()

    /** Removes the ciphertext durably and destroys the key (AUTH-2). */
    fun clear() {
        runCatching { prefs.edit().remove(KEY_CIPHERTEXT).commit() }
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun secretKey(createIfMissing: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        check(createIfMissing) { "Session key is missing" }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "shyly_secure_session"
        const val KEY_CIPHERTEXT = "session_ciphertext_v1"
        const val KEY_ALIAS = "shyly_session_aes_gcm_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
