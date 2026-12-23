package ai.shyly.assistant.ui.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi as LayoutExperimentalApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import kotlin.math.roundToInt

/**
 * THE SHYLY AI screen. One assistant, one orb, one conversation.
 *
 * Voice is primary: tapping the orb (or the mic button) starts a voice turn
 * inline — no dialog. Text input lives in a quiet bar at the bottom and the
 * conversation flows beneath the orb without dominating it. History and
 * settings are secondary glass sheets, never separate destinations.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, LayoutExperimentalApi::class)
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
    fun sendPrompt(raw: String) {
        val prompt = raw.trim()
        if (prompt.isEmpty() || uiState.isStreaming || uiState.voiceState == VoiceState.PROCESSING) return
        voiceController.onTypedTurnStarted()
        onSend(prompt)
        draft = ""
    }

    fun sendTyped() = sendPrompt(draft)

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

    val reducedMotion = rememberReducedMotion()
    val imeVisible = WindowInsets.isImeVisible
    val voiceActive = uiState.voiceState == VoiceState.LISTENING ||
        uiState.voiceState == VoiceState.SPEAKING ||
        uiState.voiceState == VoiceState.PAUSED ||
        uiState.voiceState == VoiceState.PROCESSING
    // The orb is the identity when the conversation is young or voice is
    // live, and politely compacts as the conversation (or keyboard) takes
    // the stage. Springy normally; instant under reduced motion.
    val orbSize by animateDpAsState(
        targetValue = orbTargetSizeDp(messages.size, imeVisible, voiceActive).dp,
        animationSpec = if (reducedMotion) tween(0) else spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "orb size",
    )
    var entered by remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { entered = true }
    // Elapsed listening time for the composer indicator.
    var listeningSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(uiState.voiceState) {
        listeningSeconds = 0
        if (uiState.voiceState == VoiceState.LISTENING) {
            val startedAt = System.currentTimeMillis()
            while (true) {
                kotlinx.coroutines.delay(500)
                listeningSeconds = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
            }
        }
    }
    val statusLabel = assistantStatusLabel(uiState, displayEmotion)
    val statusColor = when (displayEmotion) {
        OrbEmotion.ERROR -> MaterialTheme.colorScheme.error
        OrbEmotion.LISTENING, OrbEmotion.SPEAKING, OrbEmotion.HAPPY, OrbEmotion.ACTING ->
            MaterialTheme.colorScheme.tertiary
        OrbEmotion.THINKING -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        // Floating translucent header: brand left, compact glass controls right.
        AnimatedVisibility(
            visible = entered,
            enter = fadeIn(tween(420)) + slideInVertically(tween(420, easing = FastOutSlowInEasing)) { -it / 2 },
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.66f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                        ),
                    ),
                ),
                shadowElevation = 8.dp,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShylyBrandLockup(compact = true)
                    Spacer(Modifier.weight(1f))
                    HeaderGlassControl(
                        label = "History",
                        contentDescription = "Open conversation history",
                        glyph = HeaderGlyph.HISTORY,
                        onClick = { showHistory = true },
                    )
                    Spacer(Modifier.width(8.dp))
                    HeaderGlassControl(
                        label = "Settings",
                        contentDescription = "Open settings",
                        glyph = HeaderGlyph.SETTINGS,
                        onClick = { showSettings = true },
                    )
                }
            }
        }

        // Central environment: ambient light, the orb, and live status.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val glowColor by animateColorAsState(
                targetValue = when (displayEmotion) {
                    OrbEmotion.ERROR -> MaterialTheme.colorScheme.error
                    OrbEmotion.LISTENING, OrbEmotion.SPEAKING -> MaterialTheme.colorScheme.tertiary
                    OrbEmotion.THINKING, OrbEmotion.ACTING -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                },
                animationSpec = tween(if (reducedMotion) 0 else 600),
                label = "ambient glow",
            )
            // Ambient light behind the orb; drawn beyond the canvas bounds
            // so it never inflates the layout.
            Canvas(Modifier.size(orbSize).clearAndSetSemantics { }) {
                val radius = size.minDimension * 0.82f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = if (voiceActive) 0.26f else 0.16f),
                            glowColor.copy(alpha = 0.05f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                )
            }
            ShylyOrb(
                emotion = displayEmotion,
                modifier = Modifier
                    .size(orbSize)
                    .clickable(
                        onClickLabel = voiceTapLabel(uiState.voiceState),
                        role = Role.Button,
                    ) { toggleVoice() }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Assistant orb. ${voiceTapLabel(uiState.voiceState)}."
                    },
                audioLevel = uiState.audioLevel,
            )
        }
        // Dynamic status pill, driven by real voice/streaming/tool state.
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.30f)),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    StatusDot(color = statusColor, pulsing = voiceActive || uiState.isStreaming, reducedMotion = reducedMotion)
                    Text(
                        statusLabel,
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelLarge,
                        color = statusColor,
                    )
                }
            }
        }
        // The bubble already shows a message note; don't repeat it here.
        if (uiState.lastError.isNotBlank() && uiState.lastError != lastMessage?.note) {
            Text(
                uiState.lastError,
                Modifier.fillMaxWidth().padding(top = 4.dp, start = 24.dp, end = 24.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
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

        // Conversation: flows under the orb, never a separate screen.
        if (messages.isEmpty()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 28.dp, vertical = 10.dp),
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
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Tap the orb or type below. You can speak English, Hindi or Nepali.",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SUGGESTED_PROMPTS.forEach { prompt ->
                        SuggestionChip(
                            prompt = prompt,
                            enabled = !uiState.isStreaming && uiState.voiceState != VoiceState.PROCESSING,
                            onClick = { sendPrompt(prompt) },
                        )
                    }
                }
            }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
            ) {
                items(messages.asReversed(), key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        reducedMotion = reducedMotion,
                        onRetry = if (message.status == Status.INTERRUPTED) onRetry else null,
                        // Repeat is wired only for the reply the voice layer
                        // currently holds; older replies get copy only.
                        onRepeat = if (
                            message.role == "assistant" &&
                            message.status != Status.STREAMING &&
                            message.content.isNotBlank() &&
                            message.content == uiState.responseText
                        ) {
                            { voiceController.playResponse() }
                        } else {
                            null
                        },
                    )
                }
            }
        }

        Composer(
            draft = draft,
            onDraftChange = { draft = it.take(MAX_DRAFT_CHARS) },
            uiState = uiState,
            listeningSeconds = listeningSeconds,
            reducedMotion = reducedMotion,
            onSend = { sendTyped() },
            onStop = onStop,
            onToggleVoice = { toggleVoice() },
            voiceController = voiceController,
        )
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

internal const val MAX_DRAFT_CHARS = 12_000

/** Starter prompts in the three languages SHYLY converses in. */
internal val SUGGESTED_PROMPTS = listOf(
    "Plan my day in three priorities",
    "आजको मौसम कस्तो छ?",
    "मुझे Hindi में एक छोटा अभ्यास दो",
    "Explain AI in simple words",
    "नेपालीमा एउटा छोटो कविता सुनाऊ",
    "Remind me to drink water at 6 pm",
)

