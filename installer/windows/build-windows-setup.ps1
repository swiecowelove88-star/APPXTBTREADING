param(
    [string]$Version = "3.2.0",
    [string]$OutputDirectory = ""
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\")).Path
if (-not $OutputDirectory) {
    $OutputDirectory = Join-Path $repoRoot "dist\windows"
}
$OutputDirectory = [System.IO.Path]::GetFullPath($OutputDirectory)
$bundleDirectory = Join-Path $repoRoot "build\windows-installer"
$workDirectory = Join-Path $bundleDirectory "work"
$executableDirectory = Join-Path $bundleDirectory "bin"
$iconPath = Join-Path $PSScriptRoot "icon.ico"
$issPath = Join-Path $PSScriptRoot "XTB-Analizator.iss"

New-Item -ItemType Directory -Force -Path $bundleDirectory, $OutputDirectory | Out-Null
python (Join-Path $PSScriptRoot "make_icon.py")
if ($LASTEXITCODE -ne 0) {
    throw "Nie udało się wygenerować ikony instalatora."
}
python -m PyInstaller --clean --noconfirm --onefile --windowed `
    --name "XTBAnalizator" `
    --icon $iconPath `
    --hidden-import pystray._win32 `
    --hidden-import pystray._util.win32 `
    --add-data "$iconPath;app-icon.ico" `
    --add-data "$repoRoot\pc-app;pc-app" `
    --distpath $executableDirectory `
    --workpath $workDirectory `
    --specpath $bundleDirectory `
    (Join-Path $PSScriptRoot "launcher.py")
if ($LASTEXITCODE -ne 0) {
    throw "PyInstaller zakończył się kodem $LASTEXITCODE."
}

$iscc = Get-Command ISCC.exe -ErrorAction SilentlyContinue
if (-not $iscc) {
    $candidates = @(
        "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe",
        "$env:ProgramFiles\Inno Setup 6\ISCC.exe"
    )
    $isccPath = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if (-not $isccPath) {
        throw "Nie znaleziono ISCC.exe. Zainstaluj Inno Setup 6 i ponów budowanie."
    }
    $iscc = @{ Source = $isccPath }
}

$env:XTB_SETUP_VERSION = $Version
$env:XTB_SETUP_OUTPUT = $OutputDirectory
& $iscc.Source $issPath
if ($LASTEXITCODE -ne 0) {
    throw "Inno Setup zakończył się kodem $LASTEXITCODE."
}
Write-Host "Gotowy instalator: $(Join-Path $OutputDirectory 'XTB-Analizator-Setup-x64.exe')"
