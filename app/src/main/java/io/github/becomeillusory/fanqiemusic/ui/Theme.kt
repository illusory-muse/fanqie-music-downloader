package io.github.becomeillusory.fanqiemusic.ui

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

// 固定配色：白/深灰底 + 电光蓝点缀，不用系统动态取色。
val ElectricBlue = Color(0xFF0B6BFF)
val Ink = Color(0xFF14181F)
val MutedInk = Color(0xFF5A6472)
val CardGray = Color(0xFFF2F4F7)
val SuccessGreen = Color(0xFF177245)
val ErrorRed = Color(0xFFC62828)

private val LightColors = lightColorScheme(
    primary = ElectricBlue,
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = CardGray,
    onSurfaceVariant = MutedInk,
    outline = Color(0xFFD5DBE3),
    error = ErrorRed,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5B9BFF),
    onPrimary = Color(0xFF06182E),
    background = Color(0xFF121417),
    onBackground = Color(0xFFF2F4F7),
    surface = Color(0xFF1B1E24),
    onSurface = Color(0xFFF2F4F7),
    surfaceVariant = Color(0xFF24282F),
    onSurfaceVariant = Color(0xFFB8C0CC),
    outline = Color(0xFF3A4049),
    error = Color(0xFFFF8A80),
)

/** 大字号排版：正文不小于 17sp，尊重系统字体缩放。 */
private val BigTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 19.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontSize = 17.sp, lineHeight = 25.sp),
    bodySmall = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun FanqieTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = BigTypography,
        content = content,
    )
}
