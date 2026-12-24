@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion

echo ==================================================
echo   XTB Analizator - Automatyczny builder APK
echo ==================================================
echo.

cd /d "%~dp0"

where java >nul 2>nul
if errorlevel 1 (
    echo [BLAD] Nie znaleziono Java (JDK 17+).
    echo Zainstaluj Android Studio lub JDK 17 (Adoptium Temurin) i sprobuj ponownie.
    pause
    exit /b 1
)

if exist "gradlew.bat" (
    echo [INFO] Uzywam gradlew.bat do zbudowania APK...
    call gradlew.bat --no-daemon assembleDebug
) else (
    where gradle >nul 2>nul
    if errorlevel 1 (
        echo [INFO] Brak lokalnego Gradle / gradlew.bat.
        echo Masz 2 szybkie opcje:
        echo   1. Otworz ten folder w Android Studio -> Build -> Generate APKs
        echo   2. Wypchnij repozytorium na GitHub -> zakladka Actions zbuduje APK automatycznie!
        pause
        exit /b 1
    )
    echo [INFO] Generuje wrapper Gradle 8.11.1 i buduje APK...
    call gradle --no-daemon assembleDebug
)

if errorlevel 1 (
    echo.
    echo [BLAD] Kompilacja nie powiodla sie. Sprawdz komunikaty powyzej.
    pause
    exit /b 1
)

if exist "app\build\outputs\apk\debug\app-debug.apk" (
    copy /Y "app\build\outputs\apk\debug\app-debug.apk" "XTB-Analizator.apk" >nul
    echo.
    echo [SUKCES] Gotowy plik APK:
    echo   %~dp0XTB-Analizator.apk
    echo.
    explorer /select,"%~dp0XTB-Analizator.apk"
) else (
    echo [UWAGA] Nie znaleziono wyjsciowego pliku app-debug.apk.
)

pause
