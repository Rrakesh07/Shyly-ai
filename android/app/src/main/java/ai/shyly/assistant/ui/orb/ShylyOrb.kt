package ai.shyly.assistant.ui.orb

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.assistant.OrbEmotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The signature SHYLY AI orb: a translucent glass sphere with expressive
 * eyes that blinks, reacts to microphone/TTS audio levels, and shifts
 * expression with assistant state. Drawn with Canvas only — no images,
 * no shaders, safe on every device.
 */
@Composable
internal fun ShylyOrb(
    emotion: OrbEmotion,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
) {
    // Respect the system animator-duration scale: 0 means the user asked
    // for reduced motion, so ambient float/blink/orbit animations stop
    // (state colours, face and real audio-level response remain).
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val transition = rememberInfiniteTransition(label = "shyly orb ambient")
    val animatedPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "float",
    )
    val floatPhase = if (reducedMotion) 0.5f else animatedPhase
    // Blink: most of the time eyes are open; brief dips close them.
    val blinkProgress = remember { Animatable(1f) }
    LaunchedEffect(emotion, reducedMotion) {
        blinkProgress.snapTo(1f)
        if (reducedMotion) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(if (emotion == OrbEmotion.THINKING) 1800L else 3400L)
            blinkProgress.animateTo(0.08f, tween(90))
            kotlinx.coroutines.delay(120)
            blinkProgress.animateTo(1f, tween(160))
        }
    }

    val level = audioLevel.coerceIn(0f, 1f)
    val pulsing = emotion == OrbEmotion.LISTENING || emotion == OrbEmotion.SPEAKING
    val scale = if (pulsing && level > 0f) 1f + level * 0.07f else 1f
    val floatOffsetY = when (emotion) {
        OrbEmotion.IDLE, OrbEmotion.HAPPY -> (floatPhase - 0.5f) * 8f
        OrbEmotion.SPEAKING -> (floatPhase - 0.5f) * 5f
        else -> (floatPhase - 0.5f) * 3f
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    Canvas(
        modifier
            .size(200.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale, translationY = floatOffsetY),
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.36f
        val orbColors = orbBrush(emotion, primary, secondary, tertiary, errorColor)
        val glowColor = when (emotion) {
            OrbEmotion.ERROR -> errorColor
            OrbEmotion.HAPPY -> tertiary
            OrbEmotion.LISTENING -> tertiary
            else -> primary
        }

        // Ambient glow halo.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(glowColor.copy(alpha = 0.30f), glowColor.copy(alpha = 0.08f), Color.Transparent),
                center = center,
                radius = radius * 1.9f,
            ),
            radius = radius * 1.9f,
            center = center,
        )

        // Main sphere.
        drawCircle(brush = orbColors.sphere, radius = radius, center = center)

        // Glass highlight (upper-left sheen).
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(center.x - radius * 0.28f, center.y - radius * 0.34f),
                radius = radius * 1.1f,
            ),
            radius = radius * 0.88f,
            center = Offset(center.x - radius * 0.10f, center.y - radius * 0.10f),
        )
        // Rim light.
        drawCircle(
            color = Color.White.copy(alpha = 0.35f),
            radius = radius * 0.985f,
            center = center,
            style = Stroke(width = radius * 0.035f),
        )

        when (emotion) {
            OrbEmotion.THINKING -> drawThinkingParticles(center, radius, floatPhase)
            OrbEmotion.ACTING -> drawActingRing(center, radius, floatPhase)
            OrbEmotion.LISTENING -> drawListeningRing(center, radius, level)
            OrbEmotion.SPEAKING -> drawSpeakingBars(center, radius, level)
            else -> Unit
        }

        drawFace(emotion, center, radius, blinkProgress.value, level)
    }
}

private data class OrbBrushes(val sphere: Brush)