/**
 * Orb diameter for the current stage: large for an empty conversation or a
 * live voice turn, compact once the conversation is long or the keyboard
 * owns the lower half of the screen.
 */
internal fun orbTargetSizeDp(messageCount: Int, imeVisible: Boolean, voiceActive: Boolean): Int = when {
    imeVisible -> 92
    messageCount >= 6 && !voiceActive -> 104
    messageCount == 0 || voiceActive -> 208
    messageCount >= 3 -> 132
    else -> 156
}

/** Short, honest status word for the pill under the orb. */
internal fun assistantStatusLabel(uiState: AssistantUiState, emotion: OrbEmotion): String {
    val activity = uiState.toolActivity
    return when {
    uiState.voiceState == VoiceState.PAUSED -> "Paused"
    activity != null -> OrbStateResolver.toolActivityText(activity)
    uiState.voiceState == VoiceState.LISTENING -> "Listening"
    uiState.voiceState == VoiceState.PROCESSING || uiState.isStreaming -> "Thinking"
    uiState.voiceState == VoiceState.SPEAKING -> "Speaking"
    uiState.voiceState == VoiceState.ERROR || emotion == OrbEmotion.ERROR -> "Needs attention"
    emotion == OrbEmotion.IDLE -> "Ready when you are"
    else -> orbStatusText(emotion)
    }
}

