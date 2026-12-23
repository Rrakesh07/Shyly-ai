package ai.shyly.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.theme.LocalShylyTokens
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * Shared glass bottom-sheet container for the secondary surfaces
 * (history, settings). Drag to dismiss, tap outside to dismiss.
 * Refined top radius and a quiet pill handle; near-opaque glass so
 * sheet content stays readable over the ambient backdrop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShylySheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalShylyTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = ShylyTokens.Radii.sheet,
            topEnd = ShylyTokens.Radii.sheet,
        ),
        containerColor = MaterialTheme.colorScheme.surface.copy(
            alpha = ShylyTokens.Glass.sheetAlpha(tokens.dark),
        ),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        dragHandle = { ShylySheetHandle() },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = ShylyTokens.Spacing.xxl),
            content = content,
        )
    }
}

@Composable
private fun ShylySheetHandle() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(40.dp)
                .height(4.5.dp)
                .clip(RoundedCornerShape(ShylyTokens.Radii.pill))
                .background(
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                ),
        )
    }
}
