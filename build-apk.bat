@echo off
chcp 65001 >nul
setlocal EnableDelayedExpansion

cd /d "%~dp0"

echo ========================================================
echo   XTB Analizator PRO - Pelny Auto-Builder APK (Windows)
echo   (Wykrywa/pobiera SDK cmdline-tools + Gradle 8.11.1)
echo ========================================================
echo.

REM === 1. AUTOMATYCZNE WYKRYCIE JDK 21 / 17 ===
if not defined JAVA_HOME (
    for /d %%D in (
        "C:\Program Files\Eclipse Adoptium\jdk-21*"
        "C:\Program Files\Android\Android Studio\jbr"
        "C:\Program Files\Eclipse Adoptium\jdk-17*"
        "C:\Program Files\Java\jdk-21*"
        "C:\Program Files\Java\jdk-17*"
        "C:\Program Files\Microsoft\jdk-21*"
        "C:\Program Files\Microsoft\jdk-17*"
    ) do (
        if not defined JAVA_HOME (
            if exist "%%~D\bin\java.exe" set "JAVA_HOME=%%~D"
        )
    )
)
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"

where java >nul 2>nul
if errorlevel 1 (
    echo [INFO] Nie znaleziono JDK. Probuje zainstalowac OpenJDK 21 przez winget...
    where winget >nul 2>nul
    if errorlevel 1 (
        echo [BLAD] Zainstaluj OpenJDK 21 recznie: https://adoptium.net/temurin/releases/?version=21
        pause
        exit /b 1
    )
    winget install --id EclipseAdoptium.Temurin.21.JDK --silent --accept-package-agreements --accept-source-agreements
    for /d %%D in ("C:\Program Files\Eclipse Adoptium\jdk-21*") do (
        if exist "%%~D\bin\java.exe" set "JAVA_HOME=%%~D"
    )
    if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
)

where java >nul 2>nul
if errorlevel 1 (
    echo [BLAD] Java nadal niewidoczna. Uruchom ten plik ponownie w nowym oknie.
    pause
    exit /b 1
)
for /f "delims=" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do echo [OK] Java: %%v

REM === 2. AUTOMATYCZNE WYKRYCIE LUB POBRANIE ANDROID SDK CMDLINE-TOOLS ===
set "SDK_DIR="
if defined ANDROID_HOME if exist "%ANDROID_HOME%" set "SDK_DIR=%ANDROID_HOME%"
if not defined SDK_DIR if defined ANDROID_SDK_ROOT if exist "%ANDROID_SDK_ROOT%" set "SDK_DIR=%ANDROID_SDK_ROOT%"
if not defined SDK_DIR if exist "%LOCALAPPDATA%\Android\Sdk" set "SDK_DIR=%LOCALAPPDATA%\Android\Sdk"
if not defined SDK_DIR if exist "C:\Android\Sdk" set "SDK_DIR=C:\Android\Sdk"

if not defined SDK_DIR (
    set "SDK_DIR=%LOCALAPPDATA%\Android\Sdk"
    echo [INFO] Brak Android SDK - tworze: !SDK_DIR!
    mkdir "!SDK_DIR!" >nul 2>nul
)

set "SDKMGR="
if exist "%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat" set "SDKMGR=%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat"

if not defined SDKMGR (
    echo [INFO] Pobieram oficjalny Google Android Command-line Tools (bez Android Studio)...
    if not exist "%SDK_DIR%\cmdline-tools" mkdir "%SDK_DIR%\cmdline-tools"
    powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; $zip = Join-Path $env:TEMP 'cmdline-tools.zip'; $tmp = Join-Path $env:TEMP 'cmdline-extract'; if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }; Invoke-WebRequest -Uri 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile $zip -UseBasicParsing; Expand-Archive -Path $zip -DestinationPath $tmp -Force; $target = '%SDK_DIR%\cmdline-tools\latest'; if (Test-Path $target) { Remove-Item $target -Recurse -Force }; Move-Item (Join-Path $tmp 'cmdline-tools') $target; Remove-Item $zip -Force; Remove-Item $tmp -Recurse -Force"
    if exist "%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat" (
        set "SDKMGR=%SDK_DIR%\cmdline-tools\latest\bin\sdkmanager.bat"
    ) else (
        echo [BLAD] Nie udalo sie pobrac Android Command-line Tools. Sprawdz polaczenie z internetem.
        pause
        exit /b 1
    )
)

