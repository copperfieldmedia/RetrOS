# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param(
    [string]$PublishedDirectory,
    [string]$OutputDirectory,
    [string]$Compiler,
    [string]$DotNet
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $repo 'artifacts/windows' }
$output = [IO.Directory]::CreateDirectory([IO.Path]::GetFullPath($OutputDirectory)).FullName

if (-not $Compiler) {
    $known = @(
        (Get-Command ISCC.exe -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source),
        (Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6/ISCC.exe'),
        (Join-Path $env:LOCALAPPDATA 'Programs/Inno Setup 6/ISCC.exe'),
        (Join-Path $repo 'local-tools/inno-6.7.4/compiler/ISCC.exe')
    )
    $Compiler = $known | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Leaf) } | Select-Object -First 1
}
if (-not $Compiler) { throw 'Install Inno Setup 6.7 or supply -Compiler with the path to ISCC.exe.' }

if (-not $PublishedDirectory) {
    if (-not $DotNet) {
        $localDotNet = Join-Path $repo 'local-tools/dotnet/dotnet.exe'
        $DotNet = if (Test-Path -LiteralPath $localDotNet) { $localDotNet } else { 'dotnet' }
    }
    $PublishedDirectory = Join-Path $repo 'artifacts/windows'
    & $DotNet run --project (Join-Path $repo 'windows/RetrOS.Companion.Tests') -c Release -- --offline
    if ($LASTEXITCODE -ne 0) { throw 'The companion checks failed.' }
    & $DotNet publish (Join-Path $repo 'windows/RetrOS.Companion/RetrOS.Companion.csproj') -c Release -o $PublishedDirectory
    if ($LASTEXITCODE -ne 0) { throw 'The self-contained Windows publish failed.' }
}
$payload = (Resolve-Path -LiteralPath $PublishedDirectory).Path
$definition = Join-Path $repo 'windows/installer/RetrOS-Companion.iss'
& $Compiler '/Qp' "/DPayloadDir=$payload" "/DOutputPath=$output" $definition
if ($LASTEXITCODE -ne 0) { throw 'Inno Setup could not build the installer.' }
$installer = Get-Item -LiteralPath (Join-Path $output 'RetrOS-Companion-Setup-x64.exe')
Write-Output "$($installer.FullName) ($($installer.Length) bytes)"
