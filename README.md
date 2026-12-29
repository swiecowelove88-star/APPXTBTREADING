# XTB Analizator PRO

<p align="center">
  <img src="docs/readme-hero.svg" alt="XTB Analizator PRO — wykresy, analiza rynku, wiadomości i narzędzia na PC oraz Androidzie" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest"><img src="https://img.shields.io/badge/Pobierz-Setup%20Windows%2010%2F11-e11d36?style=for-the-badge&logo=windows&logoColor=white" alt="Pobierz instalator Windows 10/11"></a>
  <a href="https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest"><img src="https://img.shields.io/badge/Pobierz-Android%20APK-19c37d?style=for-the-badge&logo=android&logoColor=white" alt="Pobierz APK dla Androida"></a>
  <a href="https://github.com/swiecowelove88-star/APPXTBTREADING/releases"><img src="https://img.shields.io/badge/Wydania-PC%20%2B%20Android-e11d36?style=for-the-badge&logo=github&logoColor=white" alt="Wydania aplikacji"></a>
  <img src="https://img.shields.io/badge/platforma-Windows%20%7C%20Android-15151b?style=for-the-badge" alt="Windows i Android">
</p>

**XTB Analizator PRO** zbiera w jednym miejscu wykresy, wskaźniki techniczne, wiadomości, narzędzia do analizy portfela i czat z Boryskiem. Aplikacja jest przeznaczona do samodzielnej analizy rynku na komputerze i telefonie.

> **Ważne:** aplikacja nie jest platformą XTB, nie łączy się z rachunkiem maklerskim i nie składa zleceń. Wynik punktowy ani odpowiedź AI nie oznaczają prawdopodobieństwa zysku. Notowania zależą od wybranego źródła i mogą być opóźnione. Łańcuch opcji nie jest pobierany z XTB — jego dane trzeba zaimportować z CSV.

## Spis treści

