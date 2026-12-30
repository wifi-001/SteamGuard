package com.dsh.steamguard

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SgColors {
    val Background = Color(0xFF0A1118)
    val BackgroundAlt = Color(0xFF0F1923)
    val Surface = Color(0xFF121C26)
    val SurfaceHigh = Color(0xFF1A2836)
    val SurfaceHigher = Color(0xFF213243)
    val Primary = Color(0xFF66C0F4)
    val Secondary = Color(0xFFA4D007)
    val TextPrimary = Color(0xFFE8F1F8)
    val TextSecondary = Color(0xFF9BAEBF)
    val Outline = Color(0xFF2A3D4F)
    val OutlineSoft = Color(0xFF1D2C39)
    val Success = Color(0xFF7BD88F)
    val Warning = Color(0xFFF2C14E)
    val Danger = Color(0xFFFF7B7B)
}

private val SgScheme = darkColorScheme(
    primary = SgColors.Primary,
    onPrimary = Color(0xFF03121C),
    primaryContainer = Color(0xFF1B3B51),
    onPrimaryContainer = Color(0xFFD3EEFF),
    secondary = SgColors.Secondary,
    onSecondary = Color(0xFF161F00),
    secondaryContainer = Color(0xFF2B3A14),
    onSecondaryContainer = Color(0xFFE3F7B3),
    tertiary = Color(0xFFB8C7D6),
    onTertiary = Color(0xFF1B2733),
    background = SgColors.Background,
    onBackground = SgColors.TextPrimary,
    surface = SgColors.Surface,
    onSurface = SgColors.TextPrimary,
    surfaceVariant = SgColors.SurfaceHigh,
    onSurfaceVariant = SgColors.TextSecondary,
    outline = SgColors.Outline,
    outlineVariant = SgColors.OutlineSoft,
    error = SgColors.Danger,
    onError = Color(0xFF2A0505),
    errorContainer = Color(0xFF3A1616),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xFF000000),
    surfaceContainerLowest = SgColors.Background,
    surfaceContainerLow = SgColors.Surface,
    surfaceContainer = Color(0xFF15202B),
    surfaceContainerHigh = SgColors.SurfaceHigh,
    surfaceContainerHighest = SgColors.SurfaceHigher
)

private val SgTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp)
)

@Composable
fun SgTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SgScheme, typography = SgTypography, content = content)
}
