package ai.shyly.assistant.ui.orb

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.ui.theme.LocalShylyTokens
import ai.shyly.assistant.ui.theme.ShylyTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * The signature SHYLY AI orb: a layered glass sphere drawn entirely in
 * Canvas — radial cyan / electric-blue / violet diffusion, rim light,
 * specular highlight, a capped particle field, expressive eyes with
 * blinking, brows and a subtle mouth.
 *
 * Performance contract: every animated value lives in an [Animatable]
 * that is read only inside the draw phase ([drawWithCache] /
 * [graphicsLayer] lambdas), so animation never recomposes the screen.
 * Pausing when off-screen is the caller's lifecycle concern; removing
 * this composable from composition stops all of its effects.
 *
 * @param audioLevel real microphone/TTS level 0..1; drives listening and
 *   speaking scale, ring and mouth. Ignored in other states.
 * @param reducedMotion null follows the system animator-duration scale
 *   (0 = reduced); pass explicitly to override. Reduced motion freezes
 *   ambient float/blink/particles and snaps state changes, while state
 *   colour, face and a damped audio response remain.
 */
@Composable
internal fun ShylyOrb(
    emotion: OrbEmotion,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
    reducedMotion: Boolean? = null,
) {
    ShylyOrb(
        state = OrbStateMapping.fromEmotion(emotion),
        modifier = modifier,
        audioLevel = audioLevel,
        reducedMotion = reducedMotion,
    )
}

