package ai.shyly.assistant.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.shouldUseDarkTheme

/**
 * Backwards-compatible palette names, now backed by [ShylyTokens].
 * Prefer the tokens / MaterialTheme colour scheme in new code.
 */
internal object ShylyPalette {
    val LightBackground = ShylyTokens.LightBackground
    val LightSurface = Color(0xFFFCFDFF)
    val LightSurfaceVariant = Color(0xFFE7EBF6)
    val LightOnSurface = Color(0xFF141B30)
    val LightOnSurfaceVariant = Color(0xFF4C5872)
    val LightPrimary = Color(0xFF2456E6) // text-safe blue on light
    val LightPrimaryContainer = Color(0xFFDCE7FF)
    val LightSecondary = Color(0xFF6D3FE0) // text-safe violet on light
    val LightTertiary = Color(0xFF00708C) // text-safe cyan on light
    val LightOutline = Color(0xFF7E8AA6)
    val LightOutlineVariant = Color(0xFFCDD5E8)

    val DarkBackground = ShylyTokens.DarkBackground
    val DarkSurface = Color(0xFF0D1326)
    val DarkSurfaceVariant = Color(0xFF16203C)
    val DarkOnSurface = Color(0xFFEDF2FF)
    val DarkOnSurfaceVariant = Color(0xFFAEBAD6)
    val DarkPrimary = Color(0xFF8FB4FF)
    val DarkPrimaryContainer = Color(0xFF1D3268)
    val DarkSecondary = Color(0xFFC4A6FF)
    val DarkTertiary = ShylyTokens.AccentCyan
    val DarkOutline = Color(0xFF7C8AAD)
    val DarkOutlineVariant = Color(0xFF2A3757)

    val VioletGlow = ShylyTokens.AccentViolet
    val CyanGlow = ShylyTokens.AccentCyan
    val BlueGlow = ShylyTokens.AccentBlue
}

private val LightScheme = lightColorScheme(
    primary = ShylyPalette.LightPrimary,
    onPrimary = Color.White,
    primaryContainer = ShylyPalette.LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF0B2566),
    secondary = ShylyPalette.LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9E0FF),
    onSecondaryContainer = Color(0xFF2A0E5E),
    tertiary = ShylyPalette.LightTertiary,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDEFF7),
    onTertiaryContainer = Color(0xFF00323E),
    // Errors read warm amber-brown on light, never alarm red.
    error = Color(0xFF9A5200),
    onError = Color.White,
    errorContainer = Color(0xFFFFE3C2),
    onErrorContainer = Color(0xFF4A2700),
    background = ShylyPalette.LightBackground,
    onBackground = Color(0xFF111830),
    surface = ShylyPalette.LightSurface,
    onSurface = ShylyPalette.LightOnSurface,
    surfaceVariant = ShylyPalette.LightSurfaceVariant,
    onSurfaceVariant = ShylyPalette.LightOnSurfaceVariant,
    surfaceTint = ShylyTokens.AccentBlue,
    inverseSurface = Color(0xFF1B2440),
    inverseOnSurface = Color(0xFFEDF2FF),
    inversePrimary = Color(0xFF8FB4FF),
    outline = ShylyPalette.LightOutline,
    outlineVariant = ShylyPalette.LightOutlineVariant,
    scrim = LightGlass.scrim,
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFDDE3F0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F9FE),
    surfaceContainer = Color(0xFFEFF2FA),
    surfaceContainerHigh = Color(0xFFE7ECF7),
    surfaceContainerHighest = Color(0xFFDFE6F3),
)

private val DarkScheme = darkColorScheme(
    primary = ShylyPalette.DarkPrimary,
    onPrimary = Color(0xFF0A1E52),
    primaryContainer = ShylyPalette.DarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFDCE7FF),
    secondary = ShylyPalette.DarkSecondary,
    onSecondary = Color(0xFF2A0E5E),
    secondaryContainer = Color(0xFF3B2472),
    onSecondaryContainer = Color(0xFFE9E0FF),
    tertiary = ShylyPalette.DarkTertiary,
    onTertiary = Color(0xFF00323E),
    tertiaryContainer = Color(0xFF0B4250),
    onTertiaryContainer = Color(0xFFCDEFF7),
    // Errors read dim amber on dark, never alarm red.
    error = ShylyTokens.AccentAmber,
    onError = Color(0xFF4A2700),
    errorContainer = Color(0xFF4A2E0E),
    onErrorContainer = Color(0xFFFFE3C2),
    background = ShylyPalette.DarkBackground,
    onBackground = Color(0xFFEDF2FF),
    surface = ShylyPalette.DarkSurface,
    onSurface = ShylyPalette.DarkOnSurface,
    surfaceVariant = ShylyPalette.DarkSurfaceVariant,
    onSurfaceVariant = ShylyPalette.DarkOnSurfaceVariant,
    surfaceTint = ShylyTokens.AccentBlue,
    inverseSurface = Color(0xFFEDF2FF),
    inverseOnSurface = Color(0xFF141B30),
    inversePrimary = Color(0xFF2456E6),
    outline = ShylyPalette.DarkOutline,
    outlineVariant = ShylyPalette.DarkOutlineVariant,
    scrim = DarkGlass.scrim,
    surfaceBright = Color(0xFF1C2947),
    surfaceDim = Color(0xFF070A14),
    surfaceContainerLowest = Color(0xFF05070F),
    surfaceContainerLow = Color(0xFF0A0F20),
    surfaceContainer = Color(0xFF0D1326),
    surfaceContainerHigh = Color(0xFF131C36),
    surfaceContainerHighest = Color(0xFF1A2645),
)

