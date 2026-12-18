package ai.shyly.assistant.data.memory

import org.json.JSONObject
import ai.shyly.assistant.language.AssistantLanguage

/**
 * Explicitly user-approved persistent memory.
 *
 * This is deliberately separate from short-term conversation context (Room
 * messages) and from the existing style-only [ai.shyly.assistant.data.personalization.AssistantPersonalization].
 * Nothing is saved here without the user turning it on, and every entry can
 * be reviewed and deleted from Settings.
 */
internal data class AssistantMemory(
    val enabled: Boolean = false,
    val preferredLanguageTag: String = "",
    val facts: Map<String, String> = emptyMap(),
) {
    fun preferredLanguage(): AssistantLanguage =
        if (enabled) AssistantLanguage.fromTag(preferredLanguageTag) else AssistantLanguage.UNKNOWN

    fun sanitized(): AssistantMemory = copy(
        preferredLanguageTag = AssistantLanguage.fromTag(preferredLanguageTag).tag,
        facts = facts.entries
            .map { (key, value) -> key.trim().take(40) to value.trim().take(240) }
            .filter { (key, value) -> key.isNotEmpty() && value.isNotEmpty() }
            .take(MAX_FACTS)
            .toMap(),
    )

    fun encode(): String {
        val clean = sanitized()
        val factsJson = JSONObject()
        clean.facts.forEach { (key, value) -> factsJson.put(key, value) }
        return JSONObject()
            .put("enabled", clean.enabled)
            .put("preferredLanguageTag", clean.preferredLanguageTag)
            .put("facts", factsJson)
            .toString()
    }

    /**
     * Returns a sanitized copy with [key] set to [value]. When editing an
     * existing entry, pass its original key as [replacingKey] so it can also be
     * renamed without leaving a duplicate behind.
     */
    fun withFact(key: String, value: String, replacingKey: String? = null): AssistantMemory {
        val updated = LinkedHashMap(facts)
        if (replacingKey != null) updated.remove(replacingKey)
        updated[key.trim()] = value.trim()
        return copy(facts = updated).sanitized()
    }

    companion object {
        const val MAX_FACTS = 50
        const val MAX_KEY_LENGTH = 40
        const val MAX_VALUE_LENGTH = 240

        /**
         * User-facing validation shared by the memory editor and unit tests.
         * Returns null when the fact can be saved, otherwise an explanation.
         */
        fun validateFact(
            facts: Map<String, String>,
            key: String,
            value: String,
            replacingKey: String? = null,
        ): String? {
            val cleanKey = key.trim()
            val cleanValue = value.trim()
            if (cleanKey.isEmpty()) return "Fact name is required."
            if (cleanKey.length > MAX_KEY_LENGTH) return "Fact name must be $MAX_KEY_LENGTH characters or fewer."
            if (cleanValue.isEmpty()) return "What SHYLY should remember is required."
            if (cleanValue.length > MAX_VALUE_LENGTH) return "Fact must be $MAX_VALUE_LENGTH characters or fewer."
            if (facts.containsKey(cleanKey) && cleanKey != replacingKey) {
                return "A fact named \"$cleanKey\" already exists. Edit it instead."
            }
            val resultingCount = facts.size - if (replacingKey != null && facts.containsKey(replacingKey)) 1 else 0
            if (!facts.containsKey(cleanKey) && resultingCount >= MAX_FACTS) {
                return "You can save up to $MAX_FACTS facts."
            }
            if (cleanKey.any { it == '\u0000' || it.isISOControl() }) return "Fact name contains unsupported characters."
            if (cleanValue.any { it == '\u0000' || (it.isISOControl() && it != '\n' && it != '\t') }) {
                return "Fact contains unsupported characters."
            }
            return null
        }

        fun decode(value: String?): AssistantMemory = runCatching {
            val json = JSONObject(value ?: return AssistantMemory())
            val factsObj = json.optJSONObject("facts") ?: JSONObject()
            val facts = buildMap {
                val keys = factsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, factsObj.optString(key))
                }
            }
            AssistantMemory(
                enabled = json.optBoolean("enabled", false),
                preferredLanguageTag = json.optString("preferredLanguageTag"),
                facts = facts,
            ).sanitized()
        }.getOrDefault(AssistantMemory())
    }
}
