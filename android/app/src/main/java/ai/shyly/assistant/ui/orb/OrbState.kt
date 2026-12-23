package ai.shyly.assistant.ui.orb

import ai.shyly.assistant.assistant.OrbEmotion

/**
 * Visual states of the orb (Stage 4). The logic layer speaks
 * [OrbEmotion]; the orb speaks these. ACTING is shown as PROCESSING
 * (a ring sweep while a real action runs) and SAD is shown as
 * CONCERNED (tilted eyes, slow warm light) — SHYLY is never a sad
 * cartoon face.
 */
internal enum class OrbVisualState {
    IDLE,
    LISTENING,
    THINKING,
    PROCESSING,
    SPEAKING,
    HAPPY,
    CONCERNED,
    CONFUSED,
    ERROR,
}

internal fun OrbEmotion.toVisualState(): OrbVisualState = when (this) {
    OrbEmotion.IDLE -> OrbVisualState.IDLE
    OrbEmotion.LISTENING -> OrbVisualState.LISTENING
    OrbEmotion.THINKING -> OrbVisualState.THINKING
    OrbEmotion.ACTING -> OrbVisualState.PROCESSING
    OrbEmotion.SPEAKING -> OrbVisualState.SPEAKING
    OrbEmotion.HAPPY -> OrbVisualState.HAPPY
    OrbEmotion.SAD -> OrbVisualState.CONCERNED
    OrbEmotion.CONFUSED -> OrbVisualState.CONFUSED
    OrbEmotion.ERROR -> OrbVisualState.ERROR
}

/**
 * Every continuously-blendable visual parameter of the orb. A state
 * change springs between two of these (see [lerp]) so eyes, light and
 * motion morph instead of snapping. All values are unitless factors;
 * the Canvas scales them by the orb radius.
 */
internal data class OrbVisualParams(
    /** Ambient halo strength. */
    val glow: Float,
    /** 0 = cyan/blue/violet light, 1 = warm amber light. */
    val warmth: Float,
    /** Overall dimming (error rests low). */
    val dim: Float,
    /** Inner swirling-cloud energy. */
    val swirl: Float,
    /** Inner particle visibility. */
    val particles: Float,
    /** Processing ring-sweep visibility. */
    val sweepRing: Float,
    /** Listening ripple-ring visibility. */
    val listenRings: Float,
    /** Speaking pulse-ring visibility. */
    val speakPulse: Float,
    /** Breathing amplitude. */
    val breath: Float,
    /** Eye height / width factors (1 = resting capsule). */
    val eyeHeight: Float,
    val eyeWidth: Float,
    /** Eye pair vertical shift, in radii (negative = raised). */
    val eyeDy: Float,
    /** Eye tilt in degrees; mirrored signs lean the pair together. */
    val tiltLeft: Float,
    val tiltRight: Float,
    /** 0 = capsule eyes, 1 = curved smiling-arc eyes (happy). */
    val eyeCurve: Float,
    /** 0 = matched eyes, 1 = uneven eyes (confused). */
    val uneven: Float,
    /** Gaze shift, in radii. */
    val lookX: Float,
    val lookY: Float,
    /** Eye glow brightness. */
    val eyeGlow: Float,
)