@Composable
internal fun ShylyOrb(
    state: ShylyOrbState,
    modifier: Modifier = Modifier,
    audioLevel: Float = 0f,
    reducedMotion: Boolean? = null,
) {
    val context = LocalContext.current
    val systemReducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val reduced = reducedMotion ?: systemReducedMotion
    val tokens = LocalShylyTokens.current
    val errorColor = MaterialTheme.colorScheme.error
    val background = MaterialTheme.colorScheme.background

    val initial = remember { OrbStateMapping.spec(state) }
    // One Animatable per visual parameter; LaunchedEffect retargets them
    // together so state changes melt into each other instead of cutting.
    val cyanW = remember { Animatable(initial.cyanWeight) }
    val blueW = remember { Animatable(initial.blueWeight) }
    val violetW = remember { Animatable(initial.violetWeight) }
    val errorW = remember { Animatable(initial.errorWeight) }
    val eyeH = remember { Animatable(initial.eyeHeight) }
    val eyeW = remember { Animatable(initial.eyeWidth) }
    val lookX = remember { Animatable(initial.lookX) }
    val lookY = remember { Animatable(initial.lookY) }
    val browRaise = remember { Animatable(initial.browRaise) }
    val browAsym = remember { Animatable(initial.browAsymmetry) }
    val mouthCurve = remember { Animatable(initial.mouthCurve) }
    val mouthWave = remember { Animatable(initial.mouthWave) }
    val mouthRound = remember { Animatable(initial.mouthRound) }
    val glow = remember { Animatable(initial.glow) }
    val particleCount = remember { Animatable(initial.particles.toFloat()) }
    val breathScale = remember { Animatable(initial.breathScale) }
    val baseScale = remember { Animatable(initial.baseScale) }
    val mouthOpen = remember { Animatable(if (state == ShylyOrbState.SPEAKING) 1f else 0f) }

    LaunchedEffect(state, reduced) {
        val spec = OrbStateMapping.spec(state)
        val targets = listOf(
            cyanW to spec.cyanWeight, blueW to spec.blueWeight,
            violetW to spec.violetWeight, errorW to spec.errorWeight,
            eyeH to spec.eyeHeight, eyeW to spec.eyeWidth,
            lookX to spec.lookX, lookY to spec.lookY,
            browRaise to spec.browRaise, browAsym to spec.browAsymmetry,
            mouthCurve to spec.mouthCurve, mouthWave to spec.mouthWave,
            mouthRound to spec.mouthRound, glow to spec.glow,
            particleCount to spec.particles.toFloat(),
            breathScale to spec.breathScale, baseScale to spec.baseScale,
            mouthOpen to if (state == ShylyOrbState.SPEAKING) 1f else 0f,
        )
        if (reduced) {
            targets.forEach { (animatable, value) -> animatable.snapTo(value) }
        } else {
            targets.map { (animatable, value) ->
                launch { animatable.animateTo(value, ShylyTokens.Motion.orbSpring()) }
            }.joinAll()
        }
    }

    // Ambient phases, driven manually so breathing rate can follow state.
    val breath = remember { Animatable(0.5f) }
    val orbit = remember { Animatable(0f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            breath.snapTo(0.5f)
            orbit.snapTo(0f)
            return@LaunchedEffect
        }
        launch {
            while (true) {
                val period = (ShylyTokens.Motion.breathMs * breathScale.value)
                    .toInt().coerceAtLeast(900)
                breath.animateTo(1f, tween(period / 2, easing = FastOutSlowInEasing))
                breath.animateTo(0f, tween(period / 2, easing = FastOutSlowInEasing))
            }
        }
        launch {
            while (true) {
                orbit.snapTo(0f)
                orbit.animateTo(1f, tween(14_000, easing = LinearEasing))
            }
        }
    }

    // Blinking: brief dips at state-appropriate intervals.
    val blink = remember { Animatable(1f) }
    LaunchedEffect(state, reduced) {
        blink.snapTo(1f)
        if (reduced) return@LaunchedEffect
        var cycle = 0
        while (true) {
            val base = when (state) {
                ShylyOrbState.THINKING, ShylyOrbState.PROCESSING -> 2_100L
                ShylyOrbState.LISTENING -> 3_900L
                ShylyOrbState.HAPPY -> 2_600L
                else -> 3_400L
            }
            // Deterministic variation so blinks don't feel metronomic.
            delay(base + (cycle * 613L) % 900L)
            cycle++
            blink.animateTo(0.06f, tween(ShylyTokens.Motion.blinkCloseMs))
            delay(ShylyTokens.Motion.blinkHoldMs)
            blink.animateTo(1f, tween(ShylyTokens.Motion.blinkOpenMs))
        }
    }

    // Smoothed real audio level; only listening/speaking consume it.
    val level = remember { Animatable(0f) }
    val audioResponsive =
        state == ShylyOrbState.LISTENING || state == ShylyOrbState.SPEAKING
    LaunchedEffect(audioLevel, audioResponsive) {
        val target = if (audioResponsive) audioLevel.coerceIn(0f, 1f) else 0f
        level.animateTo(target, ShylyTokens.Motion.levelSpring())
    }

    val particleMode = OrbStateMapping.spec(state).particleMode
    val ringMode = OrbStateMapping.spec(state).ringMode
    val glowCyan = tokens.colors.glowCyan
    val glowBlue = tokens.colors.glowBlue
    val glowViolet = tokens.colors.glowViolet
    val dark = tokens.dark

    Box(
        modifier
            .size(200.dp)
            .graphicsLayer {
                // Read in the layer phase: breathing, squash, audio swell
                // and the confused head-tilt never trigger recomposition.
                val b = breath.value
                val swell = 1f + level.value * if (reduced) 0.02f else 0.06f
                val squash = (b - 0.5f) * if (reduced) 0f else 0.018f
                scaleX = baseScale.value * swell * (1f + squash)
                scaleY = baseScale.value * swell * (1f - squash)
                translationY = (b - 0.5f) * size.height * 0.022f
                rotationZ = browAsym.value * 3f
                translationX = if (errorW.value > 0.5f && !reduced) {
                    sin(orbit.value * (PI * 2).toFloat() * 6f) * size.width * 0.006f *
                        errorW.value
                } else {
                    0f
                }
            }
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * 0.36f
                val spherePath = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(
                            center.x - radius, center.y - radius,
                            center.x + radius, center.y + radius,
                        ),
                    )
                }
                onDrawBehind {
                    // Weighted palette blend for this frame.
                    val weights = floatArrayOf(
                        cyanW.value, blueW.value, violetW.value, errorW.value,
                    )
                    val core = blendPalette(
                        listOf(glowCyan, glowBlue, glowViolet, errorColor), weights,
                    )
                    val deep = lerp(core, if (dark) Color(0xFF0A1226) else Color(0xFF24306B), 0.55f)
                    val light = lerp(core, Color.White, 0.55f)
                    val frame = OrbFrame(
                        center = center,
                        radius = radius,
                        core = core,
                        deep = deep,
                        light = light,
                        cyan = glowCyan,
                        violet = glowViolet,
                        background = background,
                        glow = glow.value,
                        breath = breath.value,
                        orbit = orbit.value,
                        level = level.value,
                        particleCount = particleCount.value.toInt()
                            .coerceIn(0, OrbVisualSpec.MAX_ORB_PARTICLES),
                        particleMode = particleMode,
                        ringMode = ringMode,
                        reduced = reduced,
                        mini = radius < 30.dp.toPx(),
                    )
                    drawOrbSphere(frame, spherePath)
                    drawOrbFace(
                        frame = frame,
                        eyeHeight = eyeH.value,
                        eyeWidth = eyeW.value,
                        lookX = lookX.value,
                        lookY = lookY.value,
                        browRaise = browRaise.value,
                        browAsym = browAsym.value,
                        mouthCurve = mouthCurve.value,
                        mouthWave = mouthWave.value,
                        mouthRound = mouthRound.value,
                        mouthOpen = mouthOpen.value,
                        blink = blink.value,
                    )
                }
            },
    )
}

