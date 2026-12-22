package ai.shyly.assistant.voice

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.app.Activity
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.RecognitionSupportCallback
import android.speech.SpeechRecognizer
import java.util.Locale

internal class AndroidSpeechRecognitionEngine(context: Context) : SpeechRecognitionPort {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    private var listener: SpeechRecognitionPort.Listener? = null
    private var released = false

    override val available: Boolean
        get() = !released && SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun start(languageTag: String, listener: SpeechRecognitionPort.Listener) {
        check(!released) { "Speech recognition was already released." }
        if (!available) throw IllegalStateException("Speech recognition is unavailable on this device.")
        this.listener = listener
        val service = recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also { recognizer = it }
        service.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { this@AndroidSpeechRecognitionEngine.listener?.onReady() }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                // This is recognizer microphone input level, not an invented animation value.
                this@AndroidSpeechRecognitionEngine.listener?.onInputLevel(((rmsdB + 2f) / 14f).coerceIn(0f, 1f))
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) {
                this@AndroidSpeechRecognitionEngine.listener?.onError(readableSpeechError(error))
            }
            override fun onResults(results: Bundle?) {
                val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                this@AndroidSpeechRecognitionEngine.listener?.onFinal(words)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val words = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (words.isNotBlank()) this@AndroidSpeechRecognitionEngine.listener?.onPartial(words)
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag.ifBlank { Locale.getDefault().toLanguageTag() })
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag.ifBlank { Locale.getDefault().toLanguageTag() })
        }
        service.startListening(intent)
    }

    override fun stop() { recognizer?.stopListening() }
    override fun cancel() { recognizer?.cancel(); listener = null }

    override fun supportedLanguages(callback: (List<String>) -> Unit) {
        // If recognition is unavailable, report no languages. Claiming the
        // device default is supported would mislead the settings UI.
        if (!available) {
            callback(emptyList())
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val tags = intent?.getStringArrayListExtra(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES).orEmpty()
                    callback(tags.filter { it.isNotBlank() }.distinct())
                }
            }
            runCatching {
                appContext.sendOrderedBroadcast(
                    Intent(RecognizerIntent.ACTION_GET_LANGUAGE_DETAILS), null, receiver, null,
                    Activity.RESULT_OK, null, null,
                )
            }.onFailure { callback(emptyList()) }
            return
        }
        val service = recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also { recognizer = it }
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        }
        service.checkRecognitionSupport(request, appContext.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(support: android.speech.RecognitionSupport) {
                val tags = (support.installedOnDeviceLanguages + support.onlineLanguages)
                    .filter { it.isNotBlank() }.distinct()
                callback(tags)
            }
            override fun onError(error: Int) { callback(emptyList()) }
        })
    }

    override fun release() {
        if (released) return
        released = true
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        listener = null
    }

    private fun readableSpeechError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "The microphone couldn't be accessed. Check that another app isn't using it."
        SpeechRecognizer.ERROR_CLIENT -> "Speech recognition stopped. Tap the microphone to try again."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed for voice input."
        SpeechRecognizer.ERROR_NETWORK -> "The speech service couldn't connect. Check your internet connection."
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "The speech service took too long to respond."
        SpeechRecognizer.ERROR_NO_MATCH -> "I didn't catch those words. Please try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The speech service is busy. Wait a moment and try again."
        SpeechRecognizer.ERROR_SERVER -> "The speech service had a problem. Please try again."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything. Tap the microphone when you're ready."
        // Language-support failures must say so: the fix is choosing an
        // installed language in Settings → Voice, not retrying blindly.
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
            "This device's speech service doesn't support the selected language. Choose another speech language in Settings."
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            "The selected speech language isn't downloaded on this device. Choose another speech language in Settings, or download it in your speech service settings."
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS ->
            "The speech service is busy. Wait a moment and try again."
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            "The speech service disconnected. Check your internet connection and try again."
        else -> "Speech recognition failed. Please try again."
    }
}
