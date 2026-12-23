package ai.shyly.assistant.ui.assistant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.ui.orb.MascotOrb
import ai.shyly.assistant.ui.orb.toMascotMood

/**
 * Icon-only header: a small orb and the SHYLY wordmark on the left,
 * history and settings icon buttons on the right. No text pills.
 */
@Composable
internal fun AssistantHeader(
    emotion: OrbEmotion,
    audioLevel: Float,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.semantics { contentDescription = "SHYLY" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Decorative echo of the hero orb; the hero carries the label.
            MascotOrb(
                mood = emotion.toMascotMood(),
                modifier = Modifier.size(44.dp).clearAndSetSemantics {},
                audioLevel = audioLevel,
            )
            Text(
                "SHYLY",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.2.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Box(Modifier.weight(1f))
        HeaderIconButton(
            icon = ShylyIcon.HISTORY,
            label = "Conversation history",
            testTag = "assistant-history",
            onClick = onHistory,
        )
        HeaderIconButton(
            icon = ShylyIcon.SETTINGS,
            label = "Settings",
            testTag = "assistant-settings",
            onClick = onSettings,
        )
    }
}

@Composable
private fun HeaderIconButton(
    icon: ShylyIcon,
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .testTag(testTag)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        ShylyGlyph(icon, size = 23.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Compact 48dp icon button used by captions, sheets and voice controls. */
@Composable
internal fun CompactIconButton(
    icon: ShylyIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                onClickLabel = label,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        ShylyGlyph(
            icon,
            size = 21.dp,
            color = if (enabled) tint else tint.copy(alpha = 0.38f),
        )
    }
}
