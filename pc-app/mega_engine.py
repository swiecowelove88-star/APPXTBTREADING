#!/usr/bin/env python3
"""
XTB MEGA SUITE — Zjednoczony silnik analityczno-tradingowy.
Scala unikalną logikę ze wszystkich 14 projektów z folderu githubproject/:
  1. obligacje-skarbowe-main      -> odczyt emisje.csv / oprocentowanie.csv
  2. open-portfel-main            -> Rebalancing 5/25 (water-filling), TWR, MWR/XIRR, benchmarki, wycena obligacji
  3. polish-treasuries-api-master -> schemat obligacji detalicznych i indeksów referencyjnych
  4. rejestr-obligacji-main       -> kalkulator zamiany obligacji (EDO/COI/ROR/DOR/TOS/OTS/ROS/ROD), okno 7/20 dni, Belka/IKE/IKZE
  5. trader-master                -> wzorzec puli połączeń / traceId / kolejki sygnałów (DEMO domyślnie)
  6. xapi-go-main                 -> kalkulator prowizji, depozytu (margin) i zysku (profit)
  7. xapi-master (K1NGBOT)        -> parser sygnałów Telegram GOLD/XAUUSD + Break-Even (0.03%) & Trailing SL dla rodziny zleceń
  8. xapi-node-master             -> schemat komend/enumów xAPI v2 + formatowanie rekordów
  9. xapi-python-master           -> bezpieczny schemat konfiguracji demo/real + rate-limit
 10. XTB-autoTrader-master        -> BullsAndBears (kalendarz makro), pary unikalne, SlowStoch
 11. xtb-investment-tools-main    -> parser raportu XTB (split-fill 1/100, CLOSE BUY), FIFO P/L, eksport Wealthfolio & Portfolio Performance CSV
 12. xtb_client_ex-main           -> rate-limiter i typy komunikatów xAPI
 13. xtb_trading_bot-master       -> skaner RSI + Bollinger Bands (BUY/SELL) + kalendarz świąt
 14. xtb_trading_bot_part_2-main  -> strategie (RSI crossover, Contrarian log-returns) + backtesting

BEZPIECZEŃSTWO:
  - Brak zahardkodowanych haseł/kluczy API (żadne .credentials nie są kopiowane).
  - Tryb domyślny: DEMO. Przełączenie na REAL wymaga jawnego potwierdzenia użytkownika.
  - XTB wyłączyło publiczne retailowe xAPI (ws.xtb.com) 14.03.2025 — funkcje xAPI działają
    w trybie symulacyjnym / kalkulacyjnym lub przez opcjonalny własny endpoint instytucjonalny (X Open Hub).
"""
from __future__ import annotations

import csv
import io
import math
import os
import re
import time
from datetime import date, datetime, timedelta, timezone

# ---------------------------------------------------------------------------
# 1. K1NGBOT (xapi-master) — Parser sygnałów Telegram + Break-Even & Trailing SL
# ---------------------------------------------------------------------------
GOLD_SIGNAL_RE = re.compile(
    r"(?P<symbol>XAUUSD|GOLD|EURUSD|GBPUSD|BITCOIN|BTCUSD|US100|US30|DE30)\s+"
    r"(?P<type>BUY|SELL)\s+(?:ENTRADA|ENTRY|WEJSCIE|WEJŚCIE|@)?\s*:?\s*(?P<entry>[\d.]+)\s+"
    r"SL\s*:?\s*(?P<sl>[\d.]+)\s+(?P<tps>.+)",
    re.IGNORECASE | re.DOTALL,
)


def parse_telegram_signal(text: str, default_volume: float = 0.01) -> dict | None:
    """Parsuje sygnały w formacie K1NGBOT (np. XAUUSD BUY ENTRADA: 2630 SL: 2615 TP1: 2635 TP2: 2645)."""
    msg = (text or "").strip()
    m = GOLD_SIGNAL_RE.search(msg)
    if not m:
        return None
    raw_sym = m.group("symbol").upper()
    xtb_symbol = "GOLD" if raw_sym == "XAUUSD" else ("BITCOIN" if raw_sym == "BTCUSD" else raw_sym)
    tps = []
    for line in m.group("tps").splitlines():
        tm = re.search(r"([\d.]+)\s*$", line.strip())
        if tm:
            val = float(tm.group(1))
            if val > 0:
                tps.append(val)
    if not tps:
        return None
    return {
        "symbol": xtb_symbol,
        "rawSymbol": raw_sym,
        "side": m.group("type").upper(),
        "entry": float(m.group("entry")),
        "sl": float(m.group("sl")),
        "tps": tps,
        "volume": default_volume,
        "familyCount": len(tps),
    }


def calculate_family_trailing_sl(
    side: str,
    open_price: float,
    close_price: float,
    current_sl: float,
    digits: int = 2,
    betterment_pct: float = 0.0003,
) -> dict:
    """
    Dokładna logika K1NGBOT (xapi-master/src/lib/profits.ts):
      - Jeśli obecny SL jest gorszy od ceny wejścia (TP1) -> Break-Even + 0.03% lepszej ceny.
      - Jeśli SL jest już >= BE (TP2+) -> Trailing SL w połowie między open_price i close_price + 0.03%.
    """
    is_buy = side.upper().startswith("BUY")
    sl_worse_than_entry = (current_sl < open_price) if is_buy else (current_sl > open_price)
    if sl_worse_than_entry:
        stage = "TP1 — Break-Even (+0.03%)"
        base_level = open_price
    else:
        stage = "TP2+ — Trailing SL (połowa drogi +0.03%)"
        base_level = (open_price + close_price) / 2.0
    margin = base_level * betterment_pct
    new_sl = round(base_level + (margin if is_buy else -margin), digits)
    return {
        "stage": stage,
        "baseLevel": round(base_level, digits),
        "newStopLoss": new_sl,
        "betterment": round(margin, digits + 2),
        "side": "BUY" if is_buy else "SELL",
    }


# ---------------------------------------------------------------------------
# 2. xapi-go-main / xapi-node / xapi-python — Kalkulatory XTB & Rate Limiter
# ---------------------------------------------------------------------------
class XtbRateLimiter:
    """Ogranicza odstęp między komendami xAPI (min 200 ms, wzorzec xtb_client_ex / xapi-python)."""

    def __init__(self, min_interval_ms: int = 200):
        self.min_interval = min_interval_ms / 1000.0
        self._last_ts = 0.0

    def allow_now(self) -> tuple[bool, float]:
        now = time.monotonic()
        wait = self.min_interval - (now - self._last_ts)
        if wait <= 0:
            self._last_ts = now
            return True, 0.0
        return False, round(wait * 1000, 1)


def xtb_profit_margin_calc(
    symbol: str,
    side: str,
    open_price: float,
    close_price: float,
    volume: float,
    contract_size: float = 100.0,
    leverage: float = 20.0,
    commission_rate_pct: float = 0.0,
) -> dict:
    """Lokalny odpowiednik getProfitCalculation + getMarginTrade + getCommissionDef z xapi-go-main."""
    is_buy = side.upper().startswith("BUY")
    diff = (close_price - open_price) if is_buy else (open_price - close_price)
    gross_profit = diff * volume * contract_size
    notional = open_price * volume * contract_size
    margin = notional / max(1.0, leverage)
    commission = notional * (commission_rate_pct / 100.0) * 2.0  # otwarcie + zamknięcie
    return {
        "symbol": symbol.upper(),
        "side": "BUY" if is_buy else "SELL",
        "volume": volume,
        "contractSize": contract_size,
        "notional": round(notional, 2),
        "requiredMargin": round(margin, 2),
        "grossProfit": round(gross_profit, 2),
        "estimatedCommission": round(commission, 2),
        "netProfit": round(gross_profit - commission, 2),
        "returnOnMarginPct": round((gross_profit - commission) / margin * 100.0, 2) if margin > 0 else 0.0,
    }


# ---------------------------------------------------------------------------
# 3. XTB-autoTrader-master — Macro Calendar BullsAndBears + SlowStoch
# ---------------------------------------------------------------------------
def bulls_and_bears_score(events: list[dict], pairs: list[str] | None = None) -> dict:
    """
    Odtwarza logikę BullsAndBears (XTB-autoTrader-master/tradingDefs.py):
    Dla każdego wydarzenia makro z `currency`, `direction` ('Better Up'/'Better Down'),
    `actual`, `forecast` wyznacza waluty bull/bear oraz kierunek par walutowych.
    """
    if pairs is None:
        pairs = ["EURUSD", "GBPUSD", "USDJPY", "EURPLN", "USDPLN", "GBPPLN", "EURGBP", "AUDUSD", "USDCAD"]

    bulls, bears = set(), set()
    details = []
    for ev in events:
        ccy = str(ev.get("currency", "")).upper().strip()
        direction = str(ev.get("direction", "Better Up")).strip()
        try:
            actual = float(ev.get("actual"))
            forecast = float(ev.get("forecast"))
        except (TypeError, ValueError):
            continue
        diff = actual - forecast
        if diff == 0:
            outcome = "NEUTRAL"
        elif (direction == "Better Up" and diff > 0) or (direction == "Better Down" and diff < 0):
            bulls.add(ccy)
            outcome = "BULL"
        else:
            bears.add(ccy)
            outcome = "BEAR"
        details.append({"title": ev.get("title", ""), "currency": ccy, "diff": round(diff, 4), "outcome": outcome})

    pure_bulls = sorted(bulls - bears)
    pure_bears = sorted(bears - bulls)
    pair_signals = {}
    for pair in pairs:
        if len(pair) != 6:
            continue
        base, quote = pair[:3], pair[3:6]
        if base in pure_bulls and quote not in pure_bulls:
            pair_signals[pair] = "BUY"
        elif quote in pure_bulls and base not in pure_bulls:
            pair_signals[pair] = "SELL"
        elif base in pure_bears and quote not in pure_bears:
            pair_signals[pair] = "SELL"
        elif quote in pure_bears and base not in pure_bears:
            pair_signals[pair] = "BUY"
        else:
            pair_signals[pair] = "NEUTRAL"

    return {"bullCurrencies": pure_bulls, "bearCurrencies": pure_bears, "pairSignals": pair_signals, "events": details}


