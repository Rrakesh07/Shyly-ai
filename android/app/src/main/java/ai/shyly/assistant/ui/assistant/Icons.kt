package ai.shyly.assistant.ui.assistant

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Hand-drawn line icons on a 24dp grid. The app has no icon-font dependency,
 * and these keep the header and controls icon-only without adding one.
 * Every glyph is decorative: the owning button carries the TalkBack label.
 */
internal enum class ShylyIcon {
    HISTORY, SETTINGS, MIC, SEND, STOP, COPY, CHECK, REPEAT, RETRY,
    PAUSE, PLAY, CLOSE, CHEVRON_RIGHT, CHEVRON_DOWN, PLUS, MORE, EDIT, TRASH,
}

@Composable
internal fun ShylyGlyph(
    icon: ShylyIcon,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val s = this.size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val stroke = Stroke(width = 1.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = 1.8f * s, cap = StrokeCap.Round)
        fun path(block: Path.() -> Unit) = drawPath(Path().apply(block), color, style = stroke)

        when (icon) {
            ShylyIcon.HISTORY -> {
                // Clock face with hands.
                drawCircle(color, radius = 8.2f * s, center = p(12f, 12f), style = stroke)
                line(12f, 7.5f, 12f, 12f)
                line(12f, 12f, 15.2f, 14f)
            }
            ShylyIcon.SETTINGS -> {
                // Gear: hub plus eight short teeth.
                drawCircle(color, radius = 3.4f * s, center = p(12f, 12f), style = stroke)
                for (i in 0 until 8) {
                    val angle = i * Math.PI / 4.0
                    val inner = 6.4f
                    val outer = 9.2f
                    line(
                        12f + (inner * kotlin.math.cos(angle)).toFloat(),
                        12f + (inner * kotlin.math.sin(angle)).toFloat(),
                        12f + (outer * kotlin.math.cos(angle)).toFloat(),
                        12f + (outer * kotlin.math.sin(angle)).toFloat(),
                    )
                }
            }
            ShylyIcon.MIC -> {
                drawRoundRect(
                    color, topLeft = p(9f, 3f), size = Size(6f * s, 11f * s),
                    cornerRadius = CornerRadius(3f * s), style = stroke,
                )
                path {
                    moveTo(5.5f * s, 11f * s)
                    cubicTo(5.5f * s, 19.5f * s, 18.5f * s, 19.5f * s, 18.5f * s, 11f * s)
                }
                line(12f, 18.5f, 12f, 21.5f)
                line(8.5f, 21.5f, 15.5f, 21.5f)
            }
            ShylyIcon.SEND -> {
                line(12f, 19f, 12f, 6f)
                path {
                    moveTo(6f * s, 11f * s); lineTo(12f * s, 5f * s); lineTo(18f * s, 11f * s)
                }
            }
            ShylyIcon.STOP -> {
                drawRoundRect(
                    color, topLeft = p(7f, 7f), size = Size(10f * s, 10f * s),
                    cornerRadius = CornerRadius(2f * s),
                )
            }
            ShylyIcon.COPY -> {
                drawRoundRect(
                    color, topLeft = p(9f, 9f), size = Size(11f * s, 11f * s),
                    cornerRadius = CornerRadius(2.5f * s), style = stroke,
                )
                path {
                    moveTo(15f * s, 5f * s); lineTo(6.5f * s, 5f * s)
                    quadraticBezierTo(4f * s, 5f * s, 4f * s, 7.5f * s)
                    lineTo(4f * s, 15f * s)
                }
            }
            ShylyIcon.CHECK -> path {
                moveTo(5f * s, 12.5f * s); lineTo(10f * s, 17.5f * s); lineTo(19f * s, 6.5f * s)
            }
            ShylyIcon.REPEAT -> {
                // Speaker with sound arcs: replay the spoken reply.
                path {
                    moveTo(4f * s, 10f * s); lineTo(8f * s, 10f * s); lineTo(13f * s, 5.5f * s)
                    lineTo(13f * s, 18.5f * s); lineTo(8f * s, 14f * s); lineTo(4f * s, 14f * s)
                    close()
                }
                path {
                    moveTo(16f * s, 9.5f * s)
                    quadraticBezierTo(18.5f * s, 12f * s, 16f * s, 14.5f * s)
                }
                path {
                    moveTo(18.5f * s, 7f * s)
                    quadraticBezierTo(22f * s, 12f * s, 18.5f * s, 17f * s)
                }
            }
            ShylyIcon.RETRY -> {
                drawArc(
                    color, startAngle = -40f, sweepAngle = 300f, useCenter = false,
                    topLeft = p(4.5f, 4.5f), size = Size(15f * s, 15f * s), style = stroke,
                )
                path {
                    moveTo(19.5f * s, 3.5f * s); lineTo(19.8f * s, 8f * s); lineTo(15.3f * s, 7.6f * s)
                }
            }
            ShylyIcon.PAUSE -> {
                line(9f, 6f, 9f, 18f)
                line(15f, 6f, 15f, 18f)
            }
            ShylyIcon.PLAY -> path {
                moveTo(8f * s, 5.5f * s); lineTo(18f * s, 12f * s); lineTo(8f * s, 18.5f * s); close()
            }
            ShylyIcon.CLOSE -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            ShylyIcon.CHEVRON_RIGHT -> path {
                moveTo(9f * s, 5f * s); lineTo(16f * s, 12f * s); lineTo(9f * s, 19f * s)
            }
            ShylyIcon.CHEVRON_DOWN -> path {
                moveTo(5f * s, 9f * s); lineTo(12f * s, 16f * s); lineTo(19f * s, 9f * s)
            }
            ShylyIcon.PLUS -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            ShylyIcon.MORE -> {
                listOf(12f to 5.5f, 12f to 12f, 12f to 18.5f).forEach { (x, y) ->
                    drawCircle(color, radius = 1.7f * s, center = p(x, y))
                }
            }
            ShylyIcon.EDIT -> {
                path {
                    moveTo(16.5f * s, 4.5f * s); lineTo(19.5f * s, 7.5f * s)
                    lineTo(9f * s, 18f * s); lineTo(4.5f * s, 19.5f * s); lineTo(6f * s, 15f * s)
                    close()
                }
            }
            ShylyIcon.TRASH -> {
                line(4.5f, 6.5f, 19.5f, 6.5f)
                path {
                    moveTo(9.5f * s, 6.5f * s); lineTo(9.5f * s, 4.5f * s)
                    lineTo(14.5f * s, 4.5f * s); lineTo(14.5f * s, 6.5f * s)
                }
                path {
                    moveTo(6.5f * s, 6.5f * s); lineTo(7.5f * s, 19.5f * s)
                    lineTo(16.5f * s, 19.5f * s); lineTo(17.5f * s, 6.5f * s)
                }
                line(10.5f, 10.5f, 10.5f, 16f)
                line(13.5f, 10.5f, 13.5f, 16f)
            }
        }
    }
}
