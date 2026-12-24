@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion

cd /d "%~dp0"

echo ========================================================
echo   XTB Analizator PRO - Lokalny Auto-Builder APK
echo ========================================================
echo.

REM === 1. AUTOMATYCZNE WYKRYCIE JDK 17+ (wlacznie z Android Studio JBR) ===
if not defined JAVA_HOME (
    if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" (
        set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
    )
)
if not defined JAVA_HOME (
    for /d %%D in ("C:\Program Files\Eclipse Adoptium\jdk-17*" "C:\Program Files\Eclipse Adoptium\jdk-21*" "C:\Program Files\Java\jdk-17*" "C:\Program Files\Java\jdk-21*" "C:\Program Files\Microsoft\jdk-17*" "C:\Program Files\Microsoft\jdk-21*") do (
        if not defined JAVA_HOME (
            if exist "%%~D\bin\java.exe" set "JAVA_HOME=%%~D"
        )
    )
)
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"

where java >nul 2>nul
if errorlevel 1 (
    echo [BLAD] Nie znaleziono Java (JDK 17+).
    echo Zainstaluj Android Studio LUB JDK 17 (Temurin):
    echo   https://adoptium.net/temurin/releases/?version=17
    echo albo wybierz opcje [2] w URUCHOM-WSZYSTKO.bat (build na GitHub Actions).
    pause
    exit /b 1
)
for /f "delims=" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do echo [OK] Java: %%v

REM === 2. AUTOMATYCZNE WYKRYCIE ANDROID SDK I UTWORZENIE local.properties ===
set "SDK_DIR="
if defined ANDROID_HOME if exist "%ANDROID_HOME%" set "SDK_DIR=%ANDROID_HOME%"
if not defined SDK_DIR if defined ANDROID_SDK_ROOT if exist "%ANDROID_SDK_ROOT%" set "SDK_DIR=%ANDROID_SDK_ROOT%"
if not defined SDK_DIR if exist "%LOCALAPPDATA%\Android\Sdk" set "SDK_DIR=%LOCALAPPDATA%\Android\Sdk"
if not defined SDK_DIR if exist "C:\Android\Sdk" set "SDK_DIR=C:\Android\Sdk"

if not defined SDK_DIR (
    echo.
    echo [BLAD] Nie znaleziono Android SDK na tym komputerze.
    echo Zainstaluj Android Studio (ktore samo pobierze SDK 35) LUB uzyj
    echo budowania w chmurze na GitHub Actions (opcja [2] w URUCHOM-WSZYSTKO.bat).
    pause
    exit /b 1
)

set "ANDROID_HOME=%SDK_DIR%"
set "ANDROID_SDK_ROOT=%SDK_DIR%"
set "SDK_PROP=%SDK_DIR:\=/%"
echo sdk.dir=%SDK_PROP%> "%~dp0local.properties"
echo [OK] Android SDK: %SDK_DIR%

REM Sprobuj doinstalowac SDK 35 jesli jest sdkmanager i brak platformy
if not exist "%SDK_DIR%\platforms\android-35" (
    set "SDKMGR="
    if exist "%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat" set "SDKMGR=%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat"
    if not defined SDKMGR if exist "%SDK_DIR%\tools\bin\sdkmanager.bat" set "SDKMGR=%SDK_DIR%\tools\bin\sdkmanager.bat"
    if defined SDKMGR (
        echo [INFO] Instaluje platforme android-35 i build-tools 35.0.0...
        echo y| call "!SDKMGR!" "platforms;android-35" "build-tools;35.0.0" "platform-tools"
    ) else (
        echo [UWAGA] Brak platforms\android-35. Otworz Android Studio -> SDK Manager i zaznacz Android 15 (API 35).
    )
)

REM === 3. AUTOMATYCZNE POBRANIE GRADLE 8.11.1 (jesli brak lokalnego) ===
set "GRADLE_CMD="
if exist "%~dp0gradlew.bat" set "GRADLE_CMD=%~dp0gradlew.bat"
if not defined GRADLE_CMD (
    where gradle >nul 2>nul && set "GRADLE_CMD=gradle"
)
if not defined GRADLE_CMD if exist "%~dp0.tools\gradle-8.11.1\bin\gradle.bat" (
    set "GRADLE_CMD=%~dp0.tools\gradle-8.11.1\bin\gradle.bat"
)

if not defined GRADLE_CMD (
    echo.
    echo [INFO] Brak Gradle - pobieram automatycznie Gradle 8.11.1 do folderu .tools\ ...
    if not exist "%~dp0.tools" mkdir "%~dp0.tools"
    powershell -NoProfile -ExecutionPolicy Bypass -Command "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-8.11.1-bin.zip' -OutFile '%~dp0.tools\gradle.zip' -UseBasicParsing; Expand-Archive -Path '%~dp0.tools\gradle.zip' -DestinationPath '%~dp0.tools' -Force; Remove-Item '%~dp0.tools\gradle.zip' -Force"
    if not exist "%~dp0.tools\gradle-8.11.1\bin\gradle.bat" (
        echo [BLAD] Nie udalo sie pobrac Gradle 8.11.1. Sprawdz internet.
        pause
        exit /b 1
    )
    set "GRADLE_CMD=%~dp0.tools\gradle-8.11.1\bin\gradle.bat"
)
echo [OK] Gradle: !GRADLE_CMD!

REM === 4. KOMPILACJA APK (DEBUG) ===
echo.
echo [INFO] Buduje XTB-Analizator.apk (pierwszy build moze potrwac 2-5 min)...
echo.
call "!GRADLE_CMD!" --no-daemon --stacktrace assembleDebug
if errorlevel 1 (
    echo.
    echo [BLAD] Kompilacja nie powiodla sie. Przewin wyzej do linii "ERROR" lub "FAILURE".
    pause
    exit /b 1
)

if exist "%~dp0app\build\outputs\apk\debug\app-debug.apk" (
    copy /Y "%~dp0app\build\outputs\apk\debug\app-debug.apk" "%~dp0XTB-Analizator.apk" >nul
    echo.
    echo ========================================================
    echo [SUKCES] Gotowy plik APK:
    echo   %~dp0XTB-Analizator.apk
    echo ========================================================
    echo.
    explorer /select,"%~dp0XTB-Analizator.apk"
) else (
    echo [UWAGA] Build zakonczony, ale nie znaleziono app-debug.apk.
)

pause
