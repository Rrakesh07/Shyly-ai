package ai.shyly.assistant.data.personalization

import org.json.JSONObject
import java.security.MessageDigest

internal fun accountStorageSlot(firebaseLocalId: String): String = MessageDigest.getInstance("SHA-256")
    .digest(firebaseLocalId.toByteArray())
        .joinToString("") { "%02x".format(it) }

internal fun accountPreferencesName(firebaseLocalId: String): String = "chat_${accountStorageSlot(firebaseLocalId)}"

enum class ResponseStyle(val label: String, val guidance: String) {
    CONCISE("Concise", "Prefer concise answers and avoid repetition"),
    BALANCED("Balanced", "Use a balanced amount of detail"),
    DETAILED("Detailed", "Give thorough explanations with useful structure"),
}

enum class LearningLevel(val label: String, val guidance: String) {
    BEGINNER("Beginner", "Explain unfamiliar ideas from the fundamentals"),
    INTERMEDIATE("Intermediate", "Assume basic familiarity and explain important details"),
    ADVANCED("Advanced", "Use precise terminology and include deeper technical detail"),
}

data class AssistantPersonalization(
    val enabled: Boolean = false,
    val preferredName: String = "",
    val responseStyle: ResponseStyle = ResponseStyle.BALANCED,
    val learningLevel: LearningLevel = LearningLevel.INTERMEDIATE,
) {
    fun sanitized(): AssistantPersonalization = copy(
        preferredName = preferredName
            // Unicode marks (Devanagari matras/virama, accents) and ZWJ/ZWNJ
            // are part of the name, not punctuation: stripping them mangles
            // Hindi/Nepali names (DATA-6). Everything else unsafe becomes a
            // space, so newlines/instructions still cannot ride along.
            .map { if (isNameCharacter(it)) it else ' ' }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(32)
            .trimEnd()
            .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it },
    )

    private fun isNameCharacter(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch == ' ' || ch == '-' || ch == '\'' ||
            ch == '\u200C' || ch == '\u200D' ||
            Character.getType(ch) in NAME_MARK_TYPES

    /** Only a small, structured, user-selected style profile is sent; it is not a free-form memory store. */
    fun requestGuidance(): String {
        val clean = sanitized()
        if (!clean.enabled) return ""
        val parts = buildList {
            if (clean.preferredName.isNotBlank()) add("Address the user as ${clean.preferredName} when natural")
            add(clean.responseStyle.guidance)
            add(clean.learningLevel.guidance)
        }
        return "User-selected response preferences (style guidance only): ${parts.joinToString("; ")}. Do not repeat this note."
    }

    fun encode(): String = JSONObject()
        .put("enabled", enabled)
        .put("preferredName", sanitized().preferredName)
        .put("responseStyle", responseStyle.name)
        .put("learningLevel", learningLevel.name)
        .toString()

    companion object {
        private val NAME_MARK_TYPES = setOf(
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
        )

        fun decode(value: String?): AssistantPersonalization = runCatching {
            val json = JSONObject(value ?: return AssistantPersonalization())
            AssistantPersonalization(
                enabled = json.optBoolean("enabled", false),
                preferredName = json.optString("preferredName"),
                responseStyle = ResponseStyle.entries.firstOrNull { it.name == json.optString("responseStyle") } ?: ResponseStyle.BALANCED,
                learningLevel = LearningLevel.entries.firstOrNull { it.name == json.optString("learningLevel") } ?: LearningLevel.INTERMEDIATE,
            ).sanitized()
        }.getOrDefault(AssistantPersonalization())
    }
}
