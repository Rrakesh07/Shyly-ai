package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun alarmCall(hour: Int = 7, minute: Int = 30, label: String? = null, id: String = "call_1"): ToolCallRequest {
    val args = JSONObject().put("hour", hour).put("minute", minute)
    if (label != null) args.put("label", label)
    return ToolCallRequest(id = id, name = "set_alarm", arguments = args)
}

class AlarmToolTest {

    @Test
    fun toolNameAndSchemaAreRegistered() {
        val registry = ToolRegistry.production(fakeDeps())
        assertTrue(registry.isAvailable("set_alarm"))
        assertTrue(TOOL_NAME_PATTERN.matches("set_alarm"))
    }

    @Test
    fun requiresExplicitConfirmationAndSetAlarmPermission() {
        val tool = AlarmTool(FakeAlarmLauncher())
        assertEquals(ConfirmationRequirement.REQUIRED, tool.confirmation)
        assertEquals(ToolRiskLevel.LOW_RISK, tool.riskLevel)
        assertEquals(listOf(ToolPermission.SET_ALARM), tool.requiredPermissions)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun validTimeAcceptedAndReportsHonestly() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val tool = AlarmTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("hour" to ToolValue.Whole(7), "minute" to ToolValue.Whole(30), "label" to ToolValue.Text("Wake up"))))
        assertTrue(result is ToolResult.Success)
        val msg = (result as ToolResult.Success).message
        assertTrue(msg.contains("Alarm creation request accepted"))
        assertTrue(msg.contains("07:30"))
        assertTrue(msg.contains("Wake up"))
        assertTrue(msg.contains("confirm the alarm is saved"))
        assertEquals(1, launcher.opened.size)
        assertEquals(FakeAlarmLauncher.Call(7, 30, "Wake up"), launcher.opened.single())
    }

    @Test
    fun invalidHourRejected() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val tool = AlarmTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("hour" to ToolValue.Whole(24), "minute" to ToolValue.Whole(0))))
        assertTrue(result is ToolResult.Failure)
        assertTrue(launcher.opened.isEmpty())
    }

    @Test
    fun invalidMinuteRejected() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val tool = AlarmTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("hour" to ToolValue.Whole(7), "minute" to ToolValue.Whole(60))))
        assertTrue(result is ToolResult.Failure)
        assertTrue(launcher.opened.isEmpty())
    }

    @Test
    fun oversizedHoursAndMinutesRejectedWithoutNarrowingOverflow() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val tool = AlarmTool(launcher)
        // 2^32 narrows to 0 and 2^32 + 30 narrows to 30 if converted before
        // validation; both must be rejected as out-of-range values.
        val hugeHour = tool.execute(ToolArguments(mapOf(
            "hour" to ToolValue.Whole(4_294_967_296L),
            "minute" to ToolValue.Whole(30),
        )))
        assertTrue(hugeHour is ToolResult.Failure)
        val hugeMinute = tool.execute(ToolArguments(mapOf(
            "hour" to ToolValue.Whole(7),
            "minute" to ToolValue.Whole(4_294_967_326L),
        )))
        assertTrue(hugeMinute is ToolResult.Failure)
        assertTrue(launcher.opened.isEmpty())
    }

    @Test
    fun missingClockHandlerFails() = runBlocking {
        val launcher = FakeAlarmLauncher(canOpen = false)
        val tool = AlarmTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("hour" to ToolValue.Whole(7), "minute" to ToolValue.Whole(30))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("No clock application"))
        assertTrue(launcher.opened.isEmpty())
    }

    @Test
    fun launchFailureIsReported() = runBlocking {
        val launcher = FakeAlarmLauncher(canOpen = true, result = AlarmLauncher.AlarmResult.Failed("The alarm could not be created."))
        val tool = AlarmTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("hour" to ToolValue.Whole(7), "minute" to ToolValue.Whole(30))))
        assertTrue(result is ToolResult.Failure)
    }

    @Test
    fun pipelineApprovalAllowsExecutionAndRecordsJournal() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val registry = ToolRegistry.production(fakeDeps(alarm = launcher))
        val journal = RecordingJournal()
        var confirms = 0
        val pipeline = ToolPipeline(registry = registry, hasPermission = { true }, confirm = { confirms++; true }, recorder = journal)
        val result = pipeline.execute(listOf(alarmCall(7, 30, "Wake up")))
        assertEquals(1, confirms)
        val outcome = result.outcomes.single()
        assertTrue(outcome.success)
        assertEquals(ToolOutcomeKind.COMPLETED, outcome.kind)
        assertEquals(listOf("STARTED:set_alarm", "OUTCOME:COMPLETED"), journal.events)
    }

    @Test
    fun pipelineDenialPreventsExecutionAndJournalStart() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val registry = ToolRegistry.production(fakeDeps(alarm = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(registry = registry, hasPermission = { true }, confirm = { false }, recorder = journal)
        val result = pipeline.execute(listOf(alarmCall()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun pipelineTimeoutPreventsExecutionAndJournalStart() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val registry = ToolRegistry.production(fakeDeps(alarm = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(registry = registry, hasPermission = { true }, confirm = { kotlinx.coroutines.delay(5000); true }, confirmationTimeoutMs = 50, recorder = journal)
        val result = pipeline.execute(listOf(alarmCall()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun pipelineDeniesExecutionWhenSetAlarmPermissionMissing() = runBlocking {
        val launcher = FakeAlarmLauncher()
        val registry = ToolRegistry.production(fakeDeps(alarm = launcher))
        val journal = RecordingJournal()
        var confirms = 0
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { it != ToolPermission.SET_ALARM },
            confirm = { confirms++; true },
            recorder = journal,
        )
        val result = pipeline.execute(listOf(alarmCall()))
        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertFalse(outcome.executed)
        assertTrue(outcome.message.contains("permission", ignoreCase = true))
        assertEquals(0, confirms)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(journal.events.isEmpty())
    }
}
