package com.kazismodstube.admin.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBlack = Color(0xFF06040A)
val DeepPurpleSurface = Color(0xFF0D0816)
val DeepPurpleCard = Color(0xFF150E24)
val DeepPurpleHigh = Color(0xFF1E1433)
val VioletPrimary = Color(0xFF9333EA)
val VioletGlow = Color(0xFFA855F7)
val VioletSoft = Color(0xFFD8B4FE)
val EmeraldOk = Color(0xFF10B981)
val AmberWarn = Color(0xFFF59E0B)
val RoseDanger = Color(0xFFEF4444)

private val AdminDarkColors = darkColorScheme(
    primary = VioletGlow,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3B0764),
    onPrimaryContainer = VioletSoft,
    secondary = Color(0xFFC084FC),
    onSecondary = ObsidianBlack,
    secondaryContainer = DeepPurpleHigh,
    onSecondaryContainer = VioletSoft,
    background = ObsidianBlack,
    onBackground = Color(0xFFF5F3FF),
    surface = DeepPurpleSurface,
    onSurface = Color(0xFFF5F3FF),
    surfaceContainer = DeepPurpleCard,
    surfaceContainerHigh = DeepPurpleHigh,
    onSurfaceVariant = Color(0xFFB4A9C9),
    outlineVariant = Color(0xFF2E2246),
    error = RoseDanger,
    onError = Color.White,
    errorContainer = Color(0xFF3B1219),
    onErrorContainer = Color(0xFFFCA5A5),
)

private val AdminLightColors = lightColorScheme(
    primary = VioletPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF3E8FF),
    onPrimaryContainer = Color(0xFF3B0764),
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    background = Color(0xFFFAF8FF),
    onBackground = Color(0xFF1A1229),
    surface = Color.White,
    onSurface = Color(0xFF1A1229),
    surfaceContainer = Color(0xFFF4EFFC),
    surfaceContainerHigh = Color(0xFFECE3FA),
    onSurfaceVariant = Color(0xFF5D5073),
    outlineVariant = Color(0xFFDDD2F0),
    error = Color(0xFFDC2626),
    onError = Color.White,
)

@Composable
fun KazisAdminTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) AdminDarkColors else AdminLightColors,
        content = content,
    )
}
