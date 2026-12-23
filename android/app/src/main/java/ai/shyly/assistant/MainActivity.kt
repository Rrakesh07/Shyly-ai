package ai.shyly.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.ThemeViewModel
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.data.preferences.VoicePreferencesViewModel
import ai.shyly.assistant.ui.assistant.AssistantScreen
import ai.shyly.assistant.ui.auth.AuthScreen
import ai.shyly.assistant.ui.auth.AuthUiState
import ai.shyly.assistant.ui.auth.ConfigurationNotice
import ai.shyly.assistant.ui.components.ShylyBackdrop
import ai.shyly.assistant.ui.theme.ShylyTheme
import ai.shyly.assistant.voice.AndroidSpeechRecognitionEngine
import ai.shyly.assistant.voice.AndroidTextToSpeechEngine
import ai.shyly.assistant.voice.VoiceAssistantController
import ai.shyly.assistant.voice.VoiceDeadlineMonitor
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

/**
 * Holds the voice controller across configuration changes. Engines are
 * built on the application context and released only when the ViewModel
 * is cleared (real finish), so rotating mid-listen/speak/processing no
 * longer destroys the recognizer, TTS and the awaiting voice turn.
 */
class VoiceHolderViewModel : ViewModel() {
    internal val voiceScope = MainScope()
    internal var voiceController: VoiceAssistantController? = null
    internal var voiceDeadlineMonitor: VoiceDeadlineMonitor? = null

