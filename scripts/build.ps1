param([switch]$SkipTests)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath (Split-Path $PSScriptRoot -Parent)
if (-not $env:JAVA_HOME) { $retrosJbr='C:\Program Files\Android\Android Studio\jbr'; if(Test-Path -LiteralPath $retrosJbr){$env:JAVA_HOME=$retrosJbr} }
if($SkipTests){ & .\gradlew.bat assembleDebug --console=plain } else { & .\gradlew.bat assembleDebug testDebugUnitTest lintDebug --console=plain }
if($LASTEXITCODE -ne 0){throw "Gradle verification failed ($LASTEXITCODE)."}
Write-Output 'APK: app/build/outputs/apk/debug/app-debug.apk'
