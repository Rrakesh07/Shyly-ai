package ai.shyly.assistant.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow

/**
 * SHYLY design tokens — the single source of truth for colour, type,
 * spacing, shape, elevation, glass treatment and motion.
 *
 * Light is a soft cool neutral with cyan / electric-blue / violet accents;
 * dark is a deep charcoal-midnight with the same accents kept as controlled
 * illumination rather than neon. Every text-bearing colour pair below is
 * verified at >= 4.5:1 contrast by ShylyTokensTest.
 */
internal data class ShylyColorTokens(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val outline: Color,
    val outlineVariant: Color,
    val inverseSurface: Color,
    val inverseOnSurface: Color,
    val inversePrimary: Color,
    val scrim: Color,
    /** Orb / ambient illumination accents (not text colours). */
    val glowCyan: Color,
    val glowBlue: Color,
    val glowViolet: Color,
)

internal object ShylyTokens {

    val lightColors = ShylyColorTokens(
        primary = Color(0xFF3552E8),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDEE5FF),
        onPrimaryContainer = Color(0xFF14235C),
        secondary = Color(0xFF6D3FD4),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFEBE1FF),
        onSecondaryContainer = Color(0xFF2A1157),
        tertiary = Color(0xFF00708A),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFCFF2F7),
        onTertiaryContainer = Color(0xFF00333E),
        error = Color(0xFFB3261E),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
        background = Color(0xFFF3F5FA),
        onBackground = Color(0xFF161D2E),
        surface = Color(0xFFFCFCFE),
        onSurface = Color(0xFF161D2E),
        surfaceVariant = Color(0xFFE8ECF5),
        onSurfaceVariant = Color(0xFF47536B),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF7F8FC),
        surfaceContainer = Color(0xFFEFF2F9),
        surfaceContainerHigh = Color(0xFFE7EBF5),
        surfaceContainerHighest = Color(0xFFDFE5F1),
        outline = Color(0xFF64718C),
        outlineVariant = Color(0xFFCBD3E4),
        inverseSurface = Color(0xFF232B40),
        inverseOnSurface = Color(0xFFF0F3FB),
        inversePrimary = Color(0xFFA9B8FF),
        scrim = Color(0xFF0B1020),
        glowCyan = Color(0xFF22B8D8),
        glowBlue = Color(0xFF4D6BFF),
        glowViolet = Color(0xFF8B5CF6),
    )

    val darkColors = ShylyColorTokens(
        primary = Color(0xFFA9B8FF),
        onPrimary = Color(0xFF16235C),
        primaryContainer = Color(0xFF2A3A85),
        onPrimaryContainer = Color(0xFFE1E7FF),
        secondary = Color(0xFFD3BCFF),
        onSecondary = Color(0xFF2E1656),
        secondaryContainer = Color(0xFF432A75),
        onSecondaryContainer = Color(0xFFEBDFFF),
        tertiary = Color(0xFF6FD8EC),
        onTertiary = Color(0xFF00363F),
        tertiaryContainer = Color(0xFF144D5A),
        onTertiaryContainer = Color(0xFFB8F0F7),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = Color(0xFF0A0E18),
        onBackground = Color(0xFFE8EDFA),
        surface = Color(0xFF111827),
        onSurface = Color(0xFFE8EDFA),
        surfaceVariant = Color(0xFF1C2740),
        onSurfaceVariant = Color(0xFFAEBBD6),
        surfaceContainerLowest = Color(0xFF070B13),
        surfaceContainerLow = Color(0xFF0E1524),
        surfaceContainer = Color(0xFF141E31),
        surfaceContainerHigh = Color(0xFF1A2740),
        surfaceContainerHighest = Color(0xFF223151),
        outline = Color(0xFF8A97B5),
        outlineVariant = Color(0xFF33415E),
        inverseSurface = Color(0xFFE8EDFA),
        inverseOnSurface = Color(0xFF1B2438),
        inversePrimary = Color(0xFF3552E8),
        scrim = Color(0xFF000000),
        glowCyan = Color(0xFF3FCBE4),
        glowBlue = Color(0xFF6E8CFF),
        glowViolet = Color(0xFFA78BFA),
    )

    fun colors(dark: Boolean): ShylyColorTokens = if (dark) darkColors else lightColors

    fun colorScheme(dark: Boolean): ColorScheme {
        val c = colors(dark)
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = c.primary,
            onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer,
            onPrimaryContainer = c.onPrimaryContainer,
            inversePrimary = c.inversePrimary,
            secondary = c.secondary,
            onSecondary = c.onSecondary,
            secondaryContainer = c.secondaryContainer,
            onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.tertiary,
            onTertiary = c.onTertiary,
            tertiaryContainer = c.tertiaryContainer,
            onTertiaryContainer = c.onTertiaryContainer,
            background = c.background,
            onBackground = c.onBackground,
            surface = c.surface,
            onSurface = c.onSurface,
            surfaceVariant = c.surfaceVariant,
            onSurfaceVariant = c.onSurfaceVariant,
            surfaceTint = c.primary,
            inverseSurface = c.inverseSurface,
            inverseOnSurface = c.inverseOnSurface,
            error = c.error,
            onError = c.onError,
            errorContainer = c.errorContainer,
            onErrorContainer = c.onErrorContainer,
            outline = c.outline,
            outlineVariant = c.outlineVariant,
            scrim = c.scrim,
            surfaceBright = c.surfaceContainerHighest,
            surfaceDim = if (dark) c.surfaceContainerLowest else c.surfaceContainerHigh,
            surfaceContainerLowest = c.surfaceContainerLowest,
            surfaceContainerLow = c.surfaceContainerLow,
            surfaceContainer = c.surfaceContainer,
            surfaceContainerHigh = c.surfaceContainerHigh,
            surfaceContainerHighest = c.surfaceContainerHighest,
        )
    }

    /** 4dp spacing grid. */
    object Spacing {
        val xxs: Dp = 2.dp
        val xs: Dp = 4.dp
        val sm: Dp = 8.dp
        val md: Dp = 12.dp
        val lg: Dp = 16.dp
        val xl: Dp = 20.dp
        val xxl: Dp = 24.dp
        val xxxl: Dp = 32.dp
        val huge: Dp = 40.dp
        val screenHorizontal: Dp = 20.dp
    }

    object Radii {
        val extraSmall: Dp = 8.dp
        val small: Dp = 14.dp
        val medium: Dp = 20.dp
        val large: Dp = 28.dp
        val extraLarge: Dp = 34.dp
        val sheet: Dp = 30.dp
        val pill: Dp = 999.dp
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(Radii.extraSmall),
        small = RoundedCornerShape(Radii.small),
        medium = RoundedCornerShape(Radii.medium),
        large = RoundedCornerShape(Radii.large),
        extraLarge = RoundedCornerShape(Radii.extraLarge),
    )

    object Elevation {
        val flat: Dp = 0.dp
        val raised: Dp = 2.dp
        val glass: Dp = 10.dp
        val glassDark: Dp = 14.dp
        val sheet: Dp = 18.dp
    }

    /**
     * Glass treatment: translucency + hairline border + soft shadow.
     * Deliberately no backdrop blur — it is expensive and uneven across
     * devices; the ambient backdrop gradient does the visual work.
     */
    object Glass {
        const val surfaceAlphaLight: Float = 0.82f
        const val surfaceAlphaDark: Float = 0.78f
        const val sheetAlphaLight: Float = 0.97f
        const val sheetAlphaDark: Float = 0.96f
        const val borderAlphaLight: Float = 0.42f
        const val borderAlphaDark: Float = 0.36f
        const val hairlineAlphaLight: Float = 0.55f
        const val hairlineAlphaDark: Float = 0.28f
        const val sheenAlphaLight: Float = 0.50f
        const val sheenAlphaDark: Float = 0.10f
        val borderWidth: Dp = 1.dp

        fun surfaceAlpha(dark: Boolean): Float = if (dark) surfaceAlphaDark else surfaceAlphaLight
        fun sheetAlpha(dark: Boolean): Float = if (dark) sheetAlphaDark else sheetAlphaLight
        fun borderAlpha(dark: Boolean): Float = if (dark) borderAlphaDark else borderAlphaLight
        fun sheenAlpha(dark: Boolean): Float = if (dark) sheenAlphaDark else sheenAlphaLight
    }

    /** Ambient backdrop illumination strengths (kept subtle in both themes). */
    object Ambient {
        const val cyanAlphaLight: Float = 0.16f
        const val cyanAlphaDark: Float = 0.20f
        const val violetAlphaLight: Float = 0.14f
        const val violetAlphaDark: Float = 0.22f
        const val blueAlphaLight: Float = 0.10f
        const val blueAlphaDark: Float = 0.14f
    }

    object Motion {
        const val instantMs: Int = 90
        const val fastMs: Int = 180
        const val standardMs: Int = 280
        const val emphasizedMs: Int = 420
        const val themeMs: Int = 420
        const val orbStateMs: Int = 520
        const val breathMs: Int = 3800
        const val blinkCloseMs: Int = 90
        const val blinkHoldMs: Long = 110L
        const val blinkOpenMs: Int = 170

        val standardEasing: Easing = FastOutSlowInEasing
        /** Gentle overshoot-free settle for expressive changes. */
        val emphasizedEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        val exitEasing: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

        /** UI chrome: calm, no bounce. */
        fun <T> calmSpring(): SpringSpec<T> = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        )

        /** Orb expression / scale: a hint of life, never wobbly. */
        fun <T> orbSpring(): SpringSpec<T> = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessLow,
        )

        /** Audio-level smoothing: tracks the voice without jitter. */
        fun <T> levelSpring(): SpringSpec<T> = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

    val typography: Typography = Typography(
        displayLarge = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 52.sp, lineHeight = 60.sp, letterSpacing = (-0.5).sp,
        ),
        displayMedium = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 42.sp, lineHeight = 50.sp, letterSpacing = (-0.4).sp,
        ),
        displaySmall = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 34.sp, lineHeight = 42.sp, letterSpacing = (-0.3).sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-0.25).sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp, lineHeight = 30.sp,
        ),
        titleLarge = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp, lineHeight = 27.sp,
        ),
        titleMedium = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp, lineHeight = 23.sp, letterSpacing = 0.1.sp,
        ),
        titleSmall = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
            fontSize = 16.sp, lineHeight = 25.sp, letterSpacing = 0.15.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
            fontSize = 14.5.sp, lineHeight = 22.sp, letterSpacing = 0.15.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
            fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.2.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
            fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.4.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium,
            fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp,
        ),
    )

    /** WCAG relative luminance, pure math so unit tests need no Android. */
    fun relativeLuminance(color: Color): Double {
        fun channel(c: Float): Double {
            val v = c.toDouble()
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    fun contrastRatio(foreground: Color, background: Color): Double {
        val a = relativeLuminance(foreground)
        val b = relativeLuminance(background)
        val hi = maxOf(a, b)
        val lo = minOf(a, b)
        return (hi + 0.05) / (lo + 0.05)
    }
}

/** The token set currently applied by [ShylyTheme], plus which side it is. */
internal data class ShylyThemeTokens(
    val colors: ShylyColorTokens,
    val dark: Boolean,
)
