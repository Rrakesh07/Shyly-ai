package ai.shyly.assistant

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

}
