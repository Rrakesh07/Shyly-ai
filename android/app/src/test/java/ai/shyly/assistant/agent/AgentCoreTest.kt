package ai.shyly.assistant.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCoreTest {
    @Test fun youtubePlayParses() {
        val task = AgentPlanner.parse("Open YouTube and play lofi song")
        assertTrue(task is AgentTask.YoutubePlay)
        assertEquals("lofi song", (task as AgentTask.YoutubePlay).query)
    }
    @Test fun whatsappParsesWithConfirmation() {
        val task = AgentPlanner.parse("message Lambu on WhatsApp saying I am coming")
        assertTrue(task is AgentTask.WhatsAppMessage)
        task as AgentTask.WhatsAppMessage
        assertEquals("lambu", task.contact)
        assertTrue(task.message.contains("coming", ignoreCase = true))
        assertNotNull(task.confirmationLabel)
    }
    @Test fun callSimParses() {
        val task = AgentPlanner.parse("Call Lambu with SIM 1")
        assertTrue(task is AgentTask.PhoneCall)
        assertEquals(1, (task as AgentTask.PhoneCall).sim)
        assertNotNull(task.confirmationLabel)
    }
    @Test fun uiPrimitivesParse() {
        assertTrue(AgentPlanner.parse("tap Send") is AgentTask.TapText)
        assertTrue(AgentPlanner.parse("scroll down") is AgentTask.Scroll)
        assertTrue(AgentPlanner.parse("read screen") is AgentTask.ReadScreen)
        assertTrue(AgentPlanner.parse("type hello there") is AgentTask.TypeText)
        assertNull(AgentPlanner.parse("what is youtube"))
        assertNull(AgentPlanner.parse("hello"))
    }
    @Test fun sensitiveTapNeedsConfirmation() {
        val task = AgentPlanner.parse("tap Delete") as AgentTask.TapText
        assertNotNull(task.confirmationLabel)
        val safe = AgentPlanner.parse("tap Search") as AgentTask.TapText
        assertNull(safe.confirmationLabel)
    }
    @Test fun safetyBlocksBankingAndOtp() {
        assertNotNull(AgentSafety.blockReason("com.example.bankapp", listOf("Balance")))
        assertNotNull(AgentSafety.blockReason("com.whatsapp", listOf("Enter OTP code")))
        assertNotNull(AgentSafety.blockReason("com.example.app", listOf("Password")))
        assertNull(AgentSafety.blockReason("com.google.android.youtube", listOf("Search", "Lofi song")))
    }
    @Test fun loopGuardStopsRepeatsAndBudget() {
        val guard = AgentLoopGuard(maxSteps = 5)
        assertTrue(guard.next("a")); assertTrue(guard.next("a")); assertTrue(guard.next("a"))
        assertFalse(guard.next("a"))
        val budget = AgentLoopGuard(maxSteps = 2)
        assertTrue(budget.next("x")); assertTrue(budget.next("y")); assertFalse(budget.next("z"))
    }
}
// 5.0 additions are in AgentPremiumTest.kt
