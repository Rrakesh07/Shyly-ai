package ai.shyly.assistant.tools

import ai.shyly.assistant.data.chat.ActionExecutionRecord
import ai.shyly.assistant.data.chat.ActionExecutionStatus
import ai.shyly.assistant.data.chat.ActionRestorationPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class TestTool(
    override val name: String = "do_thing",
    override val purpose: String = "Do the thing.",
    override val schema: ToolSchema = ToolSchema(listOf(
        ToolParameter("value", "Value to use", ToolValueType.STRING),
    )),
    override val requiredPermissions: List<ToolPermission> = listOf(ToolPermission.NONE),
    override val confirmation: ConfirmationRequirement = ConfirmationRequirement.NONE,
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW_RISK,
    private val block: suspend (ToolArguments) -> ToolResult = { ToolResult.Success("Done.") },
) : AssistantTool {
    var executions = 0
    override suspend fun execute(args: ToolArguments): ToolResult {
        executions++
        return block(args)
    }
}

private fun request(name: String = "do_thing", id: String = "call_1", value: String = "x") =
    ToolCallRequest(id = id, name = name, arguments = JSONObject().put("value", value))

private fun pipeline(
    registry: ToolRegistry,
    hasPermission: (ToolPermission) -> Boolean = { true },
    confirm: suspend (ToolConfirmationRequest) -> Boolean = { true },
    perCallTimeoutMs: Long = 1_000,
    confirmationTimeoutMs: Long = 1_000,
    totalTimeoutMs: Long = 5_000,
    maxRounds: Int = ToolPipeline.MAX_TOOL_ROUNDS,
    recorder: ActionExecutionRecorder = NoopActionExecutionRecorder,
) = ToolPipeline(registry, hasPermission, confirm, perCallTimeoutMs, confirmationTimeoutMs, totalTimeoutMs, maxRounds, recorder)

class ToolPipelineTest {
    @Test
    fun executesMultipleCallsInOrderWithMatchingIds() = runBlocking {
        val one = TestTool(name = "one") { ToolResult.Success("first") }
        val two = TestTool(name = "two") { ToolResult.Success("second") }
        val result = pipeline(ToolRegistry(listOf(one, two))).execute(
            listOf(request(name = "one", id = "call_a"), request(name = "two", id = "call_b")),
        )
        assertEquals(null, result.fatalReason)
        assertEquals(listOf("call_a", "call_b"), result.outcomes.map { it.call.id })
        assertEquals(listOf(true, true), result.outcomes.map { it.success })
        assertEquals(listOf("first", "second"), result.outcomes.map { it.message })
        assertEquals(1, one.executions)
        assertEquals(1, two.executions)
    }

    @Test
    fun unknownOrMalformedCallsStopTheWholeRoundBeforeAnythingRuns() = runBlocking {
        val tool = TestTool()
        val registry = ToolRegistry(listOf(tool))
        val unknown = pipeline(registry).execute(listOf(request(name = "missing")))
        assertTrue(unknown.fatalReason != null)
        assertEquals(0, tool.executions)

        val malformed = pipeline(registry).execute(listOf(
            request(id = "call_ok"),
            request(id = "call_bad", value = "   "),
        ))
        assertTrue(malformed.fatalReason != null)
        assertEquals(0, tool.executions)
    }

    @Test
    fun missingPermissionFailsOnlyThatCall() = runBlocking {
        val phone = TestTool(name = "dial", requiredPermissions = listOf(ToolPermission.CALL_PHONE))
        val plain = TestTool(name = "open")
        val result = pipeline(
            ToolRegistry(listOf(phone, plain)),
            hasPermission = { it != ToolPermission.CALL_PHONE },
        ).execute(listOf(request(name = "dial", id = "call_1"), request(name = "open", id = "call_2")))
        assertFalse(result.outcomes[0].success)
        assertFalse(result.outcomes[0].executed)
        assertTrue(result.outcomes[0].message.contains("permission", ignoreCase = true))
        assertTrue(result.outcomes[1].success)
        assertEquals(0, phone.executions)
        assertEquals(1, plain.executions)
    }

