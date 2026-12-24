@echo off
chcp 65001 >nul
cd /d "%~dp0"

where python >nul 2>nul
if errorlevel 1 (
    echo [INFO] Nie znaleziono Pythona - otwieram wersje HTML bez lokalnego proxy.
    start "" "%~dp0pc-app\index.html"
    exit /b 0
)

echo [INFO] Uruchamiam XTB Analizator PC (http://127.0.0.1:8787)...
start "" "http://127.0.0.1:8787"
python "%~dp0pc-app\server.py"
