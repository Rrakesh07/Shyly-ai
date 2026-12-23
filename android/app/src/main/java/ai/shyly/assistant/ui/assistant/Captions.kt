package ai.shyly.assistant.ui.assistant

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import ai.shyly.assistant.ui.chat.MarkdownContent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Empty state: greeting (never a username or email), hint, three chips. */
@Composable
internal fun EmptyGreeting(
    hour: Int,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            greetingForHour(hour),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            "How can I help? Tap the mic or type below — English, Hindi or Nepali.",
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            suggestionChips(hour).forEach { chip ->
                Surface(
                    onClick = { onSuggestion(chip) },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    ),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Box(
                        Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(chip, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * The latest exchange as captions: the user's turn in a small soft bubble
 * on the right, SHYLY's reply as clean text with no box around it.
 */
@Composable
internal fun CaptionExchangeView(
    exchange: CaptionExchange,
    partialTranscript: String,
    reducedMotion: Boolean,
    onRetry: (() -> Unit)?,
    onRepeat: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val exchangeKey = (exchange.user?.id ?: "") + "|" + (exchange.assistant?.id ?: "")
    val enter = remember(exchangeKey) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(exchangeKey, reducedMotion) {
        if (reducedMotion) {
            enter.snapTo(1f)
        } else {
            enter.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 14.dp.toPx()
            },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        exchange.user?.let { MessageRow(it, showTime = false, onRetry = null, onRepeat = null) }
        exchange.assistant?.let {
            MessageRow(it, showTime = false, onRetry = onRetry, onRepeat = onRepeat)
        }
        if (partialTranscript.isNotBlank()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    modifier = Modifier.fillMaxWidth(0.85f),
                    shape = RoundedCornerShape(
                        topStart = 22.dp, topEnd = 22.dp, bottomEnd = 6.dp, bottomStart = 22.dp,
                    ),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Text(
                        partialTranscript,
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/**
 * One message, shared by the captions and the full transcript sheet.
 * User: soft right bubble. Assistant: clean text, no box, compact
 * copy / repeat / retry actions.
 */
@Composable
internal fun MessageRow(
    message: Message,
    showTime: Boolean,
    onRetry: (() -> Unit)?,
    onRepeat: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val user = message.role == "user"
    if (user) {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    modifier = Modifier.fillMaxWidth(0.85f),
                    shape = RoundedCornerShape(
                        topStart = 22.dp, topEnd = 22.dp, bottomEnd = 6.dp, bottomStart = 22.dp,
                    ),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        if (message.content.isNotEmpty()) MarkdownContent(message.content)
                    }
                }
                if (showTime) {
                    Text(
                        formatMessageTime(message.createdAt),
                        Modifier.padding(top = 3.dp, end = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        if (showTime) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SHYLY",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Text(
                    "  ·  " + formatMessageTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (message.content.isNotEmpty()) {
            MarkdownContent(
                message.content,
                Modifier.padding(top = if (showTime) 4.dp else 0.dp),
            )
        }
        if (message.status == Status.STREAMING) {
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp)
                Text(
                    "Thinking…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (message.status == Status.INTERRUPTED) {
            Text(
                message.note.ifBlank { "Response stopped. You can retry." },
                Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = if (message.note.isNotBlank()) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        val showCopy = message.content.isNotBlank() && message.status != Status.STREAMING
        if (showCopy || onRepeat != null || (message.status == Status.INTERRUPTED && onRetry != null)) {
            Row(
                Modifier.padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (showCopy) CompactCopyButton(message.content)
                if (onRepeat != null) {
                    CompactIconButton(
                        icon = ShylyIcon.REPEAT,
                        label = "Repeat last reply",
                        onClick = onRepeat,
                    )
                }
                if (message.status == Status.INTERRUPTED && onRetry != null) {
                    TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                        ShylyGlyph(
                            ShylyIcon.RETRY,
                            size = 18.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("  Retry")
                    }
                }
            }
        }
    }
}

/** Compact copy action; announces "Copied" briefly after a tap. */
@Composable
private fun CompactCopyButton(response: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(response) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_600)
            copied = false
        }
    }
    CompactIconButton(
        icon = if (copied) ShylyIcon.CHECK else ShylyIcon.COPY,
        label = if (copied) "Copied" else "Copy response",
        onClick = {
            clipboard.setText(AnnotatedString(response))
            copied = true
        },
    )
}

internal fun formatMessageTime(time: Long): String = DateTimeFormatter
    .ofPattern("h:mm a", Locale.getDefault())
    .format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
