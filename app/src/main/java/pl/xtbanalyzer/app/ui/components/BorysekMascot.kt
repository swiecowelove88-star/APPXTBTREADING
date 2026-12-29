package pl.xtbanalyzer.app.ui.components

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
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
import kotlin.math.abs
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
    HAPPY("Wylądowałem!"),
    EXCITED("Hossa!"),
    GRUMPY("Bessa!"),
    SAD("Spadki..."),
    SLEEPY("Drzemka...")
}

private enum class EyeStyle { OPEN, HAPPY_ARC, SLEEPY_ARC }

private fun borysekBubble(mood: BorysekMood, symbol: String, bias: Float): String? = when (mood) {
    BorysekMood.IDLE -> null
    BorysekMood.DRAG -> "Lecę!"
    BorysekMood.WALK -> "Spaceruję..."
    BorysekMood.SCAN -> "Analizuję $symbol..."
    BorysekMood.THINK -> "Hmm, $symbol..."
    BorysekMood.CURIOUS -> "Hmm, ciekawe..."
    BorysekMood.HAPPY -> "Zielone świeczki!"
    BorysekMood.EXCITED -> if (bias > 0.2f) "Byki górą! $symbol" else "Byczy nastrój!"
    BorysekMood.GRUMPY -> if (bias < -0.2f) "Niedźwiedzie na $symbol" else "Nie denerwuj byka!"
    BorysekMood.SAD -> "Czerwono dziś..."
    BorysekMood.SLEEPY -> "Zzz..."
}

private fun moodColor(mood: BorysekMood): Color = when (mood) {
    BorysekMood.DRAG -> Color(0xFF7DD3FC)
    BorysekMood.WALK -> Color(0xFFC4B5FD)
    BorysekMood.THINK, BorysekMood.CURIOUS -> Color(0xFFFBBF24)
    BorysekMood.SCAN, BorysekMood.HAPPY, BorysekMood.EXCITED -> Color(0xFF4ADE80)
    BorysekMood.GRUMPY, BorysekMood.SAD -> Color(0xFFF87171)
    BorysekMood.SLEEPY -> Color(0xFFA5B4FC)
    else -> XtbColors.TextSecondary
}

/**
 * Stan maskotki Borysek wspoldzielony miedzy ekranem a ustawieniami.
 * Pozycja i opcja swobodnego spaceru sa zapisywane lokalnie.
 */
class BorysekState(private val prefs: SharedPreferences) {
    var enabled by mutableStateOf(prefs.getBoolean(KEY_ENABLED, true))
        private set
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

    fun updateEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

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
        private const val KEY_ENABLED = "enabled"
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
    marketBias: Float = 0f,
    onTap: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val fallbackSymbols = remember(symbols) {
        symbols.filter { it.isNotBlank() }.distinct().ifEmpty {
            listOf("NVDA", "XTB.PL", "EURUSD", "CDR.PL", "BTC")
        }
    }

    // Pozycja kursora/myszy (np. na tablecie lub w emulatorze) kieruje wzrokiem byczka.
    var cursorPosition by remember { mutableStateOf<Offset?>(null) }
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
        var landMs by remember { mutableLongStateOf(0L) }
        var lastTouchMs by remember { mutableLongStateOf(0L) }
        var tapStep by remember { mutableIntStateOf(0) }

        // Powrot do spoczynku po krotkich emocjach
        LaunchedEffect(mood) {
            val current = mood
            val holdMs: Long? = when (current) {
                BorysekMood.HAPPY -> 1250L
                BorysekMood.EXCITED -> 2100L
                BorysekMood.GRUMPY -> 2000L
                BorysekMood.SAD -> 1900L
                BorysekMood.CURIOUS -> 1700L
                BorysekMood.THINK -> 2600L
                BorysekMood.SLEEPY -> 6000L
                else -> null
            }
            if (holdMs != null) {
                delay(holdMs)
                if (mood == current) {
                    mood = BorysekMood.IDLE
                    bubble = if (current == BorysekMood.THINK) "Gotowy" else null
                }
            }
        }

