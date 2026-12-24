#!/usr/bin/env python3
"""Testy jednostkowe zjednoczonego silnika XTB MEGA SUITE (pc-app/mega_engine.py)."""
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "pc-app"))
import mega_engine as me  # noqa: E402


class TestMegaEngine(unittest.TestCase):
    def test_telegram_gold_signal_parser(self):
        msg = "XAUUSD BUY\nENTRADA: 2630\nSL: 2615\nTP1: 2635\nTP2: 2645\nTP3: 2660"
        sig = me.parse_telegram_signal(msg)
        self.assertIsNotNone(sig)
        self.assertEqual(sig["symbol"], "GOLD")
        self.assertEqual(sig["side"], "BUY")
        self.assertEqual(sig["entry"], 2630.0)
        self.assertEqual(sig["sl"], 2615.0)
        self.assertEqual(sig["tps"], [2635.0, 2645.0, 2660.0])

    def test_kingbot_break_even_and_trailing_sl(self):
        tp1 = me.calculate_family_trailing_sl("SELL", 67458.03, 67122.13, 70239.44, digits=2)
        self.assertIn("TP1", tp1["stage"])
        self.assertLess(tp1["newStopLoss"], 67458.03)
        self.assertAlmostEqual(tp1["newStopLoss"], 67437.79, places=1)

        tp2 = me.calculate_family_trailing_sl("SELL", 67458.03, 66994.74, 67437.79, digits=2)
        self.assertIn("TP2+", tp2["stage"])
        self.assertAlmostEqual(tp2["newStopLoss"], 67206.15, delta=0.5)

    def test_xtb_profit_and_margin(self):
        res = me.xtb_profit_margin_calc("GOLD", "BUY", 2600.0, 2610.0, 0.1, contract_size=100.0, leverage=20.0)
        self.assertEqual(res["grossProfit"], 100.0)
        self.assertEqual(res["requiredMargin"], 1300.0)

    def test_bulls_and_bears_macro_calendar(self):
        events = [
            {"title": "NFP", "currency": "USD", "direction": "Better Up", "actual": 250, "forecast": 180},
            {"title": "CPI DE", "currency": "EUR", "direction": "Better Down", "actual": 2.9, "forecast": 2.2},
        ]
        res = me.bulls_and_bears_score(events, ["EURUSD", "USDPLN"])
        self.assertEqual(res["bullCurrencies"], ["USD"])
        self.assertEqual(res["bearCurrencies"], ["EUR"])
        self.assertEqual(res["pairSignals"]["EURUSD"], "SELL")
        self.assertEqual(res["pairSignals"]["USDPLN"], "BUY")

    def test_rebalance_5_25_water_filling(self):
        values = {"Akcje": 4000.0, "Obligacje": 6000.0}
        targets = [{"tag": "Akcje", "target": 60.0}, {"tag": "Obligacje", "target": 40.0}]
        res = me.rebalance_portfolio(values, targets, cash=2000.0, mode="buy")
        akcje = next(r for r in res["rows"] if r["tag"] == "Akcje")
        self.assertAlmostEqual(akcje["delta"], 2000.0, places=1)
        self.assertEqual(akcje["status"], "below")

    def test_xirr_calculation(self):
        irr = me.calculate_xirr([("2025-01-01", -1000.0), ("2026-01-01", 1100.0)])
        self.assertIsNotNone(irr)
        self.assertAlmostEqual(irr, 10.0, delta=0.2)

    def test_polish_bond_valuation_and_swap(self):
        reg = me.evaluate_polish_bond("EDO", 10, 6.0, 2.0, 3.0, 5.0, 12, account_type="regular")
        ike = me.evaluate_polish_bond("EDO", 10, 6.0, 2.0, 3.0, 5.0, 12, account_type="IKE")
        self.assertGreater(ike["netTotalPln"], reg["netTotalPln"])
        self.assertEqual(ike["taxUnitPln"], 0.0)

        swap = me.compare_bond_swap(
            {"bond_type": "EDO", "units": 10, "rate1_pct": 5.0, "margin_pct": 1.25, "cpi_assumption_pct": 3.0, "nbp_ref_pct": 5.0, "hold_months": 24, "account_type": "IKE"},
            {"bond_type": "EDO", "units": 10, "rate1_pct": 6.6, "margin_pct": 2.0, "cpi_assumption_pct": 3.0, "nbp_ref_pct": 5.0, "hold_months": 120, "account_type": "IKE"},
        )
        self.assertIn("verdict", swap)

    def test_xtb_split_fill_and_wealthfolio_export(self):
        qty, price = me.parse_xtb_trade_comment("OPEN BUY 1/100 @ 14.3130")
        self.assertEqual(qty, 1.0)
        self.assertEqual(price, 14.313)
        self.assertEqual(me.classify_xtb_operation("Stock sell", "CLOSE BUY 2 @ 100.00"), "SELL")
        self.assertEqual(me.classify_xtb_operation("DIVIDENT", "AAPL"), "DIVIDEND")
        csv_out = me.export_operations_to_wealthfolio_csv([
            {"date": "2026-01-10", "type": "Stock purchase", "ticker": "AAPL.US", "comment": "OPEN BUY 1/100 @ 14.3130", "amount": -14.31, "currency": "USD"},
            {"date": "2026-01-11", "type": "Deposit", "ticker": "", "comment": "", "amount": 1000.0, "currency": "USD"},
        ], "USD")
        self.assertIn("AAPL.US,1.0,BUY,14.313", csv_out)
        self.assertIn("$CASH-USD,1,DEPOSIT,1", csv_out)

    def test_backtester_runs_all_strategies(self):
        candles = []
        p = 100.0
        for i in range(60):
            change = -1.8 if i % 10 < 5 else 2.1
            o = p
            c = max(20.0, p + change)
            candles.append({"date": f"2026-01-{(i % 28) + 1:02d}", "open": o, "high": max(o, c) + 0.5, "low": min(o, c) - 0.5, "close": c})
            p = c
        for strat in ("rsi_bb", "rsi_cross", "contrarian", "sma_cross"):
            res = me.backtest_strategy(candles, strategy=strat)
            self.assertIn("totalReturnPct", res)
            self.assertGreater(len(res["equityCurve"]), 10)

    def test_rate_limiter(self):
        rl = me.XtbRateLimiter(min_interval_ms=200)
        ok1, _ = rl.allow_now()
        ok2, wait_ms = rl.allow_now()
        self.assertTrue(ok1)
        self.assertFalse(ok2)
        self.assertGreater(wait_ms, 0)

    def test_holiday_and_unique_pairs_and_weekly_sr(self):
        self.assertFalse(me.is_market_holiday("2026-12-25")["isTradingDay"])
        unique = me.filter_unique_currency_pairs({"EURUSD": "BUY", "EURPLN": "BUY", "GBPUSD": "SELL", "USDJPY": "BUY"})
        self.assertEqual(list(unique.keys()), ["EURUSD"])

        candles = [{"date": f"2026-01-{i:02d}", "open": 100.0, "high": 105.0 + i, "low": 95.0, "close": 101.0} for i in range(1, 22)]
        wsr = me.weekly_support_resistance(candles, weeks=3)
        self.assertEqual(len(wsr["resistances"]), 3)
        self.assertEqual(len(wsr["supports"]), 3)

    def test_bond_ranking_and_ics_export(self):
        ranked = me.rank_polish_bonds(10000.0, 36, 3.5, 5.25, "IKE")
        self.assertEqual(len(ranked), 6)
        self.assertGreaterEqual(ranked[0]["netTotalPln"], ranked[-1]["netTotalPln"])
        ics = me.generate_bond_ics([{"code": "EDO0436", "units": 10, "maturity": "2036-04-01"}])
        self.assertIn("BEGIN:VCALENDAR", ics)
        self.assertIn("EDO0436", ics)

    def test_fifo_review_reconciliation_anonymize_and_pp_csv(self):
        ops = [
            {"date": "2026-01-05", "type": "Deposit", "ticker": "", "amount": 5000.0, "currency": "PLN"},
            {"date": "2026-01-10", "type": "Stock purchase", "ticker": "AAPL.US", "comment": "OPEN BUY 10/100 @ 240.00", "amount": -2400.0, "currency": "PLN"},
            {"date": "2026-01-18", "type": "Stock sell", "ticker": "AAPL.US", "comment": "CLOSE BUY 4 @ 255.00", "amount": 1020.0, "currency": "PLN"},
            {"date": "2026-01-25", "type": "DIVIDENT", "ticker": "AAPL.US", "amount": 20.0, "currency": "PLN"},
            {"date": "2026-01-25", "type": "Withholding tax", "ticker": "AAPL.US", "amount": -3.0, "currency": "PLN"},
        ]
        rev = me.fifo_portfolio_review(ops, "PLN", broker_total_cash=3637.0, anonymize="none")
        self.assertEqual(rev["totalRealizedPl"], 60.0)
        self.assertTrue(rev["reconciliation"]["ok"])
        self.assertEqual(rev["incomeQuality"]["taxDragPct"], 15.0)

        anon = me.fifo_portfolio_review(ops, "PLN", broker_total_cash=3637.0, anonymize="private-holdings")
        self.assertIsNone(anon["totalRealizedPl"])
        self.assertEqual(anon["holdings"][0]["ticker"], "POZYCJA #1")

        pp = me.export_portfolio_performance_csvs(ops)
        self.assertIn("Buy;10.0;AAPL.US", pp["portfolioTransactionsCsv"])
        self.assertIn("Dividend;20.00;AAPL.US", pp["accountTransactionsCsv"])

        bms = me.compare_benchmarks(12.0, years=1.0)
        self.assertTrue(any(b["name"] == "S&P 500 (referencja)" for b in bms))

    def test_twr_xtb_csv_parser_bond_upload_and_live_benchmarks(self):
        twr = me.calculate_twr([
            {"date": "2025-01-01", "value": 10000, "cashFlow": 0},
            {"date": "2025-06-01", "value": 13000, "cashFlow": 2000},
            {"date": "2026-01-01", "value": 14300, "cashFlow": 0},
        ])
        self.assertIsNotNone(twr)
        self.assertAlmostEqual(twr["twrPct"], 21.0, delta=0.2)

        raw_csv = "Data;Typ;Symbol;Komentarz;Kwota;Waluta\n2026-01-05;Deposit;;;-;PLN\n2026-01-10;Stock purchase;AAPL.US;OPEN BUY 2/10 @ 200,00;-400,00;USD\n"
        ops = me.parse_xtb_csv_text(raw_csv, "PLN")
        self.assertEqual(len(ops), 2)
        self.assertEqual(ops[1]["ticker"], "AAPL.US")
        self.assertAlmostEqual(ops[1]["amount"], -400.0, places=2)

        bond_csv = "seria,rodzina,isin,sprzedaz_od,oprocentowanie_1_okres_pct,marza_pct,oplata_wykup_zl\nEDO0436,EDO,PL0000000001,2026-04-01,6.6,2.0,2.0\n"
        parsed_bonds = me.bond_issues_from_csv_text(bond_csv)
        self.assertEqual(parsed_bonds[0]["seria"], "EDO0436")

        live_bms = me.compare_benchmarks(15.0, years=1.0, live_returns={"sp500": 18.5, "msciWorld": 14.0})
        self.assertTrue(any(b["name"] == "S&P 500 (rynek)" and b["returnPct"] == 18.5 for b in live_bms))

    def test_mbank_revolut_annual_bond_schedule_family_groups_and_equity_curve(self):
        mbank_csv = "#Nr rachunku mBM\n123456\nCzas transakcji;Papier;Giełda;K/S;Liczba;Kurs;Waluta kursu;Prowizja;Waluta prowizji;Wartość;Waluta wartości\n15.01.2026 10:15;CDR;GPW;K;10;180,00;PLN;5,00;PLN;1800,00;PLN\n"
        mb = me.parse_broker_csv_auto(mbank_csv)
        self.assertEqual(mb["broker"], "mbank")
        self.assertEqual(mb["count"], 1)

        rev_csv = 'Symbol,Type,Quantity,Price,Value,Fees,Date\nBTC,Buy,0.01,300000.00 PLN,3000.00 PLN,10.00 PLN,"2026-01-10 12:00:00"\n'
        rv = me.parse_broker_csv_auto(rev_csv)
        self.assertEqual(rv["broker"], "revolut")
        self.assertEqual(rv["count"], 2)

        ann = me.annual_returns_breakdown([
            {"date": "2026-01-05", "type": "Deposit", "amount": 5000.0},
            {"date": "2026-02-01", "type": "DIVIDENT", "amount": 100.0},
            {"date": "2026-02-01", "type": "Withholding tax", "amount": -19.0},
        ])
        self.assertEqual(ann[0]["netIncome"], 81.0)

        sched = me.bond_schedule("EDO", 10, 6.6, 2.0, 3.5, 5.25, "IKE")
        self.assertEqual(len(sched), 10)
        self.assertGreater(sched[-1]["netTotalPln"], sched[0]["netTotalPln"])

        fams = me.group_order_families([
            {"id": 1, "symbol": "GOLD", "side": "BUY", "openPrice": 2630, "closePrice": 2640, "sl": 2615, "volume": 0.01, "comment": "KING_2630_TP1"},
            {"id": 2, "symbol": "GOLD", "side": "BUY", "openPrice": 2630, "closePrice": 2640, "sl": 2615, "volume": 0.01, "comment": "KING_2630_TP2"},
        ])
        self.assertEqual(len(fams), 1)
        self.assertEqual(fams[0]["count"], 2)

        resolved = me.resolve_macro_event_defaults({"title": "Unemployment Rate", "country": "US", "actual": 4.0, "forecast": 4.2})
        self.assertEqual(resolved["currency"], "USD")
        self.assertEqual(resolved["direction"], "Better Down")

    def test_backtest_sl_tp_slippage_oos_and_pit38(self):
        candles = []
        p = 100.0
        for i in range(130):
            change = -2.2 if i % 12 < 6 else 2.6
            o = p
            c = max(25.0, p + change)
            candles.append({"date": f"2026-{(i // 28) + 1:02d}-{(i % 28) + 1:02d}", "open": o, "high": max(o, c) + 0.8, "low": min(o, c) - 0.8, "close": c})
            p = c
        bt = me.backtest_strategy(candles, strategy="contrarian", fee_pct=0.05, slippage_pct=0.05, stop_loss_pct=4.0, take_profit_pct=6.0)
        self.assertIn("profitFactor", bt)
        self.assertIn("exposurePct", bt)
        self.assertIn("buyHoldCurve", bt)

        cmp_res = me.compare_all_strategies(candles, fee_pct=0.05, slippage_pct=0.02, stop_loss_pct=5.0, take_profit_pct=8.0)
        self.assertEqual(len(cmp_res["ranking"]), 4)
        self.assertTrue(cmp_res["oosAvailable"])
        self.assertIsNotNone(cmp_res["ranking"][0]["outOfSampleReturnPct"])

        ops = [
            {"date": "2026-01-10", "type": "Stock purchase", "ticker": "AAPL.US", "comment": "OPEN BUY 2 @ 100.00", "amount": -200.0, "currency": "USD", "fee": 1.0},
            {"date": "2026-02-10", "type": "Stock sell", "ticker": "AAPL.US", "comment": "CLOSE BUY 2 @ 150.00", "amount": 300.0, "currency": "USD", "fee": 1.0},
            {"date": "2026-02-15", "type": "DIVIDENT", "ticker": "AAPL.US", "amount": 10.0, "currency": "USD"},
            {"date": "2026-02-15", "type": "Withholding tax", "ticker": "AAPL.US", "amount": -1.5, "currency": "USD"},
        ]
        pit = me.estimate_pit38(ops, {"USD:2026-01-10": 4.0, "USD:2026-02-10": 4.0, "USD:2026-02-15": 4.0})
        self.assertEqual(pit["closedTradesCount"], 1)
        self.assertAlmostEqual(pit["revenuePln"], 1200.0, places=2)
        self.assertAlmostEqual(pit["costPln"], 808.0, places=2)
        self.assertAlmostEqual(pit["incomePln"], 392.0, places=2)
        self.assertAlmostEqual(pit["taxDuePit38Pln"], 74.48, places=2)
        self.assertAlmostEqual(pit["dividendsTaxDiffPln"], 1.6, places=2)
        self.assertEqual(pit["fallbackFxUsed"], [])

    def test_server_compute_indicators_patterns_fib_and_adx(self):
        import importlib.util
        spec = importlib.util.spec_from_file_location(
            "xtb_server",
            os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "pc-app", "server.py"),
        )
        srv = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(srv)

        candles = []
        base = 100.0
        for i in range(60):
            drift = -1.2 if i < 15 else (1.5 if i < 30 else (-1.2 if i < 42 else 1.4))
            o = base
            c = max(30.0, o + drift)
            candles.append({
                "date": f"2026-{(i // 28) + 1:02d}-{(i % 28) + 1:02d}",
                "open": o,
                "high": max(o, c) + 1.0,
                "low": min(o, c) - 1.0,
                "close": c,
                "volume": 1000 + i * 20,
            })
            base = c
        # Append a clear Hammer bar (body/rng=1.0/7.1=0.141 > 0.11, lower wick 6.0 >= 2.1)
        candles.append({"date": "2026-03-10", "open": base, "high": base + 1.1, "low": base - 6.0, "close": base + 1.0, "volume": 2500})
        ind = srv.compute_indicators(candles)
        self.assertIsNotNone(ind.get("ema9"))
        self.assertIsNotNone(ind.get("ema21"))
        self.assertIsNotNone(ind.get("adx14"))
        self.assertEqual(len(ind["fibonacci"]["levels"]), 7)
        self.assertTrue(any(p["code"] == "HM" for p in ind["candlestickPatterns"]))
        self.assertIn("chartPatterns", ind)
        self.assertIn("stochK", ind["series"])


if __name__ == "__main__":
    unittest.main()
