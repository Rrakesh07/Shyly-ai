package ai.shyly.assistant.tools

import org.json.JSONObject

/**
 * Typed, declarative tool arguments.
 *
 * The model proposes arguments as untrusted JSON. A [ToolSchema] is the only
 * thing allowed to turn that JSON into a [ToolArguments] instance, and it
 * rejects unknown keys, wrong types, blank required text and oversized values.
 * Nothing reaches [AssistantTool.execute] until it passes this gate.
 */
internal val ARGUMENT_NAME_PATTERN = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
internal val TOOL_NAME_PATTERN = Regex("^[a-z][a-z0-9_]{0,63}$")
internal val TOOL_CALL_ID_PATTERN = Regex("^[A-Za-z0-9_.:-]{1,128}$")

internal enum class ToolValueType(val wireName: String) {
    STRING("string"),
    NUMBER("number"),
    INTEGER("integer"),
    BOOLEAN("boolean"),
}

internal data class ToolParameter(
    val name: String,
    val description: String,
    val type: ToolValueType,
    val required: Boolean = true,
    val maxLength: Int = ToolSchema.DEFAULT_STRING_LENGTH,
) {
    init {
        require(ARGUMENT_NAME_PATTERN.matches(name)) { "Invalid tool argument name." }
        require(description.isNotBlank() && description.length <= ToolSchema.MAX_DESCRIPTION_LENGTH) {
            "Tool arguments need a short description."
        }
        require(maxLength in 1..ToolSchema.DEFAULT_STRING_LENGTH) { "Invalid argument length bound." }
    }
}

internal sealed interface ToolValue {
    data class Text(val value: String) : ToolValue
    data class Decimal(val value: Double) : ToolValue
    data class Whole(val value: Long) : ToolValue
    data class Flag(val value: Boolean) : ToolValue
}

/** Validated arguments. Accessors are typed, so callers cannot smuggle strings. */
internal class ToolArguments internal constructor(private val values: Map<String, ToolValue>) {
    fun text(name: String): String? = (values[name] as? ToolValue.Text)?.value
    fun number(name: String): Double? = (values[name] as? ToolValue.Decimal)?.value
    fun integer(name: String): Long? = (values[name] as? ToolValue.Whole)?.value
    fun boolean(name: String): Boolean? = (values[name] as? ToolValue.Flag)?.value

    fun contains(name: String): Boolean = values.containsKey(name)

    internal fun entries(): Map<String, ToolValue> = values

    fun asJson(): JSONObject {
        val json = JSONObject()
        for ((name, value) in values) {
            when (value) {
                is ToolValue.Text -> json.put(name, value.value)
                is ToolValue.Decimal -> json.put(name, value.value)
                is ToolValue.Whole -> json.put(name, value.value)
                is ToolValue.Flag -> json.put(name, value.value)
            }
        }
        return json
    }
}

internal sealed interface ToolArgumentValidation {
    data class Valid(val arguments: ToolArguments) : ToolArgumentValidation
    data class Invalid(val reason: String) : ToolArgumentValidation
}

/**
 * Strict schema for one tool. Parameter-level parsing is deliberately closed:
 * extra keys are rejected instead of being forwarded to the model or device.
 */
internal class ToolSchema(val parameters: List<ToolParameter>) {
    init {
        require(parameters.size <= MAX_PARAMETERS) { "Too many tool parameters." }
        require(parameters.map { it.name }.toSet().size == parameters.size) { "Duplicate tool parameter." }
    }

