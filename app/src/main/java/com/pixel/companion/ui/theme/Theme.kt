package com.pixel.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val PixelVoid = Color(0xFF070913)
val PixelSurface = Color(0xFF11162B)
val PixelSurfaceElevated = Color(0xFF1A2140)
val PixelCyan = Color(0xFF22D3EE)
val PixelPurple = Color(0xFF8B5CF6)
val PixelBlue = Color(0xFF3B82F6)
val PixelRose = Color(0xFFF43F5E)
val PixelTextPrimary = Color(0xFFF1F5F9)
val PixelTextSecondary = Color(0xFF94A3B8)

private val PixelDarkColors = darkColorScheme(
    primary = PixelCyan,
    onPrimary = PixelVoid,
    secondary = PixelPurple,
    onSecondary = PixelTextPrimary,
    tertiary = PixelBlue,
    background = PixelVoid,
    onBackground = PixelTextPrimary,
    surface = PixelSurface,
    onSurface = PixelTextPrimary,
    surfaceVariant = PixelSurfaceElevated,
    onSurfaceVariant = PixelTextSecondary,
    error = PixelRose
)

private val PixelTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Light,
        fontSize = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp
    )
)

@Composable
fun PixelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PixelDarkColors,
        typography = PixelTypography,
        content = content
    )
}
