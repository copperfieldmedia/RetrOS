; SPDX-License-Identifier: Apache-2.0
; Keep AppId stable so later versions upgrade the same per-user installation.
#define ProductName "RetrOS Companion"
#define ProgramFile "RetrOS Companion.exe"
#define ProjectUrl "https://github.com/copperfieldmedia/RetrOS"
#ifndef PayloadDir
  #error Use scripts/build-windows-installer.ps1 to supply the published companion.
#endif
#ifndef OutputPath
  #error An installer output directory is required.
#endif

[Setup]
AppId={{638FDF98-361B-4A48-B8E5-E60F5A92C855}
AppName={#ProductName}
AppVersion={#GetVersionNumbersString(PayloadDir + "\" + ProgramFile)}
AppPublisher=RetrOS
AppPublisherURL={#ProjectUrl}
AppSupportURL={#ProjectUrl}/issues
AppUpdatesURL={#ProjectUrl}/releases
VersionInfoVersion={#GetVersionNumbersString(PayloadDir + "\" + ProgramFile)}
VersionInfoDescription=RetrOS Companion for Windows Setup
DefaultDirName={localappdata}\Programs\RetrOS Companion
DefaultGroupName=RetrOS
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
DisableWelcomePage=no
DisableProgramGroupPage=yes
WizardStyle=modern dynamic
SetupIconFile=..\RetrOS.Companion\Assets\retros.ico
UninstallDisplayIcon={app}\{#ProgramFile}
OutputDir={#OutputPath}
OutputBaseFilename=RetrOS-Companion-Setup-x64
Compression=lzma2/normal
SolidCompression=yes
CloseApplications=yes
RestartApplications=no

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#PayloadDir}\{#ProgramFile}"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#PayloadDir}\RETROS-LICENSE.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#PayloadDir}\THIRD_PARTY_NOTICES.md"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#PayloadDir}\DOTNET-LICENSE.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#PayloadDir}\DOTNET-THIRD-PARTY-NOTICES.txt"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\{#ProductName}"; Filename: "{app}\{#ProgramFile}"; WorkingDir: "{app}"
Name: "{userdesktop}\{#ProductName}"; Filename: "{app}\{#ProgramFile}"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#ProgramFile}"; Description: "Open RetrOS Companion"; WorkingDir: "{app}"; Flags: nowait postinstall skipifsilent