/** Everything one frame of the orb needs, resolved in the draw phase. */
private data class OrbFrame(
    val center: Offset,
    val radius: Float,
    val core: Color,
    val deep: Color,
    val light: Color,
    val cyan: Color,
    val violet: Color,
    val background: Color,
    val glow: Float,
    val breath: Float,
    val orbit: Float,
    val level: Float,
    val particleCount: Int,
    val particleMode: OrbParticleMode,
    val ringMode: OrbRingMode,
    val reduced: Boolean,
    val mini: Boolean,
)

private fun blendPalette(colors: List<Color>, weights: FloatArray): Color {
    val total = weights.sum().coerceAtLeast(0.0001f)
    var result = colors.first()
    var accumulated = weights.first() / total
    for (i in 1 until colors.size) {
        val w = weights[i] / total
        if (w <= 0f) continue
        val next = accumulated + w
        result = lerp(result, colors[i], w / next)
        accumulated = next
    }
    return result
}

private fun DrawScope.drawOrbSphere(frame: OrbFrame, spherePath: Path) {
    val center = frame.center
    val radius = frame.radius
    val glowAlpha = 0.16f + frame.glow * 0.22f + frame.level * 0.10f

    // Ambient halo.
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                frame.core.copy(alpha = glowAlpha),
                frame.core.copy(alpha = glowAlpha * 0.35f),
                Color.Transparent,
            ),
            center = center,
            radius = radius * 1.95f,
        ),
        radius = radius * 1.95f,
        center = center,
    )

    // Grounding shadow so the sphere sits in the room, not on it.
    drawOval(
        brush = Brush.radialGradient(
            listOf(Color.Black.copy(alpha = 0.18f), Color.Transparent),
            center = Offset(center.x, center.y + radius * 1.32f),
            radius = radius * 0.95f,
        ),
        topLeft = Offset(center.x - radius * 0.95f, center.y + radius * 1.18f),
        size = Size(radius * 1.9f, radius * 0.34f),
    )

    // Glass body: light falls from the upper left.
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to frame.light.copy(alpha = 0.95f),
                0.42f to frame.core.copy(alpha = 0.92f),
                0.78f to lerp(frame.core, frame.deep, 0.55f).copy(alpha = 0.95f),
                1f to frame.deep.copy(alpha = 0.97f),
            ),
            center = Offset(center.x - radius * 0.34f, center.y - radius * 0.38f),
            radius = radius * 1.85f,
        ),
        radius = radius,
        center = center,
    )

    // Inner diffusion: slow cyan/violet clouds inside the glass.
    val drift = if (frame.reduced) 0f else (frame.breath - 0.5f) * radius * 0.10f
    clipPath(spherePath) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(frame.cyan.copy(alpha = 0.40f), Color.Transparent),
                center = Offset(center.x + radius * 0.42f, center.y + radius * 0.38f + drift),
                radius = radius * 1.05f,
            ),
            radius = radius * 1.05f,
            center = Offset(center.x + radius * 0.42f, center.y + radius * 0.38f + drift),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(frame.violet.copy(alpha = 0.38f), Color.Transparent),
                center = Offset(center.x - radius * 0.45f, center.y + radius * 0.30f - drift),
                radius = radius * 1.0f,
            ),
            radius = radius * 1.0f,
            center = Offset(center.x - radius * 0.45f, center.y + radius * 0.30f - drift),
        )
        // Particles live inside the glass for depth.
        if (!frame.mini) drawParticles(frame)
        // Bottom bounce light reflected from the surface below.
        drawArc(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(center.x, center.y + radius * 1.05f),
                radius = radius * 0.9f,
            ),
            startAngle = 25f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(center.x - radius * 0.92f, center.y - radius * 0.92f),
            size = Size(radius * 1.84f, radius * 1.84f),
            style = Stroke(width = radius * 0.16f, cap = StrokeCap.Round),
        )
    }

    // Rim light: bright upper-left, faint full edge.
    drawCircle(
        color = Color.White.copy(alpha = 0.30f),
        radius = radius * 0.99f,
        center = center,
        style = Stroke(width = radius * 0.022f),
    )
    drawArc(
        color = Color.White.copy(alpha = 0.75f),
        startAngle = 150f,
        sweepAngle = 105f,
        useCenter = false,
        topLeft = Offset(center.x - radius * 0.985f, center.y - radius * 0.985f),
        size = Size(radius * 1.97f, radius * 1.97f),
        style = Stroke(width = radius * 0.035f, cap = StrokeCap.Round),
    )
    drawArc(
        color = frame.cyan.copy(alpha = 0.45f),
        startAngle = -35f,
        sweepAngle = 80f,
        useCenter = false,
        topLeft = Offset(center.x - radius * 0.985f, center.y - radius * 0.985f),
        size = Size(radius * 1.97f, radius * 1.97f),
        style = Stroke(width = radius * 0.028f, cap = StrokeCap.Round),
    )

    // Specular highlight + pinpoint sparkle.
    val specCenter = Offset(center.x - radius * 0.36f, center.y - radius * 0.44f)
    drawOval(
        brush = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.18f), Color.Transparent),
            center = specCenter,
            radius = radius * 0.42f,
        ),
        topLeft = Offset(specCenter.x - radius * 0.30f, specCenter.y - radius * 0.20f),
        size = Size(radius * 0.60f, radius * 0.40f),
    )
    if (!frame.mini) {
        drawCircle(
            color = Color.White.copy(alpha = 0.95f),
            radius = radius * 0.045f,
            center = Offset(center.x - radius * 0.44f, center.y - radius * 0.52f),
        )
    }

    drawRing(frame)
}

