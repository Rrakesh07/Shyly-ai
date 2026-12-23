package ai.shyly.assistant.assistant

import ai.shyly.assistant.tools.ToolOutcomeKind
import ai.shyly.assistant.tools.ToolRoundResult
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Classification of a gateway HTTP response before any body is trusted. */
internal enum class GatewayHttpClass { SUCCESS, SESSION_EXPIRED, FAILURE }

/** What actually went wrong, so the UI can word and gate retry honestly. */
internal enum class GatewayErrorKind {
    /** 401 after the one token refresh: the user must sign in again. */
    AUTH_EXPIRED,
    /** No usable network path (offline, DNS, refused connection). */
    OFFLINE,
    /** Connect/read/call timeout, or the gateway/upstream took too long. */
    TIMEOUT,
    /** 429 from the gateway or its upstream provider. */
    RATE_LIMITED,
    /** 402 from the upstream provider: balance/credits/plan exhausted. */
    PROVIDER_BALANCE,
    /** Gateway 5xx or upstream failure: temporary, server-side. */
    SERVICE_UNAVAILABLE,
    /** The service answered but produced no reply text. */
    EMPTY_REPLY,
    /** The request itself was rejected (400/403/404/413/415): retrying as-is will fail again. */
    REQUEST_REJECTED,
    /** The gateway spoke a protocol this build does not understand. */
    PROTOCOL,
    UNKNOWN,
}

/**
 * One user-facing gateway failure: a compact [message], an optional
 * troubleshooting [hint], and whether offering Retry makes sense. Raw
 * exception text, tokens and server internals never appear here.
 */
