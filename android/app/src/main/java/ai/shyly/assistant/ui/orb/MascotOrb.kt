package ai.shyly.assistant.ui.orb

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin


/** Blendable visual parameters so mood changes morph instead of snapping. */
private data class MascotParams(
    val glow: Float,        // halo strength 0..1
    val warmth: Float,      // 0 cyan/pink/violet, 1 amber (error)
    val bounce: Float,      // idle bounce amplitude factor
    val eyeOpen: Float,     // 1 open, 0 closed-arc (happy/music/sleepy)
    val eyeScale: Float,
    val lookX: Float,       // gaze, in body radii
    val lookY: Float,
    val tiltDeg: Float,     // whole-body tilt
    val mouthOpen: Float,   // 0 smile, 1 open (speaking / singing)
    val blush: Float,
    val sparkle: Float,
)

private fun mascotParamsFor(mood: MascotMood): MascotParams = when (mood) {
    MascotMood.IDLE -> MascotParams(0.55f, 0f, 0.6f, 1f, 1f, 0f, 0f, 0f, 0.1f, 0.7f, 0.5f)
    MascotMood.LISTENING -> MascotParams(0.95f, 0f, 0.35f, 1f, 1.12f, 0f, -0.02f, 0f, 0.15f, 0.7f, 0.6f)
    MascotMood.THINKING -> MascotParams(0.7f, 0.05f, 0.3f, 0.85f, 0.95f, 0.08f, -0.09f, -3f, 0.05f, 0.5f, 0.8f)
    MascotMood.SPEAKING -> MascotParams(0.9f, 0.05f, 0.7f, 1f, 1.02f, 0f, 0f, 0f, 1f, 0.8f, 0.6f)
    MascotMood.HAPPY -> MascotParams(1f, 0.15f, 1.3f, 0f, 1.05f, 0f, -0.03f, 0f, 0.55f, 1f, 1f)
    MascotMood.MUSIC -> MascotParams(1f, 0.1f, 1.2f, 0f, 1.05f, 0f, -0.02f, 2f, 0.6f, 1f, 1f)
    MascotMood.VIDEO -> MascotParams(0.85f, 0.1f, 0.8f, 1f, 1.05f, 0f, 0.01f, 0f, 0.45f, 0.9f, 0.7f)
    MascotMood.CONTROLLER -> MascotParams(0.85f, 0f, 0.7f, 1f, 1f, 0f, 0f, 0f, 0.3f, 0.6f, 0.6f)
    MascotMood.SECURITY -> MascotParams(0.95f, 0.05f, 0.9f, 0f, 1.05f, 0f, -0.02f, 0f, 0.5f, 0.9f, 1f)
    MascotMood.SLEEPY -> MascotParams(0.45f, 0.1f, 0.25f, 0f, 0.95f, 0f, 0.04f, 3f, 0.08f, 0.8f, 0.35f)
    MascotMood.ERROR -> MascotParams(0.65f, 0.32f, 0.35f, 0.85f, 1.18f, 0f, 0.05f, -2f, 0.05f, 0.95f, 0.4f)
    MascotMood.CONFUSED -> MascotParams(0.65f, 0.12f, 0.45f, 0.95f, 1.1f, -0.07f, -0.03f, 5f, 0.2f, 0.8f, 0.45f)
}

private fun lerpParams(a: MascotParams, b: MascotParams, t: Float): MascotParams {
    fun m(x: Float, y: Float) = x + (y - x) * t
    return MascotParams(
        m(a.glow, b.glow), m(a.warmth, b.warmth), m(a.bounce, b.bounce),
        m(a.eyeOpen, b.eyeOpen), m(a.eyeScale, b.eyeScale), m(a.lookX, b.lookX),
        m(a.lookY, b.lookY), m(a.tiltDeg, b.tiltDeg), m(a.mouthOpen, b.mouthOpen),
        m(a.blush, b.blush), m(a.sparkle, b.sparkle),
    )
}

/**
 * SHYLY mascot: a cute translucent cat-blob drawn entirely with Compose
 * Canvas (no PNG). Rounded blob body, cat ears, tiny arms/feet, blush and
 * sparkles over a cyan → pink → violet glow. Outfit moods add props:
 * MUSIC headphones + notes, VIDEO glasses + popcorn, CONTROLLER headset +
 * wrench/gear, SECURITY wings + key, SLEEPY cloud + Zzz.
 *
 * Mood changes spring between parameter sets and cross-fade outfits.
 * [audioLevel] (0..1, mic or TTS) scales the body and mouth — input, so it
 * stays live even under [reducedMotion], which freezes bounce/blink/twinkle
 * and makes mood transitions instant.
 */
