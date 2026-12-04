param([Parameter(Mandatory=$true)][string]$Device, [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk")
$ErrorActionPreference='Stop'
$adb=Join-Path $Sdk 'platform-tools\adb.exe'
# Restore only the independently identified internal panel before stopping our own helper.
& $adb -s $Device shell 'CLASSPATH=/data/local/tmp/retros-display-bridge.jar app_process / org.retros.displaybridge.DisplayBridge --restore'
if($LASTEXITCODE -ne 0){throw 'Panel restore was not acknowledged; helper left running'}
$processes=& $adb -s $Device shell ps -A -o PID,UID,ARGS
foreach($line in $processes) {
    if($line -match '^\s*(\d+)\s+2000\s+app_process / org\.retros\.displaybridge\.DisplayBridge \d+\s*$') {
        & $adb -s $Device shell kill $Matches[1]
        if($LASTEXITCODE -ne 0){throw 'Could not stop display helper'}
    }
}
Write-Output 'Internal panel restore requested; display helper stopped. Wireless debugging is unchanged.'