/** Deterministic particle seeds (angle, orbit radius, speed, size, phase). */
private data class ParticleSeed(
    val angle: Float,
    val orbit: Float,
    val speed: Float,
    val size: Float,
    val phase: Float,
)

private val particleSeeds: List<ParticleSeed> = run {
    val random = Random(42)
    List(OrbVisualSpec.MAX_ORB_PARTICLES) {
        ParticleSeed(
            angle = random.nextFloat() * (PI * 2).toFloat(),
            orbit = 0.18f + random.nextFloat() * 0.62f,
            speed = 0.5f + random.nextFloat(),
            size = 0.016f + random.nextFloat() * 0.030f,
            phase = random.nextFloat(),
        )
    }
}

private fun DrawScope.drawParticles(frame: OrbFrame) {
    if (frame.particleMode == OrbParticleMode.NONE || frame.particleCount == 0) return
    val center = frame.center
    val radius = frame.radius
    val t = if (frame.reduced) 0f else frame.orbit
    for (i in 0 until frame.particleCount) {
        val seed = particleSeeds[i]
        val pos: Offset
        val alpha: Float
        when (frame.particleMode) {
            OrbParticleMode.ORBIT -> {
                val angle = seed.angle + t * (PI * 2).toFloat() * seed.speed
                pos = Offset(
                    center.x + cos(angle) * radius * seed.orbit,
                    center.y + sin(angle) * radius * seed.orbit * 0.82f,
                )
                alpha = 0.35f + 0.45f * (0.5f + 0.5f * sin(angle * 2f + seed.phase * 6f))
            }
            OrbParticleMode.RISE -> {
                val rise = (seed.phase + t * seed.speed * 0.7f) % 1f
                pos = Offset(
                    center.x + (seed.orbit - 0.5f) * radius * 1.3f +
                        sin((rise + seed.phase) * 9f) * radius * 0.05f,
                    center.y + radius * 0.75f - rise * radius * 1.6f,
                )
                alpha = 0.75f * (1f - rise) * (0.4f + 0.6f * rise * 2f).coerceAtMost(1f)
            }
            OrbParticleMode.SPARKLE -> {
                val twinkle = 0.5f + 0.5f * sin((t * seed.speed * 4f + seed.phase) * (PI * 2).toFloat())
                pos = Offset(
                    center.x + cos(seed.angle) * radius * seed.orbit,
                    center.y + sin(seed.angle) * radius * seed.orbit * 0.85f,
                )
                alpha = 0.15f + 0.65f * twinkle
            }
            else -> { // DRIFT
                val sway = sin((t * seed.speed + seed.phase) * (PI * 2).toFloat())
                pos = Offset(
                    center.x + cos(seed.angle) * radius * seed.orbit + sway * radius * 0.04f,
                    center.y + sin(seed.angle) * radius * seed.orbit * 0.85f +
                        (frame.breath - 0.5f) * radius * 0.06f,
                )
                alpha = 0.28f + 0.30f * (0.5f + 0.5f * sway)
            }
        }
        drawCircle(
            color = Color.White.copy(alpha = alpha.coerceIn(0f, 0.9f)),
            radius = radius * seed.size * (1f + frame.level * 0.4f),
            center = pos,
        )
    }
}

