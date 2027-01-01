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
import ai.shyly.assistant.ui.assistant.HomeHub
import ai.shyly.assistant.ui.emotion.EmotionDetector
import ai.shyly.assistant.ui.orb.MascotMood
import ai.shyly.assistant.ui.screens.CommandHubSettingsScreen
import ai.shyly.assistant.ui.screens.DeviceControllerScreen
import ai.shyly.assistant.ui.screens.MediaScreen
import ai.shyly.assistant.ui.screens.MusicScreen
import ai.shyly.assistant.ui.screens.SecurityScreen
import ai.shyly.assistant.ui.screens.WelcomeScreen
import ai.shyly.assistant.ui.splash.ShylySplashScreen
import ai.shyly.assistant.data.preferences.AssistantPrefs
import ai.shyly.assistant.data.preferences.AssistantPrefsRepository
import ai.shyly.assistant.live.LiveKeyStore
import ai.shyly.assistant.agent.AgentBrainStore
import ai.shyly.assistant.service.ShylyAccessibilityService
import ai.shyly.assistant.tools.DeviceActionExecutor
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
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
    private var chatModel: ChatModel? = null

    private fun startSocialSignIn(model: ChatModel, provider: SocialProvider) {
        val controller = SocialAuthController(this)
        when (provider) {
            SocialProvider.GOOGLE -> lifecycleScope.launch {
                controller.googleIdToken().fold(
                    onSuccess = { model.signInWithSocial(provider, it) },
                    onFailure = { model.showAuthError(it.message ?: "Google sign-in failed.") },
                )
            }
            SocialProvider.GITHUB -> lifecycleScope.launch {
                model.showAuthNotice("Opening GitHub…")
                controller.githubAccessToken { code ->
                    model.showAuthNotice("Enter this code on GitHub: $code")
                }.fold(
                    onSuccess = { model.signInWithSocial(provider, it) },
                    onFailure = { model.showAuthError(it.message ?: "GitHub sign-in failed.") },
                )
            }
            SocialProvider.FACEBOOK -> controller.startFacebook().onFailure {
                model.showAuthError(it.message ?: "Facebook sign-in failed.")
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleFacebookReturn(intent)
    }

    private fun handleFacebookReturn(intent: Intent?) {
        val token = SocialAuthPolicy.facebookTokenFrom(intent?.data) ?: return
        chatModel?.signInWithSocial(SocialProvider.FACEBOOK, token)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[ChatModel::class.java].also { chatModel = it }
        handleFacebookReturn(intent)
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
                var showSplash by remember { mutableStateOf(true) }
                if (showSplash) {
                    ShylySplashScreen(
                        onAnimationFinished = {
                            showSplash = false
                        }
                    )
                } else {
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
                            onSocial = { provider -> startSocialSignIn(model, provider) },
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefsRepo = remember { AssistantPrefsRepository(context) }
    val assistantPrefs by prefsRepo.prefs.collectAsState(initial = AssistantPrefs())
    val executor = remember { DeviceActionExecutor(context) }
    LaunchedEffect(assistantPrefs.agentHandsEnabled) {
        context.getSharedPreferences("shyly_agent_gate", 0).edit()
            .putBoolean("agent_hands", assistantPrefs.agentHandsEnabled).apply()
    }
    var flashlightOn by remember { mutableStateOf<Boolean?>(null) }
    var hubMessage by remember { mutableStateOf("") }
    var liveKeyDraft by remember { mutableStateOf("") }
    val liveKeyStore = remember { LiveKeyStore(context) }
    val agentBrainStore = remember { AgentBrainStore(context) }
    var agentBrainUse by remember { mutableStateOf(agentBrainStore.useOpenRouter) }
    var agentBrainUrl by remember { mutableStateOf(agentBrainStore.url) }
    var agentBrainModel by remember { mutableStateOf(agentBrainStore.model) }
    var agentBrainKeyDraft by remember { mutableStateOf("") }
    if (!assistantPrefs.onboardingDone) {
        WelcomeScreen(onStart = { scope.launch { prefsRepo.setOnboardingDone(true) } })
        return
    }
    val mood = EmotionDetector.detectMood(
        model.messages.lastOrNull()?.content.orEmpty(),
        when (model.uiState.voiceState) {
            ai.shyly.assistant.voice.VoiceState.LISTENING -> MascotMood.LISTENING
            ai.shyly.assistant.voice.VoiceState.SPEAKING -> MascotMood.SPEAKING
            else -> if (model.uiState.isStreaming) MascotMood.THINKING else MascotMood.IDLE
        },
    )
    HomeHub(
        mood = mood,
        audioLevel = model.uiState.audioLevel,
        statusText = hubMessage,
        controlsContent = {
            DeviceControllerScreen(
                flashlightOn = flashlightOn,
                onFlashlight = { on ->
                    val r = executor.deviceControl("flashlight", if (on) "on" else "off")
                    hubMessage = r.messageText()
                    if (r is ai.shyly.assistant.tools.ActionResult.Success) flashlightOn = on
                },
                onPanel = { panel -> hubMessage = executor.openSettings(panel).messageText() },
                volumePercent = null,
                onVolume = { pct -> hubMessage = executor.deviceControl("volume", pct.toString()).messageText() },
                batteryPercent = executor.batteryInfo().percent,
                storageUsedPercent = executor.storageInfo().let { if (it.totalBytes > 0) ((it.totalBytes - it.freeBytes) * 100 / it.totalBytes).toInt() else null },
                ramUsedPercent = executor.ramInfo().let { if (it.totalBytes > 0) ((it.totalBytes - it.availableBytes) * 100 / it.totalBytes).toInt() else null },
            )
        },
        musicContent = {
            MusicScreen(
                onMediaKey = { key -> hubMessage = executor.mediaKey(key).messageText() },
                onOpenApp = { app -> hubMessage = executor.openApp(app).messageText() },
                onSleepTimer = { mins -> hubMessage = executor.setAlarmOrTimer(null, null, mins * 60, "Sleep timer").messageText() },
            )
        },
        mediaContent = {
            MediaScreen(
                onYouTubeSearch = { q -> hubMessage = executor.playMedia(q, "youtube").messageText() },
                onCast = { hubMessage = executor.openSettings("cast").messageText() },
            )
        },
        securityContent = {
            val kg = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            SecurityScreen(
                lockStatus = when {
                    kg == null -> ""
                    kg.isDeviceSecure -> "Phone screen lock is set up."
                    else -> "No screen lock set. Set one in security settings."
                },
                onOpenSecuritySettings = { hubMessage = executor.openSettings("security").messageText() },
                accessibilityEnabled = ShylyAccessibilityService.isEnabled(context),
                onOpenAccessibility = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
            )
        },
        settingsContent = {
            CommandHubSettingsScreen(
                prefs = assistantPrefs,
                onGlassBlurChange = { v -> scope.launch { prefsRepo.setGlassBlur(v) } },
                onGlassTintChange = { v -> scope.launch { prefsRepo.setGlassTint(v) } },
                onLanguageModeChange = { v -> scope.launch { prefsRepo.setLanguageMode(v) } },
                onConfirmCallsChange = { v -> scope.launch { prefsRepo.setConfirmCalls(v) } },
                onConfirmMessagesChange = { v -> scope.launch { prefsRepo.setConfirmMessages(v) } },
                onDynamicColorChange = { v -> scope.launch { prefsRepo.setDynamicColor(v) } },
                onAmoledChange = { v -> scope.launch { prefsRepo.setAmoled(v) } },
                onOpenDefaultAssistantSettings = {
                    val intents = listOf(
                        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
                        Intent(Settings.ACTION_SETTINGS),
                    )
                    for (i in intents) {
                        if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) break
                    }
                },
                onOpenAccessibilitySettings = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                onAgentHandsChange = { v -> scope.launch { prefsRepo.setAgentHandsEnabled(v) } },
                gatewayStatus = "Gateway: shyly-ai-gateway-rakesh-2027.onrender.com (Gemini). API key stays on the gateway, not in the app.",
                liveEnabled = assistantPrefs.liveEnabled,
                onLiveEnabledChange = { v ->
                    scope.launch { prefsRepo.setLiveEnabled(v) }
                    if (!v) liveKeyDraft = ""
                },
                liveApiKey = liveKeyDraft,
                onLiveApiKeyChange = { v ->
                    liveKeyDraft = v
                    if (v.isBlank()) liveKeyStore.clear() else liveKeyStore.store(v)
                },
                agentBrainUseOpenRouter = agentBrainUse,
                onAgentBrainUseOpenRouterChange = { v ->
                    agentBrainUse = v
                    agentBrainStore.useOpenRouter = v
                    if (!v) agentBrainKeyDraft = ""
                },
                agentBrainUrl = agentBrainUrl,
                onAgentBrainUrlChange = { v ->
                    agentBrainUrl = v
                    agentBrainStore.url = v
                },
                agentBrainModel = agentBrainModel,
                onAgentBrainModelChange = { v ->
                    agentBrainModel = v
                    agentBrainStore.model = v
                },
                agentBrainKey = agentBrainKeyDraft,
                onAgentBrainKeyChange = { v ->
                    agentBrainKeyDraft = v
                    if (v.isBlank()) agentBrainStore.clearKey() else agentBrainStore.storeKey(v)
                },
            )
        },
        homeContent = {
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
        },
    )
}

private fun ai.shyly.assistant.tools.ActionResult.messageText(): String = when (this) {
    is ai.shyly.assistant.tools.ActionResult.Success -> message
    is ai.shyly.assistant.tools.ActionResult.NeedsPermission -> message
    is ai.shyly.assistant.tools.ActionResult.NeedsConfirmation -> message
    is ai.shyly.assistant.tools.ActionResult.Error -> message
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
