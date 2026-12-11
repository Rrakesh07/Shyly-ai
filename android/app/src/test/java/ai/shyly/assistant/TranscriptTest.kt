package ai.shyly.assistant

import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class TranscriptTest {
    @Test fun roundTripRecoversPartialWithoutLeakingStatusIntoRequest() {
        val original = listOf(Message("user", "hello\nworld"), Message("assistant", "part", Status.STREAMING))
        val recovered = Transcript.restore(Transcript.save(original))
        assertEquals(original.first(), recovered.first())
        assertEquals(original.last().copy(status = Status.INTERRUPTED), recovered.last())
        val rows = JSONObject(Transcript.request(recovered + Message("assistant", "", Status.INTERRUPTED))).getJSONArray("messages")
        assertEquals(2, rows.length())
        for (i in original.indices) {
            val row = rows.getJSONObject(i)
            assertEquals(setOf("role", "content"), row.keys().asSequence().toSet())
            assertEquals(original[i].role, row.getString("role"))
            assertEquals(original[i].content, row.getString("content"))
        }
    }
    @Test fun deltasInOrderUntilDone() {
        val input = Buffer().writeUtf8("""{"type":"delta","text":"hi"}
            |{"type":"delta","text":" 雪"}
            |{"type":"done"}
            |invalid after done
            |""".trimMargin())
        val out = StringBuilder()
        readStream(input) { out.append(it) }
        assertEquals("hi 雪", out.toString())
    }
    @Test fun errorAndPrematureEofAreNotDone() {
        val error = assertThrows(IOException::class.java) {
            readStream(Buffer().writeUtf8("""{"type":"error","message":"offline"}""" + "\n")) {}
        }
        assertEquals("offline", error.message)
        assertThrows(IOException::class.java) { readStream(Buffer()) {} }
    }

    @Test fun boundedContextKeepsOpeningTopicAndRecentTurnsAndAppliesOnlyOptedInGuidance() {
        val history = buildList {
            add(Message("user", "Help me learn Kotlin coroutines"))
            add(Message("assistant", "A coroutine is a lightweight task."))
            repeat(35) { index ->
                add(Message("user", "Follow-up question $index"))
                add(Message("assistant", "Answer $index"))
            }
            add(Message("user", "How does cancellation work?"))
        }
        val rows = JSONObject(Transcript.request(history, "Prefer concise answers")).getJSONArray("messages")
        assertTrue(rows.length() <= 64)
        assertEquals("user", rows.getJSONObject(rows.length() - 1).getString("role"))
        assertTrue((0 until rows.length()).any { rows.getJSONObject(it).optString("content").contains("learn Kotlin coroutines") })
        assertTrue(rows.getJSONObject(rows.length() - 1).getString("content").contains("Prefer concise answers"))
        for (i in 0 until rows.length()) assertEquals(setOf("role", "content"), rows.getJSONObject(i).keys().asSequence().toSet())
        val withoutGuidance = JSONObject(Transcript.request(listOf(Message("user", "Hello"))))
            .getJSONArray("messages").getJSONObject(0).getString("content")
        assertEquals("Hello", withoutGuidance)
    }

    @Test fun requestRemainsUnderGatewayLimitForUnicodeAndEscapedText() {
        val giant = "雪\n\"".repeat(20000)
        val request = Transcript.request(listOf(Message("user", giant)))
        assertTrue(request.toByteArray(Charsets.UTF_8).size <= 64 * 1024)
        val rows = JSONObject(request).getJSONArray("messages")
        assertEquals(1, rows.length())
        assertEquals("user", rows.getJSONObject(0).getString("role"))
    }
}
