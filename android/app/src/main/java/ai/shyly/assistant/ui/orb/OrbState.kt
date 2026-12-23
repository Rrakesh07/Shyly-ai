package ai.shyly.assistant.ui.orb

import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.voice.VoiceState

/**
 * The orb engine's explicit visual states. This is the rendering-level
 * state set: it covers every [OrbEmotion] the assistant logic produces,
 * plus PROCESSING (voice pipeline busy, distinct from open-ended
 * THINKING) and CONCERNED (the gentle face for SAD / apologetic replies).
 * CONFUSED already exists in [OrbEmotion] and maps straight through.
 */
internal enum class ShylyOrbState {
    IDLE,
    LISTENING,
    THINKING,
    PROCESSING,
    ACTING,
    SPEAKING,
    HAPPY,
    CONCERNED,
    CONFUSED,
    ERROR,
}

/** How the capped particle field behaves in a state. */
internal enum class OrbParticleMode { DRIFT, ORBIT, RISE, SPARKLE, NONE }

/** The ring drawn around the sphere, if any. */
internal enum class OrbRingMode { NONE, PULSE, ARC, DOUBLE }

/**
 * Pure visual parameters for one orb state. The renderer animates between
 * specs, so every field is a plain float/enum that can be interpolated
 * (enums switch at the midpoint of the transition).
 *
 * Colour is expressed as weights over the token glow palette
 * (cyan / electric blue / violet / error) so the orb follows the theme.
 */
internal data class OrbVisualSpec(
    val cyanWeight: Float,
    val blueWeight: Float,
    val violetWeight: Float,
    val errorWeight: Float,
    /** Eye height/width multipliers relative to the idle eye. */
    val eyeHeight: Float,
    val eyeWidth: Float,
    /** Gaze offset in orb-radius units. */
    val lookX: Float,
    val lookY: Float,
    /** Inner-brow raise: +1 concerned, 0 neutral, -1 relaxed/happy. */
    val browRaise: Float,
    /** Brow asymmetry for confusion (one brow up). */
    val browAsymmetry: Float,
    /** Mouth curve: +1 smile, 0 flat, -1 frown. */
    val mouthCurve: Float,
    /** Wavy unsure mouth amount 0..1. */
    val mouthWave: Float,
    /** Small round "o" mouth amount 0..1 (error). */
    val mouthRound: Float,
    /** Outer glow strength 0..1. */
    val glow: Float,
    /** Particle count, hard-capped by [MAX_ORB_PARTICLES]. */
    val particles: Int,
    val particleMode: OrbParticleMode,
    val ringMode: OrbRingMode,
    /** Breathing period multiplier (lower = faster). */
    val breathScale: Float,
    /** Resting sphere scale. */
    val baseScale: Float,
) {
    companion object {
        const val MAX_ORB_PARTICLES: Int = 24
    }
}

internal object OrbStateMapping {

    fun fromEmotion(emotion: OrbEmotion): ShylyOrbState = when (emotion) {
        OrbEmotion.IDLE -> ShylyOrbState.IDLE
        OrbEmotion.LISTENING -> ShylyOrbState.LISTENING
        OrbEmotion.THINKING -> ShylyOrbState.THINKING
        OrbEmotion.ACTING -> ShylyOrbState.ACTING
        OrbEmotion.SPEAKING -> ShylyOrbState.SPEAKING
        OrbEmotion.HAPPY -> ShylyOrbState.HAPPY
        // An apologetic/sad reply gets the concerned face: raised inner
        // brows and a softened mouth, never theatrical sadness.
        OrbEmotion.SAD -> ShylyOrbState.CONCERNED
        OrbEmotion.CONFUSED -> ShylyOrbState.CONFUSED
        OrbEmotion.ERROR -> ShylyOrbState.ERROR
    }

    fun fromVoiceState(voiceState: VoiceState): ShylyOrbState = when (voiceState) {
        VoiceState.IDLE -> ShylyOrbState.IDLE
        VoiceState.LISTENING -> ShylyOrbState.LISTENING
        // The voice pipeline is working on captured audio: PROCESSING,
        // visually tighter/faster than open-ended THINKING.
        VoiceState.PROCESSING -> ShylyOrbState.PROCESSING
        // PAUSED keeps the speaking face, matching OrbStateResolver.
        VoiceState.SPEAKING, VoiceState.PAUSED -> ShylyOrbState.SPEAKING
        VoiceState.ERROR -> ShylyOrbState.ERROR
    }

