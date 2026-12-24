@echo off
chcp 65001 >nul
cd /d "%~dp0"

where python >nul 2>nul
if errorlevel 1 (
    echo [INFO] Nie znaleziono Pythona - otwieram pc-app\index.html w przegladarce.
    start "" "%~dp0pc-app\index.html"
    exit /b 0
)

echo [INFO] Uruchamiam XTB Analizator PC...
python "%~dp0pc-app\server.py" --open
pause
