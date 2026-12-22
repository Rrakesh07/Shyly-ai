package ai.shyly.assistant

/**
 * Top-level gate only. After sign-in there is exactly one destination:
 * the assistant. History and settings are sheets inside that screen,
 * not navigation destinations. Orb emotion mapping lives solely in
 * `assistant/AssistantState.kt` (`OrbStateResolver`).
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
