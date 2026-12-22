package ai.shyly.assistant.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class TranslationTool(private val client: TranslationClient) : AssistantTool {
    override val name = "translate_text"
    override val purpose = "Translate text between English, Hindi, and Nepali"
    override val schema = ToolSchema(
        listOf(
            ToolParameter(
                name = "text",
                description = "Text to translate",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 512,
            ),
            ToolParameter(
                name = "targetLanguage",
                description = "Target language code: en, hi, or ne",
                type = ToolValueType.STRING,
                required = true,
                maxLength = 8,
            ),
            ToolParameter(
                name = "sourceLanguage",
                description = "Source language code: en, hi, ne, or auto (default auto)",
                type = ToolValueType.STRING,
                required = false,
                maxLength = 8,
            ),
        )
    )
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = ConfirmationRequirement.NONE
    override val riskLevel = ToolRiskLevel.LOW_RISK

    override suspend fun execute(args: ToolArguments): ToolResult {
        val text = args.text("text")?.trim().orEmpty()
        if (text.isBlank()) return ToolResult.Failure("Text to translate cannot be empty.")
        if (text.length > 512) return ToolResult.Failure("Text is too long to translate (max 512 characters).")

        val target = normalizeLang(args.text("targetLanguage"))
        val source = normalizeLang(args.text("sourceLanguage") ?: "auto")
        if (target !in SUPPORTED) return ToolResult.Failure("Unsupported target language. Use en, hi, or ne.")
        if (source !in SUPPORTED_PLUS_AUTO) return ToolResult.Failure("Unsupported source language. Use en, hi, ne, or auto.")
        if (source != "auto" && source == target) {
            return ToolResult.Failure("Source and target languages must be different.")
        }

        val result = withContext(Dispatchers.IO) {
            client.translate(text, source, target)
        }
        val value = result.getOrElse { err ->
            val msg = err.message?.take(200).orEmpty()
            return ToolResult.Failure(
                when {
                    msg.contains("Sign-in", ignoreCase = true) -> "Sign-in is required for translation."
                    msg.contains("timeout", ignoreCase = true) || msg.contains("timed out", ignoreCase = true) -> "Translation request timed out."
                    msg.contains("HTTP 401") || msg.contains("HTTP 403") -> "Translation is not available right now."
                    msg.contains("too large", ignoreCase = true) -> "Translation response was too large."
                    else -> "Could not translate right now."
                }
            )
        }

        val detected = value.detectedSourceLanguage?.takeIf { it.isNotBlank() } ?: source
        val summary = buildString {
            append("Translated (${label(detected)} -> ${label(value.targetLanguage)}): ")
            append(value.translatedText)
        }
        return ToolResult.Success(summary.take(ToolSchema.MAX_RESULT_CHARS))
    }

    companion object {
        private val SUPPORTED = setOf("en", "hi", "ne")
        private val SUPPORTED_PLUS_AUTO = SUPPORTED + "auto"

        fun normalizeLang(value: String?): String = value?.trim()?.lowercase().orEmpty()
        fun label(code: String): String = when (normalizeLang(code)) {
            "en" -> "English"
            "hi" -> "Hindi"
            "ne" -> "Nepali"
            "auto" -> "auto-detected"
            else -> code
        }
    }
}
