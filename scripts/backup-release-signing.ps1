# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param(
    [ValidateSet('Create','Verify')][string]$Mode = 'Create',
    [string]$SigningDirectory,
    [string]$BackupPath,
    [string]$IdentityPath,
    [string]$JavaHome = 'C:/Program Files/Android/Android Studio/jbr',
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ExpectedCertificate = '02f78b16e0d5b6249711780664328b4a0489e1358d46446e1df29aa1c78128da',
    [ValidatePattern('^signing-[a-z0-9-]+\.json$')][string]$ReportName = 'signing-portable-recovery.json'
)
$ErrorActionPreference = 'Stop'
if (!$IsWindows -or $PSVersionTable.PSVersion.Major -lt 7) { throw 'This local backup wrapper requires Windows PowerShell 7; the age format and Java recovery probe are portable.' }
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$privateRoot = [IO.Path]::GetFullPath((Join-Path $workspace 'artifacts/private'))
$alias = 'retros-release'
if (!$BackupPath) { $BackupPath = Join-Path $privateRoot 'signing-portable-backup/retros-signing-recovery.age' }
if (!$IdentityPath) { $IdentityPath = Join-Path $privateRoot 'signing-recovery-identity/retros-signing-recovery.key' }
if (!$SigningDirectory) { $SigningDirectory = Join-Path $privateRoot 'signing' }

