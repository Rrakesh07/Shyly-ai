package ai.shyly.assistant.agent

/** Original Shyly agent core: deterministic planning + safety. Pure Kotlin. */

internal enum class AgentPhase { THINKING, SEEING, ACTING, VERIFYING, WAITING_CONFIRMATION, DONE, BLOCKED, STOPPED }

internal data class AgentUiState(
    val active: Boolean = false,
    val phase: AgentPhase = AgentPhase.THINKING,
    val title: String = "",
    val detail: String = "",
    val step: Int = 0,
    val maxSteps: Int = AgentLoopGuard.MAX_STEPS,
    val log: List<String> = emptyList(),
)

internal sealed interface AgentTask {
    val title: String
    val confirmationLabel: String? get() = null
    data class YoutubePlay(val query: String) : AgentTask { override val title = "Play on YouTube" }
    data class WhatsAppMessage(val contact: String, val message: String) : AgentTask {
        override val title = "WhatsApp message"
        override val confirmationLabel = "Send WhatsApp message to $contact?"
    }
    data class PhoneCall(val contact: String, val sim: Int?) : AgentTask {
        override val title = "Phone call"
        override val confirmationLabel = "Call $contact" + (sim?.let { " with SIM $it" } ?: "") + "?"
    }
    data class TapText(val text: String, val longPress: Boolean = false) : AgentTask {
        override val title = if (longPress) "Long press" else "Tap"
        override val confirmationLabel get() = if (AgentSafety.isSensitiveAction(text)) "Tap \"$text\"?" else null
    }
    data class TypeText(val text: String) : AgentTask { override val title = "Type text" }
    data class Scroll(val down: Boolean) : AgentTask { override val title = "Scroll" }
    data class Swipe(val direction: String) : AgentTask { override val title = "Swipe" }
    data object ReadScreen : AgentTask { override val title = "Read screen" }
    data class Global(val action: String) : AgentTask { override val title = "System action" }
    data class SettingsToggle(val panel: String, val label: String) : AgentTask { override val title = "Settings" }
    data class TranslateText(val text: String, val target: String) : AgentTask { override val title = "Translate" }
    data class DetectLanguage(val text: String) : AgentTask { override val title = "Language check" }
    data class SmartReplies(val text: String) : AgentTask { override val title = "Smart replies" }
    data object VisionRead : AgentTask { override val title = "Vision read screen" }
    data object LearnedSkills : AgentTask { override val title = "Learned skills" }
}

