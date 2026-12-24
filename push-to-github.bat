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
    echo Pobierz Git dla Windows: https://git-scm.com/download/win
    pause
    exit /b 1
)

if not exist ".git" (
    echo [INFO] Inicjalizuje lokalne repozytorium Git...
    git init
    git branch -M main
)

git config user.name >nul 2>nul
if errorlevel 1 git config user.name "swiecowelove88-star"

git config user.email >nul 2>nul
if errorlevel 1 git config user.email "swiecowelove88-star@users.noreply.github.com"

git remote get-url origin >nul 2>nul
if errorlevel 1 (
    git remote add origin "%REPO_URL%"
) else (
    git remote set-url origin "%REPO_URL%"
)

git branch -M main

echo [INFO] Dodaje pliki projektu...
git add -A

git diff --cached --quiet
if errorlevel 1 (
    echo [INFO] Tworze commit...
    git commit -m "XTB Analizator Android + PC + GitHub Actions"
    if errorlevel 1 goto :FAILED
) else (
    echo [INFO] Brak nowych zmian - wypycham istniejacy commit.
)

echo.
echo [INFO] Logowanie przez kod urzadzenia GitHub:
echo        1. Ponizej pojawi sie krotki kod np. ABCD-1234
echo        2. Otworz w przegladarce: https://github.com/login/device
echo        3. Wpisz kod i zatwierdz dostep
echo.

git -c credential.githubAuthModes=device push -u origin main
if not errorlevel 1 goto :SUCCESS

echo.
echo [INFO] Logowanie kodem nie przeszlo - probuje standardowe git push...
echo        Jesli poprosi o Username wpisz: swiecowelove88-star
echo        Jesli poprosi o Password wklej NOWY token z uprawnieniem repo + workflow
echo.

git push -u origin main
if not errorlevel 1 goto :SUCCESS

echo.
echo [INFO] Jesli repo na GitHubie ma juz README/LICENSE, nacisnij T aby pobrac i polaczyc.
set "RETRY_PULL="
set /p "RETRY_PULL=Sprobowac git pull --rebase --allow-unrelated-histories i push? [T/N]: "
if /i "!RETRY_PULL!"=="T" (
    git pull origin main --rebase --allow-unrelated-histories
    git push -u origin main
    if not errorlevel 1 goto :SUCCESS
)

:FAILED
echo.
echo ==================================================
echo [BLAD] Nie udalo sie wypchnac projektu.
echo Najczestsza przyczyna: brak uprawnienia repo + workflow w tokenie
echo albo bledny wpis w Menedzerze poswiadczen Windows.
echo ==================================================
pause
exit /b 1

:SUCCESS
echo.
echo ==================================================
echo [SUKCES] Projekt wyslany na GitHub!
echo GitHub Actions buduje teraz XTB-Analizator.apk i XTB-Analizator-PC.zip.
echo Otworz w przegladarce: %ACTIONS_URL%
echo ==================================================
pause
