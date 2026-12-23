package ai.shyly.assistant.ui.orb

import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.ui.theme.LocalShylyGlass
import ai.shyly.assistant.ui.theme.ShylyTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The SHYLY orb (Stage 4): a deep, living glass sphere drawn entirely
 * with Canvas — layered inner light clouds, rim, specular reflections,
 * capped particles, and TWO soft glowing eyes. No mouth, no eyebrows,
 * no pupils, no smiley, no image.
 *
 * Motion rules:
 * - State changes spring between [OrbVisualParams]; the spring progress
 *   is read only inside the Canvas draw block, so transitions redraw
 *   without recomposing.
 * - One frame clock drives breath / swirl / ripple / sweep phases,
 *   also read only in draw. It stops when the lifecycle pauses and
 *   when the user has reduced motion on (animator scale 0); real
 *   audio-level response stays, because that is input, not decoration.
 */
@Composable
internal fun ShylyOrb(
    emotion: OrbEmotion,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
) {
    val context = LocalContext.current
    val dark = LocalShylyGlass.current.isDark
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    // Pause ambient animation while the host is not resumed.
    var active by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        var ctx: android.content.Context? = context
        var owner: LifecycleOwner? = null
        while (ctx != null && owner == null) {
            if (ctx is LifecycleOwner) owner = ctx
            ctx = (ctx as? ContextWrapper)?.baseContext
        }
        if (owner == null) {
            onDispose { }
        } else {
            val observer = object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) { active = true }
                override fun onPause(owner: LifecycleOwner) { active = false }
            }
            owner.lifecycle.addObserver(observer)
            active = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    // Frame clock: phase accumulators, read only in draw.
    val breathPhase = remember { Animatable(0f) }
    val spinPhase = remember { Animatable(0.13f) }
    val ripplePhase = remember { Animatable(0.3f) }
    val sweepPhase = remember { Animatable(0.2f) }
    LaunchedEffect(active, reducedMotion) {
        if (!active || reducedMotion) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val frame = withFrameMillis { it }
            val dt = (frame - last).coerceIn(0L, 64L).toFloat()
            last = frame
            if (dt > 0f) {
                breathPhase.snapTo((breathPhase.value + dt / ShylyTokens.Motion.breath) % 1f)
                spinPhase.snapTo((spinPhase.value + dt / ShylyTokens.Motion.swirl) % 1f)
                ripplePhase.snapTo((ripplePhase.value + dt / 1900f) % 1f)
                sweepPhase.snapTo((sweepPhase.value + dt / ShylyTokens.Motion.sweep) % 1f)
            }
        }
    }

    // Blink: eyes open almost always, brief soft dips. Faster while
    // thinking. Held open under reduced motion / while paused.
    val blink = remember { Animatable(1f) }
    LaunchedEffect(active, reducedMotion, emotion) {
        if (!active || reducedMotion) {
            blink.snapTo(1f)
            return@LaunchedEffect
        }
        blink.snapTo(1f)
        while (true) {
            kotlinx.coroutines.delay(if (emotion == OrbEmotion.THINKING) 2100L else 3600L)
            blink.animateTo(0.07f, tween(90))
            kotlinx.coroutines.delay(110)
            blink.animateTo(1f, tween(170))
        }
    }

    // Spring between visual parameter sets on state change.
    var fromParams by remember { mutableStateOf(orbParamsFor(emotion.toVisualState())) }
    var toParams by remember { mutableStateOf(fromParams) }
    val transition = remember { Animatable(1f) }
    LaunchedEffect(emotion, reducedMotion) {
        val target = orbParamsFor(emotion.toVisualState())
        if (target == toParams && transition.value >= 1f) return@LaunchedEffect
        fromParams = lerpOrbParams(fromParams, toParams, transition.value.coerceIn(0f, 1f))
        toParams = target
        if (reducedMotion) {
            fromParams = target
            transition.snapTo(1f)
        } else {
            transition.snapTo(0f)
            transition.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 240f))
        }
    }

    // Smooth the raw mic/TTS level; read only in draw.
    val levelState = animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(90),
        label = "orb audio level",
    )

    Canvas(modifier.size(200.dp)) {
        val params = lerpOrbParams(fromParams, toParams, transition.value.coerceIn(0f, 1f))
        drawOrb(
            params = params,
            level = levelState.value,
            breath = breathPhase.value,
            spin = spinPhase.value,
            ripple = ripplePhase.value,
            sweep = sweepPhase.value,
            blink = blink.value,
            dark = dark,
        )
    }
}

