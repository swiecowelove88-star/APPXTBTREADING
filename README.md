# XTB Analizator PRO — Android & PC

<p align="left">
  <a href="https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest/download/XTB-Analizator.apk">
    <img src="https://img.shields.io/badge/POBIERZ%20APK-Android-E11D2E?style=for-the-badge&logo=android&logoColor=white" alt="Pobierz APK" />
  </a>
  <a href="https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest/download/XTB-Analizator-PC.zip">
    <img src="https://img.shields.io/badge/POBIERZ%20PC-Windows-18181F?style=for-the-badge&logo=windows&logoColor=white" alt="Pobierz wersję PC" />
  </a>
  <a href="https://github.com/swiecowelove88-star/APPXTBTREADING/actions">
    <img src="https://img.shields.io/badge/GITHUB%20ACTIONS-Status%20Buildu-22C55E?style=for-the-badge&logo=githubactions&logoColor=white" alt="Status buildu" />
  </a>
</p>

> **Uwaga:** Przyciski pobierania działają po pierwszym zakończonym na zielono buildzie w zakładce **Actions** (repozytorium automatycznie publikuje najnowszy Release `latest`).

Aplikacja analityczno-informacyjna na Androida w stylistyce **czerwono-czarnej** z płynnymi animacjami, wspierająca ocenę instrumentów finansowych dostępnych na platformie XTB, analizę sentymentu mediów, powiadomienia push (sesje GPW / NYSE / NASDAQ, sygnały i newsy), wysyłkę raportów na e-mail oraz konfigurację **11 dostawców AI**.

> **Ważne:** Aplikacja wyłącznie analizuje i prezentuje szacunki modelu. **Nie składa zleceń** i nie gwarantuje zysków. Każdy wynik zawiera wyraźne zastrzeżenie o ryzyku inwestycyjnym.

---

## 1. Realna dostępność API (stan na 2025/2026)

* **XTB xStation API (xAPI) zostało oficjalnie wyłączone 14 marca 2025 r.** (`xapi.xtb.com`, `ws.xtb.com` nie przyjmują połączeń dla klientów detalicznych). Z tego powodu aplikacja nie udaje dostępu do xAPI.
* **Wybrane legalne źródła danych w projekcie:**
  * **Finnhub API (darmowy plan: 60 zapytań/min)** — notowania akcji USA (`/api/v1/quote`) oraz wiadomości rynkowe i spółkowe (`/api/v1/news`, `/api/v1/company-news`). *Uwaga: plan darmowy dotyczy użytku osobistego/niekomercyjnego.*
  * **Twelve Data API (opcjonalnie, darmowy plan ~800 zapytań/dzień)** — alternatywne notowania multi-asset.
  * **Stooq CSV (`stooq.pl/q/l/...`, bez klucza)** — notowania wybranych spółek GPW i ETF-ów.
  * **Google News RSS (publiczny, bez klucza)** — bieżące nagłówki polsko- i anglojęzyczne z lokalną oceną sentymentu.
  * **Dane poglądowe (DEMO)** — widoczne od pierwszego uruchomienia wyłącznie jako wyraźnie oznaczony fallback, zanim uzupełnisz klucze API lub przy braku sieci.

---

## 2. Architektura i stos technologiczny

* **Kotlin 2.1.20 + Jetpack Compose (Material 3, BOM 2025.04.01)** — natywna wydajność na Androidzie, płynne animacje (`Canvas`, `animateFloatAsState`, `AnimatedContent`, `animateContentSize`, shimmer) i stabilne działanie zadań w tle.
* **Clean MVVM + Repository:**
  * `security/` — `CryptoManager` (**AndroidKeyStore AES-256-GCM**, zastępujący przestarzałe `EncryptedSharedPreferences`), `SecretSanitizer` (usuwanie kluczy z komunikatów błędów i maskowanie w UI).
  * `data/storage/` — `SecureSettingsStore` (**Jetpack DataStore Preferences**, `allowBackup="false"`, wyłączone z kopii zapasowych XML).
  * `data/remote/` — `MarketDataRepository`, `NewsRepository`, `AiProviderClient` (11 dostawców), `EmailSender` (Intent + HTTPS API/Webhook np. Resend).
  * `notifications/` — `MarketHoursCalculator` (korekcja stref czasowych i DST dla `Europe/Warsaw` i `America/New_York`), `NotificationHelper`, `MarketAlarmReceiver`, `BootReceiver`, `MarketMonitorWorker` (WorkManager co 30 min).
  * `ui/` — `MainViewModel`, `theme/Theme.kt`, `components/` (wykres łukowy szansy, animowany pasek opłacalności, pulsująca kropka sesji, `EmailComposerSheet`, `AiProviderConfigSheet`) oraz 4 ekrany: `MarketScreen`, `NewsScreen`, `AlertsScreen`, `SettingsScreen`.

---

## 3. Lista obsługiwanych dostawców AI (Ustawienia)

Dokładnie w poniższej kolejności — aktywny może być **tylko jeden** dostawca naraz (domyślnie aktywny: **Groq**):

1. OpenAI
2. DeepSeek
3. Groq (`✓ Aktywny`)
4. Google (Gemini)
5. Ollama
6. LM Studio
7. Anthropic (Claude)
8. Azure OpenAI
9. Azure AI
10. NVIDIA (klucze `nvapi-`)
11. Mistral

Wszystkie klucze są wprowadzane w polach maskowanych (`PasswordVisualTransformation`), szyfrowane przed zapisem na urządzeniu i nigdy nie trafiają do logów ani do interfejsu jawnym tekstem.