internal fun formatElapsed(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(safe / 60, safe % 60)
}

internal fun matchesHistoryQuery(title: String, query: String): Boolean {
    val needle = query.trim()
    return needle.isEmpty() || title.contains(needle, ignoreCase = true)
}

/** Same reduced-motion signal the orb honours (animator duration scale 0). */
@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

private enum class HeaderGlyph { HISTORY, SETTINGS }

@Composable
private fun HeaderGlassControl(
    label: String,
    contentDescription: String,
    glyph: HeaderGlyph,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) { this.contentDescription = contentDescription },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HeaderGlyphIcon(glyph, MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun HeaderGlyphIcon(glyph: HeaderGlyph, color: Color) {
    Canvas(Modifier.size(18.dp).clearAndSetSemantics { }) {
        val stroke = Stroke(width = size.minDimension * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            HeaderGlyph.HISTORY -> {
                // Clock face with hands: conversation history.
                drawCircle(color, radius = size.minDimension * 0.38f, style = stroke)
                drawLine(color, center, Offset(center.x, center.y - size.minDimension * 0.24f), stroke.width, StrokeCap.Round)
                drawLine(color, center, Offset(center.x + size.minDimension * 0.20f, center.y + size.minDimension * 0.10f), stroke.width, StrokeCap.Round)
            }
            HeaderGlyph.SETTINGS -> {
                // Two sliders: settings.
                val left = size.width * 0.16f
                val right = size.width * 0.84f
                listOf(0.34f to 0.62f, 0.66f to 0.38f).forEach { (yFraction, knobFraction) ->
                    val y = size.height * yFraction
                    drawLine(color, Offset(left, y), Offset(right, y), stroke.width, StrokeCap.Round)
                    drawCircle(color, radius = size.minDimension * 0.11f, center = Offset(size.width * knobFraction, y))
                }
            }
        }
    }
}

@Composable
private fun StatusDot(color: Color, pulsing: Boolean, reducedMotion: Boolean) {
    val transition = rememberInfiniteTransition(label = "status pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "status dot alpha",
    )
    val alpha = if (pulsing && !reducedMotion) pulseAlpha else 1f
    Box(
        Modifier.size(8.dp).alpha(alpha).background(color, CircleShape)
            .clearAndSetSemantics { },
    )
}

@Composable
private fun SuggestionChip(prompt: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Ask: $prompt" },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (enabled) 0.72f else 0.40f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                ),
            ),
        ),
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(prompt, style = MaterialTheme.typography.bodyMedium)
            Text(
                "›",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

/**
 * Floating glass composer: input, mic and send/stop share one surface.
 * Listening shows a pulsing dot, elapsed time and live level bars; the
 * border lights up on focus; the character counter appears only near the cap.
 */
@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    uiState: AssistantUiState,
    listeningSeconds: Int,
    reducedMotion: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onToggleVoice: () -> Unit,
    voiceController: VoiceAssistantController,
) {
    var focused by remember { mutableStateOf(false) }
    val listening = uiState.voiceState == VoiceState.LISTENING
    val borderColor by animateColorAsState(
        targetValue = when {
            listening -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
            focused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        animationSpec = tween(if (reducedMotion) 0 else 220),
        label = "composer border",
    )
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(if (focused || listening) 1.5.dp else 1.dp, borderColor),
        shadowElevation = 12.dp,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (listening) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusDot(MaterialTheme.colorScheme.error, pulsing = true, reducedMotion = reducedMotion)
                    Text(
                        "Listening · ${formatElapsed(listeningSeconds)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.weight(1f))
                    LevelBars(level = uiState.audioLevel)
                }
            } else if (uiState.voiceState == VoiceState.SPEAKING || uiState.voiceState == VoiceState.PAUSED) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusDot(
                        MaterialTheme.colorScheme.tertiary,
                        pulsing = uiState.voiceState == VoiceState.SPEAKING,
                        reducedMotion = reducedMotion,
                    )
                    Text(
                        if (uiState.voiceState == VoiceState.PAUSED) "Paused" else "Speaking",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    Spacer(Modifier.weight(1f))
                    LevelBars(level = uiState.audioLevel)
                }
            }
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f).testTag("assistant-draft")
                        .onFocusChanged { focused = it.isFocused },
                    placeholder = { Text("Ask or tell SHYLY…") },
                    maxLines = 5,
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                )
                val micActive = listening
                Surface(
                    onClick = onToggleVoice,
                    enabled = !uiState.isStreaming,
                    modifier = Modifier.size(48.dp).semantics(mergeDescendants = true) {
                        contentDescription = voiceTapLabel(uiState.voiceState)
                    },
                    shape = CircleShape,
                    color = when {
                        micActive -> MaterialTheme.colorScheme.errorContainer
                        uiState.isStreaming -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    },
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Box(contentAlignment = Alignment.Center) { MicGlyph(active = micActive) }
                }
                if (uiState.isStreaming) {
                    Button(
                        onClick = onStop,
                        modifier = Modifier.sizeIn(minWidth = 64.dp, minHeight = 48.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) { Text("Stop") }
                } else {
                    val canSend = draft.isNotBlank() && uiState.voiceState != VoiceState.PROCESSING
                    Button(
                        enabled = canSend,
                        onClick = onSend,
                        modifier = Modifier.sizeIn(minWidth = 64.dp, minHeight = 48.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) { Text("Send") }
                }
            }
            if (draft.length > MAX_DRAFT_CHARS - 2_000) {
                Text(
                    "${draft.length} / $MAX_DRAFT_CHARS characters",
                    Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (draft.length >= MAX_DRAFT_CHARS) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.End,
                )
            }
            // Voice-turn controls while SHYLY is speaking (interruptible by design).
            if (uiState.voiceState == VoiceState.SPEAKING || uiState.voiceState == VoiceState.PAUSED) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    if (uiState.voiceState == VoiceState.SPEAKING) {
                        OutlinedButton(onClick = voiceController::pauseSpeech, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pause") }
                    } else {
                        OutlinedButton(onClick = voiceController::resumeSpeech, modifier = Modifier.heightIn(min = 48.dp)) { Text("Resume") }
                    }
                    OutlinedButton(onClick = voiceController::stopSpeech, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop speaking") }
                    if (uiState.responseText.isNotBlank()) {
                        OutlinedButton(onClick = voiceController::playResponse, modifier = Modifier.heightIn(min = 48.dp)) { Text("Repeat") }
                    }
                }
            } else if (uiState.voiceState == VoiceState.IDLE && uiState.responseText.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    OutlinedButton(onClick = voiceController::playResponse, modifier = Modifier.heightIn(min = 48.dp)) { Text("Repeat last reply") }
                }
            }
            if (listening) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    OutlinedButton(onClick = voiceController::cancelListening, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
                    Button(onClick = voiceController::stopListening, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
                }
            }
        }
    }
}

