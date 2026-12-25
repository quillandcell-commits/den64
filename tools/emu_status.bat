@echo off
rem Den64: shows what the running emulator is doing (writes tools\emu_status.txt).
cd /d "%~dp0.."
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "EMU="
"%ADB%" devices > "%TEMP%\den64_devices.txt" 2>&1
for /f "tokens=1,2" %%a in ('findstr /B /C:"emulator-" "%TEMP%\den64_devices.txt"') do if "%%b"=="device" set "EMU=%%a"
"%ADB%" devices > tools\emu_status.txt 2>&1
echo EMU=%EMU% >> tools\emu_status.txt
"%ADB%" -s %EMU% shell dumpsys activity activities 2^>^&1 | findstr /C:"ResumedActivity" >> tools\emu_status.txt
"%ADB%" -s %EMU% shell dumpsys window 2^>^&1 | findstr /C:"mCurrentFocus" >> tools\emu_status.txt
"%ADB%" -s %EMU% shell dumpsys power 2^>^&1 | findstr /C:"mWakefulness=" /C:"lastUserActivityTime" >> tools\emu_status.txt
"%ADB%" -s %EMU% shell date >> tools\emu_status.txt
echo DONE >> tools\emu_status.txt
