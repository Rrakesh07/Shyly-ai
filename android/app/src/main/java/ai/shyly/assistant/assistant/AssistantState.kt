package ai.shyly.assistant.assistant

import ai.shyly.assistant.language.AssistantLanguage
import ai.shyly.assistant.tools.PendingToolConfirmation
import ai.shyly.assistant.tools.ToolActivity
import ai.shyly.assistant.tools.ToolExecutionPhase
import ai.shyly.assistant.voice.VoiceState

/**
 * The expressive states the SHYLY orb can be in. This is the single source
 * of truth shared by voice, chat streaming and tool execution.
 */
internal enum class OrbEmotion {
    IDLE,
    LISTENING,
    THINKING,
    ACTING,
    SPEAKING,
    HAPPY,
    SAD,
    CONFUSED,
    ERROR,
}

/**
 * Unified, immutable snapshot of everything the assistant screen renders.
 * Individual subsystems (voice, chat, tools) contribute slices; the UI
 * only ever reads this state, which keeps stale callbacks out of Compose.
 */
internal data class AssistantUiState(
    val orbEmotion: OrbEmotion = OrbEmotion.IDLE,
    val voiceState: VoiceState = VoiceState.IDLE,
    val audioLevel: Float = 0f,
    val partialTranscript: String = "",
    val isStreaming: Boolean = false,
    val currentLanguage: AssistantLanguage = AssistantLanguage.UNKNOWN,
    val preferredLanguage: AssistantLanguage = AssistantLanguage.UNKNOWN,
    /** Set only while a registered capability is genuinely awaiting confirmation or running. */
    val toolActivity: ToolActivity? = null,
    /** Explicit user decision state for a real confirmation-required tool call. */
    val pendingConfirmation: PendingToolConfirmation? = null,
    val lastError: String = "",
    /** Last spoken/readable assistant response, mirrored from the voice layer. */
    val responseText: String = "",
) {
    val isBusy: Boolean
        get() = isStreaming || toolActivity != null || pendingConfirmation != null ||
            voiceState == VoiceState.PROCESSING || voiceState == VoiceState.LISTENING
}

/**
 * Pure mapping from subsystem signals to the orb emotion. Kept side-effect
 * free so it can be unit tested without Android.
 */
internal object OrbStateResolver {
    fun resolve(
        voiceState: VoiceState,
        isStreaming: Boolean,
        lastMessageNote: String,
        lastAssistantText: String,
        recentlyCompleted: Boolean,
        toolActivity: ToolActivity? = null,
    ): OrbEmotion = when {
        voiceState == VoiceState.LISTENING -> OrbEmotion.LISTENING
        toolActivity?.phase == ToolExecutionPhase.RUNNING -> OrbEmotion.ACTING
        // A live turn outranks a stale voice error from an earlier turn, so
        // a typed question after a recognition failure shows THINKING (and
        // its spoken reply SPEAKING), not the old ERROR for the whole turn.
        voiceState == VoiceState.PROCESSING || isStreaming -> OrbEmotion.THINKING
        voiceState == VoiceState.SPEAKING || voiceState == VoiceState.PAUSED -> OrbEmotion.SPEAKING
        voiceState == VoiceState.ERROR -> OrbEmotion.ERROR
        lastMessageNote.isNotBlank() && !isStreaming -> OrbEmotion.ERROR
        recentlyCompleted && looksHappy(lastAssistantText) -> OrbEmotion.HAPPY
        recentlyCompleted && looksApologetic(lastAssistantText) -> OrbEmotion.SAD
        recentlyCompleted && looksConfused(lastAssistantText) -> OrbEmotion.CONFUSED
        else -> OrbEmotion.IDLE
    }

    /** How long a completion emotion (happy/sad/confused/note-error) is shown. */
    const val EXPRESSIVE_WINDOW_MS = 6_000L

    /**
     * Completion emotions belong to the assistant's just-finished reply:
     * they must not trigger on the user's own message, nor linger forever
     * when an old conversation is opened. [expired] is tracked by the UI
     * from the moment completion was observed (or immediately for a reply
     * that was already old when first seen). A live voice ERROR is never
     * suppressed here; it is cleared by the next turn instead.
     */
    fun suppressStaleEmotion(
        emotion: OrbEmotion,
        voiceState: VoiceState,
        lastMessageRole: String?,
        expired: Boolean,
    ): OrbEmotion = when {
        emotion == OrbEmotion.HAPPY || emotion == OrbEmotion.SAD || emotion == OrbEmotion.CONFUSED ->
            if (lastMessageRole != "assistant" || expired) OrbEmotion.IDLE else emotion
        emotion == OrbEmotion.ERROR && voiceState != VoiceState.ERROR && expired -> OrbEmotion.IDLE
        else -> emotion
    }

    /** Status line shown beneath the orb while an action is genuinely running. */
    fun toolActivityText(activity: ToolActivity): String = when (activity.phase) {
        ToolExecutionPhase.AWAITING_CONFIRMATION -> "Waiting for your confirmation"
        ToolExecutionPhase.RUNNING -> "Working on it"
    }

    fun looksHappy(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("glad", "great", "wonderful", "happy to help", "you're welcome", "anytime").any { it in lower }
    }

    fun looksApologetic(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("sorry", "apologize", "apologies", "i'm afraid", "unfortunately").any { it in lower }
    }

    fun looksConfused(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("i'm not sure", "i don't understand", "could you clarify", "did you mean").any { it in lower }
    }
}
