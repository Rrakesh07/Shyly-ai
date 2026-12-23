package ai.shyly.assistant.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.shouldUseDarkTheme

/**
 * Backwards-compatible palette names. New code should read [ShylyTokens]
 * (or [LocalShylyTokens] inside composition) instead.
 */
internal object ShylyPalette {
    val LightBackground: Color get() = ShylyTokens.lightColors.background
    val LightSurface: Color get() = ShylyTokens.lightColors.surface
    val LightSurfaceVariant: Color get() = ShylyTokens.lightColors.surfaceVariant
    val LightOnSurface: Color get() = ShylyTokens.lightColors.onSurface
    val LightOnSurfaceVariant: Color get() = ShylyTokens.lightColors.onSurfaceVariant
    val LightPrimary: Color get() = ShylyTokens.lightColors.primary
    val LightPrimaryContainer: Color get() = ShylyTokens.lightColors.primaryContainer
    val LightSecondary: Color get() = ShylyTokens.lightColors.secondary
    val LightTertiary: Color get() = ShylyTokens.lightColors.tertiary
    val LightOutline: Color get() = ShylyTokens.lightColors.outline
    val LightOutlineVariant: Color get() = ShylyTokens.lightColors.outlineVariant

    val DarkBackground: Color get() = ShylyTokens.darkColors.background
    val DarkSurface: Color get() = ShylyTokens.darkColors.surface
    val DarkSurfaceVariant: Color get() = ShylyTokens.darkColors.surfaceVariant
    val DarkOnSurface: Color get() = ShylyTokens.darkColors.onSurface
    val DarkOnSurfaceVariant: Color get() = ShylyTokens.darkColors.onSurfaceVariant
    val DarkPrimary: Color get() = ShylyTokens.darkColors.primary
    val DarkPrimaryContainer: Color get() = ShylyTokens.darkColors.primaryContainer
    val DarkSecondary: Color get() = ShylyTokens.darkColors.secondary
    val DarkTertiary: Color get() = ShylyTokens.darkColors.tertiary
    val DarkOutline: Color get() = ShylyTokens.darkColors.outline
    val DarkOutlineVariant: Color get() = ShylyTokens.darkColors.outlineVariant

    val VioletGlow: Color get() = ShylyTokens.darkColors.glowViolet
    val CyanGlow: Color get() = ShylyTokens.darkColors.glowCyan
}

/** Token set for the active theme; defaults to light outside [ShylyTheme]. */
internal val LocalShylyTokens = compositionLocalOf {
    ShylyThemeTokens(ShylyTokens.lightColors, dark = false)
}

@Composable
private fun Transition<Boolean>.animatedTokenColor(
    label: String,
    light: Color,
    dark: Color,
): Color {
    val color by animateColor(
        transitionSpec = {
            tween(ShylyTokens.Motion.themeMs, easing = ShylyTokens.Motion.standardEasing)
        },
        label = label,
    ) { isDark -> if (isDark) dark else light }
    return color
}

