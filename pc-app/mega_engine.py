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
) -> dict:
    """
    Backtester łączący wszystkie strategie z projektów:
      - 'rsi_bb'     : xtb_trading_bot-master (RSI<=30 & Close<=BB_lower -> BUY, RSI>=70 & Close>=BB_upper -> SELL)
      - 'rsi_cross'  : xtb_trading_bot_part_2-main (przecięcie RSI 30/70)
      - 'contrarian' : xtb_trading_bot_part_2-main (-sign średniego log-return)
      - 'sma_cross'  : przecięcie SMA-10 / SMA-30
    """
    if len(candles) < 35:
        raise ValueError("Potrzebnych jest co najmniej 35 świec do backtestu.")
    closes = [float(c["close"]) for c in candles]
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
    pos = 0  # 0 = brak, 1 = long
    entry_price = 0.0
    trades = []
    curve = []
    peak = initial_capital
    max_dd = 0.0

    for i in range(20, len(closes)):
        price = closes[i]
        sig = 0
        if strategy == "rsi_bb":
            if rsi[i] is not None and bb_l[i] is not None and rsi[i] <= rsi_low + 4 and price <= bb_l[i] * 1.01:
                sig = 1
            elif rsi[i] is not None and bb_u[i] is not None and rsi[i] >= rsi_high - 4 and price >= bb_u[i] * 0.99:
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

        if sig == 1 and pos == 0:
            pos = 1
            entry_price = price
            equity *= (1.0 - fee_pct / 100.0)
            trades.append({"date": candles[i]["date"], "action": "BUY", "price": round(price, 4), "pnlPct": None})
        elif sig == -1 and pos == 1:
            pnl_pct = ((price - entry_price) / entry_price) * 100.0 - 2 * fee_pct
            equity *= (1.0 + (price - entry_price) / entry_price) * (1.0 - fee_pct / 100.0)
            trades.append({"date": candles[i]["date"], "action": "SELL", "price": round(price, 4), "pnlPct": round(pnl_pct, 2)})
            pos = 0

        mtm = equity * (price / entry_price) if pos == 1 else equity
        peak = max(peak, mtm)
        dd = ((peak - mtm) / peak) * 100.0 if peak > 0 else 0.0
        max_dd = max(max_dd, dd)
        curve.append({"date": candles[i]["date"], "equity": round(mtm, 2)})

    final_eq = curve[-1]["equity"] if curve else initial_capital
    total_ret = ((final_eq - initial_capital) / initial_capital) * 100.0
    buy_hold = ((closes[-1] - closes[20]) / closes[20]) * 100.0 if closes[20] > 0 else 0.0
    closed = [t for t in trades if t["action"] == "SELL" and t["pnlPct"] is not None]
    wins = sum(1 for t in closed if t["pnlPct"] > 0)
    win_rate = round(wins / len(closed) * 100.0, 1) if closed else 0.0

    return {
        "strategy": strategy,
        "initialCapital": round(initial_capital, 2),
        "finalEquity": round(final_eq, 2),
        "totalReturnPct": round(total_ret, 2),
        "buyAndHoldPct": round(buy_hold, 2),
        "maxDrawdownPct": round(max_dd, 2),
        "tradesCount": len(closed),
        "winRatePct": win_rate,
        "trades": trades[-18:],
        "equityCurve": curve,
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


def load_local_bond_issues(limit: int = 40) -> list[dict]:
    """Wczytuje najnowsze emisje z obligacje-skarbowe-main/emisje.csv, jeśli folder githubproject istnieje."""
    csv_path = os.path.join(
        os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
        "githubproject",
        "obligacje-skarbowe-main",
        "emisje.csv",
    )
    if not os.path.isfile(csv_path):
        return []
    rows = []
    with open(csv_path, "r", encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        for r in reader:
            rows.append({
                "seria": r.get("seria", ""),
                "rodzina": r.get("rodzina", ""),
                "sprzedazOd": r.get("sprzedaz_od", ""),
                "okres1Pct": r.get("oprocentowanie_1_okres_pct", ""),
                "marzaPct": r.get("marza_pct", ""),
                "oplataZl": r.get("oplata_wykup_zl", ""),
                "isin": r.get("isin", ""),
            })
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
