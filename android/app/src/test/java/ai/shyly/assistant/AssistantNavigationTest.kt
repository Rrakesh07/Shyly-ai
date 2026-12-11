package ai.shyly.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantNavigationTest {
    @Test
    fun authenticationAndConfigurationGateAssistantDestinations() {
        assertEquals(
            AssistantDestination.CONFIGURATION,
            destinationFor(configured = false, signedIn = true, selected = AssistantDestination.PROFILE),
        )
        assertEquals(
            AssistantDestination.AUTHENTICATION,
            destinationFor(configured = true, signedIn = false, selected = AssistantDestination.EXPLORE),
        )
        listOf(AssistantDestination.HOME, AssistantDestination.CHATS, AssistantDestination.EXPLORE, AssistantDestination.PROFILE)
            .forEach { destination ->
                assertEquals(destination, destinationFor(configured = true, signedIn = true, selected = destination))
            }
    }

    @Test
    fun orbReflectsStreamingFailureAndStoppedStates() {
        assertEquals(AssistantOrbState.IDLE, orbStateFor(null))
        assertEquals(AssistantOrbState.THINKING, orbStateFor(Status.STREAMING))
        assertEquals(AssistantOrbState.ERROR, orbStateFor(Status.INTERRUPTED, "Gateway unavailable"))
        assertEquals(AssistantOrbState.IDLE, orbStateFor(Status.INTERRUPTED))
        assertEquals(AssistantOrbState.IDLE, orbStateFor(Status.COMPLETE))
    }
}
