package ai.shyly.assistant.tools

import org.json.JSONObject

/**
 * Builds the transient gateway messages for a tool round. These rows are sent
 * back to the model only; they are never added to the visible conversation or
 * persisted, so users never see protocol JSON.
 */
internal object ToolProtocol {
    const val MAX_CONTENT_CHARS = 16384
    const val MAX_RESULT_CHARS = ToolSchema.MAX_RESULT_CHARS

    fun assistantMessage(content: String, calls: List<ToolCallRequest>): JSONObject {
        require(calls.isNotEmpty() && calls.size <= ToolPipeline.MAX_CALLS_PER_ROUND) {
            "A tool round needs between one and eight calls."
        }
        require(calls.map { it.id }.toSet().size == calls.size) { "Duplicate tool call ids." }
        val toolCalls = org.json.JSONArray()
        for (call in calls) {
            require(TOOL_NAME_PATTERN.matches(call.name)) { "Invalid tool name." }
            require(TOOL_CALL_ID_PATTERN.matches(call.id)) { "Invalid tool call id." }
            val arguments = call.arguments.toString()
            require(arguments.toByteArray(Charsets.UTF_8).size <= ToolRegistry.MAX_ARGUMENTS_BYTES) {
                "Tool arguments are too large."
            }
            toolCalls.put(JSONObject()
                .put("id", call.id)
                .put("type", "function")
                .put("function", JSONObject()
                    .put("name", call.name)
                    .put("arguments", arguments)))
        }
        return JSONObject()
            .put("role", "assistant")
            .put("content", content.take(MAX_CONTENT_CHARS))
            .put("tool_calls", toolCalls)
    }

    fun toolMessage(callId: String, content: String): JSONObject {
        require(TOOL_CALL_ID_PATTERN.matches(callId)) { "Invalid tool call id." }
        val clean = content.trim()
        require(clean.isNotEmpty()) { "A tool result cannot be empty." }
        return JSONObject()
            .put("role", "tool")
            .put("tool_call_id", callId)
            .put("content", clean.take(MAX_RESULT_CHARS))
    }

    /** Factual text for the model; the user sees the model's own wording. */
    fun resultText(outcome: ToolOutcome): String = when (outcome.kind) {
        ToolOutcomeKind.COMPLETED -> "Action succeeded: ${outcome.message}"
        ToolOutcomeKind.UNCERTAIN, ToolOutcomeKind.CANCELLED ->
            "Action outcome uncertain: ${outcome.message} Do not assume it did or did not happen, and do not retry it automatically."
        else -> "Action failed: ${outcome.message}"
    }
}
