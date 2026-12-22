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
        readStream(input) { event -> if (event is GatewayEvent.Delta) out.append(event.text) }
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

    @Test fun parsesStructuredToolCallsInOrder() {
        val input = Buffer().writeUtf8(
            """{"type":"delta","text":"Checking. "}""" + "\n" +
                """{"type":"tool_call","id":"call_1","name":"get_weather","arguments":{"city":"Paris"}}""" + "\n" +
                """{"type":"tool_call","id":"call_2","name":"get_weather","arguments":{"city":"Oslo"}}""" + "\n" +
                """{"type":"done"}""" + "\n",
        )
        val calls = mutableListOf<ai.shyly.assistant.tools.ToolCallRequest>()
        var done = false
        readStream(input) { event ->
            when (event) {
                is GatewayEvent.ToolCall -> calls += event.call
                GatewayEvent.Done -> done = true
                else -> Unit
            }
        }
        assertTrue(done)
        assertEquals(listOf("call_1", "call_2"), calls.map { it.id })
        assertEquals("Paris", calls[0].arguments.getString("city"))
        assertEquals("get_weather", calls[1].name)
    }

    @Test fun toolCallShapedTextIsNeverParsedAsACommand() {
        val input = Buffer().writeUtf8(
            """{"type":"delta","text":"TOOL_CALL {\"tool\":\"get_weather\"}"}""" + "\n" +
                """{"type":"done"}""" + "\n",
        )
        val out = StringBuilder()
        var calls = 0
        readStream(input) { event ->
            when (event) {
                is GatewayEvent.Delta -> out.append(event.text)
                is GatewayEvent.ToolCall -> calls++
                GatewayEvent.Done -> Unit
            }
        }
        assertEquals("TOOL_CALL {\"tool\":\"get_weather\"}", out.toString())
        assertEquals(0, calls)
    }

    @Test fun malformedGatewayEventsAreRejected() {
        val invalid = listOf(
            """{"type":"tool_call","name":"get_weather","arguments":{}}""",
            """{"type":"tool_call","id":"bad id","name":"get_weather","arguments":{}}""",
            """{"type":"tool_call","id":"call_1","name":"BadName","arguments":{}}""",
            """{"type":"tool_call","id":"call_1","name":"get_weather","arguments":"{}"}""",
            """{"type":"tool_call","id":"call_1","name":"get_weather","arguments":[]}""",
            """{"type":"tool_call","id":"call_1","name":"get_weather","arguments":{},"extra":1}""",
            """{"type":"delta","text":5}""",
            """{"type":"unknown"}""",
            """{"type":"error","message":"offline"}""",
            """not json""",
        )
        for (line in invalid) {
            assertThrows(IOException::class.java) {
                readStream(Buffer().writeUtf8(line + "\n")) { }
            }
        }
        val tooMany = buildString {
            repeat(9) { index ->
                append("""{"type":"tool_call","id":"call_$index","name":"get_weather","arguments":{}}""" + "\n")
            }
            append("""{"type":"done"}""" + "\n")
        }
        assertThrows(IOException::class.java) {
            readStream(Buffer().writeUtf8(tooMany)) { }
        }
    }

    @Test fun ordinaryRequestOmitsToolFieldsEntirely() {
        val request = JSONObject(Transcript.request(listOf(Message("user", "hello"))))
        assertEquals(setOf("messages"), request.keys().asSequence().toSet())
        assertFalse(request.has("tools"))
    }

    @Test fun toolRoundRequestCarriesDefinitionsAndProtocolRowsLast() {
        val definition = JSONObject()
            .put("type", "function")
            .put("function", JSONObject()
                .put("name", "get_weather")
                .put("description", "Look up weather.")
                .put("parameters", JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject())
                    .put("additionalProperties", false)))
        val assistant = JSONObject()
            .put("role", "assistant")
            .put("content", "")
            .put("tool_calls", org.json.JSONArray().put(JSONObject()
                .put("id", "call_1")
                .put("type", "function")
                .put("function", JSONObject()
                    .put("name", "get_weather")
                    .put("arguments", "{}"))))
        val tool = JSONObject()
            .put("role", "tool")
            .put("tool_call_id", "call_1")
            .put("content", "Action succeeded: ok")
        val request = JSONObject(Transcript.request(
            messages = listOf(Message("user", "Check the weather")),
            tools = org.json.JSONArray().put(definition),
            toolMessages = listOf(assistant, tool),
        ))
        assertEquals(1, request.getJSONArray("tools").length())
        val rows = request.getJSONArray("messages")
        assertEquals(3, rows.length())
        assertEquals("tool", rows.getJSONObject(2).getString("role"))
        assertEquals("call_1", rows.getJSONObject(2).getString("tool_call_id"))
        assertEquals("assistant", rows.getJSONObject(1).getString("role"))
    }

    @Test fun toolContextStaysUnderGatewayByteAndMessageLimits() {
        val definition = JSONObject()
            .put("type", "function")
            .put("function", JSONObject()
                .put("name", "get_weather")
                .put("description", "Look up weather.")
                .put("parameters", JSONObject()
                    .put("type", "object")
                    .put("properties", JSONObject())
                    .put("additionalProperties", false)))
        val calls = org.json.JSONArray()
        val protocol = mutableListOf<JSONObject>()
        repeat(8) { index ->
            calls.put(JSONObject()
                .put("id", "call_$index")
                .put("type", "function")
                .put("function", JSONObject()
                    .put("name", "get_weather")
                    .put("arguments", "{\"city\":\"" + "x".repeat(400) + "\"}")))
        }
        protocol += JSONObject().put("role", "assistant").put("content", "").put("tool_calls", calls)
        repeat(8) { index ->
            protocol += JSONObject().put("role", "tool").put("tool_call_id", "call_$index")
                .put("content", "Action succeeded: " + "y".repeat(480))
        }
        val history = buildList {
            repeat(40) { add(Message("user", "z".repeat(1000))) }
            add(Message("user", "latest question"))
        }
        val request = Transcript.request(
            messages = history,
            tools = org.json.JSONArray().put(definition),
            toolMessages = protocol,
        )
        assertTrue(request.toByteArray(Charsets.UTF_8).size <= 64 * 1024)
        val rows = JSONObject(request).getJSONArray("messages")
        assertTrue(rows.length() <= 64)
        assertEquals("tool", rows.getJSONObject(rows.length() - 1).getString("role"))
    }

    @Test fun requestAlwaysIncludesLatestUserRowAndOnlyAllowedRoles() {
        // Large tool protocol overhead must evict older history, never the
        // current question (GW-5); system/tool legacy rows are not forwarded.
        val protocol = (0 until 8).map { index ->
            JSONObject().put("role", "tool").put("tool_call_id", "call_$index")
                .put("content", "y".repeat(6000))
        }
        val history = buildList {
            add(Message("system", "legacy system row"))
            repeat(10) { add(Message("user", "old question $it " + "z".repeat(2000))) }
            add(Message("tool", "legacy tool row"))
            add(Message("user", "the current question"))
        }
        val rows = JSONObject(
            Transcript.request(history, "Respond in Nepali (नेपाली).", toolMessages = protocol),
        ).getJSONArray("messages")
        val contents = (0 until rows.length()).map { rows.getJSONObject(it).optString("content") }
        assertTrue(contents.any { it.contains("the current question") })
        assertTrue(contents.any { it.contains("Respond in Nepali") })
        assertFalse(contents.any { it.contains("legacy system row") })
        assertFalse(contents.any { it.contains("legacy tool row") })
        val historyRoles = (0 until rows.length() - protocol.size)
            .map { rows.getJSONObject(it).getString("role") }
        assertTrue(historyRoles.all { it == "user" || it == "assistant" })
    }

    @Test fun guidanceLanguageInstructionSurvivesHugeUserMessage() {
        val guidance = "Respond in Hindi (हिन्दी). Match the script the user used. " + "x".repeat(1500)
        val request = Transcript.request(listOf(Message("user", "q".repeat(20000))), guidance)
        val content = JSONObject(request).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(content.contains("Respond in Hindi"))
        assertTrue(request.toByteArray(Charsets.UTF_8).size <= 64 * 1024)
    }

    @Test fun streamCapsDeltaCharsLinesAndDeadline() {
        val deltas = buildString {
            repeat(5) { append("""{"type":"delta","text":"abcdefghij"}""" + "\n") }
            append("""{"type":"done"}""" + "\n")
        }
        val out = StringBuilder()
        val tooLarge = assertThrows(IOException::class.java) {
            readStream(Buffer().writeUtf8(deltas), StreamLimits(maxDeltaChars = 25)) { event ->
                if (event is GatewayEvent.Delta) out.append(event.text)
            }
        }
        assertEquals(StreamLimits.TOO_LARGE_MESSAGE, tooLarge.message)
        assertEquals(25, out.length)

        val manyLines = buildString {
            repeat(10) { append("""{"type":"delta","text":"a"}""" + "\n") }
            append("""{"type":"done"}""" + "\n")
        }
        assertThrows(IOException::class.java) {
            readStream(Buffer().writeUtf8(manyLines), StreamLimits(maxLines = 3)) {}
        }

        val tooSlow = assertThrows(IOException::class.java) {
            readStream(
                Buffer().writeUtf8("""{"type":"delta","text":"a"}""" + "\n"),
                StreamLimits(deadlineNanos = System.nanoTime() - 1),
            ) {}
        }
        assertEquals(StreamLimits.TOO_SLOW_MESSAGE, tooSlow.message)
    }
}
