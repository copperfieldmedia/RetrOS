[CmdletBinding()]
param(
    [ValidateSet('arm64-v8a','x86_64')][string]$Abi = 'arm64-v8a',
    [string]$AndroidSdk = "$env:LOCALAPPDATA/Android/Sdk",
    [string]$BuildDirectory,
    [ValidateRange(1,32)][int]$Jobs = 4
)
$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if (!$BuildDirectory) { $BuildDirectory = Join-Path $workspace "artifacts/native-sameboy-previous-build/$Abi" }
$cmake = Join-Path $AndroidSdk 'cmake/3.22.1/bin/cmake.exe'
$ninja = Join-Path $AndroidSdk 'cmake/3.22.1/bin/ninja.exe'
$toolchain = Join-Path $AndroidSdk 'ndk/28.2.13676358/build/cmake/android.toolchain.cmake'
foreach ($tool in @($cmake,$ninja,$toolchain)) { if (!(Test-Path -LiteralPath $tool)) { throw "Missing pinned tool: $tool" } }
& (Join-Path $PSScriptRoot 'prepare-sameboy-previous.ps1') -VerifyOnly
& $cmake -S (Join-Path $workspace 'native/cores/sameboy_previous') -B $BuildDirectory -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" "-DCMAKE_TOOLCHAIN_FILE=$toolchain" "-DANDROID_ABI=$Abi" -DANDROID_PLATFORM=android-26 -DCMAKE_BUILD_TYPE=Release -DCMAKE_EXPORT_COMPILE_COMMANDS=ON
if ($LASTEXITCODE -ne 0) { throw 'SameBoy 1.0.4 configure failed' }
& $cmake --build $BuildDirectory --target retros_sameboy_previous --parallel $Jobs
if ($LASTEXITCODE -ne 0) { throw 'SameBoy 1.0.4 build failed' }
Write-Host "Built $BuildDirectory/libretros_sameboy_previous.so"