        // Krotki dymek "Gotowy" znika sam
        LaunchedEffect(bubble, mood) {
            if (mood == BorysekMood.IDLE && bubble == "Gotowy") {
                delay(1600)
                if (mood == BorysekMood.IDLE && bubble == "Gotowy") bubble = null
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
            bubble = borysekBubble(BorysekMood.WALK, "", marketBias)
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
            delay(3000)
            if (mood == BorysekMood.SCAN) {
                val next = when {
                    marketBias > 0.5f -> BorysekMood.EXCITED
                    marketBias < -0.5f -> BorysekMood.GRUMPY
                    else -> BorysekMood.CURIOUS
                }
                mood = next
                bubble = borysekBubble(next, sym, marketBias)
            }
        }

        suspend fun walkSomewhere() {
            val tx = if (maxL > 80f) 40f + Random.nextFloat() * (maxL - 40f) else maxL
            val ty = if (maxT > 140f) 110f + Random.nextFloat() * (maxT - 110f) else maxT
            if (walkTo(Offset(tx, ty))) scanAfterWalk()
        }

        fun endDrag(landed: Boolean) {
            state.dragging = false
            state.savePos(pos.x, pos.y)
            landMs = clockMs
            mood = if (landed) BorysekMood.HAPPY else BorysekMood.IDLE
            bubble = if (landed) "Wylądowałem!" else null
        }

        // Swobodny spacer po ekranie + udawane analizowanie rynku
        LaunchedEffect(state.roamEnabled, maxL, maxT) {
            if (!state.roamEnabled) return@LaunchedEffect
            lastTouchMs = clockMs
            delay(1800)
            while (isActive) {
                if (!state.dragging && mood != BorysekMood.DRAG && mood != BorysekMood.THINK) {
                    walkSomewhere()
                }
                delay(8500)
            }
        }

        // Spontaniczne emocje, gdy byczek odpoczywa
        LaunchedEffect(state.roamEnabled, marketBias) {
            if (state.roamEnabled) return@LaunchedEffect
            while (isActive) {
                delay(Random.nextLong(6500L, 12000L))
                if (!state.dragging && mood == BorysekMood.IDLE) {
                    val idleFor = clockMs - lastTouchMs
                    val next = when {
                        idleFor > 26000L && Random.nextFloat() < 0.6f -> BorysekMood.SLEEPY
                        marketBias > 0.8f && Random.nextFloat() < 0.5f -> BorysekMood.EXCITED
                        marketBias < -0.8f && Random.nextFloat() < 0.5f -> BorysekMood.GRUMPY
                        else -> listOf(
                            BorysekMood.CURIOUS, BorysekMood.HAPPY, BorysekMood.THINK,
                            BorysekMood.SLEEPY, BorysekMood.EXCITED, BorysekMood.GRUMPY, BorysekMood.SAD
                        ).random()
                    }
                    mood = next
                    bubble = borysekBubble(next, fallbackSymbols.randomOrNull() ?: "rynek", marketBias)
                }
            }
        }

        var handledWalk by remember { mutableIntStateOf(state.walkRequest) }
        LaunchedEffect(state.walkRequest) {
            if (state.walkRequest != handledWalk) {
                handledWalk = state.walkRequest
                lastTouchMs = clockMs
                if (!state.dragging) walkSomewhere()
            }
        }

        var handledReset by remember { mutableIntStateOf(state.resetRequest) }
        LaunchedEffect(state.resetRequest) {
            if (state.resetRequest != handledReset) {
                handledReset = state.resetRequest
                lastTouchMs = clockMs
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

        // Kolejne dotkniecia byczka pokazuja rozne emocje
        val tapSequence = remember(marketBias) {
            listOf(
                BorysekMood.THINK,
                if (marketBias >= 0f) BorysekMood.EXCITED else BorysekMood.GRUMPY,
                BorysekMood.CURIOUS,
                if (marketBias >= 0f) BorysekMood.HAPPY else BorysekMood.SAD
            )
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                .size(MASCOT_W, MASCOT_H)
                // Nasłuch kursora ograniczony do samej maskotki. Pełnoekranowy
                // pointerInput zasłaniał przyciski i pola formularzy pod spodem.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            when (event.type) {
                                PointerEventType.Move -> cursorPosition = event.changes.firstOrNull()?.position
                                PointerEventType.Exit -> cursorPosition = null
                                else -> Unit
                            }
                        }
                    }
                }
                .pointerInput(maxL, maxT, marketBias) {
                    var dragDxAcc = 0f
                    detectDragGestures(
                        onDragStart = {
                            state.dragging = true
                            dragDxAcc = 0f
                            lastTouchMs = clockMs
                            mood = BorysekMood.DRAG
                            bubble = borysekBubble(BorysekMood.DRAG, "", marketBias)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragDxAcc += dragAmount.x
                            if (abs(dragDxAcc) > 18f) {
                                faceLeft = dragDxAcc < 0f
                                dragDxAcc = 0f
                            }
                            pos = Offset(
                                (pos.x + dragAmount.x).coerceIn(0f, maxL),
                                (pos.y + dragAmount.y).coerceIn(0f, maxT)
                            )
                        },
                        onDragEnd = { endDrag(true) },
                        onDragCancel = { endDrag(false) }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        if (!state.dragging) {
                            // Odpięcie czatu Boryska: klikniecie otwiera rozmowę (onTap)
                            // i pokazuje kolejna emocje byczka.
                            onTap()
                            lastTouchMs = clockMs
                            val sym = fallbackSymbols.randomOrNull() ?: "rynek"
                            val next = tapSequence[tapStep % tapSequence.size]
                            tapStep += 1
                            mood = next
                            bubble = borysekBubble(next, sym, marketBias)
                        }
                    })
                }
        ) {
            // Dymek nad maskotka; przy gornej krawedzi ekranu ląduje pod nia, zeby sie nie ucial
            bubble?.let { txt ->
                val accent = moodColor(mood)
                val nearTop = pos.y < with(density) { 26.dp.toPx() }
                Box(
                    modifier = Modifier
                        .align(if (nearTop) Alignment.BottomCenter else Alignment.TopCenter)
                        .offset(y = if (nearTop) 18.dp else (-22).dp)
                        .background(Color(0xFF0F0F13), RoundedCornerShape(99.dp))
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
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
                    modifier = Modifier.size(MASCOT_W, 108.dp)
                ) {
                    val target = cursorPosition
                    val gaze = if (target == null) Offset.Zero else {
                        val centerX = mwPx * 0.5f
                        val centerY = with(density) { 47.dp.toPx() }
                        Offset(
                            x = ((target.x - centerX) / (mwPx * 0.55f)).coerceIn(-1f, 1f) * 3.3f,
                            y = ((target.y - centerY) / (mhPx * 0.7f)).coerceIn(-1f, 1f) * 2.7f
                        )
                    }
                    drawBull(clockMs, mood, faceLeft, landMs, gaze)
                }
                Box(
                    modifier = Modifier
                        .background(Color(0xFF0F0F13), RoundedCornerShape(99.dp))
                        .border(1.dp, moodColor(mood).copy(alpha = 0.45f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 8.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = mood.label,
                        color = moodColor(mood),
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

private fun DrawScope.curve(x1: Float, y1: Float, cx: Float, cy: Float, x2: Float, y2: Float): Path =
    Path().apply {
        moveTo(x1, y1)
        quadraticBezierTo(cx, cy, x2, y2)
    }

private fun DrawScope.drawBull(
    clockMs: Long,
    mood: BorysekMood,
    faceLeft: Boolean,
    landMs: Long,
    cursorGaze: Offset
) {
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

    fun sparkle(cx: Float, cy: Float, r: Float, color: Color, alpha: Float) {
        if (alpha <= 0.02f) return
        val c = color.copy(alpha = alpha.coerceIn(0f, 1f))
        drawLine(c, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(c, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 1.8f, cap = StrokeCap.Round)
        val soft = c.copy(alpha = c.alpha * 0.6f)
        drawLine(soft, Offset(cx - r * 0.55f, cy - r * 0.55f), Offset(cx + r * 0.55f, cy + r * 0.55f), strokeWidth = 1.1f, cap = StrokeCap.Round)
        drawLine(soft, Offset(cx - r * 0.55f, cy + r * 0.55f), Offset(cx + r * 0.55f, cy - r * 0.55f), strokeWidth = 1.1f, cap = StrokeCap.Round)
        drawCircle(c, radius = r * 0.22f, center = Offset(cx, cy))
    }

    fun arrow(cx: Float, cy: Float, up: Boolean, color: Color, alpha: Float, sz: Float = 4.5f) {
        if (alpha <= 0.02f) return
        val dir = if (up) -1f else 1f
        val tipY = cy + dir * sz
        val col = color.copy(alpha = alpha.coerceIn(0f, 1f))
        drawLine(col, Offset(cx, cy - dir * sz * 0.8f), Offset(cx, tipY), strokeWidth = 2f, cap = StrokeCap.Round)
        strokePath(
            Path().apply {
                moveTo(cx - sz * 0.8f, cy + dir * sz * 0.1f)
                lineTo(cx, tipY)
                lineTo(cx + sz * 0.8f, cy + dir * sz * 0.1f)
            },
            col, 2f
        )
    }

    fun sparkles(points: List<Triple<Float, Float, Float>>, color: Color, size: Float, speed: Float) {
        points.forEach { (x, y, ph) ->
            val a = abs(sin(twoPi * (t * speed + ph)))
            sparkle(x, y, size + 2f * a, color, 0.3f + 0.7f * a)
        }
    }

    fun driftingArrows(up: Boolean, color: Color, period: Float, baseY: Float, travel: Float, alpha: Float = 0.95f, sz: Float = 4.2f) {
        for (i in 0..1) {
            val p = ((t / period) + i * 0.5f).mod(1f)
            val y = if (up) baseY - travel * p else baseY + travel * p
            arrow(118f + i * 12f, y, up = up, color = color, alpha = (1f - p) * alpha, sz = sz)
        }
    }

    fun drawLeg(x: Float, angle: Float) {
        rotate(degrees = angle, pivot = Offset(x + 7f, 115f)) {
            val size = Size(14f, 17f)
            drawRoundRect(fur, Offset(x, 114f), size, CornerRadius(7f, 7f))
            drawRoundRect(red, Offset(x, 114f), size, CornerRadius(7f, 7f), style = Stroke(1.1f))
            drawRoundRect(furDark, Offset(x + 1f, 126f), Size(12f, 6f), CornerRadius(2.5f, 2.5f))
            drawRoundRect(redB, Offset(x + 1f, 126f), Size(12f, 6f), CornerRadius(2.5f, 2.5f), style = Stroke(1f))
        }
    }

    fun drawEar(cx: Float, angle: Float) {
        rotate(degrees = angle, pivot = Offset(cx, 46f)) {
            oval(fur, cx, 46f, 12f, 6.5f, red, 1.3f)
            oval(Color(0xFF5C202C), cx, 46f, 7f, 3.2f)
        }
    }

    fun drawBrow(cx: Float, dir: Float, angle: Float, dy: Float) {
        translate(left = 0f, top = dy) {
            rotate(degrees = angle, pivot = Offset(cx, 44f)) {
                strokePath(curve(cx + dir * 8f, 46f, cx, 41.5f, cx - dir * 7f, 45f), light, 2.1f)
            }
        }
    }

    val wSin = osc(t / 0.44f)
    val dSin = osc(t / 0.85f)
    val bounce = maxOf(0f, osc(t / 0.34f))
    val slow = osc(t / 2.4f)

    // Wspolny "podskok" dla wesolych/energicznych emocji
    val lift = when (mood) {
        BorysekMood.HAPPY -> maxOf(0f, osc(t / 0.52f))
        BorysekMood.EXCITED -> bounce
        BorysekMood.WALK -> maxOf(0f, osc(t / 0.22f))
        else -> 0f
    }

    val legL = when (mood) {
        BorysekMood.DRAG -> -24f + 52f * osc(t / 0.4f)
        BorysekMood.WALK -> -24f + 48f * wSin
        BorysekMood.HAPPY, BorysekMood.EXCITED -> -9f - 8f * lift
        BorysekMood.SLEEPY -> 4f + 3f * slow
        else -> 0f
    }
    val legR = when (mood) {
        BorysekMood.DRAG -> 24f - 50f * osc(t / 0.36f)
        BorysekMood.WALK -> 24f - 48f * wSin
        BorysekMood.HAPPY, BorysekMood.EXCITED -> 9f + 8f * lift
        BorysekMood.SLEEPY -> -4f - 3f * slow
        else -> 0f
    }
    val armWave = when (mood) {
        BorysekMood.DRAG -> -42f + 36f * osc(t / 0.28f)
        BorysekMood.WALK -> 22f - 46f * wSin
        BorysekMood.THINK -> 36f + 4f * osc(t / 1.8f)
        BorysekMood.CURIOUS -> -22f + 6f * osc(t / 1.2f)
        BorysekMood.HAPPY -> -34f + 42f * osc(t / 0.52f)
        BorysekMood.EXCITED -> -64f + 26f * osc(t / 0.34f)
        BorysekMood.GRUMPY -> 14f + 2.5f * osc(t / 0.16f)
        BorysekMood.SCAN -> -16f + 5f * osc(t / 0.9f)
        BorysekMood.SAD, BorysekMood.SLEEPY -> 26f + 2.5f * slow
        else -> 4f * osc(t / 3.2f)
    }
    val armHold = when (mood) {
        BorysekMood.DRAG -> -24f + 40f * osc(t / 0.32f)
        BorysekMood.WALK -> -18f + 34f * wSin
        BorysekMood.SCAN -> -10f + 4f * osc(t / 0.9f)
        BorysekMood.THINK -> -6f + 3f * osc(t / 2f)
        BorysekMood.HAPPY -> 10f + 16f * osc(t / 0.52f)
        BorysekMood.EXCITED -> -40f + 20f * osc(t / 0.34f)
        BorysekMood.GRUMPY -> 8f + 2f * osc(t / 0.18f)
        BorysekMood.SAD, BorysekMood.SLEEPY -> 13f + 2f * slow
        else -> -3f * osc(t / 3.4f)
    }
    val headRot = when (mood) {
        BorysekMood.THINK -> 5.5f + 2.5f * osc(t / 1.6f)
        BorysekMood.CURIOUS -> 12.5f + 2.5f * osc(t / 1.1f)
        BorysekMood.SCAN -> 0.5f + 5.5f * osc(t / 1.6f)
        BorysekMood.DRAG -> 2f * dSin
        BorysekMood.WALK -> 2f * wSin
        BorysekMood.HAPPY -> 2f * osc(t / 0.52f)
        BorysekMood.EXCITED -> 3f * osc(t / 0.34f)
        BorysekMood.GRUMPY -> -2f + 1.6f * osc(t / 0.16f)
        BorysekMood.SAD, BorysekMood.SLEEPY -> 9f + 2f * slow
        else -> 2.5f * osc(t / 4.8f)
    }
    val tailWag = when (mood) {
        BorysekMood.DRAG -> 20f * osc(t / 0.26f)
        BorysekMood.WALK -> 16f * osc(t / 0.52f)
        BorysekMood.HAPPY -> 22f * osc(t / 0.32f)
        BorysekMood.EXCITED -> 26f * osc(t / 0.2f)
        BorysekMood.GRUMPY -> 6f * osc(t / 0.12f)
        BorysekMood.SAD, BorysekMood.SLEEPY -> 4.5f * osc(t / 2.5f)
        else -> 16f * osc(t / 1.8f)
    }
    val hop = when (mood) {
        BorysekMood.HAPPY -> -15f * lift
        BorysekMood.EXCITED -> -17f * lift
        BorysekMood.WALK -> -4f * lift
        BorysekMood.SLEEPY -> 2f * slow
        else -> 0f
    }
    val levY = if (mood == BorysekMood.DRAG) -12f - 5f * dSin else 0f
    val levRot = if (mood == BorysekMood.DRAG) 5f * dSin else 0f

    val shadowSx = when (mood) {
        BorysekMood.DRAG -> 0.5f
        BorysekMood.WALK -> 0.95f + 0.1f * wSin
        BorysekMood.HAPPY, BorysekMood.EXCITED -> 0.85f + 0.18f * lift
        BorysekMood.SLEEPY -> 1.04f + 0.03f * slow
        else -> 0.97f + 0.04f * osc(t / 3f)
    }
    val shadowAlpha = when (mood) {
        BorysekMood.DRAG -> 0.18f
        BorysekMood.HAPPY, BorysekMood.EXCITED -> 0.35f
        BorysekMood.SLEEPY -> 0.42f
        else -> 0.5f
    }

    // Sprezynowane "galaretowanie" po wyladowaniu
    val landAge = if (landMs > 0L) (clockMs - landMs) / 1000f else 10f
    val jelly = if (landAge in 0f..0.6f) {
        (1f - landAge / 0.6f) * 0.16f * sin(twoPi * landAge / 0.24f)
    } else 0f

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
                    scale(1f + jelly, 1f - jelly, pivot = Offset(74f, 112f)) {

                        // Smugi pedu podczas przeciagania
                        if (mood == BorysekMood.DRAG) {
                            val streakA = 0.35f + 0.25f * osc(t / 0.3f)
                            drawLine(Color.White.copy(alpha = streakA), Offset(22f, 72f + 5f * dSin), Offset(4f, 64f + 5f * dSin), strokeWidth = 2f, cap = StrokeCap.Round)
                            drawLine(Color.White.copy(alpha = streakA * 0.8f), Offset(20f, 98f + 4f * dSin), Offset(3f, 92f + 4f * dSin), strokeWidth = 2f, cap = StrokeCap.Round)
                        }

                        // Ogon
                        rotate(degrees = tailWag, pivot = Offset(54f, 112f)) {
                            strokePath(curve(53f, 111f, 34f, 108f, 32f, 95f), Color(0xFF221D26), 5f)
                            val tip = Path().apply {
                                moveTo(32f, 97f)
                                quadraticBezierTo(23f, 89f, 31f, 82f)
                                quadraticBezierTo(38f, 89f, 36f, 96f)
                                close()
                            }
                            fillAndStroke(tip, redB, Color(0xFF7F1D1D), 1f)
                        }

                        // Cialo z oddechem / pochyleniem w spacerze
                        val bodyRot = when (mood) {
                            BorysekMood.WALK -> 3f * wSin
                            BorysekMood.GRUMPY -> 1.4f * osc(t / 0.14f)
                            else -> 0f
                        }
                        val breathe = when (mood) {
                            BorysekMood.IDLE -> 0.025f * osc(t / 3f)
                            BorysekMood.SLEEPY -> 0.05f * slow
                            else -> 0f
                        }
                        rotate(degrees = bodyRot, pivot = Offset(74f, 106f)) {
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
                                    strokePath(
                                        Path().apply {
                                            moveTo(26f, 60f)
                                            quadraticBezierTo(28f, 57f, 30f, 61f)
                                            moveTo(31f, 59f)
                                            quadraticBezierTo(33f, 56f, 35f, 61f)
                                        },
                                        light, 1.2f
                                    )
                                }

                                // Nozki
                                drawLeg(57f, legL)
                                drawLeg(78f, legR)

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
                                val bear = mood == BorysekMood.GRUMPY || mood == BorysekMood.SAD
                                val badgeLine = if (bear) {
                                    Path().apply {
                                        moveTo(68f, 96f); lineTo(72f, 100f); lineTo(75f, 98.5f); lineTo(80f, 103.5f)
                                    }
                                } else {
                                    Path().apply {
                                        moveTo(68f, 103f); lineTo(72f, 99f); lineTo(75f, 101.5f); lineTo(80f, 96f)
                                    }
                                }
                                strokePath(badgeLine, if (bear) redB else green, 2.1f)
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
                            BorysekMood.EXCITED -> -5f * lift
                            BorysekMood.GRUMPY -> 2f * maxOf(0f, osc(t / 0.5f))
                            BorysekMood.SAD -> 3f
                            BorysekMood.SLEEPY -> 4f
                            else -> 2f * osc(t / 2.8f)
                        }
                        val holoRot = when (mood) {
                            BorysekMood.SAD -> -8f
                            BorysekMood.SLEEPY -> 10f
                            else -> 2.5f * osc(t / 2.8f)
                        }
                        translate(left = holoDx, top = holoDy) {
                            rotate(degrees = holoRot, pivot = Offset(124f, 70f)) {
                                val holoTop = Offset(106f, 54f)
                                val holoSize = Size(38f, 32f)
                                drawRoundRect(Color(0x33EF233C), holoTop, holoSize, CornerRadius(6f, 6f))
                                drawRoundRect(redB, holoTop, holoSize, CornerRadius(6f, 6f), style = Stroke(1.5f))
                                val bear = mood == BorysekMood.GRUMPY || mood == BorysekMood.SAD
                                val bars = if (bear) {
                                    listOf(
                                        Triple(112f, 62f, 8f) to redB, Triple(119f, 66f, 12f) to redB,
                                        Triple(126f, 70f, 14f) to Color(0xFFF87171), Triple(133f, 74f, 18f) to Color(0xFFF87171)
                                    )
                                } else {
                                    listOf(
                                        Triple(112f, 74f, 8f) to Color(0xD9EF233C), Triple(119f, 70f, 12f) to green,
                                        Triple(126f, 66f, 16f) to green, Triple(133f, 62f, 20f) to greenL
                                    )
                                }
                                bars.forEach { (bar, color) ->
                                    drawRoundRect(color, Offset(bar.first, bar.second), Size(4f, bar.third), CornerRadius(1f, 1f))
                                }
                                val trend = if (bear) {
                                    Path().apply {
                                        moveTo(111f, 74f); lineTo(120f, 80f); lineTo(126f, 79f); lineTo(137f, 90f)
                                    }
                                } else {
                                    Path().apply {
                                        moveTo(111f, 75f); lineTo(120f, 69f); lineTo(126f, 70f); lineTo(137f, 59f)
                                    }
                                }
                                strokePath(trend, if (bear) Color(0xFFF87171) else greenL, 2f)
                            }
                        }

                        // Glowa z mimika
                        rotate(degrees = headRot, pivot = Offset(74f, 74f)) {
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

                            // Uszy (opadaja przy smutku, drgaja)
                            val earDroop = when (mood) {
                                BorysekMood.SAD -> 28f
                                BorysekMood.SLEEPY -> 18f
                                BorysekMood.GRUMPY -> 8f
                                BorysekMood.CURIOUS -> -8f
                                BorysekMood.EXCITED -> -10f
                                else -> 0f
                            }
                            val earTwitch = maxOf(0f, osc(t / 2.7f)).let { it * it * it } * 14f
                            drawEar(42f, -14f + earDroop - earTwitch)
                            drawEar(106f, 14f - earDroop + earTwitch)

                            // Glowa i czub
                            oval(fur, 74f, 55f, 31f, 26f, redB, 1.8f)
                            val fastTuft = mood == BorysekMood.EXCITED || mood == BorysekMood.GRUMPY
                            rotate(degrees = (if (fastTuft) 8f else 6f) * osc(t / if (fastTuft) 0.34f else 3.2f), pivot = Offset(74f, 30f)) {
                                val tuft = Path().apply {
                                    moveTo(64f, 31f)
                                    quadraticBezierTo(68f, 20f, 75f, 26f)
                                    quadraticBezierTo(81f, 19f, 84f, 31f)
                                    quadraticBezierTo(79f, 29f, 74f, 35f)
                                    quadraticBezierTo(69f, 29f, 64f, 31f)
                                    close()
                                }
                                fillAndStroke(tuft, furTuft, if (mood == BorysekMood.GRUMPY) redB else red, 1f)
                            }

                            // Brwi
                            val browL: Pair<Float, Float>
                            val browR: Pair<Float, Float>
                            when (mood) {
                                BorysekMood.DRAG -> { browL = -14f to -4f; browR = 14f to -4f }
                                BorysekMood.THINK -> { browL = 12f to 1.5f; browR = -10f to -3.5f }
                                BorysekMood.CURIOUS -> { browL = -12f to -4f; browR = 10f to 0f }
                                BorysekMood.SCAN -> { browL = 7f to 1f; browR = -7f to 1f }
                                BorysekMood.HAPPY -> { browL = -8f to -3.5f; browR = 8f to -3.5f }
                                BorysekMood.EXCITED -> { browL = -10f to -5f; browR = 10f to -5f }
                                BorysekMood.GRUMPY -> { browL = 24f to 3f; browR = -24f to 3f }
                                BorysekMood.SAD -> { browL = -18f to 1.5f; browR = 18f to 1.5f }
                                BorysekMood.SLEEPY -> { browL = 2f to 3f; browR = -2f to 3f }
                                else -> { browL = 0f to 0f; browR = 0f to 0f }
                            }
                            drawBrow(60f, -1f, browL.first, browL.second)
                            drawBrow(88f, 1f, browR.first, browR.second)

                            // Oczy z emocjami
                            val eyeStyle = when (mood) {
                                BorysekMood.HAPPY -> EyeStyle.HAPPY_ARC
                                BorysekMood.SLEEPY -> EyeStyle.SLEEPY_ARC
                                else -> EyeStyle.OPEN
                            }
                            val eyeScale = when (mood) {
                                BorysekMood.EXCITED, BorysekMood.DRAG -> 1.12f
                                BorysekMood.CURIOUS -> 1.1f
                                else -> 1f
                            }
                            val pupilScale = when (mood) {
                                BorysekMood.GRUMPY -> 0.7f
                                BorysekMood.DRAG -> 0.72f
                                BorysekMood.EXCITED, BorysekMood.SCAN -> 0.85f
                                BorysekMood.SAD -> 0.9f
                                else -> 1f
                            }
                            val eyeIris = when (mood) {
                                BorysekMood.GRUMPY -> Color(0xFFC81E2B)
                                BorysekMood.EXCITED, BorysekMood.SCAN -> Color(0xFF14532D)
                                else -> Color(0xFF2C1620)
                            }
                            val blink = when {
                                eyeStyle != EyeStyle.OPEN -> 1f
                                t % 3.7f > 3.58f -> 0.12f
                                else -> 1f
                            }
                            val moodLookX = when (mood) {
                                BorysekMood.WALK -> 1.8f
                                BorysekMood.SCAN -> 1.0f + 1.4f * osc(t / 1.6f)
                                BorysekMood.CURIOUS -> 2.2f * osc(t / 1.1f)
                                BorysekMood.THINK -> 1.4f
                                BorysekMood.SAD -> -0.6f
                                BorysekMood.DRAG -> 1.2f * dSin
                                else -> 0f
                            }
                            val moodLookY = when (mood) {
                                BorysekMood.THINK -> -1.8f
                                BorysekMood.SLEEPY -> 1.0f
                                BorysekMood.SAD -> 1.8f
                                BorysekMood.SCAN -> 0.8f
                                BorysekMood.EXCITED -> -0.6f
                                BorysekMood.DRAG -> -1.0f
                                else -> 0f
                            }
                            val lookX = (moodLookX + cursorGaze.x) * if (faceLeft) -1f else 1f
                            val lookY = moodLookY + cursorGaze.y

                            // Oczy: 60 = lewe (dir -1), 88 = prawe (dir +1)
                            val eyeCenters = listOf(60f to -1f, 88f to 1f)
                            eyeCenters.forEach { (cx, _) ->
                                when (eyeStyle) {
                                    EyeStyle.HAPPY_ARC -> strokePath(curve(cx - 7.5f, 59f, cx, 48f, cx + 7.5f, 59f), light, 2.8f)
                                    EyeStyle.SLEEPY_ARC -> strokePath(curve(cx - 6.5f, 55f, cx, 62f, cx + 6.5f, 55f), light, 2.4f)
                                    EyeStyle.OPEN -> scale(eyeScale, eyeScale * blink, pivot = Offset(cx, 55f)) {
                                        oval(ink, cx, 55f, 7.2f, 7.8f, light, 1.1f)
                                        oval(eyeIris, cx + lookX, 55.5f + lookY, 4.6f * pupilScale, 4.6f * pupilScale)
                                        oval(Color.White, cx + lookX - 2.2f, 52.6f + lookY, 2.2f, 2.2f)
                                        oval(Color.White.copy(alpha = 0.85f), cx + lookX + 2.2f, 57.6f + lookY, 1.1f, 1.1f)
                                    }
                                }
                            }

                            // Dodatki na oczach: powieki, gwiazdki, lza
                            eyeCenters.forEach { (cx, dir) ->
                                when (mood) {
                                    BorysekMood.GRUMPY -> drawLine(light, Offset(cx + dir * 8f, 47.5f), Offset(cx - dir * 8f, 50f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                                    BorysekMood.SAD -> drawLine(light, Offset(cx + dir * 7.5f, 48f), Offset(cx - dir * 7.5f, 50.5f), strokeWidth = 2.2f, cap = StrokeCap.Round)
                                    BorysekMood.EXCITED -> {
                                        drawLine(Color(0xFFFDE047), Offset(cx - 3f, 53f), Offset(cx + 3f, 53f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                                        drawLine(Color(0xFFFDE047), Offset(cx, 50f), Offset(cx, 56f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                                    }
                                    else -> Unit
                                }
                            }
                            if (mood == BorysekMood.SAD) {
                                val tearCycle = t % 1.9f
                                if (tearCycle < 1.2f) {
                                    val p = tearCycle / 1.2f
                                    val ta = (1f - p) * 0.95f
                                    oval(
                                        Color(0xFF60A5FA).copy(alpha = ta), 52f, 61f + 14f * p, 2.4f, 3.4f,
                                        Color(0xFF93C5FD).copy(alpha = ta), 0.8f
                                    )
                                }
                            }

                            // Rumience
                            val cheekAlpha = when (mood) {
                                BorysekMood.HAPPY, BorysekMood.EXCITED -> 0.95f
                                BorysekMood.DRAG, BorysekMood.CURIOUS, BorysekMood.GRUMPY -> 0.75f
                                BorysekMood.SAD, BorysekMood.SLEEPY -> 0.45f
                                else -> 0.55f
                            }
                            oval(Color(0x73EF233C).copy(alpha = cheekAlpha), 50f, 64f, 5.2f, 3.2f)
                            oval(Color(0x73EF233C).copy(alpha = cheekAlpha), 98f, 64f, 5.2f, 3.2f)

                            // Pyszczek
                            oval(belly, 74f, 66f, 14.5f, 9f, red, 1.2f)
                            oval(furDark, 68.5f, 63.5f, 2.1f, 2.6f)
                            oval(furDark, 79.5f, 63.5f, 2.1f, 2.6f)

                            // Para z nozdrzy przy zlosci
                            if (mood == BorysekMood.GRUMPY) {
                                val steamP = (t % 0.9f) / 0.9f
                                val steamAlpha = (1f - steamP) * 0.8f
                                for (side in listOf(-1f, 1f)) {
                                    drawCircle(
                                        Color(0xFFE5E3EC).copy(alpha = steamAlpha),
                                        radius = 2f + 3.5f * steamP,
                                        center = Offset(74f + side * (9f + 6f * steamP), 64f - 7f * steamP)
                                    )
                                }
                            }

                            // Pyszczek: usta
                            when (mood) {
                                BorysekMood.DRAG, BorysekMood.CURIOUS, BorysekMood.SLEEPY -> {
                                    val sleepy = mood == BorysekMood.SLEEPY
                                    val pulse = 1f + 0.12f * osc(t / if (sleepy) 2.4f else 0.45f)
                                    oval(
                                        Color(0xFF6B0F18), 74f, 72f,
                                        (if (sleepy) 2.8f else 3.4f) * pulse,
                                        (if (sleepy) 3.3f else 4f) * pulse,
                                        redB, 0.9f
                                    )
                                }
                                BorysekMood.EXCITED -> {
                                    val open = 0.85f + 0.25f * bounce
                                    oval(Color(0xFF6B0F18), 74f, 73f, 8.2f * open, 6.2f * open, redB, 1f)
                                    oval(Color(0xFFFF5C72), 74f, 76f, 4.6f * open, 2.4f * open)
                                }
                                BorysekMood.HAPPY -> {
                                    val p = Path().apply {
                                        moveTo(65f, 70f)
                                        quadraticBezierTo(74f, 81f, 83f, 70f)
                                        quadraticBezierTo(74f, 73f, 65f, 70f)
                                        close()
                                    }
                                    fillAndStroke(p, Color(0xFF8B101B), redB, 0.7f)
                                    oval(Color(0xFFFF5C72), 74f, 74.4f, 4.8f, 2.3f)
                                }
                                BorysekMood.GRUMPY -> {
                                    val teethTop = Offset(67f, 69.5f)
                                    val teethSize = Size(14f, 5.6f)
                                    drawRoundRect(Color(0xFFE5E3EC), teethTop, teethSize, CornerRadius(2f, 2f))
                                    drawRoundRect(redB, teethTop, teethSize, CornerRadius(2f, 2f), style = Stroke(1f))
                                    drawLine(furDark, Offset(71.7f, 70f), Offset(71.7f, 74.6f), strokeWidth = 0.9f)
                                    drawLine(furDark, Offset(76.3f, 70f), Offset(76.3f, 74.6f), strokeWidth = 0.9f)
                                }
                                BorysekMood.SAD -> strokePath(curve(67.5f, 74.5f, 74f, 67.5f, 80.5f, 74.5f), furDark, 2.2f)
                                BorysekMood.THINK, BorysekMood.SCAN -> strokePath(curve(68f, 72.5f, 74f, 70.5f, 80f, 72f), furDark, 2f)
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

        // Efekty nad glowa i przy hologramie
        when (mood) {
            BorysekMood.THINK -> {
                val dots = listOf(Triple(98f, 20f, 3f), Triple(107f, 14f, 4f), Triple(118f, 8f, 5f))
                dots.forEachIndexed { i, (dx, dy, radius) ->
                    val phase = (t / 1.2f) - i * 0.2f
                    val bounceD = -4f * maxOf(0f, sin(twoPi * phase))
                    drawCircle(
                        Color(0xFFF59E0B).copy(alpha = 0.35f + 0.65f * (1f - phase.mod(1f))),
                        radius, Offset(dx, dy + bounceD)
                    )
                }
            }
            BorysekMood.CURIOUS -> {
                val pop = 1f + 0.08f * osc(t)
                drawCircle(Color(0xFF15151B), 11f * pop, Offset(112f, 16f))
                drawCircle(Color(0xFFF59E0B), 11f * pop, Offset(112f, 16f), style = Stroke(1.8f))
                strokePath(
                    Path().apply {
                        moveTo(108f, 12.5f)
                        quadraticBezierTo(112f, 8.5f, 116f, 12.5f)
                        quadraticBezierTo(117f, 15f, 112f, 17.5f)
                        lineTo(112f, 19f)
                    },
                    Color(0xFFFDE68A), 2.2f
                )
                drawCircle(Color(0xFFFDE68A), 1.5f, Offset(112f, 22.5f))
            }
            BorysekMood.EXCITED -> {
                sparkles(listOf(Triple(40f, 18f, 0f), Triple(112f, 9f, 0.35f), Triple(132f, 30f, 0.7f)), Color(0xFFFDE047), 5.5f, 0.9f)
                driftingArrows(up = true, color = greenL, period = 0.9f, baseY = 46f, travel = 22f)
            }
            BorysekMood.GRUMPY -> {
                val a = 7f * (1f + 0.15f * osc(t / 0.24f))
                val ax = 114f
                val ay = 17f
                // Znaczek zlosci (cztery wygiecia)
                strokePath(curve(ax - a, ay - 3f, ax - a, ay - a, ax - 3f, ay - a), redB, 2.4f)
                strokePath(curve(ax + 3f, ay - a, ax + a, ay - a, ax + a, ay - 3f), redB, 2.4f)
                strokePath(curve(ax + a, ay + 3f, ax + a, ay + a, ax + 3f, ay + a), redB, 2.4f)
                strokePath(curve(ax - 3f, ay + a, ax - a, ay + a, ax - a, ay + 3f), redB, 2.4f)
                driftingArrows(up = false, color = Color(0xFFF87171), period = 1f, baseY = 34f, travel = 16f)
            }
            BorysekMood.SAD -> driftingArrows(up = false, color = Color(0xFF60A5FA), period = 1.6f, baseY = 36f, travel = 14f, alpha = 0.8f, sz = 3.8f)
            BorysekMood.SLEEPY -> {
                val zs = listOf(Triple(104f, 26f, 0f), Triple(114f, 16f, 0.33f), Triple(126f, 5f, 0.66f))
                zs.forEach { (zx, zy, ph) ->
                    val p = ((t / 2.6f) + ph).mod(1f)
                    val sz = 2.4f + 2.6f * p
                    val cx = zx + 3f * sin(twoPi * p)
                    val cy = zy - 5f * p
                    val col = Color(0xFFA5B4FC).copy(alpha = (1f - p) * 0.95f)
                    drawLine(col, Offset(cx - sz, cy - sz), Offset(cx + sz, cy - sz), strokeWidth = 2.1f, cap = StrokeCap.Round)
                    drawLine(col, Offset(cx + sz, cy - sz), Offset(cx - sz, cy + sz), strokeWidth = 2.1f, cap = StrokeCap.Round)
                    drawLine(col, Offset(cx - sz, cy + sz), Offset(cx + sz, cy + sz), strokeWidth = 2.1f, cap = StrokeCap.Round)
                }
            }
            BorysekMood.HAPPY -> sparkles(listOf(Triple(42f, 16f, 0f), Triple(110f, 10f, 0.5f)), Color(0xFF4ADE80), 5f, 1.1f)
            else -> Unit
        }
    }
}