/** Five bars scaled by the real microphone/TTS level (0..1). */
@Composable
private fun LevelBars(level: Float) {
    val clamped = level.coerceIn(0f, 1f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clearAndSetSemantics { },
    ) {
        listOf(0.35f, 0.65f, 1f, 0.65f, 0.35f).forEach { weight ->
            val height = (5 + (13 * clamped * weight)).dp
            Box(
                Modifier.width(3.dp).height(height)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f + 0.55f * clamped), CircleShape),
            )
        }
    }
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
private fun MessageBubble(
    message: Message,
    reducedMotion: Boolean,
    onRetry: (() -> Unit)?,
    onRepeat: (() -> Unit)?,
) {
    val user = message.role == "user"
    // Entrance only for genuinely new messages, so scrolling back through
    // history does not replay animations; instant under reduced motion.
    val entrance = remember(message.id) {
        Animatable(
            if (reducedMotion || System.currentTimeMillis() - message.createdAt > 4_000) 1f else 0f,
        )
    }
    LaunchedEffect(message.id) {
        if (entrance.value < 1f) {
            entrance.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
        }
    }
    val entranceModifier = Modifier
        .alpha(entrance.value)
        .offset { IntOffset(0, ((1f - entrance.value) * 14).roundToInt()) }

    if (user) {
        Row(
            Modifier.fillMaxWidth().then(entranceModifier),
            horizontalArrangement = Arrangement.End,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.86f),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                // Asymmetric radii: the tight corner points back to the sender.
                shape = RoundedCornerShape(
                    topStart = 24.dp, topEnd = 24.dp, bottomEnd = 6.dp, bottomStart = 24.dp,
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                shadowElevation = 4.dp,
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "You",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            formatMessageTime(message.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (message.content.isNotEmpty()) {
                        MarkdownContent(message.content, Modifier.padding(top = 4.dp))
                    }
                    MessageStatusRows(message, onRetry, reducedMotion)
                }
            }
        }
        return
    }

    // Assistant: typographic, no big card — a small brand marker and text.
    Row(
        Modifier.fillMaxWidth().then(entranceModifier),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrandMarker()
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "SHYLY AI",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Text(
                    formatMessageTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (message.content.isNotEmpty()) {
                MarkdownContent(
                    message.content,
                    Modifier.padding(top = 4.dp),
                    bodyStyle = MaterialTheme.typography.bodyLarge,
                )
            }
            MessageStatusRows(message, onRetry, reducedMotion)
            if (message.content.isNotBlank() && message.status != Status.STREAMING) {
                Row(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CopyResponseButton(message.content)
                    if (onRepeat != null) {
                        Surface(
                            onClick = onRepeat,
                            modifier = Modifier.heightIn(min = 48.dp)
                                .semantics(mergeDescendants = true) { contentDescription = "Repeat this reply aloud" },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RepeatGlyph(MaterialTheme.colorScheme.primary)
                                Text("Repeat", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Small gradient orb marker identifying assistant messages. */
@Composable
private fun BrandMarker() {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.size(28.dp).padding(top = 2.dp).clearAndSetSemantics { }) {
        drawCircle(
            brush = Brush.linearGradient(listOf(tertiary, primary, secondary)),
            radius = size.minDimension / 2f,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = size.minDimension * 0.13f,
            center = Offset(size.width * 0.36f, size.height * 0.32f),
        )
    }
}

@Composable
private fun RepeatGlyph(color: Color) {
    Canvas(Modifier.size(16.dp).clearAndSetSemantics { }) {
        val stroke = Stroke(width = size.minDimension * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Circular arrow: arc plus arrowhead.
        drawArc(
            color = color,
            startAngle = -40f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(size.width * 0.14f, size.height * 0.14f),
            size = Size(size.width * 0.72f, size.height * 0.72f),
            style = stroke,
        )
        val tip = Offset(size.width * 0.82f, size.height * 0.30f)
        drawPath(
            Path().apply {
                moveTo(tip.x - size.width * 0.30f, tip.y - size.height * 0.04f)
                lineTo(tip.x, tip.y)
                lineTo(tip.x - size.width * 0.04f, tip.y + size.height * 0.30f)
            },
            color,
            style = stroke,
        )
    }
}

/** Streaming indicator and compact interrupted/error row with Retry. */
@Composable
private fun MessageStatusRows(message: Message, onRetry: (() -> Unit)?, reducedMotion: Boolean) {
    if (message.status == Status.STREAMING) {
        Row(
            Modifier.padding(top = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StreamingDots(reducedMotion)
            Text(
                if (message.content.isBlank()) "SHYLY AI is thinking…" else "Writing…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    if (message.status == Status.INTERRUPTED) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.30f)),
        ) {
            Row(
                Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(20.dp).background(MaterialTheme.colorScheme.error, CircleShape)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "!",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onError,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    message.note.ifBlank { "Response stopped. You can retry." },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (message.note.isNotBlank()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                )
                if (onRetry != null) {
                    TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Retry") }
                }
            }
        }
    }
}

@Composable
private fun StreamingDots(reducedMotion: Boolean) {
    val transition = rememberInfiniteTransition(label = "streaming dots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(1050, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "streaming dot phase",
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clearAndSetSemantics { },
    ) {
        repeat(3) { index ->
            val active = !reducedMotion && (phase.toInt() % 3) == index
            Box(
                Modifier.size(if (active) 8.dp else 6.dp)
                    .alpha(if (reducedMotion || active) 1f else 0.35f)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
        }
    }
}

@Composable
private fun SheetSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title.uppercase(Locale.getDefault()),
        modifier = modifier.padding(top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.tertiary,
        fontWeight = FontWeight.SemiBold,
    )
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
    var query by rememberSaveable { mutableStateOf("") }
    val visible = remember(conversations, query) {
        conversations.filter { matchesHistoryQuery(it.title, query) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Conversations", style = MaterialTheme.typography.titleLarge)
                Text(
                    activeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(onClick = onNew, modifier = Modifier.heightIn(min = 48.dp)) { Text("New") }
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
        }
        if (conversations.isNotEmpty()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    .semantics { contentDescription = "Search conversations" },
                placeholder = { Text("Search conversations") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        TextButton(onClick = { query = "" }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Clear")
                        }
                    }
                } else {
                    null
                },
            )
        }
        when {
            conversations.isEmpty() -> Text(
                "Your saved conversations will appear here.",
                Modifier.padding(vertical = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            visible.isEmpty() -> Text(
                "No conversations match “${query.trim()}”.",
                Modifier.padding(vertical = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                SheetSectionHeader(
                    if (query.isBlank()) "Recent · ${visible.size}" else "Results · ${visible.size}",
                )
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    visible.forEach { conversation ->
                        HistoryRow(conversation, onOpen, onRename, onDelete)
                    }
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Open conversation ${conversation.title}" },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Gradient initial marker, purely decorative.
            Box(
                Modifier.size(38.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f),
                            ),
                        ),
                        CircleShape,
                    )
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    conversation.title.trim().firstOrNull()?.uppercase() ?: "S",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    conversation.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatConversationTime(conversation.updatedAt),
                    Modifier.padding(top = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp).semantics(mergeDescendants = true) {
                        contentDescription = "More options for ${conversation.title}"
                    },
                ) {
                    Text("•••", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
        }
        SheetSectionHeader("Account")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f)),
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(38.dp)
                        .background(
                            Brush.linearGradient(
                                listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary),
                            ),
                            CircleShape,
                        )
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        userEmail.trim().firstOrNull()?.uppercase() ?: "S",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        userEmail,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Signed in",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        SheetSectionHeader("Assistant")
        SettingsRow("Appearance", themeMode.title, SettingsGlyph.APPEARANCE, onShowAppearance)
        SettingsRow(
            "Voice",
            "${voicePreferences.speechRate}× speech rate" + languageSummary(voicePreferences.languageTag),
            SettingsGlyph.VOICE,
        ) { showVoice = true }
        SettingsRow(
            "Assistant preferences",
            if (personalization.enabled) "Response style preferences are active." else "Off — SHYLY AI does not apply saved preferences.",
            SettingsGlyph.PREFERENCES,
        ) { showPersonalization = true }
        SettingsRow(
            "Memory",
            if (memory.enabled) {
                "Preferred language and ${memory.facts.size} saved fact(s)." +
                    if (memory.facts.size > 12) " The first 12 are included in replies." else ""
            } else "Off — nothing is remembered between conversations.",
            SettingsGlyph.MEMORY,
        ) { showMemory = true }

        SheetSectionHeader("Privacy")
        HorizontalDivider(Modifier.padding(bottom = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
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

private enum class SettingsGlyph { APPEARANCE, VOICE, PREFERENCES, MEMORY }

@Composable
private fun SettingsRow(title: String, subtitle: String, glyph: SettingsGlyph, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp).heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$title. $subtitle" },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.30f),
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f),
        ))),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.70f), CircleShape)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                SettingsGlyphIcon(glyph, MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "›",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

@Composable
private fun SettingsGlyphIcon(glyph: SettingsGlyph, color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = Stroke(width = size.minDimension * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            SettingsGlyph.APPEARANCE -> {
                // Half-filled circle: light/dark appearance.
                drawCircle(color, radius = size.minDimension * 0.38f, style = stroke)
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(size.width * 0.12f, size.height * 0.12f),
                    size = Size(size.width * 0.76f, size.height * 0.76f),
                )
            }
            SettingsGlyph.VOICE -> {
                // Waveform bars.
                listOf(0.30f, 0.62f, 0.92f, 0.62f, 0.30f).forEachIndexed { index, fraction ->
                    val x = size.width * (0.18f + index * 0.16f)
                    val half = size.height * fraction / 2f
                    drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), stroke.width * 1.4f, StrokeCap.Round)
                }
            }
            SettingsGlyph.PREFERENCES -> {
                // Sliders.
                listOf(0.32f to 0.66f, 0.68f to 0.36f).forEach { (yFraction, knobFraction) ->
                    val y = size.height * yFraction
                    drawLine(color, Offset(size.width * 0.14f, y), Offset(size.width * 0.86f, y), stroke.width, StrokeCap.Round)
                    drawCircle(color, radius = size.minDimension * 0.11f, center = Offset(size.width * knobFraction, y))
                }
            }
            SettingsGlyph.MEMORY -> {
                // Sparkle over a dot grid: remembered facts.
                val path = Path().apply {
                    moveTo(center.x, size.height * 0.10f)
                    quadraticBezierTo(center.x, center.y, size.width * 0.90f, center.y)
                    quadraticBezierTo(center.x, center.y, center.x, size.height * 0.90f)
                    quadraticBezierTo(center.x, center.y, size.width * 0.10f, center.y)
                    quadraticBezierTo(center.x, center.y, center.x, size.height * 0.10f)
                }
                drawPath(path, color, style = stroke)
            }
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
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
            }
            Text(
                "SHYLY speaks and listens in English, Hindi, Nepali and Bhojpuri when your device's speech engine provides them (Bhojpuri replies may use a Hindi voice if no Bhojpuri voice is installed). Auto listens in your preferred or last-used language and always reads each reply in the reply's own language. Choosing a language here fixes listening to it and, when Memory is on, also sets your preferred reply language.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SheetSectionHeader("Language")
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
            SheetSectionHeader("Speech")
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
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
            Text(
                "Choose what SHYLY AI may remember on this device. Preferences are stored separately for this Firebase account and are off until you opt in.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 56.dp).toggleable(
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
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
            Text(
                "Only what you approve here is remembered. Memory is stored on this device for this account, is separate from your chat history, and can be deleted any time. SHYLY never saves facts silently.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 56.dp).toggleable(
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
                listOf("", "en", "hi", "ne", "bho").map { tag ->
                    when (tag) {
                        "" -> "Auto (match my message)"
                        else -> AssistantLanguage.fromTag(tag).displayName
                    }
                },
            ) { label ->
                val tag = listOf("", "en", "hi", "ne", "bho").first { candidate ->
                    val candidateLabel = when (candidate) {
                        "" -> "Auto (match my message)"
                        else -> AssistantLanguage.fromTag(candidate).displayName
                    }
                    candidateLabel == label
                }
                draft = draft.copy(preferredLanguageTag = tag)
            }
            SheetSectionHeader("Saved facts")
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
        Box(Modifier.padding(top = 6.dp)) {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) {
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