def compute_slow_stoch(candles: list[dict], k_period: int = 14, d_period: int = 3) -> dict:
    """Wskaźnik SlowStoch (%K / %D) przeniesiony z XTB-autoTrader-master."""
    if len(candles) < k_period + d_period:
        return {"k": None, "d": None, "signal": "Brak danych"}
    raw_k = []
    for i in range(k_period - 1, len(candles)):
        window = candles[i - k_period + 1:i + 1]
        lo = min(c["low"] for c in window)
        hi = max(c["high"] for c in window)
        c = candles[i]["close"]
        raw_k.append(((c - lo) / (hi - lo) * 100.0) if hi > lo else 50.0)
    slow_k = [sum(raw_k[i - d_period + 1:i + 1]) / d_period for i in range(d_period - 1, len(raw_k))]
    slow_d = [sum(slow_k[i - d_period + 1:i + 1]) / d_period for i in range(d_period - 1, len(slow_k))] if len(slow_k) >= d_period else slow_k
    last_k, last_d = round(slow_k[-1], 2), round(slow_d[-1], 2)
    sig = "Wyprzedanie (pot. BUY)" if last_k < 20 and last_k > last_d else (
        "Wykupienie (ostrożność / SELL)" if last_k > 80 and last_k < last_d else "Neutralny"
    )
    return {"k": last_k, "d": last_d, "signal": sig}


# ---------------------------------------------------------------------------
# 4. xtb_trading_bot-master & part_2 — Strategie i Backtester
# ---------------------------------------------------------------------------
def _rsi_list(closes: list[float], period: int = 14) -> list[float | None]:
    res: list[float | None] = [None] * len(closes)
    if len(closes) <= period:
        return res
    gains = [max(0.0, closes[i] - closes[i - 1]) for i in range(1, len(closes))]
    losses = [max(0.0, closes[i - 1] - closes[i]) for i in range(1, len(closes))]
    ag, al = sum(gains[:period]) / period, sum(losses[:period]) / period
    res[period] = 100.0 if al == 0 else 100.0 - 100.0 / (1.0 + ag / al)
    for i in range(period, len(gains)):
        ag = (ag * (period - 1) + gains[i]) / period
        al = (al * (period - 1) + losses[i]) / period
        res[i + 1] = 100.0 if al == 0 else 100.0 - 100.0 / (1.0 + ag / al)
    return res


def backtest_strategy(
    candles: list[dict],
    strategy: str = "rsi_bb",
    initial_capital: float = 10000.0,
    rsi_low: float = 30.0,
    rsi_high: float = 70.0,
    fee_pct: float = 0.05,
    slippage_pct: float = 0.0,
    stop_loss_pct: float = 0.0,
    take_profit_pct: float = 0.0,
) -> dict:
    """
    Backtester łączący strategie z projektów:
      - 'rsi_bb', 'rsi_cross', 'contrarian', 'sma_cross'
    Obsługuje prowizję, poślizg cenowy (slippage), Stop Loss % i Take Profit %.
    """
    if len(candles) < 35:
        raise ValueError("Potrzebnych jest co najmniej 35 świec do backtestu.")
    closes = [float(c["close"]) for c in candles]
    highs = [float(c["high"]) for c in candles]
    lows = [float(c["low"]) for c in candles]
    rsi = _rsi_list(closes, 14)

    bb_u: list[float | None] = [None] * len(closes)
    bb_l: list[float | None] = [None] * len(closes)
    for i in range(19, len(closes)):
        seg = closes[i - 19:i + 1]
        mean = sum(seg) / 20.0
        sd = math.sqrt(sum((x - mean) ** 2 for x in seg) / 20.0)
        bb_u[i] = mean + 2.0 * sd
        bb_l[i] = mean - 2.0 * sd

    equity = initial_capital
    pos = 0
    entry_price = 0.0
    trades = []
    curve = []
    bh_curve = []
    peak = initial_capital
    max_dd = 0.0
    bars_in_pos = 0
    total_bars = max(1, len(closes) - 20)
    base_close = closes[20] if closes[20] > 0 else closes[0]
    eff_cost = (fee_pct + slippage_pct) / 100.0

    for i in range(20, len(closes)):
        price = closes[i]
        exit_reason = None
        exit_px = price

        if pos == 1:
            bars_in_pos += 1
            if stop_loss_pct > 0 and lows[i] <= entry_price * (1.0 - stop_loss_pct / 100.0):
                exit_reason = "SL"
                exit_px = entry_price * (1.0 - stop_loss_pct / 100.0)
            elif take_profit_pct > 0 and highs[i] >= entry_price * (1.0 + take_profit_pct / 100.0):
                exit_reason = "TP"
                exit_px = entry_price * (1.0 + take_profit_pct / 100.0)

        sig = 0
        if strategy == "rsi_bb":
            if rsi[i] is not None and bb_l[i] is not None and rsi[i] <= rsi_low + 4 and price <= bb_l[i] * 1.015:
                sig = 1
            elif rsi[i] is not None and bb_u[i] is not None and rsi[i] >= rsi_high - 4 and price >= bb_u[i] * 0.985:
                sig = -1
        elif strategy == "rsi_cross":
            if rsi[i] is not None and rsi[i - 1] is not None:
                if rsi[i] < rsi_low and rsi[i - 1] >= rsi_low:
                    sig = 1
                elif rsi[i] > rsi_high and rsi[i - 1] <= rsi_high:
                    sig = -1
        elif strategy == "contrarian":
            log_ret = math.log(closes[i] / closes[i - 1]) if closes[i - 1] > 0 else 0.0
            sig = 1 if log_ret < -0.015 else (-1 if log_ret > 0.015 else 0)
        elif strategy == "sma_cross" and i >= 30:
            s10_now = sum(closes[i - 9:i + 1]) / 10.0
            s30_now = sum(closes[i - 29:i + 1]) / 30.0
            s10_prev = sum(closes[i - 10:i]) / 10.0
            s30_prev = sum(closes[i - 30:i]) / 30.0
            if s10_now > s30_now and s10_prev <= s30_prev:
                sig = 1
            elif s10_now < s30_now and s10_prev >= s30_prev:
                sig = -1

        if pos == 1 and (exit_reason is not None or sig == -1):
            base_ep = entry_price if entry_price > 0 else exit_px
            ret_ratio = (exit_px - base_ep) / base_ep if base_ep > 0 else 0.0
            pnl_pct = ret_ratio * 100.0 - 2.0 * (fee_pct + slippage_pct)
            equity *= (1.0 + ret_ratio) * (1.0 - eff_cost)
            trades.append({"date": candles[i]["date"], "action": exit_reason or "SELL", "price": round(exit_px, 4), "pnlPct": round(pnl_pct, 2), "index": i - 20})
            pos = 0
        elif sig == 1 and pos == 0:
            pos = 1
            entry_price = price
            equity *= (1.0 - eff_cost)
            trades.append({"date": candles[i]["date"], "action": "BUY", "price": round(price, 4), "pnlPct": None, "index": i - 20})

        mtm = equity * (price / entry_price) if pos == 1 else equity
        bh_eq = initial_capital * (price / base_close) if base_close > 0 else initial_capital
        peak = max(peak, mtm)
        dd = ((peak - mtm) / peak) * 100.0 if peak > 0 else 0.0
        max_dd = max(max_dd, dd)
        curve.append({"date": candles[i]["date"], "equity": round(mtm, 2), "ddPct": round(dd, 2)})
        bh_curve.append({"date": candles[i]["date"], "equity": round(bh_eq, 2)})

    daily_rets = []
    for i in range(1, len(curve)):
        prev_e = curve[i - 1]["equity"]
        if prev_e > 0:
            daily_rets.append(curve[i]["equity"] / prev_e - 1.0)
    if len(daily_rets) >= 5:
        mean_r = sum(daily_rets) / len(daily_rets)
        var_r = sum((r - mean_r) ** 2 for r in daily_rets) / len(daily_rets)
        std_r = math.sqrt(var_r)
        sharpe = round((mean_r / std_r) * math.sqrt(252.0), 2) if std_r > 1e-12 else 0.0
    else:
        sharpe = 0.0

    final_eq = curve[-1]["equity"] if curve else initial_capital
    total_ret = ((final_eq - initial_capital) / initial_capital) * 100.0
    buy_hold = ((closes[-1] - base_close) / base_close) * 100.0 if base_close > 0 else 0.0
    closed = [t for t in trades if t["action"] in ("SELL", "SL", "TP") and t["pnlPct"] is not None]
    wins = [t["pnlPct"] for t in closed if t["pnlPct"] > 0]
    losses = [abs(t["pnlPct"]) for t in closed if t["pnlPct"] < 0]
    win_rate = round(len(wins) / len(closed) * 100.0, 1) if closed else 0.0
    gross_w = sum(wins)
    gross_l = sum(losses)
    profit_factor = round(gross_w / gross_l, 2) if gross_l > 0 else (round(gross_w, 2) if gross_w > 0 else 0.0)
    exposure_pct = round(bars_in_pos / total_bars * 100.0, 1)

    return {
        "strategy": strategy,
        "initialCapital": round(initial_capital, 2),
        "finalEquity": round(final_eq, 2),
        "totalReturnPct": round(total_ret, 2),
        "buyAndHoldPct": round(buy_hold, 2),
        "maxDrawdownPct": round(max_dd, 2),
        "sharpeRatio": sharpe,
        "profitFactor": profit_factor,
        "exposurePct": exposure_pct,
        "tradesCount": len(closed),
        "openPosition": pos == 1,
        "winRatePct": win_rate,
        "trades": trades[-60:],
        "equityCurve": curve,
        "buyHoldCurve": bh_curve,
    }


