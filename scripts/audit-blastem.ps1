[CmdletBinding()]
param(
    [string[]]$BuildDirectories = @('artifacts/native-blastem-build/arm64-v8a', 'artifacts/native-blastem-build/x86_64'),
    [string]$Ninja = "$env:LOCALAPPDATA/Android/Sdk/cmake/3.22.1/bin/ninja.exe"
)
$ErrorActionPreference = 'Stop'
$core = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../native/cores/blastem')).Replace('\', '/')
$observed = @{}
foreach ($build in $BuildDirectories) {
    $deps = & $Ninja -C $build -t deps
    if ($LASTEXITCODE -ne 0) { throw "Cannot inspect Ninja dependencies in $build" }
    foreach ($line in $deps) {
        $path = $line.Trim().Replace('\', '/')
        if ($path.StartsWith($core + '/upstream/')) { $observed[$path.Substring($core.Length + 1)] = $true }
    }
}
$entries = foreach ($relative in ($observed.Keys | Sort-Object)) {
    $path = Join-Path $core $relative
    $content = Get-Content -LiteralPath $path -Raw
    $license = 'GPL-3.0-or-later'
    $basis = 'BlastEm project COPYING and GPL version 3-or-greater statement in core source headers; no separate licence in this project file'
    if ($content -match 'General Public License version 3 or greater') { $basis = 'Explicit GPL version 3-or-greater file header' }
    switch -Regex ($relative) {
        '^upstream/libretro\.h$' {
            $license='MIT'; $basis='Explicit RetroArch-team MIT header'; break
        }
        '^upstream/zlib/' {
            $license='Zlib'; $basis='zlib/LICENSE and original per-file notices, Jean-loup Gailly and Mark Adler'; break
        }
        '^upstream/lzma/' {
            $license='LicenseRef-Public-Domain'; $basis='LZMA SDK public-domain dedication in lzma/LICENSE.txt and Igor Pavlov file headers'; break
        }
        '^upstream/libchdr/include/dr_libs/dr_flac\.h$' {
            $license='MIT-0'; $basis='Explicit alternative 2 MIT No Attribution licence, Copyright 2023 David Reid'; break
        }
        '^upstream/libchdr/zstd(_stub\.c|\.h)$' {
            $basis='BlastEm-authored unsupported-codec shim, project GPL; this is not the Zstandard implementation'; break
        }
        '^upstream/libchdr/' {
            $license='BSD-3-Clause'; $basis='libchdr/LICENSE.txt (Romain Tisserand) and explicit Aaron Giles BSD-3-Clause source/header notices'; break
        }
        default {
            if ($relative -match '^upstream/[^/]+$') { break }
            throw "Unreviewed dependency subtree: $relative"
        }
    }
    [ordered]@{path=$relative; sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant(); spdx=$license; evidence=$basis}
}
$generated = foreach ($name in @('m68k.c','m68k.h','z80.c','z80.h','sh2.c','sh2.h','upd78k2.h','rom.db.c','systems.cfg.c','system.c')) {
    $hashes = foreach ($build in $BuildDirectories) {
        (Get-FileHash -LiteralPath (Join-Path $build "generated/$name") -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    if (($hashes | Sort-Object -Unique).Count -ne 1) { throw "Generated input differs between ABIs: $name" }
    [ordered]@{path="generated/$name"; sha256=$hashes[0]; spdx='GPL-3.0-or-later'; evidence='Reconstructed from pinned upstream DSL/data or documented system.c exclusion by generate.py; identical bytes across both ABI builds'}
}
$report = [ordered]@{
    schemaVersion=1; core='blastem'; commit='ec73825ece2a134beb7825a5fd6fd21a398ff12e'; auditedDate='2026-11-20'
    method='Union of Ninja compiler dependency traces for Android arm64-v8a and x86_64 Release builds; every vendored source/header classified and hashed. Generated inputs compared across ABIs. Android toolchain/system headers excluded as system dependencies.'
    files=@($entries); generatedFiles=@($generated)
    excluded=@('LaserActive and osd_font.c (no sufficient font redistribution grant)', 'SDL/OpenGL/Nuklear/GLEW frontend code and artwork')
}
[IO.File]::WriteAllText((Join-Path $core 'dependency-audit.json'), ($report | ConvertTo-Json -Depth 8) + "`n", [Text.UTF8Encoding]::new($false))
Write-Host "Recorded $($entries.Count) upstream and $($generated.Count) generated BlastEm compiler inputs."
