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
}