    override fun onCleared() {
        voiceDeadlineMonitor?.stop()
        voiceScope.cancel()
        voiceController?.release()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var voiceController: VoiceAssistantController
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[ChatModel::class.java]
        val themeModel = ViewModelProvider(this)[ThemeViewModel::class.java]
        val voicePreferencesModel = ViewModelProvider(this)[VoicePreferencesViewModel::class.java]
        val voiceHolder = ViewModelProvider(this)[VoiceHolderViewModel::class.java]
        voiceController = voiceHolder.voiceController ?: VoiceAssistantController(
            AndroidSpeechRecognitionEngine(applicationContext),
            AndroidTextToSpeechEngine(applicationContext),
            model::send,
        ).also { created ->
            voiceHolder.voiceController = created
            voiceHolder.voiceDeadlineMonitor = VoiceDeadlineMonitor(created, voiceHolder.voiceScope)
            created.initialize()
        }
        val voiceDeadlineMonitor = voiceHolder.voiceDeadlineMonitor!!
        setContent {
            val themeMode by themeModel.themeMode.collectAsState()
            val voicePreferences by voicePreferencesModel.preferences.collectAsState()
            ShylyTheme(themeMode) {
                // Sign-out and 401 session expiry both clear signedIn; stop any
                // active listening/playback as soon as the assistant is gone.
                LaunchedEffect(model.signedIn) {
                    if (!model.signedIn) voiceController.stopAll()
                }
                ShylyBackdrop {
                    when (destinationFor(
                        configured = BuildConfig.CHAT_URL.isNotEmpty() && BuildConfig.FIREBASE_KEY.isNotEmpty(),
                        signedIn = model.signedIn,
                    )) {
                        AssistantDestination.CONFIGURATION -> ConfigurationNotice()
                        AssistantDestination.AUTHENTICATION -> AuthScreen(
                            state = AuthUiState(
                                signingIn = model.signingIn,
                                loginError = model.loginError,
                                authNotice = model.authNotice,
                                themeMode = themeMode,
                            ),
                            onThemeModeSelected = themeModel::setThemeMode,
                            onSubmit = { email, password, createAccount ->
                                if (createAccount) {
                                    model.signUp(email, password)
                                } else {
                                    model.signIn(email, password)
                                }
                                // True only when the request really started;
                                // the screen then clears the password field.
                                model.signingIn
                            },
                            onForgotPassword = model::forgotPassword,
                            onModeChanged = model::clearAuthError,
                        )
                        else -> AssistantApp(
                            model = model,
                            themeMode = themeMode,
                            onThemeModeSelected = themeModel::setThemeMode,
                            voiceController = voiceController,
                            voiceDeadlineMonitor = voiceDeadlineMonitor,
                            voicePreferences = voicePreferences,
                            onVoicePreferencesChanged = { preferences ->
                                if (preferences.languageTag != voicePreferences.languageTag) {
                                    voicePreferencesModel.setLanguage(preferences.languageTag)
                                }
                                if (preferences.speechRate != voicePreferences.speechRate) {
                                    voicePreferencesModel.setSpeechRate(preferences.speechRate)
                                }
                                if (preferences.voiceName != voicePreferences.voiceName) {
                                    voicePreferencesModel.setVoice(preferences.voiceName)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); if (::voiceController.isInitialized) voiceController.onHostResumed() }
    override fun onPause() {
        // Rotation pauses the old Activity instance but is not backgrounding:
        // the ViewModel-held controller keeps its session through it.
        if (::voiceController.isInitialized) {
            voiceController.onHostPaused(changingConfigurations = isChangingConfigurations)
        }
        super.onPause()
    }
    // No onDestroy release: VoiceHolderViewModel.onCleared releases the
    // engines when the Activity is really finishing, not on rotation.
}

@Composable
private fun AssistantApp(
    model: ChatModel,
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
    voiceController: VoiceAssistantController,
    voiceDeadlineMonitor: VoiceDeadlineMonitor,
    voicePreferences: VoicePreferences,
    onVoicePreferencesChanged: (VoicePreferences) -> Unit,
) {
    // Switching conversations resets voice first: an awaiting turn from the
    // previous conversation must never speak the newly opened one's last
    // reply, and Repeat must not replay across conversations. The explicit
    // wrappers below stop voice before the switch; this effect also covers
    // switches initiated inside ChatModel (e.g. delete-active opens another).
    LaunchedEffect(model.activeConversationId) {
        voiceController.onConversationChanged(model.activeConversationId)
    }
    val lastMessage = model.messages.lastOrNull()
    LaunchedEffect(lastMessage?.id, lastMessage?.status, lastMessage?.content) {
        lastMessage?.let {
            voiceController.onAssistantUpdate(
                status = it.status,
                text = it.content,
                note = it.note,
                // Reply-language hint: manual preference first, then the
                // detected conversation language. The controller still
                // detects on the reply text itself and lets that win.
                languageHint = model.uiState.preferredLanguage
                    .takeIf { lang -> lang != ai.shyly.assistant.language.AssistantLanguage.UNKNOWN }
                    ?: model.uiState.currentLanguage,
            )
        }
    }
    LaunchedEffect(
        voiceController.state,
        voiceController.audioLevel,
        voiceController.partialTranscript,
        voiceController.errorMessage,
        voiceController.responseText,
    ) {
        model.onVoiceUiStateChanged(
            voiceController.state,
            voiceController.audioLevel,
            voiceController.partialTranscript,
            voiceController.errorMessage,
            voiceController.responseText,
        )
        syncVoiceDeadlineMonitor(voiceController, voiceDeadlineMonitor)
    }
    LaunchedEffect(model.uiState.toolActivity) {
        val activity = model.uiState.toolActivity
        if (activity != null) {
            voiceController.onTurnActivity()
            // Awaiting the user's confirmation decision suspends the voice
            // deadline (begin/end are idempotent for the current session).
            if (activity.phase == ai.shyly.assistant.tools.ToolExecutionPhase.AWAITING_CONFIRMATION) {
                voiceController.beginConfirmationWait()
            } else {
                voiceController.endConfirmationWait()
            }
        } else {
            voiceController.endConfirmationWait()
        }
        syncVoiceDeadlineMonitor(voiceController, voiceDeadlineMonitor)
    }
    AssistantScreen(
        uiState = model.uiState,
        messages = model.messages,
        conversations = model.conversations,
        activeConversationTitle = model.conversations.firstOrNull { it.id == model.activeConversationId }?.title ?: "New conversation",
        storageError = model.storageError,
        userEmail = model.userEmail,
        voiceController = voiceController,
        voicePreferences = voicePreferences,
        onVoicePreferencesChanged = onVoicePreferencesChanged,
        themeMode = themeMode,
        onThemeModeSelected = onThemeModeSelected,
        personalization = model.assistantPersonalization,
        onPersonalizationChanged = model::updateAssistantPersonalization,
        onClearPersonalization = model::clearAssistantPersonalization,
        memory = model.assistantMemory,
        onMemoryChanged = model::updateAssistantMemory,
        onSend = model::send,
        onStop = model::stop,
        onRetry = model::retry,
        onNewConversation = {
            voiceController.stopAll()
            model.createConversation()
        },
        onOpenConversation = { id ->
            if (id != model.activeConversationId) voiceController.stopAll()
            model.openConversation(id)
        },
        onRenameConversation = model::renameConversation,
        onDeleteConversation = { id ->
            if (id == model.activeConversationId) voiceController.stopAll()
            model.deleteConversation(id)
        },
        onSignOut = {
            voiceController.stopAll()
            model.signOut()
        },
        onApproveToolConfirmation = model::approveToolConfirmation,
        onDenyToolConfirmation = model::denyToolConfirmation,
    )
}

/**
 * The poller must run whenever either supported deadline is active and stop
 * only when both are inactive. It is called from effects keyed on observable
 * Compose state rather than from the controller's non-observable fields.
 */
private fun syncVoiceDeadlineMonitor(
    voiceController: VoiceAssistantController,
    voiceDeadlineMonitor: VoiceDeadlineMonitor,
) {
    if (voiceController.hasPendingResponseDeadline || voiceController.isConfirmingWaitActive()) {
        voiceDeadlineMonitor.start()
    } else {
        voiceDeadlineMonitor.stop()
    }
}
