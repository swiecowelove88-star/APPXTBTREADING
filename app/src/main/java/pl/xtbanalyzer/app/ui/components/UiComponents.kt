package pl.xtbanalyzer.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.xtbanalyzer.app.domain.model.LegalConstants
import pl.xtbanalyzer.app.domain.model.RiskLevel
import pl.xtbanalyzer.app.domain.model.SentimentType
import pl.xtbanalyzer.app.ui.theme.XtbColors

@Composable
fun PulsingLiveDot(
    isActive: Boolean,
    color: Color = if (isActive) XtbColors.Positive else XtbColors.Red,
    size: Dp = 8.dp
) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.65f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size * 2)) {
        if (isActive) {
            Box(
                modifier = Modifier
                    .size(size)
                    .scale(pulseScale)
                    .alpha(pulseAlpha)
                    .background(color, CircleShape)
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .background(color, CircleShape)
        )
    }
}

@Composable
fun ProbabilityArcGauge(
    percent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    accentColor: Color = XtbColors.Red
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (percent.coerceIn(0, 100) / 100f) * 240f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "gaugeSweep"
    )

    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size)) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = 7.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = XtbColors.Border,
                startAngle = 150f,
                sweepAngle = 240f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(accentColor.copy(alpha = 0.7f), XtbColors.RedBright, accentColor)
                ),
                startAngle = 150f,
                sweepAngle = animatedSweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$percent%",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = XtbColors.TextPrimary
            )
            Text(
                text = "szac.",
                fontSize = 9.sp,
                color = XtbColors.TextMuted
            )
        }
    }
}

@Composable
fun AnimatedMetricBar(
    fraction: Float,
    color: Color = XtbColors.Red,
    modifier: Modifier = Modifier
) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "metricBar"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(50))
            .background(XtbColors.Border)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated)
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        listOf(color.copy(alpha = 0.75f), color)
                    )
                )
        )
    }
}

@Composable
fun ShimmerBox(
    height: Dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = 0f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerTranslate"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        XtbColors.Surface,
                        XtbColors.SurfaceElevated,
                        XtbColors.Surface
                    ),
                    start = Offset(translate - 300f, 0f),
                    end = Offset(translate, 200f)
                )
            )
            .border(1.dp, XtbColors.Border, RoundedCornerShape(14.dp))
    )
}

@Composable
fun StatusPill(
    text: String,
    textColor: Color,
    backgroundColor: Color,
    borderColor: Color = textColor.copy(alpha = 0.35f)
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun RiskBadge(riskLevel: RiskLevel) {
    val (fg, bg) = when (riskLevel) {
        RiskLevel.LOW -> XtbColors.Positive to XtbColors.PositiveBg
        RiskLevel.MEDIUM -> XtbColors.Neutral to XtbColors.NeutralBg
        RiskLevel.HIGH -> XtbColors.Negative to XtbColors.NegativeBg
    }
    StatusPill(text = "Ryzyko: ${riskLevel.label}", textColor = fg, backgroundColor = bg)
}

@Composable
fun SentimentBadge(sentiment: SentimentType) {
    val (fg, bg) = when (sentiment) {
        SentimentType.POSITIVE -> XtbColors.Positive to XtbColors.PositiveBg
        SentimentType.NEUTRAL -> XtbColors.Neutral to XtbColors.NeutralBg
        SentimentType.NEGATIVE -> XtbColors.Negative to XtbColors.NegativeBg
    }
    StatusPill(text = sentiment.label, textColor = fg, backgroundColor = bg)
}

@Composable
fun CompactDisclaimerBanner(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = XtbColors.RedDarkContainer,
        border = BorderStroke(1.dp, XtbColors.Red.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = XtbColors.RedBright,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = LegalConstants.SHORT_DISCLAIMER,
                style = MaterialTheme.typography.labelSmall,
                color = XtbColors.TextPrimary.copy(alpha = 0.92f),
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = "Więcej",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = XtbColors.RedBright
            )
        }
    }
}

@Composable
fun FullDisclaimerDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = XtbColors.SurfaceElevated,
        titleContentColor = XtbColors.TextPrimary,
        textContentColor = XtbColors.TextSecondary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = XtbColors.RedBright
                )
                Text("Zastrzeżenie ryzyka", style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Text(
                text = LegalConstants.FULL_DISCLAIMER,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Rozumiem", color = XtbColors.RedBright, fontWeight = FontWeight.Bold)
            }
        }
    )
}
