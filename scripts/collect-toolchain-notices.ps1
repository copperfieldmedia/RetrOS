# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param(
    [string]$AndroidSdk = "$env:LOCALAPPDATA/Android/Sdk",
    [string]$GradleHome
)
$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$ndk = Join-Path $AndroidSdk 'ndk/28.2.13676358'
if (!$GradleHome) {
    $matches = @(Get-ChildItem -LiteralPath "$env:USERPROFILE/.gradle/wrapper/dists/gradle-9.3.1-bin" -Directory | ForEach-Object {
        $candidate = Join-Path $_.FullName 'gradle-9.3.1'
        if (Test-Path -LiteralPath (Join-Path $candidate 'LICENSE')) { $candidate }
    })
    if ($matches.Count -ne 1) { throw 'Supply -GradleHome for the Gradle 9.3.1 distribution.' }
    $GradleHome = $matches[0]
}
$destination = Join-Path $workspace 'licenses/toolchain'
New-Item -ItemType Directory -Path $destination -Force | Out-Null
$items = @(
    @{root=$ndk; input='NOTICE'; output='android-ndk-r28c-NOTICE.txt'},
    @{root=$ndk; input='NOTICE.toolchain'; output='android-ndk-r28c-toolchain-NOTICE.txt'},
    @{root=$ndk; input='source.properties'; output='android-ndk-r28c-source.properties'},
    @{root=$ndk; input='toolchains/llvm/prebuilt/windows-x86_64/AndroidVersion.txt'; output='clang-r530567e-version.txt'},
    @{root=$ndk; input='toolchains/llvm/prebuilt/windows-x86_64/clang_source_info.md'; output='clang-r530567e-source-info.md'},
    @{root=$GradleHome; input='LICENSE'; output='gradle-9.3.1-LICENSE.txt'},
    @{root=$GradleHome; input='NOTICE'; output='gradle-9.3.1-NOTICE.txt'}
)
$records = foreach ($item in $items) {
    $source = Join-Path $item.root $item.input
    $target = Join-Path $destination $item.output
    Copy-Item -LiteralPath $source -Destination $target -Force
    [ordered]@{file=$item.output; source=$item.input; sha256=(Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant()}
}
$report = [ordered]@{
    schemaVersion=1
    androidNdk='28.2.13676358'
    androidNdkSource='https://android.googlesource.com/platform/ndk/+/ndk-r28-release/'
    llvmBaseCommit='3b5e7c83a6e226d5bd7ed2e9b67449b64812074c'
    llvmAndroidPatchesCommit='e727bfb014bd436f581a66a450c939a6983a1fc3'
    gradle='9.3.1'
    gradleDistribution='https://services.gradle.org/distributions/gradle-9.3.1-bin.zip'
    gradleDistributionSha256='b266d5ff6b90eada6dc3b20cb090e3731302e553a27c5d3e4df1f0d76beaff06'
    scope='Complete notices supplied by the pinned build tools, including LLVM runtimes; no tool executables or private paths.'
    files=@($records)
}
[IO.File]::WriteAllText((Join-Path $destination 'provenance.json'), ($report | ConvertTo-Json -Depth 8) + "`n", [Text.UTF8Encoding]::new($false))
Write-Host 'Collected pinned NDK/LLVM and Gradle notices.'
