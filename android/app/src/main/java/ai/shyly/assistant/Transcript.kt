package ai.shyly.assistant

import ai.shyly.assistant.tools.TOOL_CALL_ID_PATTERN
import ai.shyly.assistant.tools.TOOL_NAME_PATTERN
import ai.shyly.assistant.tools.ToolCallRequest
import ai.shyly.assistant.tools.ToolPipeline
import ai.shyly.assistant.tools.ToolRegistry
import java.io.IOException
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject

enum class Status { COMPLETE, STREAMING, INTERRUPTED }
data class Message(
    val role: String,
    val content: String,
    val status: Status = Status.COMPLETE,
    val note: String = "",
    val id: String = java.util.UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis(),
)

internal object Transcript {
    private fun row(role: String, content: String) = JSONObject().put("role", role).put("content", content)
    private fun row(m: Message) = row(m.role, m.content)

    private fun boundedContent(text: String, charLimit: Int = MESSAGE_CHAR_LIMIT, byteLimit: Int = BODY_BUDGET - 128): String {
        val out = StringBuilder()
        var chars = 0
        var bytes = 0
        val points = text.codePoints().iterator()
        while (points.hasNext()) {
            val point = points.nextInt()
            val pointChars = Character.charCount(point)
            val pointBytes = when {
                point <= 0x7f -> 1
                point <= 0x7ff -> 2
                point <= 0xffff -> 3
                else -> 4
            }
            if (chars + pointChars > charLimit || bytes + pointBytes > byteLimit) break
            out.appendCodePoint(point)
            chars += pointChars
            bytes += pointBytes
        }
        return out.toString()
    }

