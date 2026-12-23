package ai.shyly.assistant.ui.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import ai.shyly.assistant.data.chat.ConversationEntity
import ai.shyly.assistant.data.memory.AssistantMemory
import ai.shyly.assistant.data.personalization.AssistantPersonalization
import ai.shyly.assistant.data.personalization.LearningLevel
import ai.shyly.assistant.data.personalization.ResponseStyle
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.VoicePreferences
import ai.shyly.assistant.language.AssistantLanguage
import ai.shyly.assistant.tools.PendingToolConfirmation
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.components.ShylySheet
import ai.shyly.assistant.voice.SpeechLanguageMatcher
import ai.shyly.assistant.voice.VoiceAssistantController
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Secondary surfaces as sheets: full transcript, history and settings
 * (appearance, voice, personalization, memory, sign out). Nothing here is
 * a separate destination.
 */

/** Full conversation transcript, newest at the bottom. */
@Composable
internal fun TranscriptContent(
    messages: List<Message>,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Conversation",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            CompactIconButton(ShylyIcon.CLOSE, "Close conversation", onClose)
        }
        if (messages.isEmpty()) {
            Text(
                "Nothing here yet. Ask SHYLY something to begin.",
                Modifier.padding(vertical = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 560.dp),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
            ) {
                items(messages.asReversed(), key = { it.id }) { message ->
                    MessageRow(
                        message = message,
                        showTime = true,
                        onRetry = if (message.status == Status.INTERRUPTED) onRetry else null,
                        onRepeat = null,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ToolConfirmationDialog(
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
        confirmButton = {
            TextButton(onClick = onApprove, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Approve")
            }
        },
        dismissButton = {
            TextButton(onClick = onDeny, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Deny")
            }
        },
    )
}

@Composable
internal fun HistoryContent(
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
            Button(onClick = onNew, modifier = Modifier.heightIn(min = 48.dp)) {
                ShylyGlyph(ShylyIcon.PLUS, size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                Text(" New")
            }
            CompactIconButton(ShylyIcon.CLOSE, "Close history", onClose)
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
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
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
                CompactIconButton(
                    ShylyIcon.MORE,
                    "More options for ${conversation.title}",
                    onClick = { menuExpanded = true },
                )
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
internal fun SettingsContent(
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
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            CompactIconButton(ShylyIcon.CLOSE, "Close settings", onClose)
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
            if (memory.enabled) "Preferred language and ${memory.facts.size} saved fact(s)." else "Off — nothing is remembered between conversations.",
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
                if (memory.enabled && updated.languageTag.isNotBlank() &&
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
                if (updated.enabled && updated.preferredLanguageTag.isNotBlank() &&
                    updated.preferredLanguageTag != voicePreferences.languageTag
                ) {
                    val selectedVoice = voiceController.availableVoices
                        .firstOrNull { it.name == voicePreferences.voiceName }
                    val keepVoice = selectedVoice != null &&
                        SpeechLanguageMatcher.matchesLanguage(
                            selectedVoice.languageTag, updated.preferredLanguageTag,
                        )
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
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ShylyGlyph(ShylyIcon.CHEVRON_RIGHT, size = 20.dp, color = MaterialTheme.colorScheme.tertiary)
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
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp)) {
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
                ShylyGlyph(ShylyIcon.CHEVRON_DOWN, size = 20.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { choice -> DropdownMenuItem(text = { Text(choice) }, onClick = { onSelected(choice); expanded = false }) }
            }
        }
    }
}

private fun formatConversationTime(time: Long): String {
    val dateTime = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val pattern = if (dateTime.toLocalDate() == today) "h:mm a" else "MMM d, h:mm a"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(dateTime)
}
