package com.spotdl.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.spotdl.android.data.model.AppSettings

val SpotDlTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 12.sp,
    ),
)

@Composable
fun SpotDlTheme(
    settings: AppSettings,
    content: @Composable () -> Unit,
) {
    val accent = Color(settings.customAccentHex ?: settings.themeId.accentHex)
    val bg = Color(settings.themeId.bgHex)
    val surface = Color(settings.themeId.surfaceHex)
    val surfaceHigh = lerp(surface, Color.White, 0.06f)
    val surfaceHighest = lerp(surface, Color.White, 0.12f)
    val primaryContainer = lerp(surface, accent, 0.24f)

    val colors = darkColorScheme(
        primary = accent,
        onPrimary = Color(0xFF06110A),
        primaryContainer = primaryContainer,
        onPrimaryContainer = Color.White,
        secondary = lerp(accent, Color.White, 0.35f),
        onSecondary = Color(0xFF0A0D0B),
        secondaryContainer = surfaceHigh,
        onSecondaryContainer = Color(0xFFE6ECE8),
        tertiary = Color(0xFF8BE9FD),
        background = bg,
        onBackground = Color(0xFFF5F7F6),
        surface = bg,
        onSurface = Color(0xFFF5F7F6),
        surfaceVariant = surface,
        onSurfaceVariant = Color(0xFFA0ABA4),
        surfaceContainerLowest = bg,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceHigh,
        surfaceContainerHigh = surfaceHighest,
        surfaceContainerHighest = lerp(surface, Color.White, 0.16f),
        outline = Color(0xFF2B332E),
        outlineVariant = Color(0xFF1F2622),
        error = Color(0xFFFF6B6B),
        onError = Color.Black,
    )

    MaterialTheme(
        colorScheme = colors,
        typography = SpotDlTypography,
        content = content,
    )
}
