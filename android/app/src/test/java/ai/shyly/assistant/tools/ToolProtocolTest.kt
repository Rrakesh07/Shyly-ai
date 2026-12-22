package ai.shyly.assistant.tools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolProtocolTest {
    private val call = ToolCallRequest(
        id = "call_abc123",
        name = "get_weather",
        arguments = JSONObject().put("city", "Paris"),
    )

    @Test
    fun assistantToolMessageMatchesTheGatewayContract() {
        val message = ToolProtocol.assistantMessage("Checking.", listOf(call))
        assertEquals(setOf("role", "content", "tool_calls"), message.keys().asSequence().toSet())
        assertEquals("assistant", message.getString("role"))
        assertEquals("Checking.", message.getString("content"))
        val toolCall = message.getJSONArray("tool_calls").getJSONObject(0)
        assertEquals("call_abc123", toolCall.getString("id"))
        assertEquals("function", toolCall.getString("type"))
        val function = toolCall.getJSONObject("function")
        assertEquals("get_weather", function.getString("name"))
        assertEquals(JSONObject("""{"city":"Paris"}""").toString(), function.getString("arguments"))
    }

    @Test
    fun toolResultMessageMatchesTheGatewayContract() {
        val message = ToolProtocol.toolMessage("call_abc123", "Action succeeded: 18 C")
        assertEquals(setOf("role", "tool_call_id", "content"), message.keys().asSequence().toSet())
        assertEquals("tool", message.getString("role"))
        assertEquals("call_abc123", message.getString("tool_call_id"))
        assertEquals("Action succeeded: 18 C", message.getString("content"))
    }

    @Test
    fun emptyResultsAndInvalidIdsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ToolProtocol.toolMessage("call_1", "   ") }
        assertThrows(IllegalArgumentException::class.java) { ToolProtocol.toolMessage("bad id", "ok") }
        assertThrows(IllegalArgumentException::class.java) {
            ToolProtocol.assistantMessage("", listOf(call, call))
        }
    }

    @Test
    fun resultTextStatesSuccessAndFailureHonestly() {
        val success = ToolOutcome(call, success = true, message = "18 C", executed = true, kind = ToolOutcomeKind.COMPLETED)
        val failure = ToolOutcome(call, success = false, message = "Permission needed.", executed = false, kind = ToolOutcomeKind.NOT_STARTED)
        assertEquals("Action succeeded: 18 C", ToolProtocol.resultText(success))
        assertEquals("Action failed: Permission needed.", ToolProtocol.resultText(failure))
    }
}
