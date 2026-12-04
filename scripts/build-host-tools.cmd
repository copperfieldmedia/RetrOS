@echo off
setlocal
if not defined RETROS_VCVARS64 set "RETROS_VCVARS64=C:\Program Files\Microsoft Visual Studio\18\Community\VC\Auxiliary\Build\vcvars64.bat"
if not defined RETROS_EDEN_CMAKE set "RETROS_EDEN_CMAKE=%~dp0..\local-tools\cmake-python\cmake\data\bin\cmake.exe"
if not defined RETROS_NINJA set "RETROS_NINJA=%~dp0..\local-tools\ninja-1.13.2\ninja.exe"
if not exist "%RETROS_VCVARS64%" (echo Set RETROS_VCVARS64 to the installed MSVC x64 environment script. & exit /b 1)
call "%RETROS_VCVARS64%" >nul
if errorlevel 1 exit /b 1
"%RETROS_EDEN_CMAKE%" -S "%~dp0host-tools" -B "%~dp0..\artifacts\core-builds\retros-host-tools" -G Ninja -DCMAKE_BUILD_TYPE=Release "-DCMAKE_MAKE_PROGRAM=%RETROS_NINJA%"
if errorlevel 1 exit /b 1
"%RETROS_EDEN_CMAKE%" --build "%~dp0..\artifacts\core-builds\retros-host-tools" --target genie glslang-standalone --parallel 2
exit /b %errorlevel%
