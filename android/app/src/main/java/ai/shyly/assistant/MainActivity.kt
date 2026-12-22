package ai.shyly.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.ThemeViewModel
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.data.preferences.VoicePreferencesViewModel
import ai.shyly.assistant.ui.assistant.AssistantScreen
import ai.shyly.assistant.ui.brand.ShylyBrandLockup
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.components.ShylyBackdrop
import ai.shyly.assistant.ui.settings.AppearanceDialog
import ai.shyly.assistant.ui.theme.ShylyTheme
import ai.shyly.assistant.voice.AndroidSpeechRecognitionEngine
import ai.shyly.assistant.voice.AndroidTextToSpeechEngine
import ai.shyly.assistant.voice.VoiceAssistantController
import ai.shyly.assistant.voice.VoiceDeadlineMonitor
import ai.shyly.assistant.voice.VoiceState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {
    private val voiceScope = MainScope()
    private lateinit var voiceController: VoiceAssistantController
    private lateinit var voiceDeadlineMonitor: VoiceDeadlineMonitor
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[ChatModel::class.java]
        val themeModel = ViewModelProvider(this)[ThemeViewModel::class.java]
        val voicePreferencesModel = ViewModelProvider(this)[VoicePreferencesViewModel::class.java]
        voiceController = VoiceAssistantController(
            AndroidSpeechRecognitionEngine(this), AndroidTextToSpeechEngine(this), model::send,
        )
        voiceDeadlineMonitor = VoiceDeadlineMonitor(voiceController, voiceScope)
        voiceController.initialize()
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
                        AssistantDestination.AUTHENTICATION -> AuthenticationScreen(
                            model = model,
                            themeMode = themeMode,
                            onThemeModeSelected = themeModel::setThemeMode,
                        )
                        else -> AssistantApp(
                            model = model,
                            themeMode = themeMode,
                            onThemeModeSelected = themeModel::setThemeMode,
                            voiceController = voiceController,
                            voiceDeadlineMonitor = voiceDeadlineMonitor,
                            voicePreferences = voicePreferences,
                            onVoicePreferencesChanged = { preferences ->
                                voicePreferencesModel.setLanguage(preferences.languageTag)
                                voicePreferencesModel.setSpeechRate(preferences.speechRate)
                                voicePreferencesModel.setVoice(preferences.voiceName)
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); if (::voiceController.isInitialized) voiceController.onHostResumed() }
    override fun onPause() { if (::voiceController.isInitialized) voiceController.onHostPaused(); super.onPause() }
    override fun onDestroy() {
        if (::voiceDeadlineMonitor.isInitialized) voiceDeadlineMonitor.stop()
        voiceScope.cancel()
        if (::voiceController.isInitialized) voiceController.release()
        super.onDestroy()
    }
}

@Composable
private fun ConfigurationNotice() {
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.fillMaxWidth()) {
            ShylyBrandLockup(showTagline = true)
            Spacer(Modifier.height(20.dp))
            Text("Configuration required", style = MaterialTheme.typography.titleLarge)
            Text("The AI gateway or Firebase configuration is missing.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AuthenticationHeader(themeMode: ShylyThemeMode, onThemeModeSelected: (ShylyThemeMode) -> Unit) {
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ShylyBrandLockup(compact = true)
        TextButton(onClick = { showAppearance = true }) { Text("Appearance") }
    }
    if (showAppearance) AppearanceDialog(themeMode, onThemeModeSelected) { showAppearance = false }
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
    val lastMessage = model.messages.lastOrNull()
    LaunchedEffect(lastMessage?.id, lastMessage?.status, lastMessage?.content) {
        lastMessage?.let { voiceController.onAssistantUpdate(it.status, it.content, it.note) }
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
        onNewConversation = model::createConversation,
        onOpenConversation = model::openConversation,
        onRenameConversation = model::renameConversation,
        onDeleteConversation = model::deleteConversation,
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

@Composable
private fun AuthenticationScreen(
    model: ChatModel,
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var createAccount by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val panelWidth = minOf(maxWidth - 36.dp, 520.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AuthenticationHeader(themeMode, onThemeModeSelected)
            Spacer(Modifier.height(18.dp))
            ShylyBrandLockup(showTagline = true)
            Spacer(Modifier.height(28.dp))
            GlassPanel(
                Modifier.width(panelWidth).animateContentSize(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 26.dp),
            ) {
                Text(
                    if (createAccount) "Create your account" else "Welcome back",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (createAccount) "A thoughtful assistant, ready when you are." else "Sign in to continue with SHYLY AI.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(22.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth().testTag("email"),
                    label = { Text("Email") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                    ),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().testTag("password"),
                    label = { Text("Password") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
                AnimatedVisibility(model.loginError.isNotEmpty()) {
                    Text(
                        model.loginError,
                        Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    enabled = !model.signingIn,
                    onClick = {
                        if (createAccount) model.signUp(email, password) else model.signIn(email, password)
                        if (model.signingIn) password = ""
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    if (model.signingIn) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(when {
                        model.signingIn && createAccount -> "Creating account…"
                        model.signingIn -> "Signing in…"
                        createAccount -> "Create account"
                        else -> "Sign in"
                    })
                }
                TextButton(
                    enabled = !model.signingIn,
                    onClick = {
                        model.clearAuthError()
                        createAccount = !createAccount
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(if (createAccount) "Already have an account? Sign in" else "New here? Create account")
                }
            }
        }
    }
}
