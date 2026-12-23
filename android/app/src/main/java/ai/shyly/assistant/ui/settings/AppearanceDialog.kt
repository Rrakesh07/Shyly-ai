package ai.shyly.assistant.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.data.preferences.ShylyThemeMode

@Composable
fun AppearanceDialog(
    selectedMode: ShylyThemeMode,
    onModeSelected: (ShylyThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Appearance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Choose how SHYLY AI looks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ShylyThemeMode.entries.forEach { mode ->
                    val selected = mode == selectedMode
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .selectable(
                                selected = selected,
                                onClick = { onModeSelected(mode) },
                                role = Role.RadioButton,
                            )
                            .semanticsContentDescription(mode),
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            },
                        ),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ThemePreview(mode)
                            Column(Modifier.weight(1f)) {
                                Text(mode.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            RadioButton(selected = selected, onClick = null)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Done") }
        },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        tonalElevation = 8.dp,
    )
}

private fun Modifier.semanticsContentDescription(mode: ShylyThemeMode): Modifier =
    this.then(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = "${mode.title}. ${mode.description}"
        },
    )

/**
 * Miniature preview of each appearance: backdrop, glass bar and orb.
 * Light/dark swatches intentionally show the *other* scheme too, so they
 * use fixed preview tones; accents come from the live color scheme.
 */
@Composable
private fun ThemePreview(mode: ShylyThemeMode) {
    val lightBackdrop = Color(0xFFF4F6FC)
    val darkBackdrop = Color(0xFF0B1120)
    Box(
        Modifier.size(width = 64.dp, height = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clearAndSetSemantics { },
    ) {
        when (mode) {
            ShylyThemeMode.LIGHT -> Box(Modifier.matchParentSize().background(lightBackdrop))
            ShylyThemeMode.DARK -> Box(Modifier.matchParentSize().background(darkBackdrop))
            ShylyThemeMode.SYSTEM -> Row(Modifier.matchParentSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(lightBackdrop))
                Box(Modifier.weight(1f).fillMaxHeight().background(darkBackdrop))
            }
        }
        // Glass header bar.
        Box(
            Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                .width(44.dp).height(7.dp)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                    CircleShape,
                ),
        )
        // Orb.
        Box(
            Modifier.align(Alignment.Center).padding(top = 8.dp).size(18.dp)
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.tertiary,
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.secondary,
                        ),
                    ),
                    CircleShape,
                ),
        )
    }
}
