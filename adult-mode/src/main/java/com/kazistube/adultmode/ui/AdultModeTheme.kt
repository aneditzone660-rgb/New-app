package com.kazistube.adultmode.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AdultEmerald = Color(0xFF10B981)
val AdultEmeraldContainer = Color(0xFF0E3328)
val AdultRose = Color(0xFFF43F5E)
val AdultRoseContainer = Color(0xFF3E121F)
val AdultAmber = Color(0xFFF59E0B)
val AdultAmberContainer = Color(0xFF3A280A)
val AdultCyan = Color(0xFF22D3EE)
val AdultCyanContainer = Color(0xFF0E3440)
val AdultViolet = Color(0xFF8B5CF6)
val AdultVioletSoft = Color(0xFFC4B5FD)
val AdultVioletContainer = Color(0xFF291B4B)

private val AdultDarkColors = darkColorScheme(
    primary = AdultViolet,
    onPrimary = Color.White,
    primaryContainer = AdultVioletContainer,
    onPrimaryContainer = AdultVioletSoft,
    secondary = AdultCyan,
    onSecondary = Color(0xFF09090D),
    secondaryContainer = AdultCyanContainer,
    onSecondaryContainer = AdultCyan,
    tertiary = AdultEmerald,
    onTertiary = Color(0xFF09090D),
    tertiaryContainer = AdultEmeraldContainer,
    onTertiaryContainer = AdultEmerald,
    background = Color(0xFF09090D),
    onBackground = Color(0xFFF4F3FA),
    surface = Color(0xFF101017),
    onSurface = Color(0xFFF4F3FA),
    surfaceVariant = Color(0xFF171722),
    onSurfaceVariant = Color(0xFFB4B0C8),
    surfaceContainerLowest = Color(0xFF09090D),
    surfaceContainerLow = Color(0xFF101017),
    surfaceContainer = Color(0xFF171722),
    surfaceContainerHigh = Color(0xFF20202F),
    surfaceContainerHighest = Color(0xFF28283A),
    outline = Color(0xFF2C2C40),
    outlineVariant = Color(0xFF222232),
    error = AdultRose,
    onError = Color.White,
    errorContainer = AdultRoseContainer,
    onErrorContainer = AdultRose,
)

private val AdultLightColors = lightColorScheme(
    primary = Color(0xFF6D28D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF4C1D95),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF155E75),
    tertiary = Color(0xFF059669),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF065F46),
    background = Color(0xFFF7F6FB),
    onBackground = Color(0xFF151226),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151226),
    surfaceVariant = Color(0xFFF0EDF7),
    onSurfaceVariant = Color(0xFF4D4769),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F6FB),
    surfaceContainer = Color(0xFFF0EDF7),
    surfaceContainerHigh = Color(0xFFE7E2F4),
    surfaceContainerHighest = Color(0xFFDDD6F0),
    outline = Color(0xFFD6CFF0),
    outlineVariant = Color(0xFFE7E1F6),
    error = Color(0xFFE11D48),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF9F1239),
)

@Composable
internal fun AdultModeTheme(
    isDarkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (isDarkTheme) AdultDarkColors else AdultLightColors,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}