private fun orbBrush(
    emotion: OrbEmotion,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    error: Color,
): OrbBrushes {
    val colors = when (emotion) {
        OrbEmotion.ERROR -> listOf(error.copy(alpha = 0.85f), secondary.copy(alpha = 0.75f), tertiary.copy(alpha = 0.80f))
        OrbEmotion.HAPPY -> listOf(tertiary.copy(alpha = 0.90f), primary.copy(alpha = 0.85f), secondary.copy(alpha = 0.88f))
        OrbEmotion.SAD -> listOf(primary.copy(alpha = 0.70f), secondary.copy(alpha = 0.65f), tertiary.copy(alpha = 0.70f))
        OrbEmotion.LISTENING -> listOf(primary.copy(alpha = 0.88f), tertiary.copy(alpha = 0.92f), secondary.copy(alpha = 0.88f))
        else -> listOf(primary.copy(alpha = 0.85f), secondary.copy(alpha = 0.88f), tertiary.copy(alpha = 0.90f))
    }
    return OrbBrushes(Brush.linearGradient(colors))
}

private fun DrawScope.drawThinkingParticles(center: Offset, radius: Float, phase: Float) {
    // Slowly orbiting inner sparks suggest processing without noise.
    val count = 7
    for (i in 0 until count) {
        val angle = (phase * (PI * 2).toFloat() * 0.5f) + (i.toFloat() / count) * (PI * 2).toFloat()
        val orbit = radius * (0.45f + 0.22f * ((i % 3) / 2f))
        val pos = Offset(
            center.x + cos(angle) * orbit,
            center.y + sin(angle) * orbit * 0.8f,
        )
        drawCircle(Color.White.copy(alpha = 0.65f), radius = radius * 0.045f, center = pos)
    }
}

private fun DrawScope.drawActingRing(center: Offset, radius: Float, phase: Float) {
    // A single bright arc rotates while a real device action is running.
    val sweep = 70f + phase * 60f
    drawArc(
        color = Color.White.copy(alpha = 0.8f),
        startAngle = phase * 360f,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(center.x - radius * 1.14f, center.y - radius * 1.14f),
        size = Size(radius * 2.28f, radius * 2.28f),
        style = Stroke(width = radius * 0.05f, cap = StrokeCap.Round),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.22f),
        radius = radius * 1.14f,
        center = center,
        style = Stroke(width = radius * 0.02f),
    )
}

private fun DrawScope.drawListeningRing(center: Offset, radius: Float, level: Float) {
    val ringRadius = radius * (1.14f + level * 0.16f)
    drawCircle(
        color = Color.White.copy(alpha = 0.55f + level * 0.35f),
        radius = ringRadius,
        center = center,
        style = Stroke(width = radius * 0.045f),
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.28f),
        radius = ringRadius * 1.12f,
        center = center,
        style = Stroke(width = radius * 0.02f),
    )
}

