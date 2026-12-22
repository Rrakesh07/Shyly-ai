package ai.shyly.assistant.assistant

import ai.shyly.assistant.tools.ToolActivity
import ai.shyly.assistant.tools.ToolExecutionPhase
import ai.shyly.assistant.voice.VoiceState
import org.junit.Assert.assertEquals
import org.junit.Test

class OrbStateResolverTest {
    private fun resolve(
        voiceState: VoiceState = VoiceState.IDLE,
        isStreaming: Boolean = false,
        note: String = "",
        text: String = "",
        recentlyCompleted: Boolean = false,
        activity: ToolActivity? = null,
    ) = OrbStateResolver.resolve(voiceState, isStreaming, note, text, recentlyCompleted, activity)

    @Test
    fun idleByDefault() {
        assertEquals(OrbEmotion.IDLE, resolve())
    }

    @Test
    fun listeningWins() {
        assertEquals(OrbEmotion.LISTENING, resolve(voiceState = VoiceState.LISTENING))
    }

    @Test
    fun thinkingWhileStreamingOrProcessing() {
        assertEquals(OrbEmotion.THINKING, resolve(isStreaming = true))
        assertEquals(OrbEmotion.THINKING, resolve(voiceState = VoiceState.PROCESSING))
    }

    @Test
    fun speakingWhileSpeakingOrPaused() {
        assertEquals(OrbEmotion.SPEAKING, resolve(voiceState = VoiceState.SPEAKING))
        assertEquals(OrbEmotion.SPEAKING, resolve(voiceState = VoiceState.PAUSED))
    }

    @Test
    fun errorFromVoiceOrFailedMessage() {
        assertEquals(OrbEmotion.ERROR, resolve(voiceState = VoiceState.ERROR))
        assertEquals(OrbEmotion.ERROR, resolve(note = "Gateway unavailable"))
    }

    @Test
    fun liveTurnOutranksStaleVoiceError() {
        // A typed turn after a recognition error must not sit on ERROR.
        assertEquals(
            OrbEmotion.THINKING,
            resolve(voiceState = VoiceState.ERROR, isStreaming = true),
        )
        assertEquals(
            OrbEmotion.SPEAKING,
            resolve(voiceState = VoiceState.SPEAKING, note = "old note"),
        )
    }

    @Test
    fun staleEmotionsAreSuppressed() {
        // User's own text never triggers a completion emotion.
        assertEquals(
            OrbEmotion.IDLE,
            OrbStateResolver.suppressStaleEmotion(OrbEmotion.HAPPY, VoiceState.IDLE, "user", expired = false),
        )
        // Expired assistant emotion decays to idle.
        assertEquals(
            OrbEmotion.IDLE,
            OrbStateResolver.suppressStaleEmotion(OrbEmotion.SAD, VoiceState.IDLE, "assistant", expired = true),
        )
        assertEquals(
            OrbEmotion.SAD,
            OrbStateResolver.suppressStaleEmotion(OrbEmotion.SAD, VoiceState.IDLE, "assistant", expired = false),
        )
        // Old note-error decays, live voice error does not.
        assertEquals(
            OrbEmotion.IDLE,
            OrbStateResolver.suppressStaleEmotion(OrbEmotion.ERROR, VoiceState.IDLE, "assistant", expired = true),
        )
        assertEquals(
            OrbEmotion.ERROR,
            OrbStateResolver.suppressStaleEmotion(OrbEmotion.ERROR, VoiceState.ERROR, "assistant", expired = true),
        )
    }

    @Test
    fun expressiveStatesAfterCompletion() {
        assertEquals(OrbEmotion.HAPPY, resolve(text = "I'm glad I could help!", recentlyCompleted = true))
        assertEquals(OrbEmotion.SAD, resolve(text = "Sorry, I couldn't do that.", recentlyCompleted = true))
        assertEquals(OrbEmotion.CONFUSED, resolve(text = "I'm not sure I understood. Could you clarify?", recentlyCompleted = true))
    }

    @Test
    fun realToolActivityShowsTheActingOrb() {
        val running = ToolActivity("get_weather", "Look up weather.", ToolExecutionPhase.RUNNING)
        assertEquals(OrbEmotion.ACTING, resolve(isStreaming = true, activity = running))
        assertEquals(OrbEmotion.LISTENING, resolve(voiceState = VoiceState.LISTENING, activity = running))
        // Live tool activity outranks a stale voice error (H4).
        assertEquals(OrbEmotion.ACTING, resolve(voiceState = VoiceState.ERROR, activity = running))
        assertEquals("Working on it", OrbStateResolver.toolActivityText(running))
        val waiting = running.copy(phase = ToolExecutionPhase.AWAITING_CONFIRMATION)
        assertEquals("Waiting for your confirmation", OrbStateResolver.toolActivityText(waiting))
        // Waiting for the user is not execution: the orb must not claim it is acting.
        assertEquals(OrbEmotion.THINKING, resolve(isStreaming = true, activity = waiting))
    }

    @Test
    fun idleWithoutToolActivityRemainsIdle() {
        assertEquals(OrbEmotion.IDLE, resolve(activity = null))
    }
}