    /**
     * Largest prefix of [content] whose JSON row fits [maxRowBytes]. Binary
     * search on length; a split surrogate pair is backed off one char.
     */
    private fun boundedRow(role: String, content: String, maxRowBytes: Int): JSONObject {
        val candidate = boundedContent(content)
        fun safeLength(length: Int): Int {
            var safe = length.coerceIn(0, candidate.length)
            if (safe > 0 && safe < candidate.length &&
                Character.isHighSurrogate(candidate[safe - 1]) && Character.isLowSurrogate(candidate[safe])
            ) safe--
            return safe
        }
        fun rowBytes(length: Int): Int =
            row(role, candidate.substring(0, safeLength(length))).toString().toByteArray(Charsets.UTF_8).size
        var low = 0
        var high = candidate.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (rowBytes(mid) <= maxRowBytes) low = mid else high = mid - 1
        }
        return row(role, candidate.substring(0, safeLength(low)))
    }

    private const val BODY_BUDGET = 64 * 1024 - 64
    private const val MESSAGE_LIMIT = 64
    private const val MESSAGE_CHAR_LIMIT = 16384

    /**
     * Total guidance (language instruction first, then personalization, then
     * budgeted memory facts) appended to the latest user message. Callers
     * budget each part to fit; this cap is only a final guard and, because
     * the language instruction leads, it is never the part cut.
     */
    internal const val GUIDANCE_CHAR_BUDGET = 1800

    /** Only these roles may be forwarded to the gateway (GW-5). */
    private val ALLOWED_ROLES = setOf("user", "assistant")

    /**
     * Sends the most recent bounded history and, when it fits, the opening
     * user turn for topic continuity. The latest user row is reserved first
     * and always included (truncated if necessary) even when tool protocol
     * overhead is large; older rows are evicted before it. Roles outside
     * user/assistant (e.g. a legacy `system`/`tool` row) are never forwarded.
     */
    fun request(
        messages: List<Message>,
        personalizationGuidance: String = "",
        tools: JSONArray? = null,
        toolMessages: List<JSONObject> = emptyList(),
    ): String {
        val usableTools = tools?.takeIf { it.length() > 0 }
        val extras = toolMessages.joinToString(",") { it.toString() }
        val extraBytes = if (extras.isEmpty()) 0 else extras.toByteArray(Charsets.UTF_8).size + 1
        val toolsOverhead = usableTools?.let { "\"tools\":".toByteArray(Charsets.UTF_8).size + it.toString().toByteArray(Charsets.UTF_8).size + 1 } ?: 0
        var bytes = 15 + extraBytes + toolsOverhead // `{"messages":[]}` plus any tool context.
        require(bytes < BODY_BUDGET) { "Tool context exceeds the gateway request budget." }
        val rowLimit = MESSAGE_LIMIT - toolMessages.size
        require(rowLimit >= 1) { "Too many tool messages for one request." }

        val guidance = personalizationGuidance.trim().take(GUIDANCE_CHAR_BUDGET)
        val latestUserIndex = messages.indexOfLast { it.role == "user" && it.content.isNotBlank() }

        // Reserve the latest user row first so the current question can never
        // be crowded out by older history or tool protocol rows. The user's
        // own text is bounded so the guidance (language instruction first)
        // survives whole instead of being cut by row truncation.
        var latestEntry: JSONObject? = null
        if (latestUserIndex >= 0) {
            val available = BODY_BUDGET - bytes - 1
            val content = if (guidance.isBlank()) {
                messages[latestUserIndex].content
            } else {
                val guidanceBytes = guidance.toByteArray(Charsets.UTF_8).size + 2
                val userBudgetBytes = (available - guidanceBytes - 64).coerceAtLeast(0)
                val userText = boundedContent(
                    messages[latestUserIndex].content,
                    charLimit = (MESSAGE_CHAR_LIMIT - guidance.length - 2).coerceAtLeast(0),
                    byteLimit = userBudgetBytes,
                )
                if (userText.isBlank()) guidance else "$userText\n\n$guidance"
            }
            latestEntry = boundedRow("user", content, available)
            bytes += latestEntry.toString().toByteArray(Charsets.UTF_8).size + 1
        }

        val recent = ArrayDeque<Pair<Int, JSONObject>>()
        val selectedIndices = mutableSetOf<Int>()
        if (latestUserIndex >= 0) selectedIndices.add(latestUserIndex)
        val historyRowLimit = rowLimit - if (latestEntry != null) 1 else 0
        for (index in messages.indices.reversed()) {
            if (recent.size == historyRowLimit) break
            if (index == latestUserIndex) continue
            val message = messages[index]
            if (message.role !in ALLOWED_ROLES || message.content.isBlank()) continue
            val entry = boundedRow(message.role, message.content, BODY_BUDGET - bytes - 1)
            val size = entry.toString().toByteArray(Charsets.UTF_8).size + 1
            if (bytes + size > BODY_BUDGET) continue
            recent.addFirst(index to entry)
            selectedIndices.add(index)
            bytes += size
        }
        // Opening user turn for topic continuity, evicting the oldest
        // non-latest row if needed. The latest user row is never evicted.
        val openingUserIndex = messages.indexOfFirst { it.role == "user" && it.content.isNotBlank() }
        if (openingUserIndex >= 0 && openingUserIndex !in selectedIndices && historyRowLimit > 0) {
            val opening = messages[openingUserIndex]
            var entry = boundedRow("user", opening.content, BODY_BUDGET - bytes - 1)
            var size = entry.toString().toByteArray(Charsets.UTF_8).size + 1
            val evicted = if (recent.size == historyRowLimit) recent.removeFirst() else null
            if (evicted != null) bytes -= evicted.second.toString().toByteArray(Charsets.UTF_8).size + 1
            if (bytes + size > BODY_BUDGET && evicted != null) {
                // Retry against the space the eviction actually freed.
                entry = boundedRow("user", opening.content, BODY_BUDGET - bytes - 1)
                size = entry.toString().toByteArray(Charsets.UTF_8).size + 1
            }
            if (bytes + size <= BODY_BUDGET) {
                recent.addFirst(openingUserIndex to entry)
                bytes += size
            } else if (evicted != null) {
                recent.addFirst(evicted)
                bytes += evicted.second.toString().toByteArray(Charsets.UTF_8).size + 1
            }
        }
        val rows = JSONArray()
        val ordered = recent.toMutableList()
        latestEntry?.let { ordered += latestUserIndex to it }
        ordered.sortedBy { it.first }.forEach { rows.put(it.second) }
        toolMessages.forEach { rows.put(it) }
        val request = JSONObject().put("messages", rows)
        if (usableTools != null) request.put("tools", usableTools)
        return request.toString()
    }

    fun save(messages: List<Message>): String = JSONArray().apply {
        messages.forEach { put(row(it).put("status", it.status.name).put("note", it.note).put("id", it.id).put("createdAt", it.createdAt)) }
    }.toString()

    fun restore(json: String): List<Message> {
        val rows = JSONArray(json)
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val state = Status.valueOf(row.getString("status"))
            Message(
                role = row.getString("role"),
                content = row.getString("content"),
                status = if (state == Status.STREAMING) Status.INTERRUPTED else state,
                note = row.optString("note"),
                id = row.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                createdAt = row.optLong("createdAt", System.currentTimeMillis()),
            )
        }
    }
}

internal sealed interface GatewayEvent {
    data class Delta(val text: String) : GatewayEvent
    data class ToolCall(val call: ToolCallRequest) : GatewayEvent
    object Done : GatewayEvent
}

