# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param(
    [string]$SigningDirectory,
    [string]$JavaHome,
    [ValidatePattern('^[a-z][a-z0-9._-]{1,63}$')][string]$Alias = 'retros-release',
    [string]$AndroidSdk = "$env:LOCALAPPDATA/Android/Sdk",
    [switch]$SkipChecks,
    [switch]$IncludeDeviceTests
)
$ErrorActionPreference = 'Stop'
if (!$IsWindows) { throw 'This local signing workflow requires Windows DPAPI and PowerShell 7.' }
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if (!$SigningDirectory) { $SigningDirectory = Join-Path $workspace 'artifacts/private/signing' }
$SigningDirectory = [IO.Path]::GetFullPath($SigningDirectory)
if (!$JavaHome) { $JavaHome = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Android/Android Studio/jbr' } }
foreach ($name in @('RETROS_RELEASE_STORE','RETROS_RELEASE_PASSWORD','RETROS_RELEASE_ALIAS')) {
    if (Test-Path "Env:$name") { throw "Release variable $name is already set; use a clean process." }
}
& (Join-Path $PSScriptRoot 'prepare-release-signing.ps1') -SigningDirectory $SigningDirectory -JavaHome $JavaHome -Alias $Alias -VerifyOnly
$metadata = Get-Content -LiteralPath (Join-Path $SigningDirectory 'signing-metadata.json') -Raw | ConvertFrom-Json
$apksigner = Join-Path $AndroidSdk 'build-tools/36.0.0/lib/apksigner.jar'
$java = Join-Path $JavaHome 'bin/java.exe'
$zipalign = Join-Path $AndroidSdk 'build-tools/36.0.0/zipalign.exe'
foreach ($tool in @($apksigner,$zipalign,$java)) { if (!(Test-Path -LiteralPath $tool)) { throw "Missing Android build tool: $tool" } }
$previousJava = $env:JAVA_HOME
$passwordBytes = $null
$passwordText = $null
$success = $false
[string[]]$tasks = if ($SkipChecks) { @('assembleRelease') } else { @('assembleRelease','testReleaseUnitTest','lintRelease') }
if ($IncludeDeviceTests) { $tasks += @('assembleReleaseAndroidTest','-PretrosInstrumentationBuild=release') }
Push-Location -LiteralPath $workspace
try {
    $entropy = [Text.Encoding]::UTF8.GetBytes('RetrOS local release signing v1')
    $passwordBytes = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes((Join-Path $SigningDirectory 'password.dpapi')), $entropy, [Security.Cryptography.DataProtectionScope]::CurrentUser)
    $passwordText = [Text.Encoding]::UTF8.GetString($passwordBytes)
    $env:JAVA_HOME = $JavaHome
    $env:RETROS_RELEASE_STORE = Join-Path $SigningDirectory 'retros-release.p12'
    $env:RETROS_RELEASE_PASSWORD = $passwordText
    $env:RETROS_RELEASE_ALIAS = $metadata.alias
    # Signing strings must not be persisted in a Gradle configuration cache or
    # retained in a long-lived daemon. Never pass passwords as command arguments.
    & .\gradlew.bat @tasks --console=plain --no-daemon --no-watch-fs --no-configuration-cache --no-build-cache
    if ($LASTEXITCODE -ne 0) { throw "Release build/checks failed ($LASTEXITCODE). No release is approved by this script." }
    $success = $true
} finally {
    foreach ($name in @('RETROS_RELEASE_STORE','RETROS_RELEASE_PASSWORD','RETROS_RELEASE_ALIAS')) { Remove-Item "Env:$name" -ErrorAction SilentlyContinue }
    if ($passwordBytes) { [Array]::Clear($passwordBytes, 0, $passwordBytes.Length) }
    $passwordText = $null
    if ($null -eq $previousJava) { Remove-Item Env:JAVA_HOME -ErrorAction SilentlyContinue } else { $env:JAVA_HOME = $previousJava }
    Pop-Location
}
if (!$success) { throw 'Release build did not complete.' }
$apk = Join-Path $workspace 'app/build/outputs/apk/release/app-release.apk'
if (!(Test-Path -LiteralPath $apk -PathType Leaf)) { throw 'Expected signed release APK is missing.' }
$verification = & $java -jar $apksigner verify --verbose --print-certs $apk 2>&1
if ($LASTEXITCODE -ne 0) { throw 'Release APK signature verification failed.' }
$signerLine = @($verification | ForEach-Object { $_.ToString() } | Where-Object { $_ -match '^Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)$' })
if ($signerLine.Count -ne 1 -or ($signerLine[0] -replace '^.*: ', '').ToLowerInvariant() -ne $metadata.certificateSha256) { throw 'APK signer does not match the verified release key.' }
$alignment = & $zipalign -c -P 16 -v 4 $apk 2>&1
if ($LASTEXITCODE -ne 0) { throw 'Release APK page/ZIP alignment verification failed.' }
$reportDirectory = Join-Path $workspace 'artifacts/release'
New-Item -ItemType Directory -Path $reportDirectory -Force | Out-Null
$installer = Join-Path $reportDirectory 'RetrOS.apk'
if (!$SkipChecks) {
    $staged = Join-Path $reportDirectory ("RetrOS-" + [Guid]::NewGuid().ToString('N') + '.tmp')
    try {
        [IO.File]::Copy($apk, $staged)
        [IO.File]::Move($staged, $installer, $true)
    } finally {
        if ([IO.File]::Exists($staged)) { [IO.File]::Delete($staged) }
    }
}
$report = [ordered]@{
    schemaVersion=1
    artifact='app/build/outputs/apk/release/app-release.apk'
    installer=if (!$SkipChecks) { 'artifacts/release/RetrOS.apk' } else { $null }
    apkSha256=(Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
    certificateSha256=$metadata.certificateSha256
    buildTasks=$tasks
    checksSkipped=[bool]$SkipChecks
    signatureVerified=$true
    alignment16KiBVerified=$true
    completedUtc=[DateTime]::UtcNow.ToString('o')
    distribution='Local release candidate only; not published or installed.'
    sourceBinding='Run package-corresponding-source.py create --apk with this APK, then verify --check-workspace --apk before delivery.'
}
[IO.File]::WriteAllText((Join-Path $reportDirectory 'release-verification.json'), ($report | ConvertTo-Json -Depth 4) + "`n", [Text.UTF8Encoding]::new($false))
if (!$SkipChecks) { Write-Output "RetrOS installer: $installer" }
Write-Output "APK SHA-256: $($report.apkSha256)"
if ($SkipChecks) { Write-Warning 'Tests/lint were explicitly skipped; this candidate has not passed the complete release workflow.' }
