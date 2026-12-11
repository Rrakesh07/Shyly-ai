package ai.shyly.assistant

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test

class ChatScreenTest {
    @get:Rule val ui = createComposeRule()

    @Test fun sendThenStopPreservesPartialText() {
        val history = mutableStateOf(emptyList<Message>())
        ui.setContent {
            ChatScreen(history.value, true, { text ->
                history.value = listOf(Message("user", text), Message("assistant", "Partial reply", Status.STREAMING))
            }, {
                history.value = history.value.dropLast(1) + history.value.last().copy(status = Status.INTERRUPTED)
            })
        }
        ui.onNodeWithText("Send").assertIsNotEnabled()
        ui.onNodeWithTag("draft").performTextInput("Hello")
        ui.onNodeWithText("Send").performClick()
        ui.onNodeWithText("Hello").assertExists()
        ui.onNodeWithText("Stop").performClick()
        ui.onNodeWithText("Partial reply").assertExists()
        ui.onNodeWithText("Response stopped. You can retry.").assertExists()
        ui.onNodeWithText("Send").assertIsNotEnabled()
    }
}
