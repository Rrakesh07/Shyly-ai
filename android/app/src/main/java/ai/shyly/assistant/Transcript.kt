package ai.shyly.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import okio.BufferedSource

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
    fun request(messages: List<Message>, personalizationGuidance: String = ""): String {
        val latestUserIndex = messages.indexOfLast { it.role == "user" }
        val recent = ArrayDeque<JSONObject>()
        val selectedIndices = mutableSetOf<Int>()
        var bytes = 15 // `{"messages":[]}`.
        for (index in messages.indices.reversed()) {
            if (recent.size == MESSAGE_LIMIT) break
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
            val evicted = if (recent.size == MESSAGE_LIMIT) recent.removeFirst() else null
            if (evicted != null) bytes -= evicted.toString().toByteArray(Charsets.UTF_8).size + 1
            if (bytes + size <= BODY_BUDGET) recent.addFirst(entry)
            else if (evicted != null) {
                recent.addFirst(evicted)
                bytes += evicted.toString().toByteArray(Charsets.UTF_8).size + 1
            }
        }
        val rows = JSONArray()
        recent.forEach { rows.put(it) }
        return JSONObject().put("messages", rows).toString()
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

internal fun readStream(source: BufferedSource, delta: (String) -> Unit) {
    while (!source.exhausted()) {
        val line = source.readUtf8LineStrict(1024L * 1024)
        if (line.isBlank()) continue
        val event = JSONObject(line)
        when (event.getString("type")) {
            "delta" -> delta(event.get("text") as? String ?: throw IOException("Invalid delta"))
            "done" -> return
            "error" -> throw IOException(event.getString("message"))
            else -> throw IOException("Unknown gateway event")
        }
    }
    throw IOException("Gateway closed before completing the reply")
}
