package ai.shyly.assistant.ui.brand

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.ui.orb.ShylyOrb
import ai.shyly.assistant.ui.theme.LocalShylyGlass
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * SHYLY lockup: the living mini orb (breathing, blinking — the same
 * glass sphere as the hero, never a flat logo image) beside the SHYLY
 * wordmark, with "AI" in the cyan → blue → violet accent gradient.
 */
@Composable
internal fun ShylyBrandLockup(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showTagline: Boolean = false,
) {
    val dark = LocalShylyGlass.current.isDark
    // The orb canvas includes its halo, so it is sized a little larger
    // than the old flat mark for the sphere itself to read clearly.
    val orbSize = if (compact) 38.dp else 62.dp
    val wordSize = if (compact) 18.sp else 25.sp
    // Accent gradient for "AI"; text-safe scheme colours on light.
    val aiBrush = Brush.linearGradient(
        if (dark) {
            listOf(ShylyTokens.AccentCyan, ShylyTokens.AccentBlue, ShylyTokens.AccentViolet)
        } else {
            listOf(
                MaterialTheme.colorScheme.tertiary,
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.secondary,
            )
        },
    )

    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = "SHYLY AI" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
    ) {
        ShylyOrb(
            emotion = OrbEmotion.IDLE,
            modifier = Modifier.size(orbSize),
        )
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SHYLY",
                    style = MaterialTheme.typography.titleLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = wordSize,
                        letterSpacing = if (compact) 1.6.sp else 2.4.sp,
                    ),
                )
                Text(
                    " AI",
                    style = MaterialTheme.typography.titleLarge.copy(
                        brush = aiBrush,
                        fontSize = wordSize,
                        letterSpacing = if (compact) 1.2.sp else 1.8.sp,
                    ),
                )
            }
            if (showTagline) {
                Text(
                    "INTELLIGENCE, IN FLOW",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.6.sp,
                    ),
                )
            }
        }
    }
}
