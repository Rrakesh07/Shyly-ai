package ai.shyly.assistant.assistant

import ai.shyly.assistant.tools.ToolCallRequest
import ai.shyly.assistant.tools.ToolOutcome
import ai.shyly.assistant.tools.ToolOutcomeKind
import ai.shyly.assistant.tools.ToolRoundResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class TurnExecutionPolicyTest {

    @Test
    fun gatewayStatusesSeparateSuccessExpiredSessionAndFailure() {
        assertEquals(GatewayHttpClass.SUCCESS, TurnExecutionPolicy.classifyHttpStatus(200))
        assertEquals(GatewayHttpClass.SUCCESS, TurnExecutionPolicy.classifyHttpStatus(204))
        assertEquals(GatewayHttpClass.SESSION_EXPIRED, TurnExecutionPolicy.classifyHttpStatus(401))
        assertEquals(GatewayHttpClass.FAILURE, TurnExecutionPolicy.classifyHttpStatus(403))
        assertEquals(GatewayHttpClass.FAILURE, TurnExecutionPolicy.classifyHttpStatus(500))
        assertEquals(GatewayHttpClass.FAILURE, TurnExecutionPolicy.classifyHttpStatus(429))
    }

    @Test
    fun expiredSessionAndGatewayErrorsHaveSafeMessages() {
        assertEquals("Session expired. Sign in again.", TurnExecutionPolicy.gatewayFailureMessage(401))
        assertTrue(TurnExecutionPolicy.gatewayFailureMessage(500).contains("temporarily unavailable"))
        assertTrue(TurnExecutionPolicy.gatewayFailureMessage(429).contains("busy"))
        assertTrue(TurnExecutionPolicy.gatewayFailureMessage(408).contains("timed out"))
        assertTrue(TurnExecutionPolicy.gatewayFailureMessage(418).contains("HTTP 418"))
    }

    @Test
    fun connectionFailuresMapToSafeMessagesWithoutLeakingRawNetworkText() {
        assertEquals(
            TurnExecutionPolicy.CONNECTION_TIMED_OUT_MESSAGE,
            TurnExecutionPolicy.connectionFailureMessage(SocketTimeoutException("read timed out")),
        )
        assertEquals(
            TurnExecutionPolicy.CONNECTION_FAILED_MESSAGE,
            TurnExecutionPolicy.connectionFailureMessage(IOException("failed to connect to /10.0.0.5:443")),
        )
        assertEquals(
            TurnExecutionPolicy.CONNECTION_FAILED_MESSAGE,
            TurnExecutionPolicy.connectionFailureMessage(IOException("Canceled")),
        )
        // A gateway that closes mid-reply is a temporary service failure,
        // not a problem with the user's connection.
        assertTrue(
            TurnExecutionPolicy.connectionFailureMessage(
                IOException("Gateway closed before completing the reply"),
            ).contains("temporarily unavailable"),
        )
    }

    private fun outcome(kind: ToolOutcomeKind, message: String = "msg"): ToolOutcome {
        val call = ToolCallRequest("call_1", "get_weather", JSONObject().put("city", "Kathmandu"))
        val mayHaveRun = kind != ToolOutcomeKind.NOT_STARTED
        return ToolOutcome(
            call = call,
            success = kind == ToolOutcomeKind.COMPLETED,
            message = message,
            executed = kind == ToolOutcomeKind.COMPLETED || kind == ToolOutcomeKind.FAILED,
            kind = kind,
        ).also { require(it.mayHaveRun == mayHaveRun) }
    }

    @Test
    fun uncertainTimeoutAndCancelledOutcomesAreReportedHonestly() {
        val timeout = ToolRoundResult(listOf(outcome(
            ToolOutcomeKind.UNCERTAIN,
            "The action took too long and may not have finished. I won't repeat it automatically.",
        )))
        assertEquals(
            "The action took too long and may not have finished. I won't repeat it automatically.",
            TurnExecutionPolicy.uncertainOutcomeMessage(timeout),
        )
        assertTrue(TurnExecutionPolicy.anyOutcomeMayHaveRun(timeout))

        val cancelled = ToolRoundResult(listOf(outcome(
            ToolOutcomeKind.CANCELLED,
            "The action was interrupted and may not have finished. I won't repeat it automatically.",
        )))
        assertTrue(TurnExecutionPolicy.uncertainOutcomeMessage(cancelled)!!.contains("may not have finished"))
        assertTrue(TurnExecutionPolicy.anyOutcomeMayHaveRun(cancelled))

        val blank = ToolRoundResult(listOf(outcome(ToolOutcomeKind.UNCERTAIN, "   ")))
        assertEquals(
            "The action may not have finished. I won't repeat it automatically.",
            TurnExecutionPolicy.uncertainOutcomeMessage(blank),
        )
    }

    @Test
    fun observedOrNotStartedOutcomesAreNotUncertain() {
        val notStarted = ToolRoundResult(listOf(outcome(ToolOutcomeKind.NOT_STARTED, "Not confirmed.")))
        assertNull(TurnExecutionPolicy.uncertainOutcomeMessage(notStarted))
        assertFalse(TurnExecutionPolicy.anyOutcomeMayHaveRun(notStarted))

        val completed = ToolRoundResult(listOf(outcome(ToolOutcomeKind.COMPLETED, "Done.")))
        assertNull(TurnExecutionPolicy.uncertainOutcomeMessage(completed))
        assertTrue(TurnExecutionPolicy.anyOutcomeMayHaveRun(completed))

        val failed = ToolRoundResult(listOf(outcome(ToolOutcomeKind.FAILED, "Failed.")))
        assertNull(TurnExecutionPolicy.uncertainOutcomeMessage(failed))
        assertTrue(TurnExecutionPolicy.anyOutcomeMayHaveRun(failed))

        // If any call in a multi-call round is uncertain, the whole round is.
        val mixed = ToolRoundResult(listOf(
            outcome(ToolOutcomeKind.COMPLETED, "Done."),
            outcome(ToolOutcomeKind.UNCERTAIN, "May have run."),
        ))
        assertEquals("May have run.", TurnExecutionPolicy.uncertainOutcomeMessage(mixed))
    }

    @Test
    fun afterActionWordingKeepsTheRealFailureReason() {
        // GW-4: a busy service or too-long conversation is not a lost connection.
        assertEquals(
            "The AI service is busy right now. Please try again in a moment. " +
                "The action that already ran was not repeated.",
            TurnExecutionPolicy.afterActionMessage(TurnExecutionPolicy.gatewayFailureMessage(429)),
        )
        assertTrue(
            TurnExecutionPolicy.afterActionMessage("This conversation is too long to send safely.")
                .startsWith("This conversation is too long"),
        )
        assertFalse(
            TurnExecutionPolicy.afterActionMessage(TurnExecutionPolicy.gatewayFailureMessage(500))
                .contains("lost the connection"),
        )
    }

    @Test
    fun streamLimitAndDeadlineMessagesReachTheUser() {
        assertEquals(
            ai.shyly.assistant.StreamLimits.TOO_LARGE_MESSAGE,
            TurnExecutionPolicy.connectionFailureMessage(
                IOException(ai.shyly.assistant.StreamLimits.TOO_LARGE_MESSAGE),
            ),
        )
        assertEquals(
            ai.shyly.assistant.StreamLimits.TOO_SLOW_MESSAGE,
            TurnExecutionPolicy.connectionFailureMessage(
                IOException(ai.shyly.assistant.StreamLimits.TOO_SLOW_MESSAGE),
            ),
        )
    }

    @Test
    fun httpFailuresDistinguishKindRetryableAndHint() {
        val auth = TurnExecutionPolicy.httpFailure(401)
        assertEquals(GatewayErrorKind.AUTH_EXPIRED, auth.kind)
        assertFalse(auth.retryable)

        val limited = TurnExecutionPolicy.httpFailure(429, "rate_limited", retryAfterSeconds = 17)
        assertEquals(GatewayErrorKind.RATE_LIMITED, limited.kind)
        assertTrue(limited.retryable)
        assertTrue(limited.displayMessage.contains("17 seconds"))

        val noBalance = TurnExecutionPolicy.httpFailure(402, "upstream_payment_required")
        assertEquals(GatewayErrorKind.PROVIDER_BALANCE, noBalance.kind)
        assertFalse(noBalance.retryable)
        assertTrue(noBalance.displayMessage.contains("balance"))
        assertTrue(noBalance.hint.contains("Top up"))

        val upstreamTimeout = TurnExecutionPolicy.httpFailure(504, "upstream_timeout")
        assertEquals(GatewayErrorKind.TIMEOUT, upstreamTimeout.kind)
        assertTrue(upstreamTimeout.retryable)

        val authTimeout = TurnExecutionPolicy.httpFailure(503, "auth_timeout")
        assertEquals(GatewayErrorKind.SERVICE_UNAVAILABLE, authTimeout.kind)
        assertTrue(authTimeout.message.contains("Sign-in"))
        assertTrue(authTimeout.retryable)

        val unavailable = TurnExecutionPolicy.httpFailure(502, "upstream_unavailable")
        assertEquals(GatewayErrorKind.SERVICE_UNAVAILABLE, unavailable.kind)
        assertTrue(unavailable.retryable)
        assertTrue(unavailable.displayMessage.contains("temporarily"))

        val empty = TurnExecutionPolicy.httpFailure(502, "empty_reply")
        assertEquals(GatewayErrorKind.EMPTY_REPLY, empty.kind)
        assertTrue(empty.retryable)

        // Rejected requests must not offer a retry that will fail identically.
        for (code in listOf(400, 403, 404, 413, 415)) {
            val rejected = TurnExecutionPolicy.httpFailure(code)
            assertEquals(GatewayErrorKind.REQUEST_REJECTED, rejected.kind)
            assertFalse(rejected.retryable)
        }
        assertTrue(TurnExecutionPolicy.httpFailure(413).hint.contains("new chat"))
    }

    @Test
    fun transportFailuresDistinguishOfflineTimeoutAndGatewayErrors() {
        val offline = TurnExecutionPolicy.transportFailure(
            UnknownHostException("Unable to resolve host \"gateway.example\""),
        )
        assertEquals(GatewayErrorKind.OFFLINE, offline.kind)
        assertTrue(offline.retryable)
        assertFalse(offline.displayMessage.contains("gateway.example"))

        assertEquals(
            GatewayErrorKind.OFFLINE,
            TurnExecutionPolicy.transportFailure(ConnectException("Connection refused")).kind,
        )
        assertEquals(
            GatewayErrorKind.TIMEOUT,
            TurnExecutionPolicy.transportFailure(SocketTimeoutException("timeout")).kind,
        )
        val ssl = TurnExecutionPolicy.transportFailure(SSLException("Trust anchor not found"))
        assertEquals(GatewayErrorKind.PROTOCOL, ssl.kind)
        assertFalse(ssl.retryable)

        // NDJSON error-event messages are classified, not blamed on the
        // user's connection.
        assertEquals(
            GatewayErrorKind.SERVICE_UNAVAILABLE,
            TurnExecutionPolicy.transportFailure(IOException("Upstream request failed.")).kind,
        )
        assertEquals(
            GatewayErrorKind.EMPTY_REPLY,
            TurnExecutionPolicy.transportFailure(IOException(TurnExecutionPolicy.EMPTY_REPLY_MESSAGE)).kind,
        )
        assertEquals(
            GatewayErrorKind.RATE_LIMITED,
            TurnExecutionPolicy.transportFailure(IOException("Too many requests.")).kind,
        )
        assertEquals(
            GatewayErrorKind.AUTH_EXPIRED,
            TurnExecutionPolicy.transportFailure(IOException("Valid Firebase sign-in required.")).kind,
        )
        assertEquals(
            GatewayErrorKind.TIMEOUT,
            TurnExecutionPolicy.transportFailure(
                IOException("The AI service took too long to reply. Please try again."),
            ).kind,
        )
        val invalidToolCall = TurnExecutionPolicy.transportFailure(
            IOException("The model returned an invalid tool call."),
        )
        assertEquals(GatewayErrorKind.PROTOCOL, invalidToolCall.kind)
        assertTrue(invalidToolCall.retryable)
    }
}
