package ai.shyly.assistant.ui.assistant

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import ai.shyly.assistant.assistant.AssistantUiState
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.assistant.OrbStateResolver
import ai.shyly.assistant.data.chat.ConversationEntity
import ai.shyly.assistant.data.memory.AssistantMemory
import ai.shyly.assistant.data.personalization.AssistantPersonalization
import ai.shyly.assistant.data.personalization.LearningLevel
import ai.shyly.assistant.data.personalization.ResponseStyle
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.language.AssistantLanguage
import ai.shyly.assistant.tools.PendingToolConfirmation
import ai.shyly.assistant.ui.brand.ShylyBrandLockup
import ai.shyly.assistant.ui.chat.CopyResponseButton
import ai.shyly.assistant.ui.chat.MarkdownContent
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.components.ShylySheet
import ai.shyly.assistant.ui.orb.ShylyOrb
import ai.shyly.assistant.ui.orb.orbStatusText
import ai.shyly.assistant.ui.settings.AppearanceDialog
import ai.shyly.assistant.voice.SpeechLanguageMatcher
import ai.shyly.assistant.voice.VoiceAssistantController
import ai.shyly.assistant.voice.VoiceSettings
import ai.shyly.assistant.voice.VoiceState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * THE SHYLY AI screen. One assistant, one orb, one conversation.
 *
 * Voice is primary: tapping the orb (or the mic button) starts a voice turn
 * inline — no dialog. Text input lives in a quiet bar at the bottom and the
 * conversation flows beneath the orb without dominating it. History and
 * settings are secondary glass sheets, never separate destinations.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun AssistantScreen(
    uiState: AssistantUiState,
    messages: List<Message>,
    conversations: List<ConversationEntity>,
    activeConversationTitle: String,
    storageError: String,
    userEmail: String,
    voiceController: VoiceAssistantController,
    voicePreferences: VoicePreferences,
    onVoicePreferencesChanged: (VoicePreferences) -> Unit,
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
    personalization: AssistantPersonalization,
    onPersonalizationChanged: (AssistantPersonalization) -> Unit,
    onClearPersonalization: () -> Unit,
    memory: AssistantMemory,
    onMemoryChanged: (AssistantMemory) -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onSignOut: () -> Unit,
    onApproveToolConfirmation: (Long) -> Unit = {},
    onDenyToolConfirmation: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    // Keyed by account: an unsent draft must not leak to the next sign-in.
    var draft by rememberSaveable(userEmail) { mutableStateOf("") }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAppearance by rememberSaveable { mutableStateOf(false) }

    var micGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        // This callback runs before onResume after the permission dialog;
        // the controller defers the start until the host resumes instead of
        // silently dropping the first-ever granted tap.
        if (granted) startListening(voiceController, voicePreferences, uiState)
        else voiceController.microphonePermissionDenied()
    }

    fun beginListening() {
        micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) startListening(voiceController, voicePreferences, uiState)
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun toggleVoice() {
        when (uiState.voiceState) {
            VoiceState.LISTENING -> voiceController.stopListening()
            // Barge-in: one tap while speaking stops speech and listens.
            VoiceState.SPEAKING, VoiceState.PAUSED -> {
                voiceController.stopSpeech()
                beginListening()
            }
            VoiceState.PROCESSING -> onStop()
            else -> beginListening()
        }
    }

    // One send rule for keyboard and button alike: a typed turn interrupts
    // listening/speaking deliberately and clears any stale voice error.
    fun sendTyped() {
        val prompt = draft.trim()
        if (prompt.isEmpty() || uiState.isStreaming || uiState.voiceState == VoiceState.PROCESSING) return
        voiceController.onTypedTurnStarted()
        onSend(prompt)
        draft = ""
    }

    LaunchedEffect(voicePreferences) {
        voiceController.updateSettings(
            VoiceSettings(voicePreferences.languageTag, voicePreferences.speechRate, voicePreferences.voiceName),
        )
    }

    val listState = rememberLazyListState()
    val lastMessage = messages.lastOrNull()
    // Auto-scroll only while the reader is already at the newest message
    // (reverse layout: item 0). Streaming deltas must not hijack scrolling
    // up through history; index 1 still counts as "at bottom" because a
    // just-added message shifts the previously-first item to index 1.
    LaunchedEffect(messages.size, lastMessage?.content?.length, lastMessage?.status) {
        if (messages.isNotEmpty() && listState.firstVisibleItemIndex <= 1) {
            if (lastMessage?.status == Status.STREAMING) listState.scrollToItem(0)
            else listState.animateScrollToItem(0)
        }
    }

    // Completion emotions expire and never trigger on the user's own text
    // or on an old reply seen when opening a saved conversation.
    var expressiveMessageId by remember { mutableStateOf<String?>(null) }
    var expressiveExpired by remember { mutableStateOf(false) }
    var sawStreamingId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastMessage?.id, lastMessage?.status) {
        val message = lastMessage ?: return@LaunchedEffect
        if (message.status == Status.STREAMING) sawStreamingId = message.id
        if ((message.status == Status.COMPLETE || message.status == Status.INTERRUPTED) && message.role == "assistant") {
            if (expressiveMessageId != message.id) {
                expressiveMessageId = message.id
                val ageMs = System.currentTimeMillis() - message.createdAt
                expressiveExpired = sawStreamingId != message.id &&
                    ageMs > OrbStateResolver.EXPRESSIVE_WINDOW_MS
            }
            if (!expressiveExpired) {
                kotlinx.coroutines.delay(OrbStateResolver.EXPRESSIVE_WINDOW_MS)
                expressiveExpired = true
            }
        }
    }
    val displayEmotion = OrbStateResolver.suppressStaleEmotion(
        emotion = uiState.orbEmotion,
        voiceState = uiState.voiceState,
        lastMessageRole = lastMessage?.role,
        expired = expressiveExpired && expressiveMessageId == lastMessage?.id,
    )

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        // Quiet top bar: brand left, minimal controls right.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShylyBrandLockup(compact = true, modifier = Modifier.padding(start = 12.dp))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showHistory = true }) { Text("History") }
            TextButton(onClick = { showSettings = true }) { Text("Settings") }
        }

        // The orb: the identity. Tapping it toggles voice.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ShylyOrb(
                emotion = displayEmotion,
                modifier = Modifier
                    .size(212.dp)
                    .clickable(
                        onClickLabel = voiceTapLabel(uiState.voiceState),
                        role = Role.Button,
                    ) { toggleVoice() }
                    .semantics {
                        contentDescription = "Assistant orb. ${voiceTapLabel(uiState.voiceState)}."
                    },
                audioLevel = uiState.audioLevel,
            )
        }
        Text(
            when {
                uiState.voiceState == VoiceState.PAUSED -> "Paused"
                else -> uiState.toolActivity?.let(OrbStateResolver::toolActivityText)
                    ?: orbStatusText(displayEmotion)
            },
            Modifier.fillMaxWidth().padding(top = 2.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelLarge,
            color = when (displayEmotion) {
                OrbEmotion.ERROR -> MaterialTheme.colorScheme.error
                OrbEmotion.LISTENING, OrbEmotion.SPEAKING, OrbEmotion.HAPPY, OrbEmotion.ACTING -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        // The bubble already shows a message note; don't repeat it here.
        if (uiState.lastError.isNotBlank() && uiState.lastError != lastMessage?.note) {
            Text(
                uiState.lastError,
                Modifier.fillMaxWidth().padding(top = 3.dp, start = 24.dp, end = 24.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }

        // Live partial transcript while listening.
        AnimatedVisibility(
            visible = uiState.voiceState == VoiceState.LISTENING && uiState.partialTranscript.isNotBlank(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            GlassPanel(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("YOU", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(
                    uiState.partialTranscript,
                    Modifier.padding(top = 3.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // Conversation: flows under the orb, glass bubbles, never a separate screen.
        if (messages.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    greetingForHour(LocalTime.now().hour),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    displayNameFromEmail(userEmail),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    "Tap the orb or type below. You can speak English, Hindi or Nepali.",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
            ) {
                items(messages.asReversed(), key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        onRetry = if (message.status == Status.INTERRUPTED) onRetry else null,
                    )
                }
            }
        }

        // Quiet input bar: text field + mic + send/stop.
        GlassPanel(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(12_000) },
                    modifier = Modifier.weight(1f).testTag("assistant-draft"),
                    placeholder = { Text("Ask or tell SHYLY…") },
                    supportingText = if (draft.length > 10_000) {
                        { Text("${draft.length} / 12000 characters") }
                    } else null,
                    maxLines = 3,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendTyped() }),
                )
                IconButton(
                    onClick = { toggleVoice() },
                    enabled = !uiState.isStreaming,
                    modifier = Modifier.size(48.dp).semantics {
                        contentDescription = voiceTapLabel(uiState.voiceState)
                    },
                ) {
                    MicGlyph(active = uiState.voiceState == VoiceState.LISTENING)
                }
                if (uiState.isStreaming) {
                    Button(onClick = onStop, modifier = Modifier.sizeIn(minWidth = 64.dp, minHeight = 48.dp)) { Text("Stop") }
                } else {
                    val canSend = draft.isNotBlank() && uiState.voiceState != VoiceState.PROCESSING
                    Button(
                        enabled = canSend,
                        onClick = { sendTyped() },
                        modifier = Modifier.sizeIn(minWidth = 64.dp, minHeight = 48.dp),
                    ) { Text("Send") }
                }
            }
            // Voice-turn controls while SHYLY is speaking (interruptible by design).
            if (uiState.voiceState == VoiceState.SPEAKING || uiState.voiceState == VoiceState.PAUSED) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    if (uiState.voiceState == VoiceState.SPEAKING) {
                        OutlinedButton(onClick = voiceController::pauseSpeech) { Text("Pause") }
                    } else {
                        OutlinedButton(onClick = voiceController::resumeSpeech) { Text("Resume") }
                    }
                    OutlinedButton(onClick = voiceController::stopSpeech) { Text("Stop speaking") }
                    if (uiState.responseText.isNotBlank()) {
                        OutlinedButton(onClick = voiceController::playResponse) { Text("Repeat") }
                    }
                }
            } else if (uiState.voiceState == VoiceState.IDLE && uiState.responseText.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    OutlinedButton(onClick = voiceController::playResponse) { Text("Repeat last reply") }
                }
            }
            if (uiState.voiceState == VoiceState.LISTENING) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    OutlinedButton(onClick = voiceController::cancelListening) { Text("Cancel") }
                    Button(onClick = voiceController::stopListening) { Text("Done") }
                }
            }
        }
        if (storageError.isNotBlank()) {
            Text(
                storageError,
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    if (showHistory) {
        ShylySheet(onDismissRequest = { showHistory = false }) {
            HistoryContent(
                conversations = conversations,
                activeTitle = activeConversationTitle,
                onNew = { onNewConversation(); showHistory = false },
                onOpen = { id -> onOpenConversation(id); showHistory = false },
                onRename = onRenameConversation,
                onDelete = onDeleteConversation,
                onClose = { showHistory = false },
            )
        }
    }
    if (showSettings) {
        ShylySheet(onDismissRequest = { showSettings = false }) {
            SettingsContent(
                userEmail = userEmail,
                themeMode = themeMode,
                onThemeModeSelected = onThemeModeSelected,
                onShowAppearance = { showAppearance = true },
                voiceController = voiceController,
                voicePreferences = voicePreferences,
                onVoicePreferencesChanged = onVoicePreferencesChanged,
                personalization = personalization,
                onPersonalizationChanged = onPersonalizationChanged,
                onClearPersonalization = onClearPersonalization,
                memory = memory,
                onMemoryChanged = onMemoryChanged,
                onClose = { showSettings = false },
                onSignOut = { showSettings = false; onSignOut() },
            )
        }
    }
    if (showAppearance) {
        AppearanceDialog(themeMode, onThemeModeSelected) { showAppearance = false }
    }
    uiState.pendingConfirmation?.let { pending ->
        ToolConfirmationDialog(
            pending = pending,
            onApprove = { onApproveToolConfirmation(pending.id) },
            onDeny = { onDenyToolConfirmation(pending.id) },
        )
    }
}

@Composable
private fun ToolConfirmationDialog(
    pending: PendingToolConfirmation,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    val request = pending.request
    AlertDialog(
        onDismissRequest = onDeny,
        title = { Text("Approve this action?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(request.label, style = MaterialTheme.typography.bodyLarge)
                if (request.details.isNotBlank()) {
                    Text(
                        request.details,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Nothing runs unless you choose Approve. Denying or dismissing will not execute it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onApprove) { Text("Approve") } },
        dismissButton = { TextButton(onClick = onDeny) { Text("Deny") } },
    )
}

private fun voiceTapLabel(voiceState: VoiceState): String = when (voiceState) {
    VoiceState.LISTENING -> "Finish speaking"
    VoiceState.SPEAKING, VoiceState.PAUSED -> "Stop speaking and talk"
    VoiceState.PROCESSING -> "Stop the current reply"
    else -> "Tap to talk"
}

private fun startListening(
    controller: VoiceAssistantController,
    preferences: VoicePreferences,
    uiState: AssistantUiState,
) {
    controller.updateSettings(VoiceSettings(preferences.languageTag, preferences.speechRate, preferences.voiceName))
    // Recognition language: explicit manual choice first, then the saved
    // preferred / detected conversation language, then a supported device
    // locale. Blank lets the engine use the device default.
    val seeded = preferences.languageTag.ifBlank {
        uiState.preferredLanguage.tag.ifBlank {
            uiState.currentLanguage.tag.ifBlank {
                AssistantLanguage.bestMatch(listOf(Locale.getDefault().toLanguageTag())).tag
            }
        }
    }
    controller.startListening(seeded)
}

@Composable
private fun MessageBubble(message: Message, onRetry: (() -> Unit)?) {
    val user = message.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f),
            color = if (user) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.80f),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (user) "You" else "SHYLY AI",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (user) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.tertiary,
                    )
                    Text(
                        formatMessageTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (message.content.isNotEmpty()) {
                    MarkdownContent(message.content, Modifier.padding(top = 5.dp))
                }
                if (message.status == Status.STREAMING) {
                    Row(
                        Modifier.padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp)
                        Text("SHYLY AI is thinking…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (message.status == Status.INTERRUPTED) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            message.note.ifBlank { "Response stopped. You can retry." },
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (message.note.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry") }
                    }
                }
                if (!user && message.content.isNotBlank() && message.status != Status.STREAMING) {
                    CopyResponseButton(message.content)
                }
            }
        }
    }
}

