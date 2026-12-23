package ai.shyly.assistant.ui.assistant

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.voice.VoiceState

/**
 * Prominent voice button plus the state controls around it. One tap starts
 * listening, finishes listening, barges in over speech, or stops a reply
 * that is still being produced — the same logic the orb tap uses.
 */
@Composable
internal fun VoiceControls(
    voiceState: VoiceState,
    isStreaming: Boolean,
    audioLevel: Float,
    canRepeat: Boolean,
    compact: Boolean,
    reducedMotion: Boolean,
    onToggleVoice: () -> Unit,
    onCancelListening: () -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit,
    onRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(voiceState) {
        if (voiceState == VoiceState.LISTENING) {
            val startedAt = System.currentTimeMillis()
            elapsedSeconds = 0L
            while (true) {
                elapsedSeconds = (System.currentTimeMillis() - startedAt) / 1_000
                kotlinx.coroutines.delay(250)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val label = voiceTapLabel(voiceState)
    // While a typed reply streams, stopping lives in the composer; the mic
    // stays disabled so a tap cannot start a competing voice turn.
    val micEnabled = !isStreaming || voiceState == VoiceState.PROCESSING
    val micIcon = when (voiceState) {
        VoiceState.LISTENING -> ShylyIcon.CHECK
        VoiceState.PROCESSING -> ShylyIcon.STOP
        else -> ShylyIcon.MIC
    }
    val pulseScale by animateFloatAsState(
        targetValue = if (!reducedMotion && voiceState == VoiceState.LISTENING) {
            1f + audioLevel.coerceIn(0f, 1f) * 0.09f
        } else {
            1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "mic level pulse",
    )
    val colors = MaterialTheme.colorScheme

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                when (voiceState) {
                    VoiceState.LISTENING -> CompactIconButton(
                        icon = ShylyIcon.CLOSE,
                        label = "Cancel listening",
                        onClick = onCancelListening,
                    )
                    VoiceState.SPEAKING -> CompactIconButton(
                        icon = ShylyIcon.PAUSE,
                        label = "Pause speaking",
                        onClick = onPauseSpeech,
                    )
                    VoiceState.PAUSED -> CompactIconButton(
                        icon = ShylyIcon.PLAY,
                        label = "Resume speaking",
                        onClick = onResumeSpeech,
                    )
                    VoiceState.IDLE -> if (canRepeat) {
                        CompactIconButton(
                            icon = ShylyIcon.REPEAT,
                            label = "Repeat last reply",
                            onClick = onRepeat,
                        )
                    }
                    else -> Unit
                }
            }
            Box(
                Modifier
                    .size(64.dp)
                    .graphicsLayer { scaleX = pulseScale; scaleY = pulseScale }
                    .clip(CircleShape)
                    .background(
                        if (micEnabled) {
                            Brush.linearGradient(listOf(colors.tertiary, colors.primary, colors.secondary))
                        } else {
                            SolidColor(colors.surfaceVariant.copy(alpha = 0.7f))
                        },
                    )
                    .clickable(
                        enabled = micEnabled,
                        onClickLabel = label,
                        role = Role.Button,
                        onClick = onToggleVoice,
                    )
                    .testTag("assistant-mic")
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                ShylyGlyph(
                    micIcon,
                    size = 28.dp,
                    color = if (micEnabled) Color.White else colors.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (voiceState == VoiceState.SPEAKING || voiceState == VoiceState.PAUSED) {
                    CompactIconButton(
                        icon = ShylyIcon.STOP,
                        label = "Stop speaking",
                        onClick = onStopSpeech,
                    )
                }
            }
        }
        if (voiceState == VoiceState.LISTENING) {
            ListeningIndicator(
                elapsedSeconds = elapsedSeconds,
                audioLevel = audioLevel,
                reducedMotion = reducedMotion,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else if (!compact) {
            Text(
                when (voiceState) {
                    VoiceState.SPEAKING, VoiceState.PAUSED -> "Tap to interrupt"
                    VoiceState.PROCESSING -> "Tap to stop"
                    else -> "Tap to talk"
                },
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** Pulsing dot, elapsed time and live microphone level while listening. */
@Composable
private fun ListeningIndicator(
    elapsedSeconds: Long,
    audioLevel: Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "listening dot")
    val animatedAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "listening dot alpha",
    )
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.semantics {
            contentDescription = "Listening for $elapsedSeconds seconds"
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(9.dp)
                .graphicsLayer { alpha = if (reducedMotion) 1f else animatedAlpha }
                .clip(CircleShape)
                .background(colors.error)
                .clearAndSetSemantics {},
        )
        Text(
            "Listening  ${formatElapsed(elapsedSeconds)}",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Row(
            Modifier.clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            listOf(0.45f, 0.75f, 1f, 0.75f, 0.45f).forEach { factor ->
                val barHeight by animateFloatAsState(
                    targetValue = 5f + audioLevel.coerceIn(0f, 1f) * 15f * factor,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                    label = "mic level bar",
                )
                Box(
                    Modifier
                        .width(4.dp)
                        .height(barHeight.dp)
                        .clip(RoundedCornerShape(50))
                        .background(colors.tertiary),
                )
            }
        }
    }
}

/**
 * Floating single-surface composer. The text field lives directly inside
 * the one glass surface — no box inside a box, no highlight rectangle,
 * no shadow under the translucent surface. The trailing circle is Send,
 * or Stop while a reply is being produced.
 */
@Composable
internal fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    voiceState: VoiceState,
    isStreaming: Boolean,
    reducedMotion: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = when {
            voiceState == VoiceState.LISTENING -> colors.tertiary.copy(alpha = 0.75f)
            focused -> colors.primary.copy(alpha = 0.65f)
            else -> colors.outlineVariant.copy(alpha = 0.55f)
        },
        animationSpec = tween(if (reducedMotion) 0 else 220),
        label = "composer border",
    )
    val action = primaryAction(draft, isStreaming, voiceState)
    val showStop = action == PrimaryAction.STOP
    val sendEnabled = canSendDraft(draft, isStreaming, voiceState)
    val controlEnabled = showStop || sendEnabled
    val controlLabel = if (showStop) "Stop" else "Send"
    val controlScale by animateFloatAsState(
        targetValue = if (controlEnabled && !reducedMotion) 1f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "composer action scale",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = colors.surface.copy(alpha = 0.90f),
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            Modifier.padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 13.dp)
                    .testTag("assistant-draft"),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                interactionSource = interaction,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { if (sendEnabled) onSend() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (draft.isEmpty()) {
                            Text(
                                if (voiceState == VoiceState.LISTENING) {
                                    "Listening…"
                                } else {
                                    "Ask or tell SHYLY…"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .graphicsLayer { scaleX = controlScale; scaleY = controlScale }
                    .clip(CircleShape)
                    .background(
                        if (controlEnabled) {
                            Brush.linearGradient(listOf(colors.tertiary, colors.primary, colors.secondary))
                        } else {
                            SolidColor(colors.surfaceVariant.copy(alpha = 0.75f))
                        },
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = controlLabel
                        text = AnnotatedString(controlLabel)
                    }
                    .clickable(
                        enabled = controlEnabled,
                        onClickLabel = controlLabel,
                        role = Role.Button,
                        onClick = { if (showStop) onStop() else onSend() },
                    )
                    .testTag(if (showStop) "assistant-stop" else "assistant-send"),
                contentAlignment = Alignment.Center,
            ) {
                ShylyGlyph(
                    if (showStop) ShylyIcon.STOP else ShylyIcon.SEND,
                    size = 22.dp,
                    color = if (controlEnabled) Color.White else colors.onSurfaceVariant.copy(alpha = 0.55f),
                )
            }
        }
    }
}