def compare_all_strategies(
    candles: list[dict],
    initial_capital: float = 10000.0,
    rsi_low: float = 30.0,
    rsi_high: float = 70.0,
    fee_pct: float = 0.05,
    slippage_pct: float = 0.0,
    stop_loss_pct: float = 0.0,
    take_profit_pct: float = 0.0,
    oos_split: float = 0.7,
) -> dict:
    """Porównuje wszystkie 4 strategie na pełnym okresie oraz podziale In-Sample (70%) / Out-of-Sample (30%)."""
    strats = ["rsi_bb", "rsi_cross", "contrarian", "sma_cross"]
    split_idx = max(35, int(len(candles) * max(0.5, min(0.85, oos_split))))
    can_oos = (len(candles) - split_idx) >= 35
    ranking = []
    for st in strats:
        full = backtest_strategy(candles, st, initial_capital, rsi_low, rsi_high, fee_pct, slippage_pct, stop_loss_pct, take_profit_pct)
        is_ret = None
        oos_ret = None
        if can_oos:
            is_bt = backtest_strategy(candles[:split_idx], st, initial_capital, rsi_low, rsi_high, fee_pct, slippage_pct, stop_loss_pct, take_profit_pct)
            oos_bt = backtest_strategy(candles[split_idx:], st, initial_capital, rsi_low, rsi_high, fee_pct, slippage_pct, stop_loss_pct, take_profit_pct)
            is_ret = is_bt["totalReturnPct"]
            oos_ret = oos_bt["totalReturnPct"]
        ranking.append({
            "strategy": st,
            "totalReturnPct": full["totalReturnPct"],
            "buyAndHoldPct": full["buyAndHoldPct"],
            "maxDrawdownPct": full["maxDrawdownPct"],
            "sharpeRatio": full["sharpeRatio"],
            "profitFactor": full["profitFactor"],
            "exposurePct": full["exposurePct"],
            "tradesCount": full["tradesCount"],
            "winRatePct": full["winRatePct"],
            "inSampleReturnPct": is_ret,
            "outOfSampleReturnPct": oos_ret,
            "equityCurve": full["equityCurve"],
            "buyHoldCurve": full["buyHoldCurve"],
        })
    ranking.sort(key=lambda x: (x["sharpeRatio"], x["totalReturnPct"]), reverse=True)
    return {"ranking": ranking, "oosAvailable": can_oos, "splitIndex": split_idx}


def estimate_pit38(operations: list[dict], fx_rates_to_pln: dict[str, float] | None = None) -> dict:
    """
    Pomocniczy szacunek podatkowy PIT-38 (FIFO w PLN, stawka 19%).
    fx_rates_to_pln mapuje klucz 'WALUTA' lub 'WALUTA:YYYY-MM-DD' na kurs NBP w PLN.
    Uwaga: wynik wyłącznie orientacyjny — nie zastępuje rozliczenia z doradcą podatkowym.
    """
    rates = {str(k).upper(): float(v) for k, v in (fx_rates_to_pln or {}).items()}

    missing_rates = sorted({
        str(op.get("currency", "PLN")).upper()
        for op in (operations or [])
        if str(op.get("currency", "PLN")).upper() != "PLN"
        and not rates.get(f"{str(op.get('currency', 'PLN')).upper()}:{str(op.get('date', ''))[:10]}")
        and not rates.get(str(op.get("currency", "PLN")).upper())
    })
    if missing_rates:
        return {
            "error": "Brak kursu NBP dla walut: " + ", ".join(missing_rates) + ". Nie liczę podatku na podstawie przybliżonych kursów.",
            "fallbackFxUsed": missing_rates,
            "disclaimer": "Pobierz ponownie kursy NBP dla dat operacji i spróbuj ponownie.",
        }

    def rate_for(ccy: str, d_iso: str) -> float:
        c = (ccy or "PLN").upper()
        if c == "PLN":
            return 1.0
        return rates.get(f"{c}:{d_iso}") or rates.get(c) or 1.0

    lots: dict[str, list[list[float]]] = {}
    revenue_pln = 0.0
    cost_pln = 0.0
    dividends_pln = 0.0
    withholding_tax_pln = 0.0
    fees_pln = 0.0
    closed_trades = []
    missing_fx = set()

    for op in sorted(operations or [], key=lambda x: str(x.get("date", ""))):
        act = classify_xtb_operation(op.get("type", ""), op.get("comment", ""))
        d_iso = str(op.get("date", ""))[:10]
        ccy = str(op.get("currency", "PLN")).upper()
        if ccy != "PLN" and f"{ccy}:{d_iso}" not in rates and ccy not in rates:
            missing_fx.add(ccy)
        fx = rate_for(ccy, d_iso)
        amt = float(op.get("amount", 0.0))
        fee = abs(float(op.get("fee", 0.0))) * fx
        sym = str(op.get("ticker", "")).strip() or "UNKNOWN"

        if act == "DIVIDEND":
            dividends_pln += amt * fx
        elif act == "TAX":
            withholding_tax_pln += abs(amt) * fx
        elif act == "FEE":
            fees_pln += abs(amt) * fx
        elif act == "BUY":
            qty, price = parse_xtb_trade_comment(op.get("comment", ""), amt, float(op.get("price", 0.0)))
            if qty > 0:
                lots.setdefault(sym, []).append([qty, price * fx, fee / qty if qty > 0 else 0.0])
        elif act == "SELL":
            qty, price = parse_xtb_trade_comment(op.get("comment", ""), amt, float(op.get("price", 0.0)))
            rem = qty
            q_lots = lots.get(sym, [])
            trade_cost = 0.0
            trade_rev = qty * price * fx
            while rem > 1e-9 and q_lots:
                lot = q_lots[0]
                take = min(rem, lot[0])
                trade_cost += take * (lot[1] + lot[2])
                lot[0] -= take
                rem -= take
                if lot[0] <= 1e-9:
                    q_lots.pop(0)
            trade_cost += fee
            revenue_pln += trade_rev
            cost_pln += trade_cost
            closed_trades.append({"date": d_iso, "ticker": sym, "qty": round(qty, 4), "revenuePln": round(trade_rev, 2), "costPln": round(trade_cost, 2), "profitPln": round(trade_rev - trade_cost, 2)})

    profit_pln = revenue_pln - cost_pln - fees_pln
    tax_due = max(0.0, profit_pln * 0.19)
    div_tax_full = max(0.0, dividends_pln * 0.19)
    div_tax_to_pay = max(0.0, div_tax_full - withholding_tax_pln)

    return {
        "revenuePln": round(revenue_pln, 2),
        "costPln": round(cost_pln + fees_pln, 2),
        "incomePln": round(profit_pln, 2),
        "taxDuePit38Pln": round(tax_due, 2),
        "dividendsGrossPln": round(dividends_pln, 2),
        "withholdingTaxPaidPln": round(withholding_tax_pln, 2),
        "dividendsTaxDiffPln": round(div_tax_to_pay, 2),
        "closedTradesCount": len(closed_trades),
        "closedTrades": closed_trades[-40:],
        "fallbackFxUsed": sorted(missing_fx),
        "disclaimer": "Szacunek pomocniczy (FIFO, 19% Belka). Zweryfikuj z roczną informacją PIT-8C lub doradcą podatkowym.",
    }


# ---------------------------------------------------------------------------
# 5. open-portfel-main — Rebalancing 5/25 (Water-Filling) + TWR / MWR (XIRR)
# ---------------------------------------------------------------------------
def auto_band_5_25(target_pct: float) -> float:
    """Reguła 5/25 z open-portfel-main."""
    return round(min(5.0, 0.25 * target_pct), 2)


def rebalance_portfolio(
    values: dict[str, float],
    targets: list[dict],
    cash_tag: str = "Gotówka",
    cash: float = 0.0,
    mode: str = "buy",
    min_trade: float = 0.0,
) -> dict:
    """
    Dokładny algorytm water-filling (open-portfel-main/src/engine/rebalance.ts).
    Tryby: 'buy' (tylko zakupy), 'sell' (tylko sprzedaż), 'full' (pełny rebalancing).
    """
    rows = [dict(t) for t in targets if t.get("tag") != cash_tag]
    for tag, val in values.items():
        if tag != cash_tag and not any(r["tag"] == tag for r in rows) and abs(val) > 0.5:
            rows.append({"tag": tag, "target": 0.0, "band": 0.0})
    if not rows:
        return {"rows": [], "base": 0.0, "cash": cash, "totalAfter": 0.0}

    sum_t = sum(float(r.get("target", 0.0)) for r in rows) or 1.0
    w = [float(r.get("target", 0.0)) / sum_t for r in rows]
    a = [float(values.get(r["tag"], 0.0)) for r in rows]
    total_a = sum(a)
    skip: set[int] = set()

    def solve() -> list[float]:
        if mode == "full":
            target_total = total_a + cash
            return [0.0 if i in skip else w[i] * target_total - a[i] for i in range(len(rows))]
        if mode == "buy":
            lo, hi = 0.0, (total_a + cash) * 1000.0 + 1.0
            for _ in range(120):
                mid = (lo + hi) / 2.0
                need = sum(0.0 if i in skip else max(0.0, w[i] * mid - a[i]) for i in range(len(rows)))
                if need > cash:
                    hi = mid
                else:
                    lo = mid
            return [0.0 if i in skip else max(0.0, w[i] * lo - a[i]) for i in range(len(rows))]
        lo, hi = 0.0, total_a * 1000.0 + 1.0
        for _ in range(120):
            mid = (lo + hi) / 2.0
            excess = sum(0.0 if i in skip else max(0.0, a[i] - w[i] * mid) for i in range(len(rows)))
            if excess > cash:
                lo = mid
            else:
                hi = mid
        return [0.0 if i in skip else -max(0.0, a[i] - w[i] * hi) for i in range(len(rows))]

    delta = solve()
    while True:
        k = -1
        for i, d in enumerate(delta):
            if abs(d) >= 0.5 and abs(d) < min_trade and (k < 0 or abs(d) < abs(delta[k])):
                k = i
        if k < 0:
            break
        skip.add(k)
        delta = solve()

    after = [a[i] + delta[i] for i in range(len(rows))]
    total_after = sum(after) or 1.0
    pool = total_a if mode == "sell" else total_a + cash
    out = []
    for i, r in enumerate(rows):
        tgt = w[i] * 100.0
        band = float(r["band"]) if r.get("band") is not None else auto_band_5_25(tgt)
        actual_pct = (a[i] / pool * 100.0) if pool else 0.0
        status = "below" if actual_pct < tgt - band else ("above" if actual_pct > tgt + band else "within")
        out.append({
            "tag": r["tag"],
            "targetPct": round(tgt, 2),
            "bandPct": round(band, 2),
            "actual": round(a[i], 2),
            "actualPct": round(actual_pct, 2),
            "afterValue": round(after[i], 2),
            "delta": round(delta[i], 2),
            "afterPct": round(after[i] / total_after * 100.0, 2),
            "status": status,
        })
    return {"rows": out, "base": round(total_a, 2), "cash": round(cash, 2), "totalAfter": round(total_after, 2)}


