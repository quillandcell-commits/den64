@echo off
rem Den64: installs the debug build on the running emulator and copies Den64's own homebrew demo ROMs to Internal storage\Den64Demo.
rem Result: tools\emu_install.txt
cd /d "%~dp0.."
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "EMU="
"%ADB%" devices > "%TEMP%\den64_devices.txt" 2>&1
for /f "tokens=1,2" %%a in ('findstr /B /C:"emulator-" "%TEMP%\den64_devices.txt"') do if "%%b"=="device" set "EMU=%%a"
if not defined EMU for /f "skip=1 tokens=1,2" %%a in ('type "%TEMP%\den64_devices.txt"') do if "%%b"=="device" if not defined EMU set "EMU=%%a"
set "OUT=tools\emu_install.txt"
if exist tools\emu_target.txt set /p EMU=<tools\emu_target.txt
echo START %date% %time% > "%OUT%"
"%ADB%" -s %EMU% install -r app\build\outputs\apk\debug\app-debug.apk >> "%OUT%" 2>&1
"%ADB%" -s %EMU% shell mkdir -p /sdcard/Den64Demo >> "%OUT%" 2>&1
for %%f in (tools\demorom\*.z64 tools\demorom3d\*.z64) do "%ADB%" -s %EMU% push "%%f" /sdcard/Den64Demo/ >> "%OUT%" 2>&1
"%ADB%" -s %EMU% shell ls /sdcard/Den64Demo >> "%OUT%" 2>&1
echo DONE >> "%OUT%"
