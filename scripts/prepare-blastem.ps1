[CmdletBinding()]
param(
    [string]$CacheDirectory = (Join-Path $PSScriptRoot '../artifacts/research/native-core'),
    [switch]$VerifyOnly
)
$ErrorActionPreference = 'Stop'
$coreDirectory = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../native/cores/blastem'))
$provenance = Get-Content -LiteralPath (Join-Path $coreDirectory 'provenance.json') -Raw | ConvertFrom-Json
function Assert-Hash([string]$Path, [string]$Expected) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { throw "Missing audited file: $Path" }
    $actual = (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $Expected) { throw "SHA-256 mismatch: $Path" }
}
if (!$VerifyOnly) {
    New-Item -ItemType Directory -Path $CacheDirectory -Force | Out-Null
    $archivePath = Join-Path $CacheDirectory 'blastem-ec73825-source.zip'
    if (!(Test-Path -LiteralPath $archivePath)) { Invoke-WebRequest -Uri $provenance.sourceArchive.url -OutFile $archivePath }
    Assert-Hash $archivePath $provenance.sourceArchive.sha256
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($archivePath)
    try {
        $prefix = "blastem-$($provenance.commit)/"
        foreach ($entry in $archive.Entries) {
            if (!$entry.Name -or !$entry.FullName.StartsWith($prefix, [StringComparison]::Ordinal)) { continue }
            $relative = $entry.FullName.Substring($prefix.Length)
            if ($relative -notmatch '^(libchdr/|lzma/|zlib/|[^/]+\.(c|h|cpu|py|inc)$|Makefile(\.libretro)?$|COPYING$|README$|rom\.db$|systems\.cfg$|default\.cfg$|link\.T$)') { continue }
            if ($relative -match '^(osd_font\.c|laseractive\.[ch]|pd0178\.[ch])$') { continue }
            $upstreamRoot = Join-Path $coreDirectory 'upstream'
            $destination = [IO.Path]::GetFullPath((Join-Path $upstreamRoot $relative))
            if (!$destination.StartsWith($upstreamRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw "Unsafe source path: $relative" }
            New-Item -ItemType Directory -Path ([IO.Path]::GetDirectoryName($destination)) -Force | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $true)
        }
    } finally { $archive.Dispose() }
}
$inventoryPath = Join-Path $coreDirectory 'source-files.sha256'
if (Test-Path -LiteralPath $inventoryPath) {
    foreach ($line in Get-Content -LiteralPath $inventoryPath) {
        if ($line -notmatch '^([a-f0-9]{64})  (upstream/.+)$') { throw "Invalid source inventory: $line" }
        Assert-Hash (Join-Path $coreDirectory $Matches[2]) $Matches[1]
    }
} elseif ($VerifyOnly) { throw 'Missing BlastEm source inventory' }
else {
    $inventory = Get-ChildItem -LiteralPath (Join-Path $coreDirectory 'upstream') -Recurse -File | ForEach-Object {
        '{0}  {1}' -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant(), $_.FullName.Substring($coreDirectory.Length + 1).Replace('\', '/')
    } | Sort-Object
    [IO.File]::WriteAllLines($inventoryPath, $inventory, [Text.UTF8Encoding]::new($false))
}
Write-Host "Verified BlastEm $($provenance.version) at $($provenance.commit)."
