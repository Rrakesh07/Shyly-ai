package ai.shyly.assistant.ui.theme

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.updateTransition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.shouldUseDarkTheme

internal object ShylyPalette {
    val LightBackground = Color(0xFFF4F6FC)
    val LightSurface = Color(0xFFFCFCFF)
    val LightSurfaceVariant = Color(0xFFE9ECF7)
    val LightOnSurface = Color(0xFF1B2238)
    val LightOnSurfaceVariant = Color(0xFF505A73)
    val LightPrimary = Color(0xFF4660F2)
    val LightPrimaryContainer = Color(0xFFE1E6FF)
    val LightSecondary = Color(0xFF7A52CC)
    val LightTertiary = Color(0xFF006E84)
    val LightOutline = Color(0xFF858EA8)
    val LightOutlineVariant = Color(0xFFD2D7E7)

    val DarkBackground = Color(0xFF090E1B)
    val DarkSurface = Color(0xFF10182A)
    val DarkSurfaceVariant = Color(0xFF1A263D)
    val DarkOnSurface = Color(0xFFE9EEFF)
    val DarkOnSurfaceVariant = Color(0xFFBAC4DD)
    val DarkPrimary = Color(0xFF9EACFF)
    val DarkPrimaryContainer = Color(0xFF26336C)
    val DarkSecondary = Color(0xFFD0B8FF)
    val DarkTertiary = Color(0xFF70D7E8)
    val DarkOutline = Color(0xFF8793AF)
    val DarkOutlineVariant = Color(0xFF34415B)

    val VioletGlow = Color(0xFF9270F2)
    val CyanGlow = Color(0xFF3FCBE4)
}

private val LightScheme = lightColorScheme(
    primary = ShylyPalette.LightPrimary,
    onPrimary = Color.White,
    primaryContainer = ShylyPalette.LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF17245B),
    secondary = ShylyPalette.LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECE2FF),
    onSecondaryContainer = Color(0xFF28124F),
    tertiary = ShylyPalette.LightTertiary,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD0F4F8),
    onTertiaryContainer = Color(0xFF00363F),
    background = ShylyPalette.LightBackground,
    onBackground = Color(0xFF171C2B),
    surface = ShylyPalette.LightSurface,
    onSurface = ShylyPalette.LightOnSurface,
    surfaceVariant = ShylyPalette.LightSurfaceVariant,
    onSurfaceVariant = ShylyPalette.LightOnSurfaceVariant,
    outline = ShylyPalette.LightOutline,
    outlineVariant = ShylyPalette.LightOutlineVariant,
)

private val DarkScheme = darkColorScheme(
    primary = ShylyPalette.DarkPrimary,
    onPrimary = Color(0xFF15204F),
    primaryContainer = ShylyPalette.DarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFE2E7FF),
    secondary = ShylyPalette.DarkSecondary,
    onSecondary = Color(0xFF28134B),
    secondaryContainer = Color(0xFF3A285E),
    onSecondaryContainer = Color(0xFFEADCFF),
    tertiary = ShylyPalette.DarkTertiary,
    onTertiary = Color(0xFF00363E),
    tertiaryContainer = Color(0xFF164C56),
    onTertiaryContainer = Color(0xFFB7F0F5),
    background = ShylyPalette.DarkBackground,
    onBackground = Color(0xFFE9EEFF),
    surface = ShylyPalette.DarkSurface,
    onSurface = ShylyPalette.DarkOnSurface,
    surfaceVariant = ShylyPalette.DarkSurfaceVariant,
    onSurfaceVariant = ShylyPalette.DarkOnSurfaceVariant,
    outline = ShylyPalette.DarkOutline,
    outlineVariant = ShylyPalette.DarkOutlineVariant,
)

private val ShylyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

private val ShylyTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun ShylyTheme(mode: ShylyThemeMode, content: @Composable () -> Unit) {
    val useDark = shouldUseDarkTheme(mode, androidx.compose.foundation.isSystemInDarkTheme())
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useDark
            controller.isAppearanceLightNavigationBars = !useDark
        }
    }
    val transition = updateTransition(targetState = useDark, label = "SHYLY theme")
    val target = if (useDark) DarkScheme else LightScheme
    val background by transition.animateColor(label = "theme background") { if (it) DarkScheme.background else LightScheme.background }
    val surface by transition.animateColor(label = "theme surface") { if (it) DarkScheme.surface else LightScheme.surface }
    val surfaceVariant by transition.animateColor(label = "theme surface variant") { if (it) DarkScheme.surfaceVariant else LightScheme.surfaceVariant }
    val onSurface by transition.animateColor(label = "theme text") { if (it) DarkScheme.onSurface else LightScheme.onSurface }
    val onBackground by transition.animateColor(label = "theme background text") { if (it) DarkScheme.onBackground else LightScheme.onBackground }
    val onSurfaceVariant by transition.animateColor(label = "theme secondary text") { if (it) DarkScheme.onSurfaceVariant else LightScheme.onSurfaceVariant }
    val primary by transition.animateColor(label = "theme blue") { if (it) DarkScheme.primary else LightScheme.primary }
    val secondary by transition.animateColor(label = "theme violet") { if (it) DarkScheme.secondary else LightScheme.secondary }
    val tertiary by transition.animateColor(label = "theme cyan") { if (it) DarkScheme.tertiary else LightScheme.tertiary }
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
