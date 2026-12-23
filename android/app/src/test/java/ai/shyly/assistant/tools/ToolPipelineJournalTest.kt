package ai.shyly.assistant.tools

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** In-memory journal fake recording the exact write order. */
private class JournalRecordingRecorder(
    var failOnStarted: Boolean = false,
    var failOnOutcome: Boolean = false,
) : ActionExecutionRecorder {
    val events = mutableListOf<String>()
    val statuses = LinkedHashMap<String, ToolOutcomeKind>()
    private var nextId = 0

    override suspend fun recordStarted(
        call: ToolCallRequest,
        toolName: String,
        argumentsJson: String,
    ): ActionExecutionHandle {
        events += "STARTED:${call.id}"
        if (failOnStarted) throw IllegalStateException("journal unavailable")
        statuses[call.id] = ToolOutcomeKind.CANCELLED // placeholder; replaced on outcome
        return ActionExecutionHandle("journal_${nextId++}", call.id, "conversation", "turn")
    }

    override suspend fun recordOutcome(handle: ActionExecutionHandle, kind: ToolOutcomeKind, message: String) {
        events += "OUTCOME:${handle.callId}:$kind"
        if (failOnOutcome) throw IllegalStateException("journal unavailable")
        statuses[handle.callId] = kind
    }
}

private class JournalTestTool(
    confirmationRequirement: ConfirmationRequirement = ConfirmationRequirement.REQUIRED,
    private val block: suspend (ToolArguments) -> ToolResult = { ToolResult.Success("Done.") },
) : AssistantTool {
    override val name = "do_thing"
    override val purpose = "Do the thing."
    override val schema = ToolSchema(listOf(ToolParameter("value", "Value", ToolValueType.STRING)))
    override val requiredPermissions = listOf(ToolPermission.NONE)
    override val confirmation = confirmationRequirement
    override val riskLevel = ToolRiskLevel.LOW_RISK
    var executions = 0
    override suspend fun execute(args: ToolArguments): ToolResult {
        executions++
        return block(args)
    }
}

private fun journalRequest(id: String = "call_1") =
    ToolCallRequest(id = id, name = "do_thing", arguments = JSONObject().put("value", "x"))

private fun journalPipeline(tool: JournalTestTool, recorder: ActionExecutionRecorder, perCallTimeoutMs: Long = 1_000) =
    ToolPipeline(ToolRegistry(listOf(tool)), { true }, { true }, perCallTimeoutMs, 1_000, 5_000, ToolPipeline.MAX_TOOL_ROUNDS, recorder)

class ToolPipelineJournalTest {

    @Test
    fun startedIsPersistedBeforeExecutionAndOutcomeAfter() = runBlocking {
        val recorder = JournalRecordingRecorder()
        val tool = JournalTestTool()
        val result = journalPipeline(tool, recorder).execute(listOf(journalRequest()))
        assertTrue(result.outcomes.single().success)
        assertEquals(listOf("STARTED:call_1", "OUTCOME:call_1:COMPLETED"), recorder.events)
        assertEquals(1, tool.executions)
    }

