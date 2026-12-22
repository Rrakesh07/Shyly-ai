package ai.shyly.assistant

import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.assistant.OrbStateResolver
import ai.shyly.assistant.voice.VoiceState

/**
 * Top-level gate only. After sign-in there is exactly one destination:
 * the assistant. History and settings are sheets inside that screen,
 * not navigation destinations.
 */
internal enum class AssistantDestination {
    CONFIGURATION,
    AUTHENTICATION,
    ASSISTANT,
}

internal fun destinationFor(
    configured: Boolean,
    signedIn: Boolean,
): AssistantDestination = when {
    !configured -> AssistantDestination.CONFIGURATION
    !signedIn -> AssistantDestination.AUTHENTICATION
    else -> AssistantDestination.ASSISTANT
}

/**
 * Message-status convenience wrapper. The single authoritative mapping is
 * [OrbStateResolver.resolve]; this only adapts a lone message status to it
 * (no voice state, never "recently completed"), so the two can never drift.
 */
internal fun orbStateFor(status: Status?, error: String = ""): OrbEmotion = OrbStateResolver.resolve(
    voiceState = VoiceState.IDLE,
    isStreaming = status == Status.STREAMING,
    lastMessageNote = error,
    lastAssistantText = "",
    recentlyCompleted = false,
)
