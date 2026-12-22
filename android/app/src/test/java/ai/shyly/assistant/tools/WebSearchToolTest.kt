package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchToolTest {

    @Test
    fun toolNameAndSchemaAreRegistered() {
        val registry = ToolRegistry.production(fakeDeps())
        // Not advertised until a genuine search provider is configured.
        assertFalse(registry.isAvailable("web_search"))
        assertTrue(TOOL_NAME_PATTERN.matches("web_search"))
    }

    @Test
    fun doesNotRequireConfirmation() {
        val tool = WebSearchTool(FakeWebSearchClient())
        assertEquals(ConfirmationRequirement.NONE, tool.confirmation)
        assertTrue(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun validQueryReturnsStructuredResults() = runBlocking {
        val client = FakeWebSearchClient(Result.success(listOf(
            WebSearchClient.SearchResult("Title One", "Desc one", "https://example.com/1", "example.com", "2026-01-01"),
            WebSearchClient.SearchResult("Title Two", "Desc two", "https://example.org/2", "example.org", null),
        )))
        val tool = WebSearchTool(client)
        val result = tool.execute(ToolArguments(mapOf("query" to ToolValue.Text("latest AI research"))))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("Title One"))
        assertTrue(msg.contains("https://example.com/1"))
        assertTrue(msg.contains("sourced"))
        assertEquals(listOf("latest AI research"), client.queries)
    }

    @Test
    fun emptyQueryRejected() = runBlocking {
        val tool = WebSearchTool(FakeWebSearchClient())
        val result = tool.execute(ToolArguments(mapOf("query" to ToolValue.Text("   "))))
        assertTrue(result is ToolResult.Failure)
    }

    @Test
    fun excessiveQueryRejectedBySchema() {
        val registry = ToolRegistry.production(fakeDeps())
        val prepared = registry.prepare(ToolCallRequest("call_1", "web_search", org.json.JSONObject().put("query", "q".repeat(400))))
        assertTrue(prepared is ToolPreparation.Rejected)
    }

    @Test
    fun emptyResultsHandled() = runBlocking {
        val tool = WebSearchTool(FakeWebSearchClient(Result.success(emptyList())))
        val result = tool.execute(ToolArguments(mapOf("query" to ToolValue.Text("something obscure"))))
        assertTrue(result is ToolResult.Success)
        assertTrue((result as ToolResult.Success).message.contains("No web results"))
    }

    @Test
    fun invalidResultUrlsAreFiltered() = runBlocking {
        val client = FakeWebSearchClient(Result.success(listOf(
            WebSearchClient.SearchResult("Bad", "bad", "javascript:alert(1)", "bad", null),
            WebSearchClient.SearchResult("Good", "ok", "https://safe.example.com", "safe.example.com", null),
        )))
        val tool = WebSearchTool(client)
        val result = tool.execute(ToolArguments(mapOf("query" to ToolValue.Text("test"))))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("https://safe.example.com"))
        assertFalse(msg.contains("javascript:"))
    }

    @Test
    fun providerTimeoutMapped() = runBlocking {
        val tool = WebSearchTool(FakeWebSearchClient(Result.failure(RuntimeException("timeout"))))
        val result = tool.execute(ToolArguments(mapOf("query" to ToolValue.Text("test"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("timed out"))
    }

    @Test
    fun oversizedLimitLongIsClampedBeforeNarrowing() = runBlocking {
        val client = FakeWebSearchClient()
        val tool = WebSearchTool(client)
        // 2^32 would narrow to 0 and then clamp to 1 if converted first.
        val result = tool.execute(ToolArguments(mapOf(
            "query" to ToolValue.Text("test"),
            "limit" to ToolValue.Whole(4_294_967_296L),
        )))
        assertTrue(result is ToolResult.Success)
        assertEquals(listOf(5), client.limits)
    }

    @Test
    fun unconfiguredProviderReturnsHonestFailure() = runBlocking {
        val tool = WebSearchTool(UnavailableWebSearchClient())
        val result = tool.execute(ToolArguments(mapOf("query" to ToolValue.Text("test"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("not configured"))
    }
}
