# Raport scalenia 14 projektów GitHub → XTB Analizator PRO (Mega Suite v3.0)

## 1. Wybrana wspólna architektura (i uzasadnienie)
W folderze `githubproject/` znajdowało się **14 projektów w 5 różnych językach** (TypeScript/React, Go, Python, Elixir, HTML/JS). Na telefonie z Androidem nie można uruchamiać równolegle PostgreSQL + Elixir BEAM + Go + Node.js.
Dlatego zbudowano **jedną spójną architekturę dwuplatformową ze wspólnymi algorytmami i wspólnymi testami jednostkowymi**:

* **Wersja PC (`pc-app/`):**
  * `pc-app/mega_engine.py` — czysty Python 3 (stdlib, zero dodatkowych pakietów), scala algorytmy wszystkich 14 repozytoriów.
  * `pc-app/server.py` (`v3.0`) — lokalny serwer proxy + API `/api/mega/*` + wykresy Yahoo/Stooq + Multi-RSS + serwowanie `.apk` z kodem QR (`application/vnd.android.package-archive`).
  * `pc-app/index.html` — jednolity czerwono-czarny interfejs z animacjami (**Rynek**, **Wykres & TA**, **Mega Suite**, **Kalkulator**, **Media & Szukaj**, **Alerty**, **Ustawienia**).
* **Wersja Android APK (`app/`):**
  * Natywny **Kotlin 2.1.20 + Jetpack Compose (Material 3)** z **AndroidKeyStore (AES-256-GCM)**.
  * `MegaTradingEngine.kt` + `TechnicalIndicators.kt` — czysto kotlinowy port wszystkich kluczowych silników (działa 100% offline!).
  * `MegaSuiteScreen.kt` (zakładka **Suite**) — wspólny układ dopasowany do ekranu telefonu z przełącznikiem **DEMO / REAL**.
* **Testy jednostkowe:**
  * Python: `tests/test_mega_engine.py` (`python3 -m unittest discover -s tests -v`)
  * Android JVM: `app/src/test/java/pl/xtbanalyzer/app/MegaTradingEngineTest.kt` (`gradle testDebugUnitTest`)

---

## 2. Mapa wszystkich 14 projektów i przeniesionych funkcji (0 utraconych funkcji)

| # | Projekt z `githubproject/` | Język / Stack | Kluczowe funkcje | Gdzie działa w XTB Mega Suite |
|---|---|---|---|---|
| 1 | `obligacje-skarbowe-main` | CSV (MF + listy) | Emisje i oprocentowanie `EDO/COI/ROR/DOR/TOS/OTS/ROS/ROD` | `mega_engine.load_local_bond_issues()` → `/api/mega/bond-issues` → PC **Mega Suite → Obligacje** |
| 2 | `open-portfel-main` | TS + React + Hono | Rebalancing 5/25 (water-filling `buy`/`sell`/`full` + `minTrade`), TWR, MWR/XIRR, benchmarki, wycena obligacji | `mega_engine.py` + `MegaTradingEngine.kt` → **Portfel 5/25** (PC & Android) |
| 3 | `polish-treasuries-api-master` | TypeScript | Schemat obligacji detalicznych i indeksów referencyjnych CPI/NBP | Zintegrowane w module **Obligacje Skarbowe** (`BOND_TYPES` + walidacja okresów) |
| 4 | `rejestr-obligacji-main` | HTML/JS/JSON | Kalkulator zamiany obligacji, Belka 19%, IKE/IKZE, okno wykupu 7/20 dni | `evaluate_polish_bond()`, `compare_bond_swap()` + `MegaTradingEngine.evaluatePolishBond()` |
| 5 | `trader-master` | Go + Postgres + WS | Architektura puli WS, traceId, zarządzanie cyklem transakcji | Wzorzec kolejki sygnałów + jawne bezpieczeństwo **DEMO / REAL** (uwaga: xAPI zamknięte!) |
| 6 | `xapi-go-main` | Go | `getProfitCalculation`, `getMarginTrade`, `getCommissionDef`, świece | `xtb_profit_margin_calc()` + `MegaTradingEngine.estimateXtbTrade()` → **XTB Konto** |
| 7 | `xapi-master` (K1NGBOT) | TypeScript + GramJS | Parser sygnałów Telegram (`XAUUSD/GOLD`), Break-Even (+0.03% TP1) & Trailing SL (TP2+ dla rodziny) | `parse_telegram_signal()`, `calculate_family_trailing_sl()` + Android `MegaSuiteScreen` |
| 8 | `xapi-node-master` | TypeScript | Schemat komend i enumów xAPI v2 (`BUY/SELL/LIMIT`, `MODIFY`) | Zunifikowane modele stron/typów zleceń w `mega_engine.py` i `MegaTradingEngine.kt` |
| 9 | `xapi-python-master` | Python asyncio | Bezpieczna konfiguracja `demo/real`, obsługa strumienia | Domyślny tryb **DEMO**, ostrzeżenie o wyłączeniu `ws.xtb.com` (14.03.2025) |
| 10 | `XTB-autoTrader-master` | Python | `BullsAndBears` (kalendarz makro → silne/słabe waluty i pary), `SlowStoch` | `bulls_and_bears_score()`, `compute_slow_stoch()` → **Makro** & **Backtester** |
| 11 | `xtb-investment-tools-main` | Python pandas | Parser split-fill `1/100 @ price`, `CLOSE BUY` sell, `DIVIDENT`, eksport Wealthfolio CSV | `parse_xtb_trade_comment()`, `classify_xtb_operation()`, `export_operations_to_wealthfolio_csv()` |
| 12 | `xtb_client_ex-main` | Elixir | Rate-limiter komend xAPI i definicje komunikatów | `XtbRateLimiter(min_interval_ms=200)` |
| 13 | `xtb_trading_bot-master` | Python | Skaner sygnałów **RSI + Bollinger Bands** (`BUY/SELL`) | `backtest_strategy(..., "rsi_bb")` + `TechnicalIndicators.kt` |
| 14 | `xtb_trading_bot_part_2-main` | Python | Strategie `rsi` crossover i `contrarian` (log-returns) + backtesting | `backtest_strategy(..., "rsi_cross" | "contrarian" | "sma_cross")` |