- [Zobacz aplikację](#zobacz-aplikację)
- [Co można zrobić](#co-można-zrobić)
- [Dane i ich ograniczenia](#dane-i-ich-ograniczenia)
- [Uruchomienie](#uruchomienie)
- [Konfiguracja AI](#konfiguracja-ai)
- [Budowanie i wydania](#budowanie-i-wydania)
- [Prywatność i bezpieczeństwo](#prywatność-i-bezpieczeństwo)

## Zobacz aplikację

### Wykres techniczny

Wykres świecowy pokazuje historię ceny i może nakładać wybrane wskaźniki. Włączaj tylko te warstwy, które chcesz porównać.

<p align="center">
  <img src="docs/screenshots/technical-chart-indicators.png" alt="Wykres świecowy z wolumenem, średnimi, Bollinger Bands, poziomami Fibonacci i wsparciem oraz oporem" width="100%" />
</p>
<p align="center"><sub>Przykładowy widok wykresu. Dostępne świece i wskaźniki zależą od instrumentu, zakresu oraz odpowiedzi źródła danych.</sub></p>

### Rynek i szybki przegląd instrumentu

Lista rynku łączy bieżący odczyt ceny z wykresem, zmianą okresu i skrótem sygnałów. Dane na ekranie są opatrzone źródłem; różne źródła mogą zwracać inne kursy lub zakres historii.

<p align="center">
  <img src="docs/screenshots/market-watch-chart.png" alt="Karta instrumentu z ceną, wykresem i objaśnieniem sygnałów" width="100%" />
</p>
<p align="center"><sub>Karta instrumentu i wykres — zrzut poglądowy, a nie gwarancja notowań na żywo.</sub></p>

### Opcje: import własnego łańcucha

Panel pozwala zaimportować dane kontraktów z pliku CSV, przefiltrować CALL/PUT i termin oraz obejrzeć teoretyczną wypłatę w dniu wygaśnięcia. Poniższy obraz zawiera **wiersze przykładowe**, a nie prawdziwe notowania.

<p align="center">
  <img src="docs/screenshots/options-csv-example.png" alt="Panel opcji z przykładowymi wierszami CSV i wykresem wypłaty po wygaśnięciu" width="100%" />
</p>
<p align="center"><sub>Przykład interfejsu. Ceny z tego zrzutu są demonstracyjne; prawdziwe dane należy wczytać z własnego eksportu.</sub></p>

## Co można zrobić

### Rynek i wykresy

- Przeglądać instrumenty, wyszukiwać tickery i filtrować listę rynku.
- Oglądać wykresy świecowe, historię ceny i wolumen.
- Włączać i wyłączać średnie SMA/EMA, Bollinger Bands, Fibonacci, wsparcia i opory, formacje oraz świece.
- Analizować RSI, MACD i Stochastic tam, gdzie widok instrumentu udostępnia te panele.
- Czytać podsumowanie reguł technicznych i sprawdzać, które argumenty podniosły lub obniżyły wynik.
- Korzystać z heatmapy, list obserwowanych i alertów dostępnych w danym widoku aplikacji.

**Jak czytać wynik:** `54/100` to bilans punktów według reguł aplikacji, nie „54% szans na zarobek”. Zobacz opis reguł, datę i źródło danych oraz sprawdź, czy historia zawiera dostatecznie dużo świec. Jeśli brakuje historii lub wskaźników, wynik może być niepełny.

### Wiadomości rynkowe

Wyszukiwarka wiadomości obsługuje zapytania o spółkę lub temat, wybór języka, filtrowanie wyników i podsumowanie AI. Nagłówek jest wskazówką do dalszego sprawdzenia, nie potwierdzeniem wpływu wydarzenia na cenę. Brak wiadomości oznacza, że wyszukiwanie nie zwróciło pasujących materiałów — nie że na rynku nic się nie wydarzyło.

### Borysek i analiza AI

- Borysek pomaga objaśniać elementy interfejsu, wskaźniki, wykresy i wyniki narzędzi prostym językiem.
- Możesz wybrać skonfigurowanego dostawcę i model AI w ustawieniach.
- Odpowiedź jest tak dobra, jak dane przekazane do modelu. AI może się mylić; sprawdzaj źródła, liczby i daty.
- Klucz API do zewnętrznego dostawcy nie jest dołączony do aplikacji. Koszty i limity zależą od dostawcy.

### Narzędzia analityczne

Zależnie od wersji aplikacji dostępne są między innymi:

| Narzędzie | Do czego służy |
| --- | --- |
| Backtester i porównanie strategii | Odtwarza reguły na dostępnej historii i zestawia wynik z prostym kup i trzymaj. Wynik historyczny nie przewiduje przyszłości. |
| Skaner RSI + Bollinger | Wyszukuje instrumenty spełniające wybrane warunki wskaźników. To filtr do dalszej analizy. |
| Makro Bulls/Bears | Porządkuje wybrane sygnały makroekonomiczne; sprawdź źródło i okres każdej wartości. |
| Portfel, XIRR i benchmarki | Pomaga analizować transakcje lub plik portfela i porównywać okresy. Wynik zależy od poprawności importu. |
| FIFO, raport i eksporty CSV | Porządkuje transakcje z obsługiwanych plików i tworzy eksporty do innych narzędzi. Zweryfikuj import przed użyciem raportu podatkowego. |
| Obligacje i kalkulator | Szacuje wybrane parametry na podstawie wpisanych danych i założeń. Nie zastępuje warunków emisji ani rozliczenia instytucji. |
| Alerty | Pomaga śledzić skonfigurowane warunki rynkowe i wiadomości. Dostępność zależy od uprawnień i konfiguracji urządzenia. |

### Android

Aplikacja Android udostępnia rynek, wykresy i wybrane wskaźniki, wiadomości, alerty, Boryska oraz funkcje dostępne w mobilnym układzie. Interfejs i zakres danych mogą różnić się od wersji PC; konkretne funkcje zależą od wydania APK.

## Dane i ich ograniczenia

| Źródło / funkcja | Co oznacza w aplikacji |
| --- | --- |
| Yahoo Finance | Dostarcza część cen i historii. Dostępność oraz opóźnienie zależą od instrumentu i dostawcy. |
| Stooq i inne źródła obsługiwane przez konkretny widok | Mogą dostarczać historię lub kursy dla wybranych rynków. Sprawdź etykietę źródła przy instrumencie. |
| Klucze API w ustawieniach | Umożliwiają użycie wybranych zewnętrznych usług. Wymagają własnego klucza; limity, dostępność i ewentualne opłaty określa dostawca. |
| Opcje | Aplikacja pokazuje zaimportowany łańcuch CSV. Nie pobiera automatycznie listy kontraktów ani ich cen z XTB. |
| Dane portfela | Wczytuj tylko własne pliki. Sprawdź walutę, daty, prowizje i sposób mapowania kolumn przed analizą lub eksportem. |

Jeżeli widzisz `Brak danych`, sprawdź ticker, zakres czasu, połączenie, limity dostawcy i wybrane źródło. Nie należy zastępować brakującego kursu wartością przykładową ani traktować starej ceny jako bieżącej.

## Uruchomienie

### Windows / PC

**Instalator dla Windows 10/11 x64:** otwórz [najnowsze wydanie](https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest) i wybierz `XTB-Analizator-Windows-Setup.exe`. To własny instalator z animowanym ekranem. Umieszcza aplikację dla bieżącego konta, dodaje skróty na pulpicie i w Menu Start, a odinstalowanie jest dostępne w Ustawieniach → Aplikacje. Nie wymaga osobnej instalacji Pythona.

Po instalacji aplikacja otwiera się w osobnym oknie Windows. Wbudowany lokalny serwer jest dostępny wyłącznie na tym komputerze i zamyka się wraz z aplikacją. Przy pierwszym pobraniu Windows może pokazać ostrzeżenie SmartScreen, bo instalator nie ma podpisu komercyjnym certyfikatem. Pobieraj go wyłącznie z wydania tego repozytorium.

**Uruchomienie bez instalatora:** pobierz ZIP PC z [GitHub Releases](https://github.com/swiecowelove88-star/APPXTBTREADING/releases), rozpakuj i uruchom `URUCHOM-WSZYSTKO.bat`. W tym wariancie potrzebny jest Python 3, aby działały funkcje lokalnego serwera.

### Android

Otwórz [najnowsze wydanie](https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest) i pobierz `XTB-Analizator.apk`. Android może poprosić o zgodę na instalację aplikacji spoza sklepu — instaluj APK wyłącznie z zaufanego wydania tego repozytorium.

Mobilny wykres ma zakresy `1D`, `5D`, `1M`, `3M`, `6M`, `1Y`, `2Y`, `5Y` i `MAX`; warstwy wykresu można włączać i wyłączać osobno. W **Ustawieniach → Maskotka Borysek** można go całkowicie ukryć albo włączyć spacer. Numer wersji APK jest na dole ekranu ustawień.

## Konfiguracja AI

1. Otwórz **Ustawienia → Dostawcy AI**.
2. Wybierz dostawcę, podaj własny klucz, jeśli jest wymagany, i wybierz model.
3. Zapisz konfigurację i sprawdź połączenie, jeśli aplikacja udostępnia taki przycisk.

Możliwe pozycje dostawców obejmują OpenAI, DeepSeek, Groq, Google Gemini, Ollama, LM Studio, Anthropic, Azure OpenAI, Azure AI, NVIDIA i Mistral. To, czy dany dostawca zadziała, zależy od lokalnej konfiguracji, modelu i dostępności usługi. Lokalny model wymaga działającego Ollama lub LM Studio. Nie wklejaj klucza do zgłoszenia błędu ani publicznego zrzutu ekranu.

## Budowanie i wydania

Repozytorium zawiera wersję PC oraz projekt Android. Workflow GitHub Actions buduje APK i paczkę PC oraz uruchamia dostępne kontrole projektu. Aby zbudować Androida lokalnie, potrzebujesz JDK i Android SDK; zadania Gradle znajdziesz w katalogu `app`.

`windows-app` buduje natywne okno Tauri z istniejącym interfejsem PC i wbudowanym serwerem danych. Potem kompiluje własny animowany instalator WinForms, który umieszcza aplikację i tworzy skróty. Do lokalnego budowania potrzebujesz Node.js, Rust, narzędzi MSVC z Windows Build Tools, kompilatora .NET Framework 4 oraz Python 3.12. Uruchom w PowerShell:

```powershell
python -m pip install -r windows-app\requirements.txt
npm install --prefix windows-app
.\windows-app\build-animated-installer.ps1
```

Gotowy plik znajdziesz w `windows-app\dist\XTB-Analizator-Windows-Setup.exe`. Dane użytkownika i zapisane operacje nie są usuwane podczas odinstalowania.

W przypadku problemu z kompilacją w GitHub Actions otwórz szczegóły konkretnego zadania i sprawdź pierwszy właściwy komunikat błędu. Status `cancelled` sam w sobie nie wskazuje błędu kodu — może oznaczać ręczne anulowanie lub przerwanie workflow.

## Prywatność i bezpieczeństwo

- Nie podawaj danych logowania do rachunku maklerskiego. Aplikacja nie potrzebuje ich do wyświetlania danych rynkowych.
- Klucze do usług AI i danych traktuj jak hasła. Sprawdź sposób ich przechowywania w używanej wersji i nie publikuj ich.
- Importowane CSV może zawierać prywatne transakcje. Udostępniaj je tylko wtedy, gdy świadomie chcesz przekazać te dane.
- Wyniki aplikacji i tekst wygenerowany przez AI służą wyłącznie do analizy i edukacji. To nie jest porada inwestycyjna ani podatkowa.

## Zgłoszenia

Znalazłeś błąd? W zgłoszeniu podaj wersję aplikacji, system, nazwę ekranu, wybrany ticker i źródło oraz kroki odtworzenia. Usuń zrzuty klucze API, dane rachunku i prywatne pozycje.
