package ai.shyly.assistant.ui.brand

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import ai.shyly.assistant.ui.theme.ShylyTokens
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shyly 6.0 mark: an original geometric "S" ribbon folded through an
 * orbit ring, finished with a single spark. No face, no smiley ball.
 * The orbit satellite slowly circles; the ribbon stays still and calm.
 */
@Composable
internal fun ShylyLogo(modifier: Modifier = Modifier, animated: Boolean = true, monochrome: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "shyly logo")
    val angle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "pulse",
    )
    Canvas(modifier) {
        val s = size.minDimension
        val c = Offset(size.width / 2f, size.height / 2f)
        val ink = if (monochrome) Color.White else ShylyTokens.AccentCyan
        val ink2 = if (monochrome) Color.White else ShylyTokens.AccentBlue
        val ink3 = if (monochrome) Color.White.copy(alpha = .75f) else ShylyTokens.AccentViolet
        // Orbit ring (tilted ellipse)
        rotate(-18f, c) {
            drawArc(
                brush = Brush.linearGradient(listOf(ink.copy(alpha=.0f), ink.copy(alpha=.85f), ink3.copy(alpha=.9f))),
                startAngle = -30f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(c.x - s*0.46f, c.y - s*0.30f),
                size = Size(s*0.92f, s*0.60f),
                style = Stroke(width = s*0.035f, cap = StrokeCap.Round),
            )
        }
        // Geometric S ribbon: two stacked arcs joined by a diagonal spine
        val ribbon = Path().apply {
            moveTo(c.x + s*0.20f, c.y - s*0.26f)
            cubicTo(c.x + s*0.05f, c.y - s*0.36f, c.x - s*0.24f, c.y - s*0.34f, c.x - s*0.24f, c.y - s*0.16f)
            cubicTo(c.x - s*0.24f, c.y - s*0.02f, c.x + s*0.24f, c.y - s*0.02f, c.x + s*0.24f, c.y + s*0.14f)
            cubicTo(c.x + s*0.24f, c.y + s*0.32f, c.x - s*0.08f, c.y + s*0.38f, c.x - s*0.22f, c.y + s*0.27f)
        }
        drawPath(ribbon, Brush.linearGradient(listOf(ink, ink2, ink3), start = Offset(c.x-s/2,c.y-s/2), end = Offset(c.x+s/2,c.y+s/2)),
            style = Stroke(width = s*0.115f, cap = StrokeCap.Round))
        // Spark (four-point) top-right
        val sp = Offset(c.x + s*0.30f, c.y - s*0.32f); val r1 = s*0.085f*pulse; val r2 = s*0.028f
        drawPath(Path().apply {
            moveTo(sp.x, sp.y-r1); quadraticTo(sp.x, sp.y, sp.x+r1, sp.y)
            quadraticTo(sp.x, sp.y, sp.x, sp.y+r1); quadraticTo(sp.x, sp.y, sp.x-r1, sp.y)
            quadraticTo(sp.x, sp.y, sp.x, sp.y-r1); close()
        }, if (monochrome) Color.White else Color(0xFFE8FBFF))
        drawCircle(ink3, r2, sp)
        // Orbit satellite
        val a = Math.toRadians(if (animated) angle.toDouble() else -40.0)
        val sat = Offset(c.x + (cos(a)*s*0.46f).toFloat(), c.y + (sin(a)*s*0.30f).toFloat())
        drawCircle(ink.copy(alpha=.25f), s*0.055f, sat)
        drawCircle(Color.White, s*0.032f, sat)
    }
}
