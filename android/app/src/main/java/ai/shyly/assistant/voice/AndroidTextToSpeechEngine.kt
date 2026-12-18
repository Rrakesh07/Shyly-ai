package ai.shyly.assistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import kotlin.math.sqrt

internal class AndroidTextToSpeechEngine(context: Context) : SpeechOutputPort {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var engine: TextToSpeech? = null
    private var ready = false
    private var released = false
    private var chunks = emptyList<String>()
    private var chunkIndex = 0
    private var charOffset = 0
    private var chunkStartOffset = 0
    private var currentUtteranceId = ""
    private var currentListener: SpeechOutputPort.Listener? = null
    private var speechRate = 1f
    private var preferredVoiceName = ""
    private var preferredLanguageTag = ""
    private var paused = false
    private var focusRequest: AudioFocusRequest? = null

    override fun initialize(callback: (Boolean) -> Unit) {
        if (released) { callback(false); return }
        if (engine != null) { callback(ready); return }
        engine = TextToSpeech(appContext) { status ->
            ready = status == TextToSpeech.SUCCESS && !released
            val tts = engine
            if (ready && tts != null) {
                tts.setAudioAttributes(attributes)
                tts.setOnUtteranceProgressListener(progressListener)
            }
            callback(ready)
        }
    }

    override fun voices(): List<VoiceChoice> = engine?.voices.orEmpty()
        .map { voice -> VoiceChoice(voice.name, voice.locale.toLanguageTag(), "${voice.locale.displayName} · ${voice.name}") }
        .sortedWith(compareBy({ it.languageTag }, { it.label }))

    override fun speak(text: String, settings: VoiceSettings, listener: SpeechOutputPort.Listener) {
        if (!ready || released) { listener.onError("Text-to-speech isn't ready on this device."); return }
        stop()
        if (!requestFocus()) { listener.onInterrupted(); return }
        chunks = splitForSpeech(text)
        if (chunks.isEmpty()) { listener.onCompleted(); abandonFocus(); return }
        chunkIndex = 0
        charOffset = 0
        speechRate = settings.speechRate.coerceIn(0.6f, 1.6f)
        preferredVoiceName = settings.voiceName
        preferredLanguageTag = settings.languageTag
        currentListener = listener
        paused = false
        speakCurrentChunk(resuming = false)
    }

