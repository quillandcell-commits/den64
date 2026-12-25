@echo off
rem Den64: starts its own test emulator on port 5590 (adb serial emulator-5590), using a virtual phone no other emulator is running.
setlocal EnableDelayedExpansion
cd /d "%~dp0.."
set "SDK=%LOCALAPPDATA%\Android\Sdk"
set "ADB=%SDK%\platform-tools\adb.exe"
set "OUT=tools\emu_start.txt"
echo START %time% > "%OUT%"
"%ADB%" devices > "%TEMP%\den64_devices.txt" 2>&1
type nul > "%TEMP%\den64_running.txt"
for /f "tokens=1" %%a in ('findstr /B /C:"emulator-" "%TEMP%\den64_devices.txt"') do "%ADB%" -s %%a emu avd name >> "%TEMP%\den64_running.txt" 2>nul
type "%TEMP%\den64_running.txt" >> "%OUT%"
set "PICK="
for %%v in (DiscDen_Test Medium_Phone_API_37.0 GP_Retest_API33 AGQA_Phone_API37) do (
  if not defined PICK (
    findstr /X /C:"%%v" "%TEMP%\den64_running.txt" >nul 2>&1 || set "PICK=%%v"
  )
)
echo PICK=!PICK! >> "%OUT%"
if defined PICK start "" "%SDK%\emulator\emulator.exe" -avd !PICK! -port 5590 -no-snapshot-save
echo DONE >> "%OUT%"
