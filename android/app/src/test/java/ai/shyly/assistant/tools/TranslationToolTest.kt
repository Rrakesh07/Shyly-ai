package ai.shyly.assistant.tools

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TranslationToolTest {

    @Test
    fun toolNameAndSchemaAreRegistered() {
        val registry = ToolRegistry.production(fakeDeps())
        assertTrue(registry.isAvailable("translate_text"))
        assertTrue(TOOL_NAME_PATTERN.matches("translate_text"))
    }

    @Test
    fun doesNotRequireConfirmation() {
        val tool = TranslationTool(FakeTranslationClient())
        assertEquals(ConfirmationRequirement.NONE, tool.confirmation)
        assertTrue(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun translatesWithExplicitLanguages() = runBlocking {
        val client = FakeTranslationClient(Result.success(
            TranslationClient.TranslationResult(
                translatedText = "नमस्ते",
                detectedSourceLanguage = "en",
                sourceLanguage = "en",
                targetLanguage = "ne",
            )
        ))
        val tool = TranslationTool(client)
        val result = tool.execute(ToolArguments(mapOf(
            "text" to ToolValue.Text("Hello"),
            "targetLanguage" to ToolValue.Text("ne"),
            "sourceLanguage" to ToolValue.Text("en"),
        )))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("नमस्ते"))
        assertTrue(msg.contains("English"))
        assertTrue(msg.contains("Nepali"))
        assertEquals(1, client.calls.size)
        assertEquals("en", client.calls[0].source)
        assertEquals("ne", client.calls[0].target)
    }

    @Test
    fun autoDetectionSupported() = runBlocking {
        val client = FakeTranslationClient(Result.success(
            TranslationClient.TranslationResult(
                translatedText = "Hello",
                detectedSourceLanguage = "hi",
                sourceLanguage = "hi",
                targetLanguage = "en",
            )
        ))
        val tool = TranslationTool(client)
        val result = tool.execute(ToolArguments(mapOf(
            "text" to ToolValue.Text("नमस्ते"),
            "targetLanguage" to ToolValue.Text("en"),
        )))
        assertTrue(result is ToolResult.Success)
        assertTrue((result as ToolResult.Success).message.contains("Hello"))
        assertEquals("auto", client.calls.single().source)
    }

    @Test
    fun emptyTextRejected() = runBlocking {
        val tool = TranslationTool(FakeTranslationClient())
        val result = tool.execute(ToolArguments(mapOf("text" to ToolValue.Text("  "), "targetLanguage" to ToolValue.Text("en"))))
        assertTrue(result is ToolResult.Failure)
    }

    @Test
    fun unsupportedLanguageRejected() = runBlocking {
        val tool = TranslationTool(FakeTranslationClient())
        val result = tool.execute(ToolArguments(mapOf("text" to ToolValue.Text("Hello"), "targetLanguage" to ToolValue.Text("fr"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("Unsupported"))
    }

    @Test
    fun excessiveInputRejectedBySchema() {
        val registry = ToolRegistry.production(fakeDeps())
        val long = "a".repeat(3000)
        val prepared = registry.prepare(ToolCallRequest("call_1", "translate_text", org.json.JSONObject().put("text", long).put("targetLanguage", "en")))
        assertTrue(prepared is ToolPreparation.Rejected)
    }

    @Test
    fun providerFailureMapped() = runBlocking {
        val tool = TranslationTool(FakeTranslationClient(Result.failure(RuntimeException("timeout"))))
        val result = tool.execute(ToolArguments(mapOf("text" to ToolValue.Text("Hello"), "targetLanguage" to ToolValue.Text("hi"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("timed out"))
    }

    @Test
    fun gatewayClientRequiresToken() {
        val client = GatewayTranslationClient(
            endpoint = "http://127.0.0.1:1/v1/chat",
            tokenProvider = { "" },
            client = OkHttpClient(),
        )
        val result = client.translate("Hello", "en", "ne")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("Sign-in"))
    }

    @Test
    fun gatewayClientRequiresEndpoint() {
        val client = GatewayTranslationClient(
            endpoint = "",
            tokenProvider = { "token" },
            client = OkHttpClient(),
        )
        val result = client.translate("Hello", "en", "ne")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("not available", ignoreCase = true))
    }

    @Test
    fun gatewayClientParsesNdjsonGatewayResponse() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat") { ex ->
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            // Request should go to configured endpoint with auth header; body should contain the text.
            assertTrue(ex.requestHeaders.getFirst("Authorization") == "Bearer test-token")
            assertTrue(body.contains("Hello"))
            assertFalse(body.contains("test-token")) // token must not be in body
            val response = "{\"type\":\"delta\",\"text\":\"{\\\"translatedText\\\":\\\"नमस्ते\\\",\\\"detectedSourceLanguage\\\":\\\"en\\\"}\"}\n{\"type\":\"done\"}\n"
            val bytes = response.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/x-ndjson")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.executor = Executors.newSingleThreadExecutor()
        server.start()
        try {
            val client = GatewayTranslationClient(
                endpoint = "http://127.0.0.1:${server.address.port}/v1/chat",
                tokenProvider = { "test-token" },
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
            )
            val result = client.translate("Hello", "en", "ne").getOrThrow()
            assertEquals("नमस्ते", result.translatedText)
            assertEquals("en", result.detectedSourceLanguage)
            assertEquals("ne", result.targetLanguage)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun gatewayClientMapsHttpFailureWithoutLeakingBody() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat") { ex ->
            val bytes = "secret-body".toByteArray()
            ex.sendResponseHeaders(500, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.executor = Executors.newSingleThreadExecutor()
        server.start()
        try {
            val client = GatewayTranslationClient(
                endpoint = "http://127.0.0.1:${server.address.port}/v1/chat",
                tokenProvider = { "test-token" },
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
            )
            val err = client.translate("Hello", "en", "ne").exceptionOrNull()
            assertTrue(err is IllegalStateException)
            assertFalse(err!!.message!!.contains("secret-body"))
            assertTrue(err.message!!.contains("temporarily unavailable", ignoreCase = true))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun gatewayClientParsesPlainTextFallback() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat") { ex ->
            val response = "{\"type\":\"delta\",\"text\":\"Bonjour\"}\n{\"type\":\"done\"}\n"
            val bytes = response.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.executor = Executors.newSingleThreadExecutor()
        server.start()
        try {
            val client = GatewayTranslationClient(
                endpoint = "http://127.0.0.1:${server.address.port}/v1/chat",
                tokenProvider = { "test-token" },
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
            )
            val result = client.translate("Hello", "en", "ne").getOrThrow()
            assertEquals("Bonjour", result.translatedText)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun collectNdjsonTextUsesSharedParser() {
        val ndjson = "{\"type\":\"delta\",\"text\":\"Hello\"}\n{\"type\":\"delta\",\"text\":\" world\"}\n{\"type\":\"done\"}\n"
        val source = Buffer().writeUtf8(ndjson)
        val text = GatewayTranslationClient.collectNdjsonText(source)
        assertEquals("Hello world", text)
    }

    @Test
    fun collectNdjsonTextRejectsToolCallEvents() {
        val ndjson = "{\"type\":\"tool_call\",\"id\":\"call_1\",\"name\":\"x\",\"arguments\":{}}\n{\"type\":\"done\"}\n"
        val source = Buffer().writeUtf8(ndjson)
        try {
            GatewayTranslationClient.collectNdjsonText(source)
            throw AssertionError("Expected failure")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("Unexpected") || e.message!!.contains("tool", ignoreCase = true))
        }
    }
}
