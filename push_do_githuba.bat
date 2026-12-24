@echo off
title Wypychanie projektu do GitHub - QuickQuery
cd /d "%~dp0"

echo ========================================================================
echo    QUICKQUERY - WYPYCHANIE KODU DO GITHUB
echo    Repozytorium: https://github.com/swiecowelove88-star/quicquery
echo ========================================================================
echo.

set "GIT_EXE=git"
where git >nul 2>nul
if %errorlevel% equ 0 goto :git_found
if exist "C:\Program Files\Git\cmd\git.exe" set "GIT_EXE=C:\Program Files\Git\cmd\git.exe" & goto :git_found
if exist "C:\Program Files (x86)\Git\cmd\git.exe" set "GIT_EXE=C:\Program Files (x86)\Git\cmd\git.exe" & goto :git_found
if exist "%LOCALAPPDATA%\Programs\Git\cmd\git.exe" set "GIT_EXE=%LOCALAPPDATA%\Programs\Git\cmd\git.exe" & goto :git_found

echo [BLAD] Nie znaleziono Git w systemie Windows.
pause
exit /b 1

:git_found
if not exist ".git\objects" "%GIT_EXE%" init -b main
"%GIT_EXE%" checkout -B main >nul 2>nul

set "REPO_URL=https://github.com/swiecowelove88-star/quicquery.git"
"%GIT_EXE%" remote get-url origin >nul 2>nul
if %errorlevel% neq 0 (
    "%GIT_EXE%" remote add origin "%REPO_URL%"
) else (
    "%GIT_EXE%" remote set-url origin "%REPO_URL%"
)

"%GIT_EXE%" add .
"%GIT_EXE%" commit -m "feat: add QuickQuery extension and Android QuizOverlay app"
"%GIT_EXE%" pull --rebase origin main --allow-unrelated-histories
"%GIT_EXE%" push -u origin main

if %errorlevel% neq 0 (
    echo [BLAD] Push nie powiodl sie. Sprawdz autoryzacje GitHub.
    pause
    exit /b 1
)

echo.
echo [OK] Wypchnieto pomyslnie do %REPO_URL%
pause
