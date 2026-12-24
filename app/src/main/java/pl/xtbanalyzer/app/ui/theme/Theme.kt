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
    val Background = Color(0xFF070709)
    val Surface = Color(0xFF111116)
    val SurfaceElevated = Color(0xFF18181F)
    val SurfacePressed = Color(0xFF21212B)
    val Border = Color(0xFF262632)
    val BorderStrong = Color(0xFF3A1A1F)

    val Red = Color(0xFFE11D2E)
    val RedBright = Color(0xFFFF384A)
    val RedDarkContainer = Color(0xFF2B0E12)
    val RedGlow = Color(0x40E11D2E)

    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFFA6A6B2)
    val TextMuted = Color(0xFF6F6F7C)

    val Positive = Color(0xFF22C55E)
    val PositiveBg = Color(0xFF0E2618)
    val Neutral = Color(0xFFF59E0B)
    val NeutralBg = Color(0xFF291D08)
    val Negative = Color(0xFFFF4D5A)
    val NegativeBg = Color(0xFF2C1014)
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