// ---------------------------------------------------------------------
// Drawing. Everything scales from the radius; detail (particles, inner
// arcs) drops out at brand-mark size so the mini orb stays clean.
// ---------------------------------------------------------------------

private fun DrawScope.drawOrb(
    params: OrbVisualParams,
    level: Float,
    breath: Float,
    spin: Float,
    ripple: Float,
    sweep: Float,
    blink: Float,
    dark: Boolean,
) {
    val detail = size.minDimension > 150f
    val breathSin = sin(breath * 2f * PI.toFloat())
    val audioEnergy = (params.listenRings + params.speakPulse).coerceIn(0f, 1f) * level
    val scale = 1f + breathSin * 0.016f * params.breath + audioEnergy * 0.045f
    val radius = size.minDimension * 0.355f * scale
    val center = Offset(
        size.width / 2f,
        size.height / 2f + breathSin * radius * 0.022f * params.breath,
    )
    // Slight living squash, opposite phase to the breath scale.
    val rx = radius * (1f + breathSin * 0.006f * params.breath)
    val ry = radius * (1f - breathSin * 0.008f * params.breath)

    val cyan = warm(ShylyTokens.AccentCyan, params)
    val blue = warm(ShylyTokens.AccentBlue, params)
    val violet = warm(ShylyTokens.AccentViolet, params)
    val glowAlpha = if (dark) 1f else 0.55f

    drawGroundShadow(center, radius, dark)
    drawHalo(center, radius, params, cyan, blue, violet, breathSin, level, glowAlpha)
    drawRings(center, radius, params, level, ripple, sweep, cyan, blue, violet)

    // --- Sphere body -------------------------------------------------
    val sphereBrush = Brush.radialGradient(
        colorStops = arrayOf(
            0.00f to dim(lerp(Color(0xFFC9F6FF), Color(0xFFFFE7C4), params.warmth), params),
            0.30f to dim(lerp(cyan, blue, 0.45f), params),
            0.58f to dim(lerp(blue, violet, 0.55f), params),
            0.84f to dim(lerp(Color(0xFF232E6E), Color(0xFF54331C), params.warmth), params),
            1.00f to dim(if (dark) Color(0xFF0A1030) else Color(0xFF27337C), params),
        ),
        center = Offset(center.x - rx * 0.34f, center.y - ry * 0.40f),
        radius = radius * 1.45f,
    )
    drawOval(
        brush = sphereBrush,
        topLeft = Offset(center.x - rx, center.y - ry),
        size = Size(rx * 2f, ry * 2f),
    )

    // --- Inner life, clipped to the sphere ---------------------------
    val spherePath = Path().apply {
        addOval(Rect(center.x - rx, center.y - ry, center.x + rx, center.y + ry))
    }
    clipPath(spherePath) {
        drawInnerClouds(center, radius, params, spin, cyan, blue, violet, detail)
        if (detail) drawSwirlArcs(center, radius, params, spin, cyan, violet)
        // Core light pooling low in the sphere.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    lerp(Color.White, ShylyTokens.AccentAmber, params.warmth)
                        .copy(alpha = 0.30f * (1f - params.dim * 0.6f)),
                    Color.Transparent,
                ),
                center = Offset(center.x, center.y + radius * 0.22f),
                radius = radius * 0.78f,
            ),
            radius = radius * 0.78f,
            center = Offset(center.x, center.y + radius * 0.22f),
        )
        if (detail) drawParticles(center, radius, params, spin, breath, cyan)
        // Vignette: edges fall into deep glass.
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.52f to Color.Transparent,
                    0.86f to Color.Black.copy(alpha = if (dark) 0.20f else 0.10f),
                    1.00f to Color.Black.copy(alpha = if (dark) 0.42f else 0.24f),
                ),
                center = center,
                radius = radius * 1.02f,
            ),
            radius = radius * 1.02f,
            center = center,
        )
        // Bottom refraction + top inner reflection.
        drawArc(
            color = cyan.copy(alpha = 0.34f * (1f - params.dim * 0.5f)),
            startAngle = 32f, sweepAngle = 116f, useCenter = false,
            topLeft = Offset(center.x - rx * 0.88f, center.y - ry * 0.88f),
            size = Size(rx * 1.76f, ry * 1.76f),
            style = Stroke(width = radius * 0.045f, cap = StrokeCap.Round),
        )
        drawArc(
            color = Color.White.copy(alpha = 0.16f),
            startAngle = 198f, sweepAngle = 96f, useCenter = false,
            topLeft = Offset(center.x - rx * 0.90f, center.y - ry * 0.90f),
            size = Size(rx * 1.80f, ry * 1.80f),
            style = Stroke(width = radius * 0.035f, cap = StrokeCap.Round),
        )
    }

    // --- Glass surface: rim + speculars ------------------------------
    drawOval(
        brush = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.70f),
                cyan.copy(alpha = 0.38f),
                violet.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.22f),
            ),
            start = Offset(center.x - rx, center.y - ry),
            end = Offset(center.x + rx, center.y + ry),
        ),
        topLeft = Offset(center.x - rx, center.y - ry),
        size = Size(rx * 2f, ry * 2f),
        style = Stroke(width = maxOf(1.2f, radius * 0.016f)),
    )
    drawCircle(
        color = cyan.copy(alpha = 0.12f * glowAlpha),
        radius = radius * 1.018f,
        center = center,
        style = Stroke(width = maxOf(1f, radius * 0.010f)),
    )
    drawSpecular(center, radius, violet, params)

    // --- The eyes: the only facial feature ---------------------------
    drawEyes(center, radius, params, level, blink, detail)
}

