package ai.shyly.assistant.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ai.shyly.assistant.Status

internal enum class VoiceState { IDLE, LISTENING, PROCESSING, SPEAKING, PAUSED, ERROR }

internal data class VoiceChoice(val name: String, val languageTag: String, val label: String)

internal data class VoiceSettings(
    val languageTag: String = "",
    val speechRate: Float = 1f,
    val voiceName: String = "",
)

internal interface SpeechRecognitionPort {
    val available: Boolean
    fun start(languageTag: String, listener: Listener)
    fun stop()
    fun cancel()
    fun supportedLanguages(callback: (List<String>) -> Unit)
    fun release()

    interface Listener {
        fun onReady()
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onInputLevel(level: Float)
        fun onError(message: String)
    }
}

internal interface SpeechOutputPort {
    fun initialize(callback: (Boolean) -> Unit)
    fun voices(): List<VoiceChoice>
    fun speak(text: String, settings: VoiceSettings, listener: Listener)
    fun pause(): Boolean
    fun resume(): Boolean
    fun stop()
    fun release()

    interface Listener {
        fun onStarted()
        fun onAudioLevel(level: Float)
        fun onCompleted()
        fun onError(message: String)
        fun onInterrupted()
    }
}

/** Coordinates one foreground voice turn and keeps Android services behind mockable ports. */
internal class VoiceAssistantController(
    private val speech: SpeechRecognitionPort,
    private val output: SpeechOutputPort,
    private val sendToChat: (String) -> Unit,
) {
    var state by mutableStateOf(VoiceState.IDLE); private set
    var partialTranscript by mutableStateOf(""); private set
    var recognizedText by mutableStateOf(""); private set
    var responseText by mutableStateOf(""); private set
    var errorMessage by mutableStateOf(""); private set
    var audioLevel by mutableStateOf(0f); private set
    var ttsReady by mutableStateOf(false); private set
    var availableVoices by mutableStateOf(emptyList<VoiceChoice>()); private set
    var supportedLanguages by mutableStateOf(emptyList<String>()); private set

    private var awaitingResponse = false
    private var foreground = true
    private var released = false
    private var sessionId = 0L
    private var outputSessionId = 0L
    private var voiceSettings = VoiceSettings()

    fun initialize() {
        if (released) return
        speech.supportedLanguages { languages ->
            if (!released) supportedLanguages = languages.distinct().sorted()
        }
        output.initialize { ready ->
            if (!released) {
                ttsReady = ready
                availableVoices = if (ready) output.voices() else emptyList()
            }
        }
    }

    fun updateSettings(settings: VoiceSettings) {
        voiceSettings = settings.copy(speechRate = settings.speechRate.coerceIn(0.6f, 1.6f))
    }

    fun startListening(languageTag: String = "") {
        if (released || state == VoiceState.LISTENING || state == VoiceState.PROCESSING || !foreground) return
        if (!speech.available) {
            fail("Speech recognition is unavailable on this device.")
            return
        }
        if (state == VoiceState.SPEAKING || state == VoiceState.PAUSED) output.stop()
        outputSessionId++
        sessionId++
        val currentSession = sessionId
        partialTranscript = ""
        recognizedText = ""
        responseText = ""
        errorMessage = ""
        audioLevel = 0f
        awaitingResponse = false
        state = VoiceState.LISTENING
        try {
            speech.start(languageTag.ifBlank { voiceSettings.languageTag }, object : SpeechRecognitionPort.Listener {
                override fun onReady() { if (isCurrent(currentSession)) state = VoiceState.LISTENING }
                override fun onPartial(text: String) { if (isCurrent(currentSession)) partialTranscript = text }
                override fun onInputLevel(level: Float) {
                    if (isCurrent(currentSession)) audioLevel = level.coerceIn(0f, 1f)
                }
                override fun onError(message: String) { if (isCurrent(currentSession)) fail(message) }
                override fun onFinal(text: String) {
                    if (!isCurrent(currentSession)) return
                    val clean = text.trim()
                    if (clean.isEmpty()) { fail("I didn't catch any words. Please try again."); return }
                    recognizedText = clean
                    partialTranscript = clean
                    audioLevel = 0f
                    state = VoiceState.PROCESSING
                    awaitingResponse = true
                    sendToChat(clean)
                }
            })
        } catch (failure: RuntimeException) {
            fail(failure.message ?: "Speech recognition couldn't start.")
        }
    }

    /** Stops capture and lets the recognizer return its final result. */
    fun stopListening() {
        if (state == VoiceState.LISTENING) runCatching { speech.stop() }
    }

    fun cancelListening() {
        if (state != VoiceState.LISTENING) return
        sessionId++
        runCatching { speech.cancel() }
        audioLevel = 0f
        state = VoiceState.IDLE
    }

    fun microphonePermissionDenied() = fail("Microphone permission is needed for voice input.")

    fun onAssistantUpdate(status: Status, text: String, note: String = "") {
        if (!awaitingResponse || released) return
        when (status) {
            Status.STREAMING -> Unit
            Status.INTERRUPTED -> {
                awaitingResponse = false
                if (note.isNotBlank()) fail(note) else state = VoiceState.IDLE
            }
            Status.COMPLETE -> {
                if (text.isBlank()) return
                awaitingResponse = false
                responseText = text
                if (!foreground) { state = VoiceState.IDLE; return }
                if (!ttsReady) { fail("Speech output isn't available. The response is still in your chat."); return }
                speakResponse(text)
            }
        }
    }

    private fun speakResponse(text: String) {
        outputSessionId++
        val currentOutput = outputSessionId
        errorMessage = ""
        audioLevel = 0f
        state = VoiceState.SPEAKING
        try {
            output.speak(text, voiceSettings, object : SpeechOutputPort.Listener {
                override fun onStarted() { if (isCurrentOutput(currentOutput)) state = VoiceState.SPEAKING }
                override fun onAudioLevel(level: Float) {
                    if (isCurrentOutput(currentOutput)) audioLevel = level.coerceIn(0f, 1f)
                }
                override fun onCompleted() {
                    if (isCurrentOutput(currentOutput)) { audioLevel = 0f; state = VoiceState.IDLE }
                }
                override fun onError(message: String) { if (isCurrentOutput(currentOutput)) fail(message) }
                override fun onInterrupted() {
                    if (isCurrentOutput(currentOutput)) { audioLevel = 0f; state = VoiceState.IDLE }
                }
            })
        } catch (failure: RuntimeException) {
            fail(failure.message ?: "Speech playback couldn't start.")
        }
    }

    fun pauseSpeech() {
        if (state == VoiceState.SPEAKING && output.pause()) {
            audioLevel = 0f
            state = VoiceState.PAUSED
        }
    }

    fun resumeSpeech() {
        if (state == VoiceState.PAUSED && output.resume()) {
            state = VoiceState.SPEAKING
        }
    }

    fun playResponse() {
        if (state == VoiceState.IDLE && responseText.isNotBlank() && ttsReady) speakResponse(responseText)
        else if (state == VoiceState.PAUSED) resumeSpeech()
    }

    fun stopSpeech() {
        if (state == VoiceState.SPEAKING || state == VoiceState.PAUSED) {
            outputSessionId++
            output.stop()
            audioLevel = 0f
            state = VoiceState.IDLE
        }
    }

    fun stopAll() {
        if (state == VoiceState.LISTENING) cancelListening()
        if (state == VoiceState.SPEAKING || state == VoiceState.PAUSED) stopSpeech()
        awaitingResponse = false
        audioLevel = 0f
        errorMessage = ""
        state = VoiceState.IDLE
    }

    fun onHostPaused() {
        foreground = false
        when (state) {
            VoiceState.LISTENING -> cancelListening()
            VoiceState.SPEAKING, VoiceState.PAUSED -> stopSpeech()
            else -> Unit
        }
    }

    fun onHostResumed() { if (!released) foreground = true }

    fun release() {
        if (released) return
        released = true
        sessionId++
        outputSessionId++
        awaitingResponse = false
        runCatching { speech.cancel() }
        runCatching { speech.release() }
        runCatching { output.stop() }
        runCatching { output.release() }
        audioLevel = 0f
        state = VoiceState.IDLE
    }

    private fun fail(message: String) {
        awaitingResponse = false
        errorMessage = message
        audioLevel = 0f
        state = VoiceState.ERROR
    }

    private fun isCurrent(id: Long) = !released && foreground && sessionId == id && state == VoiceState.LISTENING
    private fun isCurrentOutput(id: Long) = !released && outputSessionId == id && foreground
}
