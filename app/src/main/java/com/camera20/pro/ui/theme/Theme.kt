package com.camera20.pro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * OLED Darkroom color palette for Camera 2.0.
 */
object ProColors {
    val Obsidian = Color(0xFF09090B)
    val Elevated = Color(0xFF141418)
    val SurfaceMuted = Color(0xFF1C1C22)
    val Hairline = Color(0xFF27272A)
    val HairlineStrong = Color(0xFF3F3F46)

    val Amber = Color(0xFFF59E0B)
    val AmberBright = Color(0xFFFBBF24)
    val AmberSoft = Color(0x33F59E0B)

    val Cyan = Color(0xFF22D3EE)
    val CyanSoft = Color(0x2E22D3EE)

    val Emerald = Color(0xFF10B981)
    val Crimson = Color(0xFFEF4444)

    val TextPrimary = Color(0xFFFAFAFA)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextMuted = Color(0xFF71717A)

    val GlassBackdrop = Color(0xB809090B)
    val GlassPanel = Color(0xD9141418)
}

private val Camera20DarkColorScheme = darkColorScheme(
    primary = ProColors.Amber,
    onPrimary = ProColors.Obsidian,
    primaryContainer = ProColors.AmberSoft,
    onPrimaryContainer = ProColors.AmberBright,
    secondary = ProColors.Cyan,
    onSecondary = ProColors.Obsidian,
    secondaryContainer = ProColors.CyanSoft,
    onSecondaryContainer = ProColors.Cyan,
    tertiary = ProColors.Emerald,
    onTertiary = ProColors.Obsidian,
    background = ProColors.Obsidian,
    onBackground = ProColors.TextPrimary,
    surface = ProColors.Elevated,
    onSurface = ProColors.TextPrimary,
    surfaceVariant = ProColors.SurfaceMuted,
    onSurfaceVariant = ProColors.TextSecondary,
    outline = ProColors.Hairline,
    outlineVariant = ProColors.HairlineStrong,
    error = ProColors.Crimson,
    onError = ProColors.TextPrimary
)

object ProTextStyles {
    val TelemetryMono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
        fontFeatureSettings = "tnum"
    )

    val TelemetryReadoutLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum"
    )

    val BadgeLabel = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = "tnum"
    )
}

private val Camera20Typography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun Camera20Theme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = Camera20DarkColorScheme,
        typography = Camera20Typography,
        content = content
    )
}