set "ANDROID_HOME=%SDK_DIR%"
set "ANDROID_SDK_ROOT=%SDK_DIR%"
set "SDK_PROP=%SDK_DIR:\=/%"
echo sdk.dir=%SDK_PROP%> "%~dp0local.properties"
echo [OK] Android SDK: %SDK_DIR%

REM Akceptacja licencji i instalacja API 35 (jednorazowo)
if not exist "%SDK_DIR%\platforms\android-35" (
    echo [INFO] Akceptuje licencje Android SDK i pobieram API 35 + Build Tools 35.0.0...
    powershell -NoProfile -ExecutionPolicy Bypass -Command "('y' + [Environment]::NewLine) * 15 | & '%SDKMGR%' --licenses" >nul 2>nul
    call "!SDKMGR!" "platform-tools" "platforms;android-35" "build-tools;35.0.0"
    if errorlevel 1 (
        echo [BLAD] Nie udalo sie zainstalowac platformy android-35.
        pause
        exit /b 1
    )
)
echo [OK] Platforma android-35 gotowa.

REM === 3. AUTOMATYCZNE POBRANIE GRADLE 8.11.1 ===
set "GRADLE_CMD="
if exist "%~dp0gradlew.bat" set "GRADLE_CMD=%~dp0gradlew.bat"
if not defined GRADLE_CMD (
    where gradle >nul 2>nul && set "GRADLE_CMD=gradle"
)
if not defined GRADLE_CMD if exist "%~dp0.tools\gradle-8.11.1\bin\gradle.bat" (
    set "GRADLE_CMD=%~dp0.tools\gradle-8.11.1\bin\gradle.bat"
)

if not defined GRADLE_CMD (
    echo [INFO] Pobieram Gradle 8.11.1 do folderu .tools\ ...
    if not exist "%~dp0.tools" mkdir "%~dp0.tools"
    powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-8.11.1-bin.zip' -OutFile '%~dp0.tools\gradle.zip' -UseBasicParsing; Expand-Archive -Path '%~dp0.tools\gradle.zip' -DestinationPath '%~dp0.tools' -Force; Remove-Item '%~dp0.tools\gradle.zip' -Force"
    if not exist "%~dp0.tools\gradle-8.11.1\bin\gradle.bat" (
        echo [BLAD] Nie udalo sie pobrac Gradle 8.11.1.
        pause
        exit /b 1
    )
    set "GRADLE_CMD=%~dp0.tools\gradle-8.11.1\bin\gradle.bat"
)
echo [OK] Gradle: !GRADLE_CMD!

REM === 4. KOMPILACJA APK (DEBUG) ===
echo.
echo [INFO] Kompiluje podpisane wydanie XTB-Analizator.apk (pierwszy build trwa 2-5 minut)...
echo.
call "!GRADLE_CMD!" --no-daemon --stacktrace assembleRelease
if errorlevel 1 (
    echo.
    echo [BLAD] Kompilacja nie powiodla sie. Przewin wyzej i wklej mi blad z linii "FAILURE" lub "ERROR".
    pause
    exit /b 1
)

if exist "%~dp0app\build\outputs\apk\release\app-release.apk" (
    copy /Y "%~dp0app\build\outputs\apk\release\app-release.apk" "%~dp0XTB-Analizator.apk" >nul
    copy /Y "%~dp0app\build\outputs\apk\release\app-release.apk" "%~dp0pc-app\XTB-Analizator.apk" >nul
    if exist "%SDK_DIR%\build-tools\35.0.0\apksigner.bat" (
        call "%SDK_DIR%\build-tools\35.0.0\apksigner.bat" verify --verbose "%~dp0XTB-Analizator.apk"
        if errorlevel 1 (
            echo [BLAD] APK nie przeszedl weryfikacji podpisu.
            pause
            exit /b 1
        )
    )
    echo.
    echo ========================================================
    echo [SUKCES] APK release podpisany i zweryfikowany:
    echo   %~dp0XTB-Analizator.apk
    echo   Skopiowano tez do: pc-app\XTB-Analizator.apk (QR w PC!)
    echo ========================================================
    echo.
    explorer /select,"%~dp0XTB-Analizator.apk"
) else (
    echo [UWAGA] Build zakonczony, ale nie znaleziono app-release.apk.
)

pause
