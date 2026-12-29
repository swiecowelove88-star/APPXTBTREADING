@echo off
chcp 65001 >nul
title Wysyłanie XTB Analizator do GitHub
cd /d "%~dp0"

echo ==================================================
echo   XTB Analizator - wysylanie projektu
echo   Repozytorium: swiecowelove88-star/APPXTBTREADING
echo ==================================================
echo.

if not exist ".git\" (
    echo [BLAD] Ten folder nie zawiera repozytorium Git.
    pause
    exit /b 1
)

for /f "delims=" %%R in ('git remote get-url origin 2^>nul') do set "CURRENT_REMOTE=%%R"
if /i not "%CURRENT_REMOTE%"=="https://github.com/swiecowelove88-star/APPXTBTREADING.git" (
    echo [BLAD] Repozytorium origin jest inne niz oczekiwane:
    echo        %CURRENT_REMOTE%
    echo Niczego nie zmieniono. Sprawdz konfiguracje Git.
    pause
    exit /b 1
)

call "%~dp0push-to-github.bat"
exit /b %errorlevel%
