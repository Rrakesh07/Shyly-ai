package ai.shyly.assistant.voice

import ai.shyly.assistant.Status
import org.junit.Assert.*
import org.junit.Test

class VoiceAssistantControllerTest {
    @Test fun recognizedTranscriptIsSentToChatAndWaitsForItsResponse() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val sent = mutableListOf<String>()
        val controller = VoiceAssistantController(speech, output, sent::add)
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
        val denied = VoiceAssistantController(FakeSpeech(), FakeOutput(), {})
        denied.microphonePermissionDenied()
        assertEquals(VoiceState.ERROR, denied.state)
        assertTrue(denied.errorMessage.contains("permission", ignoreCase = true))

        val speech = FakeSpeech()
        val controller = VoiceAssistantController(speech, FakeOutput(), {})
        controller.startListening()
        speech.listener!!.onError("No speech matched")
        assertEquals(VoiceState.ERROR, controller.state)
        assertEquals("No speech matched", controller.errorMessage)
    }

    @Test fun missingRecognitionServiceAndTtsInitializationFailGracefully() {
        val unavailableSpeech = FakeSpeech().apply { available = false }
        val controller = VoiceAssistantController(unavailableSpeech, FakeOutput(), {})
        controller.startListening()
        assertEquals(VoiceState.ERROR, controller.state)
        assertEquals(0, unavailableSpeech.startCount)

        val output = FakeOutput().apply { ready = false }
        val speech = FakeSpeech()
        val noTts = VoiceAssistantController(speech, output, {})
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
        val controller = VoiceAssistantController(speech, output, {})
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

    @Test fun hostPauseCancelsCaptureAndReleaseDestroysBothServices() {
        val speech = FakeSpeech()
        val output = FakeOutput()
        val controller = VoiceAssistantController(speech, output, {})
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
        val controller = VoiceAssistantController(speech, FakeOutput(), {})
        controller.startListening()
        controller.startListening()
        assertEquals(1, speech.startCount)
        controller.cancelListening()
        assertEquals(VoiceState.IDLE, controller.state)
        assertEquals(1, speech.cancelCount)
    }

    private class FakeSpeech : SpeechRecognitionPort {
        override var available = true
        var listener: SpeechRecognitionPort.Listener? = null
        var startCount = 0
        var cancelCount = 0
        var releaseCount = 0
        override fun start(languageTag: String, listener: SpeechRecognitionPort.Listener) { startCount++; this.listener = listener }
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
        var listener: SpeechOutputPort.Listener? = null
        override fun initialize(callback: (Boolean) -> Unit) = callback(ready)
        override fun voices() = listOf(VoiceChoice("en", "en-US", "English"))
        override fun speak(text: String, settings: VoiceSettings, listener: SpeechOutputPort.Listener) {
            speechCount++; lastText = text; this.listener = listener
        }
        override fun pause(): Boolean { pauseCount++; return true }
        override fun resume(): Boolean { resumeCount++; return true }
        override fun stop() { stopCount++ }
        override fun release() { releaseCount++ }
    }
}
