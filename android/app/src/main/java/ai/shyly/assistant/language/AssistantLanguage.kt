package ai.shyly.assistant.language

/**
 * Languages SHYLY AI is designed to converse in.
 *
 * Detection is intentionally conservative: only script evidence that is
 * unambiguous on a phone keyboard is trusted without a server round-trip.
 * Devanagari is shared by Hindi and Nepali, so Roman/word evidence is used
 * to disambiguate. An explicit saved preference is sticky (see
 * [resolvePreferred]); detection decides only in Auto mode.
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
    // Words shared with Hindi (आज/aaja, खाना, पानी) are deliberately
    // excluded: Hindi "खाना खाया?" must not read as Nepali.
    private val nepaliHints = setOf(
        "cha", "chha", "chhu", "chhan", "huncha", "hunchha", "hunuhunchha",
        "gardaina", "garchhu", "garchha", "gardai", "garnuhos", "chahinchha",
        "malai", "timilai", "tapailai", "kasto", "kina", "kati",
        "bholi", "ahile", "thaha", "mero", "timro", "tapaiko", "hamro",
        "bhannuhos", "dinuhos",
        "छ", "छु", "छन्", "हो", "हुनुहुन्छ", "गर्न", "गर्ने", "गर्नुहोस्",
        "छैन", "छैन्", "हुन्छ", "भयो", "गर्छु", "गर्छ", "गर्दै", "थाहा",
        "मलाई", "तिमीलाई", "तपाईंलाई", "कस्तो", "किन", "कति",
        "भोलि", "अहिले", "मेरो", "तिम्रो", "तपाईंको", "हाम्रो", "भन्नुहोस्",
    )
    private val hindiHints = setOf(
        "hai", "hain", "hoon", "hoo", "kya", "kaise", "kyun", "kyon", "kab",
        "kahan", "kitna", "kitne", "mujhe", "tumhe", "aapko", "nahi", "nahin",
        "chahiye", "mera", "meri", "tumhara", "aapka", "karna", "karo",
        "है", "हैं", "हूँ", "क्या", "कैसे", "क्यों", "कब", "कहाँ", "कितना",
        "मुझे", "तुम्हें", "आपको", "नहीं", "चाहिए", "मेरा", "मेरी",
        "तुम्हारा", "आपका", "करना", "करो",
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
                hindiScore > nepaliScore -> AssistantLanguage.HINDI
                // Equal Hindi/Nepali evidence is inconclusive, not English:
                // callers fall back to the saved/current language instead.
                nepaliScore > 0 -> AssistantLanguage.UNKNOWN
                else -> AssistantLanguage.ENGLISH
            }
            else -> AssistantLanguage.UNKNOWN
        }
    }

    /**
     * An explicit manual preference is sticky: it wins over per-message
     * detection (including Roman-script or plain-English-looking messages)
     * until the user changes it back to Auto. Detection only decides in
     * Auto mode, i.e. when no preference is saved.
     */
    fun resolvePreferred(preferred: AssistantLanguage, detected: AssistantLanguage): AssistantLanguage =
        if (preferred != AssistantLanguage.UNKNOWN) preferred else detected

    /**
     * Language a spoken reply should be read in. The reply text itself is
     * the strongest evidence, then the conversation's current/preferred
     * language, then the manual speech-language setting. A Devanagari reply
     * with no other evidence still gets a Devanagari voice (Hindi) rather
     * than the device-default (often English) voice.
     */
    fun speechLanguageFor(
        replyText: String,
        current: AssistantLanguage = AssistantLanguage.UNKNOWN,
        manual: AssistantLanguage = AssistantLanguage.UNKNOWN,
    ): AssistantLanguage {
        val detected = detect(replyText)
        if (detected != AssistantLanguage.UNKNOWN) return detected
        if (current != AssistantLanguage.UNKNOWN) return current
        if (manual != AssistantLanguage.UNKNOWN) return manual
        val devanagari = replyText.count { it.code in 0x0900..0x097F }
        return if (devanagari >= 2) AssistantLanguage.HINDI else AssistantLanguage.UNKNOWN
    }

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
