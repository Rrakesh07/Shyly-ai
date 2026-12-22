package ai.shyly.assistant.voice

import ai.shyly.assistant.Status
import ai.shyly.assistant.tools.AssistantTool
import ai.shyly.assistant.tools.ConfirmationRequirement
import ai.shyly.assistant.tools.ToolArguments
import ai.shyly.assistant.tools.ToolCallRequest
import ai.shyly.assistant.tools.ToolExecutionPhase
import ai.shyly.assistant.tools.ToolParameter
import ai.shyly.assistant.tools.ToolPermission
import ai.shyly.assistant.tools.ToolPipeline
import ai.shyly.assistant.tools.ToolRegistry
import ai.shyly.assistant.tools.ToolResult
import ai.shyly.assistant.tools.ToolRiskLevel
import ai.shyly.assistant.tools.ToolSchema
import ai.shyly.assistant.tools.ToolValueType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Integration tests for the production deadline polling mechanism. The monitor
 * is driven with an injected clock and delay so the full 120s/300s/600s
 * behaviour is exercised without real-time sleeps. Every test keeps the
 * controller in PROCESSING while the monitor polls, proving the loop does not
 * depend on observable state changes.
 */
class VoiceDeadlineMonitorTest {
    @Test fun processingWithoutUpdatesTimesOutWhileStateStaysUnchanged() {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock)
        harness.submit("Anyone there?")
        val observed = mutableListOf<VoiceState>()
        val monitor = monitor(harness, clock, delayFor = { step ->
            observed.add(harness.controller.state)
            clock.advance(step)
        })

        monitor.start()

