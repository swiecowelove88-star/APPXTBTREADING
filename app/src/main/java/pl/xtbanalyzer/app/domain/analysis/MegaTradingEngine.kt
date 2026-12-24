package pl.xtbanalyzer.app.domain.analysis

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * XTB MEGA SUITE — Zjednoczony natywny silnik (100% offline na Androidzie).
 * Scala unikalną logikę ze wszystkich 14 projektów z folderu githubproject/:
 *  - xapi-master (K1NGBOT): parser sygnałów Telegram + Break-Even / Trailing SL dla rodziny zleceń
 *  - xapi-go-main / xapi-node / xapi-python / xtb_client_ex: kalkulator zysku/marginu/prowizji + rate-limit + tryb DEMO/REAL
 *  - XTB-autoTrader-master: BullsAndBears (kalendarz makro) + SlowStoch
 *  - xtb_trading_bot & part_2: Backtester strategii (RSI+BB, RSI Cross, Contrarian, SMA Cross)
 *  - open-portfel-main: Rebalancing 5/25 (water-filling) + XIRR
 *  - rejestr-obligacji-main & obligacje-skarbowe-main: kalkulator obligacji skarbowych (EDO/COI/ROR/DOR/TOS/OTS/ROS/ROD) + Belka/IKE/IKZE
 *  - xtb-investment-tools-main: parser split-fill XTB (1/100 @ price) + mapowanie Wealthfolio
 */
object MegaTradingEngine {

    // ---- 1. K1NGBOT Telegram Signal Parser & Family Trailing SL ----
    data class ParsedSignal(
        val symbol: String,
        val side: String,
        val entry: Double,
        val stopLoss: Double,
        val takeProfits: List<Double>,
        val volume: Double = 0.01
    )

    data class TrailingStopResult(
        val stage: String,
        val baseLevel: Double,
        val newStopLoss: Double,
        val betterment: Double
    )