    fun spec(state: ShylyOrbState): OrbVisualSpec = when (state) {
        ShylyOrbState.IDLE -> OrbVisualSpec(
            cyanWeight = 0.45f, blueWeight = 1f, violetWeight = 0.8f, errorWeight = 0f,
            eyeHeight = 1f, eyeWidth = 1f, lookX = 0f, lookY = 0f,
            browRaise = 0f, browAsymmetry = 0f,
            mouthCurve = 0.45f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.55f, particles = 6, particleMode = OrbParticleMode.DRIFT,
            ringMode = OrbRingMode.NONE, breathScale = 1f, baseScale = 1f,
        )
        ShylyOrbState.LISTENING -> OrbVisualSpec(
            cyanWeight = 1f, blueWeight = 0.9f, violetWeight = 0.45f, errorWeight = 0f,
            eyeHeight = 1.18f, eyeWidth = 1.06f, lookX = 0f, lookY = -0.02f,
            browRaise = 0.15f, browAsymmetry = 0f,
            mouthCurve = 0.25f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.9f, particles = 10, particleMode = OrbParticleMode.DRIFT,
            ringMode = OrbRingMode.PULSE, breathScale = 0.8f, baseScale = 1.03f,
        )
        ShylyOrbState.THINKING -> OrbVisualSpec(
            cyanWeight = 0.5f, blueWeight = 0.85f, violetWeight = 1f, errorWeight = 0f,
            eyeHeight = 0.72f, eyeWidth = 0.95f, lookX = 0.07f, lookY = -0.08f,
            browRaise = 0.1f, browAsymmetry = 0f,
            mouthCurve = 0.1f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.7f, particles = 18, particleMode = OrbParticleMode.ORBIT,
            ringMode = OrbRingMode.NONE, breathScale = 1.15f, baseScale = 0.99f,
        )
        ShylyOrbState.PROCESSING -> OrbVisualSpec(
            cyanWeight = 0.85f, blueWeight = 1f, violetWeight = 0.7f, errorWeight = 0f,
            eyeHeight = 0.8f, eyeWidth = 0.98f, lookX = 0f, lookY = -0.04f,
            browRaise = 0.05f, browAsymmetry = 0f,
            mouthCurve = 0.05f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.8f, particles = OrbVisualSpec.MAX_ORB_PARTICLES,
            particleMode = OrbParticleMode.ORBIT,
            ringMode = OrbRingMode.ARC, breathScale = 0.7f, baseScale = 1f,
        )
        ShylyOrbState.ACTING -> OrbVisualSpec(
            cyanWeight = 0.9f, blueWeight = 1f, violetWeight = 0.55f, errorWeight = 0f,
            eyeHeight = 0.86f, eyeWidth = 1.02f, lookX = 0f, lookY = -0.01f,
            browRaise = -0.05f, browAsymmetry = 0f,
            mouthCurve = 0.3f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.85f, particles = 12, particleMode = OrbParticleMode.ORBIT,
            ringMode = OrbRingMode.ARC, breathScale = 0.75f, baseScale = 1.01f,
        )
        ShylyOrbState.SPEAKING -> OrbVisualSpec(
            cyanWeight = 0.8f, blueWeight = 0.95f, violetWeight = 0.75f, errorWeight = 0f,
            eyeHeight = 0.92f, eyeWidth = 1f, lookX = 0f, lookY = 0f,
            browRaise = 0f, browAsymmetry = 0f,
            mouthCurve = 0.35f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.85f, particles = 8, particleMode = OrbParticleMode.DRIFT,
            ringMode = OrbRingMode.DOUBLE, breathScale = 0.85f, baseScale = 1.02f,
        )
        ShylyOrbState.HAPPY -> OrbVisualSpec(
            cyanWeight = 1f, blueWeight = 0.7f, violetWeight = 0.85f, errorWeight = 0f,
            eyeHeight = 0.55f, eyeWidth = 1.14f, lookX = 0f, lookY = -0.03f,
            browRaise = -0.4f, browAsymmetry = 0f,
            mouthCurve = 1f, mouthWave = 0f, mouthRound = 0f,
            glow = 1f, particles = 16, particleMode = OrbParticleMode.RISE,
            ringMode = OrbRingMode.NONE, breathScale = 0.8f, baseScale = 1.04f,
        )
        ShylyOrbState.CONCERNED -> OrbVisualSpec(
            cyanWeight = 0.35f, blueWeight = 0.8f, violetWeight = 0.65f, errorWeight = 0.08f,
            eyeHeight = 0.88f, eyeWidth = 0.98f, lookX = 0f, lookY = 0.04f,
            browRaise = 1f, browAsymmetry = 0f,
            mouthCurve = -0.55f, mouthWave = 0f, mouthRound = 0f,
            glow = 0.4f, particles = 4, particleMode = OrbParticleMode.DRIFT,
            ringMode = OrbRingMode.NONE, breathScale = 1.25f, baseScale = 0.98f,
        )
        ShylyOrbState.CONFUSED -> OrbVisualSpec(
            cyanWeight = 0.55f, blueWeight = 0.8f, violetWeight = 0.95f, errorWeight = 0f,
            eyeHeight = 0.9f, eyeWidth = 1f, lookX = -0.05f, lookY = -0.02f,
            browRaise = 0.35f, browAsymmetry = 1f,
            mouthCurve = 0f, mouthWave = 1f, mouthRound = 0f,
            glow = 0.55f, particles = 8, particleMode = OrbParticleMode.SPARKLE,
            ringMode = OrbRingMode.NONE, breathScale = 1.05f, baseScale = 0.995f,
        )
        ShylyOrbState.ERROR -> OrbVisualSpec(
            cyanWeight = 0.25f, blueWeight = 0.45f, violetWeight = 0.5f, errorWeight = 1f,
            eyeHeight = 0.78f, eyeWidth = 1f, lookX = 0f, lookY = 0.03f,
            browRaise = 0.7f, browAsymmetry = 0f,
            mouthCurve = 0f, mouthWave = 0f, mouthRound = 1f,
            glow = 0.65f, particles = 0, particleMode = OrbParticleMode.NONE,
            ringMode = OrbRingMode.NONE, breathScale = 1.3f, baseScale = 0.97f,
        )
    }