    @Test
    fun requiredConfirmationGatesExecution() = runBlocking {
        val denied = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val blocked = pipeline(ToolRegistry(listOf(denied)), confirm = { false })
            .execute(listOf(request()))
        assertFalse(blocked.outcomes.single().success)
        assertFalse(blocked.outcomes.single().executed)
        assertEquals(0, denied.executions)

        val approved = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val allowed = pipeline(ToolRegistry(listOf(approved)), confirm = { true })
            .execute(listOf(request()))
        assertTrue(allowed.outcomes.single().success)
        assertEquals(1, approved.executions)
    }

    @Test
    fun confirmationTimeoutIsAnHonestFailure() = runBlocking {
        val tool = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val result = pipeline(ToolRegistry(listOf(tool)), confirmationTimeoutMs = 40, confirm = {
            delay(5_000)
            true
        }).execute(listOf(request()))
        assertFalse(result.outcomes.single().success)
        assertEquals(0, tool.executions)
    }

    @Test
    fun executionTimeoutIsUncertainNeverClaimedStoppedOrRetryable() = runBlocking {
        val tool = TestTool(confirmation = ConfirmationRequirement.REQUIRED) { delay(5_000); ToolResult.Success("late") }
        val result = pipeline(ToolRegistry(listOf(tool)), perCallTimeoutMs = 40)
            .execute(listOf(request()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.UNCERTAIN, outcome.kind)
        assertFalse(outcome.executed)
        assertTrue(outcome.mayHaveRun)
        assertTrue(outcome.message.contains("may not have finished"))
        assertFalse(outcome.message.contains("stopped it"))
        assertEquals(1, tool.executions)
    }

    @Test
    fun cancellationPropagatesWithoutReportingSuccess() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val tool = TestTool {
            started.complete(Unit)
            delay(10_000)
            ToolResult.Success("should not finish")
        }
        val subject = pipeline(ToolRegistry(listOf(tool)))
        val job = launch(Dispatchers.Default) { subject.execute(listOf(request())) }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(1, tool.executions)
    }

    @Test
    fun atMostThreeToolRoundsRun() = runBlocking {
        val tool = TestTool()
        val subject = pipeline(ToolRegistry(listOf(tool)))
        repeat(3) {
            val result = subject.execute(listOf(request(id = "call_$it", value = "x$it")))
            assertEquals(null, result.fatalReason)
        }
        assertEquals(3, tool.executions)
        assertEquals(false, subject.canExecuteRound())
        val over = subject.execute(listOf(request(id = "call_over")))
        assertEquals(ToolPipeline.ROUND_LIMIT, over.fatalReason)
        assertEquals(3, tool.executions)
    }

    @Test
    fun duplicateIdsAndTooManyCallsAreRejected() = runBlocking {
        val tool = TestTool()
        val duplicate = pipeline(ToolRegistry(listOf(tool)))
            .execute(listOf(request(id = "call_1"), request(id = "call_1")))
        assertTrue(duplicate.fatalReason != null)
        val tooMany = pipeline(ToolRegistry(listOf(tool))).execute(
            (0..8).map { request(id = "call_$it") },
        )
        assertTrue(tooMany.fatalReason != null)
        assertEquals(0, tool.executions)
    }

    @Test
    fun resultsAreValidatedAndBounded() = runBlocking {
        val blank = TestTool { ToolResult.Success("   ") }
        val blankResult = pipeline(ToolRegistry(listOf(blank))).execute(listOf(request()))
        assertFalse(blankResult.outcomes.single().success)

        val huge = TestTool { ToolResult.Success("x".repeat(4_000)) }
        val hugeResult = pipeline(ToolRegistry(listOf(huge))).execute(listOf(request()))
        assertTrue(hugeResult.outcomes.single().success)
        assertTrue(hugeResult.outcomes.single().message.length <= ToolSchema.MAX_RESULT_CHARS)
    }

    @Test
    fun activityIsReportedOnlyForRealPhases() = runBlocking {
        val tool = TestTool()
        val seen = mutableListOf<ToolExecutionPhase>()
        pipeline(ToolRegistry(listOf(tool))).execute(listOf(request())) { activity ->
            if (activity != null) seen += activity.phase
        }
        assertEquals(listOf(ToolExecutionPhase.RUNNING), seen)

        val confirming = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val confirmationSeen = mutableListOf<ToolExecutionPhase>()
        pipeline(ToolRegistry(listOf(confirming)), confirm = { false })
            .execute(listOf(request())) { activity -> if (activity != null) confirmationSeen += activity.phase }
        assertEquals(listOf(ToolExecutionPhase.AWAITING_CONFIRMATION), confirmationSeen)
    }

