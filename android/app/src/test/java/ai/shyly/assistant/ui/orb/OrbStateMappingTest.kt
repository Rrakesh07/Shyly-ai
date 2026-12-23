package ai.shyly.assistant.ui.orb

import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.voice.VoiceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbStateMappingTest {

    @Test
    fun everyEmotionMapsToAnOrbState() {
        val expected = mapOf(
            OrbEmotion.IDLE to ShylyOrbState.IDLE,
            OrbEmotion.LISTENING to ShylyOrbState.LISTENING,
            OrbEmotion.THINKING to ShylyOrbState.THINKING,
            OrbEmotion.ACTING to ShylyOrbState.ACTING,
            OrbEmotion.SPEAKING to ShylyOrbState.SPEAKING,
            OrbEmotion.HAPPY to ShylyOrbState.HAPPY,
            OrbEmotion.SAD to ShylyOrbState.CONCERNED,
            OrbEmotion.CONFUSED to ShylyOrbState.CONFUSED,
            OrbEmotion.ERROR to ShylyOrbState.ERROR,
        )
        assertEquals(OrbEmotion.entries.size, expected.size)
        expected.forEach { (emotion, state) ->
            assertEquals(state, OrbStateMapping.fromEmotion(emotion))
        }
    }

    @Test
    fun voiceProcessingIsDistinctFromThinking() {
        assertEquals(
            ShylyOrbState.PROCESSING,
            OrbStateMapping.fromVoiceState(VoiceState.PROCESSING),
        )
        assertEquals(ShylyOrbState.IDLE, OrbStateMapping.fromVoiceState(VoiceState.IDLE))
        assertEquals(
            ShylyOrbState.LISTENING,
            OrbStateMapping.fromVoiceState(VoiceState.LISTENING),
        )
        assertEquals(
            ShylyOrbState.SPEAKING,
            OrbStateMapping.fromVoiceState(VoiceState.SPEAKING),
        )
        // Paused keeps the speaking face, matching OrbStateResolver.
        assertEquals(
            ShylyOrbState.SPEAKING,
            OrbStateMapping.fromVoiceState(VoiceState.PAUSED),
        )
        assertEquals(ShylyOrbState.ERROR, OrbStateMapping.fromVoiceState(VoiceState.ERROR))
    }

    @Test
    fun everyStateHasASpecWithinCaps() {
        ShylyOrbState.entries.forEach { state ->
            val spec = OrbStateMapping.spec(state)
            assertTrue(
                "$state particles ${spec.particles} over cap",
                spec.particles in 0..OrbVisualSpec.MAX_ORB_PARTICLES,
            )
            assertTrue("$state glow", spec.glow in 0f..1f)
            assertTrue("$state eyeHeight", spec.eyeHeight in 0.3f..1.4f)
            assertTrue("$state mouthCurve", spec.mouthCurve in -1f..1f)
            assertTrue("$state baseScale", spec.baseScale in 0.9f..1.1f)
            val weightSum = spec.cyanWeight + spec.blueWeight +
                spec.violetWeight + spec.errorWeight
            assertTrue("$state palette weights", weightSum > 0f)
        }
        assertEquals(24, OrbVisualSpec.MAX_ORB_PARTICLES)
    }

    @Test
    fun errorIsTheOnlyStateWithErrorColourDominant() {
        ShylyOrbState.entries.forEach { state ->
            val spec = OrbStateMapping.spec(state)
            if (state == ShylyOrbState.ERROR) {
                assertTrue(spec.errorWeight >= 1f)
                assertEquals(OrbParticleMode.NONE, spec.particleMode)
            } else {
                assertTrue("$state errorWeight", spec.errorWeight < 0.2f)
            }
        }
    }

    @Test
    fun expressiveStatesAreVisuallyDistinct() {
        val happy = OrbStateMapping.spec(ShylyOrbState.HAPPY)
        val concerned = OrbStateMapping.spec(ShylyOrbState.CONCERNED)
        val confused = OrbStateMapping.spec(ShylyOrbState.CONFUSED)
        assertTrue(happy.mouthCurve > 0.8f)
        assertTrue(concerned.mouthCurve < 0f && concerned.browRaise > 0.8f)
        assertTrue(confused.mouthWave > 0.8f && confused.browAsymmetry > 0.8f)
        assertEquals(
            OrbRingMode.PULSE,
            OrbStateMapping.spec(ShylyOrbState.LISTENING).ringMode,
        )
        assertEquals(
            OrbRingMode.ARC,
            OrbStateMapping.spec(ShylyOrbState.ACTING).ringMode,
        )
    }

    @Test
    fun lerpEndpointsAndMidpoint() {
        val from = OrbStateMapping.spec(ShylyOrbState.IDLE)
        val to = OrbStateMapping.spec(ShylyOrbState.HAPPY)
        assertEquals(from.eyeHeight, OrbStateMapping.lerp(from, to, 0f).eyeHeight, 0.0001f)
        assertEquals(to.eyeHeight, OrbStateMapping.lerp(from, to, 1f).eyeHeight, 0.0001f)
        val mid = OrbStateMapping.lerp(from, to, 0.5f)
        assertEquals((from.mouthCurve + to.mouthCurve) / 2f, mid.mouthCurve, 0.0001f)
        assertTrue(mid.particles in 0..OrbVisualSpec.MAX_ORB_PARTICLES)
        // Out-of-range fractions clamp instead of extrapolating.
        assertEquals(to.glow, OrbStateMapping.lerp(from, to, 2f).glow, 0.0001f)
        assertEquals(from.glow, OrbStateMapping.lerp(from, to, -1f).glow, 0.0001f)
    }

    @Test
    fun statusTextCoversEveryState() {
        ShylyOrbState.entries.forEach { state ->
            assertTrue(orbStatusText(state).isNotBlank())
        }
        OrbEmotion.entries.forEach { emotion ->
            assertTrue(orbStatusText(emotion).isNotBlank())
        }
    }
}
