package ai.shyly.assistant.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ai.shyly.assistant.Status
import ai.shyly.assistant.tools.ToolConfirmationDeadlines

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
    private val sendToChat: (String) -> Boolean,
    private val responseTimeoutMs: Long = DEFAULT_RESPONSE_TIMEOUT_MS,
    private val confirmationWaitTimeoutMs: Long = DEFAULT_CONFIRMATION_WAIT_TIMEOUT_MS,
    private val confirmationHardCapMs: Long = DEFAULT_CONFIRMATION_HARD_CAP_MS,
    private val clockMs: () -> Long = ::defaultMonotonicMillis,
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

    private val deadlineLock = Any()
    private var awaitingResponse = false
    private var awaitingSessionId = 0L
    private var hasResponseDeadline = false
    private var responseStartedMs = 0L
    // While the user is deciding on a confirmation prompt the normal response
    // deadline is suspended: the voice turn must not time out underneath them.
    // A separate, longer cap still ends a forgotten prompt.
    private var confirmationWaitActive = false
    private var confirmationWaitStartedMs = 0L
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
                    val clean = text.trim()
                    var emptyInput = false
                    synchronized(deadlineLock) {
                        if (!isCurrent(currentSession)) return
                        if (clean.isEmpty()) {
                            failLocked("I didn't catch any words. Please try again.")
                            emptyInput = true
                        } else {
                            recognizedText = clean
                            partialTranscript = clean
                            audioLevel = 0f
                            state = VoiceState.PROCESSING
                            awaitingResponse = true
                            awaitingSessionId = currentSession
                            hasResponseDeadline = true
                            responseStartedMs = clockMs()
                            clearConfirmationWaitLocked()
                        }
                    }
                    if (emptyInput) return
                    if (!sendToChat(clean)) {
                        // The chat layer refused the request (e.g. another stream
                        // is active): fail loudly instead of waiting forever.
                        synchronized(deadlineLock) {
                            if (awaitingResponse && awaitingSessionId == currentSession && !released) {
                                failLocked("SHYLY is still answering your previous question. Please wait for it to finish, then try again.")
                            }
                        }
                    }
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
        var textToSpeak: String? = null
        synchronized(deadlineLock) {
            if (!awaitingResponse || released) return
            // Only updates for the session that submitted the request may resolve
            // it; anything else is stale and must never be spoken.
            if (awaitingSessionId != sessionId) return
            when (status) {
                Status.STREAMING -> {
                    // Each chunk proves the request is still alive.
                    hasResponseDeadline = true
                    responseStartedMs = clockMs()
                }
                Status.INTERRUPTED -> {
                    awaitingResponse = false
                    hasResponseDeadline = false
                    clearConfirmationWaitLocked()
                    if (note.isNotBlank()) failLocked(note) else state = VoiceState.IDLE
                }
                Status.COMPLETE -> {
                    awaitingResponse = false
                    hasResponseDeadline = false
                    clearConfirmationWaitLocked()
                    if (text.isBlank()) {
                        // Terminal state even for an empty reply: never leave the
                        // controller stuck in PROCESSING.
                        state = VoiceState.IDLE
                        return
                    }
                    responseText = text
                    if (!foreground) { state = VoiceState.IDLE; return }
                    if (!ttsReady) { failLocked("Speech output isn't available. The response is still in your chat."); return }
                    textToSpeak = text
                }
            }
        }
        textToSpeak?.let(::speakResponse)
    }

    /** True while a response or confirmation deadline still needs monitoring. */
    val hasPendingResponseDeadline: Boolean
        get() = synchronized(deadlineLock) { awaitingResponse && !released }

    /** Guarantee: a request that never terminates still reaches a terminal state. */
    fun checkResponseTimeout(nowMs: Long = clockMs()) {
        synchronized(deadlineLock) {
            if (!awaitingResponse || released) return
            if (confirmationWaitActive) {
                val confirmElapsed = nowMs - confirmationWaitStartedMs
                if (confirmElapsed >= confirmationHardCapMs || confirmElapsed >= confirmationWaitTimeoutMs) {
                    // Forgotten prompt or elapsed decision window: do not grant
                    // a fresh full response timeout on top of the wait. Anchor
                    // at the wait start so the turn ends promptly.
                    val started = confirmationWaitStartedMs
                    clearConfirmationWaitLocked()
                    hasResponseDeadline = true
                    responseStartedMs = started
                } else {
                    return
                }
            }
            if (!hasResponseDeadline || nowMs - responseStartedMs < responseTimeoutMs) return
            failLocked("SHYLY took too long to respond. Please try again.")
        }
    }

    /**
     * A genuine device action keeps the turn alive without producing assistant
     * text. Only the submitting voice session may refresh its own deadline.
     */
    fun onTurnActivity(nowMs: Long = clockMs()) {
        synchronized(deadlineLock) {
            if (!awaitingResponse || released || awaitingSessionId != sessionId) return
            hasResponseDeadline = true
            responseStartedMs = nowMs
        }
    }

    /**
     * Called when the pipeline starts waiting for the user to confirm an
     * action. Suspends the normal response deadline so a long decision wait
     * cannot be reported as a voice timeout; a hard cap still applies.
     * Idempotent while a confirmation wait is already active so repeated
     * recompositions cannot extend the confirmation window or hard cap.
     */
    fun beginConfirmationWait(nowMs: Long = clockMs()) {
        synchronized(deadlineLock) {
            if (!awaitingResponse || released || awaitingSessionId != sessionId) return
            if (confirmationWaitActive) return
            confirmationWaitActive = true
            confirmationWaitStartedMs = nowMs
            hasResponseDeadline = true
            responseStartedMs = nowMs
        }
    }

    /** Called when confirmation resolves (approved, denied, or timed out). */
    fun endConfirmationWait(nowMs: Long = clockMs()) {
        synchronized(deadlineLock) {
            if (!awaitingResponse || released || awaitingSessionId != sessionId) return
            if (!confirmationWaitActive) return
            clearConfirmationWaitLocked()
            hasResponseDeadline = true
            responseStartedMs = nowMs
        }
    }

    /** True while a confirmation wait is actively suspending the voice deadline. */
    fun isAwaitingConfirmation(nowMs: Long = clockMs()): Boolean = synchronized(deadlineLock) {
        if (!awaitingResponse || released || !confirmationWaitActive) return false
        val confirmElapsed = nowMs - confirmationWaitStartedMs
        confirmElapsed < confirmationWaitTimeoutMs && confirmElapsed < confirmationHardCapMs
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

    /**
     * Replays the last spoken reply from the beginning. "Repeat" must work
     * both after playback finished and while an utterance is playing or paused
     * (the previous implementation only handled idle/paused and silently did
     * nothing while speaking).
     */
    fun playResponse() {
        if (responseText.isBlank() || !ttsReady) return
        if (state == VoiceState.IDLE || state == VoiceState.SPEAKING || state == VoiceState.PAUSED) {
            speakResponse(responseText)
        }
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
        synchronized(deadlineLock) {
            sessionId++
            awaitingResponse = false
            hasResponseDeadline = false
            clearConfirmationWaitLocked()
            audioLevel = 0f
            partialTranscript = ""
            recognizedText = ""
            responseText = ""
            errorMessage = ""
            state = VoiceState.IDLE
        }
    }

    fun onHostPaused() {
        foreground = false
        when (state) {
            VoiceState.LISTENING -> cancelListening()
            VoiceState.SPEAKING, VoiceState.PAUSED -> stopSpeech()
            // A pause during PROCESSING keeps awaitingResponse, but the
            // deadline still applies, so the turn resolves by timeout
            // instead of hanging until the host dies.
            else -> Unit
        }
    }

    fun onHostResumed() { if (!released) foreground = true }

    fun release() {
        synchronized(deadlineLock) {
            if (released) return
            released = true
            sessionId++
            outputSessionId++
            awaitingResponse = false
            hasResponseDeadline = false
            clearConfirmationWaitLocked()
            audioLevel = 0f
            state = VoiceState.IDLE
        }
        runCatching { speech.cancel() }
        runCatching { speech.release() }
        runCatching { output.stop() }
        runCatching { output.release() }
    }

    private fun fail(message: String) = synchronized(deadlineLock) { failLocked(message) }

    private fun failLocked(message: String) {
        awaitingResponse = false
        hasResponseDeadline = false
        responseStartedMs = 0L
        clearConfirmationWaitLocked()
        errorMessage = message
        audioLevel = 0f
        state = VoiceState.ERROR
    }

    private fun clearConfirmationWaitLocked() {
        confirmationWaitActive = false
        confirmationWaitStartedMs = 0L
    }

    /** True while a confirmation wait is actively suspending the voice deadline. */
    fun isConfirmingWaitActive(): Boolean = synchronized(deadlineLock) { confirmationWaitActive }

    private fun isCurrent(id: Long) = !released && foreground && sessionId == id && state == VoiceState.LISTENING
    private fun isCurrentOutput(id: Long) = !released && outputSessionId == id && foreground

    companion object {
        const val DEFAULT_RESPONSE_TIMEOUT_MS = 120_000L
        /** How long a confirmation decision is given before the normal deadline resumes. */
        const val DEFAULT_CONFIRMATION_WAIT_TIMEOUT_MS = ToolConfirmationDeadlines.DECISION_WINDOW_MS
        /** Absolute cap on a suspended voice deadline; a forgotten prompt still ends. */
        const val DEFAULT_CONFIRMATION_HARD_CAP_MS = ToolConfirmationDeadlines.HARD_CAP_MS
    }
}

internal fun defaultMonotonicMillis(): Long = System.nanoTime() / 1_000_000L