function Private-Path([string]$Path) {
    $full = [IO.Path]::GetFullPath($Path)
    if (!$full.StartsWith($privateRoot + [IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) { throw 'Private recovery material must stay beneath ignored artifacts/private.' }
    $cursor = $full
    while ($cursor -and $cursor.Length -ge $privateRoot.Length) {
        if ((Test-Path -LiteralPath $cursor) -and ((Get-Item -LiteralPath $cursor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Recovery paths cannot use links or reparse points.' }
        $cursor = Split-Path $cursor -Parent
    }
    return $full
}
function Private-Directory([string]$Path,[bool]$Create) {
    $full = Private-Path $Path
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    if (!(Test-Path -LiteralPath $full)) {
        if (!$Create) { throw 'Private recovery directory is unavailable.' }
        New-Item -ItemType Directory -Path $full | Out-Null
        $acl = [Security.AccessControl.DirectorySecurity]::new()
        $acl.SetOwner($sid); $acl.SetAccessRuleProtection($true,$false)
        foreach ($identity in @($sid,$system)) { $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($identity,'FullControl','ContainerInherit,ObjectInherit','None','Allow')) }
        Set-Acl -LiteralPath $full -AclObject $acl
    }
    $acl = Get-Acl -LiteralPath $full
    if (!$acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $sid.Value) { throw 'Recovery directory must have protected owner-only permissions.' }
    foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
        if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin @($sid.Value,$system.Value)) { throw 'Recovery directory permits another identity.' }
    }
    return $full
}
function Private-File([string]$Path) {
    $full=Private-Path $Path
    if (!(Test-Path -LiteralPath $full -PathType Leaf)) { throw 'Private recovery file is unavailable.' }
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl=Get-Acl -LiteralPath $full
    if ($acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $sid.Value) { throw 'Private recovery file must belong to the current user.' }
    # Inheriting the restricted parent is valid. Explicit broader file ACEs are not.
    foreach ($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])) {
        if ($rule.AccessControlType -eq 'Allow' -and $rule.IdentityReference.Value -notin @($sid.Value,'S-1-5-18')) { throw 'Private recovery file permits another identity.' }
    }
    return $full
}
function Tool([string]$Executable,[string[]]$Arguments,[byte[]]$InputBytes) {
    $start = [Diagnostics.ProcessStartInfo]::new($Executable)
    $start.UseShellExecute=$false; $start.CreateNoWindow=$true
    $start.RedirectStandardInput=$true; $start.RedirectStandardOutput=$true; $start.RedirectStandardError=$true
    foreach ($argument in $Arguments) { $start.ArgumentList.Add($argument) }
    foreach ($name in @('RETROS_SIGNING_KEY_PASSWORD','RETROS_RELEASE_PASSWORD','RETROS_RELEASE_STORE','RETROS_RELEASE_ALIAS','JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS')) { $start.Environment.Remove($name) | Out-Null }
    $process = [Diagnostics.Process]::new(); $process.StartInfo=$start
    $output = [IO.MemoryStream]::new()
    try {
        if (!$process.Start()) { throw 'Recovery tool could not start.' }
        $reading=$process.StandardOutput.BaseStream.CopyToAsync($output)
        $errors=$process.StandardError.ReadToEndAsync()
        if ($InputBytes) { $process.StandardInput.BaseStream.Write($InputBytes,0,$InputBytes.Length) }
        $process.StandardInput.Close()
        if (!$process.WaitForExit(60000)) { $process.Kill($true); throw 'Recovery tool timed out.' }
        $reading.GetAwaiter().GetResult(); $discardedErrors=$errors.GetAwaiter().GetResult()
        if ($output.Length -gt 2MB) { throw 'Recovery tool output exceeded the bound.' }
        return [pscustomobject]@{Code=$process.ExitCode; Bytes=$output.ToArray()}
    } finally {
        if ($output.Capacity) { [Array]::Clear($output.GetBuffer(),0,$output.Capacity) }
        $discardedErrors=$null; $output.Dispose(); $process.Dispose()
    }
}
function Write-Part([IO.Stream]$Stream,[byte[]]$Bytes,[int]$Maximum) {
    if ($Bytes.Length -lt 1 -or $Bytes.Length -gt $Maximum) { throw 'Signing recovery component exceeds its format bounds.' }
    $size=$Bytes.Length
    $header=[byte[]]@(($size -shr 24 -band 255),($size -shr 16 -band 255),($size -shr 8 -band 255),($size -band 255))
    $Stream.Write($header,0,4); $Stream.Write($Bytes,0,$Bytes.Length)
}
function Recover([byte[]]$Ciphertext,[string]$Identity,[string]$Certificate=$expectedCertificate) {
    # This route never reads the original signing directory or calls Windows DPAPI.
    if ($Ciphertext.Length -lt 32 -or $Ciphertext.Length -gt 2MB) { throw 'Recovery ciphertext is outside its size bound.' }
    $plain=$null
    try {
        $decrypted=Tool $age @('--decrypt','--identity',$Identity) $Ciphertext
        $plain=$decrypted.Bytes
        if ($decrypted.Code -ne 0) { return $null }
        $checked=Tool $java @($probe,$alias,$Certificate) $plain
        if ($checked.Code -ne 0) { return $null }
        $text=[Text.Encoding]::UTF8.GetString($checked.Bytes)
        $report=$text | ConvertFrom-Json
        if (!$report.passed -or $report.certificateSha256 -ne $Certificate -or !$report.freshChallengeVerified -or !$report.changedChallengeRejected -or $report.dpapiUsed -or $report.filesystemKeyInputUsed) { throw 'Unexpected recovery proof result.' }
        return $report
    } finally { if ($plain) { [Array]::Clear($plain,0,$plain.Length) } }
}

