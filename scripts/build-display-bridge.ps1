param([string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk", [string]$Jdk = 'C:\Program Files\Android\Android Studio\jbr')
$ErrorActionPreference='Stop'
$projectRoot=Split-Path $PSScriptRoot -Parent
$bridgeOut=Join-Path $projectRoot 'artifacts\display-bridge'
$classes=Join-Path $bridgeOut 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$androidJar=Join-Path $Sdk 'platforms\android-36\android.jar'
& (Join-Path $Jdk 'bin\javac.exe') -source 8 -target 8 -classpath $androidJar -d $classes (Join-Path $projectRoot 'display-bridge\src\org\retros\displaybridge\DisplayBridge.java')
if($LASTEXITCODE -ne 0){throw 'Bridge compilation failed'}
& (Join-Path $Jdk 'bin\jar.exe') cf (Join-Path $bridgeOut 'classes.jar') -C $classes .
$env:JAVA_HOME=$Jdk
& (Join-Path $Sdk 'build-tools\36.0.0\d8.bat') --min-api 29 --lib $androidJar --output (Join-Path $bridgeOut 'retros-display-bridge.jar') (Join-Path $bridgeOut 'classes.jar')
if($LASTEXITCODE -ne 0){throw 'Bridge dex conversion failed'}
Write-Output (Join-Path $bridgeOut 'retros-display-bridge.jar')