def calculate_xirr(flows: list[tuple[str, float]]) -> float | None:
    """Oblicza MWR / XIRR (% rocznie) metodą bisekcji (z open-portfel-main/src/engine/returns.ts)."""
    parsed = []
    for d_str, amount in flows:
        if abs(amount) < 1e-9:
            continue
        dt = date.fromisoformat(d_str)
        parsed.append((dt.toordinal(), float(amount)))
    if len(parsed) < 2 or not any(a > 0 for _, a in parsed) or not any(a < 0 for _, a in parsed):
        return None
    parsed.sort(key=lambda x: x[0])
    t0 = parsed[0][0]

    def npv(rate: float) -> float:
        return sum(a / ((1.0 + rate) ** ((t - t0) / 365.0)) for t, a in parsed)

    lo, hi = -0.9999, 10.0
    flo, fhi = npv(lo), npv(hi)
    if flo * fhi > 0:
        return None
    for _ in range(180):
        mid = (lo + hi) / 2.0
        fm = npv(mid)
        if abs(fm) < 1e-7:
            return round(mid * 100.0, 2)
        if flo * fm < 0:
            hi, fhi = mid, fm
        else:
            lo, flo = mid, fm
    return round((lo + hi) / 2.0 * 100.0, 2)


# ---------------------------------------------------------------------------
# 6. obligacje-skarbowe-main + rejestr-obligacji-main + polish-treasuries-api
# ---------------------------------------------------------------------------
BOND_TYPES = {
    "EDO": {"term": 120, "indexed": True, "nbp": False, "coupon": False, "flatFee": False, "defaultFee": 2.0, "label": "EDO (10 lat, inflacja)"},
    "ROD": {"term": 144, "indexed": True, "nbp": False, "coupon": False, "flatFee": False, "defaultFee": 2.0, "label": "ROD (12 lat, 800+)"},
    "ROS": {"term": 72, "indexed": True, "nbp": False, "coupon": False, "flatFee": False, "defaultFee": 0.7, "label": "ROS (6 lat, 800+)"},
    "COI": {"term": 48, "indexed": True, "nbp": False, "coupon": True, "flatFee": True, "defaultFee": 0.7, "label": "COI (4 lata, inflacja)"},
    "TOS": {"term": 36, "indexed": False, "nbp": False, "coupon": False, "flatFee": False, "defaultFee": 0.7, "label": "TOS (3 lata, stała)"},
    "DOR": {"term": 24, "indexed": False, "nbp": True, "coupon": True, "flatFee": True, "defaultFee": 0.7, "label": "DOR (2 lata, stopa NBP)"},
    "ROR": {"term": 12, "indexed": False, "nbp": True, "coupon": True, "flatFee": True, "defaultFee": 0.5, "label": "ROR (1 rok, stopa NBP)"},
    "OTS": {"term": 3, "indexed": False, "nbp": False, "coupon": False, "flatFee": False, "defaultFee": 0.0, "label": "OTS (3 mies., stała)"},
}


def evaluate_polish_bond(
    bond_type: str,
    units: int,
    rate1_pct: float,
    margin_pct: float,
    cpi_assumption_pct: float,
    nbp_ref_pct: float,
    hold_months: int,
    early_fee_zl: float | None = None,
    account_type: str = "regular",  # 'regular' | 'IKE' | 'IKZE'
) -> dict:
    """
    Kalkulator wyceny i przedterminowego wykupu obligacji Skarbu Państwa
    (zgodnie z zasadami listów emisyjnych z rejestr-obligacji-main & open-portfel-main).
    """
    bt = bond_type.upper()
    meta = BOND_TYPES.get(bt)
    if not meta:
        raise ValueError(f"Nieznany typ obligacji: {bond_type}")
    units = max(1, int(units))
    term = meta["term"]
    months = max(1, min(term, int(hold_months)))
    matured = months >= term
    fee_per_bond = meta["defaultFee"] if early_fee_zl is None else max(0.0, float(early_fee_zl))
    tax_rate = 0.0 if account_type.upper() in ("IKE", "IKZE") else 0.19

    nominal = 100.0
    period_len = 1 if meta["nbp"] else (3 if bt == "OTS" else 12)
    full_periods = months // period_len
    partial = months - full_periods * period_len

    def rate_for(idx: int) -> float:
        if idx == 0 or (not meta["indexed"] and not meta["nbp"]):
            return rate1_pct / 100.0
        if meta["nbp"]:
            return (max(0.0, nbp_ref_pct) + margin_pct) / 100.0
        return (max(0.0, cpi_assumption_pct) + margin_pct) / 100.0

    coupons_gross = 0.0
    base = nominal
    for p in range(full_periods):
        r = rate_for(p)
        if meta["coupon"]:
            coupons_gross += round(nominal * r * period_len / 12.0, 2)
        else:
            base *= (1.0 + r * period_len / 12.0)

    accrued_current = 0.0
    if not matured and partial > 0:
        r = rate_for(full_periods)
        accrued_current = (nominal if meta["coupon"] else base) * r * partial / 12.0

    gross_total = (base + accrued_current + coupons_gross) if not meta["coupon"] else (nominal + accrued_current + coupons_gross)
    gross_interest = max(0.0, gross_total - nominal)

    if matured:
        fee = 0.0
    elif bt == "OTS":
        fee = accrued_current  # OTS przy wcześniejszym wykupie bez odsetek
    elif meta["flatFee"] and full_periods >= 1:
        fee = fee_per_bond
    else:
        fee = min(fee_per_bond, accrued_current)

    taxable = max(0.0, gross_interest - fee)
    belka_tax = round(taxable * tax_rate, 2)
    net_unit = round(gross_total - fee - belka_tax, 2)
    net_profit_total = round((net_unit - nominal) * units, 2)
    invested = nominal * units
    annualized_net_pct = round(((net_unit / nominal) ** (12.0 / months) - 1.0) * 100.0, 2)
    real_annual_pct = round((((net_unit / nominal) ** (12.0 / months)) / (1.0 + cpi_assumption_pct / 100.0) - 1.0) * 100.0, 2)

    return {
        "type": bt,
        "label": meta["label"],
        "units": units,
        "investedPln": round(invested, 2),
        "holdMonths": months,
        "matured": matured,
        "accountType": account_type.upper(),
        "grossUnitPln": round(gross_total, 2),
        "feeUnitPln": round(fee, 2),
        "taxUnitPln": belka_tax,
        "netUnitPln": net_unit,
        "netTotalPln": round(net_unit * units, 2),
        "netProfitPln": net_profit_total,
        "annualizedNetPct": annualized_net_pct,
        "realAnnualNetPct": real_annual_pct,
        "redeemWindowNote": "Standardowo: od 8. dnia po zakupie do 20 dni przed wykupem (nie dotyczy wypłaty z IKE/IKZE).",
    }