private fun warm(color: Color, params: OrbVisualParams): Color =
    lerp(color, ShylyTokens.AccentAmber, params.warmth * 0.55f)

private fun dim(color: Color, params: OrbVisualParams): Color =
    lerp(color, Color(0xFF17110B), params.dim * 0.55f)

private fun DrawScope.drawGroundShadow(center: Offset, radius: Float, dark: Boolean) {
    val shadowCenter = Offset(center.x, center.y + radius * 1.22f)
    drawOval(
        brush = Brush.radialGradient(
            listOf(
                (if (dark) Color.Black else Color(0xFF35509E)).copy(alpha = if (dark) 0.34f else 0.16f),
                Color.Transparent,
            ),
            center = shadowCenter,
            radius = radius * 0.72f,
        ),
        topLeft = Offset(shadowCenter.x - radius * 0.72f, shadowCenter.y - radius * 0.13f),
        size = Size(radius * 1.44f, radius * 0.26f),
    )
}

private fun DrawScope.drawHalo(
    center: Offset,
    radius: Float,
    params: OrbVisualParams,
    cyan: Color,
    blue: Color,
    violet: Color,
    breathSin: Float,
    level: Float,
    glowAlpha: Float,
) {
    val pulse = 0.82f + 0.18f * breathSin * params.breath +
        params.speakPulse * level * 0.35f
    val strength = params.glow * pulse * glowAlpha * (1f - params.dim * 0.5f)
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                blue.copy(alpha = 0.20f * strength),
                violet.copy(alpha = 0.10f * strength),
                Color.Transparent,
            ),
            center = center,
            radius = radius * 1.95f,
        ),
        radius = radius * 1.95f,
        center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            listOf(cyan.copy(alpha = 0.17f * strength), Color.Transparent),
            center = Offset(center.x - radius * 0.18f, center.y - radius * 0.24f),
            radius = radius * 1.45f,
        ),
        radius = radius * 1.45f,
        center = Offset(center.x - radius * 0.18f, center.y - radius * 0.24f),
    )
}

