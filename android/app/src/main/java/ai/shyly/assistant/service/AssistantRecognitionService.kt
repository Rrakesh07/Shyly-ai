package ai.shyly.assistant.service

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Recognition service declared so SHYLY can be a complete voice-interaction
 * implementation (a [android.service.voice.VoiceInteractionService] must name
 * a recognition service).
 *
 * SHYLY has no speech engine of its own, so this delegates to another
 * installed recognition service (typically the system/Google one) through
 * [SpeechRecognizer] with an explicit component. Delegating to the *default*
 * recognizer would recurse into this service when SHYLY itself is default,
 * so the first recognizer from a different package is chosen instead. If no
 * other recognizer exists, callers get an honest [SpeechRecognizer.ERROR_CLIENT]
 * rather than a hang or fabricated results.
 */
class AssistantRecognitionService : RecognitionService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var activeCallback: Callback? = null

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        // SpeechRecognizer must be created and used on the main thread.
        mainHandler.post { startListeningOnMain(recognizerIntent, listener) }
    }

    override fun onStopListening(listener: Callback) {
        mainHandler.post { runCatching { recognizer?.stopListening() } }
    }

    override fun onCancel(listener: Callback) {
        mainHandler.post {
            runCatching { recognizer?.cancel() }
            destroyRecognizer()
            if (activeCallback === listener) activeCallback = null
        }
    }

    override fun onDestroy() {
        mainHandler.post { destroyRecognizer() }
        super.onDestroy()
    }

    private fun startListeningOnMain(recognizerIntent: Intent, listener: Callback) {
        destroyRecognizer()
        activeCallback = listener

        val component = externalRecognizerComponent()
        if (component == null || !SpeechRecognizer.isRecognitionAvailable(this)) {
            listener.safeError(SpeechRecognizer.ERROR_CLIENT)
            activeCallback = null
            return
        }

        val speechRecognizer = runCatching {
            SpeechRecognizer.createSpeechRecognizer(this, component)
        }.getOrNull()
        if (speechRecognizer == null) {
            listener.safeError(SpeechRecognizer.ERROR_CLIENT)
            activeCallback = null
            return
        }
        recognizer = speechRecognizer
        speechRecognizer.setRecognitionListener(ForwardingListener(listener))
        val intent = Intent(recognizerIntent).apply {
            if (!hasExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE)) {
                putExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
        }
        runCatching { speechRecognizer.startListening(intent) }
            .onFailure {
                listener.safeError(SpeechRecognizer.ERROR_CLIENT)
                destroyRecognizer()
                activeCallback = null
            }
    }

    /** First installed recognition service that is not SHYLY itself. */
    private fun externalRecognizerComponent(): ComponentName? {
        val intent = Intent(SERVICE_INTERFACE)
        val services = runCatching {
            @Suppress("DEPRECATION")
            packageManager.queryIntentServices(intent, 0)
        }.getOrDefault(emptyList())
        return services
            .mapNotNull { it.serviceInfo }
            .firstOrNull { it.packageName != packageName }
            ?.let { ComponentName(it.packageName, it.name) }
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun Callback.safeError(error: Int) {
        runCatching { error(error) }
    }

    private inner class ForwardingListener(
        private val callback: Callback,
    ) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            runCatching { callback.readyForSpeech(params ?: Bundle()) }
        }

        override fun onBeginningOfSpeech() {
            runCatching { callback.beginningOfSpeech() }
        }

        override fun onRmsChanged(rmsdB: Float) {
            runCatching { callback.rmsChanged(rmsdB) }
        }

        override fun onBufferReceived(buffer: ByteArray?) {
            runCatching { callback.bufferReceived(buffer ?: ByteArray(0)) }
        }

        override fun onEndOfSpeech() {
            runCatching { callback.endOfSpeech() }
        }

        override fun onError(error: Int) {
            runCatching { callback.error(error) }
            mainHandler.post {
                destroyRecognizer()
                if (activeCallback === callback) activeCallback = null
            }
        }

        override fun onResults(results: Bundle?) {
            runCatching { callback.results(results ?: Bundle()) }
            mainHandler.post {
                destroyRecognizer()
                if (activeCallback === callback) activeCallback = null
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            runCatching { callback.partialResults(partialResults ?: Bundle()) }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {
            // RecognitionService.Callback has no event() sink; nothing to forward.
        }
    }
}
