package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun dialCall(number: String = "+9779812345678", id: String = "call_1"): ToolCallRequest =
    ToolCallRequest(id = id, name = "open_dialer", arguments = JSONObject().put("phoneNumber", number))

class DialerToolTest {

    @Test
    fun toolNameAndSchemaAreRegistered() {
        val registry = ToolRegistry.production(fakeDeps())
        assertTrue(registry.isAvailable("open_dialer"))
        assertTrue(TOOL_NAME_PATTERN.matches("open_dialer"))
    }

    @Test
    fun requiresExplicitConfirmation() {
        val tool = DialerTool(FakeDialerLauncher())
        assertEquals(ConfirmationRequirement.REQUIRED, tool.confirmation)
        assertEquals(ToolRiskLevel.LOW_RISK, tool.riskLevel)
        assertEquals(listOf(ToolPermission.NONE), tool.requiredPermissions)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun normalizesValidNumbers() {
        assertEquals("+9779812345678", DialerTool.normalizePhoneNumber("+977 98-1234-5678"))
        assertEquals("12345", DialerTool.normalizePhoneNumber("(123) 45"))
        assertEquals("+12025550123", DialerTool.normalizePhoneNumber("+1 (202) 555-0123"))
    }

    @Test
    fun rejectsInvalidNumbers() {
        val bad = listOf("", " ", "abc", "+", "++12345", "12", "123456789012345678901", "+1+2", "tel:123", "123;456")
        for (n in bad) {
            assertNull("Should reject: $n", DialerTool.normalizePhoneNumber(n))
        }
    }

    @Test
    fun invalidNumberDoesNotLaunch() = runBlocking {
        val launcher = FakeDialerLauncher()
        val tool = DialerTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("phoneNumber" to ToolValue.Text("bad-number"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue(launcher.opened.isEmpty())
    }

    @Test
    fun validNumberOpensDialerOnlyAfterAccepted() = runBlocking {
        val launcher = FakeDialerLauncher(canOpen = true, result = DialerLauncher.DialResult.Accepted("+9779812345678"))
        val tool = DialerTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("phoneNumber" to ToolValue.Text("+977 9812345678"))))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("Dialer open request accepted"))
        assertTrue(msg.contains("not placed"))
        assertEquals(listOf("+9779812345678"), launcher.opened)
    }

    @Test
    fun missingDialerAppFails() = runBlocking {
        val launcher = FakeDialerLauncher(canOpen = false)
        val tool = DialerTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("phoneNumber" to ToolValue.Text("+12025550123"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue(launcher.opened.isEmpty())
    }

    @Test
    fun securityFailureIsReported() = runBlocking {
        val launcher = FakeDialerLauncher(canOpen = true, result = DialerLauncher.DialResult.Failed("+1", "The dialer could not be opened because permission was denied."))
        val tool = DialerTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("phoneNumber" to ToolValue.Text("+12025550123"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("permission was denied"))
    }

    @Test
    fun pipelineApprovalAllowsExecutionAndRecordsJournal() = runBlocking {
        val launcher = FakeDialerLauncher()
        val registry = ToolRegistry.production(fakeDeps(dialer = launcher))
        val journal = RecordingJournal()
        var confirms = 0
        val pipeline = ToolPipeline(registry = registry, hasPermission = { true }, confirm = { confirms++; true }, recorder = journal)
        val result = pipeline.execute(listOf(dialCall()))
        assertEquals(1, confirms)
        val outcome = result.outcomes.single()
        assertTrue(outcome.success)
        assertEquals(ToolOutcomeKind.COMPLETED, outcome.kind)
        assertEquals(listOf("STARTED:open_dialer", "OUTCOME:COMPLETED"), journal.events)
    }

    @Test
    fun pipelineDenialPreventsExecutionAndJournalStart() = runBlocking {
        val launcher = FakeDialerLauncher()
        val registry = ToolRegistry.production(fakeDeps(dialer = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(registry = registry, hasPermission = { true }, confirm = { false }, recorder = journal)
        val result = pipeline.execute(listOf(dialCall()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun pipelineTimeoutPreventsExecutionAndJournalStart() = runBlocking {
        val launcher = FakeDialerLauncher()
        val registry = ToolRegistry.production(fakeDeps(dialer = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(registry = registry, hasPermission = { true }, confirm = { kotlinx.coroutines.delay(5000); true }, confirmationTimeoutMs = 50, recorder = journal)
        val result = pipeline.execute(listOf(dialCall()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun pipelineDoesNotRequireCallPhonePermissionForActionDial() = runBlocking {
        val launcher = FakeDialerLauncher(canOpen = true, result = DialerLauncher.DialResult.Accepted("+9779812345678"))
        val registry = ToolRegistry.production(fakeDeps(dialer = launcher))
        val journal = RecordingJournal()
        var confirms = 0
        val pipeline = ToolPipeline(
            registry = registry,
            // CALL_PHONE is NOT granted (and is not even declared in the manifest);
            // ACTION_DIAL must still work after confirmation.
            hasPermission = { it != ToolPermission.CALL_PHONE },
            confirm = { confirms++; true },
            recorder = journal,
        )
        val result = pipeline.execute(listOf(dialCall()))
        assertEquals(1, confirms)
        val outcome = result.outcomes.single()
        assertTrue(outcome.success)
        assertEquals(ToolOutcomeKind.COMPLETED, outcome.kind)
        assertEquals(listOf("+9779812345678"), launcher.opened)
        assertEquals(listOf("STARTED:open_dialer", "OUTCOME:COMPLETED"), journal.events)
    }

    @Test
    fun denialPreventsDialerEvenWithoutPermissionGate() = runBlocking {
        val launcher = FakeDialerLauncher()
        val registry = ToolRegistry.production(fakeDeps(dialer = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { it != ToolPermission.CALL_PHONE },
            confirm = { false },
            recorder = journal,
        )
        val result = pipeline.execute(listOf(dialCall()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(journal.events.isEmpty())
    }
}
