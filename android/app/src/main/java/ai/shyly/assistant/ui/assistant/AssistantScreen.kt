package ai.shyly.assistant.ui.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.language.AssistantLanguage
import ai.shyly.assistant.ui.components.ShylySheet
import ai.shyly.assistant.ui.orb.LiveOrb
import ai.shyly.assistant.ui.orb.OrbSounds
import ai.shyly.assistant.ui.orb.toMascotMood
import ai.shyly.assistant.ui.settings.AppearanceDialog
import ai.shyly.assistant.voice.VoiceAssistantController
import ai.shyly.assistant.voice.VoiceSettings
import ai.shyly.assistant.voice.VoiceState
import java.time.LocalTime
import java.util.Locale

/**
 * THE SHYLY AI screen. One assistant, one orb, one conversation.
 *
 * Voice is primary: the orb and the prominent mic button start a voice
 * turn inline — no dialog. The latest exchange is captioned under the
 * orb, the full transcript lives in a sheet, and text input is a single
 * floating glass composer. History and settings are icon-opened sheets,
 * never separate destinations. Layout pieces live in Header.kt,
 * Captions.kt, Composer.kt and Sheets.kt; pure decisions in
 * AssistantLogic.kt.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    var draft by rememberSaveable { mutableStateOf("") }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    var showTranscript by rememberSaveable { mutableStateOf(false) }

    // Reduced motion: the system animator scale at 0 means the user asked
    // for it, so entrance/caption/composer motion becomes instant.
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micGranted = granted
        // This callback runs before onResume after the permission dialog;
        // the controller defers the start until the host resumes instead of
        // silently dropping the first-ever granted tap.
        if (granted) startListening(voiceController, voicePreferences, uiState)
        else voiceController.microphonePermissionDenied()
    }

    fun beginListening() {
        micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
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

    // One send rule for keyboard, button and suggestion chips alike: a
    // typed turn interrupts listening/speaking deliberately and clears
    // any stale voice error.
    fun sendTyped() {
        val prompt = draft.trim()
        if (prompt.isEmpty() || uiState.isStreaming ||
            uiState.voiceState == VoiceState.PROCESSING
        ) {
            return
        }
        voiceController.onTypedTurnStarted()
        onSend(prompt)
        draft = ""
    }

    fun sendSuggestion(prompt: String) {
        if (uiState.isStreaming || uiState.voiceState == VoiceState.PROCESSING) return
        voiceController.onTypedTurnStarted()
        onSend(prompt)
    }

    LaunchedEffect(voicePreferences) {
        voiceController.updateSettings(
            VoiceSettings(
                voicePreferences.languageTag,
                voicePreferences.speechRate,
                voicePreferences.voiceName,
            ),
        )
    }

    val lastMessage = messages.lastOrNull()

    // Completion emotions expire and never trigger on the user's own text
    // or on an old reply seen when opening a saved conversation.
    var expressiveMessageId by remember { mutableStateOf<String?>(null) }
    var expressiveExpired by remember { mutableStateOf(false) }
    var sawStreamingId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastMessage?.id, lastMessage?.status) {
        val message = lastMessage ?: return@LaunchedEffect
        if (message.status == Status.STREAMING) sawStreamingId = message.id
        if (message.status == Status.COMPLETE && message.role == "assistant") {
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

    // Caption auto-scroll: follow streaming only while the reader is near
    // the bottom; scrolling up to read must not be hijacked.
    val captionScroll = rememberScrollState()
    var followCaption by remember { mutableStateOf(true) }
    LaunchedEffect(captionScroll) {
        snapshotFlow {
            captionScroll.isScrollInProgress to
                (captionScroll.maxValue - captionScroll.value)
        }.collect { (dragging, distanceFromBottom) ->
            if (dragging) followCaption = distanceFromBottom < 240
        }
    }
    LaunchedEffect(messages.size, lastMessage?.content?.length, uiState.partialTranscript.length) {
        if (lastMessage?.role == "user") followCaption = true
        if (followCaption && captionScroll.maxValue in 1 until Int.MAX_VALUE) {
            if (lastMessage?.status == Status.STREAMING) {
                captionScroll.scrollTo(captionScroll.maxValue)
            } else {
                captionScroll.animateScrollTo(captionScroll.maxValue)
            }
        }
    }

    // Entrance: header, orb and composer settle in with one spring.
    val entrance = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            entrance.snapTo(1f)
        } else if (entrance.value < 1f) {
            entrance.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    val exchange = selectCaptionExchange(messages)
    val distinctError = uiState.lastError.takeIf {
        it.isNotBlank() && it != lastMessage?.note
    }
    val hasError = uiState.lastError.isNotBlank() || storageError.isNotBlank()
    val retryKind = errorRetryKind(lastMessage, uiState.voiceState)
    val canRepeatCaption = exchange.assistant != null &&
        uiState.responseText.isNotBlank() &&
        uiState.voiceState in listOf(VoiceState.IDLE, VoiceState.SPEAKING, VoiceState.PAUSED)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }
        val keyboardVisible = imeBottomDp > 0.dp
        val availableHeightDp = (maxHeight - imeBottomDp).value.toInt()
        val voiceActive = uiState.voiceState != VoiceState.IDLE &&
            uiState.voiceState != VoiceState.ERROR
        val orbTarget = orbSizeDp(
            messageCount = messages.size,
            keyboardVisible = keyboardVisible,
            voiceActive = voiceActive,
            availableHeightDp = availableHeightDp,
        ).dp
        val orbSize by animateDpAsState(
            targetValue = orbTarget,
            animationSpec = if (reducedMotion) {
                spring(stiffness = Spring.StiffnessHigh)
            } else {
                spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                )
            },
            label = "orb size",
        )

        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            AssistantHeader(
                emotion = displayEmotion,
                audioLevel = uiState.audioLevel,
                onHistory = { showHistory = true },
                onSettings = { showSettings = true },
                modifier = Modifier.graphicsLayer {
                    alpha = entrance.value
                    translationY = (1f - entrance.value) * -12.dp.toPx()
                },
            )

            // The orb: the identity. Tapping it toggles voice.
            Box(
                Modifier.fillMaxWidth().graphicsLayer {
                    alpha = entrance.value
                    val scale = 0.92f + entrance.value * 0.08f
                    scaleX = scale
                    scaleY = scale
                },
                contentAlignment = Alignment.Center,
            ) {
                LiveOrb(
                    mood = displayEmotion.toMascotMood(),
                    modifier = Modifier
                        .size(orbSize)
                        .clickable(
                            onClickLabel = voiceTapLabel(uiState.voiceState),
                            role = Role.Button,
                        ) { OrbSounds.click(); toggleVoice() }
                        .semantics {
                            contentDescription =
                                "Assistant orb. ${voiceTapLabel(uiState.voiceState)}."
                        },
                    audioLevel = uiState.audioLevel,
                    reducedMotion = reducedMotion,
                )
            }
            Text(
                statusLabel(
                    emotion = displayEmotion,
                    voiceState = uiState.voiceState,
                    toolActivityText = uiState.toolActivity?.let(
                        OrbStateResolver::toolActivityText,
                    ),
                    hasError = hasError,
                ),
                Modifier.fillMaxWidth().padding(top = 2.dp, start = 24.dp, end = 24.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    hasError || displayEmotion == OrbEmotion.ERROR ->
                        MaterialTheme.colorScheme.onSurfaceVariant
                    displayEmotion == OrbEmotion.LISTENING ||
                        displayEmotion == OrbEmotion.SPEAKING ||
                        displayEmotion == OrbEmotion.HAPPY ||
                        displayEmotion == OrbEmotion.ACTING ->
                        MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            AgentStepCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp))

            // One small error line with Retry; the caption already shows a
            // message note, so that text is never repeated here.
            AnimatedVisibility(
                visible = distinctError != null,
                enter = if (reducedMotion) fadeIn() else fadeIn() + expandVertically(),
                exit = if (reducedMotion) fadeOut() else fadeOut() + shrinkVertically(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        distinctError.orEmpty(),
                        Modifier.weight(1f, fill = false)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (retryKind != null) {
                        TextButton(
                            onClick = {
                                when (retryKind) {
                                    ErrorRetry.TURN -> onRetry()
                                    ErrorRetry.LISTENING -> beginListening()
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Retry") }
                    }
                }
            }

            // Middle: greeting + chips when empty, latest exchange as
            // captions otherwise. Centred when short, scrolls when a
            // reply is long.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val viewportHeight = maxHeight
                Column(Modifier.fillMaxSize().verticalScroll(captionScroll)) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = viewportHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            if (messages.isEmpty() && uiState.partialTranscript.isBlank()) {
                                EmptyGreeting(
                                hour = LocalTime.now().hour,
                                onSuggestion = { sendSuggestion(it) },
                                modifier = Modifier.padding(vertical = 12.dp),
                                )
                            } else {
                                CaptionExchangeView(
                                exchange = exchange,
                                partialTranscript = if (
                                    uiState.voiceState == VoiceState.LISTENING
                                ) {
                                    uiState.partialTranscript
                                } else {
                                    ""
                                },
                                reducedMotion = reducedMotion,
                                onRetry = onRetry,
                                onRepeat = if (canRepeatCaption) {
                                    voiceController::playResponse
                                } else {
                                    null
                                },
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                            if (messages.size > 2) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    TextButton(
                                        onClick = { showTranscript = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text("View conversation")
                                        ShylyGlyph(
                                            ShylyIcon.CHEVRON_DOWN,
                                            size = 18.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }

            VoiceControls(
                voiceState = uiState.voiceState,
                isStreaming = uiState.isStreaming,
                audioLevel = uiState.audioLevel,
                // Repeat lives on the caption when there is one; this is
                // the fallback when a spoken reply has no caption.
                canRepeat = exchange.assistant == null &&
                    uiState.responseText.isNotBlank(),
                compact = keyboardVisible || availableHeightDp < 560,
                reducedMotion = reducedMotion,
                onToggleVoice = { toggleVoice() },
                onCancelListening = voiceController::cancelListening,
                onPauseSpeech = voiceController::pauseSpeech,
                onResumeSpeech = voiceController::resumeSpeech,
                onStopSpeech = voiceController::stopSpeech,
                onRepeat = voiceController::playResponse,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )

            if (storageError.isNotBlank()) {
                Text(
                    storageError,
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Composer(
                draft = draft,
                onDraftChange = { draft = it },
                voiceState = uiState.voiceState,
                isStreaming = uiState.isStreaming,
                reducedMotion = reducedMotion,
                onSend = { sendTyped() },
                onStop = onStop,
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .graphicsLayer {
                        alpha = entrance.value
                        translationY = (1f - entrance.value) * 20.dp.toPx()
                    },
            )
        }

        if (showTranscript) {
            ShylySheet(onDismissRequest = { showTranscript = false }) {
                TranscriptContent(
                    messages = messages,
                    onRetry = onRetry,
                    onClose = { showTranscript = false },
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
}

private fun startListening(
    controller: VoiceAssistantController,
    preferences: VoicePreferences,
    uiState: AssistantUiState,
) {
    controller.updateSettings(
        VoiceSettings(preferences.languageTag, preferences.speechRate, preferences.voiceName),
    )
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