$BackupPath=Private-Path $BackupPath; $IdentityPath=Private-Path $IdentityPath
$backupDirectory=Private-Directory (Split-Path $BackupPath) ($Mode -eq 'Create')
$identityDirectory=Private-Directory (Split-Path $IdentityPath) ($Mode -eq 'Create')
if ($backupDirectory -eq $identityDirectory) { throw 'The encrypted backup and recovery identity require separate restricted directories.' }
if ($Mode -eq 'Verify') { $BackupPath=Private-File $BackupPath; $IdentityPath=Private-File $IdentityPath }
& (Join-Path $PSScriptRoot 'prepare-age.ps1') -VerifyOnly | Out-Null
$age=Join-Path $workspace 'local-tools/age-v1.3.2/age.exe'
$keygen=Join-Path $workspace 'local-tools/age-v1.3.2/age-keygen.exe'
$java=Join-Path $JavaHome 'bin/java.exe'
$probe=Join-Path $PSScriptRoot 'SigningRecoveryProbe.java'
if (!(Test-Path -LiteralPath $java) -or !(Test-Path -LiteralPath $probe)) { throw 'Recovery requires the JDK and the portable probe.' }
$password=$null; $keystore=$null; $bundle=$null; $buffer=$null; $originalHashes=@{}; $originalUnchanged=$null
try {
    if ($Mode -eq 'Create') {
        if ((Test-Path -LiteralPath $BackupPath) -or (Test-Path -LiteralPath ($BackupPath+'.partial')) -or (Test-Path -LiteralPath $IdentityPath)) { throw 'Existing recovery material was preserved. Use Verify for a complete package; never overwrite a partial recovery set.' }
        $SigningDirectory=Private-Directory $SigningDirectory $false
        foreach ($name in @('retros-release.p12','password.dpapi','certificate.der','signing-metadata.json')) { $originalHashes[$name]=(Get-FileHash -LiteralPath (Join-Path $SigningDirectory $name) -Algorithm SHA256).Hash }
        $metadata=[IO.File]::ReadAllBytes((Join-Path $SigningDirectory 'signing-metadata.json'))
        $meta=[Text.Encoding]::UTF8.GetString($metadata) | ConvertFrom-Json
        if ($meta.schemaVersion -ne 1 -or $meta.alias -ne $alias -or $meta.certificateSha256 -ne $expectedCertificate -or $meta.protection -ne 'Windows DPAPI CurrentUser') { throw 'Original signing metadata does not match this recovery identity.' }
        $certificate=[IO.File]::ReadAllBytes((Join-Path $SigningDirectory 'certificate.der'))
        if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($certificate)).ToLowerInvariant() -ne $expectedCertificate) { throw 'Original public certificate mismatch.' }
        $generated=Tool $keygen @('-o',$IdentityPath) $null
        if ($generated.Code -ne 0 -or !(Test-Path -LiteralPath $IdentityPath)) { throw 'Recovery identity generation failed; partial material was preserved.' }
        $IdentityPath=Private-File $IdentityPath
        $recipientOutput=Tool $keygen @('-y',$IdentityPath) $null
        $recipient=[Text.Encoding]::UTF8.GetString($recipientOutput.Bytes).Trim()
        if ($recipientOutput.Code -ne 0 -or $recipient -notmatch '^age1[a-z0-9]{20,120}$') { throw 'Recovery public recipient could not be verified.' }
        Add-Type -AssemblyName System.Security.Cryptography.ProtectedData
        $entropy=[Text.Encoding]::UTF8.GetBytes('RetrOS local release signing v1')
        $password=[Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes((Join-Path $SigningDirectory 'password.dpapi')),$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
        $keystore=[IO.File]::ReadAllBytes((Join-Path $SigningDirectory 'retros-release.p12'))
        $buffer=[IO.MemoryStream]::new(); $magic=[Text.Encoding]::ASCII.GetBytes('RTSKB001'); $buffer.Write($magic,0,$magic.Length)
        Write-Part $buffer $keystore 1MB; Write-Part $buffer $password 1024; Write-Part $buffer $certificate 16384; Write-Part $buffer $metadata 16384
        $bundle=$buffer.ToArray()
        $encrypted=Tool $age @('--encrypt','--recipient',$recipient,'--output',($BackupPath+'.partial')) $bundle
        if ($encrypted.Code -ne 0) { throw 'Recovery encryption failed; original key and partial recovery material were preserved.' }
        Move-Item -LiteralPath ($BackupPath+'.partial') -Destination $BackupPath
        $BackupPath=Private-File $BackupPath
        foreach ($name in $originalHashes.Keys) { if ($originalHashes[$name] -ne (Get-FileHash -LiteralPath (Join-Path $SigningDirectory $name) -Algorithm SHA256).Hash) { throw 'Original signing files changed unexpectedly during backup.' } }
        $originalUnchanged=$true
    }
} finally {
    foreach ($secret in @($password,$keystore,$bundle)) { if ($secret) { [Array]::Clear($secret,0,$secret.Length) } }
    if ($buffer) { if ($buffer.Capacity) { [Array]::Clear($buffer.GetBuffer(),0,$buffer.Capacity) }; $buffer.Dispose() }
    $password=$null; $keystore=$null; $bundle=$null
}

