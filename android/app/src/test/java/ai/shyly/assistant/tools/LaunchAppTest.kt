package ai.shyly.assistant.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class FakeAppLauncher(
    private val result: AppLauncher.LaunchResult,
) : AppLauncher {
    val launchedPackages = mutableListOf<String>()
    override fun launch(packageName: String): AppLauncher.LaunchResult {
        launchedPackages += packageName
        return result
    }
}

internal class FakeUrlOpener(
    private val canOpen: Boolean = true,
    private val result: UrlOpener.OpenResult? = null,
) : UrlOpener {
    val openedUrls = mutableListOf<String>()
    val canOpenChecks = mutableListOf<String>()
    override fun canOpen(url: String): Boolean {
        canOpenChecks += url
        return canOpen
    }
    override fun open(url: String): UrlOpener.OpenResult {
        openedUrls += url
        return result ?: UrlOpener.OpenResult.Accepted(url)
    }
}

internal class FakeWebSearchClient(
    private val result: Result<List<WebSearchClient.SearchResult>> = Result.success(emptyList()),
) : WebSearchClient {
    var queries = mutableListOf<String>()
    var limits = mutableListOf<Int>()
    override fun search(query: String, limit: Int): Result<List<WebSearchClient.SearchResult>> {
        queries += query
        limits += limit
        return result
    }
}

internal class FakeWeatherClient(
    private val result: Result<WeatherClient.WeatherReport> = Result.failure(IllegalStateException("not configured")),
) : WeatherClient {
    data class Call(val city: String, val forecastDays: Int)
    val calls = mutableListOf<Call>()
    val cities get() = calls.map { it.city }
    override fun getWeather(city: String, forecastDays: Int): Result<WeatherClient.WeatherReport> {
        calls += Call(city, forecastDays)
        return result
    }
}

internal class FakeTranslationClient(
    private val result: Result<TranslationClient.TranslationResult> = Result.failure(IllegalStateException("not configured")),
) : TranslationClient {
    data class Call(val text: String, val source: String, val target: String)
    val calls = mutableListOf<Call>()
    override fun translate(text: String, sourceLanguage: String, targetLanguage: String): Result<TranslationClient.TranslationResult> {
        calls += Call(text, sourceLanguage, targetLanguage)
        return result
    }
}

internal class FakeDialerLauncher(
    private val canOpen: Boolean = true,
    private val result: DialerLauncher.DialResult? = null,
) : DialerLauncher {
    val opened = mutableListOf<String>()
    override fun canOpen(number: String): Boolean = canOpen
    override fun open(number: String): DialerLauncher.DialResult {
        opened += number
        return result ?: DialerLauncher.DialResult.Accepted(number)
    }
}

internal class FakeAlarmLauncher(
    private val canOpen: Boolean = true,
    private val result: AlarmLauncher.AlarmResult? = null,
) : AlarmLauncher {
    data class Call(val hour: Int, val minute: Int, val label: String?)
    val opened = mutableListOf<Call>()
    override fun canOpen(): Boolean = canOpen
    override fun open(hour: Int, minute: Int, label: String?): AlarmLauncher.AlarmResult {
        opened += Call(hour, minute, label)
        return result ?: AlarmLauncher.AlarmResult.Accepted(hour, minute, label)
    }
}

internal fun fakeDeps(
    launcher: AppLauncher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x")),
    urlOpener: UrlOpener = FakeUrlOpener(),
    webSearch: WebSearchClient = FakeWebSearchClient(),
    weather: WeatherClient = FakeWeatherClient(),
    translation: TranslationClient = FakeTranslationClient(),
    dialer: DialerLauncher = FakeDialerLauncher(),
    alarm: AlarmLauncher = FakeAlarmLauncher(),
): ToolDependencies = ToolDependencies(
    launcher = launcher,
    urlOpener = urlOpener,
    webSearch = webSearch,
    weather = weather,
    translation = translation,
    dialer = dialer,
    alarm = alarm,
)

private fun launchCall(
    packageName: String = "com.example.app",
    id: String = "call_1",
): ToolCallRequest = ToolCallRequest(
    id = id,
    name = "launch_app",
    arguments = JSONObject().put("packageName", packageName),
)

class LaunchAppTest {