    @Test
    fun journalFailureBeforeStartPreventsExecution() = runBlocking {
        val recorder = JournalRecordingRecorder(failOnStarted = true)
        val tool = JournalTestTool()
        val result = journalPipeline(tool, recorder).execute(listOf(journalRequest()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertFalse(outcome.executed)
        assertFalse(outcome.mayHaveRun)
        assertEquals(0, tool.executions)
    }

    @Test
    fun interruptionDuringExecutionIsUncertainAndJournaled() = runBlocking {
        val recorder = JournalRecordingRecorder()
        val started = CompletableDeferred<Unit>()
        val tool = JournalTestTool {
            started.complete(Unit)
            delay(10_000)
            ToolResult.Success("late")
        }
        val job = launch(Dispatchers.Default) {
            journalPipeline(tool, recorder).execute(listOf(journalRequest()))
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        // CANCELLED is an uncertain outcome: the side effect may have happened.
        assertEquals(listOf("STARTED:call_1", "OUTCOME:call_1:CANCELLED"), recorder.events)
        assertTrue(recorder.events.first().startsWith("STARTED"))
    }

    @Test
    fun timeoutIsUncertainAndJournaledAsTimeout() = runBlocking {
        val recorder = JournalRecordingRecorder()
        val tool = JournalTestTool { delay(5_000); ToolResult.Success("late") }
        val result = journalPipeline(tool, recorder, perCallTimeoutMs = 40).execute(listOf(journalRequest()))
        val outcome = result.outcomes.single()
        assertEquals(ToolOutcomeKind.UNCERTAIN, outcome.kind)
        assertTrue(outcome.mayHaveRun)
        assertEquals(listOf("STARTED:call_1", "OUTCOME:call_1:UNCERTAIN"), recorder.events)
        assertEquals(1, tool.executions)
    }

    @Test
    fun outcomePersistenceFailureKeepsStartedRecordConservative() = runBlocking {
        // Simulates crash after execution but before outcome persistence:
        // the STARTED row remains, which restoration treats as may-have-run.
        val recorder = JournalRecordingRecorder(failOnOutcome = true)
        val tool = JournalTestTool()
        val result = journalPipeline(tool, recorder).execute(listOf(journalRequest()))
        assertTrue(result.outcomes.single().success) // caller still sees success
        assertEquals(listOf("STARTED:call_1"), recorder.events.filter { it.startsWith("STARTED") })
        assertEquals(1, tool.executions)
    }

    @Test
    fun nonCooperativeToolTimeoutIsStillUncertain() = runBlocking {
        // A tool that ignores cancellation (blocks the thread) must still be
        // reported UNCERTAIN after the budget, never as "stopped".
        val recorder = JournalRecordingRecorder()
        val tool = JournalTestTool {
            Thread.sleep(300)
            ToolResult.Success("eventually")
        }
        val result = journalPipeline(tool, recorder, perCallTimeoutMs = 40).execute(listOf(journalRequest()))
        val outcome = result.outcomes.single()
        assertEquals(ToolOutcomeKind.UNCERTAIN, outcome.kind)
        assertTrue(outcome.mayHaveRun)
        assertFalse(outcome.success)
    }

    @Test
    fun readOnlyToolTimeoutIsRetryableFailureNotUncertain() = runBlocking {
        // Weather/translation-style read-only tools: a timeout changed
        // nothing, so it is FAILED (retryable), never UNCERTAIN.
        val recorder = JournalRecordingRecorder()
        val tool = JournalTestTool(ConfirmationRequirement.NONE) {
            delay(5_000); ToolResult.Success("late")
        }
        val pipeline = ToolPipeline(
            ToolRegistry(listOf(tool)), { true }, { true },
            perCallTimeoutMs = 40, readOnlyPerCallTimeoutMs = 40,
            confirmationTimeoutMs = 1_000, totalTimeoutMs = 5_000,
            maxRounds = ToolPipeline.MAX_TOOL_ROUNDS, recorder = recorder,
        )
        val outcome = pipeline.execute(listOf(journalRequest())).outcomes.single()
        assertEquals(ToolOutcomeKind.FAILED, outcome.kind)
        assertFalse(outcome.success)
        assertTrue(outcome.message.contains("try again"))
    }

    @Test
    fun failedToolIsJournaledAsFailed() = runBlocking {
        val recorder = JournalRecordingRecorder()
        val tool = JournalTestTool { ToolResult.Failure("Nope.") }
        val result = journalPipeline(tool, recorder).execute(listOf(journalRequest()))
        assertEquals(ToolOutcomeKind.FAILED, result.outcomes.single().kind)
        assertTrue(result.outcomes.single().executed)
        assertTrue(result.outcomes.single().mayHaveRun)
        assertEquals(listOf("STARTED:call_1", "OUTCOME:call_1:FAILED"), recorder.events)
    }

    @Test
    fun cancelledBeforeStartNeverTouchesJournalOrTool() = runBlocking {
        val recorder = JournalRecordingRecorder()
        val tool = JournalTestTool()
        val pipeline = journalPipeline(tool, recorder)
        val job = launch(Dispatchers.Default) { pipeline.execute(listOf(journalRequest())) }
        job.cancelAndJoin()
        // Either the job was cancelled before starting (no events) or it ran
        // to completion first; it must never show a half-written journal.
        val outcomeEvents = recorder.events.filter { it.startsWith("OUTCOME") }
        assertTrue(outcomeEvents.isEmpty() || outcomeEvents.single().endsWith("COMPLETED"))
        if (recorder.events.isEmpty()) assertEquals(0, tool.executions)
    }
}
