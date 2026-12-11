package ai.shyly.assistant

internal enum class AssistantDestination {
    CONFIGURATION,
    AUTHENTICATION,
    HOME,
    CHATS,
    EXPLORE,
    PROFILE,
}

internal enum class AssistantOrbState { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

internal fun destinationFor(
    configured: Boolean,
    signedIn: Boolean,
    selected: AssistantDestination,
): AssistantDestination = when {
    !configured -> AssistantDestination.CONFIGURATION
    !signedIn -> AssistantDestination.AUTHENTICATION
    else -> when (selected) {
        AssistantDestination.HOME,
        AssistantDestination.CHATS,
        AssistantDestination.EXPLORE,
        AssistantDestination.PROFILE -> selected
        else -> AssistantDestination.HOME
    }
}

internal fun orbStateFor(status: Status?, error: String = ""): AssistantOrbState = when {
    status == Status.STREAMING -> AssistantOrbState.THINKING
    status == Status.INTERRUPTED && error.isNotBlank() -> AssistantOrbState.ERROR
    else -> AssistantOrbState.IDLE
}
