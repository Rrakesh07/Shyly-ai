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

    fun request(messages: List<Message>): String {
        val recent = ArrayDeque<JSONObject>()
        var bytes = 15 // Envelope and room for its final delimiter.
        for (message in messages.asReversed()) {
            if (message.content.isBlank()) continue
            val entry = row(message.copy(content = message.content.take(16384)))
            val size = entry.toString().toByteArray(Charsets.UTF_8).size + 1
            if (recent.size == 64 || bytes + size > 64 * 1024) break
            recent.addFirst(entry)
            bytes += size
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
