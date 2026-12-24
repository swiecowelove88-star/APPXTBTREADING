package pl.xtbanalyzer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.analysis.MegaTradingEngine
import pl.xtbanalyzer.app.security.SecretSanitizer
import java.time.LocalDate

class MegaTradingEngineTest {

    @Test
    fun parseGoldSignalAndTrailingStop() {
        val sig = MegaTradingEngine.parseTelegramSignal("XAUUSD BUY\nENTRADA: 2630\nSL: 2615\nTP1: 2635\nTP2: 2645")
        assertNotNull(sig)
        assertEquals("GOLD", sig!!.symbol)
        assertEquals(2, sig.takeProfits.size)

        val tp1 = MegaTradingEngine.calculateFamilyTrailingStop("SELL", 67458.03, 67122.13, 70239.44, digits = 2)
        assertTrue(tp1.stage.contains("TP1"))
        assertTrue(tp1.newStopLoss < 67458.03)
    }

    @Test
    fun rebalance525WaterFilling() {
        val rows = MegaTradingEngine.rebalanceBuyOnly(
            values = mapOf("Akcje" to 4000.0, "Obligacje" to 6000.0),
            targets = listOf(
                MegaTradingEngine.RebalanceTarget("Akcje", 60.0),
                MegaTradingEngine.RebalanceTarget("Obligacje", 40.0)
            ),
            cash = 2000.0
        )
        val akcje = rows.first { it.tag == "Akcje" }
        assertEquals(2000.0, akcje.delta, 0.5)
    }

    @Test
    fun xirrAndPolishBondMath() {
        val irr = MegaTradingEngine.calculateXirr(
            listOf(LocalDate.of(2025, 1, 1) to -1000.0, LocalDate.of(2026, 1, 1) to 1100.0)
        )
        assertNotNull(irr)
        assertEquals(10.0, irr!!, 0.3)

        val reg = MegaTradingEngine.evaluatePolishBond("EDO", 10, 6.0, 2.0, 3.0, 5.0, 12, false)
        val ike = MegaTradingEngine.evaluatePolishBond("EDO", 10, 6.0, 2.0, 3.0, 5.0, 12, true)
        assertTrue(ike.netTotalPln > reg.netTotalPln)
        assertEquals(0.0, ike.taxUnitPln, 0.001)
    }

    @Test
    fun splitFillAndSecretSanitizer() {
        assertEquals(1.0, MegaTradingEngine.parseXtbSplitFillQuantity("OPEN BUY 1/100 @ 14.3130")!!, 0.001)
        val clean = SecretSanitizer.sanitize("Bearer sk_test_1234567890abcdef")
        assertTrue(!clean.contains("sk_test_1234567890abcdef"))
    }

    @Test
    fun backtesterRuns() {
        var p = 100.0
        val candles = (1..60).map { i ->
            val d = if (i % 10 < 5) -1.6 else 2.0
            val o = p
            val c = (p + d).coerceAtLeast(20.0)
            p = c
            Candle("2026-01-${((i - 1) % 28) + 1}", o, maxOf(o, c) + 0.5, minOf(o, c) - 0.5, c)
        }
        val res = MegaTradingEngine.backtestStrategy(candles, "contrarian")
        assertNotNull(res)
    }

    @Test
    fun macroBondRankAndBenchmarks() {
        val macro = MegaTradingEngine.scoreMacroEvents(
            listOf(
                MegaTradingEngine.MacroEventInput("NFP", "USD", true, 250.0, 180.0),
                MegaTradingEngine.MacroEventInput("CPI", "EUR", false, 2.9, 2.2)
            )
        )
        assertTrue(macro.bullCurrencies.contains("USD"))
        assertTrue(macro.bearCurrencies.contains("EUR"))
        assertEquals("SELL", macro.uniquePairs["EURUSD"])

        val ranked = MegaTradingEngine.rankPolishBonds(10000.0, 36, 3.5, 5.25, true)
        assertEquals(6, ranked.size)
        assertTrue(ranked.first().netTotalPln >= ranked.last().netTotalPln)

        val bms = MegaTradingEngine.compareBenchmarks(12.0)
        assertTrue(bms.any { it.first.contains("S&P 500") })
    }