/** Shared gateway HTTP request construction (endpoint + auth + NDJSON accept). */
internal object GatewayTransport {
    fun postNdjson(endpoint: String, token: String, body: RequestBody): Request =
        Request.Builder()
            .url(endpoint)
            .post(body)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/x-ndjson")
            .build()
}

/**
 * Bounds for one streamed gateway response (GW-1). A slow-drip or runaway
 * stream must fail honestly instead of growing the reply without limit.
 * [deadlineNanos] is a [System.nanoTime] deadline checked between lines;
 * the caller also sets the OkHttp call timeout so a blocked read aborts.
 */
internal data class StreamLimits(
    val maxLines: Int = DEFAULT_MAX_LINES,
    val maxDeltaChars: Int = DEFAULT_MAX_DELTA_CHARS,
    val deadlineNanos: Long = Long.MAX_VALUE,
) {
    companion object {
        const val DEFAULT_MAX_LINES = 8192
        const val DEFAULT_MAX_DELTA_CHARS = 32768
        const val TOO_LARGE_MESSAGE = "Gateway reply exceeded the size limit and was stopped."
        const val TOO_SLOW_MESSAGE = "Gateway reply took too long and was stopped."
    }
}

/**
 * Strict NDJSON reader for the gateway. Ordinary `delta` events keep their
 * original shape; `tool_call` events are only accepted in the exact structured
 * form the gateway emits. Text is never interpreted as a tool request.
 * Exceeding [limits] throws after emitting at most the allowed prefix, so
 * the caller can keep the partial reply and mark the turn INTERRUPTED.
 */
internal fun readStream(
    source: BufferedSource,
    limits: StreamLimits = StreamLimits(),
    onEvent: (GatewayEvent) -> Unit,
) {
    var toolCalls = 0
    var lines = 0
    var deltaChars = 0
    while (!source.exhausted()) {
        if (System.nanoTime() > limits.deadlineNanos) throw IOException(StreamLimits.TOO_SLOW_MESSAGE)
        val line = source.readUtf8LineStrict(1024L * 1024)
        if (line.isBlank()) continue
        if (++lines > limits.maxLines) throw IOException(StreamLimits.TOO_LARGE_MESSAGE)
        val event = try { JSONObject(line) } catch (_: Exception) {
            throw IOException("Invalid gateway event")
        }
        when (val type = event.opt("type") as? String ?: throw IOException("Invalid gateway event")) {
            "delta" -> {
                val text = event.opt("text") as? String ?: throw IOException("Invalid delta")
                val allowed = limits.maxDeltaChars - deltaChars
                if (text.length > allowed) {
                    if (allowed > 0) onEvent(GatewayEvent.Delta(text.take(allowed)))
                    throw IOException(StreamLimits.TOO_LARGE_MESSAGE)
                }
                deltaChars += text.length
                onEvent(GatewayEvent.Delta(text))
            }
            "tool_call" -> {
                val call = parseToolCall(event, ++toolCalls)
                onEvent(GatewayEvent.ToolCall(call))
            }
            "done" -> {
                onEvent(GatewayEvent.Done)
                return
            }
            "error" -> throw IOException((event.opt("message") as? String)?.take(1024) ?: "Gateway error")
            else -> throw IOException("Unknown gateway event: ${type.take(40)}")
        }
    }
    throw IOException("Gateway closed before completing the reply")
}

private fun parseToolCall(event: JSONObject, ordinal: Int): ToolCallRequest {
    val allowed = setOf("type", "id", "name", "arguments")
    if (event.keys().asSequence().toSet() != allowed) throw IOException("Invalid tool call event")
    if (ordinal > ToolPipeline.MAX_CALLS_PER_ROUND) {
        throw IOException("Too many tool calls in one response")
    }
    val id = event.opt("id") as? String ?: throw IOException("Invalid tool call id")
    if (!TOOL_CALL_ID_PATTERN.matches(id)) {
        throw IOException("Invalid tool call id")
    }
    val name = event.opt("name") as? String ?: throw IOException("Invalid tool name")
    if (!TOOL_NAME_PATTERN.matches(name)) {
        throw IOException("Invalid tool name")
    }
    val arguments = event.opt("arguments") as? JSONObject ?: throw IOException("Invalid tool arguments")
    if (arguments.toString().toByteArray(Charsets.UTF_8).size > ToolRegistry.MAX_ARGUMENTS_BYTES) {
        throw IOException("Tool arguments are too large")
    }
    return ToolCallRequest(id = id, name = name, arguments = arguments)
}
