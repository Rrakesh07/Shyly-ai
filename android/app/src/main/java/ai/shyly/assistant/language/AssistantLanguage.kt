package ai.shyly.assistant.language

/**
 * Languages SHYLY AI is designed to converse in.
 *
 * Detection is intentionally conservative: only script evidence that is
 * unambiguous on a phone keyboard is trusted without a server round-trip.
 * Devanagari is shared by Hindi, Nepali and Bhojpuri, so Roman/word
 * evidence is used to disambiguate. An explicit saved preference is sticky
 * (see [resolvePreferred]); detection decides only in Auto mode.
 */
internal enum class AssistantLanguage(val tag: String, val displayName: String) {
    ENGLISH("en", "English"),
    HINDI("hi", "Hindi"),
    NEPALI("ne", "Nepali"),
    BHOJPURI("bho", "Bhojpuri"),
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
    // Bhojpuri shares Devanagari (and much vocabulary) with Hindi, so only
    // distinctive forms are scored, weighted by precision. Strong forms
    // (रउआ/rauwa "you", बानी/baani "am", बाटे/baate "is", नईखे/naikhe
    // "is not", कइसे "how") rarely occur in standard Hindi or Nepali and
    // score 2; weaker dialect forms (बा, काहे, हमार, तोहार, रहल) also occur
    // in colloquial Hindi/Awadhi and score 1, so one weak word alone never
    // flips a message to Bhojpuri. Roman "kaise" is a Hindi hint, so the
    // Bhojpuri phrase "kaise ba" is matched as a phrase below.
    private val bhojpuriStrongHints = setOf(
        "rauwa", "raura", "rauaa", "baani", "baate", "baade", "baaran",
        "naikhe", "naeekhe", "hamni", "kaisan", "kawan", "kekar",
        "रउआ", "रउरा", "बानी", "बाटे", "बाड़े", "बाड़न", "नईखे", "नइखे",
        "हमनी", "कइसे", "कइसन", "कवन", "केकर", "होखे", "करेला",
    )
    private val bhojpuriWeakHints = setOf(
        "kaahe", "hamaar", "tohaar", "rahal", "okar", "ekar", "chahi",
        "karab", "jaib", "hoi",
        "बा", "काहे", "हमार", "तोहार", "रहल", "ओकर", "एकर", "चाहीं",
        "करब", "जाइब", "होई", "बिया",
    )
    private val bhojpuriPhrases = listOf(
        Regex("\\b(kaise|kaisan|ka|theek|thik|sab)\\s+ba\\b"),
        Regex("\\bka\\s+haal\\s+ba\\b"),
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
        // A phrase match ("kaise ba") outweighs the Hindi hint inside it.
        val bhojpuriScore = words.count { it in bhojpuriStrongHints } * 2 +
            words.count { it in bhojpuriWeakHints } +
            if (bhojpuriPhrases.any { it.containsMatchIn(lower) }) 3 else 0

        // Highest score wins only outright and, for Bhojpuri, only with at
        // least one strong form (or two weak ones): a lone weak dialect
        // word is inconclusive, not Bhojpuri. Equal evidence is likewise
        // inconclusive: callers fall back to the saved/current language.
        fun best(englishFallback: Boolean): AssistantLanguage {
            val scores = listOf(
                AssistantLanguage.NEPALI to nepaliScore,
                AssistantLanguage.HINDI to hindiScore,
                AssistantLanguage.BHOJPURI to if (bhojpuriScore >= 2) bhojpuriScore else 0,
            )
            val top = scores.maxOf { it.second }
            if (top == 0) {
                return if (englishFallback) AssistantLanguage.ENGLISH else AssistantLanguage.UNKNOWN
            }
            val winners = scores.filter { it.second == top }
            return if (winners.size == 1) winners.single().first else AssistantLanguage.UNKNOWN
        }

        return when {
            devanagari >= 2 && devanagari >= latinLetters -> best(englishFallback = false)
            latinLetters >= 2 -> best(englishFallback = true)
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
        AssistantLanguage.BHOJPURI ->
            "Respond in Bhojpuri (भोजपुरी), not Hindi. Match the script the user used."
        AssistantLanguage.UNKNOWN -> ""
    }
}
