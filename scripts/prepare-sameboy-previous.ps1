[CmdletBinding()]
param(
    [string]$CacheDirectory = (Join-Path $PSScriptRoot '../artifacts/research/native-core'),
    [switch]$VerifyOnly
)

$ErrorActionPreference = 'Stop'
$coreDirectory = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../native/cores/sameboy_previous'))
$provenance = Get-Content -LiteralPath (Join-Path $coreDirectory 'provenance.json') -Raw | ConvertFrom-Json

function Assert-Hash([string]$Path, [string]$Expected) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { throw "Missing audited file: $Path" }
    $actual = (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $Expected.ToLowerInvariant()) { throw "SHA-256 mismatch: $Path (expected $Expected, got $actual)" }
}

function Get-VerifiedArchive($Artifact, [string]$Name) {
    $archivePath = Join-Path $CacheDirectory $Name
    if (!(Test-Path -LiteralPath $archivePath)) {
        Invoke-WebRequest -Uri $Artifact.url -OutFile $archivePath
    }
    Assert-Hash $archivePath $Artifact.sha256
    return $archivePath
}

if (!$VerifyOnly) {
    New-Item -ItemType Directory -Path $CacheDirectory -Force | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $sourceArchive = Get-VerifiedArchive $provenance.sourceArchive 'sameboy-1.0.4-source.zip'
    $sourceZip = [IO.Compression.ZipFile]::OpenRead($sourceArchive)
    try {
        $prefix = "SameBoy-$($provenance.commit)/"
        foreach ($entry in $sourceZip.Entries) {
            if (!$entry.FullName.StartsWith($prefix, [StringComparison]::Ordinal)) { continue }
            $relative = $entry.FullName.Substring($prefix.Length)
            if (!$entry.Name -or $relative -notmatch '^(Core/|libretro/|BootROMs/|LICENSE$|README\.md$|version\.mk$|Makefile$)') { continue }
            $upstreamRoot = Join-Path $coreDirectory 'upstream'
            $destination = [IO.Path]::GetFullPath((Join-Path $upstreamRoot $relative))
            if (!$destination.StartsWith($upstreamRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
                throw "Archive entry leaves audited source directory: $relative"
            }
            New-Item -ItemType Directory -Path ([IO.Path]::GetDirectoryName($destination)) -Force | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $true)
        }
    } finally { $sourceZip.Dispose() }

    $bootArchive = Get-VerifiedArchive $provenance.bootstrapArchive 'sameboy_winsdl_v1.0.4.zip'
    $bootZip = [IO.Compression.ZipFile]::OpenRead($bootArchive)
    try {
        $bootDirectory = Join-Path $coreDirectory 'bootroms'
        New-Item -ItemType Directory -Path $bootDirectory -Force | Out-Null
        foreach ($bootstrap in $provenance.bootstraps) {
            $entry = $bootZip.GetEntry($bootstrap.file)
            if (!$entry -or $entry.Length -ne $bootstrap.bytes) { throw "Unexpected bootstrap asset: $($bootstrap.file)" }
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, (Join-Path $bootDirectory $bootstrap.file), $true)
        }
    } finally { $bootZip.Dispose() }
}

foreach ($bootstrap in $provenance.bootstraps) {
    Assert-Hash (Join-Path $coreDirectory "bootroms/$($bootstrap.file)") $bootstrap.sha256
}

$hashInventory = Join-Path $coreDirectory 'source-files.sha256'
if (Test-Path -LiteralPath $hashInventory) {
    foreach ($line in Get-Content -LiteralPath $hashInventory) {
        if ($line -notmatch '^([a-f0-9]{64})  (upstream/.+)$') { throw "Invalid source inventory line: $line" }
        Assert-Hash (Join-Path $coreDirectory $Matches[2]) $Matches[1]
    }
} elseif ($VerifyOnly) { throw 'Missing source-files.sha256 inventory' }
else {
    $inventory = Get-ChildItem -LiteralPath (Join-Path $coreDirectory 'upstream') -Recurse -File |
        ForEach-Object {
            $relative = $_.FullName.Substring($coreDirectory.Length + 1).Replace('\', '/')
            '{0}  {1}' -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant(), $relative
        } | Sort-Object
    [IO.File]::WriteAllLines($hashInventory, $inventory, [Text.UTF8Encoding]::new($false))
}
Write-Host "Verified SameBoy $($provenance.version) at $($provenance.commit). Offline source and bootstrap inputs are ready."