        assertTrue("expected at least one pre-deadline tick", observed.isNotEmpty())
        assertTrue("polling changed the state before expiry", observed.all { it == VoiceState.PROCESSING })
        assertEquals(VoiceAssistantController.DEFAULT_RESPONSE_TIMEOUT_MS, clock.now - 10_000L)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertTrue(harness.controller.errorMessage.contains("too long"))
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertFalse(monitor.isPolling)
    }

    @Test fun pollingContinuesWhenConfirmationBecomesActive() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock)
        harness.submit("Send it?")
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var gated = false
        val observed = mutableListOf<VoiceState>()
        val monitor = monitor(harness, clock, delayFor = { step ->
            if (!gated) {
                gated = true
                entered.complete(Unit)
                gate.await()
            }
            observed.add(harness.controller.state)
            clock.advance(step)
        })

        monitor.start()
        withTimeout(1_000L) { entered.await() }
        assertTrue(monitor.isPolling)

        harness.controller.beginConfirmationWait(nowMs = clock.now)
        assertTrue(harness.controller.isConfirmingWaitActive())
        gate.complete(Unit)

        assertEquals(VoiceAssistantController.DEFAULT_CONFIRMATION_WAIT_TIMEOUT_MS, clock.now - 10_000L)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertFalse(monitor.isPolling)
        assertTrue("confirmation wait should have stayed under polling", observed.isNotEmpty())
    }

    @Test fun confirmationWaitReachesSoftExpiry() {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock)
        harness.submit("Send it?")
        val start = clock.now
        harness.controller.beginConfirmationWait(nowMs = start)
        val monitor = monitor(harness, clock)

        monitor.start()

        assertEquals(VoiceAssistantController.DEFAULT_CONFIRMATION_WAIT_TIMEOUT_MS, clock.now - start)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertTrue(harness.controller.errorMessage.contains("too long"))
        assertFalse(harness.controller.isAwaitingConfirmation(nowMs = clock.now))
        assertFalse(monitor.isPolling)
    }

    @Test fun confirmationWaitReachesHardCapWhenChecksAreDelayed() {
        // The soft window is deliberately longer than the hard cap: only the
        // hard-cap branch can end this wait, so this test cannot pass through
        // the soft-expiry path by accident.
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(
            clock = clock,
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 60_000L,
            confirmationHardCapMs = 10_000L,
        )
        harness.submit("Send it?")
        val start = clock.now
        harness.controller.beginConfirmationWait(nowMs = start)
        val monitor = monitor(harness, clock, pollIntervalMs = 10_000L)

        monitor.start()

        assertEquals(10_000L, clock.now - start)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertTrue(harness.controller.errorMessage.contains("too long"))
        assertFalse(harness.controller.isAwaitingConfirmation(nowMs = clock.now))
        assertFalse(monitor.isPolling)
    }

    @Test fun confirmationCompletionEndsWaitAndTheResponseDeadlineStillApplies() {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(
            clock = clock,
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 300_000L,
            confirmationHardCapMs = 600_000L,
        )
        harness.submit("Send it?")
        val start = clock.now
        harness.controller.beginConfirmationWait(nowMs = start)
        clock.advance(30_000L)
        assertTrue(harness.controller.isAwaitingConfirmation(nowMs = clock.now))

        harness.controller.endConfirmationWait(nowMs = clock.now)

        assertFalse(harness.controller.isAwaitingConfirmation(nowMs = clock.now))
        val monitor = monitor(harness, clock)
        monitor.start()
        assertEquals(31_000L, clock.now - start)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertTrue(harness.controller.errorMessage.contains("too long"))
        assertFalse(monitor.isPolling)
    }

    @Test fun endingConfirmationWhilePollingRestoresResponseDeadline() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(
            clock = clock,
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 300_000L,
            confirmationHardCapMs = 600_000L,
        )
        harness.submit("Send it?")
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var gated = false
        val monitor = monitor(harness, clock, delayFor = { step ->
            if (!gated) {
                gated = true
                entered.complete(Unit)
                gate.await()
            }
            clock.advance(step)
        })

        monitor.start()
        withTimeout(1_000L) { entered.await() }
        assertTrue(monitor.isPolling)

        val waitStart = clock.now
        harness.controller.beginConfirmationWait(nowMs = waitStart)
        val endAt = waitStart + 30_000L
        clock.advance(30_000L)
        assertTrue(harness.controller.isAwaitingConfirmation(nowMs = endAt))
        harness.controller.endConfirmationWait(nowMs = endAt)
        gate.complete(Unit)

        assertEquals(1_000L, clock.now - endAt)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertTrue(harness.controller.errorMessage.contains("too long"))
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertFalse(monitor.isPolling)
    }

    @Test fun startIsInertWhenNeitherDeadlineIsActive() {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock)
        val monitor = monitor(harness, clock)

        monitor.start()
        assertFalse(monitor.isPolling)
        monitor.stop()
        assertFalse(monitor.isPolling)
        assertEquals(VoiceState.LISTENING, harness.controller.state)
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertFalse(harness.controller.isConfirmingWaitActive())
    }

    @Test fun stopAllStopsPolling() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock, responseTimeoutMs = 60_000L)
        harness.submit("Question")
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var delayCalls = 0
        val monitor = monitor(harness, clock, delayFor = {
            delayCalls++
            entered.complete(Unit)
            gate.await()
        })

        monitor.start()
        withTimeout(1_000L) { entered.await() }
        assertTrue(monitor.isPolling)

        harness.controller.stopAll()
        gate.complete(Unit)
        awaitStopped(monitor)

        assertFalse(monitor.isPolling)
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertEquals(VoiceState.IDLE, harness.controller.state)
        assertEquals(1, delayCalls)
    }

    @Test fun releaseStopsPolling() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock, responseTimeoutMs = 60_000L)
        harness.submit("Question")
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val monitor = monitor(harness, clock, delayFor = {
            entered.complete(Unit)
            gate.await()
        })

        monitor.start()
        withTimeout(1_000L) { entered.await() }
        assertTrue(monitor.isPolling)

        harness.controller.release()
        gate.complete(Unit)
        awaitStopped(monitor)

        assertFalse(monitor.isPolling)
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertEquals(1, harness.speech.releaseCount)
        assertEquals(1, harness.output.releaseCount)
    }

    @Test fun scopeCancellationStopsPollingCleanly() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock, responseTimeoutMs = 60_000L)
        harness.submit("Question")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val entered = CompletableDeferred<Unit>()
        val monitor = VoiceDeadlineMonitor(
            controller = harness.controller,
            scope = scope,
            pollIntervalMs = 250L,
            nowMs = { clock.now },
            delayFor = {
                entered.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            },
        )

        monitor.start()
        withTimeout(1_000L) { entered.await() }
        assertTrue(monitor.isPolling)

        scope.cancel()
        awaitStopped(monitor)

        assertFalse(monitor.isPolling)
        assertEquals(VoiceState.PROCESSING, harness.controller.state)
    }

    @Test fun repeatedStartDoesNotCreateDuplicatePollingLoops() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock, responseTimeoutMs = 60_000L)
        harness.submit("Question")
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var delayCalls = 0
        val monitor = monitor(harness, clock, delayFor = {
            delayCalls++
            entered.complete(Unit)
            gate.await()
        })

        monitor.start()
        withTimeout(1_000L) { entered.await() }
        monitor.start()
        monitor.start()

        assertEquals(1, delayCalls)
        assertTrue(monitor.isPolling)

        monitor.stop()
        gate.complete(Unit)

        assertFalse(monitor.isPolling)
    }

    @Test fun streamingAndTerminalCompletionCooperateWithPollingLoop() {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(clock = clock, responseTimeoutMs = 1_000L)
        harness.controller.initialize()
        harness.submit("Long answer")
        var ticks = 0
        val monitor = monitor(harness, clock, pollIntervalMs = 250L, delayFor = { step ->
            ticks++
            clock.advance(step)
            when (ticks) {
                3 -> harness.controller.onAssistantUpdate(Status.STREAMING, "Halfway")
                5 -> harness.controller.onAssistantUpdate(Status.COMPLETE, "All done.")
            }
        })

        monitor.start()

        assertEquals(5, ticks)
        assertEquals(VoiceState.SPEAKING, harness.controller.state)
        assertEquals("All done.", harness.output.lastText)
        assertFalse(harness.controller.hasPendingResponseDeadline)
        assertFalse(monitor.isPolling)
    }

    @Test fun voiceTimeoutDoesNotApproveOrExecutePendingTool() = runBlocking {
        val clock = FakeClock(now = 10_000L)
        val harness = VoiceHarness(
            clock = clock,
            responseTimeoutMs = 500L,
            confirmationWaitTimeoutMs = 1_000L,
            confirmationHardCapMs = 2_000L,
        )
        harness.submit("Send the message?")
        val tool = ConfirmationTestTool()
        val approval = CompletableDeferred<Boolean>()
        val awaitingActivity = CompletableDeferred<Unit>()
        var approvalRequested = false
        val pipeline = ToolPipeline(
            registry = ToolRegistry(listOf(tool)),
            hasPermission = { true },
            confirm = {
                approvalRequested = true
                awaitingActivity.complete(Unit)
                approval.await()
            },
            perCallTimeoutMs = 1_000L,
            confirmationTimeoutMs = 60_000L,
            totalTimeoutMs = 60_000L,
        )
        val pipelineJob = launch {
            pipeline.execute(
                listOf(ToolCallRequest("call_1", tool.name, JSONObject().put("value", "hello"))),
                onActivity = { activity ->
                    if (activity?.phase == ToolExecutionPhase.AWAITING_CONFIRMATION) {
                        harness.controller.beginConfirmationWait(nowMs = clock.now)
                    }
                },
            )
        }

        withTimeout(1_000L) { awaitingActivity.await() }
        assertTrue(approvalRequested)
        assertTrue(harness.controller.isConfirmingWaitActive())
        assertEquals(0, tool.executions)
        assertFalse(approval.isCompleted)

        val monitor = monitor(harness, clock)
        monitor.start()

        assertEquals(1_000L, clock.now - 10_000L)
        assertEquals(VoiceState.ERROR, harness.controller.state)
        assertFalse(monitor.isPolling)
        assertFalse(harness.controller.isAwaitingConfirmation(nowMs = clock.now))
        // The timeout itself must not approve or execute the pending action.
        assertFalse(approval.isCompleted)
        assertEquals(0, tool.executions)
        assertTrue(pipelineJob.isActive)

        pipelineJob.cancel()
        pipelineJob.join()
        assertEquals(0, tool.executions)
    }

    @Test fun defaultMonotonicClockIsNonDecreasing() {
        val first = defaultMonotonicMillis()
        val second = defaultMonotonicMillis()
        assertTrue(second >= first)
    }

    private suspend fun awaitStopped(monitor: VoiceDeadlineMonitor) {
        withTimeout(1_000L) {
            while (monitor.isPolling) yield()
        }
    }

    private fun monitor(
        harness: VoiceHarness,
        clock: FakeClock,
        pollIntervalMs: Long = 250L,
        delayFor: suspend (Long) -> Unit = { clock.advance(it) },
    ) = VoiceDeadlineMonitor(
        controller = harness.controller,
        scope = CoroutineScope(Dispatchers.Unconfined),
        pollIntervalMs = pollIntervalMs,
        nowMs = { clock.now },
        delayFor = delayFor,
    )

    private class FakeClock(now: Long = 0L) {
        var now = now
            private set

        fun advance(ms: Long) {
            now += ms
        }
    }

    private class VoiceHarness(
        clock: FakeClock,
        responseTimeoutMs: Long = VoiceAssistantController.DEFAULT_RESPONSE_TIMEOUT_MS,
        confirmationWaitTimeoutMs: Long = VoiceAssistantController.DEFAULT_CONFIRMATION_WAIT_TIMEOUT_MS,
        confirmationHardCapMs: Long = VoiceAssistantController.DEFAULT_CONFIRMATION_HARD_CAP_MS,
    ) {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(
            speech,
            output,
            { true },
            responseTimeoutMs = responseTimeoutMs,
            confirmationWaitTimeoutMs = confirmationWaitTimeoutMs,
            confirmationHardCapMs = confirmationHardCapMs,
            clockMs = { clock.now },
        )

        init {
            controller.startListening()
        }

        fun submit(text: String) {
            speech.listener!!.onFinal(text)
        }
    }

    private class ConfirmationTestTool : AssistantTool {
        var executions = 0
        override val name = "send_message"
        override val purpose = "Send a message."
        override val schema = ToolSchema(listOf(
            ToolParameter("value", "Text to send", ToolValueType.STRING),
        ))
        override val requiredPermissions = listOf(ToolPermission.NONE)
        override val confirmation = ConfirmationRequirement.REQUIRED
        override val riskLevel = ToolRiskLevel.LOW_RISK

        override suspend fun execute(args: ToolArguments): ToolResult {
            executions++
            return ToolResult.Success("Sent.")
        }
    }

    private class FakeSpeech : SpeechRecognitionPort {
        override var available = true
        var listener: SpeechRecognitionPort.Listener? = null
        var releaseCount = 0
        override fun start(languageTag: String, listener: SpeechRecognitionPort.Listener) {
            this.listener = listener
        }
        override fun stop() = Unit
        override fun cancel() = Unit
        override fun supportedLanguages(callback: (List<String>) -> Unit) {
            callback(listOf("en-US"))
        }
        override fun release() {
            releaseCount++
        }
    }

    private class FakeOutput : SpeechOutputPort {
        var releaseCount = 0
        var lastText = ""
        override fun initialize(callback: (Boolean) -> Unit) = callback(true)
        override fun voices() = listOf(VoiceChoice("en", "en-US", "English"))
        override fun speak(text: String, settings: VoiceSettings, listener: SpeechOutputPort.Listener) {
            lastText = text
        }
        override fun pause() = true
        override fun resume() = true
        override fun stop() = Unit
        override fun release() {
            releaseCount++
        }
    }
}
