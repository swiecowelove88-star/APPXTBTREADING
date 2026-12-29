#define AppName "XTB Analizator PRO"
#define AppExe "XTBAnalizator.exe"
#define AppVersion GetEnv("XTB_SETUP_VERSION")
#define AppOutput GetEnv("XTB_SETUP_OUTPUT")

[Setup]
AppId={{5B4738EC-193A-4C3B-985B-5C82055B4B29}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=XTB Analizator PRO
AppPublisherURL=https://github.com/swiecowelove88-star/APPXTBTREADING
DefaultDirName={localappdata}\Programs\XTB Analizator PRO
DefaultGroupName={#AppName}
PrivilegesRequired=lowest
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
MinVersion=10.0.17763
OutputDir={#AppOutput}
OutputBaseFilename=XTB-Analizator-Setup-x64
SetupIconFile=icon.ico
UninstallDisplayIcon={app}\{#AppExe}
WizardStyle=modern
Compression=lzma2
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
DisableProgramGroupPage=yes
DisableDirPage=no
UsePreviousAppDir=yes
PrivilegesRequiredOverridesAllowed=commandline
VersionInfoVersion={#AppVersion}.0
VersionInfoCompany=XTB Analizator PRO
VersionInfoDescription=XTB Analizator PRO — instalator dla Windows 10/11
VersionInfoProductName=XTB Analizator PRO
VersionInfoProductVersion={#AppVersion}
Uninstallable=yes

[Languages]
Name: "polish"; MessagesFile: "compiler:Languages\Polish.isl"

[Tasks]
Name: "desktopicon"; Description: "Utwórz skrót na pulpicie"; GroupDescription: "Skróty:"; Flags: checkedonce

[Files]
Source: "..\..\build\windows-installer\bin\XTBAnalizator.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "..\..\README.md"; DestDir: "{app}\docs"; DestName: "README.md"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\XTB Analizator PRO"; Filename: "{app}\{#AppExe}"; WorkingDir: "{app}"
Name: "{autodesktop}\XTB Analizator PRO"; Filename: "{app}\{#AppExe}"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#AppExe}"; Description: "Uruchom XTB Analizator PRO"; Flags: postinstall nowait skipifsilent
