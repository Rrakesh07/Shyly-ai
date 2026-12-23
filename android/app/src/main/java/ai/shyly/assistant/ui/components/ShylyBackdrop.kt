package ai.shyly.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import ai.shyly.assistant.ui.theme.LocalShylyTokens
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * Ambient room lighting behind every screen: a soft vertical wash with
 * cyan (top-right), electric blue (top-centre) and violet (bottom-left)
 * radial glows. Pure gradients cached by size — no blur modifier, no
 * per-frame work, identical on every API level. Strengths come from
 * [ShylyTokens.Ambient] and stay subtle in both themes.
 */
@Composable
fun ShylyBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalShylyTokens.current
    val dark = tokens.dark
    val background = MaterialTheme.colorScheme.background
    val surface = MaterialTheme.colorScheme.surface
    val cyan = tokens.colors.glowCyan
    val blue = tokens.colors.glowBlue
    val violet = tokens.colors.glowViolet
    val cyanAlpha = if (dark) ShylyTokens.Ambient.cyanAlphaDark else ShylyTokens.Ambient.cyanAlphaLight
    val violetAlpha =
        if (dark) ShylyTokens.Ambient.violetAlphaDark else ShylyTokens.Ambient.violetAlphaLight
    val blueAlpha = if (dark) ShylyTokens.Ambient.blueAlphaDark else ShylyTokens.Ambient.blueAlphaLight

    Box(
        modifier
            .fillMaxSize()
            .background(background)
            .drawWithCache {
                val wash = Brush.verticalGradient(
                    listOf(
                        surface.copy(alpha = if (dark) 0.35f else 0.55f),
                        Color.Transparent,
                        background.copy(alpha = 0.4f),
                    ),
                )
                val cyanGlow = Brush.radialGradient(
                    colors = listOf(
                        cyan.copy(alpha = cyanAlpha),
                        cyan.copy(alpha = cyanAlpha * 0.35f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 1.02f, size.height * -0.06f),
                    radius = size.maxDimension * 0.62f,
                )
                val violetGlow = Brush.radialGradient(
                    colors = listOf(
                        violet.copy(alpha = violetAlpha),
                        violet.copy(alpha = violetAlpha * 0.32f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * -0.08f, size.height * 1.04f),
                    radius = size.maxDimension * 0.66f,
                )
                val blueGlow = Brush.radialGradient(
                    colors = listOf(
                        blue.copy(alpha = blueAlpha),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.16f),
                    radius = size.maxDimension * 0.55f,
                )
                onDrawBehind {
                    drawRect(wash)
                    drawRect(blueGlow)
                    drawRect(cyanGlow)
                    drawRect(violetGlow)
                }
            },
        content = content,
    )
}
