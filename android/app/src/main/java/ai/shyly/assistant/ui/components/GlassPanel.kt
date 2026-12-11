package ai.shyly.assistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.3f
    val edge = Brush.linearGradient(
        listOf(
            colors.tertiary.copy(alpha = if (dark) 0.34f else 0.48f),
            colors.primary.copy(alpha = if (dark) 0.30f else 0.30f),
            colors.secondary.copy(alpha = if (dark) 0.44f else 0.35f),
        ),
    )
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = colors.surface.copy(alpha = if (dark) 0.84f else 0.80f),
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, edge),
        shadowElevation = if (dark) 12.dp else 10.dp,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}
