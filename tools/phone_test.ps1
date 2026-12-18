<#
  Den64 phone test helper. Plug the phone in (USB debugging on), then from the project folder:

    powershell -ExecutionPolicy Bypass -File tools\phone_test.ps1            # push files + device tests + log
    powershell -ExecutionPolicy Bypass -File tools\phone_test.ps1 -PushOnly  # only copy the test files

  Copies test-files\Den64Test to the phone's Internal storage\Den64Test, runs the instrumented
  tests, then records Den64's log while you test by hand (Ctrl+C to stop).
#>
param([switch]$PushOnly, [switch]$NoLog)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

# --- find adb
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) {
    foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
        if ($sdk -and (Test-Path "$sdk\platform-tools\adb.exe")) { $adb = "$sdk\platform-tools\adb.exe"; break }
    }
}
if (-not $adb) { throw "adb not found. Install 'Android SDK Platform-Tools' in Android Studio's SDK Manager." }

$devices = & $adb devices | Select-String "`tdevice$"
if (-not $devices) { throw "No phone found. Plug it in, unlock it and accept the 'Allow USB debugging' prompt." }
Write-Host "Phone: $(& $adb shell getprop ro.product.model) (Android $(& $adb shell getprop ro.build.version.release))" -ForegroundColor Cyan

# --- push test files
$src = Join-Path $root "test-files\Den64Test"
if (-not (Test-Path $src)) { throw "test-files\Den64Test is missing (run: python tools\testrom\make_phone_test_files.py)" }
& $adb shell rm -rf /sdcard/Den64Test | Out-Null
& $adb push $src /sdcard/ | Select-Object -Last 1
& $adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Den64Test | Out-Null
Write-Host "Test files are on the phone in Internal storage\Den64Test" -ForegroundColor Green
if ($PushOnly) { return }

# --- instrumented tests (also installs the debug build)
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$logDir = Join-Path $root "test-files\logs"; New-Item -ItemType Directory -Force $logDir | Out-Null
& .\gradlew.bat :app:connectedDebugAndroidTest
$ok = $LASTEXITCODE -eq 0
Write-Host ($(if ($ok) { "Device tests PASSED" } else { "Device tests FAILED - report: app\build\reports\androidTests\connected\debug\index.html" })) -ForegroundColor ($(if ($ok) { 'Green' } else { 'Red' }))
& .\gradlew.bat :app:installDebug | Out-Null

# --- capture the log while testing by hand
if ($NoLog) { return }
$log = Join-Path $logDir "den64-$stamp.txt"
& $adb logcat -c
Write-Host "Recording the log to $log - test on the phone now, press Ctrl+C when done." -ForegroundColor Yellow
# Den64's own lines, the core/renderer, crashes (Java and native) - everything else is dropped.
& $adb logcat -v time | Select-String -Pattern 'den64|n64|mupen|gliden|libretro|retro|AndroidRuntime|DEBUG|tombstone|FATAL' |
    ForEach-Object { $_.Line } | Tee-Object -FilePath $log
