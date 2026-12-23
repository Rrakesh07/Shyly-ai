package ai.shyly.assistant.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShylyTokensTest {

    private fun assertContrast(
        label: String,
        foreground: Color,
        background: Color,
        minimum: Double = 4.5,
    ) {
        val ratio = ShylyTokens.contrastRatio(foreground, background)
        assertTrue("$label contrast $ratio < $minimum", ratio >= minimum)
    }

    @Test
    fun lightTextPairsMeetWcagAa() {
        val c = ShylyTokens.lightColors
        assertContrast("onSurface/surface", c.onSurface, c.surface)
        assertContrast("onBackground/background", c.onBackground, c.background)
        assertContrast("onSurfaceVariant/surface", c.onSurfaceVariant, c.surface)
        assertContrast("onSurfaceVariant/surfaceVariant", c.onSurfaceVariant, c.surfaceVariant)
        assertContrast("onPrimary/primary", c.onPrimary, c.primary)
        assertContrast("primary/background", c.primary, c.background)
        assertContrast("onPrimaryContainer/primaryContainer", c.onPrimaryContainer, c.primaryContainer)
        assertContrast("onSecondary/secondary", c.onSecondary, c.secondary)
        assertContrast("secondary/background", c.secondary, c.background)
        assertContrast("onSecondaryContainer/secondaryContainer", c.onSecondaryContainer, c.secondaryContainer)
        assertContrast("onTertiary/tertiary", c.onTertiary, c.tertiary)
        assertContrast("tertiary/background", c.tertiary, c.background)
        assertContrast("onTertiaryContainer/tertiaryContainer", c.onTertiaryContainer, c.tertiaryContainer)
        assertContrast("onError/error", c.onError, c.error)
        assertContrast("error/background", c.error, c.background)
        assertContrast("onErrorContainer/errorContainer", c.onErrorContainer, c.errorContainer)
        assertContrast("inverseOnSurface/inverseSurface", c.inverseOnSurface, c.inverseSurface)
    }

    @Test
    fun darkTextPairsMeetWcagAa() {
        val c = ShylyTokens.darkColors
        assertContrast("onSurface/surface", c.onSurface, c.surface)
        assertContrast("onBackground/background", c.onBackground, c.background)
        assertContrast("onSurfaceVariant/surface", c.onSurfaceVariant, c.surface)
        assertContrast("onSurfaceVariant/surfaceVariant", c.onSurfaceVariant, c.surfaceVariant)
        assertContrast("onPrimary/primary", c.onPrimary, c.primary)
        assertContrast("primary/background", c.primary, c.background)
        assertContrast("onPrimaryContainer/primaryContainer", c.onPrimaryContainer, c.primaryContainer)
        assertContrast("onSecondary/secondary", c.onSecondary, c.secondary)
        assertContrast("secondary/background", c.secondary, c.background)
        assertContrast("onSecondaryContainer/secondaryContainer", c.onSecondaryContainer, c.secondaryContainer)
        assertContrast("onTertiary/tertiary", c.onTertiary, c.tertiary)
        assertContrast("tertiary/background", c.tertiary, c.background)
        assertContrast("onTertiaryContainer/tertiaryContainer", c.onTertiaryContainer, c.tertiaryContainer)
        assertContrast("onError/error", c.onError, c.error)
        assertContrast("error/background", c.error, c.background)
        assertContrast("onErrorContainer/errorContainer", c.onErrorContainer, c.errorContainer)
        assertContrast("inverseOnSurface/inverseSurface", c.inverseOnSurface, c.inverseSurface)
    }

    @Test
    fun contrastMathSanity() {
        assertEquals(21.0, ShylyTokens.contrastRatio(Color.Black, Color.White), 0.01)
        assertEquals(1.0, ShylyTokens.contrastRatio(Color.White, Color.White), 0.0001)
        // Symmetric.
        val a = ShylyTokens.lightColors.primary
        val b = ShylyTokens.lightColors.background
        assertEquals(
            ShylyTokens.contrastRatio(a, b),
            ShylyTokens.contrastRatio(b, a),
            0.0001,
        )
    }

    @Test
    fun darkIsActuallyDarkAndLightIsActuallyLight() {
        assertTrue(ShylyTokens.relativeLuminance(ShylyTokens.darkColors.background) < 0.02)
        assertTrue(ShylyTokens.relativeLuminance(ShylyTokens.lightColors.background) > 0.8)
        assertTrue(
            ShylyTokens.relativeLuminance(ShylyTokens.darkColors.surface) <
                ShylyTokens.relativeLuminance(ShylyTokens.lightColors.surface),
        )
    }

    @Test
    fun motionTokensAreOrderedAndSane() {
        val m = ShylyTokens.Motion
        assertTrue(m.instantMs in 1..150)
        assertTrue(m.instantMs < m.fastMs)
        assertTrue(m.fastMs < m.standardMs)
        assertTrue(m.standardMs < m.emphasizedMs)
        assertTrue(m.emphasizedMs <= 600)
        assertTrue(m.themeMs in 200..800)
        assertTrue(m.orbStateMs in 300..900)
        assertTrue(m.breathMs in 2_500..6_000)
        assertTrue(m.blinkCloseMs < m.blinkOpenMs)
        // Springs: calm never bounces, orb has only a hint of life.
        assertTrue(m.calmSpring<Float>().dampingRatio >= 1f)
        assertTrue(m.orbSpring<Float>().dampingRatio in 0.7f..0.95f)
        assertTrue(m.levelSpring<Float>().dampingRatio >= 1f)
        assertTrue(m.orbSpring<Float>().stiffness < m.levelSpring<Float>().stiffness)
    }

    @Test
    fun spacingAndRadiiScalesAreMonotonic() {
        val spacing = listOf(
            ShylyTokens.Spacing.xxs, ShylyTokens.Spacing.xs, ShylyTokens.Spacing.sm,
            ShylyTokens.Spacing.md, ShylyTokens.Spacing.lg, ShylyTokens.Spacing.xl,
            ShylyTokens.Spacing.xxl, ShylyTokens.Spacing.xxxl, ShylyTokens.Spacing.huge,
        ).map { it.value }
        assertEquals(spacing.sorted(), spacing)
        assertEquals(spacing.distinct().size, spacing.size)

        val radii = listOf(
            ShylyTokens.Radii.extraSmall, ShylyTokens.Radii.small,
            ShylyTokens.Radii.medium, ShylyTokens.Radii.large,
            ShylyTokens.Radii.extraLarge,
        ).map { it.value }
        assertEquals(radii.sorted(), radii)
    }

    @Test
    fun glassAndAmbientAlphasAreSubtle() {
        val glass = ShylyTokens.Glass
        listOf(
            glass.surfaceAlphaLight, glass.surfaceAlphaDark,
            glass.borderAlphaLight, glass.borderAlphaDark,
            glass.sheenAlphaLight, glass.sheenAlphaDark,
        ).forEach { assertTrue(it in 0f..1f) }
        // Sheets stay near-opaque for readability.
        assertTrue(glass.sheetAlphaLight > 0.9f && glass.sheetAlphaDark > 0.9f)
        // Ambient glows never wash out content.
        listOf(
            ShylyTokens.Ambient.cyanAlphaLight, ShylyTokens.Ambient.cyanAlphaDark,
            ShylyTokens.Ambient.violetAlphaLight, ShylyTokens.Ambient.violetAlphaDark,
            ShylyTokens.Ambient.blueAlphaLight, ShylyTokens.Ambient.blueAlphaDark,
        ).forEach { assertTrue(it in 0.05f..0.30f) }
    }

    @Test
    fun typographyScaleDescends() {
        val t = ShylyTokens.typography
        assertTrue(t.displayLarge.fontSize.value > t.headlineLarge.fontSize.value)
        assertTrue(t.headlineLarge.fontSize.value > t.titleLarge.fontSize.value)
        assertTrue(t.titleLarge.fontSize.value > t.bodyLarge.fontSize.value)
        assertTrue(t.bodyLarge.fontSize.value > t.bodyMedium.fontSize.value)
        assertTrue(t.bodyMedium.fontSize.value > t.bodySmall.fontSize.value)
        assertTrue(t.bodyLarge.lineHeight.value > t.bodyLarge.fontSize.value)
    }

    @Test
    fun colorSchemeMirrorsTokens() {
        val light = ShylyTokens.colorScheme(dark = false)
        assertEquals(ShylyTokens.lightColors.primary, light.primary)
        assertEquals(ShylyTokens.lightColors.background, light.background)
        assertEquals(ShylyTokens.lightColors.surfaceContainerHigh, light.surfaceContainerHigh)
        val dark = ShylyTokens.colorScheme(dark = true)
        assertEquals(ShylyTokens.darkColors.primary, dark.primary)
        assertEquals(ShylyTokens.darkColors.background, dark.background)
        assertEquals(ShylyTokens.darkColors.error, dark.error)
    }
}