    @Test
    fun optionalConfirmationStillPromptsAndIsNeverABypass() = runBlocking {
        val tool = TestTool(confirmation = ConfirmationRequirement.OPTIONAL)
        var prompts = 0
        val denied = pipeline(ToolRegistry(listOf(tool)), confirm = { prompts++; false })
            .execute(listOf(request()))
        assertEquals(1, prompts)
        assertFalse(denied.outcomes.single().success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, denied.outcomes.single().kind)
        assertEquals(0, tool.executions)

        val approved = TestTool(confirmation = ConfirmationRequirement.OPTIONAL)
        val allowed = pipeline(ToolRegistry(listOf(approved)), confirm = { prompts++; true })
            .execute(listOf(request()))
        assertTrue(allowed.outcomes.single().success)
        assertEquals(1, approved.executions)
    }

    @Test
    fun sensitiveActionAlwaysPromptsEvenWithNoPermissionAndNoDeclaredConfirmation() = runBlocking {
        val tool = TestTool(riskLevel = ToolRiskLevel.SENSITIVE)
        var prompts = 0
        val denied = pipeline(ToolRegistry(listOf(tool)), confirm = { prompts++; false })
            .execute(listOf(request()))
        assertEquals(1, prompts)
        assertEquals(0, tool.executions)
        assertEquals(ToolOutcomeKind.NOT_STARTED, denied.outcomes.single().kind)
    }

    @Test
    fun explicitLowRiskActionRunsWithoutConfirmation() = runBlocking {
        val tool = TestTool(riskLevel = ToolRiskLevel.LOW_RISK)
        var prompts = 0
        val result = pipeline(ToolRegistry(listOf(tool)), confirm = { prompts++; false })
            .execute(listOf(request()))
        assertTrue(result.outcomes.single().success)
        assertEquals(1, tool.executions)
        assertEquals(0, prompts)
    }

    @Test
    fun journalStartedIsWrittenBeforeExecutionAndOutcomeAfter() = runBlocking {
        val events = mutableListOf<String>()
        val tool = TestTool { events += "executed"; ToolResult.Success("done") }
        val recorder = RecordingRecorder(events)
        val result = pipeline(ToolRegistry(listOf(tool)), recorder = recorder).execute(listOf(request()))
        assertEquals(listOf("started:call_1", "executed", "outcome:call_1:COMPLETED"), events)
        assertEquals(ToolOutcomeKind.COMPLETED, result.outcomes.single().kind)
        assertEquals(ToolOutcomeKind.COMPLETED, recorder.outcomes["call_1"])
    }

    @Test
    fun journalFailureBeforeExecutionPreventsTheSideEffect() = runBlocking {
        val tool = TestTool()
        val recorder = RecordingRecorder(mutableListOf(), failStarted = true)
        val result = pipeline(ToolRegistry(listOf(tool)), recorder = recorder).execute(listOf(request()))
        val outcome = result.outcomes.single()
        assertEquals(0, tool.executions)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertFalse(outcome.mayHaveRun)
        assertFalse(recorder.outcomes.containsKey("call_1"))
    }

    @Test
    fun timeoutRecordsAnUncertainOutcomeThatBlocksRetry() = runBlocking {
        val recorder = RecordingRecorder(mutableListOf())
        val tool = TestTool(confirmation = ConfirmationRequirement.REQUIRED) { delay(5_000); ToolResult.Success("late") }
        val result = pipeline(
            ToolRegistry(listOf(tool)),
            perCallTimeoutMs = 40,
            recorder = recorder,
        ).execute(listOf(request()))
        val outcome = result.outcomes.single()
        assertEquals(ToolOutcomeKind.UNCERTAIN, outcome.kind)
        assertTrue(outcome.mayHaveRun)
        assertEquals(ToolOutcomeKind.UNCERTAIN, recorder.outcomes["call_1"])
        assertEquals(
            false,
            ActionRestorationPolicy.mayRetry(listOf(startedRecord("call_1"))),
        )
    }

