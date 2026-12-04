param([Parameter(Mandatory=$true)][string]$Device, [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk", [string]$Jdk = 'C:\Program Files\Android\Android Studio\jbr')
$ErrorActionPreference='Stop'
$adb=Join-Path $Sdk 'platform-tools\adb.exe'
$secondaryDisplaySupport=(& $adb -s $Device shell pm has-feature android.software.activities_on_secondary_displays).Trim()
if($LASTEXITCODE -ne 0 -or $secondaryDisplaySupport -ne 'true'){throw 'This device does not support secondary-display activities. Display simulation cannot qualify it; no APK was changed.'}
$projectRoot=Split-Path $PSScriptRoot -Parent
$before=@(& $adb -s $Device shell cmd package list packages -U org.retros.console | Where-Object {$_ -match '^package:org\.retros\.console uid:\d+$'})
if($LASTEXITCODE -ne 0 -or $before.Count -ne 1){throw 'Select an authorised device with RetrOS already installed.'}
$env:JAVA_HOME=$Jdk
Push-Location $projectRoot
try {
    # Build only. Never use connected*AndroidTest, uninstall, clear or Orchestrator.
    & .\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
    if($LASTEXITCODE -ne 0){throw 'Test build failed; device unchanged.'}
    & $adb -s $Device install -r (Join-Path $projectRoot 'app\build\outputs\apk\debug\app-debug.apk')
    if($LASTEXITCODE -ne 0){throw 'APK update failed. Do not uninstall to work around signing or version errors.'}
    & $adb -s $Device install -r -t (Join-Path $projectRoot 'app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk')
    if($LASTEXITCODE -ne 0){throw 'Test APK update failed. Target app retained.'}
    $result=& $adb -s $Device shell am instrument -w -e class org.retros.console.ExternalDisplaySimulationTest -e retros.display.simulation true org.retros.console.test/androidx.test.runner.AndroidJUnitRunner
    $status=$LASTEXITCODE
    $result | Write-Output
    $after=@(& $adb -s $Device shell cmd package list packages -U org.retros.console | Where-Object {$_ -match '^package:org\.retros\.console uid:\d+$'})
    if($LASTEXITCODE -ne 0 -or ($before -join "`n") -ne ($after -join "`n")){throw 'Installed RetrOS identity changed; stop and investigate.'}
    if($status -ne 0 -or !($result -match '^OK \(1 test\)$')){throw 'Display simulation did not pass.'}
    & $adb -s $Device shell am start -n org.retros.console/.MainActivity
    if($LASTEXITCODE -ne 0){throw 'Test passed, but reopen RetrOS manually.'}
    Write-Output 'Display simulation passed. Target APK and UID retained; no uninstall or data-clear cleanup was run. Check that Android reconnected the optional accessibility service.'
} finally {Pop-Location}