internal fun orbParamsFor(state: OrbVisualState): OrbVisualParams = when (state) {
    OrbVisualState.IDLE -> OrbVisualParams(
        glow = 0.55f, warmth = 0f, dim = 0f, swirl = 0.35f, particles = 0.35f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 0f, breath = 1f,
        eyeHeight = 1f, eyeWidth = 1f, eyeDy = 0f,
        tiltLeft = 0f, tiltRight = 0f, eyeCurve = 0f, uneven = 0f,
        lookX = 0f, lookY = 0f, eyeGlow = 0.9f,
    )
    OrbVisualState.LISTENING -> OrbVisualParams(
        glow = 0.95f, warmth = 0f, dim = 0f, swirl = 0.5f, particles = 0.5f,
        sweepRing = 0f, listenRings = 1f, speakPulse = 0f, breath = 0.45f,
        eyeHeight = 1.18f, eyeWidth = 1.08f, eyeDy = -0.02f,
        tiltLeft = 0f, tiltRight = 0f, eyeCurve = 0f, uneven = 0f,
        lookX = 0f, lookY = -0.01f, eyeGlow = 1f,
    )
    OrbVisualState.THINKING -> OrbVisualParams(
        glow = 0.7f, warmth = 0.08f, dim = 0f, swirl = 1f, particles = 1f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 0f, breath = 0.55f,
        eyeHeight = 0.74f, eyeWidth = 0.96f, eyeDy = 0.01f,
        tiltLeft = -3f, tiltRight = -3f, eyeCurve = 0f, uneven = 0f,
        lookX = 0.055f, lookY = -0.065f, eyeGlow = 0.85f,
    )
    OrbVisualState.PROCESSING -> OrbVisualParams(
        glow = 0.8f, warmth = 0f, dim = 0f, swirl = 0.65f, particles = 0.6f,
        sweepRing = 1f, listenRings = 0f, speakPulse = 0f, breath = 0.4f,
        eyeHeight = 0.88f, eyeWidth = 1.02f, eyeDy = -0.01f,
        tiltLeft = 0f, tiltRight = 0f, eyeCurve = 0f, uneven = 0f,
        lookX = 0f, lookY = 0f, eyeGlow = 0.95f,
    )
    OrbVisualState.SPEAKING -> OrbVisualParams(
        glow = 0.9f, warmth = 0.05f, dim = 0f, swirl = 0.55f, particles = 0.45f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 1f, breath = 0.5f,
        eyeHeight = 0.94f, eyeWidth = 1f, eyeDy = 0f,
        tiltLeft = 0f, tiltRight = 0f, eyeCurve = 0f, uneven = 0f,
        lookX = 0f, lookY = 0.01f, eyeGlow = 1f,
    )
    OrbVisualState.HAPPY -> OrbVisualParams(
        glow = 1f, warmth = 0.18f, dim = 0f, swirl = 0.6f, particles = 0.7f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 0f, breath = 0.85f,
        eyeHeight = 0.9f, eyeWidth = 1.14f, eyeDy = -0.03f,
        tiltLeft = 0f, tiltRight = 0f, eyeCurve = 1f, uneven = 0f,
        lookX = 0f, lookY = -0.02f, eyeGlow = 1f,
    )
    OrbVisualState.CONCERNED -> OrbVisualParams(
        glow = 0.5f, warmth = 0.75f, dim = 0.12f, swirl = 0.22f, particles = 0.2f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 0f, breath = 0.7f,
        eyeHeight = 0.92f, eyeWidth = 0.98f, eyeDy = 0.035f,
        // Inner ends raised: concern carried by the eyes alone.
        tiltLeft = 15f, tiltRight = -15f, eyeCurve = 0f, uneven = 0f,
        lookX = 0f, lookY = 0.035f, eyeGlow = 0.8f,
    )
    OrbVisualState.CONFUSED -> OrbVisualParams(
        glow = 0.6f, warmth = 0.25f, dim = 0.05f, swirl = 0.45f, particles = 0.4f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 0f, breath = 0.6f,
        eyeHeight = 0.95f, eyeWidth = 1f, eyeDy = 0f,
        tiltLeft = -9f, tiltRight = 5f, eyeCurve = 0f, uneven = 1f,
        lookX = -0.05f, lookY = -0.02f, eyeGlow = 0.88f,
    )
    OrbVisualState.ERROR -> OrbVisualParams(
        glow = 0.32f, warmth = 1f, dim = 0.45f, swirl = 0.12f, particles = 0.1f,
        sweepRing = 0f, listenRings = 0f, speakPulse = 0f, breath = 0.35f,
        eyeHeight = 0.72f, eyeWidth = 0.96f, eyeDy = 0.04f,
        tiltLeft = 6f, tiltRight = -6f, eyeCurve = 0f, uneven = 0f,
        lookX = 0f, lookY = 0.045f, eyeGlow = 0.55f,
    )
}

/** Blend two parameter sets; [t] is the spring progress, 0..1. */
internal fun lerpOrbParams(from: OrbVisualParams, to: OrbVisualParams, t: Float): OrbVisualParams {
    fun mix(a: Float, b: Float) = a + (b - a) * t
    return OrbVisualParams(
        glow = mix(from.glow, to.glow),
        warmth = mix(from.warmth, to.warmth),
        dim = mix(from.dim, to.dim),
        swirl = mix(from.swirl, to.swirl),
        particles = mix(from.particles, to.particles),
        sweepRing = mix(from.sweepRing, to.sweepRing),
        listenRings = mix(from.listenRings, to.listenRings),
        speakPulse = mix(from.speakPulse, to.speakPulse),
        breath = mix(from.breath, to.breath),
        eyeHeight = mix(from.eyeHeight, to.eyeHeight),
        eyeWidth = mix(from.eyeWidth, to.eyeWidth),
        eyeDy = mix(from.eyeDy, to.eyeDy),
        tiltLeft = mix(from.tiltLeft, to.tiltLeft),
        tiltRight = mix(from.tiltRight, to.tiltRight),
        eyeCurve = mix(from.eyeCurve, to.eyeCurve),
        uneven = mix(from.uneven, to.uneven),
        lookX = mix(from.lookX, to.lookX),
        lookY = mix(from.lookY, to.lookY),
        eyeGlow = mix(from.eyeGlow, to.eyeGlow),
    )
}

/** Human-readable status line for the current orb emotion. */
internal fun orbStatusText(emotion: OrbEmotion): String = when (emotion.toVisualState()) {
    OrbVisualState.IDLE -> "Ready when you are"
    OrbVisualState.LISTENING -> "Listening…"
    OrbVisualState.THINKING -> "Thinking through your question"
    OrbVisualState.PROCESSING -> "Processing…"
    OrbVisualState.SPEAKING -> "Speaking"
    OrbVisualState.HAPPY -> "Happy to help"
    OrbVisualState.CONCERNED -> "Let's sort that out together"
    OrbVisualState.CONFUSED -> "Let me make sure I understood"
    OrbVisualState.ERROR -> "Something interrupted that"
}
