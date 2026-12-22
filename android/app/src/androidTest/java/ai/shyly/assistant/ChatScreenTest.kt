package ai.shyly.assistant

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import ai.shyly.assistant.assistant.AssistantUiState
import ai.shyly.assistant.assistant.OrbStateResolver
import ai.shyly.assistant.data.memory.AssistantMemory
import ai.shyly.assistant.data.personalization.AssistantPersonalization
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.ui.assistant.AssistantScreen
import ai.shyly.assistant.ui.theme.ShylyTheme
import ai.shyly.assistant.voice.VoiceAssistantController
import ai.shyly.assistant.voice.VoiceState
import org.junit.Rule
import org.junit.Test

class ChatScreenTest {
    @get:Rule val ui = createComposeRule()

    @Test fun sendThenStopPreservesPartialText() {
        val history = mutableStateOf(emptyList<Message>())
        val streaming = mutableStateOf(false)
        var onStopAction: () -> Unit = {}
        // The controller is a long-lived object: build it once, outside
        // composition, and never construct it inside setContent.
        val controller = VoiceAssistantController(
            speech = FakeSpeech,
            output = FakeOutput,
            sendToChat = { text ->
                history.value = listOf(
                    Message("user", text),
                    Message("assistant", "Partial reply", Status.STREAMING),
                )
                streaming.value = true
                true
            },
        )
        ui.setContent {
            ShylyTheme(ShylyThemeMode.LIGHT) {
                val last = history.value.lastOrNull()
                // Mirror production wiring: uiState derives from the same
                // inputs ChatModel uses (message status/note, voice state).
                val uiState = AssistantUiState(
                    orbEmotion = OrbStateResolver.resolve(
                        voiceState = VoiceState.IDLE,
                        isStreaming = last?.status == Status.STREAMING,
                        lastMessageNote = last?.note.orEmpty(),
                        lastAssistantText = last?.content.orEmpty(),
                        recentlyCompleted = last?.status == Status.COMPLETE,
                    ),
                    voiceState = VoiceState.IDLE,
                    isStreaming = streaming.value,
                    lastError = last?.note.orEmpty(),
                )
                onStopAction = {
                    if (history.value.isNotEmpty()) {
                        history.value = history.value.dropLast(1) +
                            history.value.last().copy(status = Status.INTERRUPTED)
                    }
                    streaming.value = false
                }
                AssistantScreen(
                    uiState = uiState,
                    messages = history.value,
                    conversations = emptyList(),
                    activeConversationTitle = "Chat",
                    storageError = "",
                    userEmail = "test@example.com",
                    voiceController = controller,
                    voicePreferences = VoicePreferences(),
                    onVoicePreferencesChanged = {},
                    themeMode = ShylyThemeMode.LIGHT,
                    onThemeModeSelected = {},
                    personalization = AssistantPersonalization(),
                    onPersonalizationChanged = {},
                    onClearPersonalization = {},
                    memory = AssistantMemory(),
                    onMemoryChanged = {},
                    onSend = { text ->
                        history.value = listOf(
                            Message("user", text),
                            Message("assistant", "Partial reply", Status.STREAMING),
                        )
                        streaming.value = true
                    },
                    onStop = { onStopAction() },
                    onRetry = {},
                    onNewConversation = {},
                    onOpenConversation = {},
                    onRenameConversation = { _, _ -> },
                    onDeleteConversation = {},
                    onSignOut = {},
                )
            }
        }
        ui.onNodeWithText("Send").assertIsNotEnabled()
        ui.onNodeWithTag("assistant-draft").performTextInput("Hello")
        ui.onNodeWithText("Send").performClick()
        ui.onNodeWithText("Hello").assertExists()
        ui.onNodeWithText("Partial reply").assertExists()
        // These three assertions are the originals from Git history (HEAD),
        // adapted only where the assistant-first interface changed the
        // surface: the draft is now tagged "assistant-draft", and the
        // stopped note is rendered by AssistantScreen's bubble (not the
        // old always-visible "Response stopped. You can retry." text).
        ui.onNodeWithText("Stop").performClick()
        ui.onNodeWithText("Partial reply").assertExists()
        ui.onNodeWithText("Response stopped. You can retry.").assertExists()
        ui.onNodeWithText("Send").assertIsNotEnabled()
    }

    private object FakeSpeech : ai.shyly.assistant.voice.SpeechRecognitionPort {
        override val available = false
        override fun start(languageTag: String, listener: ai.shyly.assistant.voice.SpeechRecognitionPort.Listener) = Unit
        override fun stop() = Unit
        override fun cancel() = Unit
        override fun supportedLanguages(callback: (List<String>) -> Unit) = callback(listOf("en"))
        override fun release() = Unit
    }

    private object FakeOutput : ai.shyly.assistant.voice.SpeechOutputPort {
        override fun initialize(callback: (Boolean) -> Unit) = callback(false)
        override fun voices() = emptyList<ai.shyly.assistant.voice.VoiceChoice>()
        override fun speak(
            text: String,
            settings: ai.shyly.assistant.voice.VoiceSettings,
            listener: ai.shyly.assistant.voice.SpeechOutputPort.Listener,
        ) = Unit
        override fun pause() = false
        override fun resume() = false
        override fun stop() = Unit
        override fun release() = Unit
    }
}
