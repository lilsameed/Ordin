package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AppColors
import com.example.ui.theme.DarkAppColors
import com.example.ui.theme.LightAppColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeContrastTest {

    private fun linearizeChannel(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = linearizeChannel(color.red)
        val g = linearizeChannel(color.green)
        val b = linearizeChannel(color.blue)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, minRatio: Double) {
        val ratio = contrastRatio(fg, bg)
        assertTrue(
            "$label contrast ratio %.2f:1 is below required %.1f:1".format(ratio, minRatio),
            ratio >= minRatio
        )
    }

    private fun verifyPaletteContrast(themeName: String, colors: AppColors) {
        // Primary text on all major surfaces
        assertContrast("$themeName text on bg", colors.text, colors.bg, 4.5)
        assertContrast("$themeName text on surface", colors.text, colors.surface, 4.5)
        assertContrast("$themeName text on surface2", colors.text, colors.surface2, 4.5)
        assertContrast("$themeName text on accentSoft", colors.text, colors.accentSoft, 4.5)
        assertContrast("$themeName text on segmentActive", colors.text, colors.segmentActive, 4.5)
        assertContrast("$themeName text on googleButtonBg", colors.text, colors.googleButtonBg, 4.5)

        // Secondary text on main surfaces
        assertContrast("$themeName muted on bg", colors.muted, colors.bg, 4.5)
        assertContrast("$themeName muted on surface", colors.muted, colors.surface, 4.5)
        assertContrast("$themeName muted on surface2", colors.muted, colors.surface2, 4.5)

        // Primary button and accent pills
        assertContrast("$themeName onPrimary on primary", colors.onPrimary, colors.primary, 4.5)
        assertContrast("$themeName onAccent on accent", colors.onAccent, colors.accent, 4.5)
        assertContrast("$themeName onPrimary on danger", colors.onPrimary, colors.danger, 4.5)

        // Accent text and links on surfaces
        assertContrast("$themeName accentText on bg", colors.accentText, colors.bg, 4.5)
        assertContrast("$themeName accentText on surface", colors.accentText, colors.surface, 4.5)
        assertContrast("$themeName accentText on surface2", colors.accentText, colors.surface2, 4.5)
        assertContrast("$themeName linkText on bg", colors.linkText, colors.bg, 4.5)
        assertContrast("$themeName linkText on surface", colors.linkText, colors.surface, 4.5)

        // Inverse surface (hero card and snackbars)
        assertContrast("$themeName onInverseSurface on inverseSurface", colors.onInverseSurface, colors.inverseSurface, 4.5)
        assertContrast("$themeName inverseAccent on inverseSurface", colors.inverseAccent, colors.inverseSurface, 4.5)

        // Functional banners (error and warning)
        assertContrast("$themeName danger on dangerSoft", colors.danger, colors.dangerSoft, 4.5)
        assertContrast("$themeName warning on warningSoft", colors.warning, colors.warningSoft, 4.5)

        // Non-text icons and active indicators (WCAG AA non-text >= 3.0:1)
        assertContrast("$themeName iconTileIcon on surface2", colors.iconTileIcon, colors.surface2, 3.0)
        assertContrast("$themeName iconTileIcon on surface", colors.iconTileIcon, colors.surface, 3.0)
        assertContrast("$themeName indicator on surface", colors.indicator, colors.surface, 3.0)
        assertContrast("$themeName indicator on accentSoft", colors.indicator, colors.accentSoft, 3.0)

        // Week grid 5 tonal sand blocks
        colors.coursePalette.forEachIndexed { index, tint ->
            assertContrast("$themeName coursePalette[$index] title on bg", tint.title, tint.bg, 4.5)
            assertContrast("$themeName coursePalette[$index] subtitle on bg", tint.subtitle, tint.bg, 4.5)
        }
    }

    @Test
    fun lightThemePassesWcagAaContrast() {
        verifyPaletteContrast("Light", LightAppColors)
    }

    @Test
    fun darkThemePassesWcagAaContrast() {
        verifyPaletteContrast("Dark", DarkAppColors)
    }

    @Test
    fun noRetiredNeutralGrayHexValuesRemainInThemes() {
        val retiredNeutralColors = setOf(
            Color(0xFFF4F4F4),
            Color(0xFFE3E3E3),
            Color(0xFF6B6B6B),
            Color(0xFF1A1A1A),
            Color(0xFF262626),
            Color(0xFF0F0F0F),
            Color(0xFFD4D4D4),
            Color(0xFF3A3A3A),
            Color(0xFFA3A3A3),
            Color(0xFF5C5C5C),
            Color(0xFFA1A1A1)
        )

        fun collectColors(c: AppColors): List<Color> = listOf(
            c.bg, c.surface, c.surface2, c.line, c.outlineBorder, c.switchOffTrack,
            c.text, c.muted, c.disabled, c.sand500, c.primary, c.onPrimary,
            c.inverseSurface, c.onInverseSurface, c.inverseAccent, c.segmentActive,
            c.googleButtonBg, c.linkText, c.indicator, c.iconTileIcon, c.primarySoft,
            c.accent, c.onAccent, c.accentText, c.accentSoft, c.success, c.successSoft,
            c.infoLab, c.infoLabSoft, c.danger, c.dangerSoft, c.warning, c.warningSoft
        ) + c.coursePalette.flatMap { listOf(it.bg, it.bar, it.title, it.subtitle) }

        val allThemeColors = collectColors(LightAppColors) + collectColors(DarkAppColors)
        allThemeColors.forEach { color ->
            assertFalse("Retired cold gray color detected: $color", color in retiredNeutralColors)
        }
    }
}