@Composable
fun ShylyTheme(mode: ShylyThemeMode, content: @Composable () -> Unit) {
    val useDark = shouldUseDarkTheme(mode, isSystemInDarkTheme())
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useDark
            controller.isAppearanceLightNavigationBars = !useDark
        }
    }

    // Cross-fade the whole scheme so a light/dark switch feels like the
    // room lighting changing, not a hard cut. Only colours animate;
    // typography and shapes come straight from the tokens.
    val transition = updateTransition(targetState = useDark, label = "SHYLY theme")
    val light = ShylyTokens.lightColors
    val dark = ShylyTokens.darkColors
    val target = remember(useDark) { ShylyTokens.colorScheme(useDark) }
    val scheme = target.copy(
        primary = transition.animatedTokenColor("primary", light.primary, dark.primary),
        onPrimary = transition.animatedTokenColor("onPrimary", light.onPrimary, dark.onPrimary),
        primaryContainer = transition.animatedTokenColor(
            "primaryContainer", light.primaryContainer, dark.primaryContainer,
        ),
        onPrimaryContainer = transition.animatedTokenColor(
            "onPrimaryContainer", light.onPrimaryContainer, dark.onPrimaryContainer,
        ),
        secondary = transition.animatedTokenColor("secondary", light.secondary, dark.secondary),
        onSecondary = transition.animatedTokenColor("onSecondary", light.onSecondary, dark.onSecondary),
        secondaryContainer = transition.animatedTokenColor(
            "secondaryContainer", light.secondaryContainer, dark.secondaryContainer,
        ),
        onSecondaryContainer = transition.animatedTokenColor(
            "onSecondaryContainer", light.onSecondaryContainer, dark.onSecondaryContainer,
        ),
        tertiary = transition.animatedTokenColor("tertiary", light.tertiary, dark.tertiary),
        onTertiary = transition.animatedTokenColor("onTertiary", light.onTertiary, dark.onTertiary),
        tertiaryContainer = transition.animatedTokenColor(
            "tertiaryContainer", light.tertiaryContainer, dark.tertiaryContainer,
        ),
        onTertiaryContainer = transition.animatedTokenColor(
            "onTertiaryContainer", light.onTertiaryContainer, dark.onTertiaryContainer,
        ),
        error = transition.animatedTokenColor("error", light.error, dark.error),
        onError = transition.animatedTokenColor("onError", light.onError, dark.onError),
        errorContainer = transition.animatedTokenColor(
            "errorContainer", light.errorContainer, dark.errorContainer,
        ),
        onErrorContainer = transition.animatedTokenColor(
            "onErrorContainer", light.onErrorContainer, dark.onErrorContainer,
        ),
        background = transition.animatedTokenColor("background", light.background, dark.background),
        onBackground = transition.animatedTokenColor(
            "onBackground", light.onBackground, dark.onBackground,
        ),
        surface = transition.animatedTokenColor("surface", light.surface, dark.surface),
        onSurface = transition.animatedTokenColor("onSurface", light.onSurface, dark.onSurface),
        surfaceVariant = transition.animatedTokenColor(
            "surfaceVariant", light.surfaceVariant, dark.surfaceVariant,
        ),
        onSurfaceVariant = transition.animatedTokenColor(
            "onSurfaceVariant", light.onSurfaceVariant, dark.onSurfaceVariant,
        ),
        surfaceContainerLowest = transition.animatedTokenColor(
            "surfaceContainerLowest", light.surfaceContainerLowest, dark.surfaceContainerLowest,
        ),
        surfaceContainerLow = transition.animatedTokenColor(
            "surfaceContainerLow", light.surfaceContainerLow, dark.surfaceContainerLow,
        ),
        surfaceContainer = transition.animatedTokenColor(
            "surfaceContainer", light.surfaceContainer, dark.surfaceContainer,
        ),
        surfaceContainerHigh = transition.animatedTokenColor(
            "surfaceContainerHigh", light.surfaceContainerHigh, dark.surfaceContainerHigh,
        ),
        surfaceContainerHighest = transition.animatedTokenColor(
            "surfaceContainerHighest", light.surfaceContainerHighest, dark.surfaceContainerHighest,
        ),
        outline = transition.animatedTokenColor("outline", light.outline, dark.outline),
        outlineVariant = transition.animatedTokenColor(
            "outlineVariant", light.outlineVariant, dark.outlineVariant,
        ),
        inverseSurface = transition.animatedTokenColor(
            "inverseSurface", light.inverseSurface, dark.inverseSurface,
        ),
        inverseOnSurface = transition.animatedTokenColor(
            "inverseOnSurface", light.inverseOnSurface, dark.inverseOnSurface,
        ),
        inversePrimary = transition.animatedTokenColor(
            "inversePrimary", light.inversePrimary, dark.inversePrimary,
        ),
    )

    CompositionLocalProvider(
        LocalShylyTokens provides ShylyThemeTokens(ShylyTokens.colors(useDark), dark = useDark),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ShylyTokens.typography,
            shapes = ShylyTokens.shapes,
            content = content,
        )
    }
}
