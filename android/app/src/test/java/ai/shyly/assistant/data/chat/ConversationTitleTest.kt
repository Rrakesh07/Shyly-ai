package ai.shyly.assistant.data.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationTitleTest {
    @Test fun titleUsesFirstSentenceAndNormalizesWhitespace() {
        assertEquals("Plan a trip to Kyoto.", conversationTitle("  Plan a trip   to Kyoto. Include a museum!  "))
    }

    @Test fun longTitleIsBounded() {
        val title = conversationTitle("a very thoughtful prompt ".repeat(8))
        assertEquals(50, title.length)
        assertEquals('…', title.last())
    }
}
