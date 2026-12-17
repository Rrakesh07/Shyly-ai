package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun websiteCall(
    url: String = "https://example.com",
    id: String = "call_1",
): ToolCallRequest = ToolCallRequest(
    id = id,
    name = "open_website",
    arguments = JSONObject().put("url", url),
)

class OpenWebsiteTest {

    @Test
    fun toolNameMatchesPatternAndRegistersInProductionRegistry() {
        val registry = ToolRegistry.production(
            fakeDeps(
                launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x")),
                urlOpener = FakeUrlOpener(),
            )
        )
        assertTrue(registry.isAvailable("open_website"))
        assertTrue(TOOL_NAME_PATTERN.matches("open_website"))
        val defs = (0 until registry.definitions().length()).map {
            registry.definitions().getJSONObject(it).getJSONObject("function").getString("name")
        }
        assertTrue(defs.contains("open_website"))
    }

    @Test
    fun openWebsiteRequiresExplicitConfirmation() {
        val tool = OpenWebsiteTool(FakeUrlOpener())
        assertEquals(ConfirmationRequirement.REQUIRED, tool.confirmation)
        assertEquals(ToolRiskLevel.LOW_RISK, tool.riskLevel)
        assertTrue(ToolSafetyPolicy.evaluate(tool) is SafetyDecision.RequiresConfirmation)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun urlValidationAcceptsHttpAndHttps() {
        assertEquals("https://example.com", OpenWebsiteTool.normalizeAndValidateUrl("https://example.com"))
        assertEquals("http://example.com/path?q=1", OpenWebsiteTool.normalizeAndValidateUrl("http://example.com/path?q=1"))
        assertEquals("https://sub.example.com:8443/a", OpenWebsiteTool.normalizeAndValidateUrl("https://sub.example.com:8443/a"))
    }

    @Test
    fun urlValidationRejectsUnsupportedSchemes() {
        val bad = listOf(
            "file:///etc/passwd",
            "content://provider/path",
            "javascript:alert(1)",
            "intent://scan/#Intent;end",
            "data:text/html,hello",
            "ftp://example.com",
            "mailto:test@example.com",
            "tel:+123456789",
        )
        for (url in bad) {
            assertNull("Should reject: $url", OpenWebsiteTool.normalizeAndValidateUrl(url))
        }
    }

    @Test
    fun urlValidationRejectsMissingHostOrMalformedUrls() {
        val bad = listOf(
            "",
            "   ",
            "https://",
            "http:///path",
            "https://user@example.com",
            "not a url",
            "https://exa mple.com",
            "https://example..com",
            "http://example.com\\path",
        )
        for (url in bad) {
            assertNull("Should reject: $url", OpenWebsiteTool.normalizeAndValidateUrl(url))
        }
    }

    @Test
    fun invalidUrlDoesNotCallOpener() = runBlocking {
        val opener = FakeUrlOpener()
        val tool = OpenWebsiteTool(opener)
        val result = tool.execute(ToolArguments(mapOf("url" to ToolValue.Text("file:///etc/passwd"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue(opener.canOpenChecks.isEmpty())
        assertTrue(opener.openedUrls.isEmpty())
    }

    @Test
    fun unresolvedIntentReturnsFailureWithoutOpening() = runBlocking {
        val opener = FakeUrlOpener(canOpen = false, result = UrlOpener.OpenResult.NotFound("https://example.com"))
        val tool = OpenWebsiteTool(opener)
        val result = tool.execute(ToolArguments(mapOf("url" to ToolValue.Text("https://example.com"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("No application can open"))
        assertTrue(opener.openedUrls.isEmpty())
    }

    @Test
    fun approvedLaunchReturnsSuccessOnlyWhenAccepted() = runBlocking {
        val opener = FakeUrlOpener(canOpen = true, result = UrlOpener.OpenResult.Accepted("https://example.com"))
        val tool = OpenWebsiteTool(opener)
        val result = tool.execute(ToolArguments(mapOf("url" to ToolValue.Text("https://example.com"))))
        assertTrue(result is ToolResult.Success)
        assertTrue((result as ToolResult.Success).message.contains("Website open request accepted"))
        assertEquals(listOf("https://example.com"), opener.openedUrls)
    }

    @Test
    fun launchFailureIsReported() = runBlocking {
        val opener = FakeUrlOpener(canOpen = true, result = UrlOpener.OpenResult.Failed("https://example.com", "The website could not be opened."))
        val tool = OpenWebsiteTool(opener)
        val result = tool.execute(ToolArguments(mapOf("url" to ToolValue.Text("https://example.com"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("could not be opened"))
    }

    @Test
    fun pipelineApprovalAllowsExecutionAndRecordsJournal() = runBlocking {
        val opener = FakeUrlOpener(canOpen = true, result = UrlOpener.OpenResult.Accepted("https://example.com"))
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x")), urlOpener = opener))
        val journal = RecordingJournal()
        var confirmCalls = 0
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { confirmCalls++; true },
            recorder = journal,
        )

        val result = pipeline.execute(listOf(websiteCall("https://example.com")))

        assertEquals(1, confirmCalls)
        val outcome = result.outcomes.single()
        assertTrue(outcome.success)
        assertEquals(ToolOutcomeKind.COMPLETED, outcome.kind)
        assertEquals(listOf("https://example.com"), opener.openedUrls)
        assertEquals(listOf("STARTED:open_website", "OUTCOME:COMPLETED"), journal.events)
    }

    @Test
    fun pipelineDenialPreventsExecutionAndJournalStart() = runBlocking {
        val opener = FakeUrlOpener(canOpen = true, result = UrlOpener.OpenResult.Accepted("https://example.com"))
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x")), urlOpener = opener))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { false },
            recorder = journal,
        )

        val result = pipeline.execute(listOf(websiteCall("https://example.com")))

        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(opener.openedUrls.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun pipelineTimeoutPreventsExecutionAndJournalStart() = runBlocking {
        val opener = FakeUrlOpener(canOpen = true, result = UrlOpener.OpenResult.Accepted("https://example.com"))
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x")), urlOpener = opener))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { kotlinx.coroutines.delay(5_000); true },
            confirmationTimeoutMs = 50,
            recorder = journal,
        )

        val result = pipeline.execute(listOf(websiteCall("https://example.com")))

        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(opener.openedUrls.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun invalidSchemeIsRejectedByToolBeforeOpen() = runBlocking {
        val opener = FakeUrlOpener()
        val tool = OpenWebsiteTool(opener)
        val result = tool.execute(ToolArguments(mapOf("url" to ToolValue.Text("javascript:alert(1)"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue(opener.canOpenChecks.isEmpty())
        assertTrue(opener.openedUrls.isEmpty())
    }
}
