package ai.shyly.assistant.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.theme.ShylyPalette

@Composable
fun ShylyBackdrop(content: @Composable BoxScope.() -> Unit) {
    // Same dark heuristic as GlassPanel so surfaces flip together.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.3f
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Glow(
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 106.dp, y = (-104).dp).size(288.dp),
            color = if (dark) ShylyPalette.CyanGlow else MaterialTheme.colorScheme.tertiary,
            alpha = if (dark) 0.22f else 0.13f,
            blur = 46.dp,
        )
        Glow(
            modifier = Modifier.align(Alignment.BottomStart).offset(x = (-118).dp, y = 116.dp).size(300.dp),
            color = if (dark) ShylyPalette.VioletGlow else MaterialTheme.colorScheme.secondary,
            alpha = if (dark) 0.24f else 0.12f,
            blur = 50.dp,
        )
        content()
    }
}

@Composable
private fun Glow(modifier: Modifier, color: Color, alpha: Float, blur: Dp) {
    val base = modifier.background(
        Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.28f), Color.Transparent)),
        CircleShape,
    )
    Box(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) base.blur(blur) else base)
}
