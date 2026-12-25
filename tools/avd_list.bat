@echo off
rem Den64: lists the Android virtual devices and which emulators are running (tools\avd_list.txt).
cd /d "%~dp0.."
set "SDK=%LOCALAPPDATA%\Android\Sdk"
"%SDK%\emulator\emulator.exe" -list-avds > tools\avd_list.txt 2>&1
echo --- running >> tools\avd_list.txt
for /f "tokens=1" %%a in ('"%SDK%\platform-tools\adb.exe" devices ^| findstr /B /C:"emulator-"') do ("%SDK%\platform-tools\adb.exe" -s %%a emu avd name >> tools\avd_list.txt 2>&1)
echo DONE >> tools\avd_list.txt
