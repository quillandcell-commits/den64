@echo off
rem Den64 testing helper: runs each line of tools\emu_cmds.txt on the emulator (adb shell), then saves tools\emu_shot.png. Log: tools\emu_run.txt
cd /d "%~dp0.."
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "EMU="
"%ADB%" devices > "%TEMP%\den64_devices.txt" 2>&1
for /f "tokens=1,2" %%a in ('findstr /B /C:"emulator-" "%TEMP%\den64_devices.txt"') do if "%%b"=="device" set "EMU=%%a"
echo START %time% EMU=%EMU% > tools\emu_run.txt
for /f "usebackq delims=" %%c in ("tools\emu_cmds.txt") do "%ADB%" -s %EMU% shell "%%c" >> tools\emu_run.txt 2>&1
"%ADB%" -s %EMU% exec-out screencap -p > tools\emu_shot.png
echo DONE >> tools\emu_run.txt