@Composable
fun MascotOrb(
    mood: MascotMood,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
    reducedMotion: Boolean = false,
) {
    // Frame clock (phase 0..1, ~2.8s loop), read only inside draw.
    val phase = remember { Animatable(0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            phase.snapTo(0.15f)
            return@LaunchedEffect
        }
        var last = withFrameMillis { it }
        while (true) {
            val frame = withFrameMillis { it }
            val dt = (frame - last).coerceIn(0L, 64L).toFloat()
            last = frame
            if (dt > 0f) phase.snapTo((phase.value + dt / 2800f) % 1f)
        }
    }

    // Blink: brief soft dips, held open under reduced motion / closed-eye moods.
    val blink = remember { Animatable(1f) }
    LaunchedEffect(reducedMotion, mood) {
        if (reducedMotion) {
            blink.snapTo(1f)
            return@LaunchedEffect
        }
        blink.snapTo(1f)
        while (true) {
            kotlinx.coroutines.delay(if (mood == MascotMood.THINKING) 2100L else 3400L)
            blink.animateTo(0.06f, tween(85))
            kotlinx.coroutines.delay(105)
            blink.animateTo(1f, tween(165))
        }
    }

    // Fluid spring mood transition with outfit cross-fade.
    var fromMood by remember { mutableStateOf(mood) }
    var toMood by remember { mutableStateOf(mood) }
    val transition = remember { Animatable(1f) }
    LaunchedEffect(mood, reducedMotion) {
        if (mood == toMood && transition.value >= 1f) return@LaunchedEffect
        fromMood = if (transition.value >= 0.5f) toMood else fromMood
        toMood = mood
        if (reducedMotion) {
            fromMood = mood
            transition.snapTo(1f)
        } else {
            transition.snapTo(0f)
            transition.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 210f))
        }
    }

    val level by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(90),
        label = "mascot audio level",
    )

    Canvas(
        modifier
            .size(220.dp)
            .semantics { contentDescription = "Shyly mascot, ${mood.name.lowercase()}" },
    ) {
        val t = transition.value.coerceIn(0f, 1f)
        drawMascot(
            params = lerpParams(mascotParamsFor(fromMood), mascotParamsFor(toMood), t),
            fromMood = fromMood,
            toMood = toMood,
            outfitT = t,
            phase = phase.value,
            blink = blink.value,
            level = level,
        )
    }
}

// ---------------------------------------------------------------------------
// Drawing. Unit space: body radius R around center C; everything scales.
// ---------------------------------------------------------------------------

private val Cyan = Color(0xFF5EE7FF)
private val Pink = Color(0xFFFF9AD5)
private val Violet = Color(0xFF9D7BFF)
private val Mint = Color(0xFF7CF2C8)
private val Amber = Color(0xFFFFB86B)
private val Ink = Color(0xFF1B2340)

private fun DrawScope.drawMascot(
    params: MascotParams,
    fromMood: MascotMood,
    toMood: MascotMood,
    outfitT: Float,
    phase: Float,
    blink: Float,
    level: Float,
) {
    val twoPi = (2.0 * PI).toFloat()
    val bounceSin = sin(phase * twoPi)
    val audioScale = 1f + level * 0.055f
    val r = size.minDimension * 0.315f * audioScale
    val c = Offset(
        size.width / 2f,
        size.height / 2f - abs(bounceSin) * r * 0.07f * params.bounce + r * 0.04f,
    )
    val warm = params.warmth
    val cyan = lerp(Cyan, Amber, warm)
    val pink = lerp(Pink, Color(0xFFFFC98A), warm)
    val violet = lerp(Violet, Color(0xFFE08A5A), warm)

    // Halo glow.
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to violet.copy(alpha = 0.34f * params.glow),
                0.55f to cyan.copy(alpha = 0.16f * params.glow),
                1f to Color.Transparent,
            ),
            center = c,
            radius = r * 1.75f,
        ),
        radius = r * 1.75f,
        center = c,
    )
    // Ground shadow (shrinks as she bounces up).
    drawOval(
        color = Color.Black.copy(alpha = 0.22f - abs(bounceSin) * 0.05f * params.bounce),
        topLeft = Offset(c.x - r * 0.72f, c.y + r * 1.08f),
        size = Size(r * 1.44f, r * 0.22f),
    )

    // Behind-body outfits first (wings, cloud), then body, then props.
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.SECURITY)?.let { drawWings(c, r, phase, it) }
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.SLEEPY)?.let { drawCloud(c, r, it) }

    rotate(params.tiltDeg + bounceSin * 1.6f * params.bounce, pivot = c) {
        drawEars(c, r, cyan, pink, violet)
        drawFeet(c, r, violet)
        drawBody(c, r, cyan, pink, violet, params, phase)
        drawArms(c, r, cyan, violet, phase, params.bounce, toMood)
        drawFace(c, r, params, blink, phase, level, toMood)
    }

    // Foreground outfits / state props (cross-faded).
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.MUSIC)?.let {
        drawHeadphones(c, r, pink, violet, it); drawMusicNotes(c, r, phase, it)
    }
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.VIDEO)?.let {
        drawGlasses(c, r, it); drawPopcorn(c, r, it)
    }
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.CONTROLLER)?.let {
        drawHeadset(c, r, cyan, it); drawGearAndWrench(c, r, phase, it)
    }
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.SECURITY)?.let { drawKey(c, r, phase, it) }
    outfitAlpha(fromMood, toMood, outfitT, MascotMood.SLEEPY)?.let { drawZzz(c, r, phase, it) }
    when (toMood) {
        MascotMood.LISTENING -> drawListenArcs(c, r, phase, cyan, outfitT)
        MascotMood.THINKING -> drawOrbitDots(c, r, phase, violet, outfitT)
        MascotMood.SPEAKING -> drawSpeakBars(c, r, phase, level, cyan, pink, outfitT)
        MascotMood.HAPPY -> drawHearts(c, r, phase, outfitT)
        MascotMood.ERROR -> drawSweatDrop(c, r, phase, outfitT)
        MascotMood.CONFUSED -> drawQuestionMark(c, r, phase, outfitT)
        else -> Unit
    }
    drawSparkles(c, r, phase, params.sparkle)
}

