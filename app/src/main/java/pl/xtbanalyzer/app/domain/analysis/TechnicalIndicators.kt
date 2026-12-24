package pl.xtbanalyzer.app.domain.analysis

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class Candle(
    val date: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long = 0L
)

data class TechnicalSnapshot(
    val lastClose: Double,
    val rsi14: Double?,
    val sma20: Double?,
    val sma50: Double?,
    val macd: Double?,
    val macdSignal: Double?,
    val bbUpper: Double?,
    val bbLower: Double?,
    val atr14: Double,
    val atrPercent: Double,
    val support20: Double,
    val resistance20: Double,
    val confluenceScore: Int,
    val trendLabel: String,
    val signals: List<String>
)

data class PositionSizingResult(
    val maxLossAmount: Double,
    val potentialProfitAmount: Double,
    val riskRewardRatio: Double,
    val breakEvenWinRatePercent: Double,
    val suggestedUnits: Double,
    val positionValue: Double,
    val requiredMargin: Double
)

/**
 * Czysto kotlinowy silnik wskaźników technicznych i kalkulatora ryzyka pozycji.
 */
object TechnicalIndicators {

    fun calculate(candles: List<Candle>): TechnicalSnapshot? {
        if (candles.size < 20) return null
        val closes = candles.map { it.close }
        val highs = candles.map { it.high }
        val lows = candles.map { it.low }

        val sma20 = smaLast(closes, 20)
        val sma50 = smaLast(closes, 50)
        val rsi14 = rsiLast(closes, 14)

        val ema12 = emaSeries(closes, 12)
        val ema26 = emaSeries(closes, 26)
        val macdPairs = closes.indices.mapNotNull { idx ->
            val a = ema12[idx]
            val b = ema26[idx]
            if (a != null && b != null) a - b else null
        }
        val macdLast = macdPairs.lastOrNull()
        val macdSignal = if (macdPairs.size >= 9) emaSeries(macdPairs, 9).lastOrNull() else null

        val last20 = closes.takeLast(20)
        val mean20 = last20.average()
        val sd20 = sqrt(last20.sumOf { (it - mean20) * (it - mean20) } / 20.0)
        val bbUpper = mean20 + 2.0 * sd20
        val bbLower = mean20 - 2.0 * sd20

        val trs = (1 until candles.size).map { i ->
            maxOf(
                highs[i] - lows[i],
                abs(highs[i] - closes[i - 1]),
                abs(lows[i] - closes[i - 1])
            )
        }
        val atr14 = if (trs.isNotEmpty()) trs.takeLast(14).average() else 0.0
        val lastClose = closes.last()
        val atrPct = if (lastClose > 0.0) (atr14 / lastClose) * 100.0 else 0.0

        val support20 = lows.takeLast(20).minOrNull() ?: lastClose
        val resistance20 = highs.takeLast(20).maxOrNull() ?: lastClose

        var score = 50
        val signals = mutableListOf<String>()

        if (sma20 != null) {
            if (lastClose > sma20) {
                score += 8; signals.add("Cena powyżej SMA-20 (krótkoterminowa siła)")
            } else {
                score -= 8; signals.add("Cena poniżej SMA-20 (presja podażowa)")
            }
        }
        if (sma50 != null) {
            if (lastClose > sma50) {
                score += 9; signals.add("Cena powyżej SMA-50 (trend średnioterminowy wzrostowy)")
            } else {
                score -= 9; signals.add("Cena poniżej SMA-50 (trend średnioterminowy słabszy)")
            }
        }
        if (rsi14 != null) {
            when {
                rsi14 < 32.0 -> { score += 10; signals.add("RSI-14 = ${"%.1f".format(rsi14)} (wyprzedanie)") }
                rsi14 > 70.0 -> { score -= 10; signals.add("RSI-14 = ${"%.1f".format(rsi14)} (wykupienie)") }
                rsi14 >= 50.0 -> { score += 5; signals.add("RSI-14 = ${"%.1f".format(rsi14)} (momentum dodatnie)") }
                else -> { score -= 5; signals.add("RSI-14 = ${"%.1f".format(rsi14)} (momentum ujemne)") }
            }
        }
        if (macdLast != null && macdSignal != null) {
            if (macdLast > macdSignal) {
                score += 8; signals.add("MACD powyżej linii sygnału")
            } else {
                score -= 8; signals.add("MACD poniżej linii sygnału")
            }
        }

        val finalScore = score.coerceIn(12, 88)
        val trend = when {
            finalScore >= 60 -> "Wzrostowy"
            finalScore <= 40 -> "Spadkowy"
            else -> "Boczny / Mieszany"
        }

        return TechnicalSnapshot(
            lastClose = lastClose.round2(),
            rsi14 = rsi14?.round2(),
            sma20 = sma20?.round2(),
            sma50 = sma50?.round2(),
            macd = macdLast?.round2(),
            macdSignal = macdSignal?.round2(),
            bbUpper = bbUpper.round2(),
            bbLower = bbLower.round2(),
            atr14 = atr14.round2(),
            atrPercent = atrPct.round2(),
            support20 = support20.round2(),
            resistance20 = resistance20.round2(),
            confluenceScore = finalScore,
            trendLabel = trend,
            signals = signals
        )
    }