private fun DrawScope.drawRings(
    center: Offset,
    radius: Float,
    params: OrbVisualParams,
    level: Float,
    ripple: Float,
    sweep: Float,
    cyan: Color,
    blue: Color,
    violet: Color,
) {
    // Listening: ripples expanding with the mic level.
    if (params.listenRings > 0.01f) {
        drawCircle(
            color = cyan.copy(alpha = params.listenRings * (0.30f + level * 0.45f)),
            radius = radius * (1.09f + level * 0.07f),
            center = center,
            style = Stroke(width = radius * (0.020f + level * 0.016f)),
        )
        for (i in 0 until 3) {
            val phase = (ripple + i / 3f) % 1f
            drawCircle(
                color = cyan.copy(
                    alpha = params.listenRings * (1f - phase) * (0.16f + level * 0.34f),
                ),
                radius = radius * (1.12f + phase * 0.44f + level * 0.08f),
                center = center,
                style = Stroke(width = radius * 0.016f),
            )
        }
    }
    // Speaking: one soft pulse ring riding the voice level.
    if (params.speakPulse > 0.01f) {
        drawCircle(
            color = cyan.copy(alpha = params.speakPulse * (0.14f + level * 0.50f)),
            radius = radius * (1.08f + level * 0.15f),
            center = center,
            style = Stroke(width = radius * (0.018f + level * 0.026f)),
        )
        drawCircle(
            color = violet.copy(alpha = params.speakPulse * (0.08f + level * 0.22f)),
            radius = radius * (1.18f + level * 0.20f),
            center = center,
            style = Stroke(width = radius * 0.013f),
        )
    }
    // Processing: a bright arc sweeping a faint track, head glowing.
    if (params.sweepRing > 0.01f) {
        val ringRadius = radius * 1.14f
        drawCircle(
            color = blue.copy(alpha = 0.16f * params.sweepRing),
            radius = ringRadius,
            center = center,
            style = Stroke(width = radius * 0.016f),
        )
        val start = sweep * 360f - 90f
        drawArc(
            brush = Brush.sweepGradient(
                listOf(cyan, blue, violet, cyan),
                center = center,
            ),
            startAngle = start,
            sweepAngle = 108f,
            useCenter = false,
            topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
            size = Size(ringRadius * 2f, ringRadius * 2f),
            style = Stroke(width = radius * 0.036f, cap = StrokeCap.Round),
            alpha = 0.92f * params.sweepRing,
        )
        val headAngle = (start + 108f) * PI.toFloat() / 180f
        val head = Offset(
            center.x + cos(headAngle) * ringRadius,
            center.y + sin(headAngle) * ringRadius,
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.85f * params.sweepRing), Color.Transparent),
                center = head,
                radius = radius * 0.11f,
            ),
            radius = radius * 0.11f,
            center = head,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.95f * params.sweepRing),
            radius = radius * 0.034f,
            center = head,
        )
    }
}

private fun DrawScope.drawInnerClouds(
    center: Offset,
    radius: Float,
    params: OrbVisualParams,
    spin: Float,
    cyan: Color,
    blue: Color,
    violet: Color,
    detail: Boolean,
) {
    // Slow orbiting light clouds: the "living" depth inside the glass.
    // (orbit factor, blob factor, speed, phase offset, colour index)
    val clouds = listOf(
        floatArrayOf(0.34f, 0.58f, 1.0f, 0.0f, 0f),
        floatArrayOf(0.48f, 0.50f, -0.7f, 2.1f, 2f),
        floatArrayOf(0.22f, 0.44f, 1.5f, 4.2f, 1f),
        floatArrayOf(0.56f, 0.40f, 0.55f, 1.2f, 0f),
        floatArrayOf(0.40f, 0.36f, -1.2f, 5.3f, 3f),
        floatArrayOf(0.62f, 0.34f, 0.8f, 3.4f, 2f),
    )
    val colors = listOf(cyan, blue, violet, Color.White)
    val energy = (0.38f + 0.62f * params.swirl) * (1f - params.dim * 0.55f)
    val count = if (detail) clouds.size else 4
    for (i in 0 until count) {
        val c = clouds[i]
        val angle = spin * 2f * PI.toFloat() * c[2] + c[3]
        val pos = Offset(
            center.x + cos(angle) * radius * c[0],
            center.y + sin(angle) * radius * c[0] * 0.84f,
        )
        val blobRadius = radius * c[1]
        val baseAlpha = if (c[4] == 3f) 0.16f else 0.30f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    colors[c[4].toInt()].copy(alpha = baseAlpha * energy),
                    Color.Transparent,
                ),
                center = pos,
                radius = blobRadius,
            ),
            radius = blobRadius,
            center = pos,
        )
    }
}

