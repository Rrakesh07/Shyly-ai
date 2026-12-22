package ai.shyly.assistant.voice

import ai.shyly.assistant.Status
import org.junit.Assert.*
import org.junit.Test

class VoiceAssistantControllerTest {
    @Test fun recognizedTranscriptIsSentToChatAndWaitsForItsResponse() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val sent = mutableListOf<String>()
        val controller = VoiceAssistantController(speech, output, { text -> sent.add(text); true })
        controller.initialize()
        controller.startListening("en-US")
        assertEquals(VoiceState.LISTENING, controller.state)
        speech.listener!!.onPartial("What is")
        assertEquals("What is", controller.partialTranscript)
        speech.listener!!.onFinal("What is the weather?")
        assertEquals(listOf("What is the weather?"), sent)
        assertEquals(VoiceState.PROCESSING, controller.state)

        controller.onAssistantUpdate(Status.STREAMING, "Half an answer")
        assertEquals(0, output.speechCount)
        controller.onAssistantUpdate(Status.COMPLETE, "It is sunny.")
        assertEquals(VoiceState.SPEAKING, controller.state)
        assertEquals("It is sunny.", output.lastText)
    }

    @Test fun recognitionErrorsAndPermissionDenialAreReadable() {
        val denied = VoiceAssistantController(FakeSpeech(), FakeOutput(), { true })
        denied.microphonePermissionDenied()
        assertEquals(VoiceState.ERROR, denied.state)
        assertTrue(denied.errorMessage.contains("permission", ignoreCase = true))

        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { true })
        controller.startListening()
        speech.listener!!.onError("No speech matched")
        assertEquals(VoiceState.ERROR, controller.state)
        assertEquals("No speech matched", controller.errorMessage)
    }

    @Test fun missingRecognitionServiceAndTtsInitializationFailGracefully() {
        val unavailableSpeech = FakeSpeech().apply { available = false }
        val controller = VoiceAssistantController(unavailableSpeech, FakeOutput(), { true })
        controller.startListening()
        assertEquals(VoiceState.ERROR, controller.state)
        assertEquals(0, unavailableSpeech.startCount)

        val output = FakeOutput().apply { ready = false }
        val speech = FakeSpeech()
        val noTts = VoiceAssistantController(speech, output, { true })
        noTts.initialize()
        noTts.startListening()
        speech.listener!!.onFinal("Hello")
        noTts.onAssistantUpdate(Status.COMPLETE, "Hi there")
        assertEquals(VoiceState.ERROR, noTts.state)
        assertTrue(noTts.errorMessage.contains("still in your chat"))
    }

    @Test fun playbackCanPauseResumeStopAndConsumeRealAudioLevel() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        controller.onAssistantUpdate(Status.COMPLETE, "Hello")
        output.listener!!.onAudioLevel(0.62f)
        assertEquals(0.62f, controller.audioLevel)
        controller.pauseSpeech()
        assertEquals(VoiceState.PAUSED, controller.state)
        assertEquals(1, output.pauseCount)
        controller.resumeSpeech()
        assertEquals(VoiceState.SPEAKING, controller.state)
        assertEquals(1, output.resumeCount)
        controller.stopSpeech()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, output.stopCount)
        controller.playResponse()
        assertEquals(2, output.speechCount)
        output.listener!!.onCompleted()
        assertEquals(VoiceState.IDLE, controller.state)
    }

    @Test fun repeatWhileSpeakingOrPausedRestartsFromTheBeginning() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        controller.onAssistantUpdate(Status.COMPLETE, "Hello there")
        assertEquals(1, output.speechCount)
        assertEquals(VoiceState.SPEAKING, controller.state)

        controller.playResponse()
        assertEquals(2, output.speechCount)
        assertEquals("Hello there", output.lastText)
        assertEquals(VoiceState.SPEAKING, controller.state)

        controller.pauseSpeech()
        assertEquals(VoiceState.PAUSED, controller.state)
        controller.playResponse()
        assertEquals(3, output.speechCount)
        assertEquals(VoiceState.SPEAKING, controller.state)
        // Restarting must not rely on the paused-output resume path.
        assertEquals(0, output.resumeCount)
    }

    @Test fun hostPauseCancelsCaptureAndReleaseDestroysBothServices() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.startListening()
        controller.onHostPaused()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, speech.cancelCount)
        controller.onHostResumed()
        controller.release()
        assertEquals(1, speech.releaseCount)
        assertEquals(1, output.releaseCount)
        assertEquals(1, output.stopCount)
    }

    @Test fun recognitionSessionsCannotStartTwiceAndCanBeCancelled() {
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { true })
        controller.startListening()
        controller.startListening()
        assertEquals(1, speech.startCount)
        controller.cancelListening()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, speech.cancelCount)
    }

    @Test fun blankCompleteStillReachesTerminalState() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Say something")
        assertEquals(VoiceState.PROCESSING, controller.state)
        // An empty gateway reply must not leave PROCESSING stuck forever.
        controller.onAssistantUpdate(Status.COMPLETE, "")
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(0, output.speechCount)
        // And no later stale update may speak on behalf of the dead session.
        controller.onAssistantUpdate(Status.COMPLETE, "Late reply")
        assertEquals(0, output.speechCount)
    }

    @Test fun refusedRequestFailsInsteadOfWaitingForever() {
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { false })
        controller.startListening()
        speech.listener!!.onFinal("Second question")
        assertEquals(VoiceState.ERROR, controller.state)
        assertTrue(controller.errorMessage.contains("previous question"))
    }

    @Test fun unansweredRequestTimesOut() {
        val now = 10_000L
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(
            speech, FakeOutput(), { true },
            responseTimeoutMs = 1_000L,
            clockMs = { now },
        )
        controller.startListening()
        speech.listener!!.onFinal("Anyone there?")
        assertEquals(VoiceState.PROCESSING, controller.state)
        val deadline = now + 1_000L
        controller.checkResponseTimeout(nowMs = deadline - 1)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.checkResponseTimeout(nowMs = deadline)
        assertEquals(VoiceState.ERROR, controller.state)
        assertTrue(controller.errorMessage.contains("too long"))
    }

    @Test fun streamingChunksKeepRequestAlivePastInitialDeadline() {
        val start = 10_000L
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(
            speech, output, { true },
            responseTimeoutMs = 1_000L,
            clockMs = { start },
        )
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Long answer please")
        controller.onAssistantUpdate(Status.STREAMING, "part")
        controller.checkResponseTimeout(nowMs = start + 999L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.onAssistantUpdate(Status.COMPLETE, "Full answer")
        assertEquals(VoiceState.SPEAKING, controller.state)
        assertEquals("Full answer", output.lastText)
    }

    @Test fun stopAllAndHostPauseResolvePendingRequest() {
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { true })
        controller.startListening()
        speech.listener!!.onFinal("Question")
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.stopAll()
        assertEquals(VoiceState.IDLE, controller.state)
        controller.checkResponseTimeout(nowMs = System.currentTimeMillis() + 10_000_000L)
        assertEquals(VoiceState.IDLE, controller.state)
    }

    @Test fun stopAllOnSignOutStopsListeningAndPlayback() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()

        controller.startListening("en-US")
        assertEquals(VoiceState.LISTENING, controller.state)
        controller.stopAll()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, speech.cancelCount)

        controller.startListening("en-US")
        speech.listener!!.onFinal("Say hello")
        controller.onAssistantUpdate(Status.COMPLETE, "Hello")
        assertEquals(VoiceState.SPEAKING, controller.state)
        assertEquals(1, output.speechCount)

        controller.stopAll()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, output.stopCount)
        assertEquals("", controller.partialTranscript)
        // A late update from the signed-out session must not speak or change state.
        controller.onAssistantUpdate(Status.COMPLETE, "Late reply")
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, output.speechCount)
    }

    @Test fun genuineToolActivityRefreshesTheVoiceDeadline() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true }, responseTimeoutMs = 1_000L)
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Open the camera")
        assertEquals(VoiceState.PROCESSING, controller.state)
        val now = System.currentTimeMillis()
        controller.onTurnActivity(nowMs = now)
        controller.checkResponseTimeout(nowMs = now + 999L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.onAssistantUpdate(Status.COMPLETE, "Camera is open.")
        assertEquals(VoiceState.SPEAKING, controller.state)
    }

    @Test fun staleVoiceSessionsCannotRefreshTheDeadline() {
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { true }, responseTimeoutMs = 1_000L)
        controller.startListening()
        speech.listener!!.onFinal("First")
        controller.stopAll()
        val now = System.currentTimeMillis()
        controller.onTurnActivity(nowMs = now)
        controller.checkResponseTimeout(nowMs = now + 1_001L)
        assertEquals(VoiceState.IDLE, controller.state)
    }


    @Test fun confirmationWaitSuspendsVoiceDeadlineWhileUserDecides() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(
            speech, output, { true },
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 60_000L,
            confirmationHardCapMs = 120_000L,
        )
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Dial mum")
        assertEquals(VoiceState.PROCESSING, controller.state)
        val now = System.currentTimeMillis()
        controller.beginConfirmationWait(nowMs = now)
        assertTrue(controller.isAwaitingConfirmation(nowMs = now + 30_000L))
        // Far past the normal 1s deadline: still alive while deciding.
        controller.checkResponseTimeout(nowMs = now + 30_000L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.endConfirmationWait(nowMs = now + 30_000L)
        assertFalse(controller.isAwaitingConfirmation(nowMs = now + 30_000L))
        controller.checkResponseTimeout(nowMs = now + 30_999L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.onAssistantUpdate(Status.COMPLETE, "Calling mum.")
        assertEquals(VoiceState.SPEAKING, controller.state)
    }

    @Test fun confirmationWaitHardCapStillEndsForgottenPrompt() {
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(
            speech, FakeOutput(), { true },
            responseTimeoutMs = 1_000L,
            // Deliberately longer than the hard cap so only the hard-cap
            // branch can end the wait. The previous version of this test
            // checked at +5s and actually exercised soft expiry.
            confirmationWaitTimeoutMs = 60_000L,
            confirmationHardCapMs = 10_000L,
        )
        controller.startListening()
        speech.listener!!.onFinal("Send it?")
        val now = System.currentTimeMillis()
        controller.beginConfirmationWait(nowMs = now)
        controller.checkResponseTimeout(nowMs = now + 9_999L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        assertTrue(controller.isAwaitingConfirmation(nowMs = now + 9_999L))
        // The hard cap is checked before the soft window, so this must end
        // the turn even though the configured soft window has not elapsed.
        controller.checkResponseTimeout(nowMs = now + 10_000L)
        assertEquals(VoiceState.ERROR, controller.state)
        assertTrue(controller.errorMessage.contains("too long"))
    }

    @Test fun confirmationWaitRequiresTheSubmittingSession() {
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { true }, responseTimeoutMs = 1_000L)
        controller.startListening()
        speech.listener!!.onFinal("First question")
        controller.stopAll()
        val now = System.currentTimeMillis()
        controller.beginConfirmationWait(nowMs = now)
        assertFalse(controller.isAwaitingConfirmation(nowMs = now))
        controller.checkResponseTimeout(nowMs = now + 999_999L)
        assertEquals(VoiceState.IDLE, controller.state)
    }

    @Test fun confirmationWaitRequiresAwaitingResponse() {
        val controller = VoiceAssistantController(
            FakeSpeech(),
            FakeOutput(),
            { true },
            clockMs = { 10_000L },
        )
        controller.startListening()
        controller.beginConfirmationWait(nowMs = 10_000L)

        assertFalse(controller.hasPendingResponseDeadline)
        assertFalse(controller.isConfirmingWaitActive())
        assertFalse(controller.isAwaitingConfirmation(nowMs = 10_000L))
    }

    @Test fun confirmationWaitClearsOnTerminalUpdate() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true }, responseTimeoutMs = 1_000L)
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Open the door")
        val now = System.currentTimeMillis()
        controller.beginConfirmationWait(nowMs = now)
        controller.onAssistantUpdate(Status.COMPLETE, "Door is open.")
        assertEquals(VoiceState.SPEAKING, controller.state)
        assertFalse(controller.isAwaitingConfirmation(nowMs = now))
    }

    @Test fun repeatedConfirmationWaitCallsDoNotExtendSoftWindowOrHardCap() {
        var now = 10_000L
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(
            speech, FakeOutput(), { true },
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 5_000L,
            confirmationHardCapMs = 10_000L,
            clockMs = { now },
        )
        controller.startListening()
        speech.listener!!.onFinal("Send message")
        controller.beginConfirmationWait(nowMs = now)
        // Recomposition/state updates re-invoking beginConfirmationWait later
        // must not push out the original soft window (10_000 + 5_000 = 15_000).
        now = 14_000L
        controller.beginConfirmationWait(nowMs = now)
        controller.checkResponseTimeout(nowMs = 14_999L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.checkResponseTimeout(nowMs = 15_000L)
        assertEquals(VoiceState.ERROR, controller.state)
    }

    @Test fun endConfirmationWaitWhenIdleIsNoOpAndDoesNotExtendResponseDeadline() {
        var now = 10_000L
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(
            speech, FakeOutput(), { true },
            responseTimeoutMs = 1_000L,
            clockMs = { now },
        )
        controller.startListening()
        speech.listener!!.onFinal("Hello")
        now = 10_900L
        // Not awaiting confirmation: calling endConfirmationWait must not push
        // the deadline from 11_000 to 11_900.
        controller.endConfirmationWait(nowMs = now)
        controller.checkResponseTimeout(nowMs = 11_000L)
        assertEquals(VoiceState.ERROR, controller.state)
    }

    @Test fun monotonicElapsedTimeHandlesNegativeAndZeroCrossingTimestamps() {
        var now = -500L
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(
            speech, FakeOutput(), { true },
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 2_000L,
            confirmationHardCapMs = 4_000L,
            clockMs = { now },
        )
        controller.startListening()
        speech.listener!!.onFinal("Crossing zero")
        controller.beginConfirmationWait(nowMs = now)
        assertTrue(controller.isAwaitingConfirmation(nowMs = 0L))
        controller.checkResponseTimeout(nowMs = 1_499L)
        assertEquals(VoiceState.PROCESSING, controller.state)
        controller.checkResponseTimeout(nowMs = 1_500L)
        assertEquals(VoiceState.ERROR, controller.state)
    }

    @Test fun timeoutAndConfirmationCompletionRaceDoesNotCauseDuplicateTransitions() {
        val now = 10_000L
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(
            speech, output, { true },
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 5_000L,
            confirmationHardCapMs = 10_000L,
            clockMs = { now },
        )
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Run action")
        controller.beginConfirmationWait(nowMs = now)

        // Timeout wins first at +5_000ms.
        controller.checkResponseTimeout(nowMs = now + 5_000L)
        assertEquals(VoiceState.ERROR, controller.state)
        assertFalse(controller.hasPendingResponseDeadline)

        // Late confirmation resolution or assistant completion must not
        // override ERROR or speak/execute anything after timeout.
        controller.endConfirmationWait(nowMs = now + 5_001L)
        controller.onAssistantUpdate(Status.COMPLETE, "Action executed")
        assertEquals(VoiceState.ERROR, controller.state)
        assertEquals(0, output.speechCount)
    }

    @Test fun timeoutAndCancellationDoNotApproveOrTriggerPlayback() {
        val now = 10_000L
        val speech = FakeSpeech()
        val output = FakeOutput()
        var sendCalls = 0
        val controller = VoiceAssistantController(
            speech, output, { sendCalls++; true },
            responseTimeoutMs = 1_000L,
            confirmationWaitTimeoutMs = 5_000L,
            confirmationHardCapMs = 10_000L,
            clockMs = { now },
        )
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Sensitive action")
        assertEquals(1, sendCalls)
        controller.beginConfirmationWait(nowMs = now)
        controller.checkResponseTimeout(nowMs = now + 5_000L)

        assertEquals(VoiceState.ERROR, controller.state)
        assertFalse(controller.hasPendingResponseDeadline)
        assertFalse(controller.isAwaitingConfirmation(nowMs = now + 5_000L))
        assertEquals(1, sendCalls)
        assertEquals(0, output.speechCount)

        // Cancellation and subsequent timeout checks after the timeout remain inert.
        controller.stopAll()
        assertEquals(VoiceState.IDLE, controller.state)
        controller.checkResponseTimeout(nowMs = now + 100_000L)
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, sendCalls)
        assertEquals(0, output.speechCount)
    }

    @Test fun replyLanguageReachesSpeechOutput() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.updateSettings(VoiceSettings(languageTag = "en", voiceName = "en"))
        controller.startListening("en")
        speech.listener!!.onFinal("Mujhe nahi pata")
        controller.onAssistantUpdate(Status.COMPLETE, "मुझे नहीं पता क्या करना है")
        // Hindi reply: Hindi tag, and the English chosen voice is dropped.
        assertEquals("hi", output.lastSettings?.languageTag)
        assertEquals("", output.lastSettings?.voiceName)

        controller.startListening("hi")
        speech.listener!!.onFinal("What is the weather?")
        controller.onAssistantUpdate(Status.COMPLETE, "It is sunny today.")
        assertEquals("en", output.lastSettings?.languageTag)
    }

    @Test fun typedTurnClearsStaleErrorAndInterruptsSpeech() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.microphonePermissionDenied()
        assertEquals(VoiceState.ERROR, controller.state)
        controller.onTypedTurnStarted()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals("", controller.errorMessage)

        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        controller.onAssistantUpdate(Status.COMPLETE, "Hello")
        assertEquals(VoiceState.SPEAKING, controller.state)
        controller.onTypedTurnStarted()
        assertEquals(VoiceState.IDLE, controller.state)
        assertTrue(output.stopCount >= 1)
    }

    @Test fun startRequestedWhilePausedRunsOnResume() {
        // First permission grant: callback arrives before onResume.
        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), { true })
        controller.onHostPaused()
        controller.startListening("ne")
        assertEquals(0, speech.startCount)
        controller.onHostResumed()
        assertEquals(1, speech.startCount)
        assertEquals("ne", speech.lastLanguageTag)
        assertEquals(VoiceState.LISTENING, controller.state)
    }

    @Test fun replyCompletedWhileAwayIsSpokenOnPromptResumeOnly() {
        var now = 10_000L
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true }, clockMs = { now })
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        controller.onHostPaused()
        controller.onAssistantUpdate(Status.COMPLETE, "Hello there")
        assertEquals(0, output.speechCount)
        now += 5_000L
        controller.onHostResumed()
        assertEquals(1, output.speechCount)
        assertEquals(VoiceState.SPEAKING, controller.state)
    }

    @Test fun staleQueuedReplyIsNotSpokenOnLateResume() {
        var now = 10_000L
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true }, clockMs = { now })
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        controller.onHostPaused()
        controller.onAssistantUpdate(Status.COMPLETE, "Hello there")
        now += VoiceAssistantController.PENDING_SPEECH_WINDOW_MS + 1
        controller.onHostResumed()
        assertEquals(0, output.speechCount)
        assertEquals(VoiceState.IDLE, controller.state)
    }

    @Test fun interruptionReasonIsSurfacedWithoutErrorState() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        controller.onAssistantUpdate(Status.COMPLETE, "Hello")
        output.listener!!.onInterrupted("Speech was interrupted by another app.")
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals("Speech was interrupted by another app.", controller.errorMessage)
        controller.clearError()
        assertEquals("", controller.errorMessage)
    }

    @Test fun stopAllClearsDeferredStartAndQueuedSpeech() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.onHostPaused()
        controller.startListening("hi")
        controller.stopAll()
        controller.onHostResumed()
        assertEquals(0, speech.startCount)
        assertEquals(VoiceState.IDLE, controller.state)
    }

    @Test fun conversationSwitchResetsVoiceButFirstObservationDoesNot() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, { true })
        controller.initialize()
        controller.onConversationChanged("conv-1")
        controller.startListening()
        speech.listener!!.onFinal("Say hello")
        assertEquals(VoiceState.PROCESSING, controller.state)
        // Recomposition/rotation re-observing the same conversation: no reset.
        controller.onConversationChanged("conv-1")
        assertEquals(VoiceState.PROCESSING, controller.state)
        // A real switch kills the awaiting turn; its reply is never spoken.
        controller.onConversationChanged("conv-2")
        assertEquals(VoiceState.IDLE, controller.state)
        controller.onAssistantUpdate(Status.COMPLETE, "Old conversation reply")
        assertEquals(0, output.speechCount)
        assertEquals("", controller.responseText)
    }

    private class FakeSpeech : SpeechRecognitionPort {
        override var available = true
        var listener: SpeechRecognitionPort.Listener? = null
        var startCount = 0
        var cancelCount = 0
        var releaseCount = 0
        var lastLanguageTag = ""
        override fun start(languageTag: String, listener: SpeechRecognitionPort.Listener) {
            startCount++; lastLanguageTag = languageTag; this.listener = listener
        }
        override fun stop() = Unit
        override fun cancel() { cancelCount++ }
        override fun supportedLanguages(callback: (List<String>) -> Unit) { callback(listOf("en-US")) }
        override fun release() { releaseCount++ }
    }

    private class FakeOutput : SpeechOutputPort {
        var ready = true
        var speechCount = 0
        var pauseCount = 0
        var resumeCount = 0
        var stopCount = 0
        var releaseCount = 0
        var lastText = ""
        var lastSettings: VoiceSettings? = null
        var listener: SpeechOutputPort.Listener? = null
        override fun initialize(callback: (Boolean) -> Unit) = callback(ready)
        override fun voices() = listOf(VoiceChoice("en", "en-US", "English"))
        override fun speak(text: String, settings: VoiceSettings, listener: SpeechOutputPort.Listener) {
            speechCount++; lastText = text; lastSettings = settings; this.listener = listener
        }
        override fun pause(): Boolean { pauseCount++; return true }
        override fun resume(): Boolean { resumeCount++; return true }
        override fun stop() { stopCount++ }
        override fun release() { releaseCount++ }
    }
}
