# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param(
    [ValidateSet('arm64-v8a','x86_64')][string]$Abi = 'arm64-v8a',
    [string]$AndroidSdk = "$env:LOCALAPPDATA/Android/Sdk",
    [string]$BuildDirectory,
    [ValidateRange(1,32)][int]$Jobs = 2
)
$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if (!$BuildDirectory) { $BuildDirectory = Join-Path $workspace "artifacts/native-all-build/$Abi" }
foreach ($core in @('sameboy','sameboy-previous','mgba','mesen','bsnes','blastem')) {
    & (Join-Path $PSScriptRoot "prepare-$core.ps1") -VerifyOnly
}
$cmake = Join-Path $AndroidSdk 'cmake/3.22.1/bin/cmake.exe'
$ninja = Join-Path $AndroidSdk 'cmake/3.22.1/bin/ninja.exe'
$toolchain = Join-Path $AndroidSdk 'ndk/28.2.13676358/build/cmake/android.toolchain.cmake'
foreach ($tool in @($cmake,$ninja,$toolchain)) { if (!(Test-Path -LiteralPath $tool)) { throw "Missing pinned tool: $tool" } }
& $cmake -S (Join-Path $workspace 'native') -B $BuildDirectory -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" "-DCMAKE_TOOLCHAIN_FILE=$toolchain" "-DANDROID_ABI=$Abi" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DCMAKE_EXPORT_COMPILE_COMMANDS=ON
if ($LASTEXITCODE -ne 0) { throw 'Native configure failed' }
$targets=@('retros_sameboy','retros_sameboy_previous','retros_mgba','retros_nes','retros_snes','retros_blastem','retros_jni')
if($Abi -eq 'arm64-v8a'){$targets+=@('retros_n64','swanstation_libretro')}
& $cmake --build $BuildDirectory --target @targets --parallel $Jobs
if ($LASTEXITCODE -ne 0) { throw 'Native build failed' }
if($Abi -eq 'arm64-v8a') {
    py -3 (Join-Path $workspace 'scripts/build-dolphin.py') --sdk $AndroidSdk --output (Join-Path $workspace 'app/build/generated/dolphin') --jobs $Jobs
    if($LASTEXITCODE -ne 0){throw 'Dolphin build failed'}
}
Write-Host "Built supported core libraries and JNI host for $Abi. Rebuild the APK to install modified libraries."