@Composable
private fun HistoryContent(
    conversations: List<ConversationEntity>,
    activeTitle: String,
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Conversations", style = MaterialTheme.typography.titleLarge)
                Text(activeTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Button(onClick = onNew) { Text("New") }
            TextButton(onClick = onClose) { Text("Close") }
        }
        Spacer(Modifier.height(10.dp))
        if (conversations.isEmpty()) {
            Text(
                "Your saved conversations will appear here.",
                Modifier.padding(vertical = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                conversations.forEach { conversation ->
                    HistoryRow(conversation, onOpen, onRename, onDelete)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    conversation: ConversationEntity,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var menuExpanded by rememberSaveable(conversation.id) { mutableStateOf(false) }
    var showRename by rememberSaveable(conversation.id) { mutableStateOf(false) }
    var showDelete by rememberSaveable(conversation.id) { mutableStateOf(false) }
    var editedTitle by remember(conversation.id, conversation.title) { mutableStateOf(conversation.title) }
    Surface(
        onClick = { onOpen(conversation.id) },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(conversation.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    formatConversationTime(conversation.updatedAt),
                    Modifier.padding(top = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                TextButton(onClick = { menuExpanded = true }) { Text("More") }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { editedTitle = conversation.title; menuExpanded = false; showRename = true })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menuExpanded = false; showDelete = true })
                }
            }
        }
    }
    if (showRename) {
        androidx.compose.material3.AlertDialog(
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
                TextButton(enabled = editedTitle.isNotBlank(), onClick = { onRename(conversation.id, editedTitle.trim()); showRename = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } },
        )
    }
    if (showDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete conversation?") },
            text = { Text("“${conversation.title}” and its messages will be removed from this device.") },
            confirmButton = { TextButton(onClick = { onDelete(conversation.id); showDelete = false }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun SettingsContent(
    userEmail: String,
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
    onShowAppearance: () -> Unit,
    voiceController: VoiceAssistantController,
    voicePreferences: VoicePreferences,
    onVoicePreferencesChanged: (VoicePreferences) -> Unit,
    personalization: AssistantPersonalization,
    onPersonalizationChanged: (AssistantPersonalization) -> Unit,
    onClearPersonalization: () -> Unit,
    memory: AssistantMemory,
    onMemoryChanged: (AssistantMemory) -> Unit,
    onClose: () -> Unit,
    onSignOut: () -> Unit,
) {
    var showVoice by rememberSaveable { mutableStateOf(false) }
    var showPersonalization by rememberSaveable { mutableStateOf(false) }
    var showMemory by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Close") }
        }
        Text(userEmail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))

        SettingsRow("Appearance", themeMode.title, onShowAppearance)
        SettingsRow(
            "Voice",
            "${voicePreferences.speechRate}× speech rate" + languageSummary(voicePreferences.languageTag),
        ) { showVoice = true }
        SettingsRow(
            "Assistant preferences",
            if (personalization.enabled) "Response style preferences are active." else "Off — SHYLY AI does not apply saved preferences.",
        ) { showPersonalization = true }
        SettingsRow(
            "Memory",
            if (memory.enabled) {
                "Preferred language and ${memory.facts.size} saved fact(s)." +
                    if (memory.facts.size > 12) " The first 12 are included in replies." else ""
            } else "Off — nothing is remembered between conversations.",
        ) { showMemory = true }

        HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Text(
            "Voice runs only while SHYLY is in the foreground. SHYLY never listens in the background.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("Sign out") }
        Spacer(Modifier.height(10.dp))
    }
    if (showVoice) {
        VoiceSettingsSheet(
            voiceController,
            voicePreferences,
            onChanged = { updated ->
                onVoicePreferencesChanged(updated)
                // Keep the two language switches coherent: an explicit
                // speech language also becomes the preferred reply language
                // when memory is on (never silently enables memory).
                if (memory.enabled &&
                    updated.languageTag != voicePreferences.languageTag &&
                    updated.languageTag != memory.preferredLanguageTag
                ) {
                    onMemoryChanged(memory.copy(preferredLanguageTag = updated.languageTag))
                }
            },
        ) { showVoice = false }
    }
    if (showPersonalization) {
        PersonalizationSheet(
            current = personalization,
            onSave = { onPersonalizationChanged(it); showPersonalization = false },
            onClear = { onClearPersonalization(); showPersonalization = false },
            onDismiss = { showPersonalization = false },
        )
    }
    if (showMemory) {
        MemorySheet(
            memory,
            onChanged = { updated ->
                onMemoryChanged(updated)
                // Saving a preferred reply language syncs the speech
                // language to it, so listening, replies and speaking agree.
                if (updated.enabled &&
                    updated.preferredLanguageTag != voicePreferences.languageTag
                ) {
                    val selectedVoice = voiceController.availableVoices
                        .firstOrNull { it.name == voicePreferences.voiceName }
                    val keepVoice = selectedVoice != null &&
                        (updated.preferredLanguageTag.isBlank() ||
                            SpeechLanguageMatcher.matchesLanguage(
                                selectedVoice.languageTag, updated.preferredLanguageTag,
                            ))
                    onVoicePreferencesChanged(
                        voicePreferences.copy(
                            languageTag = updated.preferredLanguageTag,
                            voiceName = if (keepVoice) voicePreferences.voiceName else "",
                        ),
                    )
                }
            },
        ) { showMemory = false }
    }
}

@Composable
private fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.30f),
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f),
        ))),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

