package ai.shyly.assistant.live

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gemini Live (BidiGenerateContent) WebSocket client for real-time voice.
 *
 * The API key is supplied by the caller (see [LiveKeyStore]) and is only
 * placed in the connection URL required by the API. It is never logged, and
 * error messages are scrubbed of it before reaching [Listener.onError].
 *
 * Flow: [connect] -> setup message (model, audio response, tools) ->
 * [Listener.onReady] on `setupComplete` -> stream microphone PCM with
 * [sendPcm16kChunk] (16 kHz, 16-bit, mono) -> receive 24 kHz PCM via
 * [Listener.onAudio], transcripts via [Listener.onTranscript], and tool
 * calls via [Listener.onToolCall]; answer each tool call with
 * [sendToolResponse]. Callbacks arrive on OkHttp's WebSocket thread, not
 * the main thread.
 */
class GeminiLiveAssistantClient(
    private val apiKey: String,
    private val model: String = DEFAULT_MODEL,
    private val systemInstruction: String? = null,
    private val voiceName: String = "Aoede",
    private val listener: Listener,
    private val httpClient: OkHttpClient = defaultClient(),
) {

    /** A function call requested by the model. [id] must be echoed back. */
    data class ToolCall(val id: String, val name: String, val args: JSONObject)

    interface Listener {
        /** Setup accepted; audio may now be streamed. */
        fun onReady() {}

        /** Model speech audio: PCM 16-bit mono at [sampleRateHz] (24000). */
        fun onAudio(pcm: ByteArray, sampleRateHz: Int) {}

        /**
         * Transcript text. [fromUser] distinguishes the user's speech from
         * the model's spoken reply; [isFinal] marks a completed utterance.
         */
        fun onTranscript(text: String, fromUser: Boolean, isFinal: Boolean) {}

        /** The model wants the app to run a tool. Reply via sendToolResponse. */
        fun onToolCall(call: ToolCall) {}

        /** The model cancelled previously issued tool calls. */
        fun onToolCallCancellation(ids: List<String>) {}

        fun onTurnComplete() {}

        /** Human-readable failure. Never contains the API key. */
        fun onError(message: String) {}

        fun onClosed(code: Int, reason: String) {}
    }

    private val connectingOrOpen = AtomicBoolean(false)

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var setupComplete = false

    val isReady: Boolean get() = setupComplete && webSocket != null

    /** Opens the socket and sends setup. Returns false if already connected. */
    fun connect(): Boolean {
        if (apiKey.isBlank()) {
            listener.onError("Gemini Live API key is missing.")
            return false
        }
        if (!connectingOrOpen.compareAndSet(false, true)) return false
        val url = "$ENDPOINT?key=$apiKey"
        val request = Request.Builder().url(url).build()
        webSocket = httpClient.newWebSocket(request, SocketListener())
        return true
    }

    /**
     * Streams one microphone chunk: PCM 16-bit mono at 16 kHz.
     * Returns false (chunk dropped) until setup completes or after close.
     */
    fun sendPcm16kChunk(pcm: ByteArray): Boolean {
        if (!isReady || pcm.isEmpty()) return false
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("data", Base64.encodeToString(pcm, Base64.NO_WRAP))
                    .put("mimeType", "audio/pcm;rate=16000"),
            ),
        )
        return webSocket?.send(payload.toString()) ?: false
    }

    /** Sends a typed user turn into the live session. */
    fun sendText(text: String): Boolean {
        if (!isReady || text.isBlank()) return false
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text))),
                    ),
                )
                .put("turnComplete", true),
        )
        return webSocket?.send(payload.toString()) ?: false
    }

    /** Answers a tool call with a JSON result object. */
    fun sendToolResponse(id: String, name: String, result: JSONObject): Boolean {
        val socket = webSocket ?: return false
        val payload = JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", id)
                        .put("name", name)
                        .put("response", result),
                ),
            ),
        )
        return socket.send(payload.toString())
    }

    /** Answers a tool call with a plain-text result. */
    fun sendToolResponse(id: String, name: String, result: String): Boolean =
        sendToolResponse(id, name, JSONObject().put("result", result))

    fun close() {
        setupComplete = false
        connectingOrOpen.set(false)
        val socket = webSocket
        webSocket = null
        if (socket != null && !socket.close(NORMAL_CLOSURE, "client closing")) {
            socket.cancel()
        }
    }

    private fun scrub(message: String?): String =
        (message ?: "Gemini Live connection failed.")
            .replace(apiKey, "[redacted]")

    private inner class SocketListener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!webSocket.send(setupMessage().toString())) {
                listener.onError("Could not send Gemini Live setup.")
                close()
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            handleMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            handleMessage(bytes.utf8())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            setupComplete = false
            connectingOrOpen.set(false)
            if (this@GeminiLiveAssistantClient.webSocket === webSocket) {
                this@GeminiLiveAssistantClient.webSocket = null
            }
            listener.onClosed(code, scrub(reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            setupComplete = false
            connectingOrOpen.set(false)
            if (this@GeminiLiveAssistantClient.webSocket === webSocket) {
                this@GeminiLiveAssistantClient.webSocket = null
            }
            val detail = when (response?.code) {
                400 -> "Gemini Live rejected the request (check the model name)."
                401, 403 -> "Gemini Live rejected the API key."
                429 -> "Gemini Live rate limit reached. Please wait and retry."
                else -> scrub(t.message)
            }
            listener.onError(detail)
        }
    }

    private fun handleMessage(text: String) {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return

        if (root.has("setupComplete")) {
            setupComplete = true
            listener.onReady()
            return
        }
        root.optJSONObject("error")?.let { error ->
            listener.onError(scrub(error.optString("message").ifBlank { null }))
            return
        }
        root.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                listener.onToolCall(
                    ToolCall(
                        id = call.optString("id"),
                        name = call.optString("name"),
                        args = call.optJSONObject("args") ?: JSONObject(),
                    ),
                )
            }
        }
        root.optJSONObject("toolCallCancellation")?.optJSONArray("ids")?.let { ids ->
            listener.onToolCallCancellation(
                (0 until ids.length()).mapNotNull { ids.optString(it).ifBlank { null } },
            )
        }
        root.optJSONObject("goAway")?.let {
            listener.onError("Gemini Live session is ending; please reconnect.")
        }

        val serverContent = root.optJSONObject("serverContent") ?: return
        serverContent.optJSONObject("inputTranscription")?.let { transcript ->
            val value = transcript.optString("text")
            if (value.isNotEmpty()) {
                listener.onTranscript(value, fromUser = true, isFinal = transcript.optBoolean("finished"))
            }
        }
        serverContent.optJSONObject("outputTranscription")?.let { transcript ->
            val value = transcript.optString("text")
            if (value.isNotEmpty()) {
                listener.onTranscript(value, fromUser = false, isFinal = transcript.optBoolean("finished"))
            }
        }
        val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                part.optJSONObject("inlineData")?.let { inline ->
                    val data = inline.optString("data")
                    if (data.isNotEmpty()) {
                        val pcm = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()
                        if (pcm != null) {
                            listener.onAudio(pcm, sampleRateFromMime(inline.optString("mimeType")))
                        }
                    }
                }
                val spokenText = part.optString("text")
                if (spokenText.isNotEmpty()) {
                    listener.onTranscript(spokenText, fromUser = false, isFinal = false)
                }
            }
        }
        if (serverContent.optBoolean("turnComplete")) {
            listener.onTurnComplete()
        }
    }

    private fun sampleRateFromMime(mimeType: String): Int =
        Regex("""rate=(\d+)""").find(mimeType)?.groupValues?.get(1)?.toIntOrNull()
            ?: OUTPUT_SAMPLE_RATE_HZ

    private fun setupMessage(): JSONObject {
        val setup = JSONObject()
            .put("model", if (model.startsWith("models/")) model else "models/$model")
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceName),
                            ),
                        ),
                    ),
            )
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", toolDeclarations())))
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
        if (!systemInstruction.isNullOrBlank()) {
            setup.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction)),
                ),
            )
        }
        return JSONObject().put("setup", setup)
    }

    private fun toolDeclarations(): JSONArray = JSONArray()
        .put(
            declaration(
                name = "open_app",
                description = "Open an installed app by its display name, e.g. YouTube, WhatsApp, Chrome, Spotify.",
                properties = JSONObject().put(
                    "app_name",
                    JSONObject().put("type", "STRING").put("description", "App display name."),
                ),
                required = listOf("app_name"),
            ),
        )
        .put(
            declaration(
                name = "play_media",
                description = "Play a song, video, or other media matching a search query.",
                properties = JSONObject()
                    .put(
                        "query",
                        JSONObject().put("type", "STRING")
                            .put("description", "What to play, e.g. a song or video title."),
                    )
                    .put(
                        "app",
                        JSONObject().put("type", "STRING")
                            .put("description", "Optional preferred app, e.g. YouTube, YouTube Music, Spotify."),
                    ),
                required = listOf("query"),
            ),
        )
        .put(
            declaration(
                name = "make_call",
                description = "Call a contact by name or a phone number. The app asks the user to confirm before dialing.",
                properties = JSONObject()
                    .put(
                        "contact_name",
                        JSONObject().put("type", "STRING").put("description", "Contact display name."),
                    )
                    .put(
                        "phone_number",
                        JSONObject().put("type", "STRING").put("description", "Phone number, if given directly."),
                    ),
                required = emptyList(),
            ),
        )
        .put(
            declaration(
                name = "set_flashlight",
                description = "Turn the device flashlight (torch) on or off.",
                properties = JSONObject().put(
                    "enabled",
                    JSONObject().put("type", "BOOLEAN").put("description", "True to turn on, false to turn off."),
                ),
                required = listOf("enabled"),
            ),
        )
        .put(
            declaration(
                name = "device_control",
                description = "Perform a system action: navigation, notifications, quick settings, lock screen, or volume.",
                properties = JSONObject().put(
                    "action",
                    JSONObject()
                        .put("type", "STRING")
                        .put(
                            "enum",
                            JSONArray()
                                .put("back").put("home").put("recents")
                                .put("notifications").put("quick_settings")
                                .put("lock_screen")
                                .put("volume_up").put("volume_down")
                                .put("mute").put("unmute"),
                        )
                        .put("description", "The system action to perform."),
                ),
                required = listOf("action"),
            ),
        )

    private fun declaration(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>,
    ): JSONObject {
        val parameters = JSONObject()
            .put("type", "OBJECT")
            .put("properties", properties)
        if (required.isNotEmpty()) {
            parameters.put("required", JSONArray(required))
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", parameters)
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-2.0-flash-live-001"
        const val OUTPUT_SAMPLE_RATE_HZ = 24000
        private const val NORMAL_CLOSURE = 1000
        private const val ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/" +
                "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // Long-lived stream.
            .build()
    }
}
