package ai.shyly.assistant.tools

import ai.shyly.assistant.GatewayTransport
import ai.shyly.assistant.readStream
import ai.shyly.assistant.GatewayEvent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal interface TranslationClient {
    data class TranslationResult(
        val translatedText: String,
        val detectedSourceLanguage: String?,
        val sourceLanguage: String,
        val targetLanguage: String,
    )

    fun translate(text: String, sourceLanguage: String, targetLanguage: String): Result<TranslationResult>
}

/**
 * Translates via the existing SHYLY gateway (/v1/chat), reusing the shared
 * gateway transport (endpoint config, auth header, NDJSON parsing). No separate
 * API key, no second HTTP/auth stack, and no hardcoded endpoint.
 */
internal class GatewayTranslationClient(
    private val endpoint: String,
    private val tokenProvider: () -> String?,
    private val client: OkHttpClient,
) : TranslationClient {

    override fun translate(
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): Result<TranslationClient.TranslationResult> = runCatching {
        val token = tokenProvider()?.trim().orEmpty()
        if (token.isBlank()) throw IllegalStateException("Sign-in is required for translation.")
        val url = endpoint.trim()
        if (url.isBlank()) throw IllegalStateException("Translation is not available right now.")

        val sourceLabel = languageLabel(sourceLanguage)
        val targetLabel = languageLabel(targetLanguage)
        val detect = sourceLanguage == "auto"
        val system = buildString {
            append("You are a translation engine. ")
            append("Translate the user's text")
            if (detect) append(" to $targetLabel. Detect the source language.")
            else append(" from $sourceLabel to $targetLabel.")
            append(" Preserve meaning, names, numbers, dates, and technical terms where possible.")
            append(" Return ONLY valid JSON with keys: translatedText (string), detectedSourceLanguage (string, one of en/hi/ne/unknown).")
            append(" No markdown, no explanation.")
        }
        val user = "Target language: $targetLanguage\n" +
            (if (detect) "Source language: auto-detect\n" else "Source language: $sourceLanguage\n") +
            "Text:\n$text"

        val payload = JSONObject().apply {
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "user").put("content", "$system\n\n$user"))
            })
        }

        val request = GatewayTransport.postNdjson(
            endpoint = url,
            token = token,
            body = payload.toString().toRequestBody(JSON_MEDIA),
        )

        val raw = client.newBuilder()
            .callTimeout(40, java.util.concurrent.TimeUnit.SECONDS)
            .build().newCall(request).execute().use { resp ->
            val source = resp.body?.source()
                ?: throw IOException("Empty translation response.")
            if (!resp.isSuccessful) {
                // Drain nothing sensitive into logs; map status only.
                runCatching { source.skip(Long.MAX_VALUE) }
                throw IllegalStateException(httpError(resp.code))
            }
            collectNdjsonText(source)
        }
        if (raw.isBlank()) throw IllegalStateException("Empty translation response.")

        val parsed = parseTranslationJson(raw)
        val translated = parsed?.first?.trim().orEmpty().ifBlank { raw.trim() }
        val detected = parsed?.second?.let { normalizeLang(it) } ?: if (!detect) sourceLanguage else "unknown"
        if (translated.isBlank()) throw IllegalStateException("Empty translation response.")
        if (translated.length > MAX_OUTPUT_CHARS) throw IllegalStateException("Translation response too large.")

        TranslationClient.TranslationResult(
            translatedText = translated.take(MAX_OUTPUT_CHARS),
            detectedSourceLanguage = detected,
            sourceLanguage = if (detect) detected else sourceLanguage,
            targetLanguage = targetLanguage,
        )
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        const val MAX_OUTPUT_CHARS = 4000

        fun languageLabel(code: String): String = when (normalizeLang(code)) {
            "en" -> "English"
            "hi" -> "Hindi"
            "ne" -> "Nepali"
            "auto" -> "the detected source language"
            else -> code
        }

        fun normalizeLang(code: String): String = code.trim().lowercase()

        /** Collects delta text from a gateway NDJSON stream using the shared parser. */
        fun collectNdjsonText(source: okio.BufferedSource): String {
            val out = StringBuilder()
            readStream(source) { event ->
                when (event) {
                    is GatewayEvent.Delta -> out.append(event.text)
                    is GatewayEvent.ToolCall -> {
                        // Translation expects text, not a tool call; treat as failure.
                        throw IOException("Unexpected translation response.")
                    }
                    GatewayEvent.Done -> Unit
                }
            }
            return out.toString()
        }

        private fun httpError(code: Int): String = when (code) {
            401, 403 -> "Translation is not available right now."
            408 -> "Translation request timed out."
            429 -> "Translation is temporarily unavailable."
            in 500..599 -> "Translation is temporarily unavailable."
            else -> "Translation request failed."
        }

        fun parseTranslationJson(raw: String): Pair<String?, String?>? {
            val candidate = extractJsonObject(raw) ?: return null
            val obj = try { JSONObject(candidate) } catch (_: Exception) { return null }
            val text = obj.optString("translatedText").ifBlank { obj.optString("translation").ifBlank { null } }
            val detected = obj.optString("detectedSourceLanguage").ifBlank { obj.optString("detectedLanguage").ifBlank { null } }
            if (text == null && detected == null) return null
            return text to detected
        }

        fun extractJsonObject(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) return trimmed.substring(start, end + 1)
            return null
        }
    }
}