internal object AgentPlanner {
    fun parse(raw: String): AgentTask? {
        val original = raw.trim().trimEnd('.', '!', '।').trim()
        if (original.isEmpty() || original.length > 500) return null
        val t = original.lowercase().replace(Regex("\\s+"), " ")
            .replace(Regex("^(hey\\s+)?shyly[\\s,]+"), "")
            .replace(Regex("^please[\\s,]+"), "")
        if (Regex("^(how to|how do|what is|why|explain|tell me about)\\b").containsMatchIn(t)) return null

        // WhatsApp: "whatsapp lambu saying hi" / "message lambu on whatsapp hi" / "send hi to lambu on whatsapp"
        Regex("""^(?:send\s+)?whatsapp\s+(?:message\s+)?(?:to\s+)?(.+?)\s+(?:saying|that|:|-)\s+(.+)$""").find(t)?.let {
            return AgentTask.WhatsAppMessage(clean(it.groupValues[1]), originalTail(original, it.groupValues[2]))
        }
        Regex("""^(?:message|msg|text)\s+(.+?)\s+on\s+whatsapp\s*(?:saying|:|-)?\s*(.+)$""").find(t)?.let {
            return AgentTask.WhatsAppMessage(clean(it.groupValues[1]), originalTail(original, it.groupValues[2]))
        }
        Regex("""^send\s+(.+?)\s+to\s+(.+?)\s+on\s+whatsapp$""").find(t)?.let {
            return AgentTask.WhatsAppMessage(clean(it.groupValues[2]), originalTail(original, it.groupValues[1]))
        }
        // Call with SIM
        Regex("""^(?:call|phone|dial)\s+(.+?)(?:\s+with\s+sim\s*([12])|\s+sim\s*([12]))?$""").find(t)?.let {
            val sim = it.groupValues[2].ifBlank { it.groupValues[3] }.toIntOrNull()
            if (sim != null) return AgentTask.PhoneCall(clean(it.groupValues[1]), sim)
        }
        // YouTube play
        Regex("""^(?:open\s+youtube\s+and\s+)?play\s+(.+?)(?:\s+on\s+youtube)?$""").find(t)?.let {
            val q = clean(it.groupValues[1]).removeSuffix(" song").trim()
            if (q.isNotBlank()) return AgentTask.YoutubePlay(if (t.contains("song") && !q.contains("song")) "$q song" else q)
        }
        Regex("""^youtube\s+(?:search\s+and\s+play|play)\s+(.+)$""").find(t)?.let {
            return AgentTask.YoutubePlay(clean(it.groupValues[1]))
        }
        // On-device brains (5.0): translate / language / smart replies / vision
        Regex("""^(?:translate)\s+(.+?)\s+(?:to|in)\s+(hindi|nepali|english|bhojpuri)$""").find(t)?.let {
            return AgentTask.TranslateText(originalTail(original, it.groupValues[1]), it.groupValues[2])
        }
        Regex("""^(?:what language is|detect language(?: of)?)\s+(.+)$""").find(t)?.let {
            return AgentTask.DetectLanguage(originalTail(original, it.groupValues[1]))
        }
        Regex("""^(?:smart repl(?:y|ies)(?: for)?|suggest repl(?:y|ies)(?: for)?)\s+(.+)$""").find(t)?.let {
            return AgentTask.SmartReplies(originalTail(original, it.groupValues[1]))
        }
        if (t in setOf("vision read screen", "see screen with vision", "ocr screen", "read screen with ocr")) return AgentTask.VisionRead
        if (t in setOf("learned skills", "what skills have you learned", "show learned skills", "my skills")) return AgentTask.LearnedSkills
        // Settings toggles
        Regex("""^turn\s+(on|off)\s+(wi-?fi|bluetooth|mobile data|data|do not disturb|dnd)$""").find(t)?.let {
            val panel = when (it.groupValues[2]) {
                "bluetooth" -> "bluetooth"; "mobile data", "data" -> "data"
                "do not disturb", "dnd" -> "dnd"; else -> "wifi"
            }
            return AgentTask.SettingsToggle(panel, it.groupValues[2])
        }
        // UI primitives
        Regex("""^(?:long\s+press|long-press)\s+(.+)$""").find(t)?.let { return AgentTask.TapText(clean(it.groupValues[1]), true) }
        Regex("""^(?:tap|click|press)\s+(?:on\s+)?(.+)$""").find(t)?.let { return AgentTask.TapText(clean(it.groupValues[1])) }
        Regex("""^(?:type|write)\s+(.+)$""").find(t)?.let { return AgentTask.TypeText(originalTail(original, it.groupValues[1])) }
        if (t in setOf("scroll down", "scroll")) return AgentTask.Scroll(true)
        if (t == "scroll up") return AgentTask.Scroll(false)
        Regex("""^swipe\s+(left|right|up|down)$""").find(t)?.let { return AgentTask.Swipe(it.groupValues[1]) }
        if (t in setOf("read screen", "read the screen", "what is on screen", "what's on screen", "see screen")) return AgentTask.ReadScreen
        when (t) {
            "go back", "back" -> return AgentTask.Global("back")
            "go home", "home" -> return AgentTask.Global("home")
            "open recents", "recents" -> return AgentTask.Global("recents")
            "open notifications", "notifications" -> return AgentTask.Global("notifications")
            "open quick settings", "quick settings" -> return AgentTask.Global("quick_settings")
            "stop agent", "stop" -> return AgentTask.Global("stop")
        }
        return null
    }
    private fun clean(s: String) = s.trim().trim('"', '\'', '“', '”').trim()
    private fun originalTail(original: String, lowerTail: String): String {
        val idx = original.lowercase().lastIndexOf(lowerTail.lowercase())
        return if (idx >= 0) original.substring(idx).trim().trim('"') else lowerTail.trim()
    }
}

