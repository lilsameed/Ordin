package com.example.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val AppShapes = Shapes(
    small = RoundedCornerShape(AppRadius.input),
    medium = RoundedCornerShape(AppRadius.card),
    large = RoundedCornerShape(AppRadius.sheet)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TUTimetableTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    // Dynamic color (Material You) is intentionally off so brand colors stay identical everywhere
    val appColors = if (darkTheme) DarkAppColors else LightAppColors
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = appColors.primary,
            onPrimary = appColors.onPrimary,
            primaryContainer = appColors.surface2,
            onPrimaryContainer = appColors.text,
            secondary = appColors.accent,
            onSecondary = appColors.onAccent,
            secondaryContainer = appColors.accentSoft,
            onSecondaryContainer = appColors.text,
            tertiary = appColors.accent,
            onTertiary = appColors.onAccent,
            background = appColors.bg,
            onBackground = appColors.text,
            surface = appColors.surface,
            onSurface = appColors.text,
            surfaceVariant = appColors.surface2,
            onSurfaceVariant = appColors.muted,
            inverseSurface = appColors.inverseSurface,
            inverseOnSurface = appColors.onInverseSurface,
            inversePrimary = appColors.inverseAccent,
            outline = appColors.outlineBorder,
            outlineVariant = appColors.line,
            error = appColors.danger,
            onError = appColors.onPrimary,
            errorContainer = appColors.dangerSoft,
            onErrorContainer = appColors.danger
        )
    } else {
        lightColorScheme(
            primary = appColors.primary,
            onPrimary = appColors.onPrimary,
            primaryContainer = appColors.surface2,
            onPrimaryContainer = appColors.text,
            secondary = appColors.accent,
            onSecondary = appColors.onAccent,
            secondaryContainer = appColors.accentSoft,
            onSecondaryContainer = appColors.text,
            tertiary = appColors.accent,
            onTertiary = appColors.onAccent,
            background = appColors.bg,
            onBackground = appColors.text,
            surface = appColors.surface,
            onSurface = appColors.text,
            surfaceVariant = appColors.surface2,
            onSurfaceVariant = appColors.muted,
            inverseSurface = appColors.inverseSurface,
            inverseOnSurface = appColors.onInverseSurface,
            inversePrimary = appColors.inverseAccent,
            outline = appColors.outlineBorder,
            outlineVariant = appColors.line,
            error = appColors.danger,
            onError = appColors.onPrimary,
            errorContainer = appColors.dangerSoft,
            onErrorContainer = appColors.danger
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = appColors.bg.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = appColors.bg.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val customTextSelectionColors = TextSelectionColors(
        handleColor = appColors.primary,
        backgroundColor = appColors.accent.copy(alpha = 0.30f)
    )

    val rippleConfiguration = RippleConfiguration(
        color = if (darkTheme) Color.White else Color.Black,
        rippleAlpha = if (darkTheme) {
            RippleAlpha(
                draggedAlpha = 0.16f,
                focusedAlpha = 0.12f,
                hoveredAlpha = 0.08f,
                pressedAlpha = 0.12f
            )
        } else {
            RippleAlpha(
                draggedAlpha = 0.12f,
                focusedAlpha = 0.10f,
                hoveredAlpha = 0.06f,
                pressedAlpha = 0.08f
            )
        }
    )

    CompositionLocalProvider(
        LocalAppColors provides appColors,
        LocalReducedMotion provides reducedMotion,
        LocalTextSelectionColors provides customTextSelectionColors,
        LocalRippleConfiguration provides rippleConfiguration
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
            content = content
        )
    }
}
