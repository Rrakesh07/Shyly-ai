package ai.shyly.assistant.voice

import java.util.Locale

/**
 * BCP-47-aware helpers for speech languages. The UI stores compact tags such
 * as "hi" or "ne", while Android speech engines usually report region-qualified
 * tags such as "hi-IN" or "ne-NP". Matching by primary language bridges the two
 * without claiming support for a language the engine did not report.
 */
internal object SpeechLanguageMatcher {
    fun normalizeTag(tag: String): String =
        tag.trim().replace('_', '-').lowercase(Locale.ROOT)

    fun primaryLanguage(tag: String): String =
        normalizeTag(tag).substringBefore('-').substringBefore('@')

    fun matchesLanguage(candidateTag: String, requestedTag: String): Boolean {
        val candidate = normalizeTag(candidateTag)
        val requested = normalizeTag(requestedTag)
        if (candidate.isEmpty() || requested.isEmpty()) return false
        if (candidate == requested) return true
        val requestedPrimary = primaryLanguage(requested)
        return requestedPrimary.isNotEmpty() && primaryLanguage(candidate) == requestedPrimary
    }

    /** True for a blank selection (device default) or when any reported tag matches. */
    fun isLanguageSupported(requestedTag: String, supportedTags: Collection<String>): Boolean =
        requestedTag.isBlank() || supportedTags.any { matchesLanguage(it, requestedTag) }

    /**
     * Chooses an installed TTS voice deterministically:
     * 1. an explicitly selected voice name;
     * 2. an exact locale match for the requested/UI language tag;
     * 3. a voice with the same primary language (preferring the device default
     *    region, then a language-only voice, then alphabetical order);
     * 4. the same steps for the device default locale.
     *
     * Returns null when the engine reported no voices, in which case callers
     * leave Android's own default voice in control.
     */
    fun selectVoice(
        voices: List<VoiceChoice>,
        preferredName: String,
        preferredLanguageTag: String,
        defaultLanguageTag: String,
    ): VoiceChoice? {
        if (voices.isEmpty()) return null
        if (preferredName.isNotBlank()) {
            voices.firstOrNull { it.name == preferredName }?.let { return it }
        }
        fun forLanguage(tag: String): VoiceChoice? {
            if (normalizeTag(tag).isEmpty()) return null
            val exact = voices.firstOrNull { normalizeTag(it.languageTag) == normalizeTag(tag) }
            if (exact != null) return exact
            val primary = primaryLanguage(tag)
            if (primary.isEmpty()) return null
            val sameLanguage = voices.filter { primaryLanguage(it.languageTag) == primary }
            if (sameLanguage.isEmpty()) return null
            val normalizedDefault = normalizeTag(defaultLanguageTag)
            return sameLanguage.firstOrNull { normalizeTag(it.languageTag) == normalizedDefault }
                ?: sameLanguage.firstOrNull { !normalizeTag(it.languageTag).contains('-') }
                ?: sameLanguage.minWithOrNull(
                    compareBy<VoiceChoice>({ normalizeTag(it.languageTag) }, { it.name }),
                )
        }
        return forLanguage(preferredLanguageTag) ?: forLanguage(defaultLanguageTag)
    }
}
