@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion
cd /d "%~dp0"

:MENU
cls
echo ========================================================
echo   XTB ANALIZATOR PRO - Jedno klikniecie (PC + GitHub)
echo ========================================================
echo.
echo   [1] Uruchom Terminal PC PRO (zatrzyma stary server.py
echo       i odpali nowy serwer na http://127.0.0.1:8787)
echo   [2] Wyslij wszystkie zmiany na GitHub (auto-build APK)
echo   [3] Zbuduj APK lokalnie (build-apk.bat)
echo   [4] Wyjdz
echo.
set "OPT="
set /p "OPT=Wybierz opcje [Enter = 1]: "
if "!OPT!"=="" set "OPT=1"

if "!OPT!"=="1" goto :START_PC
if "!OPT!"=="2" goto :PUSH_GH
if "!OPT!"=="3" goto :BUILD_LOCAL
if "!OPT!"=="4" exit /b 0
goto :MENU

:START_PC
echo.
echo [INFO] Zamykam ewentualny stary proces na porcie 8787...
powershell -NoProfile -Command "Get-NetTCPConnection -LocalPort 8787 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique | ForEach-Object { Stop-Process -Id $_ -Force -ErrorAction SilentlyContinue }" >nul 2>nul

set "PY_CMD="
where py >nul 2>nul && set "PY_CMD=py -3"
if "!PY_CMD!"=="" (
    where python >nul 2>nul && set "PY_CMD=python"
)

if "!PY_CMD!"=="" (
    echo [UWAGA] Nie znaleziono Pythona 3 - otwieram wersje HTML bez proxy.
    start "" "%~dp0pc-app\index.html"
    pause
    exit /b 0
)

echo [INFO] Uruchamiam serwer XTB MEGA SUITE v3.1 (!PY_CMD!)...
echo [INFO] Adres: http://127.0.0.1:8787  (wcisnij Ctrl+F5 w przegladarce!)
echo.
!PY_CMD! "%~dp0pc-app\server.py" --open
pause
exit /b 0

:PUSH_GH
echo.
call "%~dp0push-to-github.bat"
exit /b 0

:BUILD_LOCAL
echo.
call "%~dp0build-apk.bat"
exit /b 0
