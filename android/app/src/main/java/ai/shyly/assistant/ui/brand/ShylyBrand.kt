package ai.shyly.assistant.ui.brand

import ai.shyly.assistant.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object ShylyBrandColors {
    val Ink = Color(0xFF17203C)
    val Blue = Color(0xFF5475FF)
    val Violet = Color(0xFF8C63F6)
    val Cyan = Color(0xFF2FCDE8)
}

@Composable
internal fun ShylyBrandLockup(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showTagline: Boolean = false,
) {
    val markSize = if (compact) 30.dp else 52.dp
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = "SHYLY AI" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.shyly_logo_symbol),
            contentDescription = null,
            modifier = Modifier.size(markSize),
        )
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SHYLY",
                    style = MaterialTheme.typography.titleLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = if (compact) 18.sp else 24.sp,
                        letterSpacing = if (compact) 1.1.sp else 1.8.sp,
                    ),
                )
                Text(
                    " AI",
                    style = MaterialTheme.typography.titleLarge.copy(
                        brush = Brush.linearGradient(
                            listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary),
                        ),
                        fontSize = if (compact) 18.sp else 24.sp,
                        letterSpacing = if (compact) 0.7.sp else 1.sp,
                    ),
                )
            }
            if (showTagline) {
                Text(
                    "INTELLIGENCE, IN FLOW",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.45.sp,
                    ),
                )
            }
        }
    }
}
