@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion

set "REPO_URL=https://github.com/swiecowelove88-star/APPXTBTREADING.git"
set "ACTIONS_URL=https://github.com/swiecowelove88-star/APPXTBTREADING/actions"

cd /d "%~dp0"

echo ==================================================
echo   XTB Analizator - Wysylanie projektu na GitHub
echo   Repo: %REPO_URL%
echo ==================================================
echo.

where git >nul 2>nul
if errorlevel 1 (
    echo [BLAD] Nie znaleziono programu Git.
    echo Pobierz i zainstaluj Git dla Windows: https://git-scm.com/download/win
    pause
    exit /b 1
)

if not exist ".git" (
    echo [INFO] Inicjalizuje lokalne repozytorium Git...
    git init
    git branch -M main
)

REM Ustaw dane autora tylko jesli nie sa skonfigurowane
git config user.name >nul 2>nul
if errorlevel 1 (
    set /p "GIT_NAME=Podaj swoja nazwe GitHub (user.name): "
    if not "!GIT_NAME!"=="" git config user.name "!GIT_NAME!"
)

git config user.email >nul 2>nul
if errorlevel 1 (
    set /p "GIT_EMAIL=Podaj swoj e-mail GitHub (user.email): "
    if not "!GIT_EMAIL!"=="" git config user.email "!GIT_EMAIL!"
)

REM Ustaw lub zaktualizuj zdalny adres origin
git remote get-url origin >nul 2>nul
if errorlevel 1 (
    git remote add origin "%REPO_URL%"
) else (
    git remote set-url origin "%REPO_URL%"
)

git branch -M main

echo.
echo [INFO] Dodaje pliki projektu (z pominieciem .gitignore)...
git add .

REM Sprawdz, czy sa zmiany do zatwierdzenia
git diff --cached --quiet
if errorlevel 1 (
    set "COMMIT_MSG="
    set /p "COMMIT_MSG=Opis commita [Enter = domyslny]: "
    if "!COMMIT_MSG!"=="" set "COMMIT_MSG=Aktualizacja XTB Analizator (Android + PC + Actions)"
    git commit -m "!COMMIT_MSG!"
    if errorlevel 1 (
        echo [BLAD] Nie udalo sie utworzyc commita.
        pause
        exit /b 1
    )
) else (
    echo [INFO] Brak nowych zmian do commita - wypycham obecny stan.
)

echo.
echo [INFO] Wypycham na GitHub (jesli poprosi, zaloguj sie w oknie Git Credential Manager)...
git push -u origin main
if errorlevel 1 (
    echo.
    echo [UWAGA] Push zostal odrzucony (np. na GitHubie istnieje juz plik README/LICENSE).
    echo Jesli chcesz najpierw pobrac zmiany ze zdalnego repo i sprobowac ponownie:
    echo   1. Uruchom: git pull origin main --rebase --allow-unrelated-histories
    echo   2. Ponow uruchomienie tego pliku push-to-github.bat
    pause
    exit /b 1
)

echo.
echo [SUKCES] Projekt wyslany na GitHub!
echo GitHub Actions automatycznie zbuduje teraz XTB-Analizator.apk oraz XTB-Analizator-PC.zip.
echo Sprawdz zakladke Actions: %ACTIONS_URL%
echo.

set "OPEN_BROWSER="
set /p "OPEN_BROWSER=Otworzyc zakladke Actions w przegladarce? [T/N]: "
if /i "!OPEN_BROWSER!"=="T" start "" "%ACTIONS_URL%"

pause
