package ai.shyly.assistant

import android.os.Bundle
import android.content.pm.PackageManager
import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import ai.shyly.assistant.data.chat.ConversationEntity
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.ThemeViewModel
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.data.preferences.VoicePreferencesViewModel
import ai.shyly.assistant.data.personalization.AssistantPersonalization
import ai.shyly.assistant.data.personalization.LearningLevel
import ai.shyly.assistant.data.personalization.ResponseStyle
import ai.shyly.assistant.ui.explore.ExploreFeature
import ai.shyly.assistant.ui.explore.ExplorePromptBuilder
import ai.shyly.assistant.voice.AndroidSpeechRecognitionEngine
import ai.shyly.assistant.voice.AndroidTextToSpeechEngine
import ai.shyly.assistant.voice.VoiceAssistantController
import ai.shyly.assistant.voice.VoiceChoice
import ai.shyly.assistant.voice.VoiceSettings
import ai.shyly.assistant.voice.VoiceState
import ai.shyly.assistant.ui.brand.ShylyBrandLockup
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.components.ShylyBackdrop
import ai.shyly.assistant.ui.chat.CopyResponseButton
import ai.shyly.assistant.ui.chat.MarkdownContent
import ai.shyly.assistant.ui.settings.AppearanceDialog
import ai.shyly.assistant.ui.theme.ShylyTheme

