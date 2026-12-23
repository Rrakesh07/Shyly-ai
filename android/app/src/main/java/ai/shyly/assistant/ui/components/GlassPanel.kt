package ai.shyly.assistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.theme.LocalShylyTokens
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * Translucent glass surface: token alpha over the ambient backdrop, a
 * gradient hairline border (cyan -> blue -> violet), a soft top sheen and
 * a diffused shadow. No backdrop blur — see [ShylyTokens.Glass].
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(ShylyTokens.Spacing.xl),
    shape: Shape? = null,
    emphasized: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = LocalShylyTokens.current
    val dark = tokens.dark
    val panelShape = shape ?: MaterialTheme.shapes.large
    val borderAlpha = ShylyTokens.Glass.borderAlpha(dark) * if (emphasized) 1.35f else 1f
    val edge = Brush.linearGradient(
        listOf(
            tokens.colors.glowCyan.copy(alpha = borderAlpha),
            tokens.colors.glowBlue.copy(alpha = borderAlpha * 0.75f),
            tokens.colors.glowViolet.copy(alpha = borderAlpha),
        ),
    )
    val surfaceAlpha = (ShylyTokens.Glass.surfaceAlpha(dark) + if (emphasized) 0.06f else 0f)
        .coerceAtMost(0.97f)
    Surface(
        modifier = modifier,
        shape = panelShape,
        color = colors.surface.copy(alpha = surfaceAlpha),
        contentColor = colors.onSurface,
        border = BorderStroke(ShylyTokens.Glass.borderWidth, edge),
        shadowElevation = if (dark) ShylyTokens.Elevation.glassDark else ShylyTokens.Elevation.glass,
        tonalElevation = 0.dp,
    ) {
        Box(Modifier.clip(panelShape)) {
            // Top-edge light catch: a thin sheen fading into the panel,
            // the cue that reads as "glass" without any blur pass.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = ShylyTokens.Glass.sheenAlpha(dark)),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}

/** Hairline divider tinted for glass surfaces. */
@Composable
internal fun GlassDivider(modifier: Modifier = Modifier, thickness: Dp = 1.dp) {
    val tokens = LocalShylyTokens.current
    val alpha = if (tokens.dark) {
        ShylyTokens.Glass.hairlineAlphaDark
    } else {
        ShylyTokens.Glass.hairlineAlphaLight
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(thickness)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = alpha)),
    )
}