def compare_bond_swap(old_bond: dict, new_bond: dict) -> dict:
    """Porównuje opłacalność zerwania obecnych obligacji i zakupu nowych (rejestr-obligacji-main)."""
    old_res = evaluate_polish_bond(**old_bond)
    units_new = int(old_res["netTotalPln"] // 100.0)
    remainder = round(old_res["netTotalPln"] - units_new * 100.0, 2)
    new_params = dict(new_bond)
    new_params["units"] = max(1, units_new)
    new_res = evaluate_polish_bond(**new_params)
    delta_pln = round((new_res["netTotalPln"] + remainder) - old_res["netTotalPln"], 2)
    return {
        "old": old_res,
        "new": new_res,
        "newUnits": units_new,
        "remainderPln": remainder,
        "verdict": "WARTO ROZWAŻYĆ ZAMIANĘ" if delta_pln > 0 else "LEPIEJ TRZYMAĆ OBECNĄ SERIĘ",
        "differencePln": delta_pln,
    }


def bond_issues_from_csv_text(csv_text: str, limit: int = 250) -> list[dict]:
    """Parsuje zawartość pliku emisje.csv (separator ',' lub ';')."""
    text = (csv_text or "").lstrip("\ufeff").strip()
    if not text:
        return []
    first_line = text.splitlines()[0]
    delim = ";" if first_line.count(";") > first_line.count(",") else ","
    reader = csv.DictReader(io.StringIO(text), delimiter=delim)
    rows = []
    for r in reader:
        rows.append({
            "seria": (r.get("seria") or "").strip(),
            "rodzina": (r.get("rodzina") or "").strip(),
            "sprzedazOd": (r.get("sprzedaz_od") or "").strip(),
            "okres1Pct": (r.get("oprocentowanie_1_okres_pct") or "").strip(),
            "marzaPct": (r.get("marza_pct") or "").strip(),
            "oplataZl": (r.get("oplata_wykup_zl") or "").strip(),
            "isin": (r.get("isin") or "").strip(),
        })
    return rows[-limit:][::-1]


def load_local_bond_issues(limit: int = 40) -> list[dict]:
    """Wczytuje emisje z pc-app/data/emisje.csv lub z githubproject/obligacje-skarbowe-main/emisje.csv."""
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.dirname(here)
    candidates = [
        os.path.join(here, "data", "emisje.csv"),
        os.path.join(root, "githubproject", "obligacje-skarbowe-main", "emisje.csv"),
    ]
    csv_path = next((p for p in candidates if os.path.isfile(p)), None)
    if not csv_path:
        return []
    with open(csv_path, "r", encoding="utf-8-sig", newline="") as f:
        return bond_issues_from_csv_text(f.read(), limit=limit)


def load_local_bond_rates(limit: int = 60) -> list[dict]:
    """Wczytuje oprocentowanie z pc-app/data/oprocentowanie.csv lub githubproject/obligacje-skarbowe-main/oprocentowanie.csv."""
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.dirname(here)
    candidates = [
        os.path.join(here, "data", "oprocentowanie.csv"),
        os.path.join(root, "githubproject", "obligacje-skarbowe-main", "oprocentowanie.csv"),
    ]
    csv_path = next((p for p in candidates if os.path.isfile(p)), None)
    if not csv_path:
        return []
    with open(csv_path, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        rows = [dict(r) for r in reader]
    return rows[-limit:][::-1]


# ---------------------------------------------------------------------------
# 7. xtb-investment-tools-main & open-portfel-main — Parser XTB + Eksport CSV
# ---------------------------------------------------------------------------
SPLIT_QTY_RE = re.compile(r"(?:OPEN|CLOSE)\s+(?:BUY|SELL)\s+([\d./]+)(?:\s*@\s*([\d.,]+))?", re.IGNORECASE)


def parse_xtb_trade_comment(comment: str, fallback_value: float = 0.0, fallback_price: float = 0.0) -> tuple[float, float]:
    """Obsługuje notację częściowych realizacji XTB `1/100 @ 14.3130` (= 1 akcja, NIE 0.01!)."""
    m = SPLIT_QTY_RE.search(comment or "")
    if m:
        raw_qty = m.group(1)
        qty = float(raw_qty.split("/", 1)[0]) if "/" in raw_qty else float(raw_qty.replace(",", "."))
        price = float(m.group(2).replace(",", ".")) if m.group(2) else fallback_price
        if qty > 0:
            return qty, price
    qty = round(abs(fallback_value) / fallback_price, 6) if fallback_price > 0 else 0.0
    return qty, fallback_price


def classify_xtb_operation(op_type: str, comment: str = "") -> str:
    """Mapuje operację XTB Cash Operations na standardowy typ Wealthfolio."""
    text = f"{op_type} {comment}".lower()
    if "tax" in text or "podatek" in text:
        return "TAX"
    if "dividend" in text or "divident" in text or "dywidend" in text:
        return "DIVIDEND"
    if "interest" in text or "odsetk" in text:
        return "INTEREST"
    if "conversion" in text or "fee" in text or "commission" in text or "prowizj" in text:
        return "FEE"
    if "withdrawal" in text or "wypłata" in text:
        return "WITHDRAWAL"
    if "deposit" in text or "wpłata" in text or "transfer" in text:
        return "DEPOSIT"
    if "open sell" in text or "close sell" in text or ("sale" in text) or ("sell" in text and "close buy" in text):
        return "SELL"
    if "purchase" in text or "open buy" in text:
        return "BUY"
    return "OTHER"


def export_operations_to_wealthfolio_csv(operations: list[dict], currency: str = "PLN") -> str:
    """Generuje CSV kompatybilny z Wealthfolio (z xtb-investment-tools-main)."""
    buf = io.StringIO()
    writer = csv.DictWriter(
        buf,
        fieldnames=["date", "symbol", "quantity", "activityType", "unitPrice", "currency", "fee", "amount"],
    )
    writer.writeheader()
    for op in operations:
        act = classify_xtb_operation(op.get("type", ""), op.get("comment", ""))
        if act == "OTHER":
            continue
        amt = float(op.get("amount", 0.0))
        ticker = op.get("ticker", "").strip()
        if act in ("BUY", "SELL"):
            qty, price = parse_xtb_trade_comment(op.get("comment", ""), amt, float(op.get("price", 0.0)))
            writer.writerow({
                "date": op.get("date", ""),
                "symbol": ticker,
                "quantity": qty,
                "activityType": act,
                "unitPrice": price,
                "currency": op.get("currency", currency),
                "fee": op.get("fee", 0.0),
                "amount": "",
            })
        else:
            writer.writerow({
                "date": op.get("date", ""),
                "symbol": ticker if act == "DIVIDEND" and ticker else f"$CASH-{op.get('currency', currency)}",
                "quantity": 1,
                "activityType": act,
                "unitPrice": 1,
                "currency": op.get("currency", currency),
                "fee": 0,
                "amount": round(abs(amt), 2),
            })
    return buf.getvalue()

# ---------------------------------------------------------------------------
# 8. ROZSZERZENIE PEŁNEJ PARITY (Wszystkie brakujące funkcje z 14 repo)
# ---------------------------------------------------------------------------
US_HOLIDAYS_2025_2026 = {
    "2025-01-01", "2025-01-20", "2025-02-17", "2025-04-18", "2025-05-26",
    "2025-06-19", "2025-07-04", "2025-09-01", "2025-11-27", "2025-12-25",
    "2026-01-01", "2026-01-19", "2026-02-16", "2026-04-03", "2026-05-25",
    "2026-06-19", "2026-07-03", "2026-09-07", "2026-11-26", "2026-12-25",
}


def is_market_holiday(iso_date: str | None = None) -> dict:
    """Kalendarz świąt giełdowych (z xtb_trading_bot-master)."""
    d_str = iso_date or date.today().isoformat()
    d = date.fromisoformat(d_str)
    is_weekend = d.weekday() >= 5
    is_hol = d_str in US_HOLIDAYS_2025_2026
    return {
        "date": d_str,
        "isWeekend": is_weekend,
        "isHoliday": is_hol,
        "isTradingDay": not is_weekend and not is_hol,
        "reason": "Weekend" if is_weekend else ("Święto giełdowe USA" if is_hol else "Dzień sesyjny"),
    }


def filter_unique_currency_pairs(pair_signals: dict[str, str]) -> dict[str, str]:
    """
    Odtwarza get_unique_currency_pairs z XTB-autoTrader-master:
    eliminuje pary powielające tę samą walutę, aby uniknąć podwójnej ekspozycji.
    """
    used = set()
    selected = {}
    for pair, direction in pair_signals.items():
        if direction == "NEUTRAL" or len(pair) != 6:
            continue
        b, q = pair[:3], pair[3:6]
        if b not in used and q not in used:
            selected[pair] = direction
            used.add(b)
            used.add(q)
    return selected


def weekly_support_resistance(candles: list[dict], weeks: int = 3) -> dict:
    """Tygodniowe poziomy wsparcia i oporu (z XTB-autoTrader-master/tradingDefs.py Resistance)."""
    if not candles:
        return {"supports": [], "resistances": []}
    buckets: dict[tuple[int, int], list[dict]] = {}
    for c in candles:
        try:
            dt = date.fromisoformat(c["date"][:10])
        except Exception:
            continue
        iso = dt.isocalendar()
        buckets.setdefault((iso.year, iso.week), []).append(c)
    ordered = [buckets[k] for k in sorted(buckets.keys())][-max(1, weeks):]
    resistances = [round(max(x["high"] for x in w), 4) for w in ordered]
    supports = [round(min(x["low"] for x in w), 4) for w in ordered]
    return {"supports": supports, "resistances": resistances}


def rank_polish_bonds(
    amount_pln: float,
    hold_months: int,
    cpi_pct: float,
    nbp_ref_pct: float,
    account_type: str = "regular",
    offers: dict[str, tuple[float, float]] | None = None,
) -> list[dict]:
    """
    Widok „Co kupić?” z rejestr-obligacji-main: porównuje wszystkie serie obligacji
    skarbowych na rękę (nominalnie i realnie) dla podanej kwoty, okresu i podatku.
    """
    if offers is None:
        offers = {
            "EDO": (6.60, 2.00),
            "COI": (6.20, 1.50),
            "TOS": (5.95, 0.00),
            "DOR": (5.85, 0.50),
            "ROR": (5.75, 0.00),
            "OTS": (3.00, 0.00),
        }
    units = max(1, int(amount_pln // 100.0))
    ranked = []
    for bt, (r1, margin) in offers.items():
        res = evaluate_polish_bond(
            bond_type=bt,
            units=units,
            rate1_pct=r1,
            margin_pct=margin,
            cpi_assumption_pct=cpi_pct,
            nbp_ref_pct=nbp_ref_pct,
            hold_months=hold_months,
            account_type=account_type,
        )
        ranked.append(res)
    ranked.sort(key=lambda x: x["netTotalPln"], reverse=True)
    return ranked


def generate_bond_ics(bonds: list[dict]) -> str:
    """Generuje kalendarz .ics terminów wykupu obligacji (z rejestr-obligacji-main)."""
    lines = [
        "BEGIN:VCALENDAR",
        "VERSION:2.0",
        "PRODID:-//XTB Analizator PRO//Obligacje//PL",
    ]
    for idx, b in enumerate(bonds):
        code = str(b.get("code", "EDO")).upper()
        units = int(b.get("units", 1))
        maturity = str(b.get("maturity", date.today().isoformat())).replace("-", "")[:8]
        if len(maturity) == 6:
            maturity += "01"
        lines.extend([
            "BEGIN:VEVENT",
            f"UID:xtb-bond-{code}-{idx}@local",
            f"DTSTART;VALUE=DATE:{maturity}",
            f"SUMMARY:Wykup obligacji {code} ({units} szt.)",
            f"DESCRIPTION:Szacowana wartość nominalna: {units * 100} PLN",
            "END:VEVENT",
        ])
    lines.append("END:VCALENDAR")
    return "\r\n".join(lines) + "\r\n"


def fifo_portfolio_review(
    operations: list[dict],
    currency: str = "PLN",
    broker_total_cash: float | None = None,
    anonymize: str = "none",  # 'none' | 'money-only' | 'relative' | 'private-holdings'
) -> dict:
    """
    Pełny silnik analizy raportu XTB (z xtb-investment-tools-main + open-portfel-main):
      - FIFO lot-matching dla zrealizowanego P/L
      - Przepływy pieniężne (wpłaty, wypłaty, dywidendy, odsetki, podatki, prowizje)
      - Income Quality (tax drag %)
      - Reconciliacja końcowej gotówki z raportem brokera
      - Tryby anonimizacji (money-only, relative, private-holdings)
    """
    ops = sorted(operations, key=lambda x: str(x.get("date", "")))
    lots: dict[str, list[list[float]]] = {}  # ticker -> [[qty, price], ...]
    realized_by_ticker: dict[str, float] = {}
    flows = {"deposits": 0.0, "withdrawals": 0.0, "dividends": 0.0, "interest": 0.0, "tax": 0.0, "fees": 0.0, "buys": 0.0, "sells": 0.0}
    ending_cash = 0.0

    for op in ops:
        act = classify_xtb_operation(op.get("type", ""), op.get("comment", ""))
        amt = float(op.get("amount", 0.0))
        ticker = str(op.get("ticker", "")).strip() or "UNKNOWN"
        ending_cash += amt
        if act == "DEPOSIT":
            flows["deposits"] += amt
        elif act == "WITHDRAWAL":
            flows["withdrawals"] += abs(amt)
        elif act == "DIVIDEND":
            flows["dividends"] += amt
        elif act == "INTEREST":
            flows["interest"] += amt
        elif act == "TAX":
            flows["tax"] += abs(amt)
        elif act == "FEE":
            flows["fees"] += abs(amt)
        elif act == "BUY":
            qty, price = parse_xtb_trade_comment(op.get("comment", ""), amt, float(op.get("price", 0.0)))
            flows["buys"] += abs(amt) if amt else qty * price
            if qty > 0:
                lots.setdefault(ticker, []).append([qty, price])
        elif act == "SELL":
            qty, price = parse_xtb_trade_comment(op.get("comment", ""), amt, float(op.get("price", 0.0)))
            flows["sells"] += abs(amt) if amt else qty * price
            rem = qty
            realized = 0.0
            q_lots = lots.get(ticker, [])
            while rem > 1e-9 and q_lots:
                lot = q_lots[0]
                take = min(rem, lot[0])
                realized += take * (price - lot[1])
                lot[0] -= take
                rem -= take
                if lot[0] <= 1e-9:
                    q_lots.pop(0)
            realized_by_ticker[ticker] = round(realized_by_ticker.get(ticker, 0.0) + realized, 2)

    holdings = []
    total_cost = 0.0
    for ticker, q_lots in lots.items():
        sh = sum(l[0] for l in q_lots)
        cb = sum(l[0] * l[1] for l in q_lots)
        if sh > 1e-9:
            total_cost += cb
            holdings.append({"ticker": ticker, "shares": round(sh, 4), "avgCost": round(cb / sh, 4), "costBasis": round(cb, 2)})
    holdings.sort(key=lambda x: x["costBasis"], reverse=True)
    for idx, h in enumerate(holdings):
        h["allocationPct"] = round(h["costBasis"] / total_cost * 100.0, 2) if total_cost > 0 else 0.0
        if anonymize == "private-holdings":
            h["ticker"] = f"POZYCJA #{idx + 1}"
        if anonymize in ("money-only", "relative", "private-holdings"):
            h["costBasis"] = None
            h["avgCost"] = None
        if anonymize in ("relative", "private-holdings"):
            h["shares"] = None

    gross_income = flows["dividends"] + flows["interest"]
    tax_drag = round(flows["tax"] / gross_income * 100.0, 2) if gross_income > 0 else 0.0
    top1 = holdings[0]["allocationPct"] if holdings else 0.0
    top3 = round(sum(h["allocationPct"] for h in holdings[:3]), 2)
    recon_diff = round(ending_cash - broker_total_cash, 2) if broker_total_cash is not None else None
    recon_ok = (abs(recon_diff) <= 0.01) if recon_diff is not None else None

    hide_money = anonymize in ("money-only", "relative", "private-holdings")
    return {
        "currency": currency,
        "anonymize": anonymize,
        "holdings": holdings,
        "realizedPlByTicker": {} if hide_money else realized_by_ticker,
        "totalRealizedPl": None if hide_money else round(sum(realized_by_ticker.values()), 2),
        "endingCash": None if hide_money else round(ending_cash, 2),
        "reconciliation": {"brokerTotal": None if hide_money else broker_total_cash, "diff": None if hide_money else recon_diff, "ok": recon_ok},
        "cashFlows": {k: (None if hide_money else round(v, 2)) for k, v in flows.items()},
        "incomeQuality": {
            "grossIncome": None if hide_money else round(gross_income, 2),
            "netIncome": None if hide_money else round(gross_income - flows["tax"], 2),
            "taxDragPct": tax_drag,
        },
        "concentration": {"top1Pct": top1, "top3Pct": top3, "over20Count": sum(1 for h in holdings if h["allocationPct"] > 20.0)},
    }


def export_portfolio_performance_csvs(operations: list[dict], securities_acc: str = "XTB", cash_acc: str = "XTB (PLN)", currency: str = "PLN") -> dict:
    """
    Dwuczęściowy eksport CSV (UTF-8, średnik) do Portfolio Performance
    z xtb-investment-tools-main/portfolio_performance_exporter.py.
    """
    p_buf = io.StringIO()
    a_buf = io.StringIO()
    p_w = csv.writer(p_buf, delimiter=";")
    a_w = csv.writer(a_buf, delimiter=";")
    p_w.writerow(["Date", "Type", "Shares", "Ticker Symbol", "Security Name", "Value", "Fees", "Taxes", "Securities Account", "Cash Account"])
    a_w.writerow(["Date", "Type", "Value", "Ticker Symbol", "Security Name", "Shares", "Gross Amount", "Currency Gross Amount", "Cash Account", "Offset Account"])

    for op in operations:
        act = classify_xtb_operation(op.get("type", ""), op.get("comment", ""))
        d = op.get("date", "")
        ticker = str(op.get("ticker", "")).strip()
        amt = abs(float(op.get("amount", 0.0)))
        if act in ("BUY", "SELL"):
            qty, _ = parse_xtb_trade_comment(op.get("comment", ""), amt, float(op.get("price", 0.0)))
            p_w.writerow([d, "Buy" if act == "BUY" else "Sell", qty, ticker, ticker, f"{amt:.2f}", f"{float(op.get('fee', 0.0)):.2f}", "0.00", securities_acc, cash_acc])
        elif act in ("DEPOSIT", "WITHDRAWAL", "DIVIDEND", "INTEREST", "TAX", "FEE"):
            pp_type = {"DEPOSIT": "Deposit", "WITHDRAWAL": "Removal", "DIVIDEND": "Dividend", "INTEREST": "Interest", "TAX": "Taxes", "FEE": "Fees"}[act]
            a_w.writerow([d, pp_type, f"{amt:.2f}", ticker, ticker, "", f"{amt:.2f}", op.get("currency", currency), cash_acc, ""])
    return {"portfolioTransactionsCsv": p_buf.getvalue(), "accountTransactionsCsv": a_buf.getvalue()}


def calculate_twr(snapshots: list[dict]) -> dict | None:
    """
    Time-Weighted Return (TWR) z kolejnych wycen portfela:
    [{"date": "2026-01-01", "value": 10000, "cashFlow": 0}, ...]
    Każdy cashFlow oznacza dopłatę (+) lub wypłatę (-) tuż przed wyceną w danym punkcie.
    """
    clean = []
    for s in snapshots or []:
        try:
            d = str(s.get("date", "")).strip()
            v = float(s.get("value", 0.0))
            cf = float(s.get("cashFlow", 0.0))
            clean.append({"date": d, "value": v, "cashFlow": cf})
        except (TypeError, ValueError):
            continue
    clean.sort(key=lambda x: x["date"])
    if len(clean) < 2:
        return None
    growth = 1.0
    sub_returns = []
    for i in range(1, len(clean)):
        start_v = clean[i - 1]["value"]
        end_v = clean[i]["value"]
        cf = clean[i]["cashFlow"]
        if start_v <= 0:
            continue
        r = ((end_v - cf) / start_v) - 1.0
        growth *= (1.0 + r)
        sub_returns.append({"from": clean[i - 1]["date"], "to": clean[i]["date"], "returnPct": round(r * 100.0, 2)})
    if not sub_returns:
        return None
    total_pct = round((growth - 1.0) * 100.0, 2)
    try:
        days = max(1, (date.fromisoformat(clean[-1]["date"][:10]) - date.fromisoformat(clean[0]["date"][:10])).days)
        ann_pct = round(((growth ** (365.0 / days)) - 1.0) * 100.0, 2)
    except Exception:
        ann_pct = total_pct
    return {"twrPct": total_pct, "annualizedTwrPct": ann_pct, "periods": sub_returns}


def _to_float_pl(raw) -> float:
    s = str(raw or "").strip().replace("\xa0", "").replace(" ", "")
    if not s:
        return 0.0
    if "," in s and "." in s:
        if s.rfind(",") > s.rfind("."):
            s = s.replace(".", "").replace(",", ".")
        else:
            s = s.replace(",", "")
    elif "," in s:
        s = s.replace(",", ".")
    return float(s)


def parse_xtb_csv_text(csv_text: str, default_currency: str = "PLN") -> list[dict]:
    """
    Parsuje wyeksportowany plik CSV z historii operacji XTB (PL lub EN, ',' lub ';').
    Obsługuje kolumny: Date/Time/Data/Czas, Type/Typ, Ticker/Symbol, Comment/Komentarz, Amount/Kwota, Currency/Waluta.
    """
    text = (csv_text or "").lstrip("\ufeff").strip()
    if not text:
        return []
    first_line = text.splitlines()[0]
    delim = ";" if first_line.count(";") >= first_line.count(",") else ","
    reader = csv.DictReader(io.StringIO(text), delimiter=delim)
    ops = []
    for row in reader:
        norm = {(k or "").strip().lower(): (v or "").strip() for k, v in row.items()}
        d_raw = norm.get("date") or norm.get("time") or norm.get("date/time") or norm.get("data") or norm.get("czas") or ""
        t_raw = norm.get("type") or norm.get("typ") or ""
        if not t_raw and not d_raw:
            continue
        amt_raw = norm.get("amount") or norm.get("kwota") or norm.get("value") or norm.get("wartość") or "0"
        try:
            amt = _to_float_pl(amt_raw)
        except ValueError:
            amt = 0.0
        ticker = norm.get("ticker") or norm.get("symbol") or norm.get("instrument") or ""
        comment = norm.get("comment") or norm.get("komentarz") or norm.get("opis") or ""
        cur = (norm.get("currency") or norm.get("waluta") or default_currency).upper()
        fee_raw = norm.get("fee") or norm.get("prowizja") or "0"
        try:
            fee = abs(_to_float_pl(fee_raw))
        except ValueError:
            fee = 0.0
        price_raw = norm.get("price") or norm.get("cena") or "0"
        try:
            price = _to_float_pl(price_raw)
        except ValueError:
            price = 0.0
        ops.append({
            "date": d_raw[:10],
            "type": t_raw,
            "ticker": ticker,
            "comment": comment,
            "amount": amt,
            "currency": cur,
            "fee": fee,
            "price": price,
        })
    return ops


def compare_benchmarks(
    portfolio_return_pct: float,
    years: float = 1.0,
    cpi_pct: float = 3.5,
    nbp_pct: float = 5.25,
    sp500_pct: float = 10.2,
    msci_world_pct: float = 8.9,
    live_returns: dict[str, float] | None = None,
) -> list[dict]:
    """Porównuje wynik portfela z benchmarkami (referencyjnymi lub pobranymi na żywo z Yahoo/Stooq)."""
    y = max(0.25, float(years))
    def cum(pa: float) -> float:
        return round(((1.0 + pa / 100.0) ** y - 1.0) * 100.0, 2)
    live = live_returns or {}
    sp_val = round(float(live["sp500"]), 2) if "sp500" in live and live["sp500"] is not None else cum(sp500_pct)
    sp_lbl = "S&P 500 (rynek)" if "sp500" in live and live["sp500"] is not None else "S&P 500 (referencja)"
    msci_val = round(float(live["msciWorld"]), 2) if "msciWorld" in live and live["msciWorld"] is not None else cum(msci_world_pct)
    msci_lbl = "MSCI World (rynek)" if "msciWorld" in live and live["msciWorld"] is not None else "MSCI World (referencja)"
    bms = [
        ("Twój portfel", round(portfolio_return_pct, 2)),
        (sp_lbl, sp_val),
        (msci_lbl, msci_val),
        ("Portfel 60/40", cum(0.6 * msci_world_pct + 0.4 * (nbp_pct + 0.5))),
        ("Obligacje EDO (szac.)", cum(cpi_pct + 2.0)),
        ("Lokata / NBP ref.", cum(nbp_pct)),
        ("Inflacja CPI", cum(cpi_pct)),
        ("Inflacja CPI + 2%", cum(cpi_pct + 2.0)),
    ]
    return [
        {"name": name, "returnPct": val, "alphaVsPortfolioPct": round(portfolio_return_pct - val, 2)}
        for name, val in bms
    ]


# ---------------------------------------------------------------------------
# 9. PEŁNY PORT POZOSTAŁYCH MODUŁÓW Z githubproject/
#    - open-portfel-main: mBank eMakler CSV, Revolut CSV, Annual returns
#    - XTB-autoTrader-master: słownik kierunków makro i walut krajów
#    - rejestr-obligacji-main: harmonogram wykupu rok po roku
#    - xapi-master: grupowanie rodzin zleceń (getFamilyMaps)
# ---------------------------------------------------------------------------
COUNTRY_CURRENCIES = {
    "EU": "EUR", "NZ": "NZD", "AU": "AUD", "GB": "GBP", "US": "USD",
    "FR": "EUR", "JP": "JPY", "CN": "CNY", "DE": "EUR", "CA": "CAD",
    "PL": "PLN", "CH": "CHF", "ES": "EUR", "RO": "RON", "IT": "EUR",
}

MACRO_DIRECTIONS = {
    "Non-Farm Employment Change": "Better Up",
    "NFP USA": "Better Up",
    "Private Payrolls": "Better Up",
    "ADP National Employment Report": "Better Up",
    "Unemployment Rate": "Better Down",
    "Weekly Jobless Claims": "Better Down",
    "Jobless Claims Change": "Better Down",
    "CPI Y/Y": "Better Up",
    "CPI M/M": "Better Up",
    "Core CPI Y/Y": "Better Up",
    "Core CPI M/M": "Better Up",
    "Consumer Price Index Y/Y": "Better Up",
    "Harmonised Index of Consumer Prices Y/Y": "Better Up",
    "HICP Flash Y/Y": "Better Up",
    "PCE Core Y/Y": "Better Up",
    "PCE Core M/M": "Better Up",
    "GDP Y/Y": "Better Up",
    "GDP s.a. Y/Y": "Better Up",
    "GDP (Annualized)": "Better Up",
    "Retail Sales M/M": "Better Up",
    "Retail Sales Y/Y": "Better Up",
    "Interest Rate Decision": "Better Up",
    "Fed Interest Rate Decision": "Better Up",
    "Reference Rate": "Better Up",
    "Deposit Facility Rate": "Better Up",
    "Official Bank Rate": "Better Up",
    "Bank of Japan Rate Decision": "Better Up",
    "Manufacturing PMI": "Better Up",
    "Services PMI": "Better Up",
    "ISM Manufacturing Index": "Better Up",
    "ISM Non-Manufacturing Index": "Better Up",
    "Ifo Business Climate": "Better Up",
    "ZEW Economic Sentiment": "Better Up",
    "CB Consumer Confidence Index": "Better Up",
    "University of Michigan Consumer Sentiment": "Better Up",
    "Crude Oil Stocks - Weekly Change": "Better Down",
    "Crude Oil Stocks (API) - Weekly Change": "Better Down",
    "EIA Natural Gas Storage": "Better Down",
}


def resolve_macro_event_defaults(ev: dict) -> dict:
    """Uzupełnia walutę po kodzie kraju i kierunek z słownika XTB-autoTrader-master."""
    out = dict(ev)
    if not out.get("currency") and out.get("country"):
        out["currency"] = COUNTRY_CURRENCIES.get(str(out["country"]).upper(), "")
    if not out.get("direction") and out.get("title"):
        t = str(out["title"])
        out["direction"] = MACRO_DIRECTIONS.get(t, "Better Up")
    return out


def parse_mbank_csv_text(csv_text: str) -> dict:
    """Importer historii transakcji mBank eMakler (z open-portfel-main/src/importers/mbank.ts)."""
    lines = (csv_text or "").lstrip("\ufeff").splitlines()
    acc_no = None
    hdr_idx = -1
    for i, ln in enumerate(lines):
        if ln.startswith("#Nr rachunku mBM") and i + 1 < len(lines):
            acc_no = lines[i + 1].strip()
        if ln.startswith("Czas transakcji;"):
            hdr_idx = i
            break
    if hdr_idx < 0:
        raise ValueError('Nie znaleziono nagłówka "Czas transakcji;..." (format mBank eMakler).')
    ops = []
    warnings = []
    for ln in lines[hdr_idx + 1:]:
        if not ln.strip():
            continue
        c = ln.split(";")
        if len(c) < 11:
            continue
        czas, papier, gielda, ks, liczba, kurs, wal_kurs, prowizja, wal_prow, wartosc, wal_wart = c[:11]
        m = re.match(r"^(\d{2})\.(\d{2})\.(\d{4})\s+(\d{2}:\d{2})", czas.strip())
        if not m:
            warnings.append(f"Nieczytelna data: {czas}")
            continue
        d_iso = f"{m.group(3)}-{m.group(2)}-{m.group(1)}"
        qty = _to_float_pl(liczba)
        price = _to_float_pl(kurs)
        value = _to_float_pl(wartosc)
        fee = _to_float_pl(prowizja)
        is_buy = ks.strip().upper() == "K"
        amt = -(value + fee) if is_buy else (value - fee)
        side_str = "BUY" if is_buy else "SELL"
        ops.append({
            "date": d_iso,
            "type": "Stock purchase" if is_buy else "Stock sell",
            "ticker": papier.strip(),
            "comment": f"OPEN {side_str} {qty} @ {price}",
            "amount": round(amt, 2),
            "currency": wal_wart.strip() or wal_kurs.strip() or "PLN",
            "fee": round(fee, 2),
            "price": price,
            "note": f"{papier.strip()} {gielda.strip()}",
        })
    return {"broker": "mbank", "account": acc_no, "operations": ops, "count": len(ops), "warnings": warnings}


def parse_revolut_csv_text(csv_text: str, default_currency: str = "PLN") -> dict:
    """Importer wyciągu Revolut X / Revolut crypto (z open-portfel-main/src/importers/revolut.ts)."""
    lines = [ln for ln in (csv_text or "").lstrip("\ufeff").splitlines() if ln.strip()]
    if len(lines) < 2:
        raise ValueError("Plik Revolut jest pusty.")
    reader = csv.DictReader(io.StringIO("\n".join(lines)))
    headers = {(h or "").strip().lower() for h in (reader.fieldnames or [])}
    ops = []
    warnings = []

    def _money(s: str) -> tuple[float, str]:
        txt = str(s or "").strip()
        m_cur = re.search(r"\b([A-Z]{3})\b", txt)
        cur = m_cur.group(1) if m_cur else ("PLN" if "zł" in txt else ("EUR" if "€" in txt else ("USD" if "$" in txt else default_currency)))
        num = re.sub(r"[^\d.,-]", "", txt)
        return _to_float_pl(num), cur

    if {"symbol", "type", "quantity"}.issubset(headers):
        for r in reader:
            norm = {(k or "").strip().lower(): (v or "").strip() for k, v in r.items()}
            t = norm.get("type", "").lower()
            if t not in ("buy", "sell"):
                warnings.append(f"Pominięto typ: {norm.get('type')} {norm.get('symbol')}")
                continue
            sym = norm.get("symbol", "")
            qty = abs(_to_float_pl(norm.get("quantity", "0")))
            val, cur = _money(norm.get("value", "0"))
            fee, _ = _money(norm.get("fees", "0"))
            price = round(abs(val) / qty, 4) if qty > 0 else 0.0
            d_raw = norm.get("date", "")
            m_d = re.search(r"(\d{4}-\d{2}-\d{2})", d_raw)
            d_iso = m_d.group(1) if m_d else d_raw[:10]
            is_buy = t == "buy"
            cash = -(abs(val) + abs(fee)) if is_buy else (abs(val) - abs(fee))
            side_str = "BUY" if is_buy else "SELL"
            ops.append({
                "date": d_iso,
                "type": "Stock purchase" if is_buy else "Stock sell",
                "ticker": sym,
                "comment": f"OPEN {side_str} {qty} @ {price}",
                "amount": round(cash, 2),
                "currency": cur,
                "fee": round(abs(fee), 2),
                "price": price,
            })
            ops.append({
                "date": d_iso,
                "type": "Deposit" if is_buy else "Withdrawal",
                "ticker": "",
                "comment": "Auto przepływ Revolut",
                "amount": round(-cash, 2),
                "currency": cur,
                "fee": 0.0,
                "price": 0.0,
            })
    elif {"started date", "currency"}.issubset(headers):
        for r in reader:
            norm = {(k or "").strip().lower(): (v or "").strip() for k, v in r.items()}
            if norm.get("state", "").upper() != "COMPLETED":
                continue
            if norm.get("type", "").upper() != "EXCHANGE":
                continue
            sym = norm.get("currency", "")
            amt = _to_float_pl(norm.get("amount", "0"))
            fiat = abs(_to_float_pl(norm.get("fiat amount", "0")))
            fee = abs(_to_float_pl(norm.get("fee", "0")))
            cur = norm.get("base currency") or default_currency
            d_iso = (norm.get("completed date") or norm.get("started date") or "")[:10]
            is_buy = amt >= 0
            qty = abs(amt)
            price = round(fiat / qty, 4) if qty > 0 else 0.0
            cash = -(fiat + fee) if is_buy else (fiat - fee)
            side_str = "BUY" if is_buy else "SELL"
            ops.append({"date": d_iso, "type": "Stock purchase" if is_buy else "Stock sell", "ticker": sym, "comment": f"OPEN {side_str} {qty} @ {price}", "amount": round(cash, 2), "currency": cur, "fee": round(fee, 2), "price": price})
            ops.append({"date": d_iso, "type": "Deposit" if is_buy else "Withdrawal", "ticker": "", "comment": "Auto przepływ Revolut", "amount": round(-cash, 2), "currency": cur, "fee": 0.0, "price": 0.0})
    else:
        raise ValueError("Nierozpoznany nagłówek CSV Revolut.")
    return {"broker": "revolut", "operations": ops, "count": len(ops), "warnings": warnings}


def parse_broker_csv_auto(csv_text: str, default_currency: str = "PLN") -> dict:
    """Automatycznie rozpoznaje format CSV: mBank eMakler, Revolut lub XTB."""
    head = (csv_text or "").lstrip("\ufeff")[:600].lower()
    if "czas transakcji;" in head or "#nr rachunku mbm" in head:
        return parse_mbank_csv_text(csv_text)
    if ("symbol,type,quantity" in head) or ("started date" in head and "fiat amount" in head):
        return parse_revolut_csv_text(csv_text, default_currency)
    ops = parse_xtb_csv_text(csv_text, default_currency)
    return {"broker": "xtb", "operations": ops, "count": len(ops), "warnings": []}


def annual_returns_breakdown(operations: list[dict]) -> list[dict]:
    """Rozbicie przepływów i aktywności rok po roku (z open-portfel-main/web/src/views/Annual.tsx)."""
    years: dict[str, dict] = {}
    for op in operations or []:
        y = str(op.get("date", ""))[:4]
        if not re.match(r"^\d{4}$", y):
            continue
        b = years.setdefault(y, {"year": y, "deposits": 0.0, "withdrawals": 0.0, "dividends": 0.0, "interest": 0.0, "taxes": 0.0, "fees": 0.0, "buys": 0.0, "sells": 0.0})
        act = classify_xtb_operation(op.get("type", ""), op.get("comment", ""))
        amt = float(op.get("amount", 0.0))
        if act == "DEPOSIT":
            b["deposits"] += amt
        elif act == "WITHDRAWAL":
            b["withdrawals"] += abs(amt)
        elif act == "DIVIDEND":
            b["dividends"] += amt
        elif act == "INTEREST":
            b["interest"] += amt
        elif act == "TAX":
            b["taxes"] += abs(amt)
        elif act == "FEE":
            b["fees"] += abs(amt)
        elif act == "BUY":
            b["buys"] += abs(amt)
        elif act == "SELL":
            b["sells"] += abs(amt)
    out = []
    for y in sorted(years.keys()):
        r = years[y]
        r = {k: (round(v, 2) if isinstance(v, float) else v) for k, v in r.items()}
        r["netIncome"] = round(r["dividends"] + r["interest"] - r["taxes"] - r["fees"], 2)
        out.append(r)
    return out


def bond_schedule(
    bond_type: str,
    units: int,
    rate1_pct: float,
    margin_pct: float,
    cpi_assumption_pct: float,
    nbp_ref_pct: float,
    account_type: str = "regular",
) -> list[dict]:
    """Harmonogram wartości netto i opłacalności wcześniejszego wykupu rok po roku (rejestr-obligacji-main)."""
    bt = bond_type.upper()
    meta = BOND_TYPES.get(bt)
    if not meta:
        raise ValueError(f"Nieznany typ obligacji: {bond_type}")
    term = meta["term"]
    checkpoints = [term] if term < 12 else list(range(12, term + 1, 12))
    if checkpoints[-1] != term:
        checkpoints.append(term)
    rows = []
    for m in checkpoints:
        r = evaluate_polish_bond(
            bond_type=bt,
            units=units,
            rate1_pct=rate1_pct,
            margin_pct=margin_pct,
            cpi_assumption_pct=cpi_assumption_pct,
            nbp_ref_pct=nbp_ref_pct,
            hold_months=m,
            account_type=account_type,
        )
        rows.append({
            "month": m,
            "year": round(m / 12.0, 2),
            "netTotalPln": r["netTotalPln"],
            "netProfitPln": r["netProfitPln"],
            "feeUnitPln": r["feeUnitPln"],
            "taxUnitPln": r["taxUnitPln"],
            "annualizedNetPct": r["annualizedNetPct"],
            "realAnnualNetPct": r["realAnnualNetPct"],
        })
    return rows


def group_order_families(positions: list[dict]) -> list[dict]:
    """
    Grupuje zlecenia TP1/TP2/TP3 w rodziny (wzorzec xapi-master/src/trades/getFamilyMaps.ts).
    Oczekuje listy: [{"id": 1, "symbol": "GOLD", "side": "BUY", "openPrice": 2630, "sl": 2615, "comment": "KING_2630_TP1"}, ...]
    """
    families: dict[str, list[dict]] = {}
    for p in positions or []:
        cmt = str(p.get("comment") or "")
        key = re.sub(r"[_/\s-]*(TP\d+|PART\d+|#\d+)\s*$", "", cmt, flags=re.IGNORECASE).strip()
        if not key:
            key = f"{str(p.get('symbol', 'GOLD')).upper()}_{str(p.get('side', 'BUY')).upper()}_{p.get('openPrice', 0)}"
        families.setdefault(key, []).append(p)
    out = []
    for fam, items in families.items():
        sample = items[0]
        sl_check = calculate_family_trailing_sl(
            side=str(sample.get("side", "BUY")),
            open_price=float(sample.get("openPrice", 0.0)),
            close_price=float(sample.get("closePrice", sample.get("openPrice", 0.0))),
            current_sl=float(sample.get("sl", 0.0)),
        )
        out.append({
            "familyKey": fam,
            "symbol": sample.get("symbol"),
            "side": sample.get("side"),
            "count": len(items),
            "totalVolume": round(sum(float(x.get("volume", 0.0)) for x in items), 4),
            "nextTrailingStage": sl_check["stage"],
            "suggestedFamilySl": sl_check["newStopLoss"],
            "orderIds": [x.get("id") for x in items],
        })
    return out
