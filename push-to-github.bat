@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion

set "REPO_URL=https://github.com/swiecowelove88-star/APPXTBTREADING.git"
set "ACTIONS_URL=https://github.com/swiecowelove88-star/APPXTBTREADING/actions"
set "LOG_FILE=%~dp0git-push-log.txt"

cd /d "%~dp0"
echo === Start %DATE% %TIME% === > "%LOG_FILE%"

echo ==================================================
echo   XTB Analizator - Wysylanie projektu na GitHub
echo   Repo: %REPO_URL%
echo ==================================================
echo.

where git >nul 2>nul
if errorlevel 1 (
    echo [BLAD] Nie znaleziono programu Git.
    echo Pobierz i zainstaluj Git dla Windows: https://git-scm.com/download/win
    echo Brak Git >> "%LOG_FILE%"
    pause
    exit /b 1
)

for /f "delims=" %%v in ('git --version') do echo [INFO] %%v
for /f "delims=" %%v in ('git --version') do echo %%v >> "%LOG_FILE%"

if not exist ".git" (
    echo [INFO] Inicjalizuje lokalne repozytorium Git...
    git init >> "%LOG_FILE%" 2>&1
    git branch -M main >> "%LOG_FILE%" 2>&1
)

REM Dane autora (wymagane do commita)
git config user.name >nul 2>nul
if errorlevel 1 (
    set /p "GIT_NAME=Podaj nazwe autora Git (np. Twoj login GitHub): "
    if "!GIT_NAME!"=="" set "GIT_NAME=swiecowelove88-star"
    git config user.name "!GIT_NAME!"
)

git config user.email >nul 2>nul
if errorlevel 1 (
    set /p "GIT_EMAIL=Podaj e-mail GitHub (np. twoj@email.pl): "
    if "!GIT_EMAIL!"=="" set "GIT_EMAIL=user@users.noreply.github.com"
    git config user.email "!GIT_EMAIL!"
)

REM Ustaw lub zaktualizuj origin
git remote get-url origin >nul 2>nul
if errorlevel 1 (
    git remote add origin "%REPO_URL%"
) else (
    git remote set-url origin "%REPO_URL%"
)

git branch -M main

echo.
echo [INFO] Dodaje pliki projektu...
git add -A >> "%LOG_FILE%" 2>&1

git diff --cached --quiet
if errorlevel 1 (
    echo [INFO] Tworze commit...
    git commit -m "XTB Analizator Android + PC + GitHub Actions" >> "%LOG_FILE%" 2>&1
    if errorlevel 1 (
        echo [BLAD] Nie udalo sie utworzyc commita. Szczegoly:
        type "%LOG_FILE%"
        pause
        exit /b 1
    )
) else (
    echo [INFO] Brak nowych zmian - wypycham istniejace commity.
)

echo.
echo [INFO] Sprawdzam polaczenie z GitHub i wypycham na galaz main...
echo [WSKAZOWKA] Jesli wyskoczy okno logowania, wybierz "Sign in with your browser".
echo.

git push -u origin main >> "%LOG_FILE%" 2>&1
set "PUSH_CODE=!ERRORLEVEL!"
type "%LOG_FILE%"

if not "!PUSH_CODE!"=="0" (
    echo.
    echo ==================================================
    echo [BLAD] Push nie udal sie (kod !PUSH_CODE!).
    echo.
    echo Najczestsze przyczyny:
    echo   1. TOKEN bez uprawnienia "Workflows: Read and write"!
    echo      Plik .github/workflows/build-apk.yml wymaga tego uprawnienia
    echo      w Fine-grained Token (albo zakresu "workflow" w Classic Token).
    echo   2. Zapisane stare/bledne logowanie w Windows:
    echo      Otworz Panel Sterowania -> Menedzer poswiadczen -> Poswiadczenia systemu Windows
    echo      -> usun wpis "git:https://github.com" i uruchom ponownie ten plik.
    echo   3. Repozytorium na GitHubie nie jest puste (ma README/LICENSE):
    echo      Nacisnij T ponizej, aby sprobowac pobrac zmiany i wypchnac jeszcze raz.
    echo   4. Repozytorium pod tym adresem nie istnieje albo brak uprawnien.
    echo.
    echo Pelny log zapisany w: git-push-log.txt
    echo ==================================================
    echo.
    set "RETRY_PULL="
    set /p "RETRY_PULL=Czy sprobowac git pull --rebase --allow-unrelated-histories i wypchnac ponownie? [T/N]: "
    if /i "!RETRY_PULL!"=="T" (
        echo [INFO] Pobieram zmiany z GitHub...
        git pull origin main --rebase --allow-unrelated-histories >> "%LOG_FILE%" 2>&1
        echo [INFO] Ponawiam git push...
        git push -u origin main >> "%LOG_FILE%" 2>&1
        set "PUSH_CODE=!ERRORLEVEL!"
        type "%LOG_FILE%"
        if not "!PUSH_CODE!"=="0" (
            echo [BLAD] Nadal sie nie udalo. Otworz git-push-log.txt i wklej tresc bledu.
            pause
            exit /b 1
        )
    ) else (
        pause
        exit /b 1
    )
)

echo.
echo [SUKCES] Projekt zostal wypchniety na GitHub!
echo GitHub Actions buduje teraz XTB-Analizator.apk i XTB-Analizator-PC.zip.
echo Sprawdz: %ACTIONS_URL%
echo.

set "OPEN_BROWSER="
set /p "OPEN_BROWSER=Otworzyc zakladke Actions w przegladarce? [T/N]: "
if /i "!OPEN_BROWSER!"=="T" start "" "%ACTIONS_URL%"

pause
