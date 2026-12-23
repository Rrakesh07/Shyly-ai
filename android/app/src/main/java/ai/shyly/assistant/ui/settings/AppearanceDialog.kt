package ai.shyly.assistant.ui.settings

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.ui.components.ShylyBackdrop
import ai.shyly.assistant.ui.theme.ShylyTheme

/**
 * Premium appearance picker: a glass sheet with a gradient edge, one
 * selectable card per theme mode, each with a miniature preview of how that
 * mode looks. Selecting applies immediately (as before); Done just closes.
 */
@Composable
fun AppearanceDialog(
    selectedMode: ShylyThemeMode,
    onModeSelected: (ShylyThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val edge = Brush.linearGradient(
        listOf(
            colors.tertiary.copy(alpha = 0.55f),
            colors.primary.copy(alpha = 0.45f),
            colors.secondary.copy(alpha = 0.55f),
        ),
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = colors.surface.copy(alpha = 0.97f),
            contentColor = colors.onSurface,
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, edge, RoundedCornerShape(30.dp)),
        ) {
            Column(Modifier.padding(horizontal = 22.dp, vertical = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppearanceMark()
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            "Appearance",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            "Choose how SHYLY AI looks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ShylyThemeMode.entries.forEach { mode ->
                        AppearanceOption(
                            mode = mode,
                            selected = mode == selectedMode,
                            onClick = { onModeSelected(mode) },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Done", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceOption(
    mode: ShylyThemeMode,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.7f),
        animationSpec = tween(durationMillis = 180),
        label = "appearance option border",
    )
    val container by animateColorAsState(
        targetValue = if (selected) {
            colors.primaryContainer.copy(alpha = 0.45f)
        } else {
            colors.surfaceVariant.copy(alpha = 0.35f)
        },
        animationSpec = tween(durationMillis = 180),
        label = "appearance option container",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThemePreviewSwatch(mode)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(mode.title, style = MaterialTheme.typography.titleSmall)
            Text(
                mode.description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        SelectionMark(selected)
    }
}

/** Tiny mock of the app in this mode: backdrop, orb dot and text lines. */
@Composable
private fun ThemePreviewSwatch(mode: ShylyThemeMode) {
    val light = Color(0xFFF4F6FC)
    val dark = Color(0xFF0A0F1E)
    val backdrop = when (mode) {
        ShylyThemeMode.LIGHT -> Brush.linearGradient(listOf(light, Color(0xFFE3E9FA)))
        ShylyThemeMode.DARK -> Brush.linearGradient(listOf(Color(0xFF111A30), dark))
        // System: half light, half dark, split down the middle.
        ShylyThemeMode.SYSTEM -> Brush.horizontalGradient(
            0f to light,
            0.5f to light,
            0.5f to dark,
            1f to dark,
        )
    }
    val lineColor = if (mode == ShylyThemeMode.LIGHT) {
        Color(0xFF8A94B5)
    } else {
        Color(0xFF5E6E96)
    }
    Box(
        Modifier
            .size(width = 52.dp, height = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(backdrop)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(7.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF35C8E8), Color(0xFF3D5BFF), Color(0xFF8B5CFF)),
                        ),
                    ),
            )
            Box(
                Modifier
                    .fillMaxWidth(0.85f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(lineColor),
            )
            Box(
                Modifier
                    .fillMaxWidth(0.6f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(lineColor.copy(alpha = 0.65f)),
            )
        }
    }
}

@Composable
private fun SelectionMark(selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val ring by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.outline,
        animationSpec = tween(durationMillis = 180),
        label = "appearance selection ring",
    )
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(if (selected) colors.primary else Color.Transparent)
            .border(1.5.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Canvas(Modifier.size(14.dp)) {
                val stroke = size.minDimension * 0.16f
                drawLine(
                    color = colors.onPrimary,
                    start = Offset(size.width * 0.16f, size.height * 0.54f),
                    end = Offset(size.width * 0.42f, size.height * 0.80f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = colors.onPrimary,
                    start = Offset(size.width * 0.42f, size.height * 0.80f),
                    end = Offset(size.width * 0.86f, size.height * 0.22f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

/** Half-light / half-dark mark in a soft tinted disc (no icon dependency). */
@Composable
private fun AppearanceMark() {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(colors.primaryContainer.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val radius = size.minDimension * 0.40f
            val stroke = size.minDimension * 0.09f
            drawCircle(
                color = colors.primary,
                radius = radius,
                center = center,
                style = Stroke(width = stroke),
            )
            drawArc(
                color = colors.primary,
                startAngle = 90f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            )
        }
    }
}

@Preview(name = "Appearance · Light", showBackground = true, widthDp = 390, heightDp = 560)
@Composable
private fun AppearanceDialogLightPreview() {
    ShylyTheme(ShylyThemeMode.LIGHT) {
        ShylyBackdrop {
            AppearanceDialog(ShylyThemeMode.SYSTEM, onModeSelected = {}, onDismiss = {})
        }
    }
}

@Preview(
    name = "Appearance · Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 560,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AppearanceDialogDarkPreview() {
    ShylyTheme(ShylyThemeMode.DARK) {
        ShylyBackdrop {
            AppearanceDialog(ShylyThemeMode.DARK, onModeSelected = {}, onDismiss = {})
        }
    }
}
