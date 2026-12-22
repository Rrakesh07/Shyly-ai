package ai.shyly.assistant.tools

import ai.shyly.assistant.voice.VoiceAssistantController
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolConfirmationGateTest {
    private fun request(label: String = "Send message") =
        ToolConfirmationRequest(toolName = "send_message", label = label, details = "to: friend")

    @Test
    fun approvalResolvesOnlyMatchingPromptOnce() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val prompt = gate.begin(request())
        assertEquals(prompt, gate.currentPrompt())
        val decision = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitDecision(prompt.id) }

        assertTrue(gate.approve(prompt.id))
        assertTrue(decision.await())
        assertNull(gate.currentPrompt())
        assertFalse(gate.approve(prompt.id))
        assertFalse(gate.deny(prompt.id))
    }

    @Test
    fun denialResolvesFalseAndCannotBeOverriddenByApproval() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val prompt = gate.begin(request())
        val decision = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitDecision(prompt.id) }

        assertTrue(gate.deny(prompt.id))
        assertFalse(decision.await())
        assertFalse(gate.approve(prompt.id))
        assertNull(gate.currentPrompt())
    }

    @Test
    fun staleIdsCannotDecideSupersedingPrompt() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val first = gate.begin(request("first"))
        val decision = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitDecision(first.id) }
        val second = gate.begin(request("second"))

        assertFalse(decision.await())
        assertTrue(gate.currentPrompt()?.id == second.id)
        assertFalse(gate.approve(first.id))
        assertFalse(gate.deny(first.id))
        assertFalse(gate.awaitDecision(first.id))
        assertTrue(gate.approve(second.id))
        assertFalse(gate.approve(first.id))
        assertNull(gate.currentPrompt())
    }

    @Test
    fun unknownPromptIdResolvesFalseWithoutAffectingPendingPrompt() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val prompt = gate.begin(request())

        assertFalse(gate.approve(prompt.id + 99))
        assertFalse(gate.deny(prompt.id + 99))
        assertTrue(gate.currentPrompt()?.id == prompt.id)
        val decision = async(start = CoroutineStart.UNDISPATCHED) {
            gate.awaitDecision(prompt.id + 99)
        }
        assertFalse(decision.await())
        assertTrue(gate.currentPrompt()?.id == prompt.id)
        assertTrue(gate.deny(prompt.id))
    }

    @Test
    fun clearIfCurrentCannotClearNewerPrompt() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val first = gate.begin(request("first"))
        val second = gate.begin(request("second"))

        assertFalse(gate.clearIfCurrent(first.id))
        assertTrue(gate.currentPrompt()?.id == second.id)
        assertTrue(gate.clearIfCurrent(second.id))
        assertNull(gate.currentPrompt())
    }

    @Test
    fun invalidationFailsClosedAndRejectsLateApproval() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val prompt = gate.begin(request())
        val decision = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitDecision(prompt.id) }

        assertTrue(gate.invalidatePending())
        assertFalse(decision.await())
        assertNull(gate.currentPrompt())
        assertFalse(gate.approve(prompt.id))
    }

    @Test
    fun cancellationClearsPromptAndNeverBecomesApproval() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val prompt = gate.begin(request())
        var result: Boolean? = null
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
            result = gate.awaitDecision(prompt.id)
        }

        assertNull(result)
        waiting.cancelAndJoin()
        assertTrue(waiting.isCancelled)
        assertNull(result)
        assertNull(gate.currentPrompt())
        assertFalse(gate.approve(prompt.id))
        assertFalse(gate.deny(prompt.id))
    }

    @Test
    fun timeoutCancellationClearsPromptBeforeLateApproval() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val prompt = gate.begin(request())

        val result = withTimeoutOrNull(40L) { gate.awaitDecision(prompt.id) }

        assertNull(result)
        assertNull(gate.currentPrompt())
        assertFalse(gate.approve(prompt.id))
    }

    @Test
    fun sharedDeadlinesMatchPipelineAndVoiceDefaults() {
        assertEquals(300_000L, ToolConfirmationDeadlines.DECISION_WINDOW_MS)
        assertEquals(600_000L, ToolConfirmationDeadlines.HARD_CAP_MS)
        assertEquals(ToolConfirmationDeadlines.DECISION_WINDOW_MS, ToolPipeline.DEFAULT_CONFIRMATION_TIMEOUT_MS)
        assertEquals(ToolConfirmationDeadlines.DECISION_WINDOW_MS, VoiceAssistantController.DEFAULT_CONFIRMATION_WAIT_TIMEOUT_MS)
        assertEquals(ToolConfirmationDeadlines.HARD_CAP_MS, VoiceAssistantController.DEFAULT_CONFIRMATION_HARD_CAP_MS)
        assertTrue(ToolPipeline.DEFAULT_CONFIRMATION_TIMEOUT_MS <= VoiceAssistantController.DEFAULT_CONFIRMATION_HARD_CAP_MS)
    }
}
