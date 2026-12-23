package ai.shyly.assistant.tools

/**
 * One locally recognised command, ready to dispatch through the same tool
 * pipeline the model uses. [args] keys/types match the registered tool
 * schemas exactly (String / Int / Boolean values). [confirmationRequired]
 * mirrors the tool's confirmation policy: callers must confirm before
 * dispatch when it is true (the pipeline also enforces this for model calls).
 * [moodHint] is a UI hint for the orb: "playful", "focused", "helpful" or
 * "calm".
 */
internal data class ParsedCommand(
    val toolName: String,
    val args: Map<String, Any>,
    val confirmationRequired: Boolean,
    val moodHint: String,
)

/**
 * Pure-Kotlin command parser for English, Hindi, Nepali and Bhojpuri, in
 * both Roman and Devanagari script. No Android dependencies: unit-testable.
 *
 * Deliberately conservative: ordinary chat and questions return null so the
 * model answers them. Only clear imperative device commands parse. Tool
 * names/arguments match the registry: open_app(name), play_media(query,
 * service), make_call(target, direct), send_message(contact, message, app),
 * device_control(setting, value), set_brightness(percent),
 * set_alarm(hour, minute), set_timer(durationSeconds), share_text(text),
 * device_info(kind), quick_action(action, value), open_website(url),
 * launch_app(packageName).
 */
internal object CommandParser {

    private val DOMAIN_TLDS = setOf(
        "com", "org", "net", "io", "app", "dev", "me", "co", "np", "in",
        "info", "site", "online", "edu", "gov",
    )

    fun parse(text: String): ParsedCommand? {
        val original = text.trim().trimEnd('.', '!', '।').trim()
        if (original.isEmpty() || original.length > 500) return null
        var t = normalize(original)
        // Leading fillers: "please open...", "hey shyly, ...", "shyly ...".
        t = t.replace(Regex("""^(hey\s+)?shyly[\s,]+"""), "")
        t = t.replace(Regex("""^(please|kripaya|कृपया)[\s,]+"""), "")
        t = t.replace(Regex("""[\s,]+please$"""), "").trim()
        if (t.isEmpty()) return null

        deviceInfo(t)?.let { return it }
        if (isQuestion(t)) return null
        copyOrShare(t, original)?.let { return it }
        message(t)?.let { return it }
        call(t)?.let { return it }
        alarmOrTimer(t)?.let { return it }
        flashlight(t)?.let { return it }
        volume(t)?.let { return it }
        brightness(t)?.let { return it }
        panel(t)?.let { return it }
        mediaKey(t)?.let { return it }
        navigate(t)?.let { return it }
        camera(t)?.let { return it }
        play(t)?.let { return it }
        openAppOrWebsite(t)?.let { return it }
        return null
    }

    // ------------------------------------------------------------- utilities