    fun validate(raw: JSONObject): ToolArgumentValidation {
        val accepted = LinkedHashMap<String, ToolValue>()
        val declared = parameters.associateBy { it.name }
        for (key in raw.keys()) {
            if (!declared.containsKey(key)) return ToolArgumentValidation.Invalid("Unexpected argument \"${safeName(key)}\".")
        }
        for (parameter in parameters) {
            val present = raw.has(parameter.name)
            if (!present) {
                if (parameter.required) return ToolArgumentValidation.Invalid("Missing required argument \"${parameter.name}\".")
                continue
            }
            val value = raw.opt(parameter.name)
                ?: return ToolArgumentValidation.Invalid("Invalid argument \"${parameter.name}\".")
            val parsed = when (parameter.type) {
                ToolValueType.STRING -> parseText(parameter, value)
                ToolValueType.NUMBER -> parseNumber(parameter, value)
                ToolValueType.INTEGER -> parseInteger(parameter, value)
                ToolValueType.BOOLEAN -> parseBoolean(parameter, value)
            }
            if (parsed is ToolArgumentValidation.Invalid) return parsed
            accepted[parameter.name] = (parsed as ToolArgumentValidation.Valid).arguments.entries().getValue(parameter.name)
        }
        return ToolArgumentValidation.Valid(ToolArguments(accepted))
    }

    internal fun parametersJson(): JSONObject {
        val properties = JSONObject()
        for (parameter in parameters) {
            properties.put(parameter.name, JSONObject()
                .put("type", parameter.type.wireName)
                .put("description", parameter.description))
        }
        val json = JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("additionalProperties", false)
        val required = parameters.filter { it.required }.map { it.name }
        if (required.isNotEmpty()) json.put("required", org.json.JSONArray(required))
        return json
    }

    private fun parseText(parameter: ToolParameter, value: Any): ToolArgumentValidation {
        if (value !is String) return ToolArgumentValidation.Invalid("\"${parameter.name}\" must be text.")
        if (value.length > parameter.maxLength) return ToolArgumentValidation.Invalid("\"${parameter.name}\" is too long.")
        if (parameter.required && value.isBlank()) return ToolArgumentValidation.Invalid("\"${parameter.name}\" cannot be empty.")
        if (value.any { it == '\u0000' || (it.isISOControl() && it != '\n' && it != '\t' && it != '\r') }) {
            return ToolArgumentValidation.Invalid("\"${parameter.name}\" contains unsupported characters.")
        }
        return ToolArgumentValidation.Valid(ToolArguments(mapOf(parameter.name to ToolValue.Text(value))))
    }

    private fun parseNumber(parameter: ToolParameter, value: Any): ToolArgumentValidation {
        if (value !is Number) return ToolArgumentValidation.Invalid("\"${parameter.name}\" must be a number.")
        val number = value.toDouble()
        if (!number.isFinite()) return ToolArgumentValidation.Invalid("\"${parameter.name}\" must be finite.")
        return ToolArgumentValidation.Valid(ToolArguments(mapOf(parameter.name to ToolValue.Decimal(number))))
    }

    private fun parseInteger(parameter: ToolParameter, value: Any): ToolArgumentValidation {
        val whole: Long? = when (value) {
            is Int -> value.toLong()
            is Long -> value
            is Short -> value.toLong()
            is Byte -> value.toLong()
            is Double -> if (value.isFinite() && value % 1.0 == 0.0 &&
                value >= Long.MIN_VALUE.toDouble() && value <= Long.MAX_VALUE.toDouble()) value.toLong() else null
            is Float -> if (value.isFinite() && value % 1f == 0f) value.toLong() else null
            else -> null
        }
        if (whole == null) return ToolArgumentValidation.Invalid("\"${parameter.name}\" must be a whole number.")
        return ToolArgumentValidation.Valid(ToolArguments(mapOf(parameter.name to ToolValue.Whole(whole))))
    }

    private fun parseBoolean(parameter: ToolParameter, value: Any): ToolArgumentValidation {
        if (value !is Boolean) return ToolArgumentValidation.Invalid("\"${parameter.name}\" must be true or false.")
        return ToolArgumentValidation.Valid(ToolArguments(mapOf(parameter.name to ToolValue.Flag(value))))
    }

    private fun safeName(name: String): String = name.take(40).filter { it.isLetterOrDigit() || it == '_' }

    companion object {
        const val MAX_PARAMETERS = 32
        const val MAX_DESCRIPTION_LENGTH = 256
        const val DEFAULT_STRING_LENGTH = 512
        const val MAX_RESULT_CHARS = 2000
    }
}

/** A call proposed by the model. Shape is validated before this is constructed. */
internal data class ToolCallRequest(
    val id: String,
    val name: String,
    val arguments: JSONObject,
)
