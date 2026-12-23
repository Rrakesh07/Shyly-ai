package ai.shyly.assistant.ui.assistant

import ai.shyly.assistant.assistant.AssistantUiState
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.voice.VoiceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantScreenLogicTest {
    @Test fun orbIsLargeWhenEmptyOrVoiceActiveAndCompactOtherwise() {
        assertEquals(208, orbTargetSizeDp(messageCount = 0, imeVisible = false, voiceActive = false))
        assertEquals(208, orbTargetSizeDp(messageCount = 9, imeVisible = false, voiceActive = true))
        assertEquals(104, orbTargetSizeDp(messageCount = 6, imeVisible = false, voiceActive = false))
        assertEquals(132, orbTargetSizeDp(messageCount = 3, imeVisible = false, voiceActive = false))
        assertEquals(156, orbTargetSizeDp(messageCount = 1, imeVisible = false, voiceActive = false))
        // Keyboard wins over everything.
        assertEquals(92, orbTargetSizeDp(messageCount = 0, imeVisible = true, voiceActive = true))
    }

    @Test fun statusLabelFollowsRealState() {
        assertEquals(
            "Listening",
            assistantStatusLabel(AssistantUiState(voiceState = VoiceState.LISTENING), OrbEmotion.LISTENING),
        )
        assertEquals(
            "Thinking",
            assistantStatusLabel(AssistantUiState(isStreaming = true), OrbEmotion.THINKING),
        )
        assertEquals(
            "Speaking",
            assistantStatusLabel(AssistantUiState(voiceState = VoiceState.SPEAKING), OrbEmotion.SPEAKING),
        )
        assertEquals(
            "Paused",
            assistantStatusLabel(AssistantUiState(voiceState = VoiceState.PAUSED), OrbEmotion.SPEAKING),
        )
        assertEquals(
            "Needs attention",
            assistantStatusLabel(AssistantUiState(voiceState = VoiceState.ERROR), OrbEmotion.ERROR),
        )
        assertEquals(
            "Ready when you are",
            assistantStatusLabel(AssistantUiState(), OrbEmotion.IDLE),
        )
    }

    @Test fun elapsedFormatting() {
        assertEquals("0:00", formatElapsed(0))
        assertEquals("0:07", formatElapsed(7))
        assertEquals("2:05", formatElapsed(125))
        assertEquals("0:00", formatElapsed(-3))
    }

    @Test fun historySearchMatchesCaseInsensitively() {
        assertTrue(matchesHistoryQuery("Trip to Pokhara", ""))
        assertTrue(matchesHistoryQuery("Trip to Pokhara", "  pokhara "))
        assertFalse(matchesHistoryQuery("Trip to Pokhara", "kathmandu"))
    }

    @Test fun suggestedPromptsCoverThreeLanguages() {
        assertTrue(SUGGESTED_PROMPTS.size >= 4)
        assertTrue(SUGGESTED_PROMPTS.all { it.isNotBlank() })
        // Devanagari prompts cover Hindi/Nepali starters.
        assertTrue(SUGGESTED_PROMPTS.any { prompt -> prompt.any { it in '\u0900'..'\u097F' } })
    }
}
