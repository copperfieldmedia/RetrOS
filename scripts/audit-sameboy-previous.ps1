[CmdletBinding()]
param(
    [string[]]$BuildDirectories = @('artifacts/native-sameboy-previous-build/arm64-v8a', 'artifacts/native-sameboy-previous-build/x86_64'),
    [string]$Ninja = "$env:LOCALAPPDATA/Android/Sdk/cmake/3.22.1/bin/ninja.exe"
)
$ErrorActionPreference = 'Stop'
$core = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../native/cores/sameboy_previous')).Replace('\','/')
$observed = @{}
foreach($build in $BuildDirectories) {
    $dependencies = & $Ninja -C $build -t deps
    if($LASTEXITCODE -ne 0) { throw "Cannot inspect compiler dependencies in $build" }
    foreach($line in $dependencies) {
        $path=$line.Trim().Replace('\','/')
        if($path.StartsWith($core+'/upstream/')) { $observed[$path.Substring($core.Length+1)]=$true }
    }
}
$files=foreach($relative in ($observed.Keys | Sort-Object)) {
    if($relative -notmatch '^upstream/(Core|libretro)/') { throw "Unexpected source subtree: $relative" }
    $evidence='Upstream LICENSE expressly applies Expat/MIT to all files outside excluded iOS/HexFiend directories'
    if($relative -match '/(libretro|retro_inline)\.h$') { $evidence='Separate RetroArch-team MIT header, retained in full notices' }
    [ordered]@{path=$relative;sha256=(Get-FileHash -LiteralPath (Join-Path $core $relative)).Hash.ToLowerInvariant();spdx='MIT';evidence=$evidence}
}
$generated=foreach($file in Get-ChildItem (Join-Path $BuildDirectories[0] 'generated') -Filter '*.c' -File | Sort-Object Name) {
    $hash=(Get-FileHash -LiteralPath $file.FullName).Hash.ToLowerInvariant()
    foreach($build in $BuildDirectories) { if((Get-FileHash -LiteralPath (Join-Path $build "generated/$($file.Name)")).Hash.ToLowerInvariant() -ne $hash) {throw "Generated bootstrap differs between ABIs: $($file.Name)"} }
    [ordered]@{path="generated/$($file.Name)";sha256=$hash;spdx='MIT';evidence='Deterministic C array of independently verified official SameBoy 1.0.4 bootstrap; assembly/artwork source retained'}
}
$report=[ordered]@{schemaVersion=1;core='sameboy_previous';version='1.0.4';commit='98da08c3117a7bf39c7329fc662c0d18cb54707d';auditedDate='2026-11-20';method='Union of both Android ABI Ninja compiler dependency traces; source/header hashes and generated bootstrap equality checked. Toolchain/system headers excluded as system dependencies.';files=@($files);generatedFiles=@($generated);additionalSourceNotice='BootROMs/hardware.inc is CC0-1.0; retained source and full waiver notice are included'}
[IO.File]::WriteAllText((Join-Path $core 'dependency-audit.json'),($report | ConvertTo-Json -Depth 8)+"`n",[Text.UTF8Encoding]::new($false))
Write-Host "Recorded $($files.Count) upstream and $($generated.Count) generated SameBoy 1.0.4 inputs."
