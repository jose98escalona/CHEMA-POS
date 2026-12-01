package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainerLight,
    onPrimaryContainer = OnEmeraldContainerLight,
    secondary = AmberAccent,
    onSecondary = Color.White,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = OnAmberContainerLight,
    tertiary = EmeraldBright,
    onTertiary = Color.White,
    error = CoralError,
    onError = Color.White,
    errorContainer = CoralContainerLight,
    onErrorContainer = OnCoralContainerLight,
    background = SlateBackgroundLight,
    onBackground = OnSlateLight,
    surface = SlateSurfaceLight,
    onSurface = OnSlateLight,
    surfaceVariant = SlateSurfaceVariantLight,
    onSurfaceVariant = OnSlateMutedLight,
    outline = OutlineLight
)

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = OnEmeraldDark,
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = OnEmeraldContainerDark,
    secondary = AmberDark,
    onSecondary = Color(0xFF451A03),
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = OnAmberContainerDark,
    tertiary = EmeraldBright,
    onTertiary = OnEmeraldDark,
    error = CoralDark,
    onError = Color(0xFF450A0A),
    errorContainer = CoralContainerDark,
    onErrorContainer = OnCoralContainerDark,
    background = SlateBackgroundDark,
    onBackground = OnSlateDark,
    surface = SlateSurfaceDark,
    onSurface = OnSlateDark,
    surfaceVariant = SlateSurfaceVariantDark,
    onSurfaceVariant = OnSlateMutedDark,
    outline = OutlineDark
)

val ChemaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ChemaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ChemaTypography,
        shapes = ChemaShapes,
        content = content
    )
}
