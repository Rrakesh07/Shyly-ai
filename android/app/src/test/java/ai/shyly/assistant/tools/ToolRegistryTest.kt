package ai.shyly.assistant.tools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTool(
    override val name: String = "open_app",
    override val purpose: String = "Open an installed app.",
    override val schema: ToolSchema = ToolSchema(listOf(
        ToolParameter("app_name", "App to open", ToolValueType.STRING),
    )),
    override val requiredPermissions: List<ToolPermission> = listOf(ToolPermission.NONE),
    override val confirmation: ConfirmationRequirement = ConfirmationRequirement.NONE,
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW_RISK,
) : AssistantTool {
    var executed = false
    override suspend fun execute(args: ToolArguments): ToolResult {
        executed = true
        return ToolResult.Success("Opened ${args.text("app_name")}")
    }
}

private fun call(name: String = "open_app", args: String = """{"app_name":"Camera"}""", id: String = "call_1") =
    ToolCallRequest(id = id, name = name, arguments = JSONObject(args))

class ToolRegistryTest {
    @Test
    fun registrationIsExplicitAndDuplicateNamesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(), FakeTool()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(name = "Open App")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(FakeTool(purpose = "")))
        }
    }

    @Test
    fun lookupIsExactAndCaseSensitive() {
        val registry = ToolRegistry(listOf(FakeTool()))
        assertTrue(registry.isAvailable("open_app"))
        assertFalse(registry.isAvailable("OPEN_APP"))
        assertNull(registry.find("OPEN_APP"))
    }

    @Test
    fun productionRegistryRegistersExpectedTools() {
        val registry = ToolRegistry.production(fakeDeps(launcher = FakeAppLauncher(AppLauncher.LaunchResult.NotFound("x"))))
        assertEquals(6, registry.all().size)
        assertTrue(registry.isAvailable("launch_app"))
        assertTrue(registry.isAvailable("open_website"))
        assertFalse(registry.isAvailable("web_search")) // not advertised until a genuine provider exists
        assertTrue(registry.isAvailable("get_weather"))
        assertTrue(registry.isAvailable("translate_text"))
        assertTrue(registry.isAvailable("open_dialer"))
        assertTrue(registry.isAvailable("set_alarm"))
        assertEquals(6, registry.definitions().length())
    }

    @Test
    fun definitionsMatchTheGatewaySubset() {
        val registry = ToolRegistry(listOf(FakeTool()))
        val definition = registry.definitions().getJSONObject(0)
        assertEquals(setOf("type", "function"), definition.keys().asSequence().toSet())
        assertEquals("function", definition.getString("type"))
        val function = definition.getJSONObject("function")
        assertEquals(setOf("name", "description", "parameters"), function.keys().asSequence().toSet())
        val parameters = function.getJSONObject("parameters")
        assertEquals("object", parameters.getString("type"))
        assertEquals(false, parameters.getBoolean("additionalProperties"))
        assertEquals(setOf("app_name"), parameters.getJSONObject("properties").keys().asSequence().toSet())
        assertEquals("app_name", parameters.getJSONArray("required").getString(0))
    }

    @Test
    fun unknownToolIsRejectedAndNeverExecutes() {
        val tool = FakeTool()
        val registry = ToolRegistry(listOf(tool))
        val prepared = registry.prepare(call(name = "delete_everything"))
        assertTrue(prepared is ToolPreparation.Rejected)
        assertFalse(tool.executed)
    }

    @Test
    fun malformedIdAndArgumentsAreRejectedBeforeExecution() {
        val tool = FakeTool()
        val registry = ToolRegistry(listOf(tool))
        assertTrue(registry.prepare(call(id = "bad id")) is ToolPreparation.Rejected)
        assertTrue(registry.prepare(call(args = "{}")) is ToolPreparation.Rejected)
        assertTrue(registry.prepare(call(args = """{"app_name":"Camera","extra":1}""")) is ToolPreparation.Rejected)
        assertFalse(tool.executed)
    }

    @Test
    fun validCallBecomesReadyWithTypedArguments() {
        val prepared = ToolRegistry(listOf(FakeTool())).prepare(call())
        assertTrue(prepared is ToolPreparation.Ready)
        assertEquals("Camera", (prepared as ToolPreparation.Ready).arguments.text("app_name"))
    }
}