/** Cross-fade alpha for [outfit] given the from→to transition, or null if absent. */
private fun outfitAlpha(from: MascotMood, to: MascotMood, t: Float, outfit: MascotMood): Float? {
    val a = when {
        from == outfit && to == outfit -> 1f
        to == outfit -> t
        from == outfit -> 1f - t
        else -> return null
    }
    return a.coerceIn(0f, 1f).takeIf { it > 0.01f }
}

private fun blobPath(c: Offset, rx: Float, ry: Float): Path = Path().apply {
    // Squircle-ish blob: wider cheeks, softly flattened bottom.
    moveTo(c.x, c.y - ry)
    cubicTo(c.x + rx * 0.62f, c.y - ry, c.x + rx, c.y - ry * 0.55f, c.x + rx, c.y + ry * 0.08f)
    cubicTo(c.x + rx, c.y + ry * 0.62f, c.x + rx * 0.58f, c.y + ry, c.x, c.y + ry)
    cubicTo(c.x - rx * 0.58f, c.y + ry, c.x - rx, c.y + ry * 0.62f, c.x - rx, c.y + ry * 0.08f)
    cubicTo(c.x - rx, c.y - ry * 0.55f, c.x - rx * 0.62f, c.y - ry, c.x, c.y - ry)
    close()
}

private fun DrawScope.drawEars(c: Offset, r: Float, cyan: Color, pink: Color, violet: Color) {
    for (side in listOf(-1f, 1f)) {
        val baseX = c.x + side * r * 0.58f
        val tip = Offset(c.x + side * r * 0.82f, c.y - r * 1.22f)
        val ear = Path().apply {
            moveTo(baseX - side * r * 0.34f, c.y - r * 0.72f)
            quadraticBezierTo(tip.x, tip.y, baseX + side * r * 0.36f, c.y - r * 0.52f)
            quadraticBezierTo(baseX, c.y - r * 0.78f, baseX - side * r * 0.34f, c.y - r * 0.72f)
            close()
        }
        drawPath(
            ear,
            Brush.linearGradient(
                listOf(cyan.copy(alpha = 0.9f), violet.copy(alpha = 0.9f)),
                start = Offset(baseX, c.y - r * 1.2f),
                end = Offset(baseX, c.y - r * 0.5f),
            ),
        )
        // Inner ear.
        val inner = Path().apply {
            moveTo(baseX - side * r * 0.16f, c.y - r * 0.74f)
            quadraticBezierTo(
                c.x + side * r * 0.74f, c.y - r * 1.02f,
                baseX + side * r * 0.18f, c.y - r * 0.60f,
            )
            quadraticBezierTo(baseX, c.y - r * 0.80f, baseX - side * r * 0.16f, c.y - r * 0.74f)
            close()
        }
        drawPath(ear, Color.White.copy(alpha = 0.55f), style = Stroke(width = r * 0.035f))
        drawPath(inner, pink.copy(alpha = 0.85f))
    }
}

private fun DrawScope.drawFeet(c: Offset, r: Float, violet: Color) {
    for (side in listOf(-1f, 1f)) {
        drawOval(
            color = violet.copy(alpha = 0.85f),
            topLeft = Offset(c.x + side * r * 0.42f - r * 0.20f, c.y + r * 0.92f),
            size = Size(r * 0.40f, r * 0.20f),
        )
    }
}

private fun DrawScope.drawBody(
    c: Offset, r: Float, cyan: Color, pink: Color, violet: Color,
    params: MascotParams, phase: Float,
) {
    val squash = sin(phase * (2.0 * PI).toFloat()) * 0.012f * params.bounce
    val rx = r * (1.02f + squash)
    val ry = r * (0.98f - squash)
    val body = blobPath(c, rx, ry)
    // Translucent glass body: cyan top-left → pink mid → violet bottom-right.
    drawPath(
        body,
        Brush.linearGradient(
            colorStops = arrayOf(
                0f to cyan.copy(alpha = 0.92f),
                0.45f to lerp(cyan, pink, 0.55f).copy(alpha = 0.88f),
                0.78f to pink.copy(alpha = 0.86f),
                1f to violet.copy(alpha = 0.92f),
            ),
            start = Offset(c.x - rx, c.y - ry),
            end = Offset(c.x + rx, c.y + ry),
        ),
    )
    // Pale belly / inner light.
    drawOval(
        brush = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0f)),
            center = Offset(c.x, c.y + ry * 0.42f),
            radius = rx * 0.72f,
        ),
        topLeft = Offset(c.x - rx * 0.72f, c.y - ry * 0.30f),
        size = Size(rx * 1.44f, ry * 1.44f),
    )
    // Glass rim + specular highlight.
    drawPath(body, Color.White.copy(alpha = 0.45f), style = Stroke(width = r * 0.035f))
    rotate(-24f, pivot = Offset(c.x - rx * 0.42f, c.y - ry * 0.52f)) {
        drawOval(
            color = Color.White.copy(alpha = 0.75f),
            topLeft = Offset(c.x - rx * 0.62f, c.y - ry * 0.62f),
            size = Size(rx * 0.40f, ry * 0.20f),
        )
    }
    drawCircle(Color.White.copy(alpha = 0.8f), r * 0.045f, Offset(c.x - rx * 0.60f, c.y - ry * 0.28f))
}

