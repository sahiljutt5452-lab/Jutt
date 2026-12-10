package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ArushiDarkColorScheme = darkColorScheme(
    primary = ArushiMagenta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3E1832),
    onPrimaryContainer = Color(0xFFFFD8E4),
    secondary = ArushiViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF281B4B),
    onSecondaryContainer = Color(0xFFE7DEFF),
    tertiary = ArushiMint,
    onTertiary = Color(0xFF04291E),
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = MidnightIndigo,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = TextSecondary,
    outline = SubtleBorder,
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFFDAD9),
)

private val ArushiLightColorScheme = lightColorScheme(
    primary = ArushiMagenta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE1EA),
    onPrimaryContainer = Color(0xFF4A0A21),
    secondary = ArushiViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECE4FF),
    onSecondaryContainer = Color(0xFF261254),
    tertiary = Color(0xFF008767),
    onTertiary = Color.White,
    background = MistBackground,
    onBackground = DeepInk,
    surface = FrostSurface,
    onSurface = DeepInk,
    surfaceVariant = SoftLavenderSurface,
    onSurfaceVariant = SlateInk,
    outline = Color(0xFFD5CEE8),
    error = Color(0xFFD92D4E),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E9),
    onErrorContainer = Color(0xFF4F0918),
)

@Composable
fun ArushiTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) ArushiDarkColorScheme else ArushiLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ArushiTypography,
        content = content,
    )
}
