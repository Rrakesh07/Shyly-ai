package ai.shyly.assistant.ui.brand

import ai.shyly.assistant.R
import ai.shyly.assistant.ui.orb.ShylyOrb
import ai.shyly.assistant.ui.orb.ShylyOrbState
import ai.shyly.assistant.ui.theme.LocalShylyTokens
import androidx.compose.foundation.Image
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * SHYLY AI lockup: the living orb symbol beside the wordmark.
 * The symbol is the real orb engine at miniature scale (breathing glass
 * sphere, simplified face), so the brand and the assistant are visibly
 * the same character. Pass [animated] = false for the static logo asset
 * (e.g. print-like surfaces or reduced-motion contexts).
 */
@Composable
internal fun ShylyBrandLockup(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showTagline: Boolean = false,
    animated: Boolean = true,
) {
    val tokens = LocalShylyTokens.current
    val markSize = if (compact) 34.dp else 56.dp
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = "SHYLY AI" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 11.dp),
    ) {
        if (animated) {
            ShylyOrb(
                state = ShylyOrbState.IDLE,
                modifier = Modifier.size(markSize),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.shyly_logo_symbol),
                contentDescription = null,
                modifier = Modifier.size(markSize),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SHYLY",
                    style = MaterialTheme.typography.titleLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 18.sp else 25.sp,
                        letterSpacing = if (compact) 1.6.sp else 2.4.sp,
                    ),
                )
                Text(
                    " AI",
                    style = MaterialTheme.typography.titleLarge.copy(
                        brush = Brush.linearGradient(
                            listOf(
                                tokens.colors.glowCyan,
                                tokens.colors.glowBlue,
                                tokens.colors.glowViolet,
                            ),
                        ),
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 18.sp else 25.sp,
                        letterSpacing = if (compact) 1.2.sp else 1.8.sp,
                    ),
                )
            }
            if (showTagline) {
                Text(
                    "INTELLIGENCE, IN FLOW",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 2.1.sp,
                    ),
                )
            }
        }
    }
}
