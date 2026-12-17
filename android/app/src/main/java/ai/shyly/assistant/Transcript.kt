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
    private fun row(m: Message) = JSONObject().put("role", m.role).put("content", m.content)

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

    private fun boundedRow(message: Message, content: String, charLimit: Int = MESSAGE_CHAR_LIMIT): JSONObject {
        val candidate = boundedContent(content, charLimit)
        fun rowBytes(length: Int): Int {
            var safeLength = length.coerceIn(0, candidate.length)
            if (safeLength > 0 && safeLength < candidate.length && Character.isHighSurrogate(candidate[safeLength - 1]) && Character.isLowSurrogate(candidate[safeLength])) safeLength--
            return row(message.copy(content = candidate.substring(0, safeLength))).toString().toByteArray(Charsets.UTF_8).size
        }
        var low = 0
        var high = candidate.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (rowBytes(mid) <= BODY_BUDGET - 16) low = mid else high = mid - 1
        }
        var safeLength = low
        if (safeLength > 0 && safeLength < candidate.length && Character.isHighSurrogate(candidate[safeLength - 1]) && Character.isLowSurrogate(candidate[safeLength])) safeLength--
        return row(message.copy(content = candidate.substring(0, safeLength)))
    }

    private const val BODY_BUDGET = 64 * 1024 - 64
    private const val MESSAGE_LIMIT = 64
    private const val MESSAGE_CHAR_LIMIT = 16384

    /** Sends the most recent bounded history and, when it fits, the opening user turn for topic continuity. */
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

        val latestUserIndex = messages.indexOfLast { it.role == "user" }
        val recent = ArrayDeque<JSONObject>()
        val selectedIndices = mutableSetOf<Int>()
        for (index in messages.indices.reversed()) {
            if (recent.size == rowLimit) break
            val message = messages[index]
            if (message.content.isBlank()) continue
            var content = message.content
            if (index == latestUserIndex && personalizationGuidance.isNotBlank()) {
                val guidance = personalizationGuidance.trim().take(700)
                content = boundedContent(content, (MESSAGE_CHAR_LIMIT - guidance.length - 2).coerceAtLeast(0)) + "\n\n" + guidance
            }
            val entry = boundedRow(message, content)
            val size = entry.toString().toByteArray(Charsets.UTF_8).size + 1
            if (bytes + size > BODY_BUDGET) continue
            recent.addFirst(entry)
            selectedIndices.add(index)
            bytes += size
        }
        val openingUserIndex = messages.indexOfFirst { it.role == "user" }
        if (openingUserIndex >= 0 && openingUserIndex !in selectedIndices) {
            val opening = messages[openingUserIndex]
            val entry = boundedRow(opening, opening.content)
            val size = entry.toString().toByteArray(Charsets.UTF_8).size + 1
            val evicted = if (recent.size == rowLimit) recent.removeFirst() else null
            if (evicted != null) bytes -= evicted.toString().toByteArray(Charsets.UTF_8).size + 1
            if (bytes + size <= BODY_BUDGET) recent.addFirst(entry)
            else if (evicted != null) {
                recent.addFirst(evicted)
                bytes += evicted.toString().toByteArray(Charsets.UTF_8).size + 1
            }
        }
        val rows = JSONArray()
        recent.forEach { rows.put(it) }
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
 * Strict NDJSON reader for the gateway. Ordinary `delta` events keep their
 * original shape; `tool_call` events are only accepted in the exact structured
 * form the gateway emits. Text is never interpreted as a tool request.
 */
internal fun readStream(source: BufferedSource, onEvent: (GatewayEvent) -> Unit) {
    var toolCalls = 0
    while (!source.exhausted()) {
        val line = source.readUtf8LineStrict(1024L * 1024)
        if (line.isBlank()) continue
        val event = try { JSONObject(line) } catch (_: Exception) {
            throw IOException("Invalid gateway event")
        }
        when (val type = event.opt("type") as? String ?: throw IOException("Invalid gateway event")) {
            "delta" -> {
                val text = event.opt("text") as? String ?: throw IOException("Invalid delta")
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