---

## 4. Jak zbudować plik APK (3 metody)

> **Uwaga:** W tym środowisku polecenia powłoki były zablokowane (`Access is denied`), więc projekt nie został tu skompilowany do gotowego pliku `.apk`. Najprościej zbudujesz go automatycznie na **GitHub Actions** (bez instalowania Android Studio!) albo jednym kliknięciem lokalnie.

### Metoda A — Automatyczny build na GitHub Actions (najprostsza, bez Android Studio!)
W repozytorium znajduje się gotowy plik [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml). Po każdym wypchnięciu kodu (`git push`) GitHub automatycznie:
1. Buduje plik **`XTB-Analizator.apk`** (Android SDK 35, JDK 17, Gradle 8.11.1).
2. Pakuje wersję PC do **`XTB-Analizator-PC.zip`**.
3. Udostępnia oba pliki do pobrania w zakładce **Actions → ostatni run → Artifacts**.
4. Jeśli wypchniesz tag wersji (np. `git tag v1.0.0 && git push --tags`), automatycznie tworzy **Release** z gotowym APK do pobrania!

```powershell
cd C:\Users\Thumex\Desktop\XTB
git init
git add .
git commit -m "XTB Analizator Android + PC + GitHub Actions"
git branch -M main
git remote add origin https://github.com/TWOJ-LOGIN/TWOJE-REPO.git
git push -u origin main
```

### Metoda B — Skrypt lokalny Windows (`build-apk.bat`)
Kliknij dwukrotnie [`build-apk.bat`](build-apk.bat). Jeśli masz zainstalowane JDK 17+ oraz Gradle (lub `gradlew.bat`), skrypt sam zbuduje plik i zapisze go jako **`XTB-Analizator.apk`** w głównym folderze.

### Metoda C — Android Studio
1. Zainstaluj **Android Studio** wraz z **Android SDK 35** i **JDK 17+**.
2. Otwórz folder `c:\Users\Thumex\Desktop\XTB` i poczekaj na **Gradle Sync**.
3. Wybierz **Build → Generate App Bundles or APKs → Generate APKs** — plik pojawi się w `app/build/outputs/apk/debug/app-debug.apk`.
4. Dla wersji produkcyjnej (**Release**): **Build → Generate Signed App Bundle or APK → APK**.

---

## 4B. Wersja PC (Windows / przeglądarka)

Kliknij dwukrotnie **[`start-pc-app.bat`](start-pc-app.bat)**:
* Jeśli masz **Pythona 3**, uruchamia się lekki lokalny serwer [`pc-app/server.py`](pc-app/server.py) (`127.0.0.1:8787`), który automatycznie omija CORS dla **Stooq CSV**, **Google News RSS**, wszystkich **11 dostawców AI** oraz wysyłki e-mail przez webhook.
* Jeśli nie masz Pythona, otwiera się bezpośrednio [`pc-app/index.html`](pc-app/index.html) w przeglądarce (działa od razu, bez żadnej instalacji).
* W wersji PC klucze API są maskowane, nigdy nie trafiają do logów i domyślnie przechowywane są wyłącznie w `sessionStorage` (znikają po zamknięciu karty).

---

## 5. Co musisz samodzielnie uzupełnić po uruchomieniu

1. **Klucz wybranego dostawcy AI** (np. Groq z https://console.groq.com/keys, OpenAI, Gemini, NVIDIA `nvapi-...` itd.) w zakładce **Ustawienia → Dostawcy AI → Ustaw**.
   * Dla lokalnej **Ollama / LM Studio** na komputerze: w emulatorze użyj adresu `http://10.0.2.2:11434/v1` (lub `:1234/v1`), a na fizycznym telefonie wystaw lokalny serwer przez HTTPS proxy lub dopisz swój lokalny adres IP w `res/xml/network_security_config.xml`.
2. **Klucz Finnhub** (darmowy na https://finnhub.io) w **Ustawienia → Źródła danych rynkowych** — dla notowań USA i wiadomości `/company-news`.
3. **E-mail:**
   * Tryb **Intent** działa od razu bez konfiguracji (otwiera aplikację pocztową na telefonie).
   * Tryb **API / Webhook** wymaga np. darmowego klucza **Resend** (`https://api.resend.com/emails`) oraz zweryfikowanej domeny/adresu nadawcy (`From`).

---

## 6. Ograniczenia (uczciwe omówienie)

* Brak dostępu do salda konta XTB, otwartych pozycji ani automatycznych zleceń (wynik zamknięcia xAPI).
* Opóźnienia danych w planach darmowych (Stooq dla GPW często EOD/opóźnione; Finnhub free do użytku osobistego, część świec historycznych i natywny `/news-sentiment` są płatne).
* Powiadomienia `AlarmManager.setAndAllowWhileIdle` i `WorkManager` (co ~30 min) mogą być opóźniane przez agresywne tryby oszczędzania baterii niektórych producentów (Xiaomi, Huawei, Samsung — warto wyłączyć optymalizację baterii dla aplikacji).
* Alerty otwarcia/zamknięcia GPW i USA uwzględniają weekendy i zmianę czasu letniego/zimowego (DST), ale nie zawierają jeszcze kalendarza dni świątecznych giełdowych.
* Klucz API w aplikacji mobilnej jest używany po stronie klienta (bez własnego backendu), co jest odpowiednie do **użytku prywatnego**, ale przy publicznej dystrybucji aplikacji w Google Play rekomendowane jest przeniesienie zapytań AI i e-mail na własny serwer pośredniczący.