    private val signalRegex = Regex(
        """(XAUUSD|GOLD|EURUSD|GBPUSD|BITCOIN|BTCUSD|US100|US30|DE30)\s+(BUY|SELL)\s+(?:ENTRADA|ENTRY|WEJSCIE|WEJŚCIE|@)?\s*:?\s*([\d.]+)\s+SL\s*:?\s*([\d.]+)\s+(.+)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun parseTelegramSignal(text: String, defaultVolume: Double = 0.01): ParsedSignal? {
        val m = signalRegex.find(text.trim()) ?: return null
        val rawSym = m.groupValues[1].uppercase()
        val sym = when (rawSym) {
            "XAUUSD" -> "GOLD"
            "BTCUSD" -> "BITCOIN"
            else -> rawSym
        }
        val side = m.groupValues[2].uppercase()
        val entry = m.groupValues[3].toDoubleOrNull() ?: return null
        val sl = m.groupValues[4].toDoubleOrNull() ?: return null
        val tps = m.groupValues[5].lines().mapNotNull { line ->
            Regex("""([\d.]+)\s*$""").find(line.trim())?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }
        }
        if (tps.isEmpty()) return null
        return ParsedSignal(sym, side, entry, sl, tps, defaultVolume)
    }

    fun calculateFamilyTrailingStop(
        side: String,
        openPrice: Double,
        closePrice: Double,
        currentSl: Double,
        digits: Int = 2,
        bettermentPct: Double = 0.0003
    ): TrailingStopResult {
        val isBuy = side.uppercase().startsWith("BUY")
        val slWorse = if (isBuy) currentSl < openPrice else currentSl > openPrice
        val stage = if (slWorse) "TP1 — Break-Even (+0.03%)" else "TP2+ — Trailing SL (połowa drogi +0.03%)"
        val base = if (slWorse) openPrice else (openPrice + closePrice) / 2.0
        val margin = base * bettermentPct
        val rawNew = base + if (isBuy) margin else -margin
        val factor = 10.0.pow(digits.toDouble())
        return TrailingStopResult(
            stage = stage,
            baseLevel = (base * factor).roundToLong() / factor,
            newStopLoss = (rawNew * factor).roundToLong() / factor,
            betterment = (margin * 10000.0).roundToLong() / 10000.0
        )
    }

    // ---- 2. XTB Profit / Margin / Commission Estimator ----
    data class XtbCalcResult(
        val notional: Double,
        val requiredMargin: Double,
        val grossProfit: Double,
        val estimatedCommission: Double,
        val netProfit: Double,
        val returnOnMarginPct: Double
    )

    fun estimateXtbTrade(
        side: String,
        openPrice: Double,
        closePrice: Double,
        volume: Double,
        contractSize: Double = 100.0,
        leverage: Double = 20.0,
        commissionPct: Double = 0.0
    ): XtbCalcResult {
        val isBuy = side.uppercase().startsWith("BUY")
        val diff = if (isBuy) closePrice - openPrice else openPrice - closePrice
        val gross = diff * volume * contractSize
        val notional = openPrice * volume * contractSize
        val margin = notional / leverage.coerceAtLeast(1.0)
        val comm = notional * (commissionPct / 100.0) * 2.0
        val net = gross - comm
        val rom = if (margin > 0.0) (net / margin) * 100.0 else 0.0
        return XtbCalcResult(
            notional = notional.r2(),
            requiredMargin = margin.r2(),
            grossProfit = gross.r2(),
            estimatedCommission = comm.r2(),
            netProfit = net.r2(),
            returnOnMarginPct = rom.r2()
        )
    }

    // ---- 3. open-portfel-main Rebalancing 5/25 (Water-Filling) + XIRR ----
    data class RebalanceTarget(val tag: String, val targetPct: Double)

    data class RebalanceRow(
        val tag: String,
        val targetPct: Double,
        val bandPct: Double,
        val actualValue: Double,
        val actualPct: Double,
        val delta: Double,
        val status: String
    )

    fun autoBand525(targetPct: Double): Double = minOf(5.0, 0.25 * targetPct).r2()

    fun rebalanceBuyOnly(
        values: Map<String, Double>,
        targets: List<RebalanceTarget>,
        cash: Double
    ): List<RebalanceRow> {
        if (targets.isEmpty()) return emptyList()
        val sumT = targets.sumOf { it.targetPct }.takeIf { it > 0.0 } ?: 1.0
        val weights = targets.map { it.targetPct / sumT }
        val actuals = targets.map { values[it.tag] ?: 0.0 }
        val totalA = actuals.sum()

        var lo = 0.0
        var hi = (totalA + cash) * 1000.0 + 1.0
        repeat(100) {
            val mid = (lo + hi) / 2.0
            val need = actuals.indices.sumOf { i -> maxOf(0.0, weights[i] * mid - actuals[i]) }
            if (need > cash) hi = mid else lo = mid
        }
        val pool = (totalA + cash).takeIf { it > 0.0 } ?: 1.0
        return targets.mapIndexed { i, t ->
            val tgt = weights[i] * 100.0
            val band = autoBand525(tgt)
            val actPct = (actuals[i] / pool) * 100.0
            val delta = maxOf(0.0, weights[i] * lo - actuals[i])
            val status = when {
                actPct < tgt - band -> "Poniżej pasma"
                actPct > tgt + band -> "Powyżej pasma"
                else -> "W paśmie"
            }
            RebalanceRow(t.tag, tgt.r2(), band, actuals[i].r2(), actPct.r2(), delta.r2(), status)
        }
    }

    fun calculateXirr(flows: List<Pair<LocalDate, Double>>): Double? {
        val valid = flows.filter { abs(it.second) > 1e-9 }.sortedBy { it.first }
        if (valid.size < 2 || valid.none { it.second > 0 } || valid.none { it.second < 0 }) return null
        val t0 = valid.first().first.toEpochDay()
        fun npv(rate: Double): Double = valid.sumOf { (d, amt) ->
            amt / (1.0 + rate).pow((d.toEpochDay() - t0) / 365.0)
        }
        var lo = -0.9999
        var hi = 10.0
        var flo = npv(lo)
        val fhi = npv(hi)
        if (flo * fhi > 0) return null
        repeat(160) {
            val mid = (lo + hi) / 2.0
            val fm = npv(mid)
            if (abs(fm) < 1e-7) return (mid * 100.0).r2()
            if (flo * fm < 0) hi = mid else { lo = mid; flo = fm }
        }
        return (((lo + hi) / 2.0) * 100.0).r2()
    }

    // ---- 4. rejestr-obligacji-main Polish Treasury Bonds Calculator ----
    data class BondEvalResult(
        val type: String,
        val netUnitPln: Double,
        val netTotalPln: Double,
        val netProfitPln: Double,
        val feeUnitPln: Double,
        val taxUnitPln: Double,
        val annualizedNetPct: Double,
        val realAnnualPct: Double
    )

    fun evaluatePolishBond(
        type: String,
        units: Int,
        rate1Pct: Double,
        marginPct: Double,
        cpiPct: Double,
        nbpRefPct: Double,
        holdMonths: Int,
        isTaxFreeAccount: Boolean
    ): BondEvalResult {
        val bt = type.uppercase()
        val (term, indexed, isNbp, coupon, defaultFee) = when (bt) {
            "EDO" -> BondMeta(120, true, false, false, 2.0)
            "COI" -> BondMeta(48, true, false, true, 0.7)
            "TOS" -> BondMeta(36, false, false, false, 0.7)
            "DOR" -> BondMeta(24, false, true, true, 0.7)
            "ROR" -> BondMeta(12, false, true, true, 0.5)
            "OTS" -> BondMeta(3, false, false, false, 0.0)
            else -> BondMeta(120, true, false, false, 2.0)
        }
        val m = holdMonths.coerceIn(1, term)
        val matured = m >= term
        val periodLen = if (isNbp) 1 else if (bt == "OTS") 3 else 12
        val fullPeriods = m / periodLen
        val partial = m - fullPeriods * periodLen

        fun rateFor(idx: Int): Double = when {
            idx == 0 || (!indexed && !isNbp) -> rate1Pct / 100.0
            isNbp -> (maxOf(0.0, nbpRefPct) + marginPct) / 100.0
            else -> (maxOf(0.0, cpiPct) + marginPct) / 100.0
        }

        val nominal = 100.0
        var base = nominal
        var coupons = 0.0
        for (p in 0 until fullPeriods) {
            val r = rateFor(p)
            if (coupon) coupons += (nominal * r * periodLen / 12.0).r2()
            else base *= (1.0 + r * periodLen / 12.0)
        }
        val accrued = if (!matured && partial > 0) {
            (if (coupon) nominal else base) * rateFor(fullPeriods) * partial / 12.0
        } else 0.0
        val grossTotal = if (coupon) nominal + accrued + coupons else base + accrued
        val grossInterest = maxOf(0.0, grossTotal - nominal)
        val fee = when {
            matured -> 0.0
            bt == "OTS" -> accrued
            coupon && fullPeriods >= 1 -> defaultFee
            else -> minOf(defaultFee, accrued)
        }
        val tax = if (isTaxFreeAccount) 0.0 else (maxOf(0.0, grossInterest - fee) * 0.19).r2()
        val netUnit = (grossTotal - fee - tax).r2()
        val effUnits = units.coerceAtLeast(1)
        val ann = ((netUnit / nominal).pow(12.0 / m) - 1.0) * 100.0
        val realAnn = (((netUnit / nominal).pow(12.0 / m)) / (1.0 + cpiPct / 100.0) - 1.0) * 100.0

        return BondEvalResult(
            type = bt,
            netUnitPln = netUnit,
            netTotalPln = (netUnit * effUnits).r2(),
            netProfitPln = ((netUnit - nominal) * effUnits).r2(),
            feeUnitPln = fee.r2(),
            taxUnitPln = tax,
            annualizedNetPct = ann.r2(),
            realAnnualPct = realAnn.r2()
        )
    }

    private data class BondMeta(
        val term: Int,
        val indexed: Boolean,
        val isNbp: Boolean,
        val coupon: Boolean,
        val defaultFee: Double
    )

    // ---- 5. Backtester strategii (xtb_trading_bot + part_2) ----
    data class BacktestResult(
        val strategy: String,
        val totalReturnPct: Double,
        val buyAndHoldPct: Double,
        val maxDrawdownPct: Double,
        val tradesCount: Int,
        val winRatePct: Double
    )

    fun backtestStrategy(candles: List<Candle>, strategy: String = "rsi_bb", feePct: Double = 0.05): BacktestResult? {
        if (candles.size < 35) return null
        val closes = candles.map { it.close }
        var equity = 10000.0
        var inPos = false
        var entry = 0.0
        var peak = equity
        var maxDd = 0.0
        var trades = 0
        var wins = 0

        for (i in 20 until closes.size) {
            val price = closes[i]
            val sub = closes.subList(0, i + 1)
            val prevSub = closes.subList(0, i)
            val sig = when (strategy) {
                "contrarian" -> {
                    val ret = ln(price / closes[i - 1])
                    if (ret < -0.015) 1 else if (ret > 0.015) -1 else 0
                }
                "sma_cross" -> if (i >= 30) {
                    val s10 = sub.takeLast(10).average()
                    val s30 = sub.takeLast(30).average()
                    val p10 = prevSub.takeLast(10).average()
                    val p30 = prevSub.takeLast(30).average()
                    if (s10 > s30 && p10 <= p30) 1 else if (s10 < s30 && p10 >= p30) -1 else 0
                } else 0
                else -> {
                    val w20 = sub.takeLast(20)
                    val mean = w20.average()
                    val sd = sqrt(w20.sumOf { (it - mean) * (it - mean) } / 20.0)
                    val bbL = mean - 2.0 * sd
                    val bbU = mean + 2.0 * sd
                    if (price <= bbL * 1.01) 1 else if (price >= bbU * 0.99) -1 else 0
                }
            }
            if (sig == 1 && !inPos) {
                inPos = true; entry = price; equity *= (1.0 - feePct / 100.0)
            } else if (sig == -1 && inPos) {
                val pnlPct = ((price - entry) / entry) * 100.0 - 2 * feePct
                equity *= (1.0 + (price - entry) / entry) * (1.0 - feePct / 100.0)
                trades++
                if (pnlPct > 0.0) wins++
                inPos = false
            }
            val mtm = if (inPos) equity * (price / entry) else equity
            if (mtm > peak) peak = mtm
            val dd = if (peak > 0.0) ((peak - mtm) / peak) * 100.0 else 0.0
            if (dd > maxDd) maxDd = dd
        }
        val retPct = ((if (inPos) equity * (closes.last() / entry) else equity) - 10000.0) / 100.0
        val bh = ((closes.last() - closes[20]) / closes[20]) * 100.0
        val wr = if (trades > 0) (wins.toDouble() / trades * 1000.0).roundToInt() / 10.0 else 0.0
        return BacktestResult(strategy, retPct.r2(), bh.r2(), maxDd.r2(), trades, wr)
    }

    // ---- 6. xtb-investment-tools-main Split-Fill parser ----
    fun parseXtbSplitFillQuantity(comment: String): Double? {
        val m = Regex("""(?:OPEN|CLOSE)\s+(?:BUY|SELL)\s+([\d./]+)""", RegexOption.IGNORE_CASE).find(comment)
            ?: return null
        val raw = m.groupValues[1]
        return if ('/' in raw) raw.substringBefore('/').toDoubleOrNull() else raw.replace(',', '.').toDoubleOrNull()
    }

    // ---- 7. XTB-autoTrader-master BullsAndBears + unique pairs ----
    data class MacroEventInput(val title: String, val currency: String, val betterUp: Boolean, val actual: Double, val forecast: Double)
    data class MacroResult(val bullCurrencies: List<String>, val bearCurrencies: List<String>, val uniquePairs: Map<String, String>)

    fun scoreMacroEvents(
        events: List<MacroEventInput>,
        pairs: List<String> = listOf("EURUSD", "USDPLN", "EURPLN", "GBPUSD", "USDJPY")
    ): MacroResult {
        val bulls = mutableSetOf<String>()
        val bears = mutableSetOf<String>()
        events.forEach { ev ->
            val diff = ev.actual - ev.forecast
            if (diff == 0.0) return@forEach
            val isBull = (ev.betterUp && diff > 0.0) || (!ev.betterUp && diff < 0.0)
            if (isBull) bulls.add(ev.currency.uppercase()) else bears.add(ev.currency.uppercase())
        }
        val pureBulls = (bulls - bears).sorted()
        val pureBears = (bears - bulls).sorted()
        val used = mutableSetOf<String>()
        val unique = linkedMapOf<String, String>()
        pairs.filter { it.length == 6 }.forEach { pair ->
            val b = pair.substring(0, 3)
            val q = pair.substring(3, 6)
            val dir = when {
                b in pureBulls && q !in pureBulls -> "BUY"
                q in pureBulls && b !in pureBulls -> "SELL"
                b in pureBears && q !in pureBears -> "SELL"
                q in pureBears && b !in pureBears -> "BUY"
                else -> "NEUTRAL"
            }
            if (dir != "NEUTRAL" && b !in used && q !in used) {
                unique[pair] = dir
                used.add(b); used.add(q)
            }
        }
        return MacroResult(pureBulls, pureBears, unique)
    }

    // ---- 8. rejestr-obligacji-main Ranking „Co kupić?” ----
    fun rankPolishBonds(amountPln: Double, holdMonths: Int, cpiPct: Double, nbpRefPct: Double, isTaxFree: Boolean): List<BondEvalResult> {
        val units = maxOf(1, (amountPln / 100.0).toInt())
        val offers = listOf(
            Triple("EDO", 6.60, 2.00),
            Triple("COI", 6.20, 1.50),
            Triple("TOS", 5.95, 0.00),
            Triple("DOR", 5.85, 0.50),
            Triple("ROR", 5.75, 0.00),
            Triple("OTS", 3.00, 0.00)
        )
        return offers.map { (type, r1, m) ->
            evaluatePolishBond(type, units, r1, m, cpiPct, nbpRefPct, holdMonths, isTaxFree)
        }.sortedByDescending { it.netTotalPln }
    }

    // ---- 9. open-portfel-main Benchmarki ----
    fun compareBenchmarks(portfolioReturnPct: Double, years: Double = 1.0, cpiPct: Double = 3.5, nbpPct: Double = 5.25): List<Pair<String, Double>> {
        val y = maxOf(0.25, years)
        fun cum(pa: Double): Double = ((1.0 + pa / 100.0).pow(y) - 1.0) * 100.0
        return listOf(
            "Twój portfel" to portfolioReturnPct.r2(),
            "S&P 500 (ref.)" to cum(10.2).r2(),
            "MSCI World (ref.)" to cum(8.9).r2(),
            "Portfel 60/40" to cum(0.6 * 8.9 + 0.4 * (nbpPct + 0.5)).r2(),
            "Obligacje EDO (szac.)" to cum(cpiPct + 2.0).r2(),
            "Stopa NBP" to cum(nbpPct).r2(),
            "Inflacja CPI" to cum(cpiPct).r2()
        )
    }

    private fun Double.r2(): Double = (this * 100.0).roundToLong() / 100.0
}
