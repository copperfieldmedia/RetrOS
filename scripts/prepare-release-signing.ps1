# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param(
    [string]$SigningDirectory,
    [string]$JavaHome,
    [ValidatePattern('^[a-z][a-z0-9._-]{1,63}$')][string]$Alias = 'retros-release',
    [switch]$VerifyOnly
)
$ErrorActionPreference = 'Stop'
if (!$IsWindows) { throw 'This local signing workflow requires Windows DPAPI and PowerShell 7.' }
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$privateRoot = [IO.Path]::GetFullPath((Join-Path $workspace 'artifacts/private'))
if (!$SigningDirectory) { $SigningDirectory = Join-Path $privateRoot 'signing' }
$SigningDirectory = [IO.Path]::GetFullPath($SigningDirectory)
if (!$SigningDirectory.StartsWith($privateRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Signing material must remain under the ignored artifacts/private directory.'
}
if (!$JavaHome) { $JavaHome = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Android/Android Studio/jbr' } }
$keytool = Join-Path $JavaHome 'bin/keytool.exe'
if (!(Test-Path -LiteralPath $keytool -PathType Leaf)) { throw 'A JDK with keytool is required; supply -JavaHome.' }
if (Test-Path Env:RETROS_SIGNING_KEY_PASSWORD) { throw 'RETROS_SIGNING_KEY_PASSWORD is already set; use a clean process.' }

Add-Type -AssemblyName System.Security.Cryptography.ProtectedData
$keystore = Join-Path $SigningDirectory 'retros-release.p12'
$protectedPassword = Join-Path $SigningDirectory 'password.dpapi'
$certificate = Join-Path $SigningDirectory 'certificate.der'
$metadataPath = Join-Path $SigningDirectory 'signing-metadata.json'
$entropy = [Text.Encoding]::UTF8.GetBytes('RetrOS local release signing v1')
$passwordBytes = $null
$randomBytes = $null
$passwordText = $null
$existing = Test-Path -LiteralPath $keystore
if ($VerifyOnly -and !$existing) { throw 'No release key exists. Run this script once without -VerifyOnly.' }
if ($existing -and (!(Test-Path -LiteralPath $protectedPassword) -or !(Test-Path -LiteralPath $metadataPath))) {
    throw 'Existing signing material is incomplete. It has been preserved; restore its matching protected password and metadata.'
}
if (!$existing -and (Test-Path -LiteralPath $SigningDirectory) -and @(Get-ChildItem -LiteralPath $SigningDirectory -Force).Count) {
    throw 'The signing directory contains partial or other material. It has been preserved; do not overwrite a potentially recoverable key.'
}

try {
    if ($existing) {
        $metadata = Get-Content -LiteralPath $metadataPath -Raw | ConvertFrom-Json
        if ($metadata.schemaVersion -ne 1 -or $metadata.alias -ne $Alias -or $metadata.protection -ne 'Windows DPAPI CurrentUser') {
            throw 'Signing metadata does not match the requested alias/protection format.'
        }
        $passwordBytes = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($protectedPassword), $entropy, [Security.Cryptography.DataProtectionScope]::CurrentUser)
        $passwordText = [Text.Encoding]::UTF8.GetString($passwordBytes)
    } else {
        New-Item -ItemType Directory -Path $SigningDirectory -Force | Out-Null
        # Restrict the new private directory to its Windows user and SYSTEM.
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
        $systemSid = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
        $acl = [Security.AccessControl.DirectorySecurity]::new()
        $acl.SetOwner($sid)
        $acl.SetAccessRuleProtection($true, $false)
        foreach ($identity in @($sid,$systemSid)) {
            $rule = [Security.AccessControl.FileSystemAccessRule]::new($identity, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow')
            $acl.AddAccessRule($rule)
        }
        Set-Acl -LiteralPath $SigningDirectory -AclObject $acl
        $randomBytes = [byte[]]::new(32)
        [Security.Cryptography.RandomNumberGenerator]::Fill($randomBytes)
        $passwordText = [Convert]::ToBase64String($randomBytes)
        $passwordBytes = [Text.Encoding]::UTF8.GetBytes($passwordText)
        $encrypted = [Security.Cryptography.ProtectedData]::Protect($passwordBytes, $entropy, [Security.Cryptography.DataProtectionScope]::CurrentUser)
        [IO.File]::WriteAllBytes($protectedPassword, $encrypted)
    }
    $env:RETROS_SIGNING_KEY_PASSWORD = $passwordText
    if (!$existing) {
        $keytoolOutput = & $keytool '-J-Duser.language=en' '-J-Duser.country=US' -genkeypair -noprompt -storetype PKCS12 -keystore $keystore -alias $Alias -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 10000 -dname 'CN=RetrOS Release, OU=Application Signing' '-storepass:env' RETROS_SIGNING_KEY_PASSWORD '-keypass:env' RETROS_SIGNING_KEY_PASSWORD 2>&1
        if ($LASTEXITCODE -ne 0) { throw 'Release key generation failed. Partial private material has been retained for recovery.' }
    }
    $listing = & $keytool '-J-Duser.language=en' '-J-Duser.country=US' -list -v -storetype PKCS12 -keystore $keystore -alias $Alias '-storepass:env' RETROS_SIGNING_KEY_PASSWORD 2>&1
    if ($LASTEXITCODE -ne 0 -or ($listing -join "`n") -notmatch 'Entry type: PrivateKeyEntry') { throw 'Release keystore/alias verification failed.' }
    $keytoolOutput = & $keytool -exportcert -storetype PKCS12 -keystore $keystore -alias $Alias -file $certificate '-storepass:env' RETROS_SIGNING_KEY_PASSWORD 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'Release certificate export failed.' }
    $fingerprint = (Get-FileHash -LiteralPath $certificate -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($existing -and $fingerprint -ne $metadata.certificateSha256) { throw 'Release certificate differs from the recorded signing identity.' }
    if (!$existing) {
        $metadata = [ordered]@{
            schemaVersion=1
            alias=$Alias
            storeType='PKCS12'
            keyAlgorithm='RSA-3072'
            signatureAlgorithm='SHA256withRSA'
            certificateSha256=$fingerprint
            protection='Windows DPAPI CurrentUser'
            createdUtc=[DateTime]::UtcNow.ToString('o')
            backupStatus='Local key only; no independent recovery backup has been verified.'
        }
        [IO.File]::WriteAllText($metadataPath, ($metadata | ConvertTo-Json) + "`n", [Text.UTF8Encoding]::new($false))
    }
    Write-Output ('Release signing identity ' + $(if ($existing) { 'verified' } else { 'created' }) + '. SHA-256 certificate: ' + $fingerprint)
} finally {
    Remove-Item Env:RETROS_SIGNING_KEY_PASSWORD -ErrorAction SilentlyContinue
    if ($passwordBytes) { [Array]::Clear($passwordBytes, 0, $passwordBytes.Length) }
    if ($randomBytes) { [Array]::Clear($randomBytes, 0, $randomBytes.Length) }
    $passwordText = $null
    $keytoolOutput = $null
    $listing = $null
}
