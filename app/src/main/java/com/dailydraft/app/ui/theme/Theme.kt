package com.dailydraft.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColorScheme =
    lightColorScheme(
        primary = SagePrimaryLight,
        onPrimary = SageOnPrimaryLight,
        primaryContainer = SageContainerLight,
        onPrimaryContainer = SageOnContainerLight,
        secondary = OchreSecondaryLight,
        secondaryContainer = OchreContainerLight,
        onSecondaryContainer = OchreOnContainerLight,
        tertiary = SlateTertiaryLight,
        background = PaperLight,
        onBackground = InkLight,
        surface = PaperLight,
        onSurface = InkLight,
        surfaceVariant = SurfaceVariantLight,
        onSurfaceVariant = InkMutedLight,
        surfaceContainerLowest = PaperLight,
        surfaceContainerLow = SurfaceLight,
        surfaceContainer = SurfaceLight,
        surfaceContainerHigh = SurfaceVariantLight,
        surfaceContainerHighest = SurfaceVariantLight,
        error = ErrorLight,
        errorContainer = ErrorContainerLight,
        outline = OutlineLight,
        outlineVariant = OutlineLight.copy(alpha = 0.6f),
    )

private val DarkColorScheme =
    darkColorScheme(
        primary = SagePrimaryDark,
        onPrimary = SageOnPrimaryDark,
        primaryContainer = SageContainerDark,
        onPrimaryContainer = SageOnContainerDark,
        secondary = OchreSecondaryDark,
        secondaryContainer = OchreContainerDark,
        onSecondaryContainer = OchreOnContainerDark,
        tertiary = SlateTertiaryDark,
        background = PaperDark,
        onBackground = InkDark,
        surface = PaperDark,
        onSurface = InkDark,
        surfaceVariant = SurfaceVariantDark,
        onSurfaceVariant = InkMutedDark,
        surfaceContainerLowest = PaperDark,
        surfaceContainerLow = SurfaceDark,
        surfaceContainer = SurfaceDark,
        surfaceContainerHigh = SurfaceVariantDark,
        surfaceContainerHighest = SurfaceVariantDark,
        error = ErrorDark,
        errorContainer = ErrorContainerDark,
        outline = OutlineDark,
        outlineVariant = OutlineDark.copy(alpha = 0.6f),
    )

@Composable
fun DailyDraftTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = DailyDraftTypography,
        content = content,
    )
}
