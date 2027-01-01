package ai.shyly.assistant.ui.orb

import android.media.AudioManager
import android.media.ToneGenerator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/** Short premium tap/click sounds for orb + agent actions. */
object OrbSounds {
    private var tone: ToneGenerator? = null
    @Synchronized
    fun click() {
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 35).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP, 45)
        }
    }
    @Synchronized
    fun success() {
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 35).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_ACK, 90)
        }
    }
}

/**
 * Shyly Live Orb (7.0) — original fluid voice orb, no face/mascot.
 * Layered moving colour blobs inside a glass sphere, rotating orbit arcs,
 * breathing scale, audio-reactive core. States: idle breathe, listening
 * fast pulse, thinking swirl, speaking audio wave, acting/tapping ripple.
 */
@Composable
fun LiveOrb(
    mood: MascotMood,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
    reducedMotion: Boolean = false,
) {
    val transition = rememberInfiniteTransition(label = "live orb")
    val speed = when (mood) {
        MascotMood.LISTENING, MascotMood.CONTROLLER -> 1400
        MascotMood.THINKING -> 2200
        MascotMood.SPEAKING -> 1800
        else -> 4200
    }
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(tween(if (reducedMotion) 12000 else speed, easing = LinearEasing), RepeatMode.Restart),
        label = "orb phase",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.97f, targetValue = 1.03f,
        animationSpec = infiniteRepeatable(tween(if (reducedMotion) 4000 else 2100), RepeatMode.Reverse),
        label = "orb breathe",
    )
    val (c1, c2, c3) = when (mood) {
        MascotMood.LISTENING -> Triple(Color(0xFF35E0FF), Color(0xFF3D7BFF), Color(0xFF8B5CFF))
        MascotMood.THINKING -> Triple(Color(0xFF8B5CFF), Color(0xFFFF7AC6), Color(0xFF35E0FF))
        MascotMood.SPEAKING, MascotMood.HAPPY -> Triple(Color(0xFF2EE6A8), Color(0xFF35E0FF), Color(0xFF3D7BFF))
        MascotMood.CONTROLLER -> Triple(Color(0xFFFFB84D), Color(0xFFFF7AC6), Color(0xFF8B5CFF))
        MascotMood.ERROR, MascotMood.CONFUSED -> Triple(Color(0xFFFF8A7A), Color(0xFFFFB84D), Color(0xFF8B5CFF))
        MascotMood.SECURITY -> Triple(Color(0xFF2EE6A8), Color(0xFF35E0FF), Color(0xFF8B5CFF))
        else -> Triple(Color(0xFF35E0FF), Color(0xFF8B5CFF), Color(0xFFFF7AC6))
    }
    Canvas(modifier) {
        val r = size.minDimension / 2f * breathe
        val c = Offset(size.width / 2f, size.height / 2f)
        val audio = audioLevel.coerceIn(0f, 1f)
        // outer glow
        drawCircle(Brush.radialGradient(listOf(c2.copy(alpha = 0.35f), Color.Transparent), c, r * 1.45f), r * 1.45f, c)
        // glass sphere base
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFF1B2A52), Color(0xFF0A1128), Color(0xFF05070D)),
                Offset(c.x - r * 0.3f, c.y - r * 0.35f), r * 1.4f,
            ), r, c,
        )
        // fluid blobs orbiting inside
        val cols = listOf(c1, c2, c3)
        for (i in 0..2) {
            val a = phase + i * 2.094f
            val dist = r * (0.34f + 0.10f * sin(phase * 1.7f + i))
            val p = Offset(c.x + cos(a) * dist, c.y + sin(a * 1.13f) * dist * 0.82f)
            val br = r * (0.52f + audio * 0.18f)
            drawCircle(Brush.radialGradient(listOf(cols[i].copy(alpha = 0.85f), Color.Transparent), p, br), br, p)
        }
        // bright core, audio reactive
        val coreR = r * (0.30f + audio * 0.22f + 0.03f * sin(phase * 2f))
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), c1.copy(alpha = 0.55f), Color.Transparent), c, coreR * 1.8f), coreR * 1.8f, c)
        // rotating orbit arcs
        val arcR = r * 1.06f
        for (i in 0..1) {
            drawArc(
                brush = Brush.sweepGradient(listOf(Color.Transparent, cols[i], Color.Transparent), c),
                startAngle = (phase * 57.3f + i * 180f) % 360f,
                sweepAngle = 130f, useCenter = false,
                topLeft = Offset(c.x - arcR, c.y - arcR),
                size = androidx.compose.ui.geometry.Size(arcR * 2, arcR * 2),
                style = Stroke(width = r * 0.045f, cap = StrokeCap.Round),
            )
        }
        // glass rim + highlight
        drawCircle(Color.White.copy(alpha = 0.28f), r, c, style = Stroke(width = r * 0.02f))
        drawCircle(Color.White.copy(alpha = 0.75f), r * 0.09f, Offset(c.x - r * 0.38f, c.y - r * 0.48f))
        // acting ripple ring
        if (mood == MascotMood.CONTROLLER || mood == MascotMood.LISTENING) {
            val ripple = r * (1.08f + 0.10f * (0.5f + 0.5f * sin(phase * 3f)))
            drawCircle(c1.copy(alpha = 0.35f), ripple, c, style = Stroke(width = r * 0.03f))
        }
    }
}
