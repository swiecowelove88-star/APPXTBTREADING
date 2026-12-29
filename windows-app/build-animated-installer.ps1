$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$serverEntry = Join-Path $PSScriptRoot 'server_launcher.py'
$serverOutput = Join-Path $PSScriptRoot 'src-tauri\resources'
$serverExe = Join-Path $serverOutput 'XTBServer.exe'
$desktopExe = Join-Path $PSScriptRoot 'src-tauri\target\release\xtb-analizator.exe'
$setupSource = Join-Path $PSScriptRoot 'installer\XtbAnalizatorSetup.cs'
$uninstallerSource = Join-Path $PSScriptRoot 'installer\XtbAnalizatorUninstall.cs'
$uninstallerExe = Join-Path $PSScriptRoot 'build\xtb-analizator-uninstall.exe'
$icon = Join-Path $PSScriptRoot 'src-tauri\icons\icon.ico'
$logo = Join-Path $PSScriptRoot 'installer\xtb-mark.png'
$outputDirectory = Join-Path $PSScriptRoot 'dist'
$output = Join-Path $outputDirectory 'XTB-Analizator-Windows-Setup.exe'
$compiler = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'

New-Item -ItemType Directory -Force -Path $serverOutput, $outputDirectory | Out-Null
python (Join-Path $PSScriptRoot 'make-installer-art.py')
if ($LASTEXITCODE -ne 0) { throw 'Nie udało się przygotować ikon i grafiki instalatora.' }

python -m PyInstaller --clean --noconfirm --onefile --noconsole `
    --name XTBServer `
    --add-data "$repo\pc-app;pc-app" `
    --distpath $serverOutput `
    --workpath (Join-Path $PSScriptRoot 'build\server-work') `
    --specpath (Join-Path $PSScriptRoot 'build') `
    $serverEntry
if ($LASTEXITCODE -ne 0) { throw "Pakowanie serwera Python zakończyło się kodem $LASTEXITCODE." }

if (-not (Test-Path -LiteralPath $compiler)) {
    throw "Nie znaleziono kompilatora .NET Framework: $compiler"
}
Push-Location $PSScriptRoot
try {
    if ($env:XTB_TAURI_CLI) {
        node $env:XTB_TAURI_CLI build --no-bundle
    }
    else {
        npm.cmd run tauri -- build --no-bundle
    }
}
finally {
    Pop-Location
}
if ($LASTEXITCODE -ne 0) { throw "Budowanie aplikacji Tauri zakończyło się kodem $LASTEXITCODE." }
foreach ($required in @($setupSource, $uninstallerSource, $desktopExe, $logo, $icon)) {
    if (-not (Test-Path -LiteralPath $required)) { throw "Brak pliku potrzebnego do instalatora: $required" }
}

New-Item -ItemType Directory -Force -Path (Split-Path -Parent $uninstallerExe) | Out-Null
& $compiler /nologo /target:winexe /optimize+ /platform:anycpu `
    /reference:System.dll /reference:System.Windows.Forms.dll `
    "/win32icon:$icon" "/out:$uninstallerExe" $uninstallerSource
if ($LASTEXITCODE -ne 0) { throw "Kompilator deinstalatora zakończył się kodem $LASTEXITCODE." }

& $compiler /nologo /target:winexe /optimize+ /platform:anycpu `
    /reference:System.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll `
    "/win32icon:$icon" "/resource:$desktopExe,XTB.EmbeddedApp.exe" `
    "/resource:$uninstallerExe,XTB.Uninstaller.exe" "/resource:$logo,XTB.Logo.png" "/out:$output" $setupSource
if ($LASTEXITCODE -ne 0) { throw "Kompilator instalatora zakończył się kodem $LASTEXITCODE." }

Write-Host "Utworzono instalator XTB Analizator PRO: $output"
