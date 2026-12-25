@echo off
rem Den64: unit tests + debug build. Double-click; the result is written to tools\build_log.txt.
cd /d "%~dp0.."
set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
if not exist "%JAVA_HOME%\bin\java.exe" set "JAVA_HOME=%LOCALAPPDATA%\Programs\Android Studio\jbr"
set "LOG=tools\build_log.txt"
echo START %date% %time% > "%LOG%"
call gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain >> "%LOG%" 2>&1
echo EXIT %errorlevel% >> "%LOG%"