private val ShylyShapes = Shapes(
    extraSmall = RoundedCornerShape(ShylyTokens.Radius.xs),
    small = RoundedCornerShape(ShylyTokens.Radius.sm),
    medium = RoundedCornerShape(ShylyTokens.Radius.md),
    large = RoundedCornerShape(ShylyTokens.Radius.lg),
    extraLarge = RoundedCornerShape(ShylyTokens.Radius.xl),
)

private fun style(
    size: Double,
    lineHeight: Double,
    weight: FontWeight,
    letterSpacing: Double = 0.0,
) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = letterSpacing.sp,
)

/** Calm, premium type: semibold display/title, airy body, tracked labels. */
private val ShylyTypography = Typography(
    displayLarge = style(44.0, 50.0, FontWeight.SemiBold, -0.5),
    displayMedium = style(36.0, 42.0, FontWeight.SemiBold, -0.4),
    displaySmall = style(30.0, 36.0, FontWeight.SemiBold, -0.3),
    headlineLarge = style(28.0, 34.0, FontWeight.SemiBold, -0.2),
    headlineMedium = style(24.0, 30.0, FontWeight.SemiBold, -0.15),
    headlineSmall = style(21.0, 27.0, FontWeight.SemiBold),
    titleLarge = style(19.0, 25.0, FontWeight.SemiBold),
    titleMedium = style(16.5, 22.0, FontWeight.SemiBold),
    titleSmall = style(14.5, 20.0, FontWeight.SemiBold, 0.1),
    bodyLarge = style(16.5, 25.0, FontWeight.Normal),
    bodyMedium = style(15.0, 22.5, FontWeight.Normal),
    bodySmall = style(13.0, 19.0, FontWeight.Normal),
    labelLarge = style(14.0, 19.0, FontWeight.SemiBold, 0.25),
    labelMedium = style(12.5, 17.0, FontWeight.SemiBold, 0.4),
    labelSmall = style(11.0, 15.0, FontWeight.SemiBold, 0.7),
)

/**
 * SHYLY theme: dark-first premium, animated colour transition on mode
 * change, glass tokens provided to every glass surface below.
 */
@Composable
fun ShylyTheme(mode: ShylyThemeMode, content: @Composable () -> Unit) {
    val useDark = shouldUseDarkTheme(mode, isSystemInDarkTheme())
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            // Bars stay transparent so the backdrop gradient runs edge to
            // edge; only icon contrast flips with the mode.
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useDark
            controller.isAppearanceLightNavigationBars = !useDark
        }
    }

    // Animate the surfaces people actually see change; the rest of the
    // scheme swaps with the target so nothing flashes mid-transition.
    val transition = updateTransition(targetState = useDark, label = "SHYLY theme")
    val spec = tween<Color>(ShylyTokens.Motion.theme)
    val background by transition.animateColor({ spec }, label = "bg") { if (it) DarkScheme.background else LightScheme.background }
    val surface by transition.animateColor({ spec }, label = "surface") { if (it) DarkScheme.surface else LightScheme.surface }
    val surfaceVariant by transition.animateColor({ spec }, label = "surfaceVariant") { if (it) DarkScheme.surfaceVariant else LightScheme.surfaceVariant }
    val onSurface by transition.animateColor({ spec }, label = "onSurface") { if (it) DarkScheme.onSurface else LightScheme.onSurface }
    val onBackground by transition.animateColor({ spec }, label = "onBackground") { if (it) DarkScheme.onBackground else LightScheme.onBackground }
    val onSurfaceVariant by transition.animateColor({ spec }, label = "onSurfaceVariant") { if (it) DarkScheme.onSurfaceVariant else LightScheme.onSurfaceVariant }
    val primary by transition.animateColor({ spec }, label = "primary") { if (it) DarkScheme.primary else LightScheme.primary }
    val secondary by transition.animateColor({ spec }, label = "secondary") { if (it) DarkScheme.secondary else LightScheme.secondary }
    val tertiary by transition.animateColor({ spec }, label = "tertiary") { if (it) DarkScheme.tertiary else LightScheme.tertiary }

    val target: ColorScheme = if (useDark) DarkScheme else LightScheme
    CompositionLocalProvider(LocalShylyGlass provides if (useDark) DarkGlass else LightGlass) {
        MaterialTheme(
            colorScheme = target.copy(
                background = background,
                onBackground = onBackground,
                surface = surface,
                surfaceVariant = surfaceVariant,
                onSurface = onSurface,
                onSurfaceVariant = onSurfaceVariant,
                primary = primary,
                secondary = secondary,
                tertiary = tertiary,
            ),
            typography = ShylyTypography,
            shapes = ShylyShapes,
            content = content,
        )
    }
}
