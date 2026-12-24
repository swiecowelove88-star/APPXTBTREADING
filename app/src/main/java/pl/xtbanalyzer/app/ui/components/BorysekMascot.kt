package pl.xtbanalyzer.app.ui.components

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import pl.xtbanalyzer.app.ui.theme.XtbColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class BorysekMood(val label: String) {
    IDLE("Czuwa"),
    DRAG("Lecę!"),
    WALK("Spaceruję..."),
    SCAN("Analizuję..."),
    THINK("Myślę..."),
    CURIOUS("Hmm?"),
    HAPPY("Wylądowałem!")
}

/**
 * Stan maskotki Borysek wspoldzielony miedzy ekranem a ustawieniami.
 * Pozycja i opcja swobodnego spaceru sa zapisywane lokalnie.
 */
class BorysekState(private val prefs: SharedPreferences) {
    var roamEnabled by mutableStateOf(prefs.getBoolean(KEY_ROAM, false))
        private set
    var savedX by mutableFloatStateOf(prefs.getFloat(KEY_X, -1f))
        private set
    var savedY by mutableFloatStateOf(prefs.getFloat(KEY_Y, -1f))
        private set
    var walkRequest by mutableIntStateOf(0)
        private set
    var resetRequest by mutableIntStateOf(0)
        private set
    internal var dragging: Boolean = false

    fun setRoam(enabled: Boolean) {
        roamEnabled = enabled
        prefs.edit().putBoolean(KEY_ROAM, enabled).apply()
    }

    fun savePos(x: Float, y: Float) {
        savedX = x
        savedY = y
        prefs.edit().putFloat(KEY_X, x).putFloat(KEY_Y, y).apply()
    }

    fun clearPos() {
        savedX = -1f
        savedY = -1f
        prefs.edit().remove(KEY_X).remove(KEY_Y).apply()
    }

    fun requestWalkNow() {
        walkRequest += 1
    }

    fun requestReset() {
        resetRequest += 1
    }

    companion object {
        private const val KEY_ROAM = "roam"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"
    }
}

private val MASCOT_W = 112.dp
private val MASCOT_H = 128.dp

