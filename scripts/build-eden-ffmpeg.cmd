@echo off
setlocal
if not defined RETROS_VCVARS64 set "RETROS_VCVARS64=C:\Program Files\Microsoft Visual Studio\18\Community\VC\Auxiliary\Build\vcvars64.bat"
if not defined RETROS_BASH set "RETROS_BASH=C:\Program Files\Git\bin\bash.exe"
if not exist "%RETROS_VCVARS64%" (echo Set RETROS_VCVARS64 to the installed MSVC x64 environment script. & exit /b 1)
call "%RETROS_VCVARS64%" >nul
if errorlevel 1 exit /b 1
rem A quoted drive root ending in a backslash consumes the next quote in Bash's Windows argv.
set "RETROS_FFMPEG_ROOT=%~1"
"%RETROS_BASH%" "%~dp0build-eden-ffmpeg.sh" "%RETROS_FFMPEG_ROOT:\=/%" "%~2" "%~3"
exit /b %errorlevel%