    private fun speakCurrentChunk(resuming: Boolean) {
        val tts = engine ?: return
        if (chunkIndex !in chunks.indices) { complete(); return }
        val chunk = chunks[chunkIndex]
        val installedVoices = tts.voices.orEmpty().map { voice ->
            VoiceChoice(voice.name, voice.locale.toLanguageTag(), "${voice.locale.displayName} · ${voice.name}") to voice
        }
        val selected = SpeechLanguageMatcher.selectVoice(
            voices = installedVoices.map { it.first },
            preferredName = preferredVoiceName,
            preferredLanguageTag = preferredLanguageTag,
            defaultLanguageTag = Locale.getDefault().toLanguageTag(),
        )
        val chosenVoice = selected?.let { choice ->
            installedVoices.firstOrNull {
                it.first.name == choice.name && it.first.languageTag == choice.languageTag
            }?.second
        }
        if (chosenVoice != null) {
            tts.voice = chosenVoice
        } else if (installedVoices.isEmpty()) {
            // Some engines expose no voice list. Let the engine's language API
            // select the closest installed voice rather than keeping a voice
            // chosen for an earlier message.
            tts.language = Locale.getDefault()
        }
        tts.setSpeechRate(speechRate)
        currentUtteranceId = UUID.randomUUID().toString()
        if (!resuming) charOffset = 0
        chunkStartOffset = charOffset.coerceIn(0, chunk.length)
        val spoken = chunk.substring(chunkStartOffset)
        if (spoken.isBlank()) { chunkIndex++; charOffset = 0; speakCurrentChunk(resuming = false); return }
        val result = tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, currentUtteranceId)
        if (result == TextToSpeech.ERROR) {
            failCurrent("The selected voice couldn't start. Try another voice.")
        }
    }

    /**
     * Clears the engine's playback state and audio focus before reporting an
     * error. Leaving the listener or focus request behind after a failed
     * utterance would make the next speak/stop operate on stale state.
     */
    private fun failCurrent(message: String) {
        val listener = currentListener
        stop()
        listener?.onError(message)
    }

    override fun pause(): Boolean {
        if (!ready || paused || currentListener == null) return false
        paused = true
        engine?.stop()
        abandonFocus()
        return true
    }

    override fun resume(): Boolean {
        if (!ready || !paused || currentListener == null) return false
        if (!requestFocus()) {
            val listener = currentListener
            stop()
            listener?.onInterrupted()
            return false
        }
        paused = false
        speakCurrentChunk(resuming = true)
        return true
    }

    override fun stop() {
        paused = false
        currentListener = null
        chunks = emptyList()
        chunkIndex = 0
        charOffset = 0
        chunkStartOffset = 0
        currentUtteranceId = ""
        runCatching { engine?.stop() }
        abandonFocus()
    }

    override fun release() {
        if (released) return
        released = true
        stop()
        engine?.shutdown()
        engine = null
        ready = false
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) { mainHandler.post {
            if (utteranceId == currentUtteranceId && !paused) currentListener?.onStarted()
        } }
        override fun onDone(utteranceId: String) { mainHandler.post {
            if (utteranceId != currentUtteranceId || paused) return@post
            chunkIndex++
            charOffset = 0
            if (chunkIndex < chunks.size) speakCurrentChunk(resuming = false) else complete()
        } }
        override fun onError(utteranceId: String) { mainHandler.post {
            if (utteranceId == currentUtteranceId && !paused) {
                failCurrent("Text-to-speech stopped unexpectedly.")
            }
        } }
        override fun onError(utteranceId: String, errorCode: Int) { onError(utteranceId) }
        override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) { mainHandler.post {
            if (utteranceId == currentUtteranceId && !paused) {
                charOffset = (chunkStartOffset + end).coerceIn(0, chunks.getOrNull(chunkIndex)?.length ?: 0)
            }
        } }
        override fun onAudioAvailable(utteranceId: String, audio: ByteArray) { mainHandler.post {
            if (utteranceId != currentUtteranceId || paused || audio.size < 2) return@post
            var sumSquares = 0.0
            var count = 0
            var index = 0
            while (index + 1 < audio.size) {
                val sample = ((audio[index + 1].toInt() shl 8) or (audio[index].toInt() and 0xff)).toShort().toInt()
                sumSquares += sample.toDouble() * sample.toDouble()
                count++
                index += 2
            }
            if (count > 0) currentListener?.onAudioLevel((sqrt(sumSquares / count) / Short.MAX_VALUE).toFloat().coerceIn(0f, 1f))
        } }
    }

    private fun complete() {
        val listener = currentListener
        currentListener = null
        chunks = emptyList()
        chunkIndex = 0
        charOffset = 0
        abandonFocus()
        listener?.onCompleted()
    }

    private fun splitForSpeech(text: String): List<String> {
        val normalized = text
            .replace(Regex("```[\\s\\S]*?```"), " Code sample omitted. ")
            .replace(Regex("`([^`]+)`")) { it.groupValues[1] }
            .replace(Regex("\\[([^]]+)]\\(([^)]+)\\)")) { it.groupValues[1] }
            .replace(Regex("[*_~>#]"), "")
            .trim()
        if (normalized.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        val sentence = Regex("(?<=[.!?])\\s+")
        var current = StringBuilder()
        normalized.split(sentence).forEach { part ->
            var remaining = part
            while (remaining.length > 2800) {
                if (current.isNotEmpty()) { out += current.toString(); current = StringBuilder() }
                out += remaining.take(2800)
                remaining = remaining.drop(2800)
            }
            if (current.length + remaining.length > 2800 && current.isNotEmpty()) {
                out += current.toString()
                current = StringBuilder()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(remaining)
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    private fun requestFocus(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (!paused) {
                            val listener = currentListener
                            stop()
                            listener?.onInterrupted()
                        }
                    }
                }
                .build()
            focusRequest = request
            return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        @Suppress("DEPRECATION")
        return audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }
}