$ciphertext=[IO.File]::ReadAllBytes($BackupPath)
$proof=Recover $ciphertext $IdentityPath
if (!$proof) { throw 'Portable recovery failed. Original signing material remains unchanged.' }
$tampered=[byte[]]$ciphertext.Clone(); $tampered[$tampered.Length-1]=$tampered[$tampered.Length-1] -bxor 1
if (Recover $tampered $IdentityPath) { throw 'Tampered backup was unexpectedly accepted.' }
$truncated=[byte[]]::new($ciphertext.Length-8); [Array]::Copy($ciphertext,$truncated,$truncated.Length)
if (Recover $truncated $IdentityPath) { throw 'Truncated backup was unexpectedly accepted.' }
if (Recover $ciphertext $IdentityPath ('0'*64)) { throw 'Incorrect certificate identity was unexpectedly accepted.' }
$wrongIdentity=Join-Path $identityDirectory ('negative-test-'+[Guid]::NewGuid().ToString('N')+'.key')
try {
    $generated=Tool $keygen @('-o',$wrongIdentity) $null
    if ($generated.Code -ne 0) { throw 'Negative recovery identity could not be created.' }
    if (Recover $ciphertext $wrongIdentity) { throw 'Wrong recovery identity was unexpectedly accepted.' }
} finally {
    # Exact verified child file only; never recursively remove any signing directory.
    $wrongIdentity=Private-Path $wrongIdentity
    if (Test-Path -LiteralPath $wrongIdentity) { Remove-Item -LiteralPath $wrongIdentity }
}
$report=[ordered]@{
    schemaVersion=1; passed=$true; recordedAtUtc=[DateTime]::UtcNow.ToString('o'); tool='age 1.3.2'; format='RTSKB001 inside authenticated age encryption'
    certificateSha256=$expectedCertificate; encryptedBackupSha256=(Get-FileHash -LiteralPath $BackupPath -Algorithm SHA256).Hash.ToLowerInvariant()
    originalSigningMaterialModified=$false; plaintextKeystoreOrPasswordExported=$false; separateRestrictedDirectories=$true
    privateFileOwnersAndAllowRulesVerified=$true
    mode=$Mode; originalFilesHashVerifiedUnchanged=$originalUnchanged
    freshChallengeVerified=$true; changedChallengeRejected=$true; wrongIdentityRejected=$true; wrongCertificateRejected=$true; tamperingRejected=$true; truncationRejected=$true
    recoveryReadsOriginalSigningDirectory=$false; recoveryUsesDpapi=$false; secretOutput=$false; uploaded=$false
    scope='Local independent cryptographic recovery proof; not recovery on a second physical machine.'
    offPcCustodyVerified=$false; handoff='Copy encrypted backup off this PC and preserve the separate recovery identity in a different secure location. The identity can decrypt the backup; do not publish either.'
}
$reportPath=Join-Path (Join-Path $workspace 'artifacts') $ReportName
[IO.File]::WriteAllText($reportPath,($report | ConvertTo-Json -Depth 5)+"`n",[Text.UTF8Encoding]::new($false))
Write-Output 'Portable encrypted signing backup and independent in-memory recovery verified. Off-PC custody remains unverified.'
Write-Output ('Public certificate SHA-256: '+$expectedCertificate)
Write-Output ('Nonsecret report: '+$reportPath)
