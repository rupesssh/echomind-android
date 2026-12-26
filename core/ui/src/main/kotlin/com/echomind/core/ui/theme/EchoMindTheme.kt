package com.echomind.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.echomind.core.model.ThemePreference

object EchoColors {
    val TealPrimary = Color(0xFF0D9488)
    val TealSoft = Color(0xFF14B8A6)
    val IndigoMuted = Color(0xFF4F46E5)
    val Success = Color(0xFF10B981)
    val Warning = Color(0xFFF59E0B)
    val SoftCoral = Color(0xFFE07A5F)

    val LightBg = Color(0xFFF7F8FA)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFEEF1F4)
    val LightInk = Color(0xFF111827)
    val LightMuted = Color(0xFF6B7280)

    val DarkBg = Color(0xFF0D1117)
    val DarkSurface = Color(0xFF161B22)
    val DarkSurfaceVariant = Color(0xFF21262D)
    val DarkInk = Color(0xFFF3F4F6)
    val DarkMuted = Color(0xFF9CA3AF)
}

private val LightColors = lightColorScheme(
    primary = EchoColors.TealPrimary,
    onPrimary = Color.White,
    secondary = EchoColors.IndigoMuted,
    background = EchoColors.LightBg,
    onBackground = EchoColors.LightInk,
    surface = EchoColors.LightSurface,
    onSurface = EchoColors.LightInk,
    surfaceVariant = EchoColors.LightSurfaceVariant,
    onSurfaceVariant = EchoColors.LightMuted,
    outline = Color(0xFFDDE2E8)
)

private val DarkColors = darkColorScheme(
    primary = EchoColors.TealSoft,
    onPrimary = Color(0xFF042F2E),
    secondary = Color(0xFF818CF8),
    background = EchoColors.DarkBg,
    onBackground = EchoColors.DarkInk,
    surface = EchoColors.DarkSurface,
    onSurface = EchoColors.DarkInk,
    surfaceVariant = EchoColors.DarkSurfaceVariant,
    onSurfaceVariant = EchoColors.DarkMuted,
    outline = Color(0xFF30363D)
)

private val EchoTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp)
)

@Composable
fun EchoMindTheme(
    preference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (preference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = EchoTypography,
        content = content
    )
}
