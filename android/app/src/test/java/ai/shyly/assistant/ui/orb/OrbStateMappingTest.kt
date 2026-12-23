package ai.shyly.assistant.ui.orb

import ai.shyly.assistant.assistant.OrbEmotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Migrated to the 2.0.0 orb API ([OrbVisualState], [OrbEmotion.toVisualState],
 * [orbParamsFor], [lerpOrbParams]). The old ShylyOrbState/OrbStateMapping/
 * OrbVisualSpec API (mouth, brows, particle modes) was removed in the
 * rewrite: two soft eyes only, no mouth or eyebrows.
 */
class OrbStateMappingTest {

    @Test
    fun everyEmotionMapsToAVisualState() {
        val expected = mapOf(
            OrbEmotion.IDLE to OrbVisualState.IDLE,
            OrbEmotion.LISTENING to OrbVisualState.LISTENING,
            OrbEmotion.THINKING to OrbVisualState.THINKING,
            // ACTING shows as the PROCESSING ring sweep.
            OrbEmotion.ACTING to OrbVisualState.PROCESSING,
            OrbEmotion.SPEAKING to OrbVisualState.SPEAKING,
            OrbEmotion.HAPPY to OrbVisualState.HAPPY,
            // SAD shows as CONCERNED, never a sad cartoon face.
            OrbEmotion.SAD to OrbVisualState.CONCERNED,
            OrbEmotion.CONFUSED to OrbVisualState.CONFUSED,
            OrbEmotion.ERROR to OrbVisualState.ERROR,
        )
        assertEquals(OrbEmotion.entries.size, expected.size)
        expected.forEach { (emotion, state) ->
            assertEquals(state, emotion.toVisualState())
        }
    }

    @Test
    fun everyStateHasParamsWithinCaps() {
        OrbVisualState.entries.forEach { state ->
            val p = orbParamsFor(state)
            assertTrue("$state glow", p.glow in 0f..1f)
            assertTrue("$state warmth", p.warmth in 0f..1f)
            assertTrue("$state dim", p.dim in 0f..1f)
            assertTrue("$state swirl", p.swirl in 0f..1f)
            assertTrue("$state particles", p.particles in 0f..1f)
            assertTrue("$state sweepRing", p.sweepRing in 0f..1f)
            assertTrue("$state listenRings", p.listenRings in 0f..1f)
            assertTrue("$state speakPulse", p.speakPulse in 0f..1f)
            assertTrue("$state breath", p.breath in 0f..1f)
            assertTrue("$state eyeHeight", p.eyeHeight in 0.3f..1.4f)
            assertTrue("$state eyeWidth", p.eyeWidth in 0.5f..1.5f)
            assertTrue("$state eyeCurve", p.eyeCurve in 0f..1f)
            assertTrue("$state uneven", p.uneven in 0f..1f)
            assertTrue("$state eyeGlow", p.eyeGlow in 0f..1f)
        }
    }

    @Test
    fun errorIsDimAmberAndOnlyWarmDominantState() {
        OrbVisualState.entries.forEach { state ->
            val p = orbParamsFor(state)
            if (state == OrbVisualState.ERROR) {
                assertEquals(1f, p.warmth, 0.0001f)
                assertTrue(p.dim > 0.3f)
                assertTrue(p.particles <= 0.1f)
            } else {
                assertTrue("$state warmth", p.warmth < 1f)
            }
        }
    }

    @Test
    fun expressiveStatesAreVisuallyDistinct() {
        val happy = orbParamsFor(OrbVisualState.HAPPY)
        val concerned = orbParamsFor(OrbVisualState.CONCERNED)
        val confused = orbParamsFor(OrbVisualState.CONFUSED)
        // Happy: curved smiling-arc eyes.
        assertEquals(1f, happy.eyeCurve, 0.0001f)
        // Concerned: inner eye ends raised (mirrored tilts), warm light.
        assertTrue(concerned.tiltLeft > 0f && concerned.tiltRight < 0f)
        assertTrue(concerned.warmth > 0.5f)
        // Confused: uneven eyes.
        assertEquals(1f, confused.uneven, 0.0001f)
        // Listening ripples, processing sweeps, speaking pulses — exclusively.
        assertEquals(1f, orbParamsFor(OrbVisualState.LISTENING).listenRings, 0.0001f)
        assertEquals(1f, orbParamsFor(OrbVisualState.PROCESSING).sweepRing, 0.0001f)
        assertEquals(1f, orbParamsFor(OrbVisualState.SPEAKING).speakPulse, 0.0001f)
        assertEquals(0f, orbParamsFor(OrbVisualState.IDLE).listenRings, 0.0001f)
        assertEquals(0f, orbParamsFor(OrbVisualState.IDLE).sweepRing, 0.0001f)
        assertEquals(0f, orbParamsFor(OrbVisualState.IDLE).speakPulse, 0.0001f)
    }

    @Test
    fun lerpEndpointsAndMidpoint() {
        val from = orbParamsFor(OrbVisualState.IDLE)
        val to = orbParamsFor(OrbVisualState.HAPPY)
        assertEquals(from.eyeHeight, lerpOrbParams(from, to, 0f).eyeHeight, 0.0001f)
        assertEquals(to.eyeHeight, lerpOrbParams(from, to, 1f).eyeHeight, 0.0001f)
        val mid = lerpOrbParams(from, to, 0.5f)
        assertEquals((from.glow + to.glow) / 2f, mid.glow, 0.0001f)
        assertEquals((from.eyeCurve + to.eyeCurve) / 2f, mid.eyeCurve, 0.0001f)
    }

    @Test
    fun statusTextCoversEveryEmotion() {
        OrbEmotion.entries.forEach { emotion ->
            assertTrue(orbStatusText(emotion).isNotBlank())
        }
    }
}
