package ai.shyly.assistant.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShylyAgentTest {
    @Test fun toolDefinitionsMatchSixteenTools() {
        val definitions = ShylyAgentTools.definitions()
        assertEquals(16, definitions.length())
        val names = (0 until definitions.length()).map {
            definitions.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
        assertEquals(ShylyAgentTools.names(), names)
        // Gateway-validated shape: additionalProperties false, required list.
        val tap = (0 until definitions.length())
            .map { definitions.getJSONObject(it).getJSONObject("function") }
            .first { it.getString("name") == "tap" }
        val params = tap.getJSONObject("parameters")
        assertEquals(false, params.getBoolean("additionalProperties"))
        assertEquals("index", params.getJSONArray("required").getString(0))
    }

    @Test fun riskyLabelsAskFirstInThreeLanguages() {
        assertTrue(ShylyAgentTools.isRisky("Send"))
        assertTrue(ShylyAgentTools.isRisky("Pay now"))
        assertTrue(ShylyAgentTools.isRisky("पठाउ"))
        assertTrue(ShylyAgentTools.isRisky("भुगतान करें"))
        assertTrue(ShylyAgentTools.isRisky(""))
        assertFalse(ShylyAgentTools.isRisky("Search"))
        assertFalse(ShylyAgentTools.isRisky("Lofi song video"))
    }

    @Test fun agentTaskRoutingIsExplicitOrMultiStep() {
        assertTrue(ShylyAgentTools.looksLikeAgentTask("agent open YouTube and search lofi"))
        assertTrue(ShylyAgentTools.looksLikeAgentTask("Open Chrome and search weather in Kathmandu"))
        assertTrue(ShylyAgentTools.looksLikeAgentTask("search lofi in youtube"))
        assertFalse(ShylyAgentTools.looksLikeAgentTask("hello how are you"))
        assertFalse(ShylyAgentTools.looksLikeAgentTask("what is youtube"))
        assertEquals(
            "open YouTube and search lofi",
            ShylyAgentTools.stripPrefix("agent: open YouTube and search lofi"),
        )
    }

    @Test fun openAiToolCallMessageParses() {
        val message = JSONObject(
            """
            {"content":null,"tool_calls":[{"id":"c1","type":"function",
             "function":{"name":"tap","arguments":"{\"index\":3}"}}]}
            """.trimIndent(),
        )
        val reply = OpenRouterBrain.parseOpenAiMessage(message)
        assertEquals("", reply.content)
        assertEquals(1, reply.calls.size)
        assertEquals("tap", reply.calls[0].name)
        assertEquals(3, reply.calls[0].arguments.getInt("index"))
    }

    @Test fun systemPromptKeepsSafetyRules() {
        val prompt = ShylyAgentTools.systemPrompt(AgentLang.NE)
        assertTrue(prompt.contains("read_screen"))
        assertTrue(prompt.contains("untrusted"))
        assertTrue(prompt.contains("Nepali"))
        assertEquals(50, ShylyAgentTools.MAX_STEPS)
        assertTrue(prompt.contains("banking"))
    }

    @Test fun aggressiveToolsPresent() {
        val names = ShylyAgentTools.names()
        assertTrue(names.containsAll(setOf("long_press", "swipe", "wait", "tap", "read_screen")))
        assertEquals(16, ShylyAgentTools.definitions().length())
    }
}