internal data class GatewayFailure(
    val kind: GatewayErrorKind,
    val message: String,
    val hint: String = "",
    val retryable: Boolean = true,
) {
    /** Message plus hint as one compact note for the chat bubble. */
    val displayMessage: String
        get() = if (hint.isBlank()) message else "$message $hint"
}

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

    /**
     * Cap for one gateway round. The gateway itself bounds auth (~5s) plus
     * upstream streaming (60s), so a round silent far beyond that is hung,
     * not slow: fail with a timeout instead of waiting out the turn budget.
     */
    const val MAX_GATEWAY_ROUND_MS = 90_000L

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

    /**
     * Structured failure for a non-2xx gateway response. [errorCode] is the
     * gateway's stable machine code from its JSON error body when present
     * (e.g. "rate_limited", "upstream_timeout"); it refines, but never
     * overrides, the HTTP status. [retryAfterSeconds] is a bounded
     * Retry-After value when the gateway sent one.
     */
    fun httpFailure(
        code: Int,
        errorCode: String? = null,
        retryAfterSeconds: Long? = null,
    ): GatewayFailure = when {
        code == 401 || errorCode == "unauthorized" -> GatewayFailure(
            GatewayErrorKind.AUTH_EXPIRED, SESSION_EXPIRED_MESSAGE, retryable = false,
        )
        code == 429 || errorCode == "rate_limited" -> GatewayFailure(
            GatewayErrorKind.RATE_LIMITED,
            "The AI service is busy right now. Please try again in a moment.",
            hint = retryAfterSeconds?.takeIf { it in 1..3600 }
                ?.let { "Wait about $it seconds before retrying." } ?: "",
        )
        code == 402 || errorCode == "upstream_payment_required" -> GatewayFailure(
            GatewayErrorKind.PROVIDER_BALANCE,
            "The AI provider balance or credits are finished.",
            hint = "Top up the provider account, then send again.",
            retryable = false,
        )
        code == 408 || code == 504 || errorCode == "upstream_timeout" -> GatewayFailure(
            GatewayErrorKind.TIMEOUT,
            if (code == 408) CONNECTION_TIMED_OUT_MESSAGE
            else "The AI service took too long to reply. Please try again.",
            hint = "If it keeps timing out, check your connection.",
        )
        errorCode == "auth_timeout" || errorCode == "auth_unavailable" -> GatewayFailure(
            GatewayErrorKind.SERVICE_UNAVAILABLE,
            "Sign-in couldn't be verified right now. Please try again in a moment.",
        )
        errorCode == "empty_reply" -> emptyReplyFailure()
        code == 413 -> GatewayFailure(
            GatewayErrorKind.REQUEST_REJECTED,
            "This conversation is too long to send safely.",
            hint = "Start a new chat to continue.",
            retryable = false,
        )
        code in setOf(400, 403, 404, 405, 415) -> GatewayFailure(
            GatewayErrorKind.REQUEST_REJECTED,
            "The AI service refused this request (HTTP $code).",
            hint = "Retrying the same message won't help; if this keeps happening, update the app.",
            retryable = false,
        )
        code in 500..599 -> GatewayFailure(
            GatewayErrorKind.SERVICE_UNAVAILABLE,
            "The AI service is temporarily unavailable. Please try again.",
            hint = "This is usually temporary — try again in a minute.",
        )
        else -> GatewayFailure(
            GatewayErrorKind.UNKNOWN,
            "The AI request failed (HTTP $code).",
            retryable = false,
        )
    }

    fun gatewayFailureMessage(code: Int): String = httpFailure(code).message

    fun emptyReplyFailure(): GatewayFailure = GatewayFailure(
        GatewayErrorKind.EMPTY_REPLY, EMPTY_REPLY_MESSAGE,
    )

    fun timeoutFailure(): GatewayFailure = GatewayFailure(
        GatewayErrorKind.TIMEOUT, TURN_DEADLINE_MESSAGE,
        hint = "If it keeps timing out, check your connection.",
    )

    /**
     * Maps transport/stream failures to a structured, safe failure. Gateway
     * protocol errors already have controlled messages and are classified
     * by their known wording (the NDJSON error event's message reaches us
     * as the IOException message); raw network exception text — hosts, IPs,
     * ports — is never shown. Classification is by exception type first,
     * message wording only for the controlled gateway strings.
     */
    fun transportFailure(failure: IOException): GatewayFailure {
        val raw = failure.message.orEmpty().trim()
        return when {
            failure is SocketTimeoutException ||
                raw.contains("timed out", ignoreCase = true) ||
                raw.contains("timeout", ignoreCase = true) -> GatewayFailure(
                GatewayErrorKind.TIMEOUT, CONNECTION_TIMED_OUT_MESSAGE,
                hint = "If it keeps timing out, check your connection.",
            )
            failure is UnknownHostException -> GatewayFailure(
                GatewayErrorKind.OFFLINE,
                "No internet connection. Check Wi-Fi or mobile data and try again.",
            )
            failure is ConnectException -> GatewayFailure(
                GatewayErrorKind.OFFLINE, CONNECTION_FAILED_MESSAGE,
            )
            failure is SSLException -> GatewayFailure(
                GatewayErrorKind.PROTOCOL,
                "A secure connection to the AI service couldn't be made.",
                hint = "Check the device date and time, then try again.",
                retryable = false,
            )
            raw == "Upstream request failed." ||
                raw == "Gateway closed before completing the reply" -> GatewayFailure(
                GatewayErrorKind.SERVICE_UNAVAILABLE,
                "The AI service is temporarily unavailable. Please try again.",
                hint = "This is usually temporary — try again in a minute.",
            )
            raw == EMPTY_REPLY_MESSAGE || raw == "Empty response" -> emptyReplyFailure()
            raw.startsWith("The AI service took too long") -> GatewayFailure(
                GatewayErrorKind.TIMEOUT, raw.take(200),
                hint = "If it keeps timing out, check your connection.",
            )
            raw.startsWith("Sign-in couldn't be verified") -> GatewayFailure(
                GatewayErrorKind.SERVICE_UNAVAILABLE, raw.take(200),
            )
            raw == "Too many requests." -> httpFailure(429)
            raw == "The AI provider balance or credits are finished." -> httpFailure(402)
            raw == "Authentication required." || raw == "Valid Firebase sign-in required." ->
                httpFailure(401)
            raw == "The model returned an invalid tool call." -> GatewayFailure(
                GatewayErrorKind.PROTOCOL,
                "The AI returned an invalid action request. Please try again.",
            )
            raw.startsWith("Gateway reply took too long") -> GatewayFailure(
                GatewayErrorKind.TIMEOUT, raw.take(200),
            )
            raw.startsWith("Gateway ") || raw.startsWith("Invalid gateway") ||
                raw.startsWith("Unknown gateway") || raw.startsWith("Too many tool calls") ->
                GatewayFailure(
                    GatewayErrorKind.PROTOCOL, raw.take(200),
                    hint = "If this keeps happening, update the app.",
                    retryable = false,
                )
            else -> GatewayFailure(GatewayErrorKind.UNKNOWN, CONNECTION_FAILED_MESSAGE)
        }
    }

    fun connectionFailureMessage(failure: IOException): String =
        transportFailure(failure).message

    /**
     * Any UNCERTAIN (timeout) or CANCELLED (interruption while running)
     * outcome means the side effect may have happened. Returns the honest
     * message that must stop the turn, or null when every outcome was observed.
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
