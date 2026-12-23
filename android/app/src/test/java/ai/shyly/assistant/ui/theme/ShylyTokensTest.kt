package ai.shyly.assistant.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Migrated to the 2.0.0 token API. The old ShylyTokens.lightColors /
 * darkColors / colorScheme / typography / Ambient API was removed in the
 * rewrite; colour schemes are private to ShylyTheme, so contrast is
 * asserted on the accessible palette pairs that feed them.
 */
class ShylyTokensTest {

    private fun luminance(c: Color): Double {
        fun channel(v: Float): Double {
            val x = v.toDouble()
            return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) +
            0.0722 * channel(c.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = luminance(fg)
        val l2 = luminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun assertContrast(
        label: String,
        foreground: Color,
        background: Color,
        minimum: Double = 4.5,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("$label contrast $ratio < $minimum", ratio >= minimum)
    }

    @Test
    fun brandAccentsAndBackgroundsMatchMasterPrompt() {
        assertEquals(Color(0xFF35E0FF), ShylyTokens.AccentCyan)
        assertEquals(Color(0xFF3D7BFF), ShylyTokens.AccentBlue)
        assertEquals(Color(0xFF8B5CFF), ShylyTokens.AccentViolet)
        assertEquals(Color(0xFF070A14), ShylyTokens.DarkBackground)
        assertEquals(Color(0xFFF4F6FB), ShylyTokens.LightBackground)
    }

    @Test
    fun lightTextPairsMeetWcagAa() {
        assertContrast("onSurface/surface", ShylyPalette.LightOnSurface, ShylyPalette.LightSurface)
        assertContrast("onSurface/background", ShylyPalette.LightOnSurface, ShylyPalette.LightBackground)
        assertContrast(
            "onSurfaceVariant/surfaceVariant",
            ShylyPalette.LightOnSurfaceVariant, ShylyPalette.LightSurfaceVariant,
        )
        assertContrast("primary/background", ShylyPalette.LightPrimary, ShylyPalette.LightBackground)
        assertContrast("secondary/background", ShylyPalette.LightSecondary, ShylyPalette.LightBackground)
        assertContrast("tertiary/background", ShylyPalette.LightTertiary, ShylyPalette.LightBackground)
    }

    @Test
    fun darkTextPairsMeetWcagAa() {
        assertContrast("onSurface/surface", ShylyPalette.DarkOnSurface, ShylyPalette.DarkSurface)
        assertContrast("onSurface/background", ShylyPalette.DarkOnSurface, ShylyPalette.DarkBackground)
        assertContrast(
            "onSurfaceVariant/surfaceVariant",
            ShylyPalette.DarkOnSurfaceVariant, ShylyPalette.DarkSurfaceVariant,
        )
        assertContrast("primary/background", ShylyPalette.DarkPrimary, ShylyPalette.DarkBackground)
        assertContrast("secondary/background", ShylyPalette.DarkSecondary, ShylyPalette.DarkBackground)
        assertContrast("tertiary/background", ShylyPalette.DarkTertiary, ShylyPalette.DarkBackground)
    }

    @Test
    fun spacingAndRadiusScalesAreMonotonic() {
        val space = listOf(
            ShylyTokens.Space.xs, ShylyTokens.Space.sm, ShylyTokens.Space.md,
            ShylyTokens.Space.lg, ShylyTokens.Space.xl, ShylyTokens.Space.xxl,
            ShylyTokens.Space.xxxl,
        )
        assertEquals(space.sorted(), space)
        assertEquals(4.dp, ShylyTokens.Space.xs)
        val radius = listOf(
            ShylyTokens.Radius.xs, ShylyTokens.Radius.sm, ShylyTokens.Radius.md,
            ShylyTokens.Radius.lg, ShylyTokens.Radius.xl,
        )
        assertEquals(radius.sorted(), radius)
        assertTrue(ShylyTokens.Radius.pill > ShylyTokens.Radius.sheet)
        assertEquals(1.dp, ShylyTokens.hairline)
    }

    @Test
    fun motionDurationsAreOrderedAndPositive() {
        assertTrue(ShylyTokens.Motion.fast < ShylyTokens.Motion.medium)
        assertTrue(ShylyTokens.Motion.medium < ShylyTokens.Motion.slow)
        assertTrue(ShylyTokens.Motion.theme in 1..1000)
        assertTrue(ShylyTokens.Motion.breath > ShylyTokens.Motion.sweep)
        assertTrue(ShylyTokens.Motion.swirl > ShylyTokens.Motion.breath)
    }

    @Test
    fun glassTokensAreTranslucentAndModeCorrect() {
        assertTrue(DarkGlass.isDark)
        assertTrue(!LightGlass.isDark)
        listOf(DarkGlass, LightGlass).forEach { glass ->
            // Fill stays see-through; sheet fill is near-opaque for readability.
            assertTrue(glass.fillTop.alpha in 0.01f..0.99f)
            assertTrue(glass.fillBottom.alpha in 0.01f..0.99f)
            assertTrue(glass.sheetFill.alpha >= 0.9f)
            assertTrue(glass.edgeCyan.alpha in 0.05f..0.6f)
            assertTrue(glass.edgeViolet.alpha in 0.05f..0.6f)
            assertTrue(glass.scrim.alpha in 0.2f..0.7f)
        }
    }

    @Test
    fun blurRadiiArePositive() {
        assertTrue(ShylyTokens.Blur.backdropGlow > ShylyTokens.Blur.glassGlow)
        assertTrue(ShylyTokens.Blur.glassGlow > 0.dp)
    }
}
