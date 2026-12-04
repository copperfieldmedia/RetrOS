# SPDX-License-Identifier: Apache-2.0
# Exercise the actual package in an unused install slot for the current user.
[CmdletBinding()]
param([string]$Installer, [string]$PublishedDirectory)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if (-not $PublishedDirectory) { $PublishedDirectory = Join-Path $repo 'artifacts/windows' }
if (-not $Installer) { $Installer = Join-Path $PublishedDirectory 'RetrOS-Companion-Setup-x64.exe' }
$setup = (Resolve-Path -LiteralPath $Installer).Path
$uninstallKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{638FDF98-361B-4A48-B8E5-E60F5A92C855}_is1'
if (Test-Path -LiteralPath $uninstallKey) { throw 'RetrOS Companion is already installed for this Windows user. Run this install/uninstall check in a clean user profile.' }
$link = Join-Path ([Environment]::GetFolderPath('Programs')) 'RetrOS/RetrOS Companion.lnk'
$desktopLink = Join-Path ([Environment]::GetFolderPath('DesktopDirectory')) 'RetrOS Companion.lnk'
if ((Test-Path -LiteralPath $link) -or (Test-Path -LiteralPath $desktopLink)) { throw 'An existing RetrOS shortcut in this profile would be affected by the install check.' }

$id = [Guid]::NewGuid().ToString('N')
$tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$scratch = [IO.Directory]::CreateDirectory((Join-Path $tempRoot "RetrOS-installer-$id")).FullName
$target = [IO.Path]::GetFullPath((Join-Path $scratch 'Programs/RetrOS Companion'))
$program = Join-Path $target 'RetrOS Companion.exe'
$uninstaller = Join-Path $target 'unins000.exe'
$settings = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'RetrOS Companion'
$marker = Join-Path $settings "install-check-$id.txt"
$quiet = @('/VERYSILENT','/SP-','/SUPPRESSMSGBOXES','/NORESTART')

function Run-Program([string]$File, [string[]]$Arguments) {
    $launch = [Diagnostics.ProcessStartInfo]::new($File)
    $launch.UseShellExecute = $false
    $launch.WindowStyle = 'Hidden'
    foreach ($argument in $Arguments) { $launch.ArgumentList.Add($argument) }
    $process = [Diagnostics.Process]::Start($launch)
    try {
        if (-not $process.WaitForExit(180000)) { throw "Timed out waiting for $File" }
        if ($process.ExitCode -ne 0) { throw "$File returned $($process.ExitCode)" }
    } finally { $process.Dispose() }
}
try {
    Run-Program $setup ($quiet + "/DIR=$target" + '/TASKS=')
    $entry = Get-ItemProperty -LiteralPath $uninstallKey
    if ($entry.InstallLocation.TrimEnd('\') -ne $target -or $entry.DisplayName -notlike 'RetrOS Companion*') { throw 'Installed apps entry has the wrong name or location.' }
    foreach ($name in 'RetrOS Companion.exe','RETROS-LICENSE.txt','THIRD_PARTY_NOTICES.md','DOTNET-LICENSE.txt','DOTNET-THIRD-PARTY-NOTICES.txt') {
        if ((Get-FileHash -LiteralPath (Join-Path $target $name)).Hash -ne (Get-FileHash -LiteralPath (Join-Path $PublishedDirectory $name)).Hash) { throw "Installed payload differs: $name" }
    }
    if (-not (Test-Path -LiteralPath $link)) { throw 'Start menu shortcut missing.' }
    if (Test-Path -LiteralPath $desktopLink) { throw 'Setup created a desktop shortcut without the option being selected.' }
    $shortcut = (New-Object -ComObject WScript.Shell).CreateShortcut($link)
    if ($shortcut.TargetPath -ne $program) { throw 'Start menu shortcut points to the wrong application.' }
    Write-Output 'Passed installation, payload hashes, Start menu and Installed apps registration.'

    # Only this uniquely named marker is touched in the real settings directory.
    [IO.Directory]::CreateDirectory($settings) | Out-Null
    [IO.File]::WriteAllText($marker, $id)
    Run-Program $setup ($quiet + '/TASKS=desktopicon')
    if ((Get-ItemProperty -LiteralPath $uninstallKey).InstallLocation.TrimEnd('\') -ne $target -or -not (Test-Path -LiteralPath $link)) { throw 'The second install lost the selected location or shortcut.' }
    if (-not (Test-Path -LiteralPath $desktopLink) -or (New-Object -ComObject WScript.Shell).CreateShortcut($desktopLink).TargetPath -ne $program) { throw 'The optional desktop shortcut did not point to the installed companion.' }
    $render = Join-Path $scratch 'launch.png'
    Run-Program $program @('--render', $render)
    if ((Get-Item -LiteralPath $render).Length -lt 1024) { throw 'The installed companion did not render its main window.' }
    Write-Output 'Passed in-place reinstall, optional desktop shortcut and launch of the installed companion.'
    Run-Program $uninstaller $quiet
    for ($n=0; $n -lt 50 -and (Test-Path -LiteralPath $uninstallKey); $n++) { Start-Sleep -Milliseconds 150 }
    if ((Test-Path -LiteralPath $uninstallKey) -or (Test-Path -LiteralPath $program) -or (Test-Path -LiteralPath $link) -or (Test-Path -LiteralPath $desktopLink)) { throw 'Uninstall left an application, registration or shortcut.' }
    if ([IO.File]::ReadAllText($marker) -ne $id) { throw 'Uninstall removed user data.' }
    Write-Output 'Passed uninstall and preservation of user data.'
} finally {
    if (Test-Path -LiteralPath $marker) { Remove-Item -LiteralPath $marker }
    $installed = Get-ItemProperty -LiteralPath $uninstallKey -ErrorAction SilentlyContinue
    if ($installed -and $installed.InstallLocation.TrimEnd('\') -eq $target -and (Test-Path -LiteralPath $uninstaller)) {
        Run-Program $uninstaller $quiet
    }
    # Preserve the files if Windows still registers the test installation.
    $resolved = (Resolve-Path -LiteralPath $scratch).Path
    if (-not (Test-Path -LiteralPath $uninstallKey) -and $resolved -eq [IO.Path]::GetFullPath((Join-Path $tempRoot "RetrOS-installer-$id"))) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