    private fun normalize(text: String): String {
        val devanagariDigits = "०१२३४५६७८९"
        val converted = text.map { c ->
            val index = devanagariDigits.indexOf(c)
            if (index >= 0) ('0' + index) else c
        }.joinToString("")
        return converted.lowercase()
            .replace(Regex("""[?!।]+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun isQuestion(t: String): Boolean =
        Regex(
            """^(how to|how do|how can|what is|what's|what are|why|when is|who is|where is|""" +
                """explain|tell me about|kaise|kina|kin|किन|कसरी|कैसे|क्या है|के हो)\b"""
        ).containsMatchIn(t)

    private fun cmd(
        tool: String,
        args: Map<String, Any>,
        confirmation: Boolean,
        mood: String,
    ) = ParsedCommand(tool, args, confirmation, mood)

    private fun cleanTarget(raw: String): String =
        raw.trim().trim('"', '\'', '“', '”')
            .replace(Regex("""^(the|a|an)\s+"""), "")
            .replace(Regex("""\s+(app|application)$"""), "")
            .trim()

    // ------------------------------------------------------------ device info

    private fun deviceInfo(t: String): ParsedCommand? {
        val asks = Regex(
            """(kitni|kitna|kati|how much|how|status|percent|%|check|batao|bata|""" +
                """कति|कितनी|कितना|बताओ|भन|छ)"""
        ).containsMatchIn(t) || t in setOf("battery", "storage", "ram", "ब्याट्री", "बैटरी")
        if (!asks) return null
        val kind = when {
            Regex("""(battery|ब्याट्री|बैटरी|charge)""").containsMatchIn(t) -> "battery"
            Regex("""(storage|स्टोरेज|space)""").containsMatchIn(t) -> "storage"
            Regex("""(ram|memory|र्‍याम|मेमोरी)""").containsMatchIn(t) -> "ram"
            else -> return null
        }
        return cmd("device_info", mapOf("kind" to kind), confirmation = false, mood = "calm")
    }

    // -------------------------------------------------------------- copy/share

    private fun copyOrShare(t: String, original: String): ParsedCommand? {
        Regex("""^(copy|share)\s+(?:this\s*)?[:\-]?\s*(.+)$""").find(t)?.let { match ->
            val verb = match.groupValues[1]
            val value = extractAfterVerb(original, verb) ?: match.groupValues[2].trim()
            if (value.isEmpty()) return null
            return if (verb == "copy") {
                cmd("quick_action", mapOf("action" to "copy", "value" to value), false, "helpful")
            } else {
                cmd("share_text", mapOf("text" to value), true, "helpful")
            }
        }
        // Roman Hindi/Nepali/Bhojpuri suffix form: "<text> copy karo".
        Regex("""^(.+?)\s+(copy|share)\s+(karo|kara|gar|gara|गर्नुहोस्|करो|गर)$""")
            .find(t)?.let { match ->
                val value = match.groupValues[1].trim()
                if (value.isEmpty()) return null
                return if (match.groupValues[2] == "copy") {
                    cmd("quick_action", mapOf("action" to "copy", "value" to value), false, "helpful")
                } else {
                    cmd("share_text", mapOf("text" to value), true, "helpful")
                }
            }
        return null
    }

    /** Original-cased text after "<verb>" (for copy/share/message bodies). */
    private fun extractAfterVerb(original: String, verb: String): String? {
        val match = Regex("""(?i)^$verb\s+(?:this\s*)?[:\-]?\s*(.+)$""").find(original.trim())
            ?: return null
        return match.groupValues[1].trim().trim('"', '“', '”').takeIf { it.isNotEmpty() }
    }

    // ----------------------------------------------------------------- message

    private fun message(t: String): ParsedCommand? {
        val app = if (t.contains("whatsapp") || t.contains("व्हाट्सएप")) "whatsapp" else "sms"

        // "send a whatsapp message to Rahul saying hello" / "text Rahul: hello"
        Regex(
            """^(?:send\s+)?(?:a\s+)?(?:whatsapp\s+)?(?:message|text|sms|म्यासेज|संदेश|मैसेज)\s+""" +
                """(?:to\s+)?(.+?)\s*(?:saying|that|:|-)\s*(.+)$"""
        ).find(t)?.let { match ->
            val contact = cleanTarget(match.groupValues[1])
            val body = match.groupValues[2].trim()
            if (contact.isNotEmpty() && body.isNotEmpty()) {
                return cmd(
                    "send_message",
                    mapOf("contact" to contact, "message" to body, "app" to app),
                    confirmation = true, mood = "focused",
                )
            }
        }
        // Hindi/Nepali/Bhojpuri: "Rahul ko message bhejo hello",
        // "Rahul lai whatsapp message pathau hello", "राहुल को म्यासेज पठाऊ नमस्ते"
        Regex(
            """^(.+?)\s+(?:ko|lai|को|लाई)\s+(?:whatsapp\s+|व्हाट्सएप\s+)?""" +
                """(?:message|msg|म्यासेज|संदेश|मैसेज)\s+""" +
                """(?:bhejo|bhej\s*do|bhejda|bhej\s*da|pathau|pathaideu|pathai\s*deu|भेजो|पठाऊ|पठाउनुहोस्)\s+(.+)$"""
        ).find(t)?.let { match ->
            val contact = cleanTarget(match.groupValues[1])
            val body = match.groupValues[2].trim()
            if (contact.isNotEmpty() && body.isNotEmpty()) {
                return cmd(
                    "send_message",
                    mapOf("contact" to contact, "message" to body, "app" to app),
                    confirmation = true, mood = "focused",
                )
            }
        }
        // "Rahul ko whatsapp karo hello" (no word "message")
        Regex(
            """^(.+?)\s+(?:ko|lai|को|लाई)\s+(?:whatsapp|व्हाट्सएप)\s+""" +
                """(?:karo|kara|gar|gara|गर्नुहोस्|करो|गर)\s+(.+)$"""
        ).find(t)?.let { match ->
            val contact = cleanTarget(match.groupValues[1])
            val body = match.groupValues[2].trim()
            if (contact.isNotEmpty() && body.isNotEmpty()) {
                return cmd(
                    "send_message",
                    mapOf("contact" to contact, "message" to body, "app" to "whatsapp"),
                    confirmation = true, mood = "focused",
                )
            }
        }
        // "whatsapp Rahul hello there" / "message Rahul hello" (one-word contact)
        Regex("""^(?:whatsapp|message|text|sms)\s+(\S+)\s+(.+)$""").find(t)?.let { match ->
            val contact = cleanTarget(match.groupValues[1])
            val body = match.groupValues[2].trim()
            if (contact.isNotEmpty() && body.isNotEmpty()) {
                return cmd(
                    "send_message",
                    mapOf("contact" to contact, "message" to body, "app" to app),
                    confirmation = true, mood = "focused",
                )
            }
        }
        return null
    }

    // -------------------------------------------------------------------- call

    private fun call(t: String): ParsedCommand? {
        var text = t
        var direct = false
        if (Regex("""(directly|direct|sidha|सिधा|सिधै)""").containsMatchIn(text)) {
            direct = true
            text = text.replace(Regex("""(directly|direct|sidha|सिधा|सिधै)"""), " ")
                .replace(Regex("""\s+"""), " ").trim()
        }
        fun result(target: String): ParsedCommand? {
            val clean = cleanTarget(target)
                .replace(Regex("""\s+(ko|lai|को|लाई)$"""), "").trim()
            if (clean.isEmpty()) return null
            return cmd(
                "make_call",
                mapOf("target" to clean, "direct" to direct),
                confirmation = true, mood = "focused",
            )
        }
        Regex("""^(?:call|phone|ring|dial)\s+(?:karo|kara|gar|gara\s+)?(?:to\s+)?(.+)$""")
            .find(text)?.let { return result(it.groupValues[1]) }
        // "Rahul ko call karo", "Rahul lai call gara", "राहुल को कल करो",
        // "राहुल लाई फोन गर्नुहोस्", "Rahul ke call kara" (Bhojpuri)
        Regex(
            """^(.+?)\s+(?:ko|lai|ke|को|लाई)\s+(?:call|phone|कल|फोन)\s*""" +
                """(?:karo|kara|gar|gara|गर्नुहोस्|करो|गर|गर्नु)?$"""
        ).find(text)?.let { return result(it.groupValues[1]) }
        Regex("""^(?:कल|फोन)\s+(?:गर्नुहोस्|करो|गर)\s+(.+)$""")
            .find(text)?.let { return result(it.groupValues[1]) }
        return null
    }

    // -------------------------------------------------------------- alarm/timer

    private fun alarmOrTimer(t: String): ParsedCommand? {
        if (Regex("""(timer|टाइमर)""").containsMatchIn(t)) {
            val seconds = parseDurationSeconds(t) ?: return null
            return cmd(
                "set_timer", mapOf("durationSeconds" to seconds),
                confirmation = true, mood = "focused",
            )
        }
        if (Regex("""(alarm|अलार्म|एलार्म)""").containsMatchIn(t)) {
            val (hour, minute) = parseClockTime(t) ?: return null
            return cmd(
                "set_alarm", mapOf("hour" to hour, "minute" to minute),
                confirmation = true, mood = "focused",
            )
        }
        return null
    }

    /**
     * Clock time from "7", "7:30", "7:30 pm", "7 baje", "saat baje subah",
     * "७:३० बजे बिहान". Returns (hour 0-23, minute) or null.
     */
    internal fun parseClockTime(raw: String): Pair<Int, Int>? {
        val t = replaceWordNumbers(normalize(raw))
        val match = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""").find(t) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        if (minute !in 0..59) return null
        val meridiem = match.groupValues[3]
        val morning = Regex("""(subah|bihan|morning|बिहान|सुबह)""").containsMatchIn(t)
        val evening = Regex(
            """(shaam|sham|beluka|evening|raat|rati|night|बेलुका|राति|शाम|रात)"""
        ).containsMatchIn(t)
        when {
            meridiem == "am" || (meridiem.isEmpty() && morning) -> {
                if (hour !in 1..12) return null
                if (hour == 12) hour = 0
            }
            meridiem == "pm" || (meridiem.isEmpty() && evening) -> {
                if (hour !in 1..12) return null
                if (hour != 12) hour += 12
            }
            else -> if (hour !in 0..23) return null
        }
        return hour to minute
    }

    /**
     * Duration from "5 minutes", "1 hour 30 min", "10 second",
     * "paanch minute", "५ मिनेट". A bare number with no unit means minutes.
     * Returns seconds in 1..86400, or null.
     */
    internal fun parseDurationSeconds(raw: String): Int? {
        val t = replaceWordNumbers(normalize(raw))
        var total = 0.0
        var found = false
        val pattern = Regex(
            """(\d+(?:\.\d+)?)\s*(hours?|hrs?|ghanta|घण्टा|घंटा|minutes?|mins?|minet|""" +
                """मिनेट|मिनट|seconds?|secs?|सेकेन्ड|सेकंड)"""
        )
        for (match in pattern.findAll(t)) {
            val amount = match.groupValues[1].toDoubleOrNull() ?: continue
            val unit = match.groupValues[2]
            val multiplier = when {
                unit.startsWith("h") || unit == "ghanta" || unit == "घण्टा" || unit == "घंटा" -> 3600
                unit.startsWith("s") || unit == "सेकेन्ड" || unit == "सेकंड" -> 1
                else -> 60
            }
            total += amount * multiplier
            found = true
        }
        if (!found) {
            val bare = Regex("""\b(\d{1,4})\b""").find(t)?.groupValues?.get(1)?.toIntOrNull()
                ?: return null
            total = bare * 60.0
        }
        val seconds = total.toInt()
        return seconds.takeIf { it in 1..DeviceActionValidation.MAX_TIMER_SECONDS }
    }

    private val WORD_NUMBERS: Map<String, Int> = mapOf(
        // English
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20,
        "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60,
        // Roman Hindi / Nepali / Bhojpuri
        "ek" to 1, "do" to 2, "dui" to 2, "du" to 2, "teen" to 3, "tin" to 3,
        "char" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "chha" to 6,
        "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10, "gyarah" to 11,
        "eghara" to 11, "barah" to 12, "bahra" to 12, "pandrah" to 15,
        "bees" to 20, "tees" to 30, "chalis" to 40, "pachas" to 50, "saath" to 60,
        // Devanagari (Hindi + Nepali)
        "एक" to 1, "दो" to 2, "दुई" to 2, "तीन" to 3, "चार" to 4, "पाँच" to 5,
        "पांच" to 5, "छ" to 6, "छह" to 6, "सात" to 7, "आठ" to 8, "नौ" to 9,
        "दस" to 10, "दश" to 10, "ग्यारह" to 11, "एघार" to 11, "बारह" to 12,
        "बाह्र" to 12, "पन्ध्र" to 15, "बीस" to 20, "तीस" to 30, "चालीस" to 40,
        "पचास" to 50, "साठी" to 60,
    )

    private fun replaceWordNumbers(t: String): String =
        t.split(" ").joinToString(" ") { token ->
            WORD_NUMBERS[token]?.toString() ?: token
        }

    // --------------------------------------------------------- device controls

    private fun flashlight(t: String): ParsedCommand? {
        if (!Regex("""(flashlight|torch|टर्च)""").containsMatchIn(t)) return null
        val value = when {
            Regex("""(off|band|banda|bujhau|bujhawa|nibau|बन्द|बुझाऊ|निभाऊ)""")
                .containsMatchIn(t) -> "off"
            Regex("""\b(toggle)\b""").containsMatchIn(t) -> "toggle"
            else -> "on"
        }
        return cmd(
            "device_control", mapOf("setting" to "flashlight", "value" to value),
            confirmation = false, mood = "helpful",
        )
    }

    private fun volume(t: String): ParsedCommand? {
        if (!Regex("""(volume|awaaz|awaj|आवाज|भोल्युम)""").containsMatchIn(t)) return null
        val percent = Regex("""(\d{1,3})\s*(?:%|percent|प्रतिशत)?""")
            .find(t)?.groupValues?.get(1)?.toIntOrNull()
        val value = when {
            Regex("""\b(unmute)\b""").containsMatchIn(t) -> "unmute"
            Regex("""(mute|silent|band|banda|बन्द)""").containsMatchIn(t) -> "mute"
            Regex("""(up|increase|louder|badhao|badhau|badhawa|thulo|बढाऊ|ठूलो)""")
                .containsMatchIn(t) -> "up"
            Regex("""(down|decrease|quieter|kam|ghatao|sano|कम|सानो)""")
                .containsMatchIn(t) -> "down"
            percent != null -> DeviceActionValidation.clampPercent(percent).toString()
            else -> "open"
        }
        return cmd(
            "device_control", mapOf("setting" to "volume", "value" to value),
            confirmation = false, mood = "helpful",
        )
    }

    private fun brightness(t: String): ParsedCommand? {
        if (!Regex("""(brightness|ब्राइटनेस|ujyalo|उज्यालो)""").containsMatchIn(t)) return null
        val percent = Regex("""(\d{1,3})\s*(?:%|percent|प्रतिशत)?""")
            .find(t)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            percent != null -> cmd(
                "set_brightness",
                mapOf("percent" to DeviceActionValidation.clampPercent(percent)),
                confirmation = true, mood = "helpful",
            )
            Regex("""(up|increase|brighter|badhao|badhau|बढाऊ)""").containsMatchIn(t) -> cmd(
                "device_control", mapOf("setting" to "brightness", "value" to "up"),
                confirmation = false, mood = "helpful",
            )
            Regex("""(down|decrease|dimmer|kam|ghatao|कम)""").containsMatchIn(t) -> cmd(
                "device_control", mapOf("setting" to "brightness", "value" to "down"),
                confirmation = false, mood = "helpful",
            )
            else -> cmd(
                "device_control", mapOf("setting" to "brightness", "value" to "open"),
                confirmation = false, mood = "helpful",
            )
        }
    }

    private fun panel(t: String): ParsedCommand? {
        val setting = when {
            Regex("""(wifi|wi-fi|वाइफाइ)""").containsMatchIn(t) -> "wifi"
            Regex("""(bluetooth|ब्लुटुथ)""").containsMatchIn(t) -> "bluetooth"
            Regex("""\b(mobile data|data)\b|डेटा""").containsMatchIn(t) -> "data"
            Regex("""\b(dnd|do not disturb)\b""").containsMatchIn(t) -> "dnd"
            else -> return null
        }
        val action = Regex(
            """(open|settings?|kholo|khola|on|off|chalu|band|banda|खोलो|खोला|चालु|बन्द|सेटिङ)"""
        ).containsMatchIn(t)
        if (!action) return null
        val value = when {
            Regex("""(off|band|banda|बन्द)""").containsMatchIn(t) -> "off"
            Regex("""(on|chalu|चालु)""").containsMatchIn(t) -> "on"
            else -> "open"
        }
        return cmd(
            "device_control", mapOf("setting" to setting, "value" to value),
            confirmation = false, mood = "helpful",
        )
    }

    private fun mediaKey(t: String): ParsedCommand? {
        val value = when {
            Regex("""^(pause|pause karo|music pause|gaana band karo|गीत बन्द गर)$""")
                .matches(t) -> "pause"
            Regex("""^(resume|play|music play karo)$""").matches(t) -> "play"
            Regex("""^(next|next song|next track|skip|agla gaana|अर्को गीत)$""")
                .matches(t) -> "next"
            Regex("""^(previous|prev|previous song|pichla gaana|अघिल्लो गीत)$""")
                .matches(t) -> "previous"
            else -> return null
        }
        return cmd(
            "device_control", mapOf("setting" to "media", "value" to value),
            confirmation = false, mood = "playful",
        )
    }

    // ------------------------------------------------------------ navigate etc

    private fun navigate(t: String): ParsedCommand? {
        Regex("""^(?:navigate|directions|route)\s+(?:to\s+)?(.+)$""").find(t)?.let {
            val place = cleanTarget(it.groupValues[1])
            if (place.isNotEmpty()) {
                return cmd(
                    "quick_action", mapOf("action" to "navigate", "value" to place),
                    confirmation = false, mood = "focused",
                )
            }
        }
        // "Pokhara ka rasta dikhao", "Pokhara ko bato dekhau", "पोखरा को बाटो देखाऊ"
        Regex("""^(.+?)\s+(?:ka rasta|ko bato|को बाटो|का रास्ता)\s*(?:dikhao|dekhau|देखाऊ|देखाउनुहोस्)?$""")
            .find(t)?.let {
                val place = cleanTarget(it.groupValues[1])
                if (place.isNotEmpty()) {
                    return cmd(
                        "quick_action", mapOf("action" to "navigate", "value" to place),
                        confirmation = false, mood = "focused",
                    )
                }
            }
        Regex("""^(.+?)\s+(?:le chalo|lai jau|सम्म जाऊ)$""").find(t)?.let {
            val place = cleanTarget(it.groupValues[1])
            if (place.isNotEmpty()) {
                return cmd(
                    "quick_action", mapOf("action" to "navigate", "value" to place),
                    confirmation = false, mood = "focused",
                )
            }
        }
        return null
    }

    private fun camera(t: String): ParsedCommand? {
        val isCamera = Regex("""(camera|क्यामेरा)""").containsMatchIn(t) ||
            Regex("""^(photo khicho|photo khich|फोटो खिच|selfie lo|सेल्फी)$""").matches(t)
        if (!isCamera) return null
        // "camera settings" etc. are not a capture request.
        if (t.contains("settings") || t.contains("सेटिङ")) return null
        return cmd(
            "quick_action", mapOf("action" to "camera"),
            confirmation = false, mood = "playful",
        )
    }

    // -------------------------------------------------------------------- play

    private fun play(t: String): ParsedCommand? {
        // "youtube par kesariya chalao" / "spotify ma kesariya bajau"
        Regex(
            """^(youtube|yt music|spotify)\s+(?:par|ma|maa|on|मा|पर)\s+(.+?)\s*""" +
                """(?:chalao|chala do|chalau|bajao|bajau|bajawa|play karo|चलाओ|बजाओ|बजाऊ)?$"""
        ).find(t)?.let { match ->
            return playCommand(match.groupValues[2], match.groupValues[1])
        }
        // "play kesariya on spotify", "search kesariya on youtube"
        Regex("""^(?:play|search|find)\s+(.+)$""").find(t)?.let { match ->
            return playCommand(match.groupValues[1], null)
        }
        // "open youtube and play kesariya"
        Regex("""\bplay\s+(.+)$""").find(t)?.let { match ->
            if (t.contains(" and ") || t.contains(" aur ")) {
                return playCommand(match.groupValues[1], null)
            }
        }
        // "kesariya bajao", "kesariya chalao", "केसरिया बजाऊ", "kesariya youtube par chalao"
        Regex(
            """^(.+?)\s+(?:bajao|baja do|bajau|bajawa|chalao|chala do|chalau|chalawa|""" +
                """बजाओ|बजाऊ|बजाउनुहोस्|चलाओ|चलाऊ)$"""
        ).find(t)?.let { match ->
            val query = match.groupValues[1].trim()
            // "youtube chalao" means open the app, not play a song named youtube.
            if (DeviceActionValidation.aliasPackage(query) != null &&
                DeviceActionValidation.normalizeAppKey(query) !in setOf("yt", "youtube")
            ) {
                return cmd(
                    "open_app", mapOf("name" to query),
                    confirmation = false, mood = "playful",
                )
            }
            if (DeviceActionValidation.normalizeAppKey(query) in setOf("yt", "youtube", "spotify", "ytmusic")) {
                return cmd(
                    "open_app", mapOf("name" to query),
                    confirmation = false, mood = "playful",
                )
            }
            return playCommand(query, null)
        }
        return null
    }

    private fun playCommand(rawQuery: String, rawService: String?): ParsedCommand? {
        var query = rawQuery.trim()
        var service = DeviceActionValidation.normalizeMediaService(rawService)
        // Service mentioned inside the query: "kesariya on spotify",
        // "kesariya spotify par", "kesariya youtube ma".
        val servicePatterns = listOf(
            "ytmusic" to Regex("""\b(?:on\s+)?(?:yt music|youtube music)(?:\s+(?:par|ma|maa))?\b"""),
            "spotify" to Regex("""\b(?:on\s+)?spotify(?:\s+(?:par|ma|maa))?\b"""),
            "youtube" to Regex("""\b(?:on\s+)?(?:youtube|yt)(?:\s+(?:par|ma|maa))?\b"""),
        )
        for ((name, pattern) in servicePatterns) {
            if (pattern.containsMatchIn(query)) {
                if (rawService == null) service = name
                query = pattern.replace(query, " ").replace(Regex("""\s+"""), " ").trim()
                break
            }
        }
        query = query.replace(Regex("""^(the\s+)?(song|gaana|gana|गीत)\s+"""), "")
            .trim()
        if (query.isEmpty()) query = "music"
        if (query.length > 200) return null
        return cmd(
            "play_media",
            mapOf("query" to query, "service" to (service ?: "youtube")),
            confirmation = false, mood = "playful",
        )
    }

    // -------------------------------------------------------------- open / web

    private fun openAppOrWebsite(t: String): ParsedCommand? {
        var target: String? = null
        Regex("""^(?:open|launch|start|खोलो|खोल्नुहोस्)\s+(.+)$""").find(t)?.let {
            target = it.groupValues[1]
        }
        if (target == null) {
            // "youtube kholo", "whatsapp khola", "यूट्यूब खोलो", "settings kholo"
            Regex(
                """^(.+?)\s+(?:kholo|khol do|kholde|khola|kholnu|kholnus|kholideu|""" +
                    """खोलो|खोला|खोल्नुहोस्|खोलिदिनुहोस्|खोल)$"""
            ).find(t)?.let { target = it.groupValues[1] }
        }
        val raw = target?.let { cleanTarget(it) } ?: return null
        if (raw.isEmpty()) return null
        if (raw in setOf("settings", "setting", "सेटिङ", "सेटिंग")) {
            return cmd(
                "device_control", mapOf("setting" to "settings", "value" to "main"),
                confirmation = false, mood = "helpful",
            )
        }
        // A bare domain opens in the browser (existing confirmed tool).
        // Two segments ending in a known TLD ("example.com") is a domain,
        // not a package; packages ("com.whatsapp") go to launch_app below.
        val segments = raw.substringBefore('/').split('.')
        val looksLikeDomain = !raw.contains(' ') &&
            Regex("""^[a-z0-9-]+(\.[a-z0-9-]+)+(/[^\s]*)?$""").matches(raw) &&
            (raw.contains('/') || (segments.size == 2 && segments.last() in DOMAIN_TLDS))
        if (looksLikeDomain) {
            return cmd(
                "open_website", mapOf("url" to "https://$raw"),
                confirmation = true, mood = "helpful",
            )
        }
        // A package name goes through the existing confirmed launch_app tool.
        if (LaunchAppTool.isValidPackageName(raw)) {
            return cmd(
                "launch_app", mapOf("packageName" to raw),
                confirmation = true, mood = "playful",
            )
        }
        if (raw.length > 80) return null
        return cmd(
            "open_app", mapOf("name" to raw),
            confirmation = false, mood = "playful",
        )
    }
}