    @Test
    fun parityTwrSwapIcsFifoAndCsvExports() {
        val twr = MegaTradingEngine.calculateTwr(
            listOf(
                MegaTradingEngine.TwrSnapshot(LocalDate.of(2025, 1, 1), 10000.0, 0.0),
                MegaTradingEngine.TwrSnapshot(LocalDate.of(2025, 6, 1), 13000.0, 2000.0),
                MegaTradingEngine.TwrSnapshot(LocalDate.of(2026, 1, 1), 14300.0, 0.0)
            )
        )
        assertNotNull(twr)
        assertEquals(21.0, twr!!.totalTwrPct, 0.2)

        val fullReb = MegaTradingEngine.rebalancePortfolio(
            values = mapOf("Akcje" to 4000.0, "Obligacje" to 6000.0),
            targets = listOf(
                MegaTradingEngine.RebalanceTarget("Akcje", 60.0),
                MegaTradingEngine.RebalanceTarget("Obligacje", 40.0)
            ),
            cash = 0.0,
            mode = "full",
            minTrade = 100.0
        )
        assertEquals(2000.0, fullReb.first { it.tag == "Akcje" }.delta, 0.5)
        assertEquals(-2000.0, fullReb.first { it.tag == "Obligacje" }.delta, 0.5)

        val swap = MegaTradingEngine.compareBondSwap(
            "EDO", 10, 5.0, 1.25, 24,
            "EDO", 6.6, 2.0, 36,
            3.5, 5.25, true
        )
        assertTrue(swap.newUnits >= 1)

        val ics = MegaTradingEngine.generateBondIcs(listOf(Triple("EDO0436", 10, "2036-04-01")))
        assertTrue(ics.contains("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("EDO0436"))

        val ops = MegaTradingEngine.parseXtbCsv(
            "Data;Typ;Symbol;Komentarz;Kwota;Waluta\n" +
                "2026-01-05;Deposit;;;5000,00;PLN\n" +
                "2026-01-10;Stock purchase;AAPL.US;OPEN BUY 10/100 @ 240.00;-2400,00;PLN\n" +
                "2026-01-18;Stock sell;AAPL.US;CLOSE BUY 4 @ 255.00;1020,00;PLN\n" +
                "2026-01-25;DIVIDENT;AAPL.US;;20,00;PLN\n" +
                "2026-01-25;Withholding tax;AAPL.US;;-3,00;PLN\n"
        )
        val fifo = MegaTradingEngine.fifoPortfolioReview(ops, brokerTotalCash = 3637.0, anonymize = "none")
        assertEquals(60.0, fifo.totalRealizedPl!!, 0.1)
        assertEquals(true, fifo.reconciliationOk)
        assertEquals(15.0, fifo.taxDragPct, 0.1)

        val wf = MegaTradingEngine.exportWealthfolioCsv(ops, "PLN")
        assertTrue(wf.contains("AAPL.US,10.0,BUY,240.0"))
        val (ppPort, ppAcc) = MegaTradingEngine.exportPortfolioPerformanceCsvs(ops, "PLN")
        assertTrue(ppPort.contains("Buy;10.0;AAPL.US"))
        assertTrue(ppAcc.contains("Dividend;20.00;AAPL.US"))

        assertTrue(!MegaTradingEngine.isMarketHoliday(LocalDate.of(2026, 12, 25)).first)
    }

    @Test
    fun mbankRevolutAnnualScheduleMacroDictAndFamilyGroups() {
        val mbank = MegaTradingEngine.parseBrokerCsvAuto(
            "#Nr rachunku mBM\n123456\nCzas transakcji;Papier;Giełda;K/S;Liczba;Kurs;Waluta kursu;Prowizja;Waluta prowizji;Wartość;Waluta wartości\n" +
                "15.01.2026 10:15;CDR;GPW;K;10;180,00;PLN;5,00;PLN;1800,00;PLN\n"
        )
        assertEquals("mbank", mbank.broker)
        assertEquals(1, mbank.operations.size)

        val rev = MegaTradingEngine.parseBrokerCsvAuto(
            "Symbol,Type,Quantity,Price,Value,Fees,Date\n" +
                "BTC,Buy,0.01,300000.00 PLN,3000.00 PLN,10.00 PLN,\"2026-01-10 12:00:00\"\n"
        )
        assertEquals("revolut", rev.broker)
        assertEquals(2, rev.operations.size)

        val annual = MegaTradingEngine.annualReturnsBreakdown(
            listOf(
                MegaTradingEngine.XtbOperation("2026-01-05", "Deposit", "", "", 5000.0, "PLN"),
                MegaTradingEngine.XtbOperation("2026-02-01", "DIVIDENT", "AAPL.US", "", 100.0, "PLN"),
                MegaTradingEngine.XtbOperation("2026-02-01", "Withholding tax", "AAPL.US", "", -19.0, "PLN")
            )
        )
        assertEquals(81.0, annual.first().netIncome, 0.01)

        val sched = MegaTradingEngine.bondSchedule("EDO", 10, 6.6, 2.0, 3.5, 5.25, true)
        assertEquals(10, sched.size)
        assertTrue(sched.last().second.netTotalPln > sched.first().second.netTotalPln)

        val ev = MegaTradingEngine.resolveMacroEvent("Unemployment Rate", "US", "", null, 4.0, 4.2)
        assertEquals("USD", ev.currency)
        assertEquals(false, ev.betterUp)
        assertEquals("RON", MegaTradingEngine.countryCurrencies["RO"])

        val fams = MegaTradingEngine.groupOrderFamilies(
            listOf(
                MegaTradingEngine.OrderPositionInput(1, "GOLD", "BUY", 2630.0, 2640.0, 2615.0, 0.01, "KING_2630_TP1"),
                MegaTradingEngine.OrderPositionInput(2, "GOLD", "BUY", 2630.0, 2640.0, 2615.0, 0.01, "KING_2630_TP2")
            )
        )
        assertEquals(1, fams.size)
        assertEquals(2, fams.first().count)
    }

    @Test
    fun compareStrategiesOosAndPit38Estimate() {
        var p = 100.0
        val candles = (0 until 130).map { i ->
            val d = if (i % 12 < 6) -2.2 else 2.6
            val o = p
            val c = (p + d).coerceAtLeast(25.0)
            p = c
            Candle("2026-0${(i / 28) + 1}-${((i % 28) + 1).toString().padStart(2, '0')}", o, maxOf(o, c) + 0.8, minOf(o, c) - 0.8, c)
        }
        val ranked = MegaTradingEngine.compareAllStrategies(candles, feePct = 0.05)
        assertEquals(4, ranked.size)
        assertNotNull(ranked.first().outOfSampleReturnPct)

        val ops = listOf(
            MegaTradingEngine.XtbOperation("2026-01-10", "Stock purchase", "AAPL.US", "OPEN BUY 2 @ 100.00", -200.0, "USD", 100.0, 1.0),
            MegaTradingEngine.XtbOperation("2026-02-10", "Stock sell", "AAPL.US", "CLOSE BUY 2 @ 150.00", 300.0, "USD", 150.0, 1.0),
            MegaTradingEngine.XtbOperation("2026-02-15", "DIVIDENT", "AAPL.US", "", 10.0, "USD", 0.0, 0.0),
            MegaTradingEngine.XtbOperation("2026-02-15", "Withholding tax", "AAPL.US", "", -1.5, "USD", 0.0, 0.0)
        )
        val pit = MegaTradingEngine.estimatePit38(
            ops,
            mapOf("USD:2026-01-10" to 4.0, "USD:2026-02-10" to 4.0, "USD:2026-02-15" to 4.0)
        )
        assertEquals(1, pit.closedTradesCount)
        assertEquals(1200.0, pit.revenuePln, 0.01)
        assertEquals(808.0, pit.costPln, 0.01)
        assertEquals(392.0, pit.incomePln, 0.01)
        assertEquals(74.48, pit.taxDuePln, 0.01)
        assertEquals(1.6, pit.dividendsTaxDiffPln, 0.01)
        assertTrue(pit.fallbackFxUsed.isEmpty())
    }

    @Test
    fun chartPatternsAndFibonacciDetection() {
        var base = 100.0
        val candles = (0 until 50).map { i ->
            val drift = if (i < 15) -1.2 else if (i < 30) 1.5 else -1.0
            val o = base
            val c = (o + drift).coerceAtLeast(30.0)
            base = c
            Candle("2026-0${(i / 28) + 1}-${((i % 28) + 1).toString().padStart(2, '0')}", o, maxOf(o, c) + 1.0, minOf(o, c) - 1.0, c)
        } + Candle("2026-03-10", base, base + 1.1, base - 6.0, base + 1.0)

        val pa = MegaTradingEngine.analyzeChartPatterns(candles)
        assertNotNull(pa)
        assertNotNull(pa!!.ema9)
        assertNotNull(pa.ema21)
        assertNotNull(pa.fib618)
        assertNotNull(pa.adx14)
        assertNotNull(pa.stochK)
        assertEquals(7, pa.fibLevels.size)
        assertTrue(pa.candlestickPatterns.any { it.name.contains("Młot") })
    }
}
