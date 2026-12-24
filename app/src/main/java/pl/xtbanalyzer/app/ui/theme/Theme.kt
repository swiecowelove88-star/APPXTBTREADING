package pl.xtbanalyzer.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object XtbColors {
    val Background = Color(0xFF08080A)
    val Surface = Color(0xFF0F0F13)
    val SurfaceElevated = Color(0xFF15151B)
    val SurfacePressed = Color(0xFF1E1E26)
    val Border = Color(0xFF202029)
    val BorderStrong = Color(0xFF2D2D3A)

    val Red = Color(0xFFD91C2B)
    val RedBright = Color(0xFFEF233C)
    val RedDarkContainer = Color(0xFF220D10)
    val RedGlow = Color(0x30D91C2B)

    val TextPrimary = Color(0xFFF2F2F5)
    val TextSecondary = Color(0xFF9B9BA8)
    val TextMuted = Color(0xFF666673)

    val Positive = Color(0xFF16A34A)
    val PositiveBg = Color(0xFF0B1F14)
    val Neutral = Color(0xFFD97706)
    val NeutralBg = Color(0xFF221606)
    val Negative = Color(0xFFEF233C)
    val NegativeBg = Color(0xFF240C10)
}

private val XtbDarkScheme = darkColorScheme(
    primary = XtbColors.Red,
    onPrimary = Color.White,
    primaryContainer = XtbColors.RedDarkContainer,
    onPrimaryContainer = XtbColors.RedBright,
    secondary = XtbColors.RedBright,
    onSecondary = Color.White,
    background = XtbColors.Background,
    onBackground = XtbColors.TextPrimary,
    surface = XtbColors.Surface,
    onSurface = XtbColors.TextPrimary,
    surfaceVariant = XtbColors.SurfaceElevated,
    onSurfaceVariant = XtbColors.TextSecondary,
    outline = XtbColors.Border,
    error = XtbColors.Negative,
    onError = Color.White
)

private val XtbTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = XtbColors.TextPrimary
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        color = XtbColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = XtbColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        color = XtbColors.TextSecondary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        color = XtbColors.TextMuted
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = XtbColors.TextPrimary
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        color = XtbColors.TextSecondary
    )
)

@Composable
fun XtbAnalyzerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XtbDarkScheme,
        typography = XtbTypography,
        content = content
    )
}