@Composable
fun BorysekMascot(
    state: BorysekState,
    symbols: List<String>,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val fallbackSymbols = remember(symbols) {
        symbols.filter { it.isNotBlank() }.distinct().ifEmpty {
            listOf("NVDA", "XTB.PL", "EURUSD", "CDR.PL", "BTC")
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val mwPx = with(density) { MASCOT_W.toPx() }
        val mhPx = with(density) { MASCOT_H.toPx() }
        val maxL = (widthPx - mwPx).coerceAtLeast(0f)
        val maxT = (heightPx - mhPx).coerceAtLeast(0f)
        val cornerGap = with(density) { 6.dp.toPx() }

        var pos by remember {
            mutableStateOf(
                if (state.savedX >= 0f && state.savedY >= 0f) {
                    Offset(state.savedX.coerceIn(0f, maxL), state.savedY.coerceIn(0f, maxT))
                } else {
                    Offset((maxL - cornerGap).coerceAtLeast(0f), (maxT - cornerGap).coerceAtLeast(0f))
                }
            )
        }
        LaunchedEffect(maxL, maxT) {
            pos = Offset(pos.x.coerceIn(0f, maxL), pos.y.coerceIn(0f, maxT))
        }

        var clockMs by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) {
            val start = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    clockMs = (now - start) / 1_000_000L
                }
            }
        }

        var mood by remember { mutableStateOf(BorysekMood.IDLE) }
        var bubble by remember { mutableStateOf<String?>(null) }
        var faceLeft by remember { mutableStateOf(false) }

        // Powrot do stanu spoczynku po krotkich animacjach
        LaunchedEffect(mood) {
            when (mood) {
                BorysekMood.HAPPY -> {
                    delay(1100)
                    if (mood == BorysekMood.HAPPY) {
                        mood = BorysekMood.IDLE
                        bubble = null
                    }
                }
                BorysekMood.THINK -> {
                    delay(2400)
                    if (mood == BorysekMood.THINK) {
                        mood = BorysekMood.IDLE
                        bubble = "Gotowy"
                    }
                }
                else -> Unit
            }
        }

        // Plynny spacer do celu (bez teleportacji). Zwraca false, gdy przerwany przeciaganiem.
        suspend fun walkTo(target: Offset): Boolean {
            val start = pos
            val dx = target.x - start.x
            val dy = target.y - start.y
            val dist = hypot(dx, dy)
            if (dist < 18f) return true
            faceLeft = dx < -4f
            mood = BorysekMood.WALK
            bubble = "Spaceruję po ekranie..."
            val duration = (dist * 7.2f).coerceIn(1400f, 5200f)
            val t0 = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                if (state.dragging) {
                    faceLeft = false
                    return false
                }
                val p = (((now - t0) / 1_000_000f) / duration).coerceIn(0f, 1f)
                val e = if (p < 0.5f) 2f * p * p else 1f - (-2f * p + 2f) * (-2f * p + 2f) / 2f
                pos = Offset(
                    (start.x + dx * e).coerceIn(0f, maxL),
                    (start.y + dy * e).coerceIn(0f, maxT)
                )
                if (p >= 1f) break
            }
            faceLeft = false
            state.savePos(pos.x, pos.y)
            return true
        }

        suspend fun scanAfterWalk() {
            val sym = fallbackSymbols.randomOrNull() ?: "rynek"
            mood = BorysekMood.SCAN
            bubble = "Analizuję $sym..."
            delay(3200)
            if (mood == BorysekMood.SCAN) {
                mood = BorysekMood.IDLE
                bubble = "Gotowy"
            }
        }

        suspend fun walkSomewhere() {
            val tx = if (maxL > 80f) 40f + Random.nextFloat() * (maxL - 40f) else maxL
            val ty = if (maxT > 140f) 110f + Random.nextFloat() * (maxT - 110f) else maxT
            if (walkTo(Offset(tx, ty))) scanAfterWalk()
        }

        // Swobodny spacer po ekranie + udawane analizowanie rynku
        LaunchedEffect(state.roamEnabled, maxL, maxT) {
            if (!state.roamEnabled) return@LaunchedEffect
            delay(1800)
            while (isActive) {
                if (!state.dragging && mood != BorysekMood.DRAG && mood != BorysekMood.THINK) {
                    walkSomewhere()
                }
                delay(8500)
            }
        }

        var handledWalk by remember { mutableIntStateOf(state.walkRequest) }
        LaunchedEffect(state.walkRequest) {
            if (state.walkRequest != handledWalk) {
                handledWalk = state.walkRequest
                if (!state.dragging) walkSomewhere()
            }
        }

        var handledReset by remember { mutableIntStateOf(state.resetRequest) }
        LaunchedEffect(state.resetRequest) {
            if (state.resetRequest != handledReset) {
                handledReset = state.resetRequest
                if (!state.dragging) {
                    val home = Offset((maxL - cornerGap).coerceAtLeast(0f), (maxT - cornerGap).coerceAtLeast(0f))
                    if (walkTo(home)) {
                        state.clearPos()
                        mood = BorysekMood.HAPPY
                        bubble = "Jestem w rogu!"
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .size(MASCOT_W, MASCOT_H)
                .pointerInput(maxL, maxT) {
                    detectDragGestures(
                        onDragStart = {
                            state.dragging = true
                            faceLeft = false
                            mood = BorysekMood.DRAG
                            bubble = "Lecę!"
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            pos = Offset(
                                (pos.x + dragAmount.x).coerceIn(0f, maxL),
                                (pos.y + dragAmount.y).coerceIn(0f, maxT)
                            )
                            if (mood != BorysekMood.DRAG) {
                                mood = BorysekMood.DRAG
                                bubble = "Lecę!"
                            }
                        },
                        onDragEnd = {
                            state.dragging = false
                            state.savePos(pos.x, pos.y)
                            mood = BorysekMood.HAPPY
                            bubble = "Wylądowałem!"
                        },
                        onDragCancel = {
                            state.dragging = false
                            state.savePos(pos.x, pos.y)
                            mood = BorysekMood.IDLE
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        if (!state.dragging) {
                            val sym = fallbackSymbols.randomOrNull() ?: "rynek"
                            mood = BorysekMood.THINK
                            bubble = "Hmm, analizuję $sym..."
                        }
                    })
                }
        ) {
            // Dymek nad maskotka
            bubble?.let { txt ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (-22).dp)
                        .background(Color(0xFF0F0F13), RoundedCornerShape(99.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = txt,
                        color = XtbColors.TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .size(MASCOT_W, 108.dp)
                ) {
                    drawBull(clockMs, mood, faceLeft)
                }
                Box(
                    modifier = Modifier
                        .background(Color(0xFF0F0F13), RoundedCornerShape(99.dp))
                        .padding(horizontal = 8.dp, vertical = 1.dp)
                ) {
                    val labelColor = when (mood) {
                        BorysekMood.DRAG -> Color(0xFF7DD3FC)
                        BorysekMood.WALK -> Color(0xFFC4B5FD)
                        BorysekMood.THINK, BorysekMood.CURIOUS -> Color(0xFFFBBF24)
                        BorysekMood.SCAN, BorysekMood.HAPPY -> Color(0xFF4ADE80)
                        else -> XtbColors.TextSecondary
                    }
                    Text(
                        text = mood.label,
                        color = labelColor,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// ================== RYSOWANIE BYCZKA ==================

private fun DrawScope.oval(
    color: Color,
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    stroke: Color? = null,
    strokeW: Float = 1f
) {
    val topLeft = Offset(cx - rx, cy - ry)
    val size = Size(rx * 2f, ry * 2f)
    drawOval(color = color, topLeft = topLeft, size = size)
    if (stroke != null) {
        drawOval(color = stroke, topLeft = topLeft, size = size, style = Stroke(strokeW))
    }
}

private fun DrawScope.strokePath(path: Path, color: Color, width: Float) {
    drawPath(path, color = color, style = Stroke(width = width, cap = StrokeCap.Round))
}

private fun DrawScope.fillAndStroke(path: Path, fill: Color, stroke: Color, width: Float) {
    drawPath(path, color = fill)
    drawPath(path, color = stroke, style = Stroke(width = width, cap = StrokeCap.Round))
}

private fun DrawScope.drawBull(clockMs: Long, mood: BorysekMood, faceLeft: Boolean) {
    val t = clockMs / 1000f
    val twoPi = (2.0 * PI).toFloat()
    val osc = { phase: Float -> sin(twoPi * phase) }
    val s = size.width / 156f

    val fur = Color(0xFF2A222E)
    val furDark = Color(0xFF18121A)
    val furTuft = Color(0xFF3A2F3C)
    val belly = Color(0xFF4C414D)
    val red = Color(0xFFD91C2B)
    val redB = Color(0xFFEF233C)
    val horn = Color(0xFFE5E3EC)
    val hornEdge = Color(0xFF7C7587)
    val light = Color(0xFFE5E3EC)
    val green = Color(0xFF22C55E)
    val greenL = Color(0xFF4ADE80)
    val ink = Color(0xFF0D0A10)

    val wSin = osc(t / 0.44f)
    val dSin = osc(t / 0.85f)

    val legL = when (mood) {
        BorysekMood.DRAG -> -22f + 46f * osc(t / 0.4f)
        BorysekMood.WALK -> -24f + 48f * wSin
        else -> 0f
    }
    val legR = when (mood) {
        BorysekMood.DRAG -> 24f - 44f * osc(t / 0.36f)
        BorysekMood.WALK -> 24f - 48f * wSin
        else -> 0f
    }
    val armWave = when (mood) {
        BorysekMood.DRAG -> -42f + 36f * osc(t / 0.28f)
        BorysekMood.WALK -> 22f - 46f * wSin
        BorysekMood.THINK -> 36f + 4f * osc(t / 1.8f)
        BorysekMood.CURIOUS -> -22f + 6f * osc(t / 1.2f)
        BorysekMood.HAPPY -> -28f + 40f * osc(t / 0.38f)
        else -> 4f * osc(t / 3.2f)
    }
    val armHold = when (mood) {
        BorysekMood.DRAG -> -24f + 40f * osc(t / 0.32f)
        BorysekMood.WALK -> -18f + 34f * wSin
        BorysekMood.SCAN -> -10f + 4f * osc(t / 0.9f)
        BorysekMood.THINK -> -6f + 3f * osc(t / 2f)
        else -> -3f * osc(t / 3.4f)
    }
    val headRot = when (mood) {
        BorysekMood.THINK -> 5.5f + 2.5f * osc(t / 1.6f)
        BorysekMood.CURIOUS -> 12.5f + 2.5f * osc(t / 1.1f)
        BorysekMood.SCAN -> 0.5f + 5.5f * osc(t / 1.6f)
        BorysekMood.DRAG -> 2f * dSin
        BorysekMood.WALK -> 2f * wSin
        BorysekMood.HAPPY -> 2f * osc(t / 0.52f)
        else -> 2.5f * osc(t / 4.8f)
    }
    val tailWag = when (mood) {
        BorysekMood.DRAG -> 20f * osc(t / 0.26f)
        BorysekMood.WALK -> 16f * osc(t / 0.52f)
        BorysekMood.HAPPY -> 20f * osc(t / 0.32f)
        else -> 16f * osc(t / 1.8f)
    }
    val hop = when (mood) {
        BorysekMood.HAPPY -> (-14f * maxOf(0f, osc(t / 0.52f)))
        BorysekMood.WALK -> -4f * maxOf(0f, osc(t / 0.22f))
        else -> 0f
    }
    val levY = if (mood == BorysekMood.DRAG) -12f - 5f * dSin else 0f
    val levRot = if (mood == BorysekMood.DRAG) 5f * dSin else 0f

    val shadowSx = when (mood) {
        BorysekMood.DRAG -> 0.5f
        BorysekMood.WALK -> 0.95f + 0.1f * osc(t / 0.44f)
        else -> 0.97f + 0.04f * osc(t / 3f)
    }
    val shadowAlpha = when (mood) {
        BorysekMood.DRAG -> 0.18f
        BorysekMood.HAPPY -> 0.35f
        else -> 0.5f
    }

    scale(s, s, pivot = Offset.Zero) {
        drawOval(
            color = Color.Black.copy(alpha = shadowAlpha),
            topLeft = Offset(74f - 34f * shadowSx, 134f - 6.5f),
            size = Size(68f * shadowSx, 13f)
        )

        scale(
            scaleX = if (faceLeft) -1f else 1f,
            scaleY = 1f,
            pivot = Offset(74f, 80f)
        ) {
            translate(left = 0f, top = hop + levY) {
                rotate(degrees = levRot, pivot = Offset(74f, 80f)) {
                    // Ogon
                    rotate(degrees = tailWag, pivot = Offset(54f, 112f)) {
                        val tail = Path().apply {
                            moveTo(53f, 111f)
                            quadraticBezierTo(34f, 108f, 32f, 95f)
                        }
                        strokePath(tail, Color(0xFF221D26), 5f)
                        val tip = Path().apply {
                            moveTo(32f, 97f)
                            quadraticBezierTo(23f, 89f, 31f, 82f)
                            quadraticBezierTo(38f, 89f, 36f, 96f)
                            close()
                        }
                        fillAndStroke(tip, redB, Color(0xFF7F1D1D), 1f)
                    }

                    // Cialo z oddechem / pochyleniem w spacerze
                    val walkLean = if (mood == BorysekMood.WALK) 3f * wSin else 0f
                    val breathe = if (mood == BorysekMood.IDLE) 0.025f * osc(t / 3f) else 0f
                    rotate(degrees = walkLean, pivot = Offset(74f, 106f)) {
                        scale(1f, 1f + breathe, pivot = Offset(74f, 106f)) {

                            // Machajaca lapka (prawa)
                            rotate(degrees = armWave, pivot = Offset(52f, 88f)) {
                                val arm = Path().apply {
                                    moveTo(52f, 88f)
                                    quadraticBezierTo(36f, 82f, 28f, 70f)
                                    quadraticBezierTo(24f, 62f, 32f, 61f)
                                    quadraticBezierTo(38f, 61f, 42f, 68f)
                                    quadraticBezierTo(49f, 76f, 58f, 83f)
                                    close()
                                }
                                fillAndStroke(arm, fur, red, 1.3f)
                                oval(furDark, 30f, 65f, 7f, 6f, redB, 1.1f)
                                val hoof = Path().apply {
                                    moveTo(26f, 60f)
                                    quadraticBezierTo(28f, 57f, 30f, 61f)
                                    moveTo(31f, 59f)
                                    quadraticBezierTo(33f, 56f, 35f, 61f)
                                }
                                strokePath(hoof, light, 1.2f)
                            }

                            // Nozki (lewa i prawa)
                            rotate(degrees = legL, pivot = Offset(64f, 115f)) {
                                drawRoundRect(
                                    color = fur, topLeft = Offset(57f, 114f), size = Size(14f, 17f),
                                    cornerRadius = CornerRadius(7f, 7f)
                                )
                                drawRoundRect(
                                    color = red, topLeft = Offset(57f, 114f), size = Size(14f, 17f),
                                    cornerRadius = CornerRadius(7f, 7f), style = Stroke(1.1f)
                                )
                                drawRoundRect(
                                    color = furDark, topLeft = Offset(58f, 126f), size = Size(12f, 6f),
                                    cornerRadius = CornerRadius(2.5f, 2.5f)
                                )
                                drawRoundRect(
                                    color = redB, topLeft = Offset(58f, 126f), size = Size(12f, 6f),
                                    cornerRadius = CornerRadius(2.5f, 2.5f), style = Stroke(1f)
                                )
                            }
                            rotate(degrees = legR, pivot = Offset(85f, 115f)) {
                                drawRoundRect(
                                    color = fur, topLeft = Offset(78f, 114f), size = Size(14f, 17f),
                                    cornerRadius = CornerRadius(7f, 7f)
                                )
                                drawRoundRect(
                                    color = red, topLeft = Offset(78f, 114f), size = Size(14f, 17f),
                                    cornerRadius = CornerRadius(7f, 7f), style = Stroke(1.1f)
                                )
                                drawRoundRect(
                                    color = furDark, topLeft = Offset(79f, 126f), size = Size(12f, 6f),
                                    cornerRadius = CornerRadius(2.5f, 2.5f)
                                )
                                drawRoundRect(
                                    color = redB, topLeft = Offset(79f, 126f), size = Size(12f, 6f),
                                    cornerRadius = CornerRadius(2.5f, 2.5f), style = Stroke(1f)
                                )
                            }

                            // Brzuszek
                            oval(fur, 74f, 102f, 26f, 23f, red, 1.6f)
                            oval(belly, 74f, 105f, 16.5f, 15.5f)

                            // Lapka trzymajaca hologram
                            rotate(degrees = armHold, pivot = Offset(96f, 88f)) {
                                val hold = Path().apply {
                                    moveTo(95f, 88f)
                                    quadraticBezierTo(108f, 92f, 112f, 86f)
                                    quadraticBezierTo(116f, 90f, 110f, 98f)
                                    quadraticBezierTo(102f, 103f, 92f, 98f)
                                    close()
                                }
                                fillAndStroke(hold, fur, red, 1.3f)
                            }

                            // Czerwona muszka
                            rotate(degrees = 2.2f * osc(t / 3f), pivot = Offset(74f, 82f)) {
                                val bowL = Path().apply {
                                    moveTo(74f, 82f); lineTo(58f, 75f)
                                    quadraticBezierTo(56f, 82f, 58f, 89f); close()
                                }
                                val bowR = Path().apply {
                                    moveTo(74f, 82f); lineTo(90f, 75f)
                                    quadraticBezierTo(92f, 82f, 90f, 89f); close()
                                }
                                fillAndStroke(bowL, redB, Color(0xFF7F1D1D), 1f)
                                fillAndStroke(bowR, redB, Color(0xFF7F1D1D), 1f)
                                drawRoundRect(
                                    color = Color(0xFFFF384A), topLeft = Offset(69.5f, 77.5f),
                                    size = Size(9f, 9f), cornerRadius = CornerRadius(3f, 3f)
                                )
                            }

                            // Zawieszka z wykresem
                            drawLine(red, Offset(74f, 86f), Offset(74f, 93f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                            drawRoundRect(
                                color = Color(0xFF111118), topLeft = Offset(64f, 92f),
                                size = Size(20f, 17f), cornerRadius = CornerRadius(5f, 5f)
                            )
                            drawRoundRect(
                                color = red, topLeft = Offset(64f, 92f),
                                size = Size(20f, 17f), cornerRadius = CornerRadius(5f, 5f), style = Stroke(1.7f)
                            )
                            val badgeLine = Path().apply {
                                moveTo(68f, 103f); lineTo(72f, 99f); lineTo(75f, 101.5f); lineTo(80f, 96f)
                            }
                            strokePath(badgeLine, green, 2.1f)
                        }
                    }

                    // Holograficzny ekran z wykresem
                    val holoDx = when (mood) {
                        BorysekMood.SCAN -> -9f + 2.5f * osc(t / 1.1f)
                        BorysekMood.THINK -> -2f
                        else -> 0f
                    }
                    val holoDy = when (mood) {
                        BorysekMood.SCAN -> -4f + 2f * osc(t / 1.1f)
                        BorysekMood.THINK -> -3f + 2f * osc(t / 1f)
                        else -> 2f * osc(t / 2.8f)
                    }
                    translate(left = holoDx, top = holoDy) {
                        rotate(degrees = 2.5f * osc(t / 2.8f), pivot = Offset(124f, 70f)) {
                            val holoRectTop = Offset(106f, 54f)
                            val holoRectSize = Size(38f, 32f)
                            drawRoundRect(
                                color = Color(0x33EF233C), topLeft = holoRectTop, size = holoRectSize,
                                cornerRadius = CornerRadius(6f, 6f)
                            )
                            drawRoundRect(
                                color = redB, topLeft = holoRectTop, size = holoRectSize,
                                cornerRadius = CornerRadius(6f, 6f), style = Stroke(1.5f)
                            )
                            drawRoundRect(Color(0xD9EF233C), Offset(112f, 74f), Size(4f, 8f), CornerRadius(1f, 1f))
                            drawRoundRect(green, Offset(119f, 70f), Size(4f, 12f), CornerRadius(1f, 1f))
                            drawRoundRect(green, Offset(126f, 66f), Size(4f, 16f), CornerRadius(1f, 1f))
                            drawRoundRect(greenL, Offset(133f, 62f), Size(4f, 20f), CornerRadius(1f, 1f))
                            val holoLine = Path().apply {
                                moveTo(111f, 75f); lineTo(120f, 69f); lineTo(126f, 70f); lineTo(137f, 59f)
                            }
                            strokePath(holoLine, greenL, 2f)
                        }
                    }

                    // Glowa z mimika
                    rotate(degrees = headRot, pivot = Offset(74f, 74f)) {
                        translate(left = 0f, top = 0f) {
                            // Rogi
                            val hornL = Path().apply {
                                moveTo(51f, 39f)
                                quadraticBezierTo(38f, 22f, 50f, 14f)
                                quadraticBezierTo(48f, 25f, 58f, 34f)
                                close()
                            }
                            val hornR = Path().apply {
                                moveTo(97f, 39f)
                                quadraticBezierTo(110f, 22f, 98f, 14f)
                                quadraticBezierTo(100f, 25f, 90f, 34f)
                                close()
                            }
                            fillAndStroke(hornL, horn, hornEdge, 1f)
                            fillAndStroke(hornR, horn, hornEdge, 1f)

                            // Uszy
                            val earTwitchL = if (mood == BorysekMood.WALK) -8f * maxOf(0f, osc(t / 0.44f)) else 0f
                            val earTwitchR = if (mood == BorysekMood.WALK) 8f * maxOf(0f, osc(t / 0.44f - 0.12f)) else 0f
                            rotate(degrees = -14f + earTwitchL, pivot = Offset(42f, 46f)) {
                                oval(fur, 42f, 46f, 12f, 6.5f, red, 1.3f)
                                oval(Color(0xFF5C202C), 42f, 46f, 7f, 3.2f)
                            }
                            rotate(degrees = 14f + earTwitchR, pivot = Offset(106f, 46f)) {
                                oval(fur, 106f, 46f, 12f, 6.5f, red, 1.3f)
                                oval(Color(0xFF5C202C), 106f, 46f, 7f, 3.2f)
                            }

                            // Glowa i czub
                            oval(fur, 74f, 55f, 31f, 26f, redB, 1.8f)
                            rotate(degrees = 6f * osc(t / 3.2f), pivot = Offset(74f, 30f)) {
                                val tuft = Path().apply {
                                    moveTo(64f, 31f)
                                    quadraticBezierTo(68f, 20f, 75f, 26f)
                                    quadraticBezierTo(81f, 19f, 84f, 31f)
                                    quadraticBezierTo(79f, 29f, 74f, 35f)
                                    quadraticBezierTo(69f, 29f, 64f, 31f)
                                    close()
                                }
                                fillAndStroke(tuft, furTuft, redB, 1f)
                            }

                            // Brwi
                            val browL: Pair<Float, Float>
                            val browR: Pair<Float, Float>
                            when (mood) {
                                BorysekMood.DRAG -> { browL = -14f to -4f; browR = 14f to -4f }
                                BorysekMood.THINK -> { browL = 12f to 1.5f; browR = -10f to -3.5f }
                                BorysekMood.CURIOUS -> { browL = -10f to -4f; browR = 8f to 1f }
                                BorysekMood.SCAN -> { browL = 7f to 1f; browR = -7f to 1f }
                                BorysekMood.HAPPY -> { browL = -6f to -2.5f; browR = 6f to -2.5f }
                                else -> { browL = 0f to 0f; browR = 0f to 0f }
                            }
                            translate(left = 0f, top = browL.second) {
                                rotate(degrees = browL.first, pivot = Offset(60f, 44f)) {
                                    val bl = Path().apply {
                                        moveTo(52f, 46f); quadraticBezierTo(60f, 41.5f, 67f, 45f)
                                    }
                                    strokePath(bl, light, 2.1f)
                                }
                            }
                            translate(left = 0f, top = browR.second) {
                                rotate(degrees = browR.first, pivot = Offset(88f, 44f)) {
                                    val br = Path().apply {
                                        moveTo(96f, 46f); quadraticBezierTo(88f, 41.5f, 81f, 45f)
                                    }
                                    strokePath(br, light, 2.1f)
                                }
                            }

                            // Oczy (mrugaja)
                            val blinkCycle = t % 4.3f
                            val blink = if (blinkCycle > 4.15f) 0.15f else 1f
                            scale(1f, blink, pivot = Offset(60f, 55f)) {
                                oval(ink, 60f, 55f, 7.2f, 7.8f, light, 1.1f)
                                oval(Color(0xFF2C1620), 60f, 55.5f, 4.6f, 4.6f)
                                oval(Color.White, 57.8f, 52.6f, 2.2f, 2.2f)
                                oval(Color.White.copy(alpha = 0.85f), 62.2f, 57.6f, 1.1f, 1.1f)
                            }
                            scale(1f, blink, pivot = Offset(88f, 55f)) {
                                oval(ink, 88f, 55f, 7.2f, 7.8f, light, 1.1f)
                                oval(Color(0xFF2C1620), 88f, 55.5f, 4.6f, 4.6f)
                                oval(Color.White, 85.8f, 52.6f, 2.2f, 2.2f)
                                oval(Color.White.copy(alpha = 0.85f), 90.2f, 57.6f, 1.1f, 1.1f)
                            }

                            // Rumience
                            val cheekAlpha = when (mood) {
                                BorysekMood.HAPPY -> 0.95f
                                BorysekMood.DRAG, BorysekMood.CURIOUS -> 0.7f
                                else -> 0.55f
                            }
                            oval(Color(0x73EF233C).copy(alpha = cheekAlpha), 50f, 64f, 5.2f, 3.2f)
                            oval(Color(0x73EF233C).copy(alpha = cheekAlpha), 98f, 64f, 5.2f, 3.2f)

                            // Pyszczek
                            oval(belly, 74f, 66f, 14.5f, 9f, red, 1.2f)
                            oval(furDark, 68.5f, 63.5f, 2.1f, 2.6f)
                            oval(furDark, 79.5f, 63.5f, 2.1f, 2.6f)

                            val mouth = when (mood) {
                                BorysekMood.DRAG, BorysekMood.CURIOUS -> "o"
                                BorysekMood.THINK, BorysekMood.SCAN -> "think"
                                else -> "smile"
                            }
                            when (mouth) {
                                "o" -> {
                                    val pulse = 1f + 0.12f * osc(t / 0.45f)
                                    oval(Color(0xFF6B0F18), 74f, 72f, 3.4f * pulse, 4f * pulse, redB, 0.9f)
                                }
                                "think" -> {
                                    val p = Path().apply {
                                        moveTo(68f, 72.5f); quadraticBezierTo(74f, 70.5f, 80f, 72f)
                                    }
                                    strokePath(p, furDark, 2f)
                                }
                                else -> {
                                    val p = Path().apply {
                                        moveTo(66.5f, 70f)
                                        quadraticBezierTo(74f, 79f, 81.5f, 70f)
                                        quadraticBezierTo(74f, 72f, 66.5f, 70f)
                                        close()
                                    }
                                    drawPath(p, color = Color(0xFF8B101B))
                                    oval(Color(0xFFFF5C72), 74f, 73.2f, 4.2f, 2.1f)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Efekty nad glowa: kropki myslenia albo pytajnik
        when (mood) {
            BorysekMood.THINK -> {
                val dots = listOf(
                    Triple(98f, 20f, 3f) to 0f,
                    Triple(107f, 14f, 4f) to 0.2f,
                    Triple(118f, 8f, 5f) to 0.4f
                )
                dots.forEach { (d, delayPhase) ->
                    val phase = ((t / 1.2f) - delayPhase).mod(1f)
                    val bounce = -4f * maxOf(0f, sin(twoPi * ((t / 1.2f) - delayPhase)))
                    val alpha = 0.35f + 0.65f * (1f - phase)
                    drawCircle(
                        color = Color(0xFFF59E0B).copy(alpha = alpha),
                        radius = d.third,
                        center = Offset(d.first, d.second + bounce)
                    )
                }
            }
            BorysekMood.CURIOUS -> {
                val pop = 1f + 0.08f * osc(t / 1f)
                drawCircle(
                    color = Color(0xFF15151B), radius = 10f * pop,
                    center = Offset(108f, 16f)
                )
                drawCircle(
                    color = Color(0xFFF59E0B), radius = 10f * pop,
                    center = Offset(108f, 16f), style = Stroke(1.8f)
                )
                drawCircle(color = Color(0xFFFDE68A), radius = 3f, center = Offset(108f, 15f))
                drawCircle(color = Color(0xFFFDE68A), radius = 1.4f, center = Offset(108f, 21.5f))
            }
            else -> Unit
        }
    }
}