private fun DrawScope.drawSpeakingBars(center: Offset, radius: Float, level: Float) {
    val baseHeight = radius * (0.10f + level * 0.55f)
    val heights = listOf(0.5f, 0.8f, 1f, 0.8f, 0.5f)
    heights.forEachIndexed { index, factor ->
        val x = center.x + (index - 2) * radius * 0.34f
        val h = baseHeight * factor
        drawLine(
            color = Color.White.copy(alpha = 0.85f),
            start = Offset(x, center.y - radius * 0.42f - h),
            end = Offset(x, center.y - radius * 0.42f + h),
            strokeWidth = radius * 0.075f,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawFace(emotion: OrbEmotion, center: Offset, radius: Float, blink: Float, level: Float) {
    val eyeY = center.y - radius * 0.08f
    val eyeDx = radius * 0.34f
    val eyeW = radius * 0.16f
    val eyeHBase = radius * 0.30f
    val eyeColor = Color.White.copy(alpha = 0.96f)

    // Eye shape per emotion: (heightFactor, verticalOffsetFactor, widthFactor)
    data class EyeSpec(val h: Float, val dy: Float, val w: Float)
    fun spec() = when (emotion) {
        OrbEmotion.IDLE -> EyeSpec(1f, 0f, 1f)
        OrbEmotion.LISTENING -> EyeSpec(1.15f, -0.02f, 1.05f)
        OrbEmotion.THINKING -> EyeSpec(0.72f, 0.03f, 0.95f) // eyes drifted up in thought
        OrbEmotion.ACTING -> EyeSpec(0.86f, -0.01f, 1.02f) // focused on the action
        OrbEmotion.SPEAKING -> EyeSpec(0.9f, 0f, 1f)
        OrbEmotion.HAPPY -> EyeSpec(0.62f, -0.04f, 1.12f) // smiling crescents
        OrbEmotion.SAD -> EyeSpec(0.85f, 0.05f, 1f)
        OrbEmotion.CONFUSED -> EyeSpec(0.9f, 0f, 1f)
        OrbEmotion.ERROR -> EyeSpec(0.8f, 0.02f, 1f)
    }
    val s = spec()
    val eyeH = eyeHBase * s.h * blink.coerceIn(0.08f, 1f)
    val lookX = when (emotion) {
        OrbEmotion.THINKING -> radius * 0.06f
        OrbEmotion.CONFUSED -> -radius * 0.05f
        else -> 0f
    }
    val lookY = when (emotion) {
        OrbEmotion.THINKING -> -radius * 0.07f
        OrbEmotion.SAD -> radius * 0.03f
        else -> 0f
    }

    fun drawEye(eyeCenter: Offset, tilt: Float) {
        rotate(degrees = tilt, pivot = eyeCenter) {
            drawRoundRect(
                color = eyeColor,
                topLeft = Offset(
                    eyeCenter.x - eyeW * s.w / 2f + lookX,
                    eyeCenter.y - eyeH / 2f + s.dy * radius + lookY,
                ),
                size = Size(eyeW * s.w, eyeH),
                cornerRadius = CornerRadius(eyeW * s.w / 2f, eyeH / 2f),
            )
        }
        // Pupil / sparkle.
        val pupilR = eyeW * 0.18f
        drawCircle(
            color = Color(0xFF1B2238).copy(alpha = 0.85f),
            radius = pupilR,
            center = Offset(
                eyeCenter.x + lookX * 1.6f,
                eyeCenter.y + s.dy * radius + lookY * 1.4f - eyeH * 0.12f,
            ),
        )
    }

    when (emotion) {
        OrbEmotion.CONFUSED -> {
            // One brow raised: left eye slightly higher and tilted.
            drawEye(Offset(center.x - eyeDx, eyeY - radius * 0.04f), tilt = -8f)
            drawEye(Offset(center.x + eyeDx, eyeY + radius * 0.02f), tilt = 4f)
            drawMouth(emotion, center, radius, level)
        }
        OrbEmotion.SAD -> {
            // Inner brows angled up toward centre (gentle concern).
            drawEye(Offset(center.x - eyeDx, eyeY), tilt = 10f)
            drawEye(Offset(center.x + eyeDx, eyeY), tilt = -10f)
            drawSadBrows(center, radius, eyeY, eyeDx)
            drawMouth(emotion, center, radius, level)
        }
        OrbEmotion.ERROR -> {
            drawEye(Offset(center.x - eyeDx, eyeY), tilt = 0f)
            drawEye(Offset(center.x + eyeDx, eyeY), tilt = 0f)
            // Small "o" mouth.
            drawCircle(
                color = eyeColor,
                radius = radius * 0.075f,
                center = Offset(center.x, center.y + radius * 0.34f),
                style = Stroke(width = radius * 0.05f),
            )
        }
        else -> {
            drawEye(Offset(center.x - eyeDx, eyeY), tilt = 0f)
            drawEye(Offset(center.x + eyeDx, eyeY), tilt = 0f)
            drawMouth(emotion, center, radius, level)
        }
    }
}

private fun DrawScope.drawSadBrows(center: Offset, radius: Float, eyeY: Float, eyeDx: Float) {
    val browColor = Color.White.copy(alpha = 0.9f)
    val browY = eyeY - radius * 0.42f
    val path = Path().apply {
        moveTo(center.x - eyeDx - radius * 0.16f, browY + radius * 0.08f)
        quadraticBezierTo(center.x - eyeDx, browY - radius * 0.06f, center.x - eyeDx + radius * 0.16f, browY + radius * 0.10f)
        moveTo(center.x + eyeDx + radius * 0.16f, browY + radius * 0.08f)
        quadraticBezierTo(center.x + eyeDx, browY - radius * 0.06f, center.x + eyeDx - radius * 0.16f, browY + radius * 0.10f)
    }
    drawPath(path, browColor, style = Stroke(width = radius * 0.06f, cap = StrokeCap.Round))
}

private fun DrawScope.drawMouth(emotion: OrbEmotion, center: Offset, radius: Float, level: Float) {
    val mouthColor = Color.White.copy(alpha = 0.95f)
    val mouthY = center.y + radius * 0.30f
    when (emotion) {
        OrbEmotion.HAPPY -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.24f, mouthY - radius * 0.04f)
                quadraticBezierTo(center.x, mouthY + radius * 0.30f, center.x + radius * 0.24f, mouthY - radius * 0.04f)
            }
            drawPath(path, mouthColor, style = Stroke(width = radius * 0.075f, cap = StrokeCap.Round))
        }
        OrbEmotion.SPEAKING -> {
            // Mouth opens with the TTS audio level.
            val open = radius * (0.06f + level * 0.22f)
            drawRoundRect(
                color = mouthColor,
                topLeft = Offset(center.x - radius * 0.16f, mouthY - open / 2f),
                size = Size(radius * 0.32f, open),
                cornerRadius = CornerRadius(radius * 0.16f, open / 2f),
            )
        }
        OrbEmotion.SAD -> {
            val path = Path().apply {
                moveTo(center.x - radius * 0.16f, mouthY + radius * 0.08f)
                quadraticBezierTo(center.x, mouthY - radius * 0.10f, center.x + radius * 0.16f, mouthY + radius * 0.08f)
            }
            drawPath(path, mouthColor, style = Stroke(width = radius * 0.065f, cap = StrokeCap.Round))
        }
        OrbEmotion.CONFUSED -> {
            // Small wavy mouth: unsure, not smiling.
            val path = Path().apply {
                moveTo(center.x - radius * 0.16f, mouthY)
                quadraticBezierTo(
                    center.x - radius * 0.08f, mouthY - radius * 0.09f,
                    center.x, mouthY,
                )
                quadraticBezierTo(
                    center.x + radius * 0.08f, mouthY + radius * 0.09f,
                    center.x + radius * 0.16f, mouthY,
                )
            }
            drawPath(path, mouthColor, style = Stroke(width = radius * 0.065f, cap = StrokeCap.Round))
        }
        else -> {
            // Idle/listening/thinking: soft small smile.
            val path = Path().apply {
                moveTo(center.x - radius * 0.15f, mouthY)
                quadraticBezierTo(center.x, mouthY + radius * 0.13f, center.x + radius * 0.15f, mouthY)
            }
            drawPath(path, mouthColor, style = Stroke(width = radius * 0.065f, cap = StrokeCap.Round))
        }
    }
}

/** Human-readable status line for the current orb emotion. */
internal fun orbStatusText(emotion: OrbEmotion): String = when (emotion) {
    OrbEmotion.IDLE -> "Ready when you are"
    OrbEmotion.LISTENING -> "Listening…"
    OrbEmotion.THINKING -> "Thinking through your question"
    OrbEmotion.ACTING -> "Working on it"
    OrbEmotion.SPEAKING -> "Speaking"
    OrbEmotion.HAPPY -> "Happy to help"
    OrbEmotion.SAD -> "I'm sorry about that"
    OrbEmotion.CONFUSED -> "Let me make sure I understood"
    OrbEmotion.ERROR -> "Something interrupted that"
}