private fun DrawScope.drawRing(frame: OrbFrame) {
    val center = frame.center
    val radius = frame.radius
    when (frame.ringMode) {
        OrbRingMode.NONE -> Unit
        OrbRingMode.PULSE -> {
            val ringRadius = radius * (1.13f + frame.level * 0.17f)
            drawCircle(
                color = frame.cyan.copy(alpha = 0.45f + frame.level * 0.40f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = radius * 0.035f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.20f + frame.level * 0.20f),
                radius = ringRadius * 1.10f,
                center = center,
                style = Stroke(width = radius * 0.016f),
            )
        }
        OrbRingMode.ARC -> {
            val start = if (frame.reduced) -90f else frame.orbit * 720f
            drawCircle(
                color = Color.White.copy(alpha = 0.16f),
                radius = radius * 1.14f,
                center = center,
                style = Stroke(width = radius * 0.018f),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(Color.Transparent, frame.cyan, Color.White),
                    center = center,
                ),
                startAngle = start,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 1.14f, center.y - radius * 1.14f),
                size = Size(radius * 2.28f, radius * 2.28f),
                style = Stroke(width = radius * 0.042f, cap = StrokeCap.Round),
            )
        }
        OrbRingMode.DOUBLE -> {
            val ringRadius = radius * (1.12f + frame.level * 0.10f)
            drawCircle(
                color = frame.core.copy(alpha = 0.35f + frame.level * 0.35f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = radius * 0.028f),
            )
            // Voice dots along the lower arc, sized by the real level.
            if (!frame.mini) {
                val dots = 9
                for (i in 0 until dots) {
                    val fraction = i.toFloat() / (dots - 1)
                    val angle = (35f + fraction * 110f) * (PI / 180f).toFloat()
                    val wave = sin(fraction * PI.toFloat())
                    val dotRadius = radius * (0.018f + frame.level * 0.045f * wave)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.35f + frame.level * 0.55f * wave),
                        radius = dotRadius,
                        center = Offset(
                            center.x + cos(angle) * ringRadius * 1.07f,
                            center.y + sin(angle) * ringRadius * 1.07f,
                        ),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawOrbFace(
    frame: OrbFrame,
    eyeHeight: Float,
    eyeWidth: Float,
    lookX: Float,
    lookY: Float,
    browRaise: Float,
    browAsym: Float,
    mouthCurve: Float,
    mouthWave: Float,
    mouthRound: Float,
    mouthOpen: Float,
    blink: Float,
) {
    val center = frame.center
    val radius = frame.radius
    val eyeColor = Color.White.copy(alpha = 0.97f)
    val eyeY = center.y - radius * 0.10f
    val eyeDx = radius * 0.34f
    val eyeW = radius * 0.155f * eyeWidth
    val eyeH = (radius * 0.30f * eyeHeight * blink.coerceIn(0.05f, 1f))
        .coerceAtLeast(radius * 0.018f)
    val gazeX = lookX * radius
    val gazeY = lookY * radius

    fun drawEye(eyeCenter: Offset, tilt: Float, lift: Float) {
        rotate(degrees = tilt, pivot = eyeCenter) {
            drawRoundRect(
                color = eyeColor,
                topLeft = Offset(
                    eyeCenter.x - eyeW / 2f + gazeX,
                    eyeCenter.y - eyeH / 2f + gazeY - lift,
                ),
                size = Size(eyeW, eyeH),
                cornerRadius = CornerRadius(eyeW / 2f, eyeH / 2f),
            )
        }
        if (!frame.mini && blink > 0.35f) {
            // Pupil + catchlight, following the gaze a little further.
            val pupil = Offset(
                eyeCenter.x + gazeX * 1.7f,
                eyeCenter.y + gazeY * 1.5f - lift - eyeH * 0.10f,
            )
            drawCircle(
                color = Color(0xFF141C33).copy(alpha = 0.88f),
                radius = eyeW * 0.20f,
                center = pupil,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.95f),
                radius = eyeW * 0.07f,
                center = Offset(pupil.x - eyeW * 0.06f, pupil.y - eyeW * 0.07f),
            )
        }
    }

    // Confusion lifts and tilts one eye; concern tilts both inward.
    val leftLift = browAsym * radius * 0.045f
    val leftTilt = -browAsym * 8f + browRaise.coerceAtLeast(0f) * 7f
    val rightTilt = browAsym * 3f - browRaise.coerceAtLeast(0f) * 7f
    drawEye(Offset(center.x - eyeDx, eyeY), leftTilt, leftLift)
    drawEye(Offset(center.x + eyeDx, eyeY), rightTilt, 0f)

    if (!frame.mini) {
        drawBrows(frame, eyeY, eyeDx, browRaise, browAsym)
        drawMouth(frame, mouthCurve, mouthWave, mouthRound, mouthOpen)
    }
}

private fun DrawScope.drawBrows(
    frame: OrbFrame,
    eyeY: Float,
    eyeDx: Float,
    browRaise: Float,
    browAsym: Float,
) {
    val strength = maxOf(kotlin.math.abs(browRaise), browAsym)
    if (strength < 0.06f) return
    val center = frame.center
    val radius = frame.radius
    val browY = eyeY - radius * 0.34f
    val color = Color.White.copy(alpha = 0.85f * strength.coerceAtMost(1f))
    val innerLift = browRaise * radius * 0.075f
    val leftLift = browAsym * radius * 0.09f
    val path = Path().apply {
        // Left brow: inner end rises with concern, whole brow with confusion.
        moveTo(center.x - eyeDx - radius * 0.15f, browY + radius * 0.02f - leftLift)
        quadraticBezierTo(
            center.x - eyeDx, browY - radius * 0.055f - leftLift,
            center.x - eyeDx + radius * 0.15f, browY + radius * 0.02f - innerLift - leftLift * 0.4f,
        )
        moveTo(center.x + eyeDx + radius * 0.15f, browY + radius * 0.02f)
        quadraticBezierTo(
            center.x + eyeDx, browY - radius * 0.055f,
            center.x + eyeDx - radius * 0.15f, browY + radius * 0.02f - innerLift,
        )
    }
    drawPath(path, color, style = Stroke(width = radius * 0.05f, cap = StrokeCap.Round))
}

private fun DrawScope.drawMouth(
    frame: OrbFrame,
    mouthCurve: Float,
    mouthWave: Float,
    mouthRound: Float,
    mouthOpen: Float,
) {
    val center = frame.center
    val radius = frame.radius
    val mouthY = center.y + radius * 0.32f
    val color = Color.White.copy(alpha = 0.95f)

    // Speaking mouth opens with the real TTS level.
    if (mouthOpen > 0.03f) {
        val open = radius * (0.05f + frame.level * 0.24f) * mouthOpen
        val width = radius * 0.30f
        drawRoundRect(
            color = color.copy(alpha = 0.95f * mouthOpen),
            topLeft = Offset(center.x - width / 2f, mouthY - open / 2f),
            size = Size(width, open.coerceAtLeast(radius * 0.03f)),
            cornerRadius = CornerRadius(width / 2f, open / 2f),
        )
    }

    // Round "o" for error.
    if (mouthRound > 0.03f) {
        drawCircle(
            color = color.copy(alpha = 0.95f * mouthRound),
            radius = radius * 0.075f * mouthRound,
            center = Offset(center.x, mouthY),
            style = Stroke(width = radius * 0.05f),
        )
    }

    val curveAlpha = (1f - mouthOpen) * (1f - mouthRound)
    if (curveAlpha <= 0.03f) return
    val halfWidth = radius * (0.14f + 0.10f * kotlin.math.abs(mouthCurve))
    val controlY = mouthY + mouthCurve * radius * 0.26f
    val waveAmp = mouthWave * radius * 0.085f
    val path = Path().apply {
        moveTo(center.x - halfWidth, mouthY - mouthCurve * radius * 0.03f)
        quadraticBezierTo(
            center.x - halfWidth * 0.5f, controlY - waveAmp,
            center.x, mouthY + mouthCurve * radius * 0.13f,
        )
        quadraticBezierTo(
            center.x + halfWidth * 0.5f, controlY + waveAmp,
            center.x + halfWidth, mouthY - mouthCurve * radius * 0.03f,
        )
    }
    drawPath(
        path,
        color.copy(alpha = 0.95f * curveAlpha),
        style = Stroke(width = radius * 0.062f, cap = StrokeCap.Round),
    )
}

/** Human-readable status line for the current orb emotion. */
internal fun orbStatusText(emotion: OrbEmotion): String =
    orbStatusText(OrbStateMapping.fromEmotion(emotion))

internal fun orbStatusText(state: ShylyOrbState): String = when (state) {
    ShylyOrbState.IDLE -> "Ready when you are"
    ShylyOrbState.LISTENING -> "Listening…"
    ShylyOrbState.THINKING -> "Thinking through your question"
    ShylyOrbState.PROCESSING -> "Working on that"
    ShylyOrbState.ACTING -> "Working on it"
    ShylyOrbState.SPEAKING -> "Speaking"
    ShylyOrbState.HAPPY -> "Happy to help"
    ShylyOrbState.CONCERNED -> "I'm sorry about that"
    ShylyOrbState.CONFUSED -> "Let me make sure I understood"
    ShylyOrbState.ERROR -> "Something interrupted that"
}