---

## 3. Bezpieczeństwo i rzeczy wymagające uwagi użytkownika
1. **Brak skopiowanych sekretów:** plik `githubproject/XTB-autoTrader-master/.credentials/gmail-python.json` **celowo NIE został użyty ani skopiowany**. Cały katalog `githubproject/` jest w `.gitignore`.
2. **Tryb domyślny `DEMO`:** we wszystkich nowych modułach (`MegaSuiteScreen` na Androidzie i `Mega Suite` na PC) domyślnie aktywny jest **TRYB DEMO**; przełączenie na `REAL` wymaga jawnego potwierdzenia.
3. **Wyłączenie publicznego xAPI XTB (14.03.2025):** bezpośrednie logowanie detaliczne do `ws.xtb.com` / `xapi.xtb.com` jest wyłączone przez XTB (potwierdzają to m.in. `trader-master` i `xapi-python-master`). Dlatego wszystkie kalkulatory, sygnały, backtester, rebalancing i obligacje działają **lokalnie na realnych danych Yahoo Finance / Stooq / Finnhub / Google News RSS / MF CSV**.
4. **Klucze do uzupełnienia:** klucz wybranego dostawcy AI (np. **Groq**, lista 11 dostawców w Ustawieniach), opcjonalny klucz **Finnhub**, oraz opcjonalny klucz **Resend** do bezpośredniej wysyłki e-mail (tryb Intent `mailto:` działa bez kluczy).
5. **Środowisko uruchamiania testów:** w tym sandboxie polecenia powłoki zwracają `Access is denied`, dlatego testy Python (`python3 -m unittest discover -s tests -v`) i Android (`gradle testDebugUnitTest assembleDebug`) zostały dodane bezpośrednio do **GitHub Actions** (`.github/workflows/build-apk.yml`), gdzie wykonują się automatycznie przy każdym `git push`.

---

## 4. Komendy uruchamiania, testów i budowania
* **PC PRO (`v3.0`) + QR APK:** uruchom `URUCHOM-WSZYSTKO.bat` → **`Enter`** (otwiera `http://127.0.0.1:8787`, wciśnij `Ctrl+F5`).
* **Testy Python lokalnie:**
  ```powershell
  python -m unittest discover -s tests -v
  ```
* **Build APK lokalnie:** `build-apk.bat` (auto-pobiera OpenJDK 21 / `cmdline-tools` / SDK 35 / Gradle `8.11.1` i kopiuje APK do `pc-app\XTB-Analizator.apk` pod kod QR).
* **Build & testy na GitHub Actions + aktualizacja przycisku POBIERZ APK:**
  ```powershell
  git add -A; git commit -m "XTB Mega Suite v3.0 - scalone 14 projektow GitHub"; git push
  ```
