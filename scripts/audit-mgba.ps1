[CmdletBinding()]
param(
    [string[]]$BuildDirectories = @('artifacts/native-mgba-build/arm64-v8a', 'artifacts/native-mgba-build/x86_64'),
    [string]$Ninja = "$env:LOCALAPPDATA/Android/Sdk/cmake/3.22.1/bin/ninja.exe"
)
$ErrorActionPreference = 'Stop'
$core = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../native/cores/mgba')).Replace('\', '/')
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
    $license = 'MPL-2.0'
    $basis = 'Explicit Mozilla Public License 2.0 file header'
    switch -Regex ($relative) {
        '^upstream/(src/third-party/blip_buf/|include/mgba/core/blip_buf\.h$)' {
            $license = 'LGPL-2.1-or-later'; $basis = 'blip_buf source notice and src/third-party/blip_buf/license.txt'; break
        }
        '^upstream/src/third-party/inih/' {
            $license = 'BSD-3-Clause'; $basis = 'inih source notice and src/third-party/inih/LICENSE.txt'; break
        }
        '^upstream/src/platform/libretro/(libretro|retro_inline)\.h$' {
            $license = 'MIT'; $basis = 'Explicit RetroArch-team MIT header'; break
        }
        '^upstream/src/util/hash\.c$' {
            $license = 'LicenseRef-Public-Domain'; $basis = 'Explicit Austin Appleby public-domain dedication at lines 1-2'; break
        }
        '^upstream/src/util/crc32\.c$' {
            $license = 'LicenseRef-Gary-S-Brown-CRC32'; $basis = 'Explicit unrestricted-use grant from Gary S. Brown at lines 1-3'; break
        }
        '^upstream/src/gba/hle-bios\.c$' {
            $basis = 'Generated from retained MPL-2.0 src/gba/hle-bios.s; upstream generated C retained unchanged'; break
        }
        '^upstream/src/(util/gbk-table\.c|platform/libretro/libretro_core_options(_intl)?\.h)$' {
            $basis = 'Project MPL-2.0 LICENSE/README; project data/options file lacks a separate per-file notice'; break
        }
        default {
            if ($content -notmatch 'mozilla.org/MPL|Mozilla Public License') { throw "Unreviewed dependency licence: $relative" }
        }
    }
    [ordered]@{path=$relative; sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant(); spdx=$license; evidence=$basis}
}
$report = [ordered]@{
    schemaVersion=1; core='mgba'; commit='26b7884bc25a5933960f3cdcd98bac1ae14d42e2'; auditedDate='2026-11-20'
    method='Union of Ninja compiler dependency traces for Android arm64-v8a and x86_64 Release builds; every vendored source/header classified and hashed. Android toolchain/system headers excluded as system dependencies.'
    generatedSources=@(@{path='version.c'; spdx='MPL-2.0'; source='upstream/src/core/version.c.in'})
    files=@($entries)
}
[IO.File]::WriteAllText((Join-Path $core 'dependency-audit.json'), ($report | ConvertTo-Json -Depth 8) + "`n", [Text.UTF8Encoding]::new($false))
Write-Host "Recorded $($entries.Count) audited mGBA compiler inputs."
