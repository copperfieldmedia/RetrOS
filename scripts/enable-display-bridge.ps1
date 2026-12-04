param([Parameter(Mandatory=$true)][string]$Device, [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk")
$ErrorActionPreference='Stop'
$adb=Join-Path $Sdk 'platform-tools\adb.exe'
$projectRoot=Split-Path $PSScriptRoot -Parent
$bridgeJar=Join-Path $projectRoot 'artifacts\display-bridge\retros-display-bridge.jar'
if(!(Test-Path -LiteralPath $bridgeJar)){throw 'Run build-display-bridge.ps1 first'}
$packageLine=(& $adb -s $Device shell cmd package list packages -U org.retros.console | Where-Object {$_ -match '^package:org\.retros\.console uid:\d+$'}).Trim()
if($packageLine -notmatch 'uid:(\d+)$'){throw 'RetrOS is not installed on the selected authorised device'}
$applicationUid=$Matches[1]
$processes=& $adb -s $Device shell ps -A -o PID,UID,ARGS
if($processes -match '^\s*\d+\s+2000\s+app_process / org\.retros\.displaybridge\.DisplayBridge \d+\s*$') {
    Write-Output 'Display helper already running. To update it, run stop-display-bridge.ps1, then enable again.'
    return
}
& $adb -s $Device push $bridgeJar /data/local/tmp/retros-display-bridge.jar
if($LASTEXITCODE -ne 0){throw 'Bridge transfer failed'}
# No network listener, root grant, secure-settings change or screen-off command.
# The app's explicit session control requests a six-second renewable lease.
& $adb -s $Device shell "CLASSPATH=/data/local/tmp/retros-display-bridge.jar nohup app_process / org.retros.displaybridge.DisplayBridge $applicationUid >/data/local/tmp/retros-display-bridge.log 2>&1 </dev/null &"
if($LASTEXITCODE -ne 0){throw 'Bridge launch failed'}
for($attempt=0;$attempt -lt 20;$attempt++) {
    Start-Sleep -Milliseconds 300
    $log=& $adb -s $Device shell cat /data/local/tmp/retros-display-bridge.log
    if($log -match '^RetrOS display bridge ready;') {
        Write-Output 'Bridge ready. Select Turn phone screen off in RetrOS Display settings.'
        return
    }
    if($log -match 'Exception'){throw "Display helper unavailable: $log"}
}
throw 'Display helper did not confirm readiness; check /data/local/tmp/retros-display-bridge.log'