private fun DrawScope.drawArms(
    c: Offset, r: Float, cyan: Color, violet: Color,
    phase: Float, bounce: Float, mood: MascotMood,
) {
    val wave = sin(phase * (2.0 * PI).toFloat() * 2f) * 10f * bounce
    for (side in listOf(-1f, 1f)) {
        // Raised waving arms when happy/music/security; relaxed otherwise.
        val raised = mood == MascotMood.HAPPY || mood == MascotMood.MUSIC || mood == MascotMood.SECURITY
        val shoulder = Offset(c.x + side * r * 0.92f, c.y + r * 0.18f)
        val angle = if (raised) side * (-38f + wave * side) else side * (24f + wave * 0.4f)
        rotate(angle, pivot = shoulder) {
            drawOval(
                brush = Brush.linearGradient(
                    listOf(cyan.copy(alpha = 0.9f), violet.copy(alpha = 0.9f)),
                    start = shoulder,
                    end = Offset(shoulder.x + side * r * 0.5f, shoulder.y + r * 0.3f),
                ),
                topLeft = Offset(shoulder.x + side * r * 0.10f - r * 0.17f, shoulder.y - r * 0.13f),
                size = Size(r * 0.52f, r * 0.26f),
            )
        }
    }
}

private fun DrawScope.drawFace(
    c: Offset, r: Float, params: MascotParams, blink: Float,
    phase: Float, level: Float, mood: MascotMood,
) {
    val eyeY = c.y - r * 0.08f + params.lookY * r
    val eyeDx = r * 0.36f
    val open = (params.eyeOpen * blink).coerceIn(0f, 1f)

    // Blush.
    for (side in listOf(-1f, 1f)) {
        drawOval(
            brush = Brush.radialGradient(
                listOf(Pink.copy(alpha = 0.75f * params.blush), Pink.copy(alpha = 0f)),
                center = Offset(c.x + side * r * 0.58f, c.y + r * 0.24f),
                radius = r * 0.24f,
            ),
            topLeft = Offset(c.x + side * r * 0.58f - r * 0.24f, c.y + r * 0.24f - r * 0.15f),
            size = Size(r * 0.48f, r * 0.30f),
        )
    }

    // Eyes: big glossy ovals cross-fading to closed smiling arcs.
    for (side in listOf(-1f, 1f)) {
        val ex = c.x + side * eyeDx + params.lookX * r
        val uneven = if (mood == MascotMood.CONFUSED && side > 0) 0.72f else 1f
        val ew = r * 0.155f * params.eyeScale
        val eh = r * 0.21f * params.eyeScale * uneven
        if (open > 0.03f) {
            val h = (eh * 2f * open).coerceAtLeast(r * 0.02f)
            drawOval(
                color = Ink.copy(alpha = 0.92f),
                topLeft = Offset(ex - ew, eyeY - h / 2f),
                size = Size(ew * 2f, h),
            )
            if (open > 0.45f) {
                drawCircle(Color.White, r * 0.052f, Offset(ex - ew * 0.32f, eyeY - eh * 0.38f))
                drawCircle(
                    Color.White.copy(alpha = 0.85f), r * 0.028f,
                    Offset(ex + ew * 0.30f, eyeY + eh * 0.30f),
                )
            }
        }
        if (open < 0.97f) {
            // Closed arc (∩ happy, ∪ sleepy handled by mood curve sign).
            val arcAlpha = 1f - open
            val dip = if (mood == MascotMood.SLEEPY || mood == MascotMood.ERROR) 1f else -1f
            val arc = Path().apply {
                moveTo(ex - ew * 1.15f, eyeY)
                quadraticBezierTo(ex, eyeY + dip * eh * 1.15f, ex + ew * 1.15f, eyeY)
            }
            drawPath(
                arc, Ink.copy(alpha = 0.9f * arcAlpha),
                style = Stroke(width = r * 0.055f, cap = StrokeCap.Round),
            )
        }
    }

    // Mouth: smile arc → open oval (speaking/singing, audio-reactive).
    val mouthY = c.y + r * 0.30f
    val talk = if (mood == MascotMood.SPEAKING || mood == MascotMood.MUSIC) {
        (0.35f + 0.65f * maxOf(level, abs(sin(phase * (2.0 * PI).toFloat() * 3f)) * 0.55f))
    } else {
        1f
    }
    val openAmt = (params.mouthOpen * talk).coerceIn(0f, 1f)
    if (mood == MascotMood.CONFUSED) {
        drawCircle(Ink.copy(alpha = 0.85f), r * 0.055f, Offset(c.x + r * 0.05f, mouthY))
    } else if (mood == MascotMood.ERROR) {
        val frown = Path().apply {
            moveTo(c.x - r * 0.13f, mouthY + r * 0.05f)
            quadraticBezierTo(c.x, mouthY - r * 0.06f, c.x + r * 0.13f, mouthY + r * 0.05f)
        }
        drawPath(frown, Ink.copy(alpha = 0.85f), style = Stroke(r * 0.045f, cap = StrokeCap.Round))
    } else {
        val mw = r * (0.16f + 0.05f * openAmt)
        val mh = r * (0.05f + 0.17f * openAmt)
        // Smile underlay fades as the mouth opens.
        val smile = Path().apply {
            moveTo(c.x - mw, mouthY - mh * 0.4f)
            quadraticBezierTo(c.x, mouthY + mh * 1.5f, c.x + mw, mouthY - mh * 0.4f)
        }
        drawPath(
            smile, Ink.copy(alpha = 0.88f * (1f - openAmt * 0.75f)),
            style = Stroke(r * 0.05f, cap = StrokeCap.Round),
        )
        if (openAmt > 0.18f) {
            drawOval(
                color = Color(0xFF7A2E4D).copy(alpha = 0.92f * openAmt),
                topLeft = Offset(c.x - mw * 0.72f, mouthY - mh * 0.55f),
                size = Size(mw * 1.44f, mh * 1.5f),
            )
            drawOval( // tongue
                color = Pink.copy(alpha = 0.95f * openAmt),
                topLeft = Offset(c.x - mw * 0.42f, mouthY + mh * 0.35f),
                size = Size(mw * 0.84f, mh * 0.55f),
            )
        }
    }
    // Tiny fang.
    val fang = Path().apply {
        moveTo(c.x - r * 0.10f, mouthY + r * 0.045f)
        lineTo(c.x - r * 0.055f, mouthY + r * 0.13f)
        lineTo(c.x - r * 0.015f, mouthY + r * 0.04f)
        close()
    }
    drawPath(fang, Color.White.copy(alpha = 0.95f))
}

