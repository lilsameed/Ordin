package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Official Google "G" brand mark colors used exclusively in GoogleLogoIcon
val GoogleBrandBlue = Color(0xFF4285F4)
val GoogleBrandRed = Color(0xFFEA4335)
val GoogleBrandYellow = Color(0xFFFBBC05)
val GoogleBrandGreen = Color(0xFF34A853)

// Sand brand color scale (base: sand-400 = #BEB7A4)
val Sand50 = Color(0xFFF2F1ED)
val Sand100 = Color(0xFFE9E7E0)
val Sand200 = Color(0xFFDBD7CD)
val Sand300 = Color(0xFFCCC7B8)
val Sand400 = Color(0xFFBEB7A4)
val Sand500 = Color(0xFFA09A8A)
val Sand600 = Color(0xFF817C70)
val Sand700 = Color(0xFF635F55)
val Sand800 = Color(0xFF413E38)
val Sand900 = Color(0xFF262521)
val Sand950 = Color(0xFF131210)

/**
 * Tonal sand block styling for lectures in the Week calendar grid.
 */
data class CourseTint(
    val bg: Color,
    val bar: Color,
    val title: Color,
    val subtitle: Color
)

/**
 * Centralized Warm Neutral + Black + Sand Design Tokens for Ordin.
 * All light and dark palette values live exclusively in this file.
 */
data class AppColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val line: Color,
    val outlineBorder: Color,
    val switchOffTrack: Color,
    val text: Color,
    val muted: Color,
    val disabled: Color,
    val sand500: Color,
    val primary: Color,
    val onPrimary: Color,
    val inverseSurface: Color,
    val onInverseSurface: Color,
    val inverseAccent: Color,
    val segmentActive: Color,
    val googleButtonBg: Color,
    val linkText: Color,
    val indicator: Color,
    val iconTileIcon: Color,
    val primarySoft: Color,
    val accent: Color,
    val onAccent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val infoLab: Color,
    val infoLabSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val coursePalette: List<CourseTint>
)

// Default Light Theme Tokens (Warm Neutral + Black + Sand)
val LightAppColors = AppColors(
    isDark = false,
    bg = Sand50,
    surface = Color(0xFFFFFFFF),
    surface2 = Sand100,
    line = Color(0xFFE2DFD6),
    outlineBorder = Sand300,
    switchOffTrack = Sand300,
    text = Color(0xFF0A0A0A),
    muted = Color(0xFF5F5B51),
    disabled = Sand500,
    sand500 = Sand500,
    primary = Color(0xFF0A0A0A),
    onPrimary = Color(0xFFFFFFFF),
    inverseSurface = Color(0xFF0A0A0A),
    onInverseSurface = Sand50,
    inverseAccent = Sand400,
    segmentActive = Color(0xFFFFFFFF),
    googleButtonBg = Color(0xFFFFFFFF),
    linkText = Color(0xFF0A0A0A),
    indicator = Color(0xFF0A0A0A),
    iconTileIcon = Sand700,
    primarySoft = Sand200,
    accent = Sand400,
    onAccent = Color(0xFF0A0A0A),
    accentText = Sand700,
    accentSoft = Sand200,
    success = Color(0xFF0A0A0A),
    successSoft = Sand100,
    infoLab = Sand700,
    infoLabSoft = Sand100,
    danger = Color(0xFFB42318),
    dangerSoft = Color(0xFFFDE7E5),
    warning = Color(0xFF9A5B00),
    warningSoft = Color(0xFFFFF1D6),
    coursePalette = listOf(
        CourseTint(
            bg = Sand100,
            bar = Color(0xFF0A0A0A),
            title = Color(0xFF0A0A0A),
            subtitle = Color(0xFF0A0A0A)
        ),
        CourseTint(
            bg = Sand200,
            bar = Color(0xFF0A0A0A),
            title = Color(0xFF0A0A0A),
            subtitle = Color(0xFF0A0A0A)
        ),
        CourseTint(
            bg = Sand300,
            bar = Color(0xFF0A0A0A),
            title = Color(0xFF0A0A0A),
            subtitle = Color(0xFF0A0A0A)
        ),
        CourseTint(
            bg = Sand400,
            bar = Color(0xFF0A0A0A),
            title = Color(0xFF0A0A0A),
            subtitle = Color(0xFF0A0A0A)
        ),
        CourseTint(
            bg = Sand500,
            bar = Color(0xFF0A0A0A),
            title = Color(0xFF0A0A0A),
            subtitle = Color(0xFF0A0A0A)
        )
    )
)

