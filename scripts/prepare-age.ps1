# SPDX-License-Identifier: Apache-2.0
[CmdletBinding()]
param([switch]$VerifyOnly)
$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$version = '1.3.2'
$url = 'https://github.com/FiloSottile/age/releases/download/v1.3.2/age-v1.3.2-windows-amd64.zip'
$expected = 'f48d8f8f9ebe903ab5027ed067652f2cc1db94bc206976430133b905dcd8e8c7'
$archive = Join-Path $workspace 'local-tools/age-v1.3.2-windows-amd64.zip'
$destination = Join-Path $workspace 'local-tools/age-v1.3.2'
if (!(Test-Path -LiteralPath $archive)) {
    if ($VerifyOnly) { throw 'Pinned age archive is unavailable.' }
    New-Item -ItemType Directory -Path (Split-Path $archive) -Force | Out-Null
    Invoke-WebRequest -Uri $url -OutFile $archive
}
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) {
    throw 'Pinned age archive checksum mismatch; no executable was used.'
}
$zip = [IO.Compression.ZipFile]::OpenRead($archive)
$records = @()
try {
    if ($zip.Entries.Count -gt 32 -or ($zip.Entries | Measure-Object Length -Sum).Sum -gt 100MB) { throw 'Unexpected age archive bounds.' }
    if (!$VerifyOnly) { New-Item -ItemType Directory -Path $destination -Force | Out-Null }
    foreach ($name in @('age.exe','age-keygen.exe','LICENSE')) {
        $entries = @($zip.Entries | Where-Object FullName -eq "age/$name")
        if ($entries.Count -ne 1 -or $entries[0].Length -le 0 -or $entries[0].Length -gt 16MB) { throw 'Pinned age archive entry missing or invalid.' }
        $inputStream = $entries[0].Open()
        $memory = [IO.MemoryStream]::new()
        try { $inputStream.CopyTo($memory); $bytes = $memory.ToArray() } finally { $inputStream.Dispose(); $memory.Dispose() }
        $hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).ToLowerInvariant()
        $target = Join-Path $destination $name
        if (!(Test-Path -LiteralPath $target)) {
            if ($VerifyOnly) { throw 'Pinned age executable or licence is unavailable.' }
            [IO.File]::WriteAllBytes($target, $bytes)
        }
        if ((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant() -ne $hash) { throw 'Installed age tool differs from pinned archive.' }
        $records += [ordered]@{name=$name; sha256=$hash; bytes=$bytes.Length}
    }
} finally { $zip.Dispose() }
if (!$VerifyOnly) {
    $report = [ordered]@{version=$version; source=$url; archiveSha256=$expected; digestSource='https://api.github.com/repos/FiloSottile/age/releases/tags/v1.3.2'; verification='Pinned official GitHub release-asset SHA-256 over TLS; Sigsum proof not independently verified'; files=$records}
    [IO.File]::WriteAllText((Join-Path $destination 'provenance.json'), ($report | ConvertTo-Json -Depth 5) + "`n", [Text.UTF8Encoding]::new($false))
}
Write-Output 'Pinned age 1.3.2 tools verified against the official release archive.'