    @Test
    fun cancellationWhileRunningRecordsCancelledAndBlocksRetry() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val recorder = RecordingRecorder(mutableListOf())
        val tool = TestTool {
            started.complete(Unit)
            delay(10_000)
            ToolResult.Success("should not finish")
        }
        val subject = pipeline(ToolRegistry(listOf(tool)), recorder = recorder)
        val job = launch(Dispatchers.Default) { subject.execute(listOf(request())) }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(ToolOutcomeKind.CANCELLED, recorder.outcomes["call_1"])
        assertEquals(false, ActionRestorationPolicy.mayRetry(listOf(startedRecord("call_1"))))
    }

    @Test
    fun coordinatorApprovalRunsOnceAndDenialNeverRunsOrJournals() = runBlocking {
        val approvedGate = ToolConfirmationCoordinator()
        val approvedTool = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val approvedRecorder = RecordingRecorder(mutableListOf())
        val approvedPipeline = pipeline(
            ToolRegistry(listOf(approvedTool)),
            confirm = coordinatorConfirm(approvedGate),
            recorder = approvedRecorder,
        )
        val approvedJob = async(Dispatchers.Default) { approvedPipeline.execute(listOf(request())) }
        val approvedPrompt = awaitPrompt(approvedGate)
        assertTrue(approvedGate.approve(approvedPrompt.id))
        val approved = approvedJob.await()
        assertTrue(approved.outcomes.single().success)
        assertEquals(1, approvedTool.executions)
        assertEquals(ToolOutcomeKind.COMPLETED, approvedRecorder.outcomes["call_1"])

        val deniedGate = ToolConfirmationCoordinator()
        val deniedTool = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val deniedRecorder = RecordingRecorder(mutableListOf())
        val deniedPipeline = pipeline(
            ToolRegistry(listOf(deniedTool)),
            confirm = coordinatorConfirm(deniedGate),
            recorder = deniedRecorder,
        )
        val deniedJob = async(Dispatchers.Default) { deniedPipeline.execute(listOf(request())) }
        val deniedPrompt = awaitPrompt(deniedGate)
        assertTrue(deniedGate.deny(deniedPrompt.id))
        val denied = deniedJob.await()
        assertFalse(denied.outcomes.single().success)
        assertFalse(denied.outcomes.single().executed)
        assertEquals(ToolOutcomeKind.NOT_STARTED, denied.outcomes.single().kind)
        assertEquals(0, deniedTool.executions)
        assertNull(deniedGate.currentPrompt())
        assertFalse(deniedGate.approve(deniedPrompt.id))
        assertTrue(deniedRecorder.events.isEmpty())
    }

    @Test
    fun confirmationTimeoutClearsPromptAndLateApprovalCannotExecute() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val tool = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val recorder = RecordingRecorder(mutableListOf())
        var promptId = -1L
        val subject = pipeline(
            ToolRegistry(listOf(tool)),
            confirm = { request ->
                val prompt = gate.begin(request)
                promptId = prompt.id
                try {
                    gate.awaitDecision(prompt.id)
                } finally {
                    gate.clearIfCurrent(prompt.id)
                }
            },
            confirmationTimeoutMs = 50,
            recorder = recorder,
        )

        val result = subject.execute(listOf(request()))

        assertTrue(promptId > 0)
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertFalse(outcome.executed)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertEquals(0, tool.executions)
        assertNull(gate.currentPrompt())
        assertFalse(gate.approve(promptId))
        assertTrue(recorder.events.isEmpty())
    }

    @Test
    fun cancellationWhileAwaitingConfirmationNeverApprovesOrExecutes() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val tool = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val recorder = RecordingRecorder(mutableListOf())
        val promptReady = CompletableDeferred<PendingToolConfirmation>()
        val subject = pipeline(
            ToolRegistry(listOf(tool)),
            confirm = { request ->
                val prompt = gate.begin(request)
                promptReady.complete(prompt)
                try {
                    gate.awaitDecision(prompt.id)
                } finally {
                    gate.clearIfCurrent(prompt.id)
                }
            },
            recorder = recorder,
        )
        val job = launch(Dispatchers.Default) { subject.execute(listOf(request())) }
        val prompt = withTimeout(1_000L) { promptReady.await() }
        assertNotNull(gate.currentPrompt())

        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertNull(gate.currentPrompt())
        assertEquals(0, tool.executions)
        assertFalse(gate.approve(prompt.id))
        assertTrue(recorder.events.isEmpty())
    }

    @Test
    fun approvalAfterDeadlineRaceIsRejectedAndNeverExecutes() = runBlocking {
        val gate = ToolConfirmationCoordinator()
        val tool = TestTool(confirmation = ConfirmationRequirement.REQUIRED)
        val recorder = RecordingRecorder(mutableListOf())
        var prompt: PendingToolConfirmation? = null
        val promptReady = CompletableDeferred<PendingToolConfirmation>()
        val subject = pipeline(
            ToolRegistry(listOf(tool)),
            confirm = { request ->
                val started = gate.begin(request).also {
                    prompt = it
                    promptReady.complete(it)
                }
                try {
                    gate.awaitDecision(started.id)
                } finally {
                    gate.clearIfCurrent(started.id)
                }
            },
            confirmationTimeoutMs = 40,
            recorder = recorder,
        )
        val job = async(Dispatchers.Default) { subject.execute(listOf(request())) }
        val started = withTimeout(1_000L) { promptReady.await() }
        val result = withTimeout(1_000L) { job.await() }

        assertEquals(started.id, prompt?.id)
        assertEquals(ToolOutcomeKind.NOT_STARTED, result.outcomes.single().kind)
        assertFalse(gate.approve(started.id))
        assertNull(gate.currentPrompt())
        assertEquals(0, tool.executions)
        assertTrue(recorder.events.isEmpty())
    }

    @Test
    fun lostOutcomeWriteLeavesStartedRowAndStillBlocksRetry() = runBlocking {
        val recorder = RecordingRecorder(mutableListOf(), failOutcome = true)
        val tool = TestTool()
        val result = pipeline(ToolRegistry(listOf(tool)), recorder = recorder).execute(listOf(request()))
        assertEquals(1, tool.executions)
        assertTrue(result.outcomes.single().success)
        // The outcome write failed, so only the durable STARTED marker remains.
        assertFalse(recorder.outcomes.containsKey("call_1"))
        assertEquals(false, ActionRestorationPolicy.mayRetry(listOf(startedRecord("call_1"))))
    }
}

