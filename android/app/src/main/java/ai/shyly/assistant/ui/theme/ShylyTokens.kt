package ai.shyly.assistant.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * SHYLY design tokens (Stage 3): the single source for colour, spacing,
 * corners, glass, blur and motion. Dark-first; light is a true counterpart,
 * not an inversion. Accents are shared by both modes — the orb, hairlines
 * and gradients always speak cyan → blue → violet.
 */
internal object ShylyTokens {
    // Brand accents (identical in dark and light; text-safe variants live
    // in the colour schemes, these are for light, glow and gradients).
    val AccentCyan = Color(0xFF35E0FF)
    val AccentBlue = Color(0xFF3D7BFF)
    val AccentViolet = Color(0xFF8B5CFF)
    val AccentAmber = Color(0xFFFFB86B) // concerned / error warmth, never alarm red
    val AccentWarm = Color(0xFFFF9E7A)

    val DarkBackground = Color(0xFF070A14)
    val LightBackground = Color(0xFFF4F6FB)

    /** Spacing scale (dp). */
    object Space {
        val xs: Dp = 4.dp
        val sm: Dp = 8.dp
        val md: Dp = 12.dp
        val lg: Dp = 16.dp
        val xl: Dp = 20.dp
        val xxl: Dp = 28.dp
        val xxxl: Dp = 40.dp
    }

    /** Corner scale (dp). */
    object Radius {
        val xs: Dp = 8.dp
        val sm: Dp = 14.dp
        val md: Dp = 20.dp
        val lg: Dp = 28.dp
        val xl: Dp = 34.dp
        val sheet: Dp = 32.dp
        val pill: Dp = 999.dp
    }

    /** Motion durations (ms). State changes spring; these bound the rest. */
    object Motion {
        const val fast: Int = 160
        const val medium: Int = 280
        const val slow: Int = 480
        const val theme: Int = 420
        const val breath: Int = 4200 // one idle inhale+exhale
        const val swirl: Int = 14000 // one slow inner-cloud revolution
        const val sweep: Int = 1600 // processing ring sweep
    }

    /** Blur radii. Real blur is API 31+ only; below that, translucent fill. */
    object Blur {
        val backdropGlow: Dp = 72.dp
        val glassGlow: Dp = 36.dp
    }

    /** Hairline border width for glass. */
    val hairline: Dp = 1.dp
}

/**
 * Mode-dependent glass values. Glass is translucent fill + hairline
 * gradient border and NEVER carries a shadow/elevation: a shadow under a
 * see-through surface renders as a stray rectangle (the 1.3.0 input-bar
 * artifact). Depth comes from the backdrop glow showing through.
 */
internal data class ShylyGlassTokens(
    val isDark: Boolean,
    /** Top→bottom fill stops for panels. */
    val fillTop: Color,
    val fillBottom: Color,
    /** Stronger fill for sheets/dialogs over a scrim (readability first). */
    val sheetFill: Color,
    /** Hairline gradient stops: cyan → neutral → violet. */
    val edgeCyan: Color,
    val edgeNeutral: Color,
    val edgeViolet: Color,
    /** Inner top highlight line. */
    val topHighlight: Color,
    /** Soft accent bloom inside the top edge of a panel. */
    val innerBloom: Color,
    val scrim: Color,
)

internal val DarkGlass = ShylyGlassTokens(
    isDark = true,
    fillTop = Color.White.copy(alpha = 0.075f),
    fillBottom = Color(0xFF8B5CFF).copy(alpha = 0.045f),
    sheetFill = Color(0xFF0D1326).copy(alpha = 0.94f),
    edgeCyan = ShylyTokens.AccentCyan.copy(alpha = 0.38f),
    edgeNeutral = Color.White.copy(alpha = 0.14f),
    edgeViolet = ShylyTokens.AccentViolet.copy(alpha = 0.42f),
    topHighlight = Color.White.copy(alpha = 0.20f),
    innerBloom = ShylyTokens.AccentBlue.copy(alpha = 0.16f),
    scrim = Color.Black.copy(alpha = 0.52f),
)

internal val LightGlass = ShylyGlassTokens(
    isDark = false,
    fillTop = Color.White.copy(alpha = 0.62f),
    fillBottom = Color.White.copy(alpha = 0.38f),
    sheetFill = Color(0xFFFBFCFF).copy(alpha = 0.96f),
    edgeCyan = Color(0xFF0E7FA8).copy(alpha = 0.34f),
    edgeNeutral = Color(0xFF3D7BFF).copy(alpha = 0.16f),
    edgeViolet = ShylyTokens.AccentViolet.copy(alpha = 0.34f),
    topHighlight = Color.White.copy(alpha = 0.85f),
    innerBloom = ShylyTokens.AccentCyan.copy(alpha = 0.14f),
    scrim = Color(0xFF0A1024).copy(alpha = 0.36f),
)

/** Current glass tokens, provided by [ShylyTheme]. Defaults to dark. */
internal val LocalShylyGlass = compositionLocalOf { DarkGlass }