// Dark Theme Tokens (Appearance: Dark, or System when the phone is dark)
val DarkAppColors = AppColors(
    isDark = true,
    bg = Color(0xFF000000),
    surface = Sand950,
    surface2 = Sand900,
    line = Color(0xFF2B2A25),
    outlineBorder = Color(0xFF3A3832),
    switchOffTrack = Sand800,
    text = Color(0xFFEDEDED),
    muted = Color(0xFFB0AA9A),
    disabled = Sand700,
    sand500 = Sand500,
    primary = Color(0xFFEDEDED),
    onPrimary = Color(0xFF000000),
    inverseSurface = Sand400,
    onInverseSurface = Color(0xFF0A0A0A),
    inverseAccent = Color(0xFF0A0A0A),
    segmentActive = Sand800,
    googleButtonBg = Sand950,
    linkText = Sand400,
    indicator = Sand400,
    iconTileIcon = Sand400,
    primarySoft = Sand800,
    accent = Sand400,
    onAccent = Color(0xFF0A0A0A),
    accentText = Sand400,
    accentSoft = Sand800,
    success = Color(0xFFEDEDED),
    successSoft = Sand900,
    infoLab = Sand400,
    infoLabSoft = Sand900,
    danger = Color(0xFFFF8A80),
    dangerSoft = Color(0xFF2B1210),
    warning = Color(0xFFF0B85A),
    warningSoft = Color(0xFF2A2008),
    coursePalette = listOf(
        CourseTint(
            bg = Sand900,
            bar = Sand400,
            title = Color(0xFFEDEDED),
            subtitle = Color(0xFFEDEDED)
        ),
        CourseTint(
            bg = Color(0xFF2F2E29),
            bar = Sand400,
            title = Color(0xFFEDEDED),
            subtitle = Color(0xFFEDEDED)
        ),
        CourseTint(
            bg = Color(0xFF38362F),
            bar = Sand400,
            title = Color(0xFFEDEDED),
            subtitle = Color(0xFFEDEDED)
        ),
        CourseTint(
            bg = Sand800,
            bar = Sand400,
            title = Color(0xFFEDEDED),
            subtitle = Color(0xFFEDEDED)
        ),
        CourseTint(
            bg = Color(0xFF4C4941),
            bar = Sand400,
            title = Color(0xFFEDEDED),
            subtitle = Color(0xFFEDEDED)
        )
    )
)

object AppSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
}

object AppRadius {
    val input = 12.dp
    val card = 16.dp
    val sheet = 20.dp
    val chip = 100.dp
}

val LocalAppColors = staticCompositionLocalOf { DarkAppColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

object AppTheme {
    val colors: AppColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    val reducedMotion: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalReducedMotion.current
}

// Backward-compatible semantic getters mapped to the central tokens
val ColorBackgroundLight: Color @Composable get() = AppTheme.colors.bg
val ColorTextPrimary: Color @Composable get() = AppTheme.colors.text
val ColorTextSecondary: Color @Composable get() = AppTheme.colors.muted
val ColorPrimary: Color @Composable get() = AppTheme.colors.primary
val ColorPrimaryDark: Color @Composable get() = AppTheme.colors.primary
val ColorButtonText: Color @Composable get() = AppTheme.colors.onPrimary
val PaletteShade1: Color @Composable get() = AppTheme.colors.surface2
val PaletteShade2: Color @Composable get() = AppTheme.colors.primarySoft
val PaletteShade3: Color @Composable get() = AppTheme.colors.surface2
val PaletteShade4: Color @Composable get() = AppTheme.colors.line
val PaletteShade5: Color @Composable get() = AppTheme.colors.muted
val PaletteShade6: Color @Composable get() = AppTheme.colors.primary
val PaletteShade7: Color @Composable get() = AppTheme.colors.primary
val ColorSuccess: Color @Composable get() = AppTheme.colors.primary
