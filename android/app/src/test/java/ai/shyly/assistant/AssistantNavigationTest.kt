package ai.shyly.assistant

import ai.shyly.assistant.assistant.OrbEmotion
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantNavigationTest {
    @Test
    fun configurationAndAuthenticationGateTheAssistant() {
        assertEquals(
            AssistantDestination.CONFIGURATION,
            destinationFor(configured = false, signedIn = true),
        )
        assertEquals(
            AssistantDestination.CONFIGURATION,
            destinationFor(configured = false, signedIn = false),
        )
        assertEquals(
            AssistantDestination.AUTHENTICATION,
            destinationFor(configured = true, signedIn = false),
        )
        assertEquals(
            AssistantDestination.ASSISTANT,
            destinationFor(configured = true, signedIn = true),
        )
    }

    @Test
    fun orbReflectsStreamingFailureAndStoppedStates() {
        assertEquals(OrbEmotion.IDLE, orbStateFor(null))
        assertEquals(OrbEmotion.THINKING, orbStateFor(Status.STREAMING))
        assertEquals(OrbEmotion.ERROR, orbStateFor(Status.INTERRUPTED, "Gateway unavailable"))
        assertEquals(OrbEmotion.IDLE, orbStateFor(Status.INTERRUPTED))
        assertEquals(OrbEmotion.IDLE, orbStateFor(Status.COMPLETE))
    }
}