private fun languageSummary(tag: String): String {
    if (tag.isBlank()) return ""
    val language = AssistantLanguage.fromTag(tag)
    return if (language == AssistantLanguage.UNKNOWN) "" else " · ${language.displayName}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceSettingsSheet(
    controller: VoiceAssistantController,
    preferences: VoicePreferences,
    onChanged: (VoicePreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    var languageExpanded by remember { mutableStateOf(false) }
    var voiceExpanded by remember { mutableStateOf(false) }
    // Only the languages SHYLY can converse in are selectable; other
    // device-reported languages are reported below for honesty, not offered
    // as choices the reply pipeline cannot honour.
    val languages = SpeechLanguageMatcher.assistantLanguageTags().map { tag ->
        tag to when (tag) {
            "" -> "Auto (match the conversation)"
            else -> AssistantLanguage.fromTag(tag).displayName
        }
    }
    val voices = SpeechLanguageMatcher.assistantVoices(controller.availableVoices)
        .ifEmpty { controller.availableVoices.filter { it.name == preferences.voiceName } }
    val awaitingLanguages = controller.supportedLanguages
    val selectedLanguageLabel = languages.firstOrNull { it.first == preferences.languageTag }?.second
        ?: preferences.languageTag.ifBlank { "Auto (match the conversation)" }
    val ttsSupported = SpeechLanguageMatcher.isLanguageSupported(
        preferences.languageTag,
        voices.map { it.languageTag },
    )
    val recognitionReported = awaitingLanguages.isNotEmpty()
    val recognitionSupported = SpeechLanguageMatcher.isLanguageSupported(
        preferences.languageTag,
        awaitingLanguages,
    )
    val selectedVoice = voices.firstOrNull { it.name == preferences.voiceName }
    val voiceLanguageMismatch = selectedVoice != null && preferences.languageTag.isNotBlank() &&
        !SpeechLanguageMatcher.matchesLanguage(selectedVoice.languageTag, preferences.languageTag)
    val installedVoiceLanguages = voices.map { it.languageTag }.distinct().sorted()
    ShylySheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Voice", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            Text(
                "SHYLY speaks and listens in English, Hindi and Nepali when your device's speech engine provides them. Auto listens in your preferred or last-used language and always reads each reply in the reply's own language. Choosing a language here fixes listening to it and, when Memory is on, also sets your preferred reply language.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            ExposedDropdownMenuBox(expanded = languageExpanded, onExpandedChange = { languageExpanded = it }) {
                OutlinedTextField(
                    value = selectedLanguageLabel,
                    onValueChange = {}, readOnly = true, label = { Text("Speech language") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(languageExpanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(),
                )
                ExposedDropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                    languages.forEach { (tag, label) -> DropdownMenuItem(text = { Text(label) }, onClick = {
                        // A voice chosen for another language must not silently
                        // override the newly selected speech language.
                        val keepVoice = selectedVoice != null &&
                            (tag.isBlank() || SpeechLanguageMatcher.matchesLanguage(selectedVoice.languageTag, tag))
                        onChanged(preferences.copy(
                            languageTag = tag,
                            voiceName = if (keepVoice) preferences.voiceName else "",
                        ))
                        languageExpanded = false
                    }) }
                }
            }
            if (preferences.languageTag.isNotBlank()) {
                if (!ttsSupported) {
                    Text(
                        "Text-to-speech gap: no installed voice matches $selectedLanguageLabel. SHYLY will use the system default voice.",
                        Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (recognitionReported && !recognitionSupported) {
                    Text(
                        "Speech recognition gap: this device did not report support for $selectedLanguageLabel. Voice input may fail or use another language.",
                        Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (recognitionReported) {
                val shown = awaitingLanguages.take(12).joinToString(", ")
                val extra = if (awaitingLanguages.size > 12) " +${awaitingLanguages.size - 12} more" else ""
                Text(
                    "Device-reported recognition languages: $shown$extra",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "This device did not report its speech recognition languages.",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (installedVoiceLanguages.isNotEmpty()) {
                val shown = installedVoiceLanguages.take(12).joinToString(", ")
                val extra = if (installedVoiceLanguages.size > 12) " +${installedVoiceLanguages.size - 12} more" else ""
                Text(
                    "Installed text-to-speech voice languages: $shown$extra",
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (voiceLanguageMismatch) {
                Text(
                    "The selected voice (${selectedVoice.languageTag}) overrides the chosen speech language. Select System voice to follow the language selection.",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(14.dp))
            // Local slider state; persisted once on release instead of a
            // DataStore write per tick.
            var sliderRate by remember(preferences.speechRate) { mutableStateOf(preferences.speechRate) }
            Text("Speech rate · ${"%.1f".format(sliderRate)}×")
            Slider(
                value = sliderRate,
                onValueChange = { sliderRate = it },
                onValueChangeFinished = {
                    if (sliderRate != preferences.speechRate) {
                        onChanged(preferences.copy(speechRate = sliderRate))
                    }
                },
                valueRange = 0.6f..1.6f,
                modifier = Modifier.semantics {
                    contentDescription = "Speech rate"
                    stateDescription = "${"%.1f".format(sliderRate)} times normal speed"
                },
            )
            if (voices.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                ExposedDropdownMenuBox(expanded = voiceExpanded, onExpandedChange = { voiceExpanded = it }) {
                    OutlinedTextField(
                        value = selectedVoice?.label ?: "System voice",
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
            } else {
                Text("Voice choices are provided by the device's speech engine.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PersonalizationSheet(
    current: AssistantPersonalization,
    onSave: (AssistantPersonalization) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(current) { mutableStateOf(current) }
    var confirmClear by remember { mutableStateOf(false) }
    ShylySheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Assistant preferences", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
            Text(
                "Choose what SHYLY AI may remember on this device. Preferences are stored separately for this Firebase account and are off until you opt in.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).toggleable(
                    value = draft.enabled,
                    role = Role.Switch,
                    onValueChange = { draft = draft.copy(enabled = it) },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Use these preferences", style = MaterialTheme.typography.titleSmall)
                    Text("Include them with future AI requests", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = draft.enabled, onCheckedChange = null)
            }
            OutlinedTextField(
                value = draft.preferredName,
                onValueChange = { draft = draft.copy(preferredName = it.take(64)) },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                label = { Text("Name to use (optional)") },
                singleLine = true,
            )
            SheetChoice("Response detail", draft.responseStyle.label, ResponseStyle.entries.map { it.label }) { label ->
                draft = draft.copy(responseStyle = ResponseStyle.entries.first { it.label == label })
            }
            SheetChoice("Learning level", draft.learningLevel.label, LearningLevel.entries.map { it.label }) { label ->
                draft = draft.copy(learningLevel = LearningLevel.entries.first { it.label == label })
            }
            if (draft.enabled) {
                GlassPanel(Modifier.fillMaxWidth().padding(top = 12.dp), contentPadding = PaddingValues(12.dp)) {
                    Text("Included with requests", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(draft.requestGuidance(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                "Do not store passwords or sensitive personal details here. These settings only guide response style; they do not create a private fact memory.",
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { confirmClear = true }) { Text("Delete saved preferences") }
                Button(onClick = { onSave(draft.sanitized()) }) { Text("Save") }
            }
        }
    }
    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete saved preferences?") },
            text = { Text("This clears the personalization settings saved for this account on this device. Chat history is unchanged.") },
            confirmButton = { TextButton(onClick = onClear) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun MemorySheet(
    current: AssistantMemory,
    onChanged: (AssistantMemory) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(current) { mutableStateOf(current) }
    var confirmClear by remember { mutableStateOf(false) }
    var newFactKey by remember { mutableStateOf("") }
    var newFactValue by remember { mutableStateOf("") }
    var editingKey by remember { mutableStateOf<String?>(null) }
    val factError = AssistantMemory.validateFact(draft.facts, newFactKey, newFactValue, editingKey)
    val showFactError = factError != null && (newFactKey.isNotBlank() || newFactValue.isNotBlank())
    fun resetEditor() {
        editingKey = null
        newFactKey = ""
        newFactValue = ""
    }
    ShylySheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Memory", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
            Text(
                "Only what you approve here is remembered. Memory is stored on this device for this account, is separate from your chat history, and can be deleted any time. SHYLY never saves facts silently.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).toggleable(
                    value = draft.enabled,
                    role = Role.Switch,
                    onValueChange = { draft = draft.copy(enabled = it) },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Use memory", style = MaterialTheme.typography.titleSmall)
                    Text("Include the preferred language and facts below with requests", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = draft.enabled, onCheckedChange = null)
            }
            Spacer(Modifier.height(10.dp))
            SheetChoice(
                "Preferred language (replies stay in this language; saving also sets the speech language)",
                when (draft.preferredLanguageTag) {
                    "" -> "Auto (match my message)"
                    else -> AssistantLanguage.fromTag(draft.preferredLanguageTag).displayName
                },
                listOf("", "en", "hi", "ne").map { tag ->
                    when (tag) {
                        "" -> "Auto (match my message)"
                        else -> AssistantLanguage.fromTag(tag).displayName
                    }
                },
            ) { label ->
                val tag = listOf("", "en", "hi", "ne").first { candidate ->
                    val candidateLabel = when (candidate) {
                        "" -> "Auto (match my message)"
                        else -> AssistantLanguage.fromTag(candidate).displayName
                    }
                    candidateLabel == label
                }
                draft = draft.copy(preferredLanguageTag = tag)
            }
            Spacer(Modifier.height(8.dp))
            Text("Saved facts", style = MaterialTheme.typography.titleSmall)
            if (draft.facts.isEmpty()) {
                Text("No facts saved.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                draft.facts.entries.forEach { (key, value) ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(key, style = MaterialTheme.typography.labelLarge)
                            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            editingKey = key
                            newFactKey = key
                            newFactValue = value
                        }) { Text("Edit") }
                        TextButton(onClick = {
                            draft = draft.copy(facts = draft.facts - key)
                            if (editingKey == key) resetEditor()
                        }) { Text("Remove") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (editingKey != null) {
                Text("Editing \"${editingKey}\"", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            OutlinedTextField(
                value = newFactKey,
                onValueChange = { newFactKey = it.take(80) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (editingKey == null) "Fact name (e.g. City)" else "Fact name to save as") },
                singleLine = true,
                isError = showFactError,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = newFactValue,
                onValueChange = { newFactValue = it.take(480) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("What should SHYLY remember?") },
                singleLine = true,
                isError = showFactError,
            )
            if (showFactError) {
                Text(
                    factError.orEmpty(),
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    enabled = factError == null && newFactKey.isNotBlank() && newFactValue.isNotBlank(),
                    onClick = {
                        draft = draft.withFact(newFactKey, newFactValue, editingKey)
                        resetEditor()
                    },
                ) { Text(if (editingKey == null) "Add fact" else "Save fact") }
                if (editingKey != null) {
                    TextButton(onClick = { resetEditor() }) { Text("Cancel edit") }
                }
            }
            Text(
                "Do not save passwords or sensitive personal details. Conversation context is kept separately and is not part of this memory.",
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { confirmClear = true }) { Text("Delete all memory") }
                Button(onClick = { onChanged(draft.sanitized()); onDismiss() }) { Text("Save") }
            }
        }
    }
    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete all memory?") },
            text = { Text("This removes your preferred language and every saved fact for this account on this device. Chat history is unchanged.") },
            confirmButton = {
                TextButton(onClick = {
                    onChanged(AssistantMemory())
                    draft = AssistantMemory()
                    resetEditor()
                    confirmClear = false
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun SheetChoice(title: String, selected: String, choices: List<String>, onSelected: (String) -> Unit) {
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
private fun MicGlyph(active: Boolean) {
    val color = if (active) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * sx, y * sy)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.9f * sx, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        drawRoundRect(color, topLeft = p(9f, 3f), size = androidx.compose.ui.geometry.Size(6f * sx, 11f * sy), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * sx), style = stroke)
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(6f * sx, 11f * sy); cubicTo(6f * sx, 20f * sy, 18f * sx, 20f * sy, 18f * sx, 11f * sy)
            moveTo(12f * sx, 20f * sy); lineTo(12f * sx, 23f * sy); moveTo(9f * sx, 23f * sy); lineTo(15f * sx, 23f * sy)
        }
        drawPath(path, color, style = stroke)
    }
}

private fun greetingForHour(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning,"
    in 12..16 -> "Good afternoon,"
    in 17..21 -> "Good evening,"
    else -> "Hello,"
}

private fun displayNameFromEmail(email: String): String =
    email.substringBefore('@').substringBefore('.').ifBlank { "there" }
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

private fun formatConversationTime(time: Long): String {
    val dateTime = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val pattern = if (dateTime.toLocalDate() == today) "h:mm a" else "MMM d, h:mm a"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(dateTime)
}

private fun formatMessageTime(time: Long): String = DateTimeFormatter
    .ofPattern("h:mm a", Locale.getDefault())
    .format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
