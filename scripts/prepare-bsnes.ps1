[CmdletBinding()]
param(
    [string]$CacheDirectory = (Join-Path $PSScriptRoot '../artifacts/research/nes-snes'),
    [switch]$VerifyOnly
)
$ErrorActionPreference = 'Stop'
$coreDirectory = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../native/cores/bsnes'))
$provenance = Get-Content -LiteralPath (Join-Path $coreDirectory 'provenance.json') -Raw | ConvertFrom-Json
$inventory = Get-Content -LiteralPath (Join-Path $coreDirectory 'source-files.sha256')

function Assert-Hash([string]$Path, [string]$Expected) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { throw "Missing audited input: $Path" }
    if ((Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant() -ne $Expected.ToLowerInvariant()) { throw "SHA-256 mismatch: $Path" }
}

if (!$VerifyOnly) {
    . (Join-Path $coreDirectory 'transform-source.ps1')
    New-Item -ItemType Directory -Path $CacheDirectory -Force | Out-Null
    $archive = Join-Path $CacheDirectory "bsnes-$($provenance.commit).zip"
    if (!(Test-Path -LiteralPath $archive)) { Invoke-WebRequest -Uri $provenance.sourceArchive.url -OutFile $archive }
    Assert-Hash $archive $provenance.sourceArchive.sha256
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($archive)
    try {
        foreach ($line in $inventory) {
            if ($line -notmatch '^([a-f0-9]{64})  (upstream/[A-Za-z0-9_./-]+)$') { throw "Invalid inventory entry: $line" }
            $relative = $Matches[2]
            $upstreamRelative = $relative.Substring(9)
            if ($provenance.excluded -contains $upstreamRelative) { throw "Forbidden firmware entry: $upstreamRelative" }
            $destination = [IO.Path]::GetFullPath((Join-Path $coreDirectory $relative))
            if (!$destination.StartsWith($coreDirectory + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw 'Invalid archive destination' }
            $entry = $zip.GetEntry("bsnes-$($provenance.commit)/$upstreamRelative")
            if (!$entry) { throw "Missing pinned archive entry: $relative" }
            New-Item -ItemType Directory -Path ([IO.Path]::GetDirectoryName($destination)) -Force | Out-Null
            $modification = $provenance.modifications | Where-Object path -eq $upstreamRelative
            if ($modification) {
                # Firmware-containing originals remain in the verified cache archive only.
                $inputStream = $entry.Open()
                $reader = [IO.StreamReader]::new($inputStream)
                try { $originalText = $reader.ReadToEnd() } finally { $reader.Dispose() }
                $output = Convert-BsnesSource $upstreamRelative $originalText
                [IO.File]::WriteAllText($destination, $output, [Text.UTF8Encoding]::new($false))
            } else {
                [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $true)
            }
        }
    } finally { $zip.Dispose() }
}
foreach ($line in $inventory) {
    if ($line -notmatch '^([a-f0-9]{64})  (upstream/[A-Za-z0-9_./-]+)$') { throw "Invalid inventory entry: $line" }
    Assert-Hash (Join-Path $coreDirectory $Matches[2]) $Matches[1]
}
foreach ($excluded in $provenance.excluded) {
    if (Test-Path -LiteralPath (Join-Path $coreDirectory "upstream/$excluded")) { throw "Excluded firmware must not be vendored: $excluded" }
}
foreach ($line in Get-Content -LiteralPath (Join-Path $coreDirectory 'notices.sha256')) {
    if ($line -notmatch '^([a-f0-9]{64})  (licenses/[A-Za-z0-9_./-]+)$') { throw "Invalid notice entry: $line" }
    Assert-Hash (Join-Path $coreDirectory $Matches[2]) $Matches[1]
}
Write-Host "Verified bsnes $($provenance.commit): firmware-free offline sources and notices ready."
