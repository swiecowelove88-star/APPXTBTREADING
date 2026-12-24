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
}
