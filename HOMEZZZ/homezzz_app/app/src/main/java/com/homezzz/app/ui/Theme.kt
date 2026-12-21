package com.homezzz.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Restrained status colours: used only for tiny dots and warnings.
val StatusGreen = Color(0xFF4C9A74)
val StatusAmber = Color(0xFFC08A2E)

private val LightColors = lightColorScheme(
    primary = Color(0xFF16161A),
    onPrimary = Color(0xFFF7F7F5),
    primaryContainer = Color(0xFFE9E9E5),
    onPrimaryContainer = Color(0xFF16161A),
    secondary = Color(0xFF5E5E63),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9E9E5),
    onSecondaryContainer = Color(0xFF16161A),
    background = Color(0xFFF4F4F1),
    onBackground = Color(0xFF16161A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF16161A),
    surfaceVariant = Color(0xFFEDEDE9),
    onSurfaceVariant = Color(0xFF6B6B70),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFBF9),
    surfaceContainer = Color(0xFFFBFBF9),
    surfaceContainerHigh = Color(0xFFF7F7F4),
    surfaceContainerHighest = Color(0xFFF1F1EE),
    outline = Color(0xFFB4B4AF),
    outlineVariant = Color(0xFFE3E3DE),
    error = Color(0xFFB3261E),
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF2F2EE),
    onPrimary = Color(0xFF111113),
    primaryContainer = Color(0xFF26262B),
    onPrimaryContainer = Color(0xFFF2F2EE),
    secondary = Color(0xFFA6A6AC),
    onSecondary = Color(0xFF111113),
    secondaryContainer = Color(0xFF26262B),
    onSecondaryContainer = Color(0xFFF2F2EE),
    background = Color(0xFF0C0C0D),
    onBackground = Color(0xFFF2F2EE),
    surface = Color(0xFF18181B),
    onSurface = Color(0xFFF2F2EE),
    surfaceVariant = Color(0xFF242428),
    onSurfaceVariant = Color(0xFF9D9DA3),
    surfaceContainerLowest = Color(0xFF0C0C0D),
    surfaceContainerLow = Color(0xFF131315),
    surfaceContainer = Color(0xFF131315),
    surfaceContainerHigh = Color(0xFF1C1C1F),
    surfaceContainerHighest = Color(0xFF242428),
    outline = Color(0xFF4A4A50),
    outlineVariant = Color(0xFF2B2B30),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410)
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.9.sp)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun HomezzzTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