internal object AgentSafety {
    private val blockedPackageParts = listOf(
        "bank", "banking", "authenticator", "password", "wallet", "upi",
        "esewa", "khalti", "fonepay", "paytm", "googlepay", "gpay",
        "binance", "coinbase", "1password", "bitwarden", "lastpass",
    )
    private val sensitiveScreenWords = listOf(
        "otp", "one-time code", "verification code", "password", "passcode",
        "cvv", "card number", "pin code", "enter pin", "secret key", "recovery code",
    )
    private val sensitiveActions = listOf(
        "delete", "pay", "buy", "purchase", "send", "call", "transfer",
        "confirm payment", "place order", "checkout", "remove account",
    )
    fun isBlockedPackage(packageName: String?): Boolean {
        val p = packageName?.lowercase().orEmpty()
        return blockedPackageParts.any { p.contains(it) }
    }
    fun isSensitiveScreen(texts: Collection<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        return sensitiveScreenWords.any { joined.contains(it) }
    }
    fun isSensitiveAction(text: String): Boolean {
        val t = text.lowercase()
        return sensitiveActions.any { t == it || t.startsWith("$it ") || t.contains(" $it") }
    }
    /** Returns a block reason, or null when the agent may act. */
    fun blockReason(packageName: String?, texts: Collection<String>): String? = when {
        isBlockedPackage(packageName) -> "I stopped for safety: banking, payment and password apps are blocked for Agent Hands."
        isSensitiveScreen(texts) -> "I stopped for safety: this screen asks for a password, PIN or code. I never type those."
        else -> null
    }
}

internal class AgentLoopGuard(private val maxSteps: Int = MAX_STEPS) {
    private var steps = 0
    private var lastSignature = ""
    private var repeats = 0
    /** True while another step may run; false on budget/loop exhaustion. */
    fun next(signature: String): Boolean {
        steps++
        if (steps > maxSteps) return false
        if (signature == lastSignature) repeats++ else { lastSignature = signature; repeats = 1 }
        return repeats <= MAX_REPEATS
    }
    fun stepsUsed() = steps
    companion object { const val MAX_STEPS = 50; const val MAX_REPEATS = 3 }
}

internal data class ScreenSnapshot(
    val packageName: String?,
    val texts: List<String>,
) {
    fun signature(): String = (packageName.orEmpty()) + "|" + texts.take(40).joinToString("|").lowercase()
    fun contains(text: String): Boolean = texts.any { it.contains(text, ignoreCase = true) }
}


/** One OCR/vision element with screen bounds, for ranked tapping. */
internal data class VisionElement(
    val text: String,
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    val confidence: Float = 1f,
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val area: Long get() = (right - left).coerceAtLeast(0).toLong() * (bottom - top).coerceAtLeast(0)
}

internal object ElementRanker {
    /** Best element for [query]: exact > prefix > contains, then confidence, then size. */
    fun best(query: String, elements: List<VisionElement>): VisionElement? {
        val q = query.lowercase().trim()
        if (q.isEmpty()) return null
        return elements.filter { it.text.isNotBlank() && it.area > 0 }
            .map { e ->
                val t = e.text.lowercase().trim()
                val score = when {
                    t == q -> 100f
                    t.startsWith(q) -> 80f
                    t.contains(q) -> 60f
                    q.split(" ").any { it.length > 2 && t.contains(it) } -> 30f
                    else -> 0f
                } + e.confidence * 5f + minOf(e.area / 20000f, 5f)
                e to score
            }
            .filter { it.second > 10f }
            .maxByOrNull { it.second }?.first
    }
}

/** A locally learned successful flow. Stored on-device only. */
internal data class LearnedSkill(val title: String, val steps: List<String>, val successes: Int = 1) {
    fun encode(): String = listOf(title, successes.toString()).joinToString("\t") +
        "\t" + steps.joinToString(" > ") { it.replace("\t", " ").replace("\n", " ") }
    companion object {
        fun decode(line: String): LearnedSkill? {
            val parts = line.split("\t")
            if (parts.size < 3) return null
            return LearnedSkill(parts[0], parts[2].split(" > ").filter { it.isNotBlank() },
                parts[1].toIntOrNull() ?: 1)
        }
        fun merge(existing: List<LearnedSkill>, title: String, steps: List<String>): List<LearnedSkill> {
            val found = existing.firstOrNull { it.title.equals(title, true) }
            val updated = if (found == null) LearnedSkill(title, steps)
                else found.copy(steps = steps.ifEmpty { found.steps }, successes = found.successes + 1)
            return (existing.filterNot { it.title.equals(title, true) } + updated)
                .sortedByDescending { it.successes }.take(30)
        }
    }
}