// --- Outfits ---------------------------------------------------------------

private fun DrawScope.drawHeadphones(c: Offset, r: Float, pink: Color, violet: Color, alpha: Float) {
    drawArc(
        brush = Brush.horizontalGradient(listOf(pink.copy(alpha), violet.copy(alpha))),
        startAngle = 180f, sweepAngle = 180f, useCenter = false,
        topLeft = Offset(c.x - r * 1.08f, c.y - r * 1.28f),
        size = Size(r * 2.16f, r * 2.16f),
        style = Stroke(width = r * 0.13f, cap = StrokeCap.Round),
    )
    for (side in listOf(-1f, 1f)) {
        val cup = Offset(c.x + side * r * 1.08f, c.y - r * 0.16f)
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(pink.copy(alpha), violet.copy(alpha)),
                start = cup, end = Offset(cup.x, cup.y + r * 0.6f),
            ),
            topLeft = Offset(cup.x - r * 0.17f, cup.y - r * 0.30f),
            size = Size(r * 0.34f, r * 0.62f),
            cornerRadius = CornerRadius(r * 0.16f),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.55f * alpha),
            topLeft = Offset(cup.x - r * 0.17f, cup.y - r * 0.30f),
            size = Size(r * 0.34f, r * 0.62f),
            cornerRadius = CornerRadius(r * 0.16f),
            style = Stroke(width = r * 0.03f),
        )
        drawCircle(Mint.copy(alpha), r * 0.07f, Offset(cup.x, cup.y + r * 0.01f))
    }
}

private fun DrawScope.drawMusicNotes(c: Offset, r: Float, phase: Float, alpha: Float) {
    val notes = listOf(
        Triple(-1.45f, -0.95f, Cyan), Triple(1.5f, -1.1f, Pink), Triple(1.42f, 0.25f, Mint),
    )
    notes.forEachIndexed { i, (dx, dy, color) ->
        val bob = sin((phase + i * 0.33f) * (2.0 * PI).toFloat()) * r * 0.09f
        val head = Offset(c.x + dx * r, c.y + dy * r + bob)
        rotate(-14f, pivot = head) {
            drawOval(color.copy(alpha), Offset(head.x - r * 0.11f, head.y - r * 0.08f), Size(r * 0.22f, r * 0.16f))
        }
        drawLine(
            color.copy(alpha), Offset(head.x + r * 0.10f, head.y - r * 0.02f),
            Offset(head.x + r * 0.10f, head.y - r * 0.42f),
            strokeWidth = r * 0.045f, cap = StrokeCap.Round,
        )
        val flag = Path().apply {
            moveTo(head.x + r * 0.10f, head.y - r * 0.42f)
            quadraticBezierTo(
                head.x + r * 0.30f, head.y - r * 0.34f,
                head.x + r * 0.24f, head.y - r * 0.16f,
            )
            quadraticBezierTo(head.x + r * 0.16f, head.y - r * 0.28f, head.x + r * 0.10f, head.y - r * 0.26f)
            close()
        }
        drawPath(flag, color.copy(alpha))
    }
}

