package ai.shyly.assistant.ui.assistant

import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.voice.VoiceState

/**
 * Pure presentation decisions for the assistant screen. Kept free of Compose
 * and Android types so they can be unit tested directly.
 */

/** Time-of-day greeting. Never includes a username or email address. */
internal fun greetingForHour(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Hello"
}

/** At most three suggestions, shown in one horizontally scrollable row. */
internal fun suggestionChips(hour: Int): List<String> = when (hour) {
    in 5..11 -> listOf("Plan my day", "Explain something simply", "Help me write a message")
    in 17..23, in 0..4 -> listOf("Help me wind down", "Summarise an idea for me", "Teach me something new")
    else -> listOf("Explain something simply", "Help me write a message", "Give me an idea")
}.take(3)

/** The latest exchange shown as captions under the orb. */
internal data class CaptionExchange(
    val user: Message?,
    val assistant: Message?,
) {
    val isEmpty: Boolean get() = user == null && assistant == null
}

/**
 * Selects the exchange to caption: the newest assistant reply together with
 * the user turn that prompted it, or a newest user turn on its own while its
 * reply has not arrived yet. Older turns live in the transcript sheet.
 */
internal fun selectCaptionExchange(messages: List<Message>): CaptionExchange {
    val last = messages.lastOrNull() ?: return CaptionExchange(null, null)
    return if (last.role == "user") {
        CaptionExchange(user = last, assistant = null)
    } else {
        val prompt = messages.getOrNull(messages.lastIndex - 1)?.takeIf { it.role == "user" }
        CaptionExchange(user = prompt, assistant = last)
    }
}

/**
 * Orb diameter in dp: a ~220dp hero when idle and empty, medium while a
 * short voice exchange is on screen, small in a long chat, and always
 * smaller when the keyboard or a short window needs the room.
 */
internal fun orbSizeDp(
    messageCount: Int,
    keyboardVisible: Boolean,
    voiceActive: Boolean,
    availableHeightDp: Int = Int.MAX_VALUE,
): Int {
    var size = when {
        messageCount == 0 -> 220
        voiceActive && messageCount <= 2 -> 184
        messageCount <= 2 -> 176
        messageCount <= 6 -> 128
        else -> 72
    }
    if (keyboardVisible) {
        size = minOf(size, if (messageCount == 0) 120 else 76)
    }
    if (availableHeightDp < 560) size = minOf(size, 120)
    if (availableHeightDp < 460) size = minOf(size, 84)
    return size
}

/**
 * The one small status line under the orb. An error always outranks the
 * idle label, so the screen never says "Ready" while an error is showing.
 */
internal fun statusLabel(
    emotion: OrbEmotion,
    voiceState: VoiceState,
    toolActivityText: String?,
    hasError: Boolean,
): String = when {
    voiceState == VoiceState.PAUSED -> "Paused"
    toolActivityText != null -> toolActivityText
    hasError && emotion != OrbEmotion.LISTENING &&
        emotion != OrbEmotion.THINKING && emotion != OrbEmotion.ACTING &&
        emotion != OrbEmotion.SPEAKING -> "Something interrupted that"
    else -> when (emotion) {
        OrbEmotion.IDLE -> "Ready when you are"
        OrbEmotion.LISTENING -> "Listening"
        OrbEmotion.THINKING -> "Thinking"
        OrbEmotion.ACTING -> "Working on it"
        OrbEmotion.SPEAKING -> "Speaking"
        OrbEmotion.HAPPY -> "Happy to help"
        OrbEmotion.SAD -> "I'm sorry about that"
        OrbEmotion.CONFUSED -> "Let me make sure I understood"
        OrbEmotion.ERROR -> "Something interrupted that"
    }
}

/** What tapping the orb or the prominent mic button does right now. */
internal fun voiceTapLabel(voiceState: VoiceState): String = when (voiceState) {
    VoiceState.LISTENING -> "Finish speaking"
    VoiceState.SPEAKING, VoiceState.PAUSED -> "Stop speaking and talk"
    VoiceState.PROCESSING -> "Stop the current reply"
    else -> "Tap to talk"
}

/** The single primary action shared by the composer and voice controls. */
internal enum class PrimaryAction { SEND, STOP, LISTEN, FINISH_LISTENING, BARGE_IN }

/**
 * One control logic for mic / send / stop: a live reply can always be
 * stopped, typed text can always be sent (interrupting voice deliberately),
 * and otherwise the voice button starts, finishes or barges in.
 */
internal fun primaryAction(
    draft: String,
    isStreaming: Boolean,
    voiceState: VoiceState,
): PrimaryAction = when {
    isStreaming || voiceState == VoiceState.PROCESSING -> PrimaryAction.STOP
    draft.isNotBlank() -> PrimaryAction.SEND
    voiceState == VoiceState.LISTENING -> PrimaryAction.FINISH_LISTENING
    voiceState == VoiceState.SPEAKING || voiceState == VoiceState.PAUSED -> PrimaryAction.BARGE_IN
    else -> PrimaryAction.LISTEN
}

/** Whether the composer's send control is enabled for this state. */
internal fun canSendDraft(draft: String, isStreaming: Boolean, voiceState: VoiceState): Boolean =
    draft.isNotBlank() && !isStreaming && voiceState != VoiceState.PROCESSING

internal enum class ErrorRetry { TURN, LISTENING }

/** Whether a Retry affordance is meaningful for the current error. */
internal fun errorRetryKind(lastMessage: Message?, voiceState: VoiceState): ErrorRetry? = when {
    // A voice error is what the error line is showing; the interrupted
    // caption carries its own turn Retry.
    voiceState == VoiceState.ERROR -> ErrorRetry.LISTENING
    lastMessage?.status == Status.INTERRUPTED -> ErrorRetry.TURN
    else -> null
}

/** Listening elapsed time as m:ss. */
internal fun formatElapsed(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(safe / 60, safe % 60)
}
