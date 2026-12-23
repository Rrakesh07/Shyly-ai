package ai.shyly.assistant.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.sqrt

/**
 * Microphone capture for Gemini Live: 16 kHz, 16-bit PCM, mono, delivered
 * in ~100 ms chunks on a background thread together with a normalized RMS
 * amplitude (0.0 silence .. 1.0 full scale) for the orb/waveform UI.
 *
 * [start] returns false instead of throwing when RECORD_AUDIO is not
 * granted or the recorder cannot initialize, so the caller can ask for the
 * permission or show an honest error. Call [stop] when the session ends.
 */
class PcmAudioRecorder(
    context: Context,
    private val onChunk: (pcm: ByteArray, rmsAmplitude: Float) -> Unit,
    private val onError: (message: String) -> Unit = {},
) {
    private val appContext = context.applicationContext

    @Volatile
    var isRecording: Boolean = false
        private set

    /** Most recent RMS amplitude, 0f..1f. */
    @Volatile
    var lastAmplitude: Float = 0f
        private set

    private var recorder: AudioRecord? = null
    private var thread: Thread? = null

    fun hasPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    @Synchronized
    fun start(): Boolean {
        if (isRecording) return true
        if (!hasPermission()) return false

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return false
        val bufferSize = maxOf(minBuffer * 2, CHUNK_BYTES * 2)

        val audioRecord = runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bufferSize)
                .build()
        }.getOrNull() ?: return false

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            return false
        }
        val started = runCatching { audioRecord.startRecording() }.isSuccess &&
            audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING
        if (!started) {
            audioRecord.release()
            return false
        }

        recorder = audioRecord
        isRecording = true
        thread = Thread({ readLoop(audioRecord) }, "shyly-pcm-recorder").apply {
            isDaemon = true
            start()
        }
        return true
    }

    @Synchronized
    fun stop() {
        isRecording = false
        val audioRecord = recorder
        recorder = null
        runCatching { audioRecord?.stop() }
        // The read loop exits when isRecording flips / read() errors after
        // stop(); join briefly so the mic is released before returning.
        val worker = thread
        thread = null
        if (worker != null && worker !== Thread.currentThread()) {
            runCatching { worker.join(STOP_JOIN_MS) }
        }
        runCatching { audioRecord?.release() }
        lastAmplitude = 0f
    }

    private fun readLoop(audioRecord: AudioRecord) {
        val buffer = ByteArray(CHUNK_BYTES)
        while (isRecording) {
            val read = runCatching { audioRecord.read(buffer, 0, buffer.size) }
                .getOrDefault(AudioRecord.ERROR_INVALID_OPERATION)
            when {
                read > 0 -> {
                    val chunk = buffer.copyOf(read)
                    val amplitude = rmsAmplitude(chunk, read)
                    lastAmplitude = amplitude
                    runCatching { onChunk(chunk, amplitude) }
                }
                read == 0 -> Unit // No data yet; keep reading.
                else -> {
                    if (isRecording) {
                        isRecording = false
                        onError("Microphone recording stopped unexpectedly.")
                    }
                    return
                }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16000

        /** 100 ms of 16 kHz PCM16 mono. */
        const val CHUNK_BYTES = SAMPLE_RATE_HZ / 10 * 2
        private const val STOP_JOIN_MS = 300L

        /** Normalized RMS of little-endian PCM16 samples, 0f..1f. */
        fun rmsAmplitude(pcm: ByteArray, length: Int = pcm.size): Float {
            val sampleCount = length / 2
            if (sampleCount == 0) return 0f
            var sumSquares = 0.0
            var i = 0
            while (i + 1 < length) {
                val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
                val normalized = sample.toShort().toDouble() / Short.MAX_VALUE
                sumSquares += normalized * normalized
                i += 2
            }
            return sqrt(sumSquares / sampleCount).toFloat().coerceIn(0f, 1f)
        }
    }
}
