package ai.shyly.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.theme.LocalShylyGlass
import ai.shyly.assistant.ui.theme.ShylyTokens

/**
 * Shared glass bottom-sheet for history / settings / memory.
 * Drag or tap outside to dismiss.
 *
 * The container is near-opaque glass (readability over a scrim) with
 * tonalElevation 0 and no shadow elevation (this Material3 version's
 * ModalBottomSheet casts none) — a shadow under a translucent sheet
 * would show as a rectangle through it. The hairline
 * gradient runs along the top edge and the drag pill carries the
 * cyan → violet accent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShylySheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalShylyGlass.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = ShylyTokens.Radius.sheet,
            topEnd = ShylyTokens.Radius.sheet,
        ),
        containerColor = glass.sheetFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = glass.scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                ShylyTokens.AccentCyan.copy(alpha = if (glass.isDark) 0.85f else 0.65f),
                                ShylyTokens.AccentBlue.copy(alpha = if (glass.isDark) 0.85f else 0.65f),
                                ShylyTokens.AccentViolet.copy(alpha = if (glass.isDark) 0.85f else 0.65f),
                            ),
                        ),
                        RoundedCornerShape(ShylyTokens.Radius.pill),
                    ),
            )
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Hairline gradient along the sheet's top edge.
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                glass.edgeCyan,
                                glass.edgeViolet,
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                content = content,
            )
        }
    }
}
