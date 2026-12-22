package ai.shyly.assistant.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private class PolicyTool(
    override val requiredPermissions: List<ToolPermission> = listOf(ToolPermission.NONE),
    override val confirmation: ConfirmationRequirement = ConfirmationRequirement.NONE,
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW_RISK,
) : AssistantTool {
    override val name: String = "policy_tool"
    override val purpose: String = "Exercise the safety policy."
    override val schema: ToolSchema = ToolSchema(emptyList())
    override suspend fun execute(args: ToolArguments): ToolResult = ToolResult.Success("ok")
}

/**
 * Exhaustive fail-closed matrix for [ToolSafetyPolicy]. The only shape allowed
 * to run without confirmation is LOW_RISK + NONE confirmation + no real
 * permission. OPTIONAL confirmation can never skip confirmation.
 */
class ToolSafetyPolicyTest {
    @Test
    fun unknownRiskIsRejectedAndCannotRegister() {
        val unknown = PolicyTool(riskLevel = ToolRiskLevel.UNKNOWN)
        val decision = ToolSafetyPolicy.evaluate(unknown)
        assertTrue(decision is SafetyDecision.Rejected)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(unknown))
        assertThrows(IllegalArgumentException::class.java) {
            ToolRegistry(listOf(unknown))
        }
    }

    @Test
    fun sensitiveRiskAlwaysRequiresConfirmationEvenWhenTheToolDeclaresNone() {
        for (confirmation in ConfirmationRequirement.values()) {
            for (permissions in listOf(listOf(ToolPermission.NONE), listOf(ToolPermission.CALL_PHONE))) {
                val tool = PolicyTool(
                    requiredPermissions = permissions,
                    confirmation = confirmation,
                    riskLevel = ToolRiskLevel.SENSITIVE,
                )
                assertTrue(
                    "SENSITIVE/$confirmation/$permissions",
                    ToolSafetyPolicy.evaluate(tool) is SafetyDecision.RequiresConfirmation,
                )
                assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
            }
        }
    }

    @Test
    fun optionalConfirmationIsNeverABypass() {
        val optional = PolicyTool(confirmation = ConfirmationRequirement.OPTIONAL)
        assertTrue(ToolSafetyPolicy.evaluate(optional) is SafetyDecision.RequiresConfirmation)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(optional))
    }

    @Test
    fun requiredConfirmationRequiresConfirmation() {
        val required = PolicyTool(confirmation = ConfirmationRequirement.REQUIRED)
        assertTrue(ToolSafetyPolicy.evaluate(required) is SafetyDecision.RequiresConfirmation)
        assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(required))
    }

    @Test
    fun anyRealPermissionRequiresConfirmationOnTheNoConfirmationPath() {
        for (permission in ToolPermission.values()) {
            val tool = PolicyTool(
                requiredPermissions = listOf(permission),
                confirmation = ConfirmationRequirement.NONE,
                riskLevel = ToolRiskLevel.LOW_RISK,
            )
            if (permission == ToolPermission.NONE) {
                assertEquals(SafetyDecision.AllowWithoutConfirmation, ToolSafetyPolicy.evaluate(tool))
            } else {
                assertTrue(
                    "LOW_RISK/NONE/$permission",
                    ToolSafetyPolicy.evaluate(tool) is SafetyDecision.RequiresConfirmation,
                )
                assertFalse(ToolSafetyPolicy.mayRunWithoutConfirmation(tool))
            }
        }
    }

    @Test
    fun onlyExplicitLowRiskWithoutPermissionAndConfirmationMayRunSilently() {
        val lowRisk = PolicyTool()
        assertEquals(SafetyDecision.AllowWithoutConfirmation, ToolSafetyPolicy.evaluate(lowRisk))
        assertTrue(ToolSafetyPolicy.mayRunWithoutConfirmation(lowRisk))
    }
}