private fun coordinatorConfirm(
    gate: ToolConfirmationCoordinator,
): suspend (ToolConfirmationRequest) -> Boolean = { request ->
    val prompt = gate.begin(request)
    try {
        gate.awaitDecision(prompt.id)
    } finally {
        gate.clearIfCurrent(prompt.id)
    }
}

private suspend fun awaitPrompt(gate: ToolConfirmationCoordinator): PendingToolConfirmation =
    withTimeout(1_000L) {
        while (true) {
            val prompt = gate.currentPrompt()
            if (prompt != null) return@withTimeout prompt
            yield()
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

private fun startedRecord(callId: String) = ActionExecutionRecord(
    id = "journal_$callId",
    callId = callId,
    conversationId = "conversation",
    turnMessageId = "turn",
    toolName = "do_thing",
    argumentsJson = "{}",
    status = ActionExecutionStatus.STARTED,
)

private class RecordingRecorder(
    val events: MutableList<String>,
    private val failStarted: Boolean = false,
    private val failOutcome: Boolean = false,
) : ActionExecutionRecorder {
    val outcomes = mutableMapOf<String, ToolOutcomeKind>()
    private var nextId = 0

    override suspend fun recordStarted(
        call: ToolCallRequest,
        toolName: String,
        argumentsJson: String,
    ): ActionExecutionHandle {
        events += "started:${call.id}"
        if (failStarted) throw IllegalStateException("journal unavailable")
        return ActionExecutionHandle("journal_${nextId++}", call.id, "conversation", "turn")
    }

    override suspend fun recordOutcome(handle: ActionExecutionHandle, kind: ToolOutcomeKind, message: String) {
        events += "outcome:${handle.callId}:$kind"
        if (failOutcome) throw IllegalStateException("journal unavailable")
        outcomes[handle.callId] = kind
    }
}
