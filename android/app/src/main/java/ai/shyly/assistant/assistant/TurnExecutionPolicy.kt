package ai.shyly.assistant.assistant

import ai.shyly.assistant.tools.ToolOutcomeKind
import ai.shyly.assistant.tools.ToolRoundResult
import java.io.IOException

/** Classification of a gateway HTTP response before any body is trusted. */
internal enum class GatewayHttpClass { SUCCESS, SESSION_EXPIRED, FAILURE }

/**
 * Pure policy for turn outcomes. Keeping these decisions out of the Android
 * ViewModel makes the 401/session-expiry, connection-failure and uncertain-action
 * rules directly unit-testable.
 */
internal object TurnExecutionPolicy {
    const val SESSION_EXPIRED_MESSAGE = "Session expired. Sign in again."
    const val CONNECTION_FAILED_MESSAGE = "Connection failed. Check your internet connection and try again."
    const val CONNECTION_TIMED_OUT_MESSAGE = "The connection timed out. Please try again."
    const val LOST_CONNECTION_AFTER_ACTION_MESSAGE =
        "I lost the connection after an action ran, so I didn't repeat it."
    const val EMPTY_REPLY_MESSAGE = "The AI service returned an empty reply. Please try again."
    const val TURN_DEADLINE_MESSAGE = "The reply took too long and was stopped. Please try again."

    /**
     * Overall budget for gateway time within one turn (GW-1), summed across
     * tool rounds. Time spent waiting for the user's tool confirmation does
     * not count against it, so a slow decision cannot kill the turn.
     */
    const val MAX_TURN_GATEWAY_MS = 300_000L

    /** Total streamed reply characters allowed across all rounds of a turn. */
    const val MAX_TURN_STREAMED_CHARS = 32768

    /**
     * Accurate wording when a turn fails after an action already ran (GW-4):
     * keep the real failure reason (busy service, too-long conversation,
     * deadline, ...) and only add that the action was not repeated, instead
     * of always claiming the connection was lost.
     */
    fun afterActionMessage(failureMessage: String): String {
        val reason = failureMessage.trim().ifBlank { CONNECTION_FAILED_MESSAGE }
        val separator = if (reason.endsWith(".") || reason.endsWith("!") || reason.endsWith("?")) " " else ". "
        return reason + separator + "The action that already ran was not repeated."
    }

    fun classifyHttpStatus(code: Int): GatewayHttpClass = when {
        code == 401 -> GatewayHttpClass.SESSION_EXPIRED
        code in 200..299 -> GatewayHttpClass.SUCCESS
        else -> GatewayHttpClass.FAILURE
    }

    fun gatewayFailureMessage(code: Int): String = when (code) {
        401 -> SESSION_EXPIRED_MESSAGE
        408 -> CONNECTION_TIMED_OUT_MESSAGE
        429 -> "The AI service is busy right now. Please try again in a moment."
        in 500..599 -> "The AI service is temporarily unavailable. Please try again."
        else -> "The AI request failed (HTTP $code)."
    }

    /**
     * Maps transport/stream failures to a safe user-facing message. Gateway
     * protocol errors already have controlled messages and are kept verbatim;
     * raw network exceptions are never shown.
     */
    fun connectionFailureMessage(failure: IOException): String {
        val raw = failure.message.orEmpty().trim()
        return when {
            raw.startsWith("Gateway ") || raw.startsWith("Invalid gateway") ||
                raw.startsWith("Unknown gateway") || raw.startsWith("Too many tool calls") ->
                raw.take(200)
            raw.contains("timed out", ignoreCase = true) || raw.contains("timeout", ignoreCase = true) ->
                CONNECTION_TIMED_OUT_MESSAGE
            else -> CONNECTION_FAILED_MESSAGE
        }
    }

    /**
     * Any UNCERTAIN (timeout) or CANCELLED (interruption while running) outcome
     * means the side effect may have happened. Returns the honest message that
     * must stop the turn, or null when every outcome was observed.
     */
    fun uncertainOutcomeMessage(result: ToolRoundResult): String? {
        val uncertain = result.outcomes.firstOrNull {
            it.kind == ToolOutcomeKind.UNCERTAIN || it.kind == ToolOutcomeKind.CANCELLED
        } ?: return null
        return uncertain.message.trim().ifBlank {
            "The action may not have finished. I won't repeat it automatically."
        }
    }

    fun anyOutcomeMayHaveRun(result: ToolRoundResult): Boolean = result.outcomes.any { it.mayHaveRun }
}
