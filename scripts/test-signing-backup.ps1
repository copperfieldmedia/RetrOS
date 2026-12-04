# SPDX-License-Identifier: Apache-2.0
# Exercises the complete backup route using a disposable identity before a real key is read.
[CmdletBinding()]
param([string]$JavaHome = 'C:/Program Files/Android/Android Studio/jbr')
$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$fixtureRoot = Join-Path $workspace ('artifacts/private/signing-fixture-'+[Guid]::NewGuid().ToString('N'))
$fixtureSigning = Join-Path $fixtureRoot 'original'
& (Join-Path $PSScriptRoot 'prepare-release-signing.ps1') -SigningDirectory $fixtureSigning -JavaHome $JavaHome | Out-Null
$meta = Get-Content -LiteralPath (Join-Path $fixtureSigning 'signing-metadata.json') -Raw | ConvertFrom-Json
$backup = Join-Path $fixtureRoot 'encrypted/fixture.age'
$identity = Join-Path $fixtureRoot 'identity/fixture.key'
$fixtureReport = 'signing-portable-fixture-working.json'
$before = @{}
Get-ChildItem -LiteralPath $fixtureSigning -File | ForEach-Object { $before[$_.Name]=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash }
& (Join-Path $PSScriptRoot 'backup-release-signing.ps1') -SigningDirectory $fixtureSigning -BackupPath $backup -IdentityPath $identity -ExpectedCertificate $meta.certificateSha256 -JavaHome $JavaHome -ReportName $fixtureReport | Out-Null
# Verify mode must work even when given an absent original directory and no DPAPI material.
& (Join-Path $PSScriptRoot 'backup-release-signing.ps1') -Mode Verify -SigningDirectory (Join-Path $fixtureRoot 'absent-original') -BackupPath $backup -IdentityPath $identity -ExpectedCertificate $meta.certificateSha256 -JavaHome $JavaHome -ReportName $fixtureReport | Out-Null
$inheritedRestrictiveAcls = @($backup,$identity) | ForEach-Object {
    $acl=Get-Acl -LiteralPath $_
    @($acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]) | Where-Object { $_.IsInherited -and $_.AccessControlType -eq 'Allow' }).Count -gt 0
}
if ($false -in $inheritedRestrictiveAcls) { throw 'Fixture did not exercise restrictive inherited file permissions.' }
foreach ($file in @($backup,$identity)) {
    $originalAcl=Get-Acl -LiteralPath $file
    $broaderAcl=Get-Acl -LiteralPath $file
    $everyone=[Security.Principal.SecurityIdentifier]::new('S-1-1-0')
    $broaderAcl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($everyone,'Read','Allow'))
    try {
        Set-Acl -LiteralPath $file -AclObject $broaderAcl
        $rejected=$false
        try {
            & (Join-Path $PSScriptRoot 'backup-release-signing.ps1') -Mode Verify -SigningDirectory (Join-Path $fixtureRoot 'absent-original') -BackupPath $backup -IdentityPath $identity -ExpectedCertificate $meta.certificateSha256 -JavaHome $JavaHome -ReportName $fixtureReport | Out-Null
        } catch {
            if ($_.Exception.Message -ne 'Private recovery file permits another identity.') { throw }
            $rejected=$true
        }
        if (!$rejected) { throw 'Broad explicit file permissions were accepted.' }
    } finally { Set-Acl -LiteralPath $file -AclObject $originalAcl }
}
Get-ChildItem -LiteralPath $fixtureSigning -File | ForEach-Object { if ($before[$_.Name] -ne (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash) { throw 'Fixture original signing material changed.' } }
$report = Get-Content -LiteralPath (Join-Path (Join-Path $workspace 'artifacts') $fixtureReport) -Raw | ConvertFrom-Json
$report | Add-Member -NotePropertyName testScope -NotePropertyValue 'Disposable generated key only; real RetrOS release key was not accessed.'
$report | Add-Member -NotePropertyName verifyModeAcceptedAbsentOriginalDirectory -NotePropertyValue $true
$report | Add-Member -NotePropertyName inheritedRestrictiveFileAclsAccepted -NotePropertyValue $true
$report | Add-Member -NotePropertyName broadBackupFileAceRejected -NotePropertyValue $true
$report | Add-Member -NotePropertyName broadIdentityFileAceRejected -NotePropertyValue $true
[IO.File]::WriteAllText((Join-Path $workspace 'artifacts/signing-portable-fixture-test.json'),($report | ConvertTo-Json -Depth 5)+"`n",[Text.UTF8Encoding]::new($false))
Write-Output 'Disposable signing recovery fixture passed, including independent Verify mode and unchanged original files.'
