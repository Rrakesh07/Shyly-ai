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

    private var initializing = false

    override fun initialize(callback: (Boolean) -> Unit) {
        if (released) { callback(false); return }
        if (engine != null && ready) { callback(true); return }
        if (initializing) { callback(false); return }
        // A previous init failure must not disable speech for the whole
        // process: tear the failed engine down and try again on demand.
        engine?.let { runCatching { it.shutdown() } }
        engine = null
        ready = false
        initializing = true
        engine = TextToSpeech(appContext) { status ->
            initializing = false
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
        if (!requestFocus()) {
            listener.onInterrupted("Speech couldn't start because another app is using audio.")
            return
        }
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
        } else if (preferredLanguageTag.isNotBlank() && installedVoices.isNotEmpty()) {
            // No voice for this reply's language: say so honestly instead
            // of reading Hindi/Nepali text with a wrong-language voice.
            val languageName = Locale.forLanguageTag(preferredLanguageTag)
                .getDisplayLanguage(Locale.ENGLISH).ifBlank { preferredLanguageTag }
            failCurrent(
                "No $languageName voice is installed on this device, so I can't read this reply aloud. " +
                    "The text is in the chat; install a $languageName voice in your text-to-speech settings to hear it.",
            )
            return
        } else {
            // No installed voice matched (or the engine exposes no voice
            // list): let the engine's language API select the closest voice
            // for this reply's language rather than keeping a stale voice
            // chosen for an earlier message in another language.
            val languageResult = tts.setLanguage(
                preferredLanguageTag.takeIf { it.isNotBlank() }
                    ?.let(Locale::forLanguageTag) ?: Locale.getDefault(),
            )
            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                languageResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                failCurrent("No voice for this reply's language is installed on this device. The text is in the chat.")
                return
            }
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
            listener?.onInterrupted("Speech couldn't resume because another app is using audio.")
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


    private fun requestFocus(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                // Marshal focus callbacks to the main thread: they mutate
                // playback state that the UI thread also owns.
                .setOnAudioFocusChangeListener({ change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (!paused) {
                            val listener = currentListener
                            stop()
                            listener?.onInterrupted("Speech was interrupted by another app.")
                        }
                    }
                }, mainHandler)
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

/** Longest single utterance; sentence-sized so pause/resume restarts at most one sentence. */
internal const val MAX_SPEECH_CHUNK_CHARS = 400

/**
 * Prepares reply text for speech and splits it into sentence-sized chunks.
 * Markdown structure is removed without corrupting words: `snake_case` and
 * math keep their underscores/asterisks, only paired emphasis markers,
 * heading/quote/bullet prefixes go. Sentence boundaries include the
 * Devanagari danda (।) used in Hindi/Nepali text.
 */
internal fun splitForSpeech(text: String, maxChunkChars: Int = MAX_SPEECH_CHUNK_CHARS): List<String> {
    val normalized = text
        .replace(Regex("```[\\s\\S]*?```"), " Code sample omitted. ")
        .replace(Regex("`([^`]+)`")) { it.groupValues[1] }
        .replace(Regex("\\[([^]]+)]\\(([^)]+)\\)")) { it.groupValues[1] }
        .replace("**", "").replace("__", "").replace("~~", "")
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s+"), "")
        .replace(Regex("(?m)^\\s*>\\s?"), "")
        .replace(Regex("(?m)^\\s*[-*+]\\s+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (normalized.isEmpty()) return emptyList()
    val sentences = normalized
        .split(Regex("(?<=[.!?।])\\s+"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    val out = mutableListOf<String>()
    var current = StringBuilder()
    fun flush() {
        if (current.isNotEmpty()) { out += current.toString(); current = StringBuilder() }
    }
    for (sentence in sentences) {
        var remaining = sentence
        while (remaining.length > maxChunkChars) {
            flush()
            // Prefer a clause boundary, then a word boundary, in the window.
            val window = remaining.take(maxChunkChars)
            val cut = maxOf(
                window.lastIndexOf(", "), window.lastIndexOf("; "),
                window.lastIndexOf(": "), window.lastIndexOf(" — "),
            ).takeIf { it > maxChunkChars / 3 }?.plus(1)
                ?: window.lastIndexOf(' ').takeIf { it > 0 }
                ?: maxChunkChars
            out += remaining.take(cut).trim()
            remaining = remaining.drop(cut).trim()
        }
        if (current.isNotEmpty() && current.length + 1 + remaining.length > maxChunkChars) flush()
        if (current.isNotEmpty()) current.append(' ')
        current.append(remaining)
    }
    flush()
    return out
}