    /** Linear interpolation between two specs; enums follow [to] past halfway. */
    fun lerp(from: OrbVisualSpec, to: OrbVisualSpec, fraction: Float): OrbVisualSpec {
        val f = fraction.coerceIn(0f, 1f)
        fun mix(a: Float, b: Float): Float = a + (b - a) * f
        return OrbVisualSpec(
            cyanWeight = mix(from.cyanWeight, to.cyanWeight),
            blueWeight = mix(from.blueWeight, to.blueWeight),
            violetWeight = mix(from.violetWeight, to.violetWeight),
            errorWeight = mix(from.errorWeight, to.errorWeight),
            eyeHeight = mix(from.eyeHeight, to.eyeHeight),
            eyeWidth = mix(from.eyeWidth, to.eyeWidth),
            lookX = mix(from.lookX, to.lookX),
            lookY = mix(from.lookY, to.lookY),
            browRaise = mix(from.browRaise, to.browRaise),
            browAsymmetry = mix(from.browAsymmetry, to.browAsymmetry),
            mouthCurve = mix(from.mouthCurve, to.mouthCurve),
            mouthWave = mix(from.mouthWave, to.mouthWave),
            mouthRound = mix(from.mouthRound, to.mouthRound),
            glow = mix(from.glow, to.glow),
            particles = (from.particles + (to.particles - from.particles) * f)
                .toInt()
                .coerceIn(0, OrbVisualSpec.MAX_ORB_PARTICLES),
            particleMode = if (f < 0.5f) from.particleMode else to.particleMode,
            ringMode = if (f < 0.5f) from.ringMode else to.ringMode,
            breathScale = mix(from.breathScale, to.breathScale),
            baseScale = mix(from.baseScale, to.baseScale),
        )
    }
}
