package ai.shyly.assistant.language

/**
 * Languages SHYLY AI is designed to converse in.
 *
 * Detection is intentionally conservative: only script evidence that is
 * unambiguous on a phone keyboard is trusted without a server round-trip.
 * Devanagari is shared by Hindi and Nepali, so Roman/word evidence is used
 * to disambiguate, and [resolvePreferred] falls back to the user's saved
 * preference whenever the evidence is inconclusive.
 */
internal enum class AssistantLanguage(val tag: String, val displayName: String) {
    ENGLISH("en", "English"),
    HINDI("hi", "Hindi"),
    NEPALI("ne", "Nepali"),
    UNKNOWN("", "Unknown");

    companion object {
        fun fromTag(tag: String?): AssistantLanguage {
            val primary = tag?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')?.substringBefore('@') ?: return UNKNOWN
            return entries.firstOrNull { it.tag == primary } ?: UNKNOWN
        }

        /** Picks the best supported language from a device-provided tag list. */
        fun bestMatch(tags: List<String>): AssistantLanguage {
            for (tag in tags) {
                val match = fromTag(tag)
                if (match != UNKNOWN) return match
            }
            return UNKNOWN
        }
    }
}

internal object LanguageDetector {
    // Distinctive Nepali words (Roman and Devanagari) that rarely appear in
    // Hindi text. Kept deliberately small and high-precision.
    // Only distinctive words are scored. Short function words shared by
    // Hindi and Nepali (ka/ki/ke/ko, का/की/के/को…) are deliberately excluded.
    private val nepaliHints = setOf(
        "cha", "chha", "huncha", "hunchha", "gardaina", "garchhu", "chahinchha",
        "malai", "timilai", "tapailai", "kasto", "kina", "kati",
        "aaja", "bholi", "ahile", "thaha",
        "गर", "गर्न", "गर्ने", "छैन", "छैन्", "हुन्छ", "भयो", "गर्छु", "थाहा",
        "मलाई", "तिमीलाई", "तपाईंलाई", "कस्तो", "किन", "कति",
        "आज", "भोलि", "अहिले", "खाना", "पानी",
    )
    private val hindiHints = setOf(
        "hai", "hain", "hoon", "hoo", "kya", "kaise", "kyun", "kyon", "kab",
        "kahan", "kitna", "kitne", "mujhe", "tumhe", "aapko", "nahi", "nahin",
        "chahiye",
        "है", "हैं", "हूँ", "क्या", "कैसे", "क्यों", "कब", "कहाँ", "कितना",
        "मुझे", "तुम्हें", "आपको", "नहीं", "चाहिए",
    )

    fun detect(text: String): AssistantLanguage {
        if (text.isBlank()) return AssistantLanguage.UNKNOWN
        var devanagari = 0
        var latinLetters = 0
        for (ch in text) {
            when {
                ch.code in 0x0900..0x097F -> devanagari++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latinLetters++
            }
        }
        val lower = text.lowercase()
        // \\p{L} excludes Devanagari combining marks (matras/virama), which
        // would shatter Hindi/Nepali words; \\p{M} keeps them attached.
        val words = lower.split(Regex("[^\\p{L}\\p{M}']+")).filter { it.isNotEmpty() }.toSet()
        val nepaliScore = words.count { it in nepaliHints }
        val hindiScore = words.count { it in hindiHints }

        return when {
            devanagari >= 2 && devanagari >= latinLetters -> when {
                nepaliScore > hindiScore -> AssistantLanguage.NEPALI
                hindiScore > nepaliScore -> AssistantLanguage.HINDI
                else -> AssistantLanguage.UNKNOWN
            }
            latinLetters >= 2 -> when {
                nepaliScore > hindiScore -> AssistantLanguage.NEPALI
                hindiScore > nepaliScore && nepaliScore == 0 -> AssistantLanguage.HINDI
                nepaliScore == 0 && hindiScore == 0 -> AssistantLanguage.ENGLISH
                hindiScore > nepaliScore -> AssistantLanguage.HINDI
                else -> AssistantLanguage.ENGLISH
            }
            else -> AssistantLanguage.UNKNOWN
        }
    }

    /** Saved preference wins unless detection is confident and different. */
    fun resolvePreferred(preferred: AssistantLanguage, detected: AssistantLanguage): AssistantLanguage =
        if (detected != AssistantLanguage.UNKNOWN) detected else preferred

    /**
     * System-style instruction telling the model which language to answer in.
     * Empty when nothing is known, so the model mirrors the user naturally.
     */
    fun replyInstruction(language: AssistantLanguage): String = when (language) {
        AssistantLanguage.ENGLISH -> "Respond in English."
        AssistantLanguage.HINDI -> "Respond in Hindi (हिन्दी). Match the script the user used."
        AssistantLanguage.NEPALI -> "Respond in Nepali (नेपाली). Match the script the user used."
        AssistantLanguage.UNKNOWN -> ""
    }
}
