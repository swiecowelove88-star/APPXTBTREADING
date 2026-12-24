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
    ): List<RebalanceRow> = rebalancePortfolio(values, targets, cash, mode = "buy", minTrade = 0.0)

    fun rebalancePortfolio(
        values: Map<String, Double>,
        targets: List<RebalanceTarget>,
        cash: Double,
        mode: String = "buy",
        minTrade: Double = 0.0
    ): List<RebalanceRow> {
        if (targets.isEmpty()) return emptyList()
        val sumT = targets.sumOf { it.targetPct }.takeIf { it > 0.0 } ?: 1.0
        val weights = targets.map { it.targetPct / sumT }
        val actuals = targets.map { values[it.tag] ?: 0.0 }
        val totalA = actuals.sum()
        val skip = mutableSetOf<Int>()

        fun solve(): List<Double> = when (mode.lowercase()) {
            "full" -> {
                val targetTotal = totalA + cash
                targets.indices.map { i -> if (i in skip) 0.0 else weights[i] * targetTotal - actuals[i] }
            }
            "sell" -> {
                var lo = 0.0
                var hi = totalA * 1000.0 + 1.0
                repeat(100) {
                    val mid = (lo + hi) / 2.0
                    val excess = actuals.indices.sumOf { i -> if (i in skip) 0.0 else maxOf(0.0, actuals[i] - weights[i] * mid) }
                    if (excess > cash) lo = mid else hi = mid
                }
                targets.indices.map { i -> if (i in skip) 0.0 else -maxOf(0.0, actuals[i] - weights[i] * hi) }
            }
            else -> {
                var lo = 0.0
                var hi = (totalA + cash) * 1000.0 + 1.0
                repeat(100) {
                    val mid = (lo + hi) / 2.0
                    val need = actuals.indices.sumOf { i -> if (i in skip) 0.0 else maxOf(0.0, weights[i] * mid - actuals[i]) }
                    if (need > cash) hi = mid else lo = mid
                }
                targets.indices.map { i -> if (i in skip) 0.0 else maxOf(0.0, weights[i] * lo - actuals[i]) }
            }
        }

        var deltas = solve()
        while (true) {
            var worstIdx = -1
            for (i in deltas.indices) {
                val d = abs(deltas[i])
                if (d >= 0.5 && d < minTrade && (worstIdx < 0 || d < abs(deltas[worstIdx]))) {
                    worstIdx = i
                }
            }
            if (worstIdx < 0) break
            skip.add(worstIdx)
            deltas = solve()
        }

        val pool = (if (mode.lowercase() == "sell") totalA else totalA + cash).takeIf { it > 0.0 } ?: 1.0
        return targets.mapIndexed { i, t ->
            val tgt = weights[i] * 100.0
            val band = autoBand525(tgt)
            val actPct = (actuals[i] / pool) * 100.0
            val status = when {
                actPct < tgt - band -> "Poniżej pasma"
                actPct > tgt + band -> "Powyżej pasma"
                else -> "W paśmie"
            }
            RebalanceRow(t.tag, tgt.r2(), band, actuals[i].r2(), actPct.r2(), deltas[i].r2(), status)
        }
    }

    data class TwrSnapshot(val date: LocalDate, val value: Double, val cashFlow: Double = 0.0)
    data class TwrResult(val totalTwrPct: Double, val annualizedTwrPct: Double)

    fun calculateTwr(snapshots: List<TwrSnapshot>): TwrResult? {
        val sorted = snapshots.sortedBy { it.date }
        if (sorted.size < 2) return null
        var growth = 1.0
        var used = 0
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1].value
            if (prev <= 0.0) continue
            val r = (sorted[i].value - sorted[i].cashFlow) / prev - 1.0
            growth *= (1.0 + r)
            used++
        }
        if (used == 0) return null
        val days = maxOf(1L, sorted.last().date.toEpochDay() - sorted.first().date.toEpochDay())
        val total = (growth - 1.0) * 100.0
        val ann = (growth.pow(365.0 / days.toDouble()) - 1.0) * 100.0
        return TwrResult(total.r2(), ann.r2())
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
        val winRatePct: Double,
        val equityCurve: List<Double> = emptyList()
    )

    private fun rsiSeries(closes: List<Double>, period: Int = 14): List<Double?> {
        val out = MutableList<Double?>(closes.size) { null }
        if (closes.size <= period) return out
        val gains = (1 until closes.size).map { maxOf(0.0, closes[it] - closes[it - 1]) }
        val losses = (1 until closes.size).map { maxOf(0.0, closes[it - 1] - closes[it]) }
        var ag = gains.take(period).average()
        var al = losses.take(period).average()
        out[period] = if (al == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + ag / al)
        for (i in period until gains.size) {
            ag = (ag * (period - 1) + gains[i]) / period
            al = (al * (period - 1) + losses[i]) / period
            out[i + 1] = if (al == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + ag / al)
        }
        return out
    }

    fun backtestStrategy(candles: List<Candle>, strategy: String = "rsi_bb", feePct: Double = 0.05): BacktestResult? {
        if (candles.size < 35) return null
        val closes = candles.map { it.close }
        val rsi = rsiSeries(closes, 14)
        var equity = 10000.0
        var inPos = false
        var entry = 0.0
        var peak = equity
        var maxDd = 0.0
        var trades = 0
        var wins = 0
        val curve = mutableListOf<Double>()

        for (i in 20 until closes.size) {
            val price = closes[i]
            val sub = closes.subList(0, i + 1)
            val prevSub = closes.subList(0, i)
            val sig = when (strategy) {
                "rsi_cross" -> {
                    val curR = rsi[i]
                    val prevR = rsi[i - 1]
                    if (curR != null && prevR != null) {
                        if (curR < 30.0 && prevR >= 30.0) 1 else if (curR > 70.0 && prevR <= 70.0) -1 else 0
                    } else 0
                }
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
            curve.add(mtm.r2())
            if (mtm > peak) peak = mtm
            val dd = if (peak > 0.0) ((peak - mtm) / peak) * 100.0 else 0.0
            if (dd > maxDd) maxDd = dd
        }
        val retPct = ((if (inPos) equity * (closes.last() / entry) else equity) - 10000.0) / 100.0
        val bh = ((closes.last() - closes[20]) / closes[20]) * 100.0
        val wr = if (trades > 0) (wins.toDouble() / trades * 1000.0).roundToInt() / 10.0 else 0.0
        return BacktestResult(strategy, retPct.r2(), bh.r2(), maxDd.r2(), trades, wr, curve)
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

    // ---- 10. Holidays, SlowStoch, Weekly S/R, Bond Swap, ICS, FIFO & CSV Exporters ----
    private val usHolidays = setOf(
        "2025-01-01", "2025-01-20", "2025-02-17", "2025-04-18", "2025-05-26",
        "2025-06-19", "2025-07-04", "2025-09-01", "2025-11-27", "2025-12-25",
        "2026-01-01", "2026-01-19", "2026-02-16", "2026-04-03", "2026-05-25",
        "2026-06-19", "2026-07-03", "2026-09-07", "2026-11-26", "2026-12-25"
    )

    fun isMarketHoliday(date: LocalDate = LocalDate.now()): Pair<Boolean, String> {
        val wknd = date.dayOfWeek.value >= 6
        val hol = date.toString() in usHolidays
        return when {
            wknd -> false to "Weekend"
            hol -> false to "Święto giełdowe USA"
            else -> true to "Dzień sesyjny"
        }
    }

    fun computeSlowStoch(candles: List<Candle>, kPeriod: Int = 14, dPeriod: Int = 3): Pair<Double?, Double?> {
        if (candles.size < kPeriod + dPeriod) return null to null
        val rawK = (kPeriod - 1 until candles.size).map { i ->
            val win = candles.subList(i - kPeriod + 1, i + 1)
            val lo = win.minOf { it.low }
            val hi = win.maxOf { it.high }
            if (hi > lo) ((candles[i].close - lo) / (hi - lo)) * 100.0 else 50.0
        }
        val slowK = (dPeriod - 1 until rawK.size).map { i -> rawK.subList(i - dPeriod + 1, i + 1).average() }
        val slowD = if (slowK.size >= dPeriod) {
            (dPeriod - 1 until slowK.size).map { i -> slowK.subList(i - dPeriod + 1, i + 1).average() }
        } else slowK
        return slowK.last().r2() to slowD.last().r2()
    }

    fun weeklySupportResistance(candles: List<Candle>): Pair<Double?, Double?> {
        if (candles.isEmpty()) return null to null
        val tail = candles.takeLast(minOf(10, candles.size))
        return tail.minOf { it.low }.r2() to tail.maxOf { it.high }.r2()
    }

    data class BondSwapResult(
        val oldNetPln: Double,
        val newNetPln: Double,
        val newUnits: Int,
        val remainderPln: Double,
        val differencePln: Double,
        val verdict: String
    )

    fun compareBondSwap(
        oldType: String, units: Int, oldRate1: Double, oldMargin: Double, oldMonths: Int,
        newType: String, newRate1: Double, newMargin: Double, newMonths: Int,
        cpiPct: Double, nbpRefPct: Double, isTaxFree: Boolean
    ): BondSwapResult {
        val oldRes = evaluatePolishBond(oldType, units, oldRate1, oldMargin, cpiPct, nbpRefPct, oldMonths, isTaxFree)
        val newUnits = maxOf(1, (oldRes.netTotalPln / 100.0).toInt())
        val rem = (oldRes.netTotalPln - newUnits * 100.0).r2()
        val newRes = evaluatePolishBond(newType, newUnits, newRate1, newMargin, cpiPct, nbpRefPct, newMonths, isTaxFree)
        val diff = ((newRes.netTotalPln + rem) - oldRes.netTotalPln).r2()
        val verdict = if (diff > 0.0) "WARTO ROZWAŻYĆ ZAMIANĘ" else "LEPIEJ TRZYMAĆ OBECNĄ SERIĘ"
        return BondSwapResult(oldRes.netTotalPln, newRes.netTotalPln, newUnits, rem, diff, verdict)
    }

    fun generateBondIcs(bonds: List<Triple<String, Int, String>>): String = buildString {
        appendLine("BEGIN:VCALENDAR")
        appendLine("VERSION:2.0")
        appendLine("PRODID:-//XTB Terminal//Obligacje//PL")
        bonds.forEachIndexed { idx, (code, units, maturity) ->
            val dt = maturity.replace("-", "").take(8).padEnd(8, '0')
            appendLine("BEGIN:VEVENT")
            appendLine("UID:xtb-bond-${code.uppercase()}-$idx@local")
            appendLine("DTSTART;VALUE=DATE:$dt")
            appendLine("SUMMARY:Wykup obligacji ${code.uppercase()} ($units szt.)")
            appendLine("DESCRIPTION:Szacowana wartość nominalna: ${units * 100} PLN")
            appendLine("END:VEVENT")
        }
        appendLine("END:VCALENDAR")
    }

    data class XtbOperation(
        val date: String,
        val type: String,
        val ticker: String,
        val comment: String,
        val amount: Double,
        val currency: String = "PLN",
        val price: Double = 0.0,
        val fee: Double = 0.0
    )

    fun classifyXtbOperation(type: String, comment: String = ""): String {
        val text = "$type $comment".lowercase()
        return when {
            "tax" in text || "podatek" in text -> "TAX"
            "dividend" in text || "divident" in text || "dywidend" in text -> "DIVIDEND"
            "interest" in text || "odsetk" in text -> "INTEREST"
            "conversion" in text || "fee" in text || "commission" in text || "prowizj" in text -> "FEE"
            "withdrawal" in text || "wypłata" in text -> "WITHDRAWAL"
            "deposit" in text || "wpłata" in text || "transfer" in text -> "DEPOSIT"
            "open sell" in text || "close sell" in text || "sale" in text || ("sell" in text && "close buy" in text) -> "SELL"
            "purchase" in text || "open buy" in text -> "BUY"
            else -> "OTHER"
        }
    }

    fun parseXtbCsv(csvText: String, defaultCurrency: String = "PLN"): List<XtbOperation> {
        val lines = csvText.removePrefix("\uFEFF").lines().filter { it.isNotBlank() }
        if (lines.size < 2) return emptyList()
        val delim = if (lines.first().count { it == ';' } >= lines.first().count { it == ',' }) ';' else ','
        val headers = lines.first().split(delim).map { it.trim().lowercase().trim('"') }
        fun col(row: List<String>, vararg names: String): String {
            for (n in names) {
                val idx = headers.indexOf(n)
                if (idx in row.indices) return row[idx].trim().trim('"')
            }
            return ""
        }
        fun num(raw: String): Double {
            val s = raw.replace("\u00A0", "").replace(" ", "")
            if (s.isBlank()) return 0.0
            val norm = if (',' in s && '.' in s) {
                if (s.lastIndexOf(',') > s.lastIndexOf('.')) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            } else s.replace(',', '.')
            return norm.toDoubleOrNull() ?: 0.0
        }
        return lines.drop(1).mapNotNull { ln ->
            val r = ln.split(delim)
            val d = col(r, "date", "time", "date/time", "data", "czas").take(10)
            val t = col(r, "type", "typ")
            if (d.isBlank() && t.isBlank()) return@mapNotNull null
            XtbOperation(
                date = d,
                type = t,
                ticker = col(r, "ticker", "symbol", "instrument"),
                comment = col(r, "comment", "komentarz", "opis"),
                amount = num(col(r, "amount", "kwota", "value", "wartość")),
                currency = col(r, "currency", "waluta").ifBlank { defaultCurrency }.uppercase(),
                price = num(col(r, "price", "cena")),
                fee = abs(num(col(r, "fee", "prowizja")))
            )
        }
    }

    private fun parseTradeQtyPrice(comment: String, fallbackVal: Double, fallbackPrice: Double): Pair<Double, Double> {
        val m = Regex("""(?:OPEN|CLOSE)\s+(?:BUY|SELL)\s+([\d./]+)(?:\s*@\s*([\d.,]+))?""", RegexOption.IGNORE_CASE).find(comment)
        if (m != null) {
            val rawQ = m.groupValues[1]
            val q = if ('/' in rawQ) rawQ.substringBefore('/').toDoubleOrNull() ?: 0.0 else rawQ.replace(',', '.').toDoubleOrNull() ?: 0.0
            val p = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: fallbackPrice
            if (q > 0.0) return q to p
        }
        val q = if (fallbackPrice > 0.0) abs(fallbackVal) / fallbackPrice else 0.0
        return q to fallbackPrice
    }

    data class FifoReviewResult(
        val totalRealizedPl: Double?,
        val endingCash: Double?,
        val reconciliationOk: Boolean?,
        val taxDragPct: Double,
        val holdingsSummary: List<String>
    )

    fun fifoPortfolioReview(
        operations: List<XtbOperation>,
        brokerTotalCash: Double? = null,
        anonymize: String = "none"
    ): FifoReviewResult {
        val lots = mutableMapOf<String, MutableList<Pair<Double, Double>>>()
        var realizedTotal = 0.0
        var endingCash = 0.0
        var dividends = 0.0
        var interest = 0.0
        var tax = 0.0

        operations.sortedBy { it.date }.forEach { op ->
            endingCash += op.amount
            val act = classifyXtbOperation(op.type, op.comment)
            val sym = op.ticker.ifBlank { "UNKNOWN" }
            when (act) {
                "DIVIDEND" -> dividends += op.amount
                "INTEREST" -> interest += op.amount
                "TAX" -> tax += abs(op.amount)
                "BUY" -> {
                    val (q, p) = parseTradeQtyPrice(op.comment, op.amount, op.price)
                    if (q > 0.0) lots.getOrPut(sym) { mutableListOf() }.add(q to p)
                }
                "SELL" -> {
                    val (q, p) = parseTradeQtyPrice(op.comment, op.amount, op.price)
                    var rem = q
                    val qLots = lots.getOrPut(sym) { mutableListOf() }
                    while (rem > 1e-9 && qLots.isNotEmpty()) {
                        val (lotQ, lotP) = qLots.first()
                        val take = minOf(rem, lotQ)
                        realizedTotal += take * (p - lotP)
                        rem -= take
                        if (lotQ - take <= 1e-9) qLots.removeAt(0) else qLots[0] = (lotQ - take) to lotP
                    }
                }
            }
        }
        val grossInc = dividends + interest
        val taxDrag = if (grossInc > 0.0) ((tax / grossInc) * 100.0).r2() else 0.0
        val hideMoney = anonymize in setOf("money-only", "relative", "private-holdings")
        val holdings = lots.entries.mapNotNull { (sym, ql) ->
            val sh = ql.sumOf { it.first }
            val cb = ql.sumOf { it.first * it.second }
            if (sh > 1e-9) Triple(sym, sh, cb) else null
        }.sortedByDescending { it.third }.mapIndexed { idx, (sym, sh, cb) ->
            val label = if (anonymize == "private-holdings") "POZYCJA #${idx + 1}" else sym
            when (anonymize) {
                "private-holdings", "relative" -> "$label (szczegóły ukryte)"
                "money-only" -> "$label: ${sh.r2()} szt."
                else -> "$label: ${sh.r2()} szt. | koszt ${cb.r2()}"
            }
        }
        val reconOk = brokerTotalCash?.let { abs(endingCash - it) <= 0.01 }
        return FifoReviewResult(
            totalRealizedPl = if (hideMoney) null else realizedTotal.r2(),
            endingCash = if (hideMoney) null else endingCash.r2(),
            reconciliationOk = reconOk,
            taxDragPct = taxDrag,
            holdingsSummary = holdings
        )
    }

    fun exportWealthfolioCsv(operations: List<XtbOperation>, currency: String = "PLN"): String = buildString {
        appendLine("date,symbol,quantity,activityType,unitPrice,currency,fee,amount")
        operations.forEach { op ->
            val act = classifyXtbOperation(op.type, op.comment)
            if (act == "OTHER") return@forEach
            if (act == "BUY" || act == "SELL") {
                val (q, p) = parseTradeQtyPrice(op.comment, op.amount, op.price)
                appendLine("${op.date},${op.ticker},$q,$act,$p,${op.currency.ifBlank { currency }},${op.fee},")
            } else {
                val sym = if (act == "DIVIDEND" && op.ticker.isNotBlank()) op.ticker else "\$CASH-${op.currency.ifBlank { currency }}"
                appendLine("${op.date},$sym,1,$act,1,${op.currency.ifBlank { currency }},0,${abs(op.amount).r2()}")
            }
        }
    }

    fun exportPortfolioPerformanceCsvs(operations: List<XtbOperation>, currency: String = "PLN"): Pair<String, String> {
        val pBuf = StringBuilder("Date;Type;Shares;Ticker Symbol;Security Name;Value;Fees;Taxes;Securities Account;Cash Account\n")
        val aBuf = StringBuilder("Date;Type;Value;Ticker Symbol;Security Name;Shares;Gross Amount;Currency Gross Amount;Cash Account;Offset Account\n")
        operations.forEach { op ->
            val act = classifyXtbOperation(op.type, op.comment)
            val amt = java.lang.String.format(java.util.Locale.US, "%.2f", abs(op.amount))
            if (act == "BUY" || act == "SELL") {
                val (q, _) = parseTradeQtyPrice(op.comment, op.amount, op.price)
                val typ = if (act == "BUY") "Buy" else "Sell"
                val feeStr = java.lang.String.format(java.util.Locale.US, "%.2f", op.fee)
                pBuf.append("${op.date};$typ;$q;${op.ticker};${op.ticker};$amt;$feeStr;0.00;XTB;XTB ($currency)\n")
            } else {
                val ppType = when (act) {
                    "DEPOSIT" -> "Deposit"
                    "WITHDRAWAL" -> "Removal"
                    "DIVIDEND" -> "Dividend"
                    "INTEREST" -> "Interest"
                    "TAX" -> "Taxes"
                    "FEE" -> "Fees"
                    else -> null
                }
                if (ppType != null) {
                    aBuf.append("${op.date};$ppType;$amt;${op.ticker};${op.ticker};;$amt;${op.currency.ifBlank { currency }};XTB ($currency);\n")
                }
            }
        }
        return pBuf.toString() to aBuf.toString()
    }

    // ---- 11. Full Parity: mBank, Revolut, Auto-CSV, Annual, Bond Schedule, Macro Dict, Family Groups ----
    val countryCurrencies: Map<String, String> = mapOf(
        "EU" to "EUR", "NZ" to "NZD", "AU" to "AUD", "GB" to "GBP", "US" to "USD",
        "FR" to "EUR", "JP" to "JPY", "CN" to "CNY", "DE" to "EUR", "CA" to "CAD",
        "PL" to "PLN", "CH" to "CHF", "ES" to "EUR", "RO" to "RON", "IT" to "EUR"
    )

    val macroDirections: Map<String, String> = mapOf(
        "Non-Farm Employment Change" to "Better Up",
        "NFP USA" to "Better Up",
        "Private Payrolls" to "Better Up",
        "ADP National Employment Report" to "Better Up",
        "Unemployment Rate" to "Better Down",
        "Weekly Jobless Claims" to "Better Down",
        "Jobless Claims Change" to "Better Down",
        "CPI Y/Y" to "Better Up",
        "CPI M/M" to "Better Up",
        "Core CPI Y/Y" to "Better Up",
        "Core CPI M/M" to "Better Up",
        "Consumer Price Index Y/Y" to "Better Up",
        "Harmonised Index of Consumer Prices Y/Y" to "Better Up",
        "PCE Core Y/Y" to "Better Up",
        "GDP Y/Y" to "Better Up",
        "GDP (Annualized)" to "Better Up",
        "Retail Sales M/M" to "Better Up",
        "Interest Rate Decision" to "Better Up",
        "Fed Interest Rate Decision" to "Better Up",
        "Reference Rate" to "Better Up",
        "Deposit Facility Rate" to "Better Up",
        "Official Bank Rate" to "Better Up",
        "Manufacturing PMI" to "Better Up",
        "Services PMI" to "Better Up",
        "ISM Manufacturing Index" to "Better Up",
        "ISM Non-Manufacturing Index" to "Better Up",
        "Ifo Business Climate" to "Better Up",
        "ZEW Economic Sentiment" to "Better Up",
        "Crude Oil Stocks - Weekly Change" to "Better Down",
        "EIA Natural Gas Storage" to "Better Down"
    )

    fun resolveMacroEvent(title: String, country: String, currency: String, betterUp: Boolean?, actual: Double, forecast: Double): MacroEventInput {
        val ccy = currency.ifBlank { countryCurrencies[country.uppercase()].orEmpty() }.uppercase()
        val isUp = betterUp ?: (macroDirections[title] != "Better Down")
        return MacroEventInput(title, ccy, isUp, actual, forecast)
    }

    private fun plNumber(raw: String): Double {
        val s = raw.replace("\u00A0", "").replace(" ", "").trim()
        if (s.isBlank()) return 0.0
        val norm = if (',' in s && '.' in s) {
            if (s.lastIndexOf(',') > s.lastIndexOf('.')) s.replace(".", "").replace(',', '.') else s.replace(",", "")
        } else s.replace(',', '.')
        return norm.toDoubleOrNull() ?: 0.0
    }

    data class BrokerParseResult(val broker: String, val operations: List<XtbOperation>, val warnings: List<String> = emptyList())

    fun parseMbankCsv(csvText: String): BrokerParseResult {
        val lines = csvText.removePrefix("\uFEFF").lines()
        val hdrIdx = lines.indexOfFirst { it.startsWith("Czas transakcji;") }
        if (hdrIdx < 0) return BrokerParseResult("mbank", emptyList(), listOf("Brak nagłówka Czas transakcji;..."))
        val ops = mutableListOf<XtbOperation>()
        val warns = mutableListOf<String>()
        lines.drop(hdrIdx + 1).forEach { ln ->
            if (ln.isBlank()) return@forEach
            val c = ln.split(";")
            if (c.size < 11) return@forEach
            val m = Regex("""^(\d{2})\.(\d{2})\.(\d{4})""").find(c[0].trim())
            if (m == null) { warns.add("Nieczytelna data: ${c[0]}"); return@forEach }
            val dateIso = "${m.groupValues[3]}-${m.groupValues[2]}-${m.groupValues[1]}"
            val papier = c[1].trim()
            val isBuy = c[3].trim().uppercase() == "K"
            val qty = plNumber(c[4])
            val price = plNumber(c[5])
            val fee = plNumber(c[7])
            val value = plNumber(c[9])
            val cur = c[10].trim().ifBlank { c[6].trim().ifBlank { "PLN" } }
            val side = if (isBuy) "BUY" else "SELL"
            ops.add(
                XtbOperation(
                    date = dateIso,
                    type = if (isBuy) "Stock purchase" else "Stock sell",
                    ticker = papier,
                    comment = "OPEN $side $qty @ $price",
                    amount = (if (isBuy) -(value + fee) else (value - fee)).r2(),
                    currency = cur,
                    price = price,
                    fee = fee.r2()
                )
            )
        }
        return BrokerParseResult("mbank", ops, warns)
    }

    fun parseRevolutCsv(csvText: String, defaultCurrency: String = "PLN"): BrokerParseResult {
        val lines = csvText.removePrefix("\uFEFF").lines().filter { it.isNotBlank() }
        if (lines.size < 2) return BrokerParseResult("revolut", emptyList(), listOf("Plik pusty."))
        fun splitLine(ln: String): List<String> {
            val out = mutableListOf<String>()
            val sb = StringBuilder()
            var q = false
            var i = 0
            while (i < ln.length) {
                val ch = ln[i]
                if (ch == '"') {
                    if (q && i + 1 < ln.length && ln[i + 1] == '"') { sb.append('"'); i++ } else q = !q
                } else if (ch == ',' && !q) { out.add(sb.toString().trim()); sb.clear() }
                else sb.append(ch)
                i++
            }
            out.add(sb.toString().trim())
            return out
        }
        fun parseMoney(s: String): Pair<Double, String> {
            val cur = Regex("""\b([A-Z]{3})\b""").find(s)?.groupValues?.get(1)
                ?: when { "zł" in s -> "PLN"; "€" in s -> "EUR"; "$" in s -> "USD"; else -> defaultCurrency }
            return plNumber(Regex("""[^\d.,-]""").replace(s, "")) to cur
        }
        val headers = splitLine(lines.first()).map { it.lowercase() }
        val ops = mutableListOf<XtbOperation>()
        val warns = mutableListOf<String>()
        if ("symbol" in headers && "type" in headers && "quantity" in headers) {
            fun ix(name: String) = headers.indexOf(name)
            lines.drop(1).forEach { ln ->
                val c = splitLine(ln)
                val t = c.getOrElse(ix("type")) { "" }.lowercase()
                if (t != "buy" && t != "sell") { warns.add("Pominięto: $t"); return@forEach }
                val sym = c.getOrElse(ix("symbol")) { "" }
                val qty = abs(plNumber(c.getOrElse(ix("quantity")) { "0" }))
                val (valAmt, cur) = parseMoney(c.getOrElse(ix("value")) { "0" })
                val (feeAmt, _) = parseMoney(c.getOrElse(ix("fees")) { "0" })
                val rawDate = c.getOrElse(ix("date")) { "" }
                val dIso = Regex("""(\d{4}-\d{2}-\d{2})""").find(rawDate)?.groupValues?.get(1) ?: rawDate.take(10)
                val price = if (qty > 0.0) (abs(valAmt) / qty).r2() else 0.0
                val isBuy = t == "buy"
                val cash = (if (isBuy) -(abs(valAmt) + abs(feeAmt)) else (abs(valAmt) - abs(feeAmt))).r2()
                val side = if (isBuy) "BUY" else "SELL"
                ops.add(XtbOperation(dIso, if (isBuy) "Stock purchase" else "Stock sell", sym, "OPEN $side $qty @ $price", cash, cur, price, abs(feeAmt).r2()))
                ops.add(XtbOperation(dIso, if (isBuy) "Deposit" else "Withdrawal", "", "Auto przepływ Revolut", (-cash).r2(), cur))
            }
        } else if ("started date" in headers && "currency" in headers) {
            fun ix(name: String) = headers.indexOf(name)
            lines.drop(1).forEach { ln ->
                val c = splitLine(ln)
                if (c.getOrElse(ix("state")) { "" }.uppercase() != "COMPLETED") return@forEach
                if (c.getOrElse(ix("type")) { "" }.uppercase() != "EXCHANGE") return@forEach
                val sym = c.getOrElse(ix("currency")) { "" }
                val amt = plNumber(c.getOrElse(ix("amount")) { "0" })
                val fiat = abs(plNumber(c.getOrElse(ix("fiat amount")) { "0" }))
                val fee = abs(plNumber(c.getOrElse(ix("fee")) { "0" }))
                val cur = c.getOrElse(ix("base currency")) { defaultCurrency }.ifBlank { defaultCurrency }
                val dIso = c.getOrElse(ix("completed date")) { c.getOrElse(ix("started date")) { "" } }.take(10)
                val qty = abs(amt)
                val price = if (qty > 0.0) (fiat / qty).r2() else 0.0
                val isBuy = amt >= 0.0
                val cash = (if (isBuy) -(fiat + fee) else (fiat - fee)).r2()
                val side = if (isBuy) "BUY" else "SELL"
                ops.add(XtbOperation(dIso, if (isBuy) "Stock purchase" else "Stock sell", sym, "OPEN $side $qty @ $price", cash, cur, price, fee.r2()))
                ops.add(XtbOperation(dIso, if (isBuy) "Deposit" else "Withdrawal", "", "Auto przepływ Revolut", (-cash).r2(), cur))
            }
        }
        return BrokerParseResult("revolut", ops, warns)
    }

    fun parseBrokerCsvAuto(csvText: String, defaultCurrency: String = "PLN"): BrokerParseResult {
        val head = csvText.removePrefix("\uFEFF").take(600).lowercase()
        return when {
            "czas transakcji;" in head || "#nr rachunku mbm" in head -> parseMbankCsv(csvText)
            ("symbol,type,quantity" in head) || ("started date" in head && "fiat amount" in head) -> parseRevolutCsv(csvText, defaultCurrency)
            else -> BrokerParseResult("xtb", parseXtbCsv(csvText, defaultCurrency))
        }
    }

    data class AnnualRow(val year: String, val deposits: Double, val withdrawals: Double, val dividends: Double, val interest: Double, val taxes: Double, val fees: Double, val netIncome: Double)

    fun annualReturnsBreakdown(operations: List<XtbOperation>): List<AnnualRow> {
        val map = sortedMapOf<String, DoubleArray>()
        operations.forEach { op ->
            val y = op.date.take(4)
            if (!Regex("""^\d{4}$""").matches(y)) return@forEach
            val acc = map.getOrPut(y) { DoubleArray(6) } // dep, wd, div, int, tax, fee
            when (classifyXtbOperation(op.type, op.comment)) {
                "DEPOSIT" -> acc[0] += op.amount
                "WITHDRAWAL" -> acc[1] += abs(op.amount)
                "DIVIDEND" -> acc[2] += op.amount
                "INTEREST" -> acc[3] += op.amount
                "TAX" -> acc[4] += abs(op.amount)
                "FEE" -> acc[5] += abs(op.amount)
            }
        }
        return map.map { (y, a) ->
            val net = a[2] + a[3] - a[4] - a[5]
            AnnualRow(y, a[0].r2(), a[1].r2(), a[2].r2(), a[3].r2(), a[4].r2(), a[5].r2(), net.r2())
        }
    }

    fun bondSchedule(
        type: String, units: Int, rate1Pct: Double, marginPct: Double,
        cpiPct: Double, nbpRefPct: Double, isTaxFree: Boolean
    ): List<Pair<Int, BondEvalResult>> {
        val bt = type.uppercase()
        val term = when (bt) {
            "EDO" -> 120; "COI" -> 48; "TOS" -> 36; "DOR" -> 24; "ROR" -> 12; "OTS" -> 3; else -> 120
        }
        val pts = if (term < 12) listOf(term) else (12..term step 12).toList()
        return pts.map { m -> m to evaluatePolishBond(bt, units, rate1Pct, marginPct, cpiPct, nbpRefPct, m, isTaxFree) }
    }

    data class OrderPositionInput(val id: Int, val symbol: String, val side: String, val openPrice: Double, val closePrice: Double, val sl: Double, val volume: Double, val comment: String)
    data class FamilyGroupResult(val familyKey: String, val symbol: String, val side: String, val count: Int, val totalVolume: Double, val nextStage: String, val suggestedSl: Double)

    fun groupOrderFamilies(positions: List<OrderPositionInput>): List<FamilyGroupResult> {
        val grouped = linkedMapOf<String, MutableList<OrderPositionInput>>()
        positions.forEach { p ->
            val k = p.comment.replace(Regex("""[_/\s-]*(TP\d+|PART\d+|#\d+)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                .ifBlank { "${p.symbol.uppercase()}_${p.side.uppercase()}_${p.openPrice}" }
            grouped.getOrPut(k) { mutableListOf() }.add(p)
        }
        return grouped.map { (k, items) ->
            val s = items.first()
            val slRes = calculateFamilyTrailingStop(s.side, s.openPrice, s.closePrice, s.sl)
            FamilyGroupResult(k, s.symbol, s.side, items.size, items.sumOf { it.volume }.r2(), slRes.stage, slRes.newStopLoss)
        }
    }

    // ---- 12. Strategy Comparison (OOS 70/30) & PIT-38 (FIFO PLN, 19% Belka) ----
    data class StrategyComparisonRow(
        val strategy: String,
        val totalReturnPct: Double,
        val buyAndHoldPct: Double,
        val maxDrawdownPct: Double,
        val winRatePct: Double,
        val tradesCount: Int,
        val inSampleReturnPct: Double?,
        val outOfSampleReturnPct: Double?
    )

    fun compareAllStrategies(candles: List<Candle>, feePct: Double = 0.05, oosSplit: Double = 0.7): List<StrategyComparisonRow> {
        if (candles.size < 35) return emptyList()
        val splitIdx = maxOf(35, (candles.size * oosSplit.coerceIn(0.5, 0.85)).toInt())
        val canOos = (candles.size - splitIdx) >= 35
        return listOf("rsi_bb", "rsi_cross", "contrarian", "sma_cross").mapNotNull { st ->
            val full = backtestStrategy(candles, st, feePct) ?: return@mapNotNull null
            val isRet = if (canOos) backtestStrategy(candles.subList(0, splitIdx), st, feePct)?.totalReturnPct else null
            val oosRet = if (canOos) backtestStrategy(candles.subList(splitIdx, candles.size), st, feePct)?.totalReturnPct else null
            StrategyComparisonRow(st, full.totalReturnPct, full.buyAndHoldPct, full.maxDrawdownPct, full.winRatePct, full.tradesCount, isRet, oosRet)
        }.sortedByDescending { it.totalReturnPct }
    }

    data class Pit38Estimate(
        val revenuePln: Double,
        val costPln: Double,
        val incomePln: Double,
        val taxDuePln: Double,
        val dividendsGrossPln: Double,
        val withholdingTaxPln: Double,
        val dividendsTaxDiffPln: Double,
        val closedTradesCount: Int,
        val fallbackFxUsed: List<String>
    )

    fun estimatePit38(operations: List<XtbOperation>, fxRatesToPln: Map<String, Double> = emptyMap()): Pit38Estimate {
        val rates = fxRatesToPln.mapKeys { it.key.uppercase() }
        val fallbackDefaults = mapOf("USD" to 4.0, "EUR" to 4.25, "GBP" to 5.05, "CHF" to 4.55)
        val missingFx = sortedSetOf<String>()
        fun rateFor(ccy: String, dIso: String): Double {
            val c = ccy.ifBlank { "PLN" }.uppercase()
            if (c == "PLN") return 1.0
            val hit = rates["$c:$dIso"] ?: rates[c]
            if (hit != null && hit > 0.0) return hit
            missingFx.add(c)
            return fallbackDefaults[c] ?: 1.0
        }

        val lots = mutableMapOf<String, MutableList<Triple<Double, Double, Double>>>() // qty, unitCostPln, unitFeePln
        var revenue = 0.0
        var cost = 0.0
        var dividends = 0.0
        var withholding = 0.0
        var fees = 0.0
        var closedCount = 0

        operations.sortedBy { it.date }.forEach { op ->
            val act = classifyXtbOperation(op.type, op.comment)
            val dIso = op.date.take(10)
            val fx = rateFor(op.currency, dIso)
            val feePln = abs(op.fee) * fx
            val sym = op.ticker.trim().ifBlank { "UNKNOWN" }
            when (act) {
                "DIVIDEND" -> dividends += op.amount * fx
                "TAX" -> withholding += abs(op.amount) * fx
                "FEE" -> fees += abs(op.amount) * fx
                "BUY" -> {
                    val (qty, px) = parseTradeQtyPrice(op.comment, op.amount, op.price)
                    if (qty > 0.0) {
                        lots.getOrPut(sym) { mutableListOf() }.add(Triple(qty, px * fx, feePln / qty))
                    }
                }
                "SELL" -> {
                    val (qty, px) = parseTradeQtyPrice(op.comment, op.amount, op.price)
                    var rem = qty
                    val qLots = lots[sym] ?: mutableListOf()
                    var tradeCost = 0.0
                    val tradeRev = qty * px * fx
                    while (rem > 1e-9 && qLots.isNotEmpty()) {
                        val lot = qLots.first()
                        val take = minOf(rem, lot.first)
                        tradeCost += take * (lot.second + lot.third)
                        val left = lot.first - take
                        if (left <= 1e-9) qLots.removeAt(0) else qLots[0] = Triple(left, lot.second, lot.third)
                        rem -= take
                    }
                    revenue += tradeRev
                    cost += tradeCost + feePln
                    closedCount++
                }
            }
        }
        val income = revenue - cost - fees
        val taxDue = maxOf(0.0, income * 0.19)
        val divDiff = maxOf(0.0, maxOf(0.0, dividends * 0.19) - withholding)
        return Pit38Estimate(
            revenuePln = revenue.r2(),
            costPln = (cost + fees).r2(),
            incomePln = income.r2(),
            taxDuePln = taxDue.r2(),
            dividendsGrossPln = dividends.r2(),
            withholdingTaxPln = withholding.r2(),
            dividendsTaxDiffPln = divDiff.r2(),
            closedTradesCount = closedCount,
            fallbackFxUsed = missingFx.toList()
        )
    }

    // ---- 13. Technical Patterns: Full PC-Parity Chart Analysis ----
    data class PatternNote(
        val name: String,
        val bias: String,
        val desc: String,
        val type: String = "Formacja",
        val points: List<Pair<Int, Double>> = emptyList()
    )
    data class ChartPatternAnalysis(
        val ema9Series: List<Double?>,
        val ema21Series: List<Double?>,
        val sma20Series: List<Double?>,
        val sma50Series: List<Double?>,
        val bbUpperSeries: List<Double?>,
        val bbLowerSeries: List<Double?>,
        val rsiSeries: List<Double?>,
        val macdHistSeries: List<Double?>,
        val stochKSeries: List<Double?>,
        val stochDSeries: List<Double?>,
        val ema9: Double?,
        val ema21: Double?,
        val stochK: Double?,
        val stochD: Double?,
        val adx14: Double?,
        val plusDI: Double?,
        val minusDI: Double?,
        val bbWidthPct: Double?,
        val bbSqueeze: Boolean,
        val fib236: Double?,
        val fib382: Double?,
        val fib500: Double?,
        val fib618: Double?,
        val fib786: Double?,
        val fibLevels: List<Pair<String, Double>>,
        val srLevels: List<Triple<Double, Int, String>>,
        val candleMarkers: List<Triple<Int, String, String>>,
        val chartPatterns: List<PatternNote>,
        val candlestickPatterns: List<PatternNote>
    )

    private fun smaSeries(values: List<Double>, period: Int): List<Double?> {
        val out = MutableList<Double?>(values.size) { null }
        if (values.size < period) return out
        for (i in period - 1 until values.size) {
            out[i] = values.subList(i - period + 1, i + 1).average()
        }
        return out
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double?> {
        val out = MutableList<Double?>(values.size) { null }
        if (values.size < period) return out
        val k = 2.0 / (period + 1.0)
        var prev = values.subList(0, period).average()
        out[period - 1] = prev
        for (i in period until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
            out[i] = prev
        }
        return out
    }

    fun analyzeChartPatterns(candles: List<Candle>): ChartPatternAnalysis? {
        if (candles.size < 10) return null
        val n = candles.size
        val closes = candles.map { it.close }
        val highs = candles.map { it.high }
        val lows = candles.map { it.low }
        val lastC = closes.last()

        val e9 = emaSeries(closes, 9)
        val e21 = emaSeries(closes, 21)
        val s20 = smaSeries(closes, 20)
        val s50 = smaSeries(closes, 50)
        val rsi = rsiSeries(closes, 14)

        // Bollinger Bands (20, 2)
        val bbU = MutableList<Double?>(n) { null }
        val bbL = MutableList<Double?>(n) { null }
        val bbWidths = mutableListOf<Double>()
        for (i in 19 until n) {
            val seg = closes.subList(i - 19, i + 1)
            val mean = seg.average()
            val sd = sqrt(seg.sumOf { (it - mean) * (it - mean) } / 20.0)
            val u = mean + 2.0 * sd
            val l = mean - 2.0 * sd
            bbU[i] = u
            bbL[i] = l
            if (mean > 0.0) bbWidths.add(((u - l) / mean) * 100.0)
        }
        val bbWidthPct = bbWidths.lastOrNull()?.r2()
        val bbSqueeze = if (bbWidths.size >= 25 && bbWidthPct != null) {
            val sorted = bbWidths.takeLast(40).sorted()
            bbWidthPct <= sorted[(sorted.size * 0.2).toInt().coerceAtLeast(0)]
        } else false

        // MACD Histogram (12, 26, 9)
        val e12 = emaSeries(closes, 12)
        val e26 = emaSeries(closes, 26)
        val macdVals = mutableListOf<Double>()
        val macdIdxs = mutableListOf<Int>()
        for (i in 0 until n) {
            val a = e12[i]; val b = e26[i]
            if (a != null && b != null) { macdVals.add(a - b); macdIdxs.add(i) }
        }
        val macdHist = MutableList<Double?>(n) { null }
        if (macdVals.size >= 9) {
            val sigRaw = emaSeries(macdVals, 9)
            sigRaw.forEachIndexed { k, sv ->
                if (sv != null) macdHist[macdIdxs[k]] = macdVals[k] - sv
            }
        }

        // Slow Stochastic (14, 3, 3)
        val rawK = MutableList<Double?>(n) { null }
        for (i in 13 until n) {
            val lo = lows.subList(i - 13, i + 1).minOrNull() ?: 0.0
            val hi = highs.subList(i - 13, i + 1).maxOrNull() ?: 0.0
            rawK[i] = if (hi > lo) ((closes[i] - lo) / (hi - lo)) * 100.0 else 50.0
        }
        val stK = MutableList<Double?>(n) { null }
        for (i in 15 until n) {
            val w = listOfNotNull(rawK[i - 2], rawK[i - 1], rawK[i])
            if (w.size == 3) stK[i] = w.average()
        }
        val stD = MutableList<Double?>(n) { null }
        for (i in 17 until n) {
            val w = listOfNotNull(stK[i - 2], stK[i - 1], stK[i])
            if (w.size == 3) stD[i] = w.average()
        }

        // ADX-14 (+DI / -DI)
        var adx14: Double? = null
        var plusDI: Double? = null
        var minusDI: Double? = null
        if (n >= 29) {
            val trs = (1 until n).map { i -> maxOf(highs[i] - lows[i], abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1])) }
            val pdm = (1 until n).map { i -> val u = highs[i] - highs[i - 1]; val d = lows[i - 1] - lows[i]; if (u > d && u > 0) u else 0.0 }
            val mdm = (1 until n).map { i -> val u = highs[i] - highs[i - 1]; val d = lows[i - 1] - lows[i]; if (d > u && d > 0) d else 0.0 }
            var atrS = trs.take(14).sum()
            var pS = pdm.take(14).sum()
            var mS = mdm.take(14).sum()
            val dxs = mutableListOf<Triple<Double, Double, Double>>()
            for (i in 14 until trs.size) {
                atrS = atrS - atrS / 14.0 + trs[i]
                pS = pS - pS / 14.0 + pdm[i]
                mS = mS - mS / 14.0 + mdm[i]
                val pdi = if (atrS > 0.0) 100.0 * pS / atrS else 0.0
                val mdi = if (atrS > 0.0) 100.0 * mS / atrS else 0.0
                val dx = if (pdi + mdi > 0.0) 100.0 * abs(pdi - mdi) / (pdi + mdi) else 0.0
                dxs.add(Triple(dx, pdi, mdi))
            }
            if (dxs.isNotEmpty()) {
                var a = dxs.take(14).map { it.first }.average()
                dxs.drop(14).forEach { (dx, _, _) -> a = (a * 13.0 + dx) / 14.0 }
                adx14 = ((a * 10.0).roundToLong() / 10.0)
                plusDI = ((dxs.last().second * 10.0).roundToLong() / 10.0)
                minusDI = ((dxs.last().third * 10.0).roundToLong() / 10.0)
            }
        }

        // Fibonacci Retracement
        val winStart = maxOf(0, n - 120)
        var hiIdx = winStart; var loIdx = winStart
        for (i in winStart until n) {
            if (highs[i] > highs[hiIdx]) hiIdx = i
            if (lows[i] < lows[loIdx]) loIdx = i
        }
        val span = highs[hiIdx] - lows[loIdx]
        val upTrend = loIdx < hiIdx
        fun fibAt(r: Double): Double? = if (span <= 0.0) null else (if (upTrend) highs[hiIdx] - span * r else lows[loIdx] + span * r).r2()
        val fibLevels = listOf(0.0 to "0%", 0.236 to "23.6%", 0.382 to "38.2%", 0.5 to "50%", 0.618 to "61.8%", 0.786 to "78.6%", 1.0 to "100%")
            .mapNotNull { (r, lbl) -> fibAt(r)?.let { lbl to it } }

        // Swing pivots
        val rad = if (n >= 25) 3 else 2
        val pivHi = mutableListOf<Pair<Int, Double>>()
        val pivLo = mutableListOf<Pair<Int, Double>>()
        for (i in rad until n - rad) {
            if ((i - rad..i + rad).all { highs[i] >= highs[it] }) pivHi.add(i to highs[i])
            if ((i - rad..i + rad).all { lows[i] <= lows[it] }) pivLo.add(i to lows[i])
        }

        // Clustered Support / Resistance
        val rawSr = (pivHi.map { it.second } + pivLo.map { it.second }).sorted()
        val clusters = mutableListOf<DoubleArray>() // sum, count, avg
        rawSr.forEach { px ->
            val hit = clusters.firstOrNull { abs(px - it[2]) / maxOf(it[2], 1e-9) <= 0.016 }
            if (hit != null) { hit[0] += px; hit[1] += 1.0; hit[2] = hit[0] / hit[1] }
            else clusters.add(doubleArrayOf(px, 1.0, px))
        }
        val srLevels = clusters.sortedWith(compareByDescending<DoubleArray> { it[1] }.thenBy { abs(it[2] - lastC) })
            .take(5)
            .map { Triple(it[2].r2(), it[1].toInt(), if (it[2] >= lastC) "Opór" else "Wsparcie") }

        val chPats = mutableListOf<PatternNote>()
        if (pivHi.size >= 2) {
            val (i1, p1) = pivHi[pivHi.size - 2]; val (i2, p2) = pivHi.last()
            if (i2 - i1 >= 5 && abs(p1 - p2) / maxOf(p1, p2) <= 0.032) {
                var midIdx = i1
                for (k in i1..i2) if (lows[k] < lows[midIdx]) midIdx = k
                val midLo = lows[midIdx]
                if ((minOf(p1, p2) - midLo) / maxOf(p1, p2) >= 0.03) {
                    chPats.add(PatternNote("Podwójny szczyt (M)", "Niedźwiedzia", "Szczyty ${p1.r2()} / ${p2.r2()}, szyja ${midLo.r2()}", "Odwrócenie", listOf(i1 to p1, midIdx to midLo, i2 to p2)))
                }
            }
        }
        if (pivLo.size >= 2) {
            val (i1, p1) = pivLo[pivLo.size - 2]; val (i2, p2) = pivLo.last()
            if (i2 - i1 >= 5 && abs(p1 - p2) / maxOf(p1, p2) <= 0.032) {
                var midIdx = i1
                for (k in i1..i2) if (highs[k] > highs[midIdx]) midIdx = k
                val midHi = highs[midIdx]
                if ((midHi - maxOf(p1, p2)) / maxOf(midHi, 1e-9) >= 0.03) {
                    chPats.add(PatternNote("Podwójne dno (W)", "Bycza", "Dołki ${p1.r2()} / ${p2.r2()}, szyja ${midHi.r2()}", "Odwrócenie", listOf(i1 to p1, midIdx to midHi, i2 to p2)))
                }
            }
        }
        if (pivHi.size >= 3) {
            val (i1, l) = pivHi[pivHi.size - 3]; val (i2, h) = pivHi[pivHi.size - 2]; val (i3, r) = pivHi.last()
            if (h > l * 1.025 && h > r * 1.025 && abs(l - r) / maxOf(l, r) <= 0.05) {
                chPats.add(PatternNote("Głowa z ramionami (RGR)", "Niedźwiedzia", "Ramiona ${l.r2()} / ${r.r2()}, głowa ${h.r2()}", "Odwrócenie", listOf(i1 to l, i2 to h, i3 to r)))
            }
        }
        if (pivLo.size >= 3) {
            val (i1, l) = pivLo[pivLo.size - 3]; val (i2, h) = pivLo[pivLo.size - 2]; val (i3, r) = pivLo.last()
            if (h < l * 0.975 && h < r * 0.975 && abs(l - r) / maxOf(l, r) <= 0.05) {
                chPats.add(PatternNote("Odwrócona RGR (oRGR)", "Bycza", "Ramiona ${l.r2()} / ${r.r2()}, głowa ${h.r2()}", "Odwrócenie", listOf(i1 to l, i2 to h, i3 to r)))
            }
        }
        if (pivHi.size >= 2 && pivLo.size >= 2) {
            val (hi1I, hi1) = pivHi[pivHi.size - 2]; val (hi2I, hi2) = pivHi.last()
            val (lo1I, lo1) = pivLo[pivLo.size - 2]; val (lo2I, lo2) = pivLo.last()
            val dh = (hi2 - hi1) / maxOf(hi1, 1e-9)
            val dl = (lo2 - lo1) / maxOf(lo1, 1e-9)
            val pts = listOf(hi1I to hi1, hi2I to hi2, lo2I to lo2, lo1I to lo1)
            when {
                abs(dh) < 0.018 && dl > 0.02 -> chPats.add(PatternNote("Trójkąt zwyżkujący", "Bycza", "Płaski opór i rosnące dołki", "Kontynuacja", pts))
                abs(dl) < 0.018 && dh < -0.02 -> chPats.add(PatternNote("Trójkąt zniżkujący", "Niedźwiedzia", "Płaskie wsparcie i niższe szczyty", "Kontynuacja", pts))
                dh < -0.015 && dl > 0.015 -> chPats.add(PatternNote("Trójkąt symetryczny", "Neutralna", "Zawężające się wahania przed wybiciem", "Kontynuacja", pts))
                dh > 0.015 && dl > dh * 1.15 -> chPats.add(PatternNote("Klin zwyżkujący", "Niedźwiedzia", "Słabnące momentum wzrostowe", "Odwrócenie", pts))
                dh < -0.015 && dl < 0 && abs(dh) > abs(dl) * 1.15 -> chPats.add(PatternNote("Klin zniżkujący", "Bycza", "Często zapowiada odbicie w górę", "Odwrócenie", pts))
            }
        }
        if (n >= 30) {
            val ps = n - 25; val pe = n - 10
            val pRet = (closes[pe] - closes[ps]) / maxOf(closes[ps], 1e-9)
            val fRet = (closes.last() - closes[pe]) / maxOf(closes[pe], 1e-9)
            if (pRet >= 0.08 && fRet in -0.06..0.01) {
                chPats.add(PatternNote("Flaga byka", "Bycza", "Impuls +${(pRet * 100).r2()}%, płytka korekta ${(fRet * 100).r2()}%", "Kontynuacja", listOf(ps to closes[ps], pe to closes[pe], n - 1 to lastC)))
            } else if (pRet <= -0.08 && fRet in -0.01..0.06) {
                chPats.add(PatternNote("Flaga niedźwiedzia", "Niedźwiedzia", "Spadek ${(pRet * 100).r2()}%, słabe odbicie +${(fRet * 100).r2()}%", "Kontynuacja", listOf(ps to closes[ps], pe to closes[pe], n - 1 to lastC)))
            }
        }

        // Candlestick patterns (last 60 bars) + chart markers
        val cdPats = mutableListOf<PatternNote>()
        val markers = mutableListOf<Triple<Int, String, String>>()
        for (i in maxOf(0, n - 60) until n) {
            val c = candles[i]
            val rng = c.high - c.low
            if (rng <= 1e-9) continue
            val body = abs(c.close - c.open)
            val upW = c.high - maxOf(c.open, c.close)
            val loW = minOf(c.open, c.close) - c.low
            when {
                body / rng <= 0.11 -> { cdPats.add(PatternNote("Doji (${c.date})", "Neutralna", "Równowaga popytu i podaży")); markers.add(Triple(i, "DJ", "Neutralna")) }
                loW >= body * 2.1 && upW <= maxOf(body * 0.45, rng * 0.12) && body > 0.0 -> { cdPats.add(PatternNote("Młot (${c.date})", "Bycza", "Długi dolny cień — odrzucenie spadku")); markers.add(Triple(i, "HM", "Bycza")) }
                upW >= body * 2.1 && loW <= maxOf(body * 0.45, rng * 0.12) && body > 0.0 -> { cdPats.add(PatternNote("Spadająca gwiazda (${c.date})", "Niedźwiedzia", "Długi górny cień — odrzucenie wzrostu")); markers.add(Triple(i, "SS", "Niedźwiedzia")) }
            }
            if (i >= 1) {
                val p = candles[i - 1]; val pb = abs(p.close - p.open)
                if (p.close < p.open && c.close > c.open && c.open <= p.close && c.close >= p.open && body > pb * 1.05) {
                    cdPats.add(PatternNote("Objęcie hossy (${c.date})", "Bycza", "Zielona świeca objęła czerwoną")); markers.add(Triple(i, "OB+", "Bycza"))
                } else if (p.close > p.open && c.close < c.open && c.open >= p.close && c.close <= p.open && body > pb * 1.05) {
                    cdPats.add(PatternNote("Objęcie bessy (${c.date})", "Niedźwiedzia", "Czerwona świeca objęła zieloną")); markers.add(Triple(i, "OB-", "Niedźwiedzia"))
                }
            }
            if (i >= 2) {
                val p2 = candles[i - 2]; val p1 = candles[i - 1]
                val r1 = p1.high - p1.low
                if (r1 > 0.0 && abs(p1.close - p1.open) / r1 < 0.35) {
                    if (p2.close < p2.open && c.close > c.open && c.close > (p2.open + p2.close) / 2.0) {
                        cdPats.add(PatternNote("Gwiazda poranna (${c.date})", "Bycza", "Trzyświecowa formacja dna")); markers.add(Triple(i, "GP", "Bycza"))
                    } else if (p2.close > p2.open && c.close < c.open && c.close < (p2.open + p2.close) / 2.0) {
                        cdPats.add(PatternNote("Gwiazda wieczorna (${c.date})", "Niedźwiedzia", "Trzyświecowa formacja szczytu")); markers.add(Triple(i, "GW", "Niedźwiedzia"))
                    }
                }
            }
        }
        return ChartPatternAnalysis(
            ema9Series = e9,
            ema21Series = e21,
            sma20Series = s20,
            sma50Series = s50,
            bbUpperSeries = bbU,
            bbLowerSeries = bbL,
            rsiSeries = rsi,
            macdHistSeries = macdHist,
            stochKSeries = stK,
            stochDSeries = stD,
            ema9 = e9.lastOrNull()?.r2(),
            ema21 = e21.lastOrNull()?.r2(),
            stochK = stK.lastOrNull()?.r2(),
            stochD = stD.lastOrNull()?.r2(),
            adx14 = adx14,
            plusDI = plusDI,
            minusDI = minusDI,
            bbWidthPct = bbWidthPct,
            bbSqueeze = bbSqueeze,
            fib236 = fibAt(0.236),
            fib382 = fibAt(0.382),
            fib500 = fibAt(0.5),
            fib618 = fibAt(0.618),
            fib786 = fibAt(0.786),
            fibLevels = fibLevels,
            srLevels = srLevels,
            candleMarkers = markers.takeLast(14),
            chartPatterns = chPats,
            candlestickPatterns = cdPats.takeLast(8)
        )
    }

    private fun Double.r2(): Double = (this * 100.0).roundToLong() / 100.0
}