    fun calculatePositionSize(
        capital: Double,
        riskPercent: Double,
        entryPrice: Double,
        stopLossPrice: Double,
        takeProfitPrice: Double,
        isLong: Boolean,
        leverage: Double = 1.0
    ): PositionSizingResult? {
        if (capital <= 0.0 || riskPercent <= 0.0 || entryPrice <= 0.0) return null
        val slDistance = if (isLong) entryPrice - stopLossPrice else stopLossPrice - entryPrice
        val tpDistance = if (isLong) takeProfitPrice - entryPrice else entryPrice - takeProfitPrice
        if (slDistance <= 0.0 || tpDistance <= 0.0) return null

        val maxLoss = capital * (riskPercent / 100.0)
        val units = maxLoss / slDistance
        val posValue = units * entryPrice
        val effLev = leverage.coerceIn(1.0, 30.0)
        val margin = posValue / effLev
        val reward = units * tpDistance
        val rr = tpDistance / slDistance
        val breakEven = (1.0 / (1.0 + rr)) * 100.0

        return PositionSizingResult(
            maxLossAmount = maxLoss.round2(),
            potentialProfitAmount = reward.round2(),
            riskRewardRatio = rr.round2(),
            breakEvenWinRatePercent = (breakEven * 10.0).roundToInt() / 10.0,
            suggestedUnits = (units * 1000.0).roundToLong() / 1000.0,
            positionValue = posValue.round2(),
            requiredMargin = margin.round2()
        )
    }

    private fun smaLast(values: List<Double>, period: Int): Double? =
        if (values.size < period) null else values.takeLast(period).average()

    private fun emaSeries(values: List<Double>, period: Int): List<Double?> {
        val res = MutableList<Double?>(values.size) { null }
        if (values.size < period || period <= 0) return res
        val k = 2.0 / (period + 1)
        var prev = values.take(period).average()
        res[period - 1] = prev
        for (i in period until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
            res[i] = prev
        }
        return res
    }

    private fun rsiLast(closes: List<Double>, period: Int): Double? {
        if (closes.size <= period) return null
        val gains = mutableListOf<Double>()
        val losses = mutableListOf<Double>()
        for (i in 1 until closes.size) {
            val diff = closes[i] - closes[i - 1]
            gains.add(if (diff > 0) diff else 0.0)
            losses.add(if (diff < 0) -diff else 0.0)
        }
        var avgG = gains.take(period).average()
        var avgL = losses.take(period).average()
        for (i in period until gains.size) {
            avgG = (avgG * (period - 1) + gains[i]) / period
            avgL = (avgL * (period - 1) + losses[i]) / period
        }
        return if (avgL == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgG / avgL))
    }

    private fun Double.round2(): Double = (this * 100.0).roundToLong() / 100.0
}
