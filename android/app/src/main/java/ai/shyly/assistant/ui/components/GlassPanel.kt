package ai.shyly.assistant.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.theme.LocalShylyGlass
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * SHYLY glass: translucent gradient fill + hairline gradient border +
 * inner top highlight, clipped to the large corner radius.
 *
 * Deliberately NOT a Material Surface and with no shadow/elevation at
 * all: a shadow under a see-through surface renders as a stray grey
 * rectangle inside/behind it (the 1.3.0 input-bar artifact). Depth comes
 * from the backdrop glow showing through the fill, plus — on API 31+ —
 * a real-blurred accent bloom clipped inside the top edge. Older phones
 * get the same translucent fill with a soft radial bloom instead.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalShylyGlass.current
    val shape = MaterialTheme.shapes.large
    val fill = Brush.verticalGradient(listOf(glass.fillTop, glass.fillBottom))
    val edge = Brush.linearGradient(
        listOf(glass.edgeCyan, glass.edgeNeutral, glass.edgeViolet),
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(fill, shape)
            .border(ShylyTokens.hairline, edge, shape),
    ) {
        // Accent bloom behind the top edge, clipped by the panel shape.
        // Real blur (RenderEffect) on API 31+; the radial gradient alone
        // is the pre-31 fallback. Purely decorative, never intercepts.
        val bloom = Modifier
            .align(Alignment.TopCenter)
            .offset(y = (-56).dp)
            .size(width = 260.dp, height = 120.dp)
            .background(
                Brush.radialGradient(
                    listOf(glass.innerBloom, glass.innerBloom.copy(alpha = 0f)),
                ),
            )
        Box(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) bloom.blur(ShylyTokens.Blur.glassGlow) else bloom)

        // Inner top highlight: the light catching the glass edge.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, glass.topHighlight, Color.Transparent),
                    ),
                ),
        )

        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}