private fun DrawScope.drawSwirlArcs(
    center: Offset,
    radius: Float,
    params: OrbVisualParams,
    spin: Float,
    cyan: Color,
    violet: Color,
) {
    val alpha = (0.05f + 0.15f * params.swirl) * (1f - params.dim * 0.5f)
    val arcs = listOf(
        Triple(0.70f, 1.0f, cyan),
        Triple(0.54f, -1.4f, violet),
        Triple(0.82f, 0.6f, cyan),
    )
    arcs.forEachIndexed { index, (orbit, speed, color) ->
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = spin * 360f * speed + index * 130f,
            sweepAngle = 105f + params.swirl * 55f,
            useCenter = false,
            topLeft = Offset(center.x - radius * orbit, center.y - radius * orbit * 0.88f),
            size = Size(radius * orbit * 2f, radius * orbit * 1.76f),
            style = Stroke(width = radius * 0.085f, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawParticles(
    center: Offset,
    radius: Float,
    params: OrbVisualParams,
    spin: Float,
    breath: Float,
    cyan: Color,
) {
    if (params.particles < 0.04f) return
    val count = 14 // hard cap: gentle, never noisy, cheap to draw
    for (i in 0 until count) {
        val seedA = fract(sin(i * 12.9898f) * 43758.5453f)
        val seedB = fract(sin(i * 78.233f) * 12543.123f)
        val direction = if (i % 2 == 0) 1f else -0.7f
        val angle = seedA * 2f * PI.toFloat() +
            spin * 2f * PI.toFloat() * (0.22f + seedB * 0.45f) * direction
        val orbit = radius * (0.24f + seedB * 0.60f)
        val pos = Offset(
            center.x + cos(angle) * orbit,
            center.y + sin(angle) * orbit * 0.86f,
        )
        val twinkle = 0.5f + 0.5f * sin(breath * 4f * PI.toFloat() + i * 1.7f)
        drawCircle(
            color = (if (i % 3 == 0) Color.White else cyan)
                .copy(alpha = params.particles * (0.14f + 0.42f * twinkle)),
            radius = radius * (0.011f + seedA * 0.018f),
            center = pos,
        )
    }
}

private fun fract(value: Float): Float = value - kotlin.math.floor(value)

private fun DrawScope.drawSpecular(
    center: Offset,
    radius: Float,
    violet: Color,
    params: OrbVisualParams,
) {
    // Main window-light reflection, upper-left.
    val specCenter = Offset(center.x - radius * 0.37f, center.y - radius * 0.46f)
    rotate(degrees = -28f, pivot = specCenter) {
        drawOval(
            brush = Brush.radialGradient(
                listOf(
                    Color.White.copy(alpha = 0.72f * (1f - params.dim * 0.45f)),
                    Color.White.copy(alpha = 0.14f),
                    Color.Transparent,
                ),
                center = specCenter,
                radius = radius * 0.30f,
            ),
            topLeft = Offset(specCenter.x - radius * 0.30f, specCenter.y - radius * 0.17f),
            size = Size(radius * 0.60f, radius * 0.34f),
        )
    }
    drawCircle(
        color = Color.White.copy(alpha = 0.92f * (1f - params.dim * 0.4f)),
        radius = radius * 0.042f,
        center = Offset(center.x - radius * 0.44f, center.y - radius * 0.54f),
    )
    // Faint counter-reflection, lower-right.
    val counter = Offset(center.x + radius * 0.50f, center.y + radius * 0.40f)
    rotate(degrees = -32f, pivot = counter) {
        drawOval(
            brush = Brush.radialGradient(
                listOf(violet.copy(alpha = 0.30f), Color.Transparent),
                center = counter,
                radius = radius * 0.22f,
            ),
            topLeft = Offset(counter.x - radius * 0.22f, counter.y - radius * 0.11f),
            size = Size(radius * 0.44f, radius * 0.22f),
        )
    }
}

/**
 * Two soft glowing eyes — the orb's only facial feature. Capsules at
 * rest, curved arcs when happy, tilted when concerned, uneven when
 * confused; warmth and dimming carry concerned/error. Crossfaded by
 * [OrbVisualParams.eyeCurve] so expressions morph.
 */
private fun DrawScope.drawEyes(
    center: Offset,
    radius: Float,
    params: OrbVisualParams,
    level: Float,
    blink: Float,
    detail: Boolean,
) {
    val miniBoost = if (detail) 1f else 1.28f
    val eyeDx = radius * 0.335f
    val baseY = center.y - radius * 0.045f + (params.eyeDy + params.lookY) * radius
    val lookX = params.lookX * radius
    val speakLift = 1f + params.speakPulse * level * 0.10f
    val eyeW = radius * 0.155f * params.eyeWidth * miniBoost
    val eyeH = radius * 0.345f * params.eyeHeight * speakLift * miniBoost
    val eyeTint = lerp(Color(0xFFDFF8FF), Color(0xFFFFE2B8), params.warmth)
    val glowColor = lerp(ShylyTokens.AccentCyan, ShylyTokens.AccentAmber, params.warmth)

    fun drawEye(eyeCenter: Offset, tilt: Float, heightFactor: Float, widthFactor: Float) {
        val w = eyeW * widthFactor
        val h = eyeH * heightFactor
        val capsuleAlpha = (1f - params.eyeCurve) * params.eyeGlow
        val arcAlpha = params.eyeCurve * params.eyeGlow

        // Soft glow behind the eye.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    glowColor.copy(alpha = 0.34f * params.eyeGlow),
                    Color.Transparent,
                ),
                center = eyeCenter,
                radius = w * 2.3f,
            ),
            radius = w * 2.3f,
            center = eyeCenter,
        )

        if (capsuleAlpha > 0.01f) {
            val blinkedH = h * (1f - params.eyeCurve * 0.45f) *
                blink.coerceIn(0.07f, 1f)
            rotate(degrees = tilt, pivot = eyeCenter) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = capsuleAlpha),
                            eyeTint.copy(alpha = capsuleAlpha),
                        ),
                        startY = eyeCenter.y - blinkedH / 2f,
                        endY = eyeCenter.y + blinkedH / 2f,
                    ),
                    topLeft = Offset(eyeCenter.x - w / 2f, eyeCenter.y - blinkedH / 2f),
                    size = Size(w, blinkedH),
                    cornerRadius = CornerRadius(w / 2f, blinkedH / 2f),
                )
                // Bright core, slightly high: light inside the eye.
                val coreH = blinkedH * 0.70f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.85f * capsuleAlpha),
                    topLeft = Offset(eyeCenter.x - w * 0.22f, eyeCenter.y - coreH / 2f - blinkedH * 0.06f),
                    size = Size(w * 0.44f, coreH),
                    cornerRadius = CornerRadius(w * 0.22f, coreH / 2f),
                )
            }
        }

        if (arcAlpha > 0.01f) {
            // Happy: a curved smiling arc, gently breathing with blink.
            val arcW = w * 2.05f
            val arcH = h * 0.52f * (0.55f + 0.45f * blink.coerceIn(0.07f, 1f))
            val path = Path().apply {
                moveTo(eyeCenter.x - arcW / 2f, eyeCenter.y + arcH * 0.32f)
                quadraticBezierTo(
                    eyeCenter.x, eyeCenter.y - arcH,
                    eyeCenter.x + arcW / 2f, eyeCenter.y + arcH * 0.32f,
                )
            }
            drawPath(
                path,
                color = glowColor.copy(alpha = 0.28f * arcAlpha),
                style = Stroke(width = w * 1.45f, cap = StrokeCap.Round),
            )
            drawPath(
                path,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = arcAlpha), eyeTint.copy(alpha = arcAlpha)),
                    startY = eyeCenter.y - arcH,
                    endY = eyeCenter.y + arcH * 0.4f,
                ),
                style = Stroke(width = w * 0.62f, cap = StrokeCap.Round),
            )
        }
    }

    val uneven = params.uneven
    drawEye(
        eyeCenter = Offset(
            center.x - eyeDx + lookX,
            baseY - radius * 0.045f * uneven,
        ),
        tilt = params.tiltLeft,
        heightFactor = 1f + 0.16f * uneven,
        widthFactor = 1f,
    )
    drawEye(
        eyeCenter = Offset(
            center.x + eyeDx + lookX,
            baseY + radius * 0.032f * uneven,
        ),
        tilt = params.tiltRight,
        heightFactor = 1f - 0.30f * uneven,
        widthFactor = 1f - 0.14f * uneven,
    )
}
