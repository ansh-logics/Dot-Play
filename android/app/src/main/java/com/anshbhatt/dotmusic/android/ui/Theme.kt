package com.anshbhatt.dotmusic.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle

private fun schemeFor(p: DotPalette) = if (p.isLight) {
    lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent,
        secondary = p.text, onSecondary = p.bg,
        background = p.bg, onBackground = p.text,
        surface = p.surface, onSurface = p.text,
        surfaceVariant = p.surfaceHigh, onSurfaceVariant = p.text2,
        surfaceContainer = p.surface, surfaceContainerHigh = p.surfaceHigh,
        outline = p.border, outlineVariant = p.border,
    )
} else {
    darkColorScheme(
        primary = p.accent, onPrimary = if (p == Palettes.Legacy) p.text else p.onAccent,
        secondary = p.text, onSecondary = p.bg,
        background = p.bg, onBackground = p.text,
        surface = p.surface, onSurface = p.text,
        surfaceVariant = p.surfaceHigh, onSurfaceVariant = p.text2,
        surfaceContainer = p.surface, surfaceContainerHigh = p.surfaceHigh,
        outline = p.text.copy(alpha = 0.12f), outlineVariant = p.text.copy(alpha = 0.06f),
    )
}

/** Every Material text style in Geist, never heavier than SemiBold (desktop rule). */
private fun TextStyle.dot(): TextStyle = copy(
    fontFamily = Geist,
    fontWeight = if ((fontWeight?.weight ?: 400) > 600) androidx.compose.ui.text.font.FontWeight.SemiBold else fontWeight,
)

private val DotTypography: Typography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.dot(),
        displayMedium = t.displayMedium.dot(),
        displaySmall = t.displaySmall.dot(),
        headlineLarge = t.headlineLarge.dot(),
        headlineMedium = t.headlineMedium.dot(),
        headlineSmall = t.headlineSmall.dot(),
        titleLarge = t.titleLarge.dot(),
        titleMedium = t.titleMedium.dot(),
        titleSmall = t.titleSmall.dot(),
        bodyLarge = t.bodyLarge.dot(),
        bodyMedium = t.bodyMedium.dot(),
        bodySmall = t.bodySmall.dot(),
        labelLarge = t.labelLarge.dot(),
        labelMedium = t.labelMedium.dot(),
        labelSmall = t.labelSmall.dot(),
    )
}

@Composable
fun DotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = schemeFor(ThemeState.palette),
        typography = DotTypography,
        content = content
    )
}
