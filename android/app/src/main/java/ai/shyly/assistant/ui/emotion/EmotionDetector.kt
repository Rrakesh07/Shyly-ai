package ai.shyly.assistant.ui.emotion

import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.ui.orb.MascotMood

/**
 * Maps assistant/user text plus the live assistant state to a [MascotMood].
 *
 * Pure and unit-testable: no Android types. Keywords cover English, Hindi,
 * Nepali and Bhojpuri in both Roman and Devanagari script. Single words are
 * matched as whole tokens (so "display" never triggers "play"); multi-word
 * entries are matched as phrases.
 *
 * Precedence: a live ERROR / LISTENING / THINKING state always wins (the
 * user is speaking, or Shyly is working). Otherwise a keyword mood wins over
 * SPEAKING / IDLE / HAPPY so e.g. a spoken reply about music wears the
 * headphones. With no keyword hit, the state mood is returned as-is.
 */
object EmotionDetector {

    fun detectMood(text: String, state: MascotMood = MascotMood.IDLE): MascotMood {
        if (state == MascotMood.ERROR ||
            state == MascotMood.LISTENING ||
            state == MascotMood.THINKING
        ) {
            return state
        }
        return keywordMood(text) ?: state
    }

    /** Keyword-only detection; null when nothing matches. */
    fun keywordMood(text: String): MascotMood? {
        if (text.isBlank()) return null
        val lower = text.lowercase()
        // \p{M} keeps Devanagari matras attached to their base letter.
        val tokens = lower.split(Regex("[^\\p{L}\\p{M}']+"))
            .filter { it.isNotEmpty() }
            .toSet()
        var best: MascotMood? = null
        var bestScore = 0
        // Iteration order is the tie-break priority: specific outfit/action
        // moods beat generic happy/confused.
        for ((mood, keywords) in KEYWORDS) {
            var score = 0
            for (keyword in keywords) {
                score += when {
                    ' ' in keyword -> if (keyword in lower) 2 else 0
                    keyword in tokens -> 1
                    else -> 0
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = mood
            }
        }
        return best
    }

    private val KEYWORDS: List<Pair<MascotMood, List<String>>> = listOf(
        MascotMood.SECURITY to listOf(
            "lock", "unlock", "locked", "unlocked", "password", "passcode",
            "security", "fingerprint", "face unlock", "front door", "door lock",
            "taala", "taalaa", "suraksha", "surakchhya", "kholo taala",
            "ताला", "सुरक्षा", "पासवर्ड", "ढोका", "दरवाजा", "ताला खोल",
            "ताला खोलो", "ताला लगाऊ", "लक", "अनलक",
        ),
        MascotMood.MUSIC to listOf(
            "music", "song", "songs", "play song", "play music", "spotify",
            "playlist", "album", "singer", "gaana", "gana", "geet", "sangit",
            "sangeet", "bajaau", "bajau", "sunau gaana", "gaana bajau",
            "गाना", "गीत", "संगीत", "बजाऊ", "बजाउ", "सुनाऊ", "गाना बजाऊ",
            "गाना सुनाऊ", "सङ्गीत",
        ),
        MascotMood.VIDEO to listOf(
            "youtube", "video", "videos", "movie", "film", "watch", "cast",
            "netflix", "reel", "reels", "bhidiyo", "chalchitra", "herne",
            "भिडियो", "वीडियो", "चलचित्र", "फिल्म", "हेर्नुहोस्", "देखो",
        ),
        MascotMood.CONTROLLER to listOf(
            "settings", "setting", "flashlight", "torch", "volume", "brightness",
            "battery", "wifi", "wi-fi", "bluetooth", "airplane mode",
            "do not disturb", "dnd", "hotspot", "batti", "awaz", "aawaj",
            "सेटिङ", "सेटिंग", "टर्च", "बत्ती", "आवाज", "ब्याट्री", "बैटरी",
            "वाइफाइ", "ब्लुटुथ",
        ),
        MascotMood.SLEEPY to listOf(
            "sleep", "sleepy", "good night", "bedtime", "nap", "tired",
            "sutne", "sutnu", "nindra", "shubha ratri", "subha ratri",
            "निद्रा", "सुत्ने", "सुत्नुहोस्", "शुभ रात्रि", "सो जाओ", "नींद",
            "थकान", "थाकेको",
        ),
        MascotMood.ERROR to listOf(
            "error", "failed", "failure", "went wrong", "couldn't", "could not",
            "unable", "sorry", "apologize", "maaf", "galti", "bhaena", "bhayena",
            "त्रुटि", "गल्ती", "माफ", "भएन", "नहीं हुआ", "क्षमा",
        ),
        MascotMood.CONFUSED to listOf(
            "don't understand", "do not understand", "not sure", "clarify",
            "did you mean", "confused", "bujina", "bujhinna", "samajh nahi",
            "बुझिन", "बुझिएन", "समझ नहीं", "के भन्नुभयो", "क्या मतलब",
        ),
        MascotMood.HAPPY to listOf(
            "great", "awesome", "wonderful", "happy", "glad", "thanks",
            "thank you", "dhanyabad", "dhanyavaad", "khusi", "khushi",
            "ramro", "badhai", "धन्यवाद", "खुसी", "खुशी", "राम्रो", "बधाई",
            "शुक्रिया", "मजा",
        ),
    )
}

/** Bridge from the existing orb emotion to a mascot mood. */
internal fun OrbEmotion.toMascotMood(): MascotMood = when (this) {
    OrbEmotion.IDLE -> MascotMood.IDLE
    OrbEmotion.LISTENING -> MascotMood.LISTENING
    OrbEmotion.THINKING -> MascotMood.THINKING
    OrbEmotion.ACTING -> MascotMood.CONTROLLER
    OrbEmotion.SPEAKING -> MascotMood.SPEAKING
    OrbEmotion.HAPPY -> MascotMood.HAPPY
    OrbEmotion.SAD -> MascotMood.CONFUSED
    OrbEmotion.CONFUSED -> MascotMood.CONFUSED
    OrbEmotion.ERROR -> MascotMood.ERROR
}

/** Convenience: detect from text with the live [OrbEmotion] as state. */
internal fun EmotionDetector.detectMood(text: String, emotion: OrbEmotion): MascotMood =
    detectMood(text, emotion.toMascotMood())
