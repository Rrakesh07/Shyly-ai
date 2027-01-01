package ai.shyly.assistant.ui.assistant

import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.voice.VoiceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantLogicTest {
    @Test fun greetingNeverContainsUsername() {
        for (hour in 0..23) {
            val greeting = greetingForHour(hour)
            assertTrue(greeting in setOf("Good morning", "Good afternoon", "Good evening", "Hello"))
        }
    }

    @Test fun atMostThreeChips() {
        for (hour in 0..23) assertTrue(suggestionChips(hour).size <= 3)
    }

    @Test fun captionSelectsLatestExchange() {
        val user = Message("user", "hi")
        val reply = Message("assistant", "hello")
        val exchange = selectCaptionExchange(listOf(Message("user", "old"), Message("assistant", "old reply"), user, reply))
        assertEquals(user, exchange.user)
        assertEquals(reply, exchange.assistant)
        assertEquals(user, selectCaptionExchange(listOf(user)).user)
        assertNull(selectCaptionExchange(listOf(user)).assistant)
        assertTrue(selectCaptionExchange(emptyList()).isEmpty)
    }

    @Test fun orbHeroShrinksForChatAndKeyboard() {
        // 5.0 premium hero: bigger mascot when idle and empty.
        assertEquals(248, orbSizeDp(0, keyboardVisible = false, voiceActive = false))
        // Chat growth shrinks the hero step by step, never grows it.
        assertEquals(176, orbSizeDp(2, keyboardVisible = false, voiceActive = false))
        assertEquals(128, orbSizeDp(6, keyboardVisible = false, voiceActive = false))
        assertEquals(72, orbSizeDp(20, keyboardVisible = false, voiceActive = false))
        // Keyboard always wins room back, empty or mid-chat.
        assertEquals(120, orbSizeDp(0, keyboardVisible = true, voiceActive = false))
        assertEquals(76, orbSizeDp(2, keyboardVisible = true, voiceActive = false))
        assertTrue(orbSizeDp(0, keyboardVisible = true, voiceActive = false) < 248)
        // Short windows cap the hero too.
        assertTrue(orbSizeDp(0, keyboardVisible = false, voiceActive = false, availableHeightDp = 500) <= 120)
        assertTrue(orbSizeDp(0, keyboardVisible = false, voiceActive = false, availableHeightDp = 400) <= 84)
    }

    @Test fun errorStatusNeverSaysReady() {
        val label = statusLabel(OrbEmotion.IDLE, VoiceState.IDLE, null, hasError = true)
        assertFalse(label.contains("Ready"))
    }

    @Test fun primaryActionLogic() {
        assertEquals(PrimaryAction.STOP, primaryAction("x", isStreaming = true, VoiceState.IDLE))
        assertEquals(PrimaryAction.SEND, primaryAction("x", isStreaming = false, VoiceState.IDLE))
        assertEquals(PrimaryAction.FINISH_LISTENING, primaryAction("", false, VoiceState.LISTENING))
        assertEquals(PrimaryAction.BARGE_IN, primaryAction("", false, VoiceState.SPEAKING))
        assertEquals(PrimaryAction.LISTEN, primaryAction("", false, VoiceState.IDLE))
        assertFalse(canSendDraft(" ", false, VoiceState.IDLE))
        assertTrue(canSendDraft("hi", false, VoiceState.IDLE))
    }

    @Test fun errorRetryKinds() {
        assertEquals(ErrorRetry.LISTENING, errorRetryKind(null, VoiceState.ERROR))
        assertEquals(ErrorRetry.TURN, errorRetryKind(Message("assistant", "", Status.INTERRUPTED), VoiceState.IDLE))
        assertNull(errorRetryKind(Message("assistant", "ok"), VoiceState.IDLE))
    }

    @Test fun elapsedFormat() {
        assertEquals("0:00", formatElapsed(0))
        assertEquals("1:05", formatElapsed(65))
        assertEquals("0:00", formatElapsed(-3))
    }
}