class MainActivity : ComponentActivity() {
    private lateinit var voiceController: VoiceAssistantController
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
        voiceController.initialize()
        setContent {
            val themeMode by themeModel.themeMode.collectAsState()
            val voicePreferences by voicePreferencesModel.preferences.collectAsState()
            ShylyTheme(themeMode) {
                ShylyBackdrop {
                    when (destinationFor(
                        configured = BuildConfig.CHAT_URL.isNotEmpty() && BuildConfig.FIREBASE_KEY.isNotEmpty(),
                        signedIn = model.signedIn,
                        selected = AssistantDestination.HOME,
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
    override fun onDestroy() { if (::voiceController.isInitialized) voiceController.release(); super.onDestroy() }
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
    voicePreferences: VoicePreferences,
    onVoicePreferencesChanged: (VoicePreferences) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(AssistantDestination.HOME) }
    var showingConversation by rememberSaveable { mutableStateOf(false) }
    var voiceOpen by rememberSaveable { mutableStateOf(false) }
    var homeDraft by rememberSaveable { mutableStateOf("") }
    val saveableStateHolder = rememberSaveableStateHolder()
    val section = destinationFor(configured = true, signedIn = model.signedIn, selected = selected)
    val lastMessage = model.messages.lastOrNull()
    LaunchedEffect(lastMessage?.id, lastMessage?.status, lastMessage?.content) {
        lastMessage?.let { voiceController.onAssistantUpdate(it.status, it.content, it.note) }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)) {
                listOf(
                    AssistantDestination.HOME to "Home",
                    AssistantDestination.CHATS to "Chats",
                    AssistantDestination.EXPLORE to "Explore",
                    AssistantDestination.PROFILE to "Profile",
                ).forEach { (destination, label) ->
                    NavigationBarItem(
                        selected = selected == destination,
                        onClick = {
                            selected = destination
                            if (destination == AssistantDestination.CHATS) showingConversation = false
                        },
                        icon = { AssistantGlyph(destination, selected == destination) },
                        label = { Text(label) },
                        alwaysShowLabel = true,
                    )
                }
            }
        },
    ) { contentPadding ->
        androidx.compose.animation.AnimatedContent(
            targetState = section,
            modifier = Modifier.fillMaxSize().padding(contentPadding),
            label = "section transition",
        ) { destination ->
            saveableStateHolder.SaveableStateProvider(destination.name) {
                when (destination) {
                    AssistantDestination.HOME -> AssistantHomeScreen(
                        userEmail = model.userEmail,
                        messages = model.messages,
                        onSend = { text -> model.send(text); selected = AssistantDestination.CHATS; showingConversation = true },
                        onOpenChats = { selected = AssistantDestination.CHATS },
                        draft = homeDraft,
                        onDraftChange = { homeDraft = it },
                        onVoice = { voiceOpen = true },
                        voiceState = voiceController.state,
                        voiceAudioLevel = voiceController.audioLevel,
                    )
                    AssistantDestination.CHATS -> if (showingConversation) {
                        val title = model.conversations.firstOrNull { it.id == model.activeConversationId }?.title ?: "Chat"
                        ChatScreen(
                            messages = model.messages,
                            enabled = true,
                            send = model::send,
                            stop = model::stop,
                            retry = model::retry,
                            conversationTitle = title,
                            storageError = model.storageError,
                            onBack = { showingConversation = false },
                            onNewChat = { model.createConversation(); showingConversation = true },
                        )
                    } else {
                        ConversationsScreen(
                            conversations = model.conversations,
                            storageError = model.storageError,
                            onNewChat = { model.createConversation(); showingConversation = true },
                            onOpen = { id -> model.openConversation(id); showingConversation = true },
                            onRename = model::renameConversation,
                            onDelete = model::deleteConversation,
                        )
                    }
                    AssistantDestination.EXPLORE -> ExploreScreen(
                        enabled = model.messages.lastOrNull()?.status != Status.STREAMING,
                        onSubmitPrompt = { prompt ->
                            model.createConversation()
                            model.send(prompt)
                            selected = AssistantDestination.CHATS
                            showingConversation = true
                        },
                    )
                    AssistantDestination.PROFILE -> ProfileScreen(
                        userEmail = model.userEmail,
                        themeMode = themeMode,
                        onThemeModeSelected = onThemeModeSelected,
                        voiceController = voiceController,
                        voicePreferences = voicePreferences,
                        onVoicePreferencesChanged = onVoicePreferencesChanged,
                        personalization = model.assistantPersonalization,
                        onPersonalizationChanged = model::updateAssistantPersonalization,
                        onClearPersonalization = model::clearAssistantPersonalization,
                        onSignOut = model::signOut,
                    )
                    else -> Unit
                }
            }
        }
    }
    if (voiceOpen) {
        VoiceInteractionDialog(
            controller = voiceController,
            messages = model.messages,
            preferences = voicePreferences,
            onDismiss = {
                if (voiceController.state == VoiceState.PROCESSING) model.stop()
                voiceController.stopAll()
                voiceOpen = false
            },
            onTranscript = { homeDraft = it },
            onStopResponse = model::stop,
        )
    }
}

@Composable
private fun ScreenTitle(title: String, subtitle: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        ShylyBrandLockup(compact = true)
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AssistantHomeScreen(
    userEmail: String,
    messages: List<Message>,
    onSend: (String) -> Unit,
    onOpenChats: () -> Unit,
    draft: String,
    onDraftChange: (String) -> Unit,
    onVoice: () -> Unit,
    voiceState: VoiceState,
    voiceAudioLevel: Float,
) {
    val last = messages.lastOrNull()
    val orbState = when (voiceState) {
        VoiceState.LISTENING -> AssistantOrbState.LISTENING
        VoiceState.PROCESSING -> AssistantOrbState.THINKING
        VoiceState.SPEAKING, VoiceState.PAUSED -> AssistantOrbState.SPEAKING
        VoiceState.ERROR -> AssistantOrbState.ERROR
        VoiceState.IDLE -> orbStateFor(last?.status, last?.note.orEmpty())
    }
    val displayName = userEmail.substringBefore('@').substringBefore('.').ifBlank { "there" }
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Assistant", "Personal AI")
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Text(greetingForHour(java.time.LocalTime.now().hour), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(displayName, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            AssistantOrb(orbState, Modifier.size(184.dp), if (voiceState == VoiceState.LISTENING || voiceState == VoiceState.SPEAKING) voiceAudioLevel else 0f)
            Text(orbState.label(), style = MaterialTheme.typography.labelLarge, color = orbState.tint())
            if (orbState == AssistantOrbState.ERROR && last?.note?.isNotBlank() == true) {
                Text(last.note, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(20.dp))
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f).testTag("home-draft"),
                        placeholder = { Text("Ask SHYLY anything…") },
                        maxLines = 3,
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = {
                            val prompt = draft.trim()
                            if (prompt.isNotEmpty()) { onSend(prompt); onDraftChange("") }
                        }),
                    )
                    Button(
                        enabled = draft.isNotBlank() && orbState != AssistantOrbState.THINKING,
                        onClick = { val prompt = draft.trim(); if (prompt.isNotEmpty()) { onSend(prompt); onDraftChange("") } },
                        modifier = Modifier.sizeIn(minWidth = 52.dp, minHeight = 52.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) { Text("Send") }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    IconButton(onClick = onVoice, enabled = orbState != AssistantOrbState.THINKING, modifier = Modifier.size(40.dp)) {
                        AssistantGlyph(AssistantDestination.HOME, selected = false, microphone = true)
                    }
                    Text(if (voiceState == VoiceState.LISTENING) "Listening…" else "Talk to SHYLY AI", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel("Try asking")
            val suggestions = listOf("Help me plan my day", "Explain a complex idea simply", "Help me write a thoughtful message")
            suggestions.forEach { prompt ->
                SuggestionRow(prompt, enabled = orbState != AssistantOrbState.THINKING, onClick = { onSend(prompt) })
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Recent conversation")
                TextButton(onClick = onOpenChats) { Text("Open chat") }
            }
            val latestPrompt = messages.lastOrNull { it.role == "user" }
            if (latestPrompt == null) {
                GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                    Text("Your recent conversations will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Surface(
                    onClick = onOpenChats,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text("Current conversation", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                        Text(latestPrompt.content, Modifier.padding(top = 4.dp), maxLines = 2,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("${messages.count { it.role == "user" }} messages · Continue chatting", Modifier.padding(top = 5.dp),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

private fun greetingForHour(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning,"
    in 12..16 -> "Good afternoon,"
    in 17..21 -> "Good evening,"
    else -> "Hello,"
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 5.dp), style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun SuggestionRow(text: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("↗", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ExploreScreen(enabled: Boolean, onSubmitPrompt: (String) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<ExploreFeature?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    var option by rememberSaveable { mutableStateOf("") }
    var targetLanguage by rememberSaveable { mutableStateOf("") }
    val features = listOf(
        ExploreFeature.CODING to "Kotlin · Java · Python · JavaScript · C++ · HTML/CSS",
        ExploreFeature.WRITING to "Drafts · rewrites · grammar · professional writing",
        ExploreFeature.LEARNING to "Lessons · examples · tutorials · practice",
        ExploreFeature.SUMMARIZER to "Extract key points while preserving caveats",
        ExploreFeature.TRANSLATOR to "Translate into the language you choose",
        ExploreFeature.GENERAL to "A flexible conversation with SHYLY AI",
    )
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Explore", "Tools for real tasks")
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (selected == null) {
                Text("Choose a way to work", style = MaterialTheme.typography.headlineSmall)
                Text("Each tool prepares a focused request and sends it to your SHYLY AI conversation.",
                    Modifier.padding(top = 5.dp, bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                features.forEachIndexed { index, (feature, detail) ->
                    Surface(
                        onClick = {
                            selected = feature
                            input = ""
                            targetLanguage = ""
                            option = when (feature) {
                                ExploreFeature.CODING -> ExplorePromptBuilder.codingLanguages.first()
                                ExploreFeature.WRITING -> ExplorePromptBuilder.writingTasks.first()
                                ExploreFeature.LEARNING -> ExplorePromptBuilder.learningModes.first()
                                else -> ""
                            }
                        },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        border = BorderStroke(1.dp, Brush.linearGradient(listOf(
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.34f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.34f),
                        ))),
                        shadowElevation = 2.dp,
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)) {
                                Text("%02d".format(index + 1), Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                                Text(feature.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                Text(detail, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            } else {
                val feature = selected!!
                TextButton(onClick = { selected = null; input = "" }) { Text("‹  All tools") }
                GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                    Text(feature.title, style = MaterialTheme.typography.headlineSmall)
                    Text(feature.description, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    when (feature) {
                        ExploreFeature.CODING -> FeatureChoice("Programming language", option, ExplorePromptBuilder.codingLanguages) { option = it }
                        ExploreFeature.WRITING -> FeatureChoice("Writing task", option, ExplorePromptBuilder.writingTasks) { option = it }
                        ExploreFeature.LEARNING -> FeatureChoice("Learning mode", option, ExplorePromptBuilder.learningModes) { option = it }
                        else -> Unit
                    }
                    if (feature == ExploreFeature.TRANSLATOR) {
                        OutlinedTextField(
                            value = targetLanguage,
                            onValueChange = { targetLanguage = it.take(48) },
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                            label = { Text("Translate into") },
                            placeholder = { Text("For example, Spanish or Japanese") },
                            singleLine = true,
                        )
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.take(12000) },
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 140.dp),
                        label = { Text(feature.inputLabel) },
                        placeholder = { Text(if (feature == ExploreFeature.SUMMARIZER || feature == ExploreFeature.TRANSLATOR) "Paste or type your source text" else "Add your request, context or source material") },
                        minLines = 5,
                        maxLines = 12,
                    )
                    Button(
                        onClick = {
                            val prompt = ExplorePromptBuilder.build(feature, input, option, targetLanguage)
                            if (prompt.isNotBlank()) onSubmitPrompt(prompt)
                        },
                        enabled = enabled && input.isNotBlank() && (feature != ExploreFeature.TRANSLATOR || targetLanguage.isNotBlank()),
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 52.dp),
                    ) { Text("Start ${feature.title}") }
                    Text("This sends your text to the configured SHYLY AI service.", Modifier.padding(top = 10.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun FeatureChoice(title: String, selected: String, choices: List<String>, onSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selected.ifBlank { choices.firstOrNull().orEmpty() }, Modifier.weight(1f))
                Text("⌄")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { choice -> DropdownMenuItem(text = { Text(choice) }, onClick = { onSelected(choice); expanded = false }) }
            }
        }
    }
}

@Composable
private fun VoiceInteractionDialog(
    controller: VoiceAssistantController,
    messages: List<Message>,
    preferences: VoicePreferences,
    onDismiss: () -> Unit,
    onTranscript: (String) -> Unit,
    onStopResponse: () -> Unit,
) {
    val context = LocalContext.current
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) controller.startListening(preferences.languageTag) else controller.microphonePermissionDenied()
    }
    LaunchedEffect(Unit) {
        permissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) controller.startListening(preferences.languageTag)
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(preferences) {
        controller.updateSettings(VoiceSettings(preferences.languageTag, preferences.speechRate, preferences.voiceName))
    }
    LaunchedEffect(controller.recognizedText) {
        if (controller.recognizedText.isNotBlank()) onTranscript(controller.recognizedText)
    }
    val lastAssistant = messages.lastOrNull { it.role == "assistant" }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        GlassPanel(Modifier.fillMaxWidth().fillMaxHeight(0.88f).padding(horizontal = 16.dp), contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ShylyBrandLockup(compact = true)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Spacer(Modifier.weight(0.3f))
                val orbState = when (controller.state) {
                    VoiceState.IDLE -> AssistantOrbState.IDLE
                    VoiceState.LISTENING -> AssistantOrbState.LISTENING
                    VoiceState.PROCESSING -> AssistantOrbState.THINKING
                    VoiceState.SPEAKING, VoiceState.PAUSED -> AssistantOrbState.SPEAKING
                    VoiceState.ERROR -> AssistantOrbState.ERROR
                }
                AssistantOrb(orbState, Modifier.size(190.dp), controller.audioLevel)
                Text(when (controller.state) {
                    VoiceState.IDLE -> "Ready to listen"
                    VoiceState.LISTENING -> "Listening to you"
                    VoiceState.PROCESSING -> "Thinking through your question"
                    VoiceState.SPEAKING -> "Speaking"
                    VoiceState.PAUSED -> "Speech paused"
                    VoiceState.ERROR -> "Voice session needs attention"
                }, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                if (controller.errorMessage.isNotBlank()) {
                    Text(controller.errorMessage, Modifier.fillMaxWidth().padding(top = 8.dp), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(14.dp))
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (controller.partialTranscript.isNotBlank() || controller.recognizedText.isNotBlank()) {
                        GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                            Text("YOU", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(controller.partialTranscript.ifBlank { controller.recognizedText }, Modifier.padding(top = 5.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (controller.responseText.isNotBlank()) {
                        GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                            Text("SHYLY AI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            MarkdownContent(controller.responseText, Modifier.padding(top = 5.dp))
                        }
                    } else if (lastAssistant?.content?.isNotBlank() == true && controller.state == VoiceState.PROCESSING) {
                        GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                            Text("SHYLY AI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            MarkdownContent(lastAssistant.content, Modifier.padding(top = 5.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                when (controller.state) {
                    VoiceState.IDLE -> {
                        if (controller.responseText.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = controller::playResponse, modifier = Modifier.weight(1f)) { Text("Play response") }
                                Button(onClick = {
                                    permissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (permissionGranted) controller.startListening(preferences.languageTag)
                                    else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }, modifier = Modifier.weight(1f)) { Text("Speak again") }
                            }
                        } else Button(
                            onClick = {
                                permissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (permissionGranted) controller.startListening(preferences.languageTag)
                                else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        ) { Text("Start speaking") }
                    }
                    VoiceState.ERROR -> Button(
                        onClick = {
                            permissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (permissionGranted) controller.startListening(preferences.languageTag)
                            else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    ) { Text("Try again") }
                    VoiceState.LISTENING -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = controller::cancelListening, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(onClick = controller::stopListening, modifier = Modifier.weight(1f)) { Text("Done") }
                    }
                    VoiceState.PROCESSING -> OutlinedButton(onClick = onStopResponse, modifier = Modifier.fillMaxWidth()) { Text("Stop response") }
                    VoiceState.SPEAKING -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = controller::pauseSpeech, modifier = Modifier.weight(1f)) { Text("Pause") }
                        Button(onClick = controller::stopSpeech, modifier = Modifier.weight(1f)) { Text("Stop") }
                    }
                    VoiceState.PAUSED -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = controller::resumeSpeech, modifier = Modifier.weight(1f)) { Text("Resume") }
                        OutlinedButton(onClick = controller::stopSpeech, modifier = Modifier.weight(1f)) { Text("Stop") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Voice interaction runs only while this screen is active.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun VoiceSettingsDialog(
    controller: VoiceAssistantController,
    preferences: VoicePreferences,
    onChanged: (VoicePreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    var languageExpanded by remember { mutableStateOf(false) }
    var voiceExpanded by remember { mutableStateOf(false) }
    val languages = (listOf("" to "Device default") + controller.supportedLanguages.map { it to it }).distinctBy { it.first }
    val voices = controller.availableVoices
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Voice preferences") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                ExposedDropdownMenuBox(expanded = languageExpanded, onExpandedChange = { languageExpanded = it }) {
                    OutlinedTextField(
                        value = languages.firstOrNull { it.first == preferences.languageTag }?.second ?: preferences.languageTag.ifBlank { "Device default" },
                        onValueChange = {}, readOnly = true, label = { Text("Speech language") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(languageExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(),
                    )
                    ExposedDropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                        languages.forEach { (tag, label) -> DropdownMenuItem(text = { Text(label) }, onClick = {
                            onChanged(preferences.copy(languageTag = tag)); languageExpanded = false
                        }) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Speech rate · ${"%.1f".format(preferences.speechRate)}×")
                Slider(value = preferences.speechRate, onValueChange = { onChanged(preferences.copy(speechRate = it)) }, valueRange = 0.6f..1.6f)
                if (voices.isNotEmpty()) {
                    ExposedDropdownMenuBox(expanded = voiceExpanded, onExpandedChange = { voiceExpanded = it }) {
                        OutlinedTextField(
                            value = voices.firstOrNull { it.name == preferences.voiceName }?.label ?: "System voice",
                            onValueChange = {}, readOnly = true, label = { Text("Text-to-speech voice") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(voiceExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(),
                        )
                        ExposedDropdownMenu(expanded = voiceExpanded, onDismissRequest = { voiceExpanded = false }) {
                            DropdownMenuItem(text = { Text("System voice") }, onClick = { onChanged(preferences.copy(voiceName = "")); voiceExpanded = false })
                            voices.forEach { voice -> DropdownMenuItem(text = { Text(voice.label, maxLines = 1) }, onClick = {
                                onChanged(preferences.copy(voiceName = voice.name)); voiceExpanded = false
                            }) }
                        }
                    }
                } else Text("Voice choices are provided by the device's speech engine.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun ProfileScreen(
    userEmail: String,
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
    voiceController: VoiceAssistantController,
    voicePreferences: VoicePreferences,
    onVoicePreferencesChanged: (VoicePreferences) -> Unit,
    personalization: AssistantPersonalization,
    onPersonalizationChanged: (AssistantPersonalization) -> Unit,
    onClearPersonalization: () -> Unit,
    onSignOut: () -> Unit,
) {
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    var showVoiceSettings by rememberSaveable { mutableStateOf(false) }
    var showPersonalization by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Profile", "Your account")
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp)) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Text("Signed in as", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(userEmail, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(14.dp))
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Text(themeMode.title, Modifier.padding(top = 3.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showAppearance = true }, modifier = Modifier.align(Alignment.End)) { Text("Change theme") }
            }
            Spacer(Modifier.height(14.dp))
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                Text("Voice", style = MaterialTheme.typography.titleMedium)
                Text("${voicePreferences.speechRate}× speech rate", Modifier.padding(top = 3.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showVoiceSettings = true }, modifier = Modifier.align(Alignment.End)) { Text("Voice preferences") }
            }
            Spacer(Modifier.height(14.dp))
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                Text("Assistant personalization", style = MaterialTheme.typography.titleMedium)
                Text(if (personalization.enabled) "Your selected response preferences are active." else "Off · SHYLY AI does not apply saved preferences.",
                    Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showPersonalization = true }, modifier = Modifier.align(Alignment.End)) { Text("View or edit") }
            }
            Spacer(Modifier.height(14.dp))
            GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
                ShylyBrandLockup(compact = true)
                Text("Your personal AI assistant", Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(18.dp))
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Sign out") }
        }
    }
    if (showAppearance) AppearanceDialog(themeMode, onThemeModeSelected) { showAppearance = false }
    if (showVoiceSettings) VoiceSettingsDialog(voiceController, voicePreferences, onVoicePreferencesChanged) { showVoiceSettings = false }
    if (showPersonalization) PersonalizationDialog(
        personalization,
        onSave = { onPersonalizationChanged(it); showPersonalization = false },
        onClear = { onClearPersonalization(); showPersonalization = false },
        onDismiss = { showPersonalization = false },
    )
}

@Composable
private fun PersonalizationDialog(
    current: AssistantPersonalization,
    onSave: (AssistantPersonalization) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(current) { mutableStateOf(current) }
    var confirmClear by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your assistant preferences") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text("Choose what SHYLY AI may remember on this device. Preferences are stored separately for this Firebase account and are off until you opt in.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Use these preferences", style = MaterialTheme.typography.titleSmall)
                        Text("Include them with future AI requests", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = draft.enabled, onCheckedChange = { draft = draft.copy(enabled = it) })
                }
                OutlinedTextField(
                    value = draft.preferredName,
                    onValueChange = { draft = draft.copy(preferredName = it.take(64)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    label = { Text("Name to use (optional)") },
                    singleLine = true,
                )
                FeatureChoice("Response detail", draft.responseStyle.label, ResponseStyle.entries.map { it.label }) { label ->
                    draft = draft.copy(responseStyle = ResponseStyle.entries.first { it.label == label })
                }
                FeatureChoice("Learning level", draft.learningLevel.label, LearningLevel.entries.map { it.label }) { label ->
                    draft = draft.copy(learningLevel = LearningLevel.entries.first { it.label == label })
                }
                if (draft.enabled) {
                    GlassPanel(Modifier.fillMaxWidth().padding(top = 12.dp), contentPadding = PaddingValues(12.dp)) {
                        Text("Included with requests", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(draft.requestGuidance(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Do not store passwords or sensitive personal details here. These settings only guide response style; they do not create a private fact memory.",
                    Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { confirmClear = true }, modifier = Modifier.align(Alignment.End)) { Text("Delete saved preferences") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft.sanitized()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Delete saved preferences?") },
        text = { Text("This clears the personalization settings saved for this account on this device. Chat history is unchanged.") },
        confirmButton = { TextButton(onClick = onClear) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
    )
}

@Composable
private fun AssistantOrb(state: AssistantOrbState, modifier: Modifier = Modifier, audioLevel: Float = 0f) {
    val transition = rememberInfiniteTransition(label = "assistant orb")
    val duration = if (state == AssistantOrbState.THINKING || state == AssistantOrbState.LISTENING) 1500 else 3200
    val ambientPulse by transition.animateFloat(
        initialValue = 0.97f,
        targetValue = when (state) {
            AssistantOrbState.IDLE -> 1.025f
            AssistantOrbState.LISTENING -> 1.075f
            AssistantOrbState.THINKING -> 1.045f
            AssistantOrbState.SPEAKING -> 1.09f
            AssistantOrbState.ERROR -> 1f
        },
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(durationMillis = duration, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "orb pulse",
    )
    val pulse = if ((state == AssistantOrbState.LISTENING || state == AssistantOrbState.SPEAKING) && audioLevel > 0f) {
        1f + audioLevel.coerceIn(0f, 1f) * 0.11f
    } else ambientPulse
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (state == AssistantOrbState.THINKING) 360f else 0f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(durationMillis = 9000, easing = androidx.compose.animation.core.LinearEasing),
        ),
        label = "orb flow",
    )
    val primary = if (state == AssistantOrbState.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val secondary = when (state) {
        AssistantOrbState.LISTENING -> MaterialTheme.colorScheme.tertiary
        AssistantOrbState.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }
    androidx.compose.foundation.Canvas(modifier.graphicsLayer(scaleX = pulse, scaleY = pulse, rotationZ = rotation)) {
        val center = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
        val radius = size.minDimension * 0.39f
        drawCircle(Brush.radialGradient(listOf(secondary.copy(alpha = 0.25f), primary.copy(alpha = 0.08f), androidx.compose.ui.graphics.Color.Transparent), center, radius * 1.75f), radius = radius * 1.75f, center = center)
        drawCircle(Brush.linearGradient(listOf(primary.copy(alpha = 0.85f), secondary.copy(alpha = 0.88f), tertiary.copy(alpha = 0.9f))), radius = radius, center = center)
        drawCircle(Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.78f), androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f), androidx.compose.ui.graphics.Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(center.x - radius * 0.25f, center.y - radius * 0.3f), radius = radius * 1.05f), radius = radius * 0.82f,
            center = androidx.compose.ui.geometry.Offset(center.x - radius * 0.08f, center.y - radius * 0.08f))
        if (state == AssistantOrbState.THINKING || state == AssistantOrbState.LISTENING || state == AssistantOrbState.SPEAKING) {
            val ringAlpha = if (state == AssistantOrbState.LISTENING) 0.8f else 0.42f
            drawCircle(color = secondary.copy(alpha = ringAlpha), radius = radius * 1.25f, center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.minDimension * 0.012f))
            if (state == AssistantOrbState.LISTENING || state == AssistantOrbState.SPEAKING) {
                val centerHeight = if (audioLevel > 0f) 0.08f + audioLevel * 0.32f else 0.08f
                val heights = listOf(centerHeight * 0.58f, centerHeight * 0.82f, centerHeight, centerHeight * 0.82f, centerHeight * 0.58f)
                heights.forEachIndexed { index, height ->
                    val x = center.x + (index - 2) * size.minDimension * 0.064f
                    drawLine(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                        androidx.compose.ui.geometry.Offset(x, center.y - size.minDimension * height),
                        androidx.compose.ui.geometry.Offset(x, center.y + size.minDimension * height),
                        strokeWidth = size.minDimension * 0.014f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
        }
    }
}

private fun AssistantOrbState.label(): String = when (this) {
    AssistantOrbState.IDLE -> "Ready when you are"
    AssistantOrbState.LISTENING -> "Listening"
    AssistantOrbState.THINKING -> "Thinking through your question"
    AssistantOrbState.SPEAKING -> "Responding"
    AssistantOrbState.ERROR -> "Something interrupted the response"
}

@Composable
private fun AssistantOrbState.tint() = when (this) {
    AssistantOrbState.ERROR -> MaterialTheme.colorScheme.error
    AssistantOrbState.LISTENING, AssistantOrbState.SPEAKING -> MaterialTheme.colorScheme.tertiary
    AssistantOrbState.IDLE, AssistantOrbState.THINKING -> MaterialTheme.colorScheme.primary
}

@Composable
private fun ConversationsScreen(
    conversations: List<ConversationEntity>,
    storageError: String,
    onNewChat: () -> Unit,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Chats", "Conversations")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Your conversations", style = MaterialTheme.typography.titleLarge)
            Button(onClick = onNewChat) { Text("New chat") }
        }
        if (storageError.isNotBlank()) StorageNotice(storageError, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (conversations.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text("Start a new conversation", style = MaterialTheme.typography.titleMedium)
                    Text("Your saved chats will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onNewChat, modifier = Modifier.padding(top = 12.dp)) { Text("New chat") }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(conversations, key = { it.id }) { conversation ->
                    ConversationRow(
                        conversation = conversation,
                        onOpen = { onOpen(conversation.id) },
                        onRename = { title -> onRename(conversation.id, title) },
                        onDelete = { onDelete(conversation.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: ConversationEntity,
    onOpen: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by rememberSaveable(conversation.id) { mutableStateOf(false) }
    var showRename by rememberSaveable(conversation.id) { mutableStateOf(false) }
    var showDelete by rememberSaveable(conversation.id) { mutableStateOf(false) }
    var editedTitle by remember(conversation.id, conversation.title) { mutableStateOf(conversation.title) }
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f)),
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(conversation.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(formatConversationTime(conversation.updatedAt), Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                TextButton(onClick = { menuExpanded = true }) { Text("More") }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = {
                        editedTitle = conversation.title; menuExpanded = false; showRename = true
                    })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = {
                        menuExpanded = false; showDelete = true
                    })
                }
            }
        }
    }
    if (showRename) AlertDialog(
        onDismissRequest = { showRename = false },
        title = { Text("Rename conversation") },
        text = {
            OutlinedTextField(
                value = editedTitle,
                onValueChange = { editedTitle = it.take(80) },
                label = { Text("Conversation title") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(enabled = editedTitle.isNotBlank(), onClick = {
                onRename(editedTitle.trim()); showRename = false
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } },
    )
    if (showDelete) AlertDialog(
        onDismissRequest = { showDelete = false },
        title = { Text("Delete conversation?") },
        text = { Text("“${conversation.title}” and its messages will be removed from this device.") },
        confirmButton = { TextButton(onClick = { onDelete(); showDelete = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun StorageNotice(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.82f),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(message, Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

private fun formatConversationTime(time: Long): String {
    val dateTime = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    val pattern = if (dateTime.toLocalDate() == today) "h:mm a" else "MMM d, h:mm a"
    return java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()).format(dateTime)
}

private fun formatMessageTime(time: Long): String = java.time.format.DateTimeFormatter
    .ofPattern("h:mm a", java.util.Locale.getDefault())
    .format(java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()))

@Composable
private fun ThinkingIndicator(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Text("SHYLY AI is thinking…", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun ChatScreen(
    messages: List<Message>,
    enabled: Boolean,
    send: (String) -> Unit,
    stop: () -> Unit,
    retry: (() -> Unit)? = null,
    conversationTitle: String = "Your conversation",
    storageError: String = "",
    onBack: (() -> Unit)? = null,
    onNewChat: (() -> Unit)? = null,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val busy = messages.lastOrNull()?.status == Status.STREAMING
    val list = rememberLazyListState()
    val latestLength = messages.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(messages.size, latestLength, messages.lastOrNull()?.status) {
        if (messages.isNotEmpty()) list.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) TextButton(onClick = onBack) { Text("All chats") }
            Column(Modifier.weight(1f)) {
                Text(conversationTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text("Private conversation", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onNewChat != null) TextButton(onClick = onNewChat) { Text("New chat") }
        }
        if (storageError.isNotBlank()) StorageNotice(storageError, Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        GlassPanel(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp, vertical = 4.dp), contentPadding = PaddingValues(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Chat with SHYLY", style = MaterialTheme.typography.titleLarge)
                    Text("A private conversation", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Thinking", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = list,
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            ) {
                if (messages.isEmpty() && enabled) item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        ShylyBrandLockup()
                        Spacer(Modifier.height(12.dp))
                        Text("What would you like to explore?", style = MaterialTheme.typography.titleMedium)
                        Text("Ask anything to begin.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(messages.asReversed(), key = { it.id }) { message ->
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(170)) + expandVertically(tween(190)),
                    ) {
                    val user = message.role == "user"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(0.94f),
                            color = if (user) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.76f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        ) {
                            Column(Modifier.padding(horizontal = 15.dp, vertical = 12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (user) "You" else "SHYLY AI", style = MaterialTheme.typography.labelLarge,
                                        color = if (user) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.tertiary)
                                    Text(formatMessageTime(message.createdAt), style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (message.content.isNotEmpty()) MarkdownContent(message.content, Modifier.padding(top = 6.dp))
                                if (message.status == Status.STREAMING) ThinkingIndicator(Modifier.padding(top = 7.dp))
                                if (message.status == Status.INTERRUPTED) Text(
                                    message.note.ifBlank { "Response stopped. You can retry." },
                                    Modifier.padding(top = 7.dp), style = MaterialTheme.typography.labelMedium,
                                    color = if (message.note.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (!user && message.content.isNotBlank() && message.status != Status.STREAMING) {
                                    CopyResponseButton(message.content)
                                }
                            }
                        }
                    }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f).testTag("draft"),
                    enabled = enabled,
                    label = { Text("Message") },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                )
                if (!busy && enabled && draft.isBlank() && messages.lastOrNull()?.status == Status.INTERRUPTED && retry != null) {
                    TextButton(onClick = retry) { Text("Retry") }
                }
                if (busy) Button(onClick = stop, shape = MaterialTheme.shapes.medium) { Text("Stop") }
                else Button(enabled = enabled && draft.isNotBlank(), onClick = { send(draft); draft = "" },
                    shape = MaterialTheme.shapes.medium) { Text("Send") }
            }
        }
    }
}

@Composable
private fun AssistantGlyph(destination: AssistantDestination, selected: Boolean, microphone: Boolean = false) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * sx, y * sy)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8f * sx,
            cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        if (microphone) {
            drawRoundRect(color, topLeft = p(9f, 3f), size = androidx.compose.ui.geometry.Size(6f * sx, 11f * sy), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * sx), style = stroke)
            val path = androidx.compose.ui.graphics.Path().apply { moveTo(6f * sx, 11f * sy); cubicTo(6f * sx, 20f * sy, 18f * sx, 20f * sy, 18f * sx, 11f * sy); moveTo(12f * sx, 20f * sy); lineTo(12f * sx, 23f * sy); moveTo(9f * sx, 23f * sy); lineTo(15f * sx, 23f * sy) }
            drawPath(path, color, style = stroke)
        } else when (destination) {
            AssistantDestination.HOME -> {
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(3f * sx, 11f * sy); lineTo(12f * sx, 3f * sy); lineTo(21f * sx, 11f * sy); moveTo(5.5f * sx, 9.5f * sy); lineTo(5.5f * sx, 21f * sy); lineTo(18.5f * sx, 21f * sy); lineTo(18.5f * sx, 9.5f * sy); moveTo(10f * sx, 21f * sy); lineTo(10f * sx, 14f * sy); lineTo(14f * sx, 14f * sy); lineTo(14f * sx, 21f * sy) }
                drawPath(path, color, style = stroke)
            }
            AssistantDestination.CHATS -> {
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(5f * sx, 4f * sy); lineTo(19f * sx, 4f * sy); quadraticTo(21f * sx, 4f * sy, 21f * sx, 6f * sy); lineTo(21f * sx, 16f * sy); quadraticTo(21f * sx, 18f * sy, 19f * sx, 18f * sy); lineTo(10f * sx, 18f * sy); lineTo(5f * sx, 22f * sy); lineTo(5f * sx, 18f * sy); quadraticTo(3f * sx, 18f * sy, 3f * sx, 16f * sy); lineTo(3f * sx, 6f * sy); quadraticTo(3f * sx, 4f * sy, 5f * sx, 4f * sy); close() }
                drawPath(path, color, style = stroke)
            }
            AssistantDestination.EXPLORE -> {
                drawCircle(color, radius = 9f * sx, center = p(12f, 12f), style = stroke)
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(15.8f * sx, 8f * sy); lineTo(13.2f * sx, 13.2f * sy); lineTo(8f * sx, 16f * sy); lineTo(10.7f * sx, 10.7f * sy); close() }
                drawPath(path, color, style = stroke)
            }
            AssistantDestination.PROFILE -> {
                drawCircle(color, radius = 3.7f * sx, center = p(12f, 7.5f), style = stroke)
                val path = androidx.compose.ui.graphics.Path().apply { moveTo(4f * sx, 21f * sy); cubicTo(4f * sx, 11f * sy, 20f * sx, 11f * sy, 20f * sx, 21f * sy) }
                drawPath(path, color, style = stroke)
            }
            else -> Unit
        }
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
