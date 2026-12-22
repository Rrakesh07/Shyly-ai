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
import java.net.SocketTimeoutException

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
        // Controlled gateway protocol messages remain useful to the user.
        assertEquals(
            "Gateway closed before completing the reply",
            TurnExecutionPolicy.connectionFailureMessage(IOException("Gateway closed before completing the reply")),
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
}
