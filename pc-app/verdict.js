(function (root, factory) {
  if (typeof module === "object" && module.exports) {
    module.exports = factory();
  } else {
    root.BykVerdict = factory();
  }
}(typeof self !== "undefined" ? self : this, function () {
  "use strict";

  const THRESHOLD = 58;

  const SCANDAL_RE = /\b(pozew|kara|uokik|knf|sec|oszustw\w*|afer\w*|fraud|lawsuit|investigation|antitrust|bankrupt\w*|default|sanction\w*|war|crash|recall|hack\w*|scandal\w*)\b/i;
  const CATALYST_RE = /\b(zysk\w*|rekord\w*|dywidend\w*|wzrost\w*|przejęci\w*|upgrade|beat|buyback|record|growth|profit\w*|surge|rally)\b/i;

  function smaAt(closes, period, idx) {
    if (!closes || idx < period - 1 || period <= 0) return null;
    let sum = 0;
    for (let i = idx - period + 1; i <= idx; i++) sum += closes[i];
    return sum / period;
  }

  function calcRsi14(closes) {
    if (!closes || closes.length < 16) return null;
    let avgG = 0, avgL = 0;
    for (let i = 1; i <= 14; i++) {
      const d = closes[i] - closes[i - 1];
      if (d > 0) avgG += d; else avgL -= d;
    }
    avgG /= 14;
    avgL /= 14;
    for (let i = 15; i < closes.length; i++) {
      const d = closes[i] - closes[i - 1];
      avgG = (avgG * 13 + (d > 0 ? d : 0)) / 14;
      avgL = (avgL * 13 + (d < 0 ? -d : 0)) / 14;
    }
    if (avgL === 0) return 100;
    const rs = avgG / avgL;
    return Number((100 - 100 / (1 + rs)).toFixed(2));
  }

  function calcAtrPct(candles) {
    if (!candles || candles.length < 15) return null;
    const trs = [];
    for (let i = 1; i < candles.length; i++) {
      const h = candles[i].high, l = candles[i].low, pc = candles[i - 1].close;
      trs.push(Math.max(h - l, Math.abs(h - pc), Math.abs(l - pc)));
    }
    const tail = trs.slice(-14);
    const atr = tail.reduce((a, b) => a + b, 0) / tail.length;
    const lastClose = candles[candles.length - 1].close || 1;
    return Number(((atr / lastClose) * 100).toFixed(2));
  }

  function evaluate(input) {
    const opts = input || {};
    const symbol = String(opts.symbol || "INSTRUMENT");
    const name = String(opts.name || symbol);
    const category = String(opts.category || "");
    const currency = String(opts.currency || "USD");
    const candles = Array.isArray(opts.candles) ? opts.candles : [];
    const ind = opts.indicators || {};
    const news = Array.isArray(opts.news) ? opts.news : [];

    const pros = [];
    const cons = [];
    let score = 50;

    if (candles.length < 20) {
      return {
        symbol,
        name,
        category,
        currency,
        verdict: "NIE",
        score: 40,
        threshold: THRESHOLD,
        confidenceLabel: "Za mało danych",
        balanceLabel: "Bilans argumentów (nie prawdopodobieństwo zysku)",
        summary: "Brak wystarczającej historii świec (min. 20 sesji) do rzetelnej oceny technicznej.",
        pros: [],
        cons: [{ title: "Brak pełnej historii", detail: "Pobrano mniej niż 20 świec dziennych.", weight: -10 }],
        metrics: { bars: candles.length },
        disclaimer: "Ocena ma charakter edukacyjny i analityczny. Nie stanowi porady inwestycyjnej ani gwarancji zysku."
      };
    }

    const closes = candles.map(c => Number(c.close));
    const highs = candles.map(c => Number(c.high));
    const n = closes.length;
    const lastClose = closes[n - 1];

    const sma20 = smaAt(closes, 20, n - 1);
    const sma50 = smaAt(closes, 50, n - 1);
    const sma200 = smaAt(closes, 200, n - 1);

    if (sma20 != null) {
      if (lastClose >= sma20) {
        score += 4;
        pros.push({ title: "Kurs nad SMA 20", detail: `Ostatnie zamknięcie (${lastClose.toFixed(2)}) jest nad średnią z 20 świec (${sma20.toFixed(2)}).`, weight: 4 });
      } else {
        score -= 4;
        cons.push({ title: "Kurs pod SMA 20", detail: `Ostatnie zamknięcie (${lastClose.toFixed(2)}) jest pod średnią z 20 świec (${sma20.toFixed(2)}).`, weight: -4 });
      }
    }

    // 1. Trend długoterminowy
    if (sma200 != null) {
      if (lastClose > sma200) {
        score += 12;
        pros.push({
          title: "Cena powyżej SMA 200",
          detail: `Kurs (${lastClose.toFixed(2)}) utrzymuje się nad 200-dniową średnią (${sma200.toFixed(2)}), co potwierdza trend wzrostowy.`,
          weight: 12
        });
      } else {
        score -= 11;
        cons.push({
          title: "Cena poniżej SMA 200",
          detail: `Kurs (${lastClose.toFixed(2)}) znajduje się pod 200-dniową średnią (${sma200.toFixed(2)}), co oznacza przewagę podaży w długim terminie.`,
          weight: -11
        });
      }
    }

    if (sma50 != null) {
      if (lastClose > sma50) {
        score += 7;
        pros.push({
          title: "Kurs nad SMA 50",
          detail: `Średnioterminowa średnia SMA 50 (${sma50.toFixed(2)}) działa jako wsparcie pod aktualną ceną.`,
          weight: 7
        });
      } else {
        score -= 7;
        cons.push({
          title: "Kurs pod SMA 50",
          detail: `Cena pozostaje poniżej średniej z 50 sesji (${sma50.toFixed(2)}).`,
          weight: -7
        });
      }
    }

    const ema9 = ind.ema9 != null ? Number(ind.ema9) : null;
    const ema21 = ind.ema21 != null ? Number(ind.ema21) : null;
    if (ema9 != null && ema21 != null && Number.isFinite(ema9) && Number.isFinite(ema21)) {
      if (ema9 >= ema21) {
        score += 4;
        pros.push({ title: "EMA 9 nad EMA 21", detail: `Szybsza średnia EMA 9 (${ema9.toFixed(2)}) jest nad EMA 21 (${ema21.toFixed(2)}).`, weight: 4 });
      } else {
        score -= 4;
        cons.push({ title: "EMA 9 pod EMA 21", detail: `Szybsza średnia EMA 9 (${ema9.toFixed(2)}) jest pod EMA 21 (${ema21.toFixed(2)}).`, weight: -4 });
      }
    }

    if (sma50 != null && sma200 != null) {
      if (sma50 > sma200) {
        score += 6;
        pros.push({
          title: "Układ Złotego Krzyża (SMA 50 > SMA 200)",
          detail: "Średnia 50-sesyjna przebiega powyżej 200-sesyjnej, co wzmacnia strukturę wzrostową.",
          weight: 6
        });
      } else {
        score -= 5;
        cons.push({
          title: "Układ Krzyża Śmierci (SMA 50 < SMA 200)",
          detail: "Średnia 50-sesyjna jest poniżej 200-sesyjnej, co ostrzega przed słabszym momentum.",
          weight: -5
        });
      }
    }

    // 2. RSI(14) & MACD
    const rsiArr = Array.isArray(ind.rsi14) ? ind.rsi14.filter(v => v != null) : [];
    const rsi14 = rsiArr.length ? Number(rsiArr[rsiArr.length - 1]) : calcRsi14(closes);
    if (rsi14 != null) {
      if (rsi14 >= 45 && rsi14 <= 66) {
        score += 7;
        pros.push({
          title: `Zdrowe momentum RSI (${rsi14.toFixed(1)})`,
          detail: "Wskaźnik RSI(14) jest w strefie konstruktywnej (45 do 66), bez skrajnego wykupienia.",
          weight: 7
        });
      } else if (rsi14 > 74) {
        score -= 7;
        cons.push({
          title: `Rynek wykupiony (RSI ${rsi14.toFixed(1)})`,
          detail: "Wysokie RSI powyżej 74 zwiększa ryzyko krótkoterminowej korekty lub realizacji zysków.",
          weight: -7
        });
      } else if (rsi14 < 32) {
        if (sma200 != null && lastClose > sma200) {
          score += 4;
          pros.push({
            title: `Strefa wyprzedania w trendzie wzrostowym (RSI ${rsi14.toFixed(1)})`,
            detail: "RSI poniżej 32 przy zachowanym trendzie długoterminowym często sprzyja odbiciu.",
            weight: 4
          });
        } else {
          score -= 5;
          cons.push({
            title: `Słabość i wyprzedanie (RSI ${rsi14.toFixed(1)})`,
            detail: "Niskie RSI w trendzie spadkowym może oznaczać silną presję sprzedających.",
            weight: -5
          });
        }
      }
    }

    const stochK = ind.stochK != null ? Number(ind.stochK) : null;
    const stochD = ind.stochD != null ? Number(ind.stochD) : null;
    if (stochK != null && stochD != null && Number.isFinite(stochK) && Number.isFinite(stochD)) {
      if (stochK > stochD) {
        score += 2;
        pros.push({ title: "Stochastic %K nad %D", detail: `Ostatni odczyt %K (${stochK.toFixed(1)}) jest nad %D (${stochD.toFixed(1)}); to krótkoterminowy sygnał momentum, nie prognoza.`, weight: 2 });
      } else if (stochK < stochD) {
        score -= 2;
        cons.push({ title: "Stochastic %K pod %D", detail: `Ostatni odczyt %K (${stochK.toFixed(1)}) jest pod %D (${stochD.toFixed(1)}); to krótkoterminowy sygnał momentum, nie prognoza.`, weight: -2 });
      }
    }

    const histArr = Array.isArray(ind.macdHist) ? ind.macdHist.filter(v => v != null) : [];
    if (histArr.length >= 2) {
      const hLast = Number(histArr[histArr.length - 1]);
      const hPrev = Number(histArr[histArr.length - 2]);
      if (hLast > 0 && hLast >= hPrev) {
        score += 5;
        pros.push({
          title: "Rosnący histogram MACD",
          detail: "MACD utrzymuje dodatnią dynamikę, co potwierdza przewagę kupujących.",
          weight: 5
        });
      } else if (hLast < 0 && hLast < hPrev) {
        score -= 5;
        cons.push({
          title: "Słabnący histogram MACD",
          detail: "Ujemny i pogłębiający się histogram MACD sygnalizuje wytracanie impetu.",
          weight: -5
        });
      }
    }

    // 3. ADX(14)
    const adx14 = ind.adx14 != null ? Number(ind.adx14) : null;
    const pdi = ind.plusDi != null ? Number(ind.plusDi) : null;
    const mdi = ind.minusDi != null ? Number(ind.minusDi) : null;
    if (adx14 != null && adx14 >= 24 && pdi != null && mdi != null) {
      if (pdi > mdi) {
        score += 5;
        pros.push({
          title: `Wyraźny trend wzrostowy (ADX ${adx14.toFixed(1)})`,
          detail: `Siła trendu ADX powyżej 24 przy przewadze popytu (DI+ ${pdi.toFixed(1)} > DI- ${mdi.toFixed(1)}).`,
          weight: 5
        });
      } else {
        score -= 6;
        cons.push({
          title: `Silny trend spadkowy (ADX ${adx14.toFixed(1)})`,
          detail: `Siła trendu ADX powyżej 24 przy przewadze podaży (DI- ${mdi.toFixed(1)} > DI+ ${pdi.toFixed(1)}).`,
          weight: -6
        });
      }
    }

    // 4. Stopa zwrotu 1Y/2Y, drawdown i zmienność ATR
    const returnBars = Math.min(252, n - 1);
    const returnPct = returnBars >= 20 && closes[n - 1 - returnBars] > 0
      ? ((lastClose / closes[n - 1 - returnBars]) - 1) * 100
      : null;
    if (returnPct != null) {
      const returnStart = candles[n - 1 - returnBars]?.date || "data początkowa niepodana";
      const returnEnd = candles[n - 1]?.date || "data końcowa niepodana";
      if (returnPct >= 10) {
        score += 5;
        pros.push({
          title: `Dodatnia stopa zwrotu w badanym okresie (+${returnPct.toFixed(1)}%)`,
          detail: `Zmiana zamknięcia od ${returnStart} do ${returnEnd} wyniosła +${returnPct.toFixed(1)}% (${returnBars} odstępów między świecami).`,
          weight: 5
        });
      } else if (returnPct <= -12) {
        score -= 5;
        cons.push({
          title: `Ujemna stopa zwrotu w badanym okresie (${returnPct.toFixed(1)}%)`,
          detail: `Zmiana zamknięcia od ${returnStart} do ${returnEnd} wyniosła ${returnPct.toFixed(1)}% (${returnBars} odstępów między świecami).`,
          weight: -5
        });
      }
    }

    const peakWindow = highs.slice(-Math.min(252, n));
    const peak = Math.max.apply(null, peakWindow);
    const peakLocalIdx = peakWindow.indexOf(peak);
    const peakIdx = n - peakWindow.length + peakLocalIdx;
    const peakDate = candles[peakIdx]?.date || "data maksimum niepodana";
    const windowStart = candles[n - peakWindow.length]?.date || "data początkowa niepodana";
    const windowEnd = candles[n - 1]?.date || "data końcowa niepodana";
    const drawdownPct = peak > 0 ? ((peak - lastClose) / peak) * 100 : 0;
    if (drawdownPct > 28) {
      score -= 6;
      cons.push({
        title: `Obsunięcie od maksimum badanego okresu (-${drawdownPct.toFixed(1)}%)`,
        detail: `Ostatnie zamknięcie jest ${drawdownPct.toFixed(1)}% poniżej najwyższego maksimum świecy ${peakDate}; badane okno: ${windowStart}–${windowEnd} (${peakWindow.length} świec).`,
        weight: -6
      });
    } else if (drawdownPct <= 8) {
      score += 4;
      pros.push({
        title: `Blisko maksimum badanego okresu (-${drawdownPct.toFixed(1)}%)`,
        detail: `Ostatnie zamknięcie jest ${drawdownPct.toFixed(1)}% poniżej najwyższego maksimum świecy ${peakDate} w oknie ${windowStart}–${windowEnd} (${peakWindow.length} świec).`,
        weight: 4
      });
    }

    const atrPct = calcAtrPct(candles);
    if (atrPct != null) {
      if (atrPct >= 3.2) {
        score -= 4;
        cons.push({
          title: `Wysoka zmienność historyczna (ATR ${atrPct.toFixed(2)}%)`,
          detail: `Średni rzeczywisty zakres ostatnich 14 świec wynosi ${atrPct.toFixed(2)}% ostatniego zamknięcia. To miara historyczna, nie prognoza straty.`,
          weight: -4
        });
      } else if (atrPct <= 1.25) {
        score += 2;
        pros.push({
          title: `Niska zmienność historyczna (ATR ${atrPct.toFixed(2)}%)`,
          detail: `Średni rzeczywisty zakres ostatnich 14 świec wynosi ${atrPct.toFixed(2)}% ostatniego zamknięcia. To miara historyczna, nie prognoza straty.`,
          weight: 2
        });
      }
    }

    // 5. ETF bonus za dywersyfikację
    if (category === "ETF") {
      score += 4;
      pros.push({
        title: "Dywersyfikacja portfelowa (ETF)",
        detail: "Koszyk wielu spółek lub aktywów ogranicza ryzyko pojedynczego emitenta.",
        weight: 4
      });
    }

    // 6. Skan wiadomości i afer
    let newsPos = 0, newsNeg = 0, scandalHits = 0, catalystHits = 0;
    const scandalTitles = [];
    for (let i = 0; i < news.length; i++) {
      const a = news[i] || {};
      const txt = `${a.title || ""} ${a.summary || ""}`;
      if (a.sent === "Pozytywny") newsPos++;
      else if (a.sent === "Negatywny") newsNeg++;
      if (SCANDAL_RE.test(txt)) {
        scandalHits++;
        if (scandalTitles.length < 2 && a.title) scandalTitles.push(String(a.title).slice(0, 80));
      }
      if (CATALYST_RE.test(txt)) catalystHits++;
    }

    if (scandalHits >= 2) {
      score -= 12;
      cons.push({
        title: `Wykryto sygnały ryzyka lub afer w mediach (${scandalHits})`,
        detail: scandalTitles.length ? `Przykłady: ${scandalTitles.join(" | ")}` : "Nagłówki zawierają wzmianki o pozwach, karach lub dochodzeniach.",
        weight: -12
      });
    } else if (scandalHits === 1) {
      score -= 5;
      cons.push({
        title: "Pojedynczy nagłówek podwyższonego ryzyka",
        detail: scandalTitles[0] || "Wykryto pojedynczą wzmiankę o ryzyku regulacyjnym lub prawnym.",
        weight: -5
      });
    }

    if (news.length >= 3) {
      if (newsPos >= newsNeg + 2) {
        score += 5;
        pros.push({
          title: `Przewaga pozytywnych depesz (${newsPos} vs ${newsNeg})`,
          detail: "Bieżące nagłówki medialne mają wyraźnie pozytywny wydźwięk.",
          weight: 5
        });
      } else if (newsNeg >= newsPos + 2) {
        score -= 5;
        cons.push({
          title: `Przewaga negatywnych depesz (${newsNeg} vs ${newsPos})`,
          detail: "Ostatnie wiadomości rynkowe obciążają sentyment wokół instrumentu.",
          weight: -5
        });
      }
    }

    if (catalystHits >= 2 && scandalHits === 0) {
      score += 4;
      pros.push({
        title: `Katalizatory wynikowe lub dywidendowe (${catalystHits})`,
        detail: "W mediach pojawiają się informacje o zyskach, dywidendach lub podniesieniach rekomendacji.",
        weight: 4
      });
    }

    score = Math.max(5, Math.min(96, Math.round(score)));
    const verdict = score >= THRESHOLD ? "TAK" : "NIE";
    const confidenceLabel = score >= 74
      ? "Mocne TAK"
      : score >= THRESHOLD
        ? "Umiarkowane TAK"
        : score >= 48
          ? "Blisko progu (NIE)"
          : "Wyraźne NIE";

    if (!pros.length) {
      pros.push({
        title: "Brak wyraźnych przewag technicznych",
        detail: "W bieżących danych przeważają czynniki ostrożnościowe.",
        weight: 0
      });
    }
    if (!cons.length) {
      cons.push({
        title: "Standardowe ryzyko rynkowe",
        detail: "Każdy instrument podlega wahaniom makroekonomicznym i kursowym.",
        weight: 0
      });
    }

    const summary = verdict === "TAK"
      ? `Bilans sygnałów dla ${symbol}: ${score}/100. Wynik przekracza próg ${THRESHOLD}/100, więc reguły wskazują TAK do dalszego sprawdzenia.`
      : `Bilans sygnałów dla ${symbol}: ${score}/100. Wynik nie osiąga progu ${THRESHOLD}/100, więc reguły wskazują NIE.`;

    return {
      symbol,
      name,
      category,
      currency,
      verdict,
      score,
      threshold: THRESHOLD,
      confidenceLabel,
      balanceLabel: "Bilans argumentów (nie prawdopodobieństwo zysku)",
      summary,
      pros: pros.slice(0, 6),
      cons: cons.slice(0, 6),
      metrics: {
        bars: n,
        lastClose: Number(lastClose.toFixed(4)),
        sma50: sma50 != null ? Number(sma50.toFixed(4)) : null,
        sma200: sma200 != null ? Number(sma200.toFixed(4)) : null,
        rsi14,
        adx14,
        atrPct,
        returnPct: returnPct != null ? Number(returnPct.toFixed(2)) : null,
        returnBars,
        drawdownPct: Number(drawdownPct.toFixed(2)),
        newsPos,
        newsNeg,
        scandalHits
      },
      disclaimer: "Ocena ma charakter edukacyjny i analityczny. Nie stanowi porady inwestycyjnej ani gwarancji zysku."
    };
  }

  return { THRESHOLD, evaluate };
}));
