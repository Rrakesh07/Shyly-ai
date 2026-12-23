package ai.shyly.assistant.live

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the user's own Gemini Live API key on-device.
 *
 * androidx security-crypto is not a project dependency, so this follows the
 * existing SecureSessionStore pattern: an AES-256-GCM key generated inside
 * AndroidKeyStore (non-exportable) encrypts the API key; only
 * Base64(iv || ciphertext) sits in a dedicated private preferences file.
 * The key value is never logged.
 */
class LiveKeyStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Encrypts and persists [key]. Blank keys are rejected. */
    fun store(key: String): Boolean {
        val trimmed = key.trim()
        if (trimmed.isBlank()) return false
        if (storeOnce(trimmed)) return true
        // Key may have been invalidated (lock-screen change): destroy the old
        // ciphertext + key and retry once with a fresh key.
        clear()
        return storeOnce(trimmed)
    }

    private fun storeOnce(key: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(createIfMissing = true))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(key.toByteArray(Charsets.UTF_8))
        val blob = ByteArray(1 + iv.size + ciphertext.size)
        blob[0] = iv.size.toByte()
        iv.copyInto(blob, 1)
        ciphertext.copyInto(blob, 1 + iv.size)
        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(blob, Base64.NO_WRAP))
            .commit()
    }.getOrDefault(false)

    /** Returns the decrypted key, or null if none is stored/readable. */
    fun load(): String? {
        val loaded = loadOnce()
        if (loaded == null && prefs.contains(KEY_CIPHERTEXT)) {
            // Undecryptable ciphertext can never become readable; clear it so
            // the user can save a fresh key instead of failing forever.
            clear()
        }
        return loaded
    }

    private fun loadOnce(): String? = runCatching {
        val encoded = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val blob = Base64.decode(encoded, Base64.NO_WRAP)
        if (blob.size < 2) return null
        val ivLength = blob[0].toInt()
        if (ivLength <= 0 || blob.size <= 1 + ivLength) return null
        val iv = blob.copyOfRange(1, 1 + ivLength)
        val ciphertext = blob.copyOfRange(1 + ivLength, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(createIfMissing = false),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        String(cipher.doFinal(ciphertext), Charsets.UTF_8).ifBlank { null }
    }.getOrNull()

    fun has(): Boolean = prefs.contains(KEY_CIPHERTEXT)

    /** Removes the stored key and destroys the Keystore entry. */
    fun clear() {
        runCatching { prefs.edit().remove(KEY_CIPHERTEXT).commit() }
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun secretKey(createIfMissing: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        check(createIfMissing) { "Live key encryption key is missing" }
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
        const val PREFS_NAME = "shyly_live_key"
        const val KEY_CIPHERTEXT = "gemini_live_key_ciphertext_v1"
        const val KEY_ALIAS = "shyly_live_key_aes_gcm_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
