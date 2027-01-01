package ai.shyly.assistant.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun ShylySplashScreen(
    onAnimationFinished: () -> Unit
) {
    val outlineProgress = remember { Animatable(0f) }
    val fillProgress = remember { Animatable(0f) }
    val textProgress = remember { Animatable(0f) }
    val glowProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        delay(300)

        // Draw logo outline
        outlineProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 2100,
                easing = FastOutSlowInEasing
            )
        )

        // Fill logo
        fillProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(1100)
        )

        // Glow and branding
        glowProgress.animateTo(
            1f,
            animationSpec = tween(800)
        )

        textProgress.animateTo(
            1f,
            animationSpec = tween(1000)
        )

        delay(1200)
        onAnimationFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {

            Box(
                modifier = Modifier.size(190.dp),
                contentAlignment = Alignment.Center
            ) {

                // Soft white glow
                Canvas(
                    modifier = Modifier
                        .size(190.dp)
                        .blur(24.dp)
                        .alpha(glowProgress.value * 0.55f)
                ) {
                    drawLogo(
                        size = size,
                        color = Color.White,
                        progress = 1f,
                        fill = true
                    )
                }

                // Main animated logo
                Canvas(
                    modifier = Modifier.size(190.dp)
                ) {
                    val progress = outlineProgress.value

                    drawLogo(
                        size = size,
                        color = Color.White,
                        progress = progress,
                        fill = false
                    )

                    if (fillProgress.value > 0f) {
                        drawLogo(
                            size = size,
                            color = Color.White.copy(
                                alpha = fillProgress.value
                            ),
                            progress = 1f,
                            fill = true
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(25.dp))

            Text(
                text = "SHYLY AI",
                color = Color.White.copy(
                    alpha = textProgress.value
                ),
                fontSize = 23.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 9.sp,
                modifier = Modifier.alpha(textProgress.value)
            )
        }
    }
}

private fun DrawScope.drawLogo(
    size: Size,
    color: Color,
    progress: Float,
    fill: Boolean
) {
    val w = size.width
    val h = size.height

    val outer = Path().apply {
        moveTo(w * 0.50f, h * 0.08f)

        cubicTo(
            w * 0.36f, h * 0.08f,
            w * 0.36f, h * 0.27f,
            w * 0.25f, h * 0.43f
        )

        cubicTo(
            w * 0.17f, h * 0.55f,
            w * 0.04f, h * 0.66f,
            w * 0.13f, h * 0.79f
        )

        cubicTo(
            w * 0.22f, h * 0.94f,
            w * 0.39f, h * 0.81f,
            w * 0.50f, h * 0.81f
        )

        cubicTo(
            w * 0.63f, h * 0.81f,
            w * 0.78f, h * 0.94f,
            w * 0.87f, h * 0.79f
        )

        cubicTo(
            w * 0.96f, h * 0.65f,
            w * 0.83f, h * 0.54f,
            w * 0.75f, h * 0.42f
        )

        cubicTo(
            w * 0.64f, h * 0.26f,
            w * 0.64f, h * 0.08f,
            w * 0.50f, h * 0.08f
        )

        close()
    }

    if (fill) {
        drawPath(
            path = outer,
            color = color
        )

        // Black central opening
        val inner = Path().apply {
            moveTo(w * 0.52f, h * 0.37f)

            cubicTo(
                w * 0.43f, h * 0.34f,
                w * 0.41f, h * 0.45f,
                w * 0.47f, h * 0.55f
            )

            cubicTo(
                w * 0.53f, h * 0.65f,
                w * 0.65f, h * 0.72f,
                w * 0.66f, h * 0.61f
            )

            cubicTo(
                w * 0.68f, h * 0.51f,
                w * 0.59f, h * 0.39f,
                w * 0.52f, h * 0.37f
            )

            close()
        }

        drawPath(inner, Color.Black)
    } else {
        val pathMeasure = PathMeasure()
        pathMeasure.setPath(outer, false)

        val length = pathMeasure.length
        val visibleLength = length * progress.coerceIn(0f, 1f)

        if (visibleLength > 0f) {
            drawPath(
                path = outer,
                color = color,
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(
                            visibleLength,
                            length + 1f
                        )
                    )
                )
            )
        }
    }
}
