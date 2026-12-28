package com.dg01.badge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0B0F17)
val SurfaceDark = Color(0xFF131B2A)
val SurfaceVariantDark = Color(0xFF1C273D)
val AccentCyan = Color(0xFF38BDF8)
val AccentViolet = Color(0xFFA78BFA)
val AccentEmerald = Color(0xFF34D399)
val AccentAmber = Color(0xFFFBBF24)
val AccentRose = Color(0xFFFB7185)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val Dg01DarkColors = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF051826),
    secondary = AccentViolet,
    onSecondary = Color(0xFF180C33),
    tertiary = AccentEmerald,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = TextSecondary,
    error = AccentRose,
    onError = Color(0xFF2B0610),
    outline = Color(0xFF2A3954)
)

@Composable
fun Dg01BadgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Dg01DarkColors,
        content = content
    )
}
