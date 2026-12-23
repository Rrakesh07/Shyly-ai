package ai.shyly.assistant.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.theme.LocalShylyGlass
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * Ambient stage behind everything: deep base gradient with soft cyan /
 * blue / violet light pooling at the corners, so glass surfaces and the
 * orb have something living to refract. Glow layers are real-blurred on
 * API 31+ (RenderEffect via Modifier.blur); below that the radial
 * gradients alone stay soft — no hard edges, no white rectangles.
 * Static on purpose: blurred layers are cached, the orb carries motion.
 */
@Composable
fun ShylyBackdrop(content: @Composable BoxScope.() -> Unit) {
    val dark = LocalShylyGlass.current.isDark
    val base = Brush.verticalGradient(
        if (dark) {
            listOf(Color(0xFF0A0F22), ShylyTokens.DarkBackground, Color(0xFF05070F))
        } else {
            listOf(Color(0xFFFBFCFF), ShylyTokens.LightBackground, Color(0xFFE9EEF9))
        },
    )

    Box(Modifier.fillMaxSize().background(base)) {
        // Cyan light, top-end.
        Glow(
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 110.dp, y = (-120).dp).size(340.dp),
            color = ShylyTokens.AccentCyan,
            alpha = if (dark) 0.20f else 0.16f,
        )
        // Violet light, bottom-start.
        Glow(
            modifier = Modifier.align(Alignment.BottomStart).offset(x = (-130).dp, y = 130.dp).size(360.dp),
            color = ShylyTokens.AccentViolet,
            alpha = if (dark) 0.22f else 0.14f,
        )
        // Blue pool behind the orb's home, upper centre.
        Glow(
            modifier = Modifier.align(Alignment.TopCenter).offset(y = (-40).dp).size(420.dp),
            color = ShylyTokens.AccentBlue,
            alpha = if (dark) 0.13f else 0.08f,
        )
        // Gentle vignette so edges fall away and the centre holds focus.
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(
                        Color.Transparent,
                        Color.Transparent,
                        if (dark) Color.Black.copy(alpha = 0.28f) else Color(0xFF8FA3CC).copy(alpha = 0.10f),
                    ),
                ),
            ),
        )
        content()
    }
}

@Composable
private fun Glow(modifier: Modifier, color: Color, alpha: Float, blur: Dp = ShylyTokens.Blur.backdropGlow) {
    val base = modifier.background(
        Brush.radialGradient(
            listOf(
                color.copy(alpha = alpha),
                color.copy(alpha = alpha * 0.32f),
                Color.Transparent,
            ),
        ),
        CircleShape,
    )
    Box(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) base.blur(blur) else base)
}