private fun DrawScope.drawGlasses(c: Offset, r: Float, alpha: Float) {
    val lensY = c.y - r * 0.30f
    for (side in listOf(-1f, 1f)) {
        val lx = c.x + side * r * 0.37f
        drawRoundRect(
            color = Violet.copy(alpha = 0.22f * alpha),
            topLeft = Offset(lx - r * 0.30f, lensY),
            size = Size(r * 0.60f, r * 0.46f),
            cornerRadius = CornerRadius(r * 0.14f),
        )
        drawRoundRect(
            color = Ink.copy(alpha = 0.88f * alpha),
            topLeft = Offset(lx - r * 0.30f, lensY),
            size = Size(r * 0.60f, r * 0.46f),
            cornerRadius = CornerRadius(r * 0.14f),
            style = Stroke(width = r * 0.055f),
        )
        drawLine( // temple arm
            Ink.copy(alpha = 0.88f * alpha),
            Offset(lx + side * r * 0.30f, lensY + r * 0.10f),
            Offset(c.x + side * r * 1.02f, lensY + r * 0.02f),
            strokeWidth = r * 0.05f, cap = StrokeCap.Round,
        )
        drawLine( // lens shine
            Color.White.copy(alpha = 0.65f * alpha),
            Offset(lx - r * 0.16f, lensY + r * 0.36f),
            Offset(lx + r * 0.08f, lensY + r * 0.10f),
            strokeWidth = r * 0.05f, cap = StrokeCap.Round,
        )
    }
    drawLine(
        Ink.copy(alpha = 0.88f * alpha),
        Offset(c.x - r * 0.08f, lensY + r * 0.12f), Offset(c.x + r * 0.08f, lensY + r * 0.12f),
        strokeWidth = r * 0.055f, cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawPopcorn(c: Offset, r: Float, alpha: Float) {
    val bx = c.x + r * 0.52f
    val by = c.y + r * 0.52f
    // Puffs.
    listOf(-0.20f to 0f, 0f to -0.13f, 0.20f to 0f, -0.10f to -0.06f, 0.11f to -0.07f).forEach { (dx, dy) ->
        drawCircle(Color(0xFFFFF3D6).copy(alpha), r * 0.13f, Offset(bx + dx * r, by + dy * r))
        drawCircle(Amber.copy(alpha = 0.5f * alpha), r * 0.05f, Offset(bx + dx * r, by + dy * r - r * 0.03f))
    }
    // Striped tub.
    val tub = Path().apply {
        moveTo(bx - r * 0.30f, by + r * 0.04f)
        lineTo(bx + r * 0.30f, by + r * 0.04f)
        lineTo(bx + r * 0.22f, by + r * 0.52f)
        lineTo(bx - r * 0.22f, by + r * 0.52f)
        close()
    }
    drawPath(tub, Color.White.copy(alpha))
    for (i in -1..1) {
        val stripe = Path().apply {
            moveTo(bx + i * r * 0.17f - r * 0.055f, by + r * 0.04f)
            lineTo(bx + i * r * 0.17f + r * 0.055f, by + r * 0.04f)
            lineTo(bx + i * r * 0.145f + r * 0.045f, by + r * 0.52f)
            lineTo(bx + i * r * 0.145f - r * 0.045f, by + r * 0.52f)
            close()
        }
        drawPath(stripe, Color(0xFFFF6B8A).copy(alpha))
    }
}

private fun DrawScope.drawHeadset(c: Offset, r: Float, cyan: Color, alpha: Float) {
    drawArc(
        color = Ink.copy(alpha = 0.85f * alpha),
        startAngle = 195f, sweepAngle = 150f, useCenter = false,
        topLeft = Offset(c.x - r * 1.06f, c.y - r * 1.24f),
        size = Size(r * 2.12f, r * 2.12f),
        style = Stroke(width = r * 0.09f, cap = StrokeCap.Round),
    )
    for (side in listOf(-1f, 1f)) {
        drawRoundRect(
            color = cyan.copy(alpha),
            topLeft = Offset(c.x + side * r * 1.06f - r * 0.13f, c.y - r * 0.38f),
            size = Size(r * 0.26f, r * 0.46f),
            cornerRadius = CornerRadius(r * 0.12f),
        )
    }
    // Mic boom to the mouth.
    val boom = Path().apply {
        moveTo(c.x + r * 1.06f, c.y + r * 0.06f)
        quadraticBezierTo(c.x + r * 0.95f, c.y + r * 0.52f, c.x + r * 0.42f, c.y + r * 0.48f)
    }
    drawPath(boom, Ink.copy(alpha = 0.85f * alpha), style = Stroke(r * 0.05f, cap = StrokeCap.Round))
    drawCircle(Pink.copy(alpha), r * 0.075f, Offset(c.x + r * 0.40f, c.y + r * 0.48f))
}

private fun DrawScope.drawGearAndWrench(c: Offset, r: Float, phase: Float, alpha: Float) {
    // Gear, top-right, slowly turning.
    val g = Offset(c.x + r * 1.38f, c.y - r * 0.92f)
    rotate(phase * 90f, pivot = g) {
        for (i in 0 until 8) {
            val a = i * (2.0 * PI / 8.0)
            drawLine(
                Color(0xFFB9C6E8).copy(alpha),
                Offset(g.x + cos(a).toFloat() * r * 0.16f, g.y + sin(a).toFloat() * r * 0.16f),
                Offset(g.x + cos(a).toFloat() * r * 0.27f, g.y + sin(a).toFloat() * r * 0.27f),
                strokeWidth = r * 0.10f, cap = StrokeCap.Round,
            )
        }
    }
    drawCircle(Color(0xFFB9C6E8).copy(alpha), r * 0.19f, g)
    drawCircle(Ink.copy(alpha = 0.55f * alpha), r * 0.085f, g)
    // Wrench in the right paw.
    val w = Offset(c.x + r * 1.28f, c.y + r * 0.42f)
    rotate(32f + sin(phase * (2.0 * PI).toFloat()) * 6f, pivot = w) {
        drawLine(
            Color(0xFFD7DEEF).copy(alpha), Offset(w.x, w.y - r * 0.34f), Offset(w.x, w.y + r * 0.34f),
            strokeWidth = r * 0.11f, cap = StrokeCap.Round,
        )
        drawArc(
            color = Color(0xFFD7DEEF).copy(alpha),
            startAngle = -55f, sweepAngle = 290f, useCenter = false,
            topLeft = Offset(w.x - r * 0.17f, w.y - r * 0.58f),
            size = Size(r * 0.34f, r * 0.34f),
            style = Stroke(width = r * 0.11f, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawWings(c: Offset, r: Float, phase: Float, alpha: Float) {
    val flap = sin(phase * (2.0 * PI).toFloat() * 2f) * 7f
    for (side in listOf(-1f, 1f)) {
        val root = Offset(c.x + side * r * 0.78f, c.y - r * 0.18f)
        rotate(side * (-14f - flap), pivot = root) {
            // Three layered feathers.
            for (i in 0..2) {
                val len = r * (0.95f - i * 0.20f)
                val drop = r * i * 0.20f
                val feather = Path().apply {
                    moveTo(root.x, root.y + drop)
                    quadraticBezierTo(
                        root.x + side * len * 0.75f, root.y - r * 0.42f + drop,
                        root.x + side * len, root.y + drop * 0.6f,
                    )
                    quadraticBezierTo(
                        root.x + side * len * 0.45f, root.y + r * 0.16f + drop,
                        root.x, root.y + drop + r * 0.10f,
                    )
                    close()
                }
                drawPath(
                    feather,
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = (0.92f - i * 0.16f) * alpha),
                            lerp(Cyan, Violet, i / 2f).copy(alpha = (0.75f - i * 0.12f) * alpha),
                        ),
                        start = root,
                        end = Offset(root.x + side * len, root.y),
                    ),
                )
            }
        }
    }
}

private fun DrawScope.drawKey(c: Offset, r: Float, phase: Float, alpha: Float) {
    val bob = sin(phase * (2.0 * PI).toFloat() * 2f) * r * 0.04f
    val k = Offset(c.x - r * 1.34f, c.y + r * 0.30f + bob)
    val gold = Color(0xFFFFD166)
    rotate(-28f, pivot = k) {
        drawCircle(gold.copy(alpha), r * 0.17f, Offset(k.x, k.y - r * 0.30f), style = Stroke(r * 0.085f))
        drawLine(
            gold.copy(alpha), Offset(k.x, k.y - r * 0.14f), Offset(k.x, k.y + r * 0.38f),
            strokeWidth = r * 0.085f, cap = StrokeCap.Round,
        )
        drawLine(
            gold.copy(alpha), Offset(k.x, k.y + r * 0.22f), Offset(k.x + r * 0.17f, k.y + r * 0.22f),
            strokeWidth = r * 0.075f, cap = StrokeCap.Round,
        )
        drawLine(
            gold.copy(alpha), Offset(k.x, k.y + r * 0.38f), Offset(k.x + r * 0.20f, k.y + r * 0.38f),
            strokeWidth = r * 0.075f, cap = StrokeCap.Round,
        )
    }
    drawSparkle(Offset(k.x - r * 0.24f, k.y - r * 0.52f), r * 0.11f, gold.copy(alpha))
}

private fun DrawScope.drawCloud(c: Offset, r: Float, alpha: Float) {
    val baseY = c.y + r * 1.02f
    val puffs = listOf(
        Triple(-0.78f, 0.02f, 0.34f), Triple(-0.38f, -0.14f, 0.44f),
        Triple(0.05f, -0.20f, 0.50f), Triple(0.48f, -0.12f, 0.42f),
        Triple(0.84f, 0.04f, 0.32f),
    )
    puffs.forEach { (dx, dy, rad) ->
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.95f * alpha), lerp(Cyan, Violet, 0.5f).copy(alpha = 0.55f * alpha)),
                center = Offset(c.x + dx * r, baseY + dy * r),
                radius = rad * r,
            ),
            radius = rad * r,
            center = Offset(c.x + dx * r, baseY + dy * r),
        )
    }
    drawOval(
        color = Color.White.copy(alpha = 0.85f * alpha),
        topLeft = Offset(c.x - r * 1.05f, baseY - r * 0.05f),
        size = Size(r * 2.1f, r * 0.42f),
    )
}