    @Test
    fun toolNameMatchesPatternAndRegistersInProductionRegistry() {
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x"))))
        assertTrue(registry.isAvailable("launch_app"))
        assertTrue(TOOL_NAME_PATTERN.matches("launch_app"))
        val def = registry.definitions().getJSONObject(0).getJSONObject("function")
        assertEquals("launch_app", def.getString("name"))
    }

    @Test
    fun launchAppRequiresExplicitConfirmation() {
        val tool = LaunchAppTool(FakeAppLauncher(AppLauncher.LaunchResult.Accepted("com.example.app")))
        assertEquals(ConfirmationRequirement.REQUIRED, tool.confirmation)
        assertEquals(ToolRiskLevel.LOW_RISK, tool.riskLevel)
        assertTrue(ToolSafetyPolicy.evaluate(tool) is SafetyDecision.RequiresConfirmation)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
    }

    @Test
    fun validPackageLaunchesAndReturnsSuccessOnlyAfterAccepted() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted("com.example.app"))
        val tool = LaunchAppTool(launcher)

        val result = tool.execute(
            ToolArguments(mapOf("packageName" to ToolValue.Text("com.example.app")))
        )

        assertTrue(result is ToolResult.Success)
        assertEquals(listOf("com.example.app"), launcher.launchedPackages)
        assertTrue((result as ToolResult.Success).message.contains("Launch request accepted"))
    }

    @Test
    fun missingApplicationReturnsFailure() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("com.missing.app"))
        val tool = LaunchAppTool(launcher)

        val result = tool.execute(
            ToolArguments(mapOf("packageName" to ToolValue.Text("com.missing.app")))
        )

        assertTrue(result is ToolResult.Failure)
        val msg = (result as ToolResult.Failure).message
        assertTrue(msg.contains("not found") || msg.contains("no launchable activity"))
        assertEquals(listOf("com.missing.app"), launcher.launchedPackages)
    }

    @Test
    fun unavailableLaunchActivityIsReportedAsFailure() = runBlocking {
        // AndroidAppLauncher maps missing launch intent to NotFound; also covers no-activity case.
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("com.no.activity"))
        val tool = LaunchAppTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("packageName" to ToolValue.Text("com.no.activity"))))
        assertTrue(result is ToolResult.Failure)
    }

    @Test
    fun invalidPackageNamesAreRejectedBeforeLaunch() = runBlocking {
        val bad = listOf(
            "",
            " ",
            "com",
            "com..bad",
            ".com.bad",
            "com.bad.",
            "1com.bad",
            "com.bad app",
            "com.bad;rm",
            "com.bad/../x",
        )
        for (name in bad) {
            val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted(name))
            val tool = LaunchAppTool(launcher)
            val result = tool.execute(ToolArguments(mapOf("packageName" to ToolValue.Text(name))))
            assertTrue("Expected failure for '$name'", result is ToolResult.Failure)
            assertTrue("Launcher must not be called for '$name'", launcher.launchedPackages.isEmpty())
        }
    }

    @Test
    fun schemaRejectsMissingPackageName() {
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x"))))
        val prepared = registry.prepare(ToolCallRequest("call_1", "launch_app", JSONObject()))
        assertTrue(prepared is ToolPreparation.Rejected)
    }

    @Test
    fun schemaRejectsUnexpectedArguments() {
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x"))))
        val prepared = registry.prepare(
            ToolCallRequest("call_1", "launch_app", JSONObject().put("packageName", "com.example.app").put("extra", "x"))
        )
        assertTrue(prepared is ToolPreparation.Rejected)
    }

    @Test
    fun securityOrLaunchFailureIsReturnedAsFailure() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Failed("com.example.app", "The app could not be launched because permission was denied."))
        val tool = LaunchAppTool(launcher)
        val result = tool.execute(ToolArguments(mapOf("packageName" to ToolValue.Text("com.example.app"))))
        assertTrue(result is ToolResult.Failure)
        assertTrue((result as ToolResult.Failure).message.contains("permission was denied"))
    }

    @Test
    fun pipelineExecutesLaunchAfterApprovalAndRecordsJournal() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted("com.example.app"))
        val registry = ToolRegistry.production(fakeDeps(launcher = launcher))
        val journal = RecordingJournal()
        var confirmCalls = 0
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { confirmCalls++; true },
            recorder = journal,
        )

        val result = pipeline.execute(listOf(launchCall("com.example.app")))

        assertEquals(1, confirmCalls)
        assertEquals(1, result.outcomes.size)
        val outcome = result.outcomes.single()
        assertTrue(outcome.success)
        assertEquals(ToolOutcomeKind.COMPLETED, outcome.kind)
        assertTrue(outcome.executed)
        assertEquals(listOf("com.example.app"), launcher.launchedPackages)
        // STARTED must be written before execution; outcome recorded after.
        assertEquals(listOf("STARTED:launch_app", "OUTCOME:COMPLETED"), journal.events)
    }

    @Test
    fun denialPreventsLaunchAndDoesNotWriteStartedJournal() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted("com.example.app"))
        val registry = ToolRegistry.production(fakeDeps(launcher = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { false },
            recorder = journal,
        )

        val result = pipeline.execute(listOf(launchCall("com.example.app")))

        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertFalse(outcome.executed)
        assertTrue(launcher.launchedPackages.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun confirmationTimeoutPreventsLaunchAndDoesNotWriteStartedJournal() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted("com.example.app"))
        val registry = ToolRegistry.production(fakeDeps(launcher = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { kotlinx.coroutines.delay(5_000); true },
            confirmationTimeoutMs = 50,
            recorder = journal,
        )

        val result = pipeline.execute(listOf(launchCall("com.example.app")))

        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.NOT_STARTED, outcome.kind)
        assertFalse(outcome.executed)
        assertTrue(launcher.launchedPackages.isEmpty())
        assertTrue(journal.events.isEmpty())
    }

    @Test
    fun pipelineRecordsFailedOutcomeWhenAppMissing() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("com.missing.app"))
        val registry = ToolRegistry.production(fakeDeps(launcher = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { true },
            recorder = journal,
        )

        val result = pipeline.execute(listOf(launchCall("com.missing.app")))

        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.FAILED, outcome.kind)
        assertTrue(outcome.executed)
        assertEquals(listOf("STARTED:launch_app", "OUTCOME:FAILED"), journal.events)
    }

    @Test
    fun invalidPackageNameIsRejectedByToolAndNeverLaunched() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted("bad"))
        val registry = ToolRegistry.production(fakeDeps(launcher = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { true },
            recorder = journal,
        )

        // "bad package" passes string schema but fails LaunchAppTool.isValidPackageName().
        val result = pipeline.execute(listOf(launchCall("bad package")))

        val outcome = result.outcomes.single()
        assertFalse(outcome.success)
        assertEquals(ToolOutcomeKind.FAILED, outcome.kind)
        assertTrue(launcher.launchedPackages.isEmpty())
        // Tool was invoked through the pipeline (so STARTED was journaled) but it
        // rejected the invalid name before calling the launcher.
        assertEquals(listOf("STARTED:launch_app", "OUTCOME:FAILED"), journal.events)
    }

    @Test
    fun missingPackageNameIsRejectedBySchemaBeforeExecution() = runBlocking {
        val launcher = FakeAppLauncher(AppLauncher.LaunchResult.Accepted("com.example.app"))
        val registry = ToolRegistry.production(fakeDeps(launcher = launcher))
        val journal = RecordingJournal()
        val pipeline = ToolPipeline(
            registry = registry,
            hasPermission = { true },
            confirm = { true },
            recorder = journal,
        )

        val result = pipeline.execute(listOf(ToolCallRequest("call_1", "launch_app", JSONObject())))

        // Pipeline rejects the whole round before execution when schema validation fails.
        assertTrue(result.outcomes.isEmpty())
        assertTrue(result.fatalReason != null)
        assertTrue(launcher.launchedPackages.isEmpty())
        assertTrue(journal.events.isEmpty())
    }
}

internal class RecordingJournal : ActionExecutionRecorder {
    val events = mutableListOf<String>()
    override suspend fun recordStarted(call: ToolCallRequest, toolName: String, argumentsJson: String): ActionExecutionHandle {
        events += "STARTED:$toolName"
        return ActionExecutionHandle("id-${events.size}", call.id, "conv", "turn")
    }

    override suspend fun recordOutcome(handle: ActionExecutionHandle, kind: ToolOutcomeKind, message: String) {
        events += "OUTCOME:$kind"
    }
}
