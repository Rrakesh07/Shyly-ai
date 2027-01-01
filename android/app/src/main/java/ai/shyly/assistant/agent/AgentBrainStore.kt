package ai.shyly.assistant.agent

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
 * Optional OpenRouter brain settings for the Shyly Agent loop (5.1).
 *
 * Rakesh's pasted Agent code read url/model/key from plain preferences.
 * In Shyly the key is encrypted with an AndroidKeyStore AES-256-GCM key
 * (same pattern as LiveKeyStore) and never logged; url/model are not
 * secrets and live in plain private preferences. When no key/model is
 * saved, the loop uses the existing Gemini gateway instead.
 */
internal class AgentBrainStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var url: String
        get() = prefs.getString(KEY_URL, DEFAULT_URL).orEmpty().ifBlank { DEFAULT_URL }
        set(value) {
            prefs.edit().putString(KEY_URL, value.trim().ifBlank { DEFAULT_URL }).apply()
        }

    var model: String
        get() = prefs.getString(KEY_MODEL, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_MODEL, value.trim()).apply()
        }

    var useOpenRouter: Boolean
        get() = prefs.getBoolean(KEY_USE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_USE, value).apply()
        }

    /** True only when the user opted in AND model + key are present. */
    fun openRouterReady(): Boolean = useOpenRouter && model.isNotBlank() && hasKey()

    fun storeKey(key: String): Boolean {
        val trimmed = key.trim()
        if (trimmed.isBlank()) return false
        if (storeOnce(trimmed)) return true
        clearKey()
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

    fun loadKey(): String? {
        val loaded = loadOnce()
        if (loaded == null && prefs.contains(KEY_CIPHERTEXT)) clearKey()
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

    fun hasKey(): Boolean = prefs.contains(KEY_CIPHERTEXT)

    fun clearKey() {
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
        check(createIfMissing) { "Agent brain encryption key is missing" }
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

    companion object {
        const val DEFAULT_URL = "https://openrouter.ai/api/v1/chat/completions"
        private const val PREFS_NAME = "shyly_agent_brain"
        private const val KEY_URL = "agent_brain_url"
        private const val KEY_MODEL = "agent_brain_model"
        private const val KEY_USE = "agent_brain_use_openrouter"
        private const val KEY_CIPHERTEXT = "agent_brain_key_ciphertext_v1"
        private const val KEY_ALIAS = "shyly_agent_brain_aes_gcm_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