private fun DrawScope.drawZzz(c: Offset, r: Float, phase: Float, alpha: Float) {
    for (i in 0..2) {
        val drift = ((phase + i * 0.33f) % 1f)
        val s = r * (0.13f + i * 0.07f)
        val origin = Offset(
            c.x + r * (0.95f + i * 0.30f),
            c.y - r * (0.85f + i * 0.34f) - drift * r * 0.12f,
        )
        val a = alpha * (1f - drift * 0.55f)
        val z = Path().apply {
            moveTo(origin.x - s, origin.y - s)
            lineTo(origin.x + s, origin.y - s)
            lineTo(origin.x - s, origin.y + s)
            lineTo(origin.x + s, origin.y + s)
        }
        drawPath(
            z, lerp(Cyan, Violet, i / 2f).copy(alpha = a),
            style = Stroke(width = r * 0.05f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

// --- State props -----------------------------------------------------------

private fun DrawScope.drawListenArcs(c: Offset, r: Float, phase: Float, color: Color, alpha: Float) {
    for (side in listOf(-1f, 1f)) {
        for (i in 0..1) {
            val grow = ((phase * 1.6f + i * 0.5f) % 1f)
            val rad = r * (1.25f + grow * 0.45f)
            drawArc(
                color = color.copy(alpha = alpha * (1f - grow) * 0.8f),
                startAngle = if (side > 0) -42f else 138f,
                sweepAngle = 84f, useCenter = false,
                topLeft = Offset(c.x - rad, c.y - rad),
                size = Size(rad * 2f, rad * 2f),
                style = Stroke(width = r * 0.05f, cap = StrokeCap.Round),
            )
        }
    }
}

private fun DrawScope.drawOrbitDots(c: Offset, r: Float, phase: Float, color: Color, alpha: Float) {
    for (i in 0 until 3) {
        val a = (phase + i / 3f) * (2.0 * PI).toFloat()
        val pos = Offset(c.x + cos(a) * r * 1.38f, c.y - r * 0.55f + sin(a) * r * 0.42f)
        drawCircle(color.copy(alpha = alpha * (0.45f + 0.55f * (0.5f + 0.5f * sin(a)))), r * 0.07f, pos)
    }
}

private fun DrawScope.drawSpeakBars(
    c: Offset, r: Float, phase: Float, level: Float, cyan: Color, pink: Color, alpha: Float,
) {
    val bars = 5
    for (i in 0 until bars) {
        val wave = abs(sin((phase * 3f + i * 0.18f) * (2.0 * PI).toFloat()))
        val h = r * (0.14f + (0.10f + 0.42f * level) * wave)
        val x = c.x + (i - (bars - 1) / 2f) * r * 0.30f
        drawLine(
            lerp(cyan, pink, i / (bars - 1f)).copy(alpha),
            Offset(x, c.y + r * 1.28f - h / 2f), Offset(x, c.y + r * 1.28f + h / 2f),
            strokeWidth = r * 0.09f, cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawHearts(c: Offset, r: Float, phase: Float, alpha: Float) {
    listOf(-1.35f to -0.55f, 1.38f to -0.75f).forEachIndexed { i, (dx, dy) ->
        val bob = sin((phase + i * 0.5f) * (2.0 * PI).toFloat()) * r * 0.07f
        val p = Offset(c.x + dx * r, c.y + dy * r + bob)
        val s = r * 0.16f
        val heart = Path().apply {
            moveTo(p.x, p.y + s * 1.15f)
            cubicTo(p.x - s * 1.7f, p.y, p.x - s * 0.9f, p.y - s * 1.25f, p.x, p.y - s * 0.35f)
            cubicTo(p.x + s * 0.9f, p.y - s * 1.25f, p.x + s * 1.7f, p.y, p.x, p.y + s * 1.15f)
            close()
        }
        drawPath(heart, Pink.copy(alpha = 0.9f * alpha))
    }
}

private fun DrawScope.drawSweatDrop(c: Offset, r: Float, phase: Float, alpha: Float) {
    val slide = (phase % 1f) * r * 0.30f
    val p = Offset(c.x + r * 0.88f, c.y - r * 0.72f + slide)
    val drop = Path().apply {
        moveTo(p.x, p.y - r * 0.16f)
        quadraticBezierTo(p.x + r * 0.13f, p.y + r * 0.05f, p.x + r * 0.10f, p.y + r * 0.14f)
        quadraticBezierTo(p.x, p.y + r * 0.22f, p.x - r * 0.10f, p.y + r * 0.14f)
        quadraticBezierTo(p.x - r * 0.13f, p.y + r * 0.05f, p.x, p.y - r * 0.16f)
        close()
    }
    drawPath(drop, Cyan.copy(alpha = alpha * (1f - (phase % 1f) * 0.5f)))
}

private fun DrawScope.drawQuestionMark(c: Offset, r: Float, phase: Float, alpha: Float) {
    val bob = sin(phase * (2.0 * PI).toFloat()) * r * 0.05f
    val p = Offset(c.x + r * 1.30f, c.y - r * 1.02f + bob)
    drawArc(
        color = Amber.copy(alpha),
        startAngle = 150f, sweepAngle = 245f, useCenter = false,
        topLeft = Offset(p.x - r * 0.16f, p.y - r * 0.24f),
        size = Size(r * 0.32f, r * 0.32f),
        style = Stroke(width = r * 0.075f, cap = StrokeCap.Round),
    )
    drawLine(
        Amber.copy(alpha), Offset(p.x, p.y + r * 0.10f), Offset(p.x, p.y + r * 0.24f),
        strokeWidth = r * 0.075f, cap = StrokeCap.Round,
    )
    drawCircle(Amber.copy(alpha), r * 0.055f, Offset(p.x, p.y + r * 0.42f))
}

private fun DrawScope.drawSparkle(center: Offset, s: Float, color: Color) {
    val star = Path().apply {
        moveTo(center.x, center.y - s)
        quadraticBezierTo(center.x, center.y, center.x + s, center.y)
        quadraticBezierTo(center.x, center.y, center.x, center.y + s)
        quadraticBezierTo(center.x, center.y, center.x - s, center.y)
        quadraticBezierTo(center.x, center.y, center.x, center.y - s)
        close()
    }
    drawPath(star, color)
}

private fun DrawScope.drawSparkles(c: Offset, r: Float, phase: Float, strength: Float) {
    if (strength <= 0.02f) return
    val spots = listOf(
        Triple(-1.42f, -0.85f, Cyan), Triple(1.45f, -0.35f, Pink),
        Triple(-1.30f, 0.55f, Violet), Triple(0.95f, -1.35f, Mint),
    )
    spots.forEachIndexed { i, (dx, dy, color) ->
        val twinkle = 0.45f + 0.55f * abs(sin((phase * 1.5f + i * 0.27f) * (2.0 * PI).toFloat()))
        drawSparkle(
            Offset(c.x + dx * r, c.y + dy * r),
            r * 0.13f * twinkle,
            color.copy(alpha = strength * twinkle * 0.9f),
        )
    }
}
