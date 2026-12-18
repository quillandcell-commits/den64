# Checks a Den64 release APK before upload:
#   1. signed with the release key (apksigner)
#   2. zip-aligned for 16 KB pages, with .so files stored uncompressed (zipalign -P 16)
#   3. every native library's LOAD segments are 16 KB aligned (llvm-readelf)
# Usage (from the project folder, after .\gradlew assembleRelease):
#   powershell -ExecutionPolicy Bypass -File tools\check_release.ps1
param(
    [string]$Apk = "app\build\outputs\apk\release\app-release.apk",
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$NdkVersion = "28.2.13676358"
)
$ErrorActionPreference = "Stop"
$ok = $true

# apksigner.bat needs Java. In a plain PowerShell window JAVA_HOME is often unset:
# fall back to the JDK bundled with Android Studio.
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $jbr = @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr") |
        Where-Object { Test-Path "$_\bin\java.exe" } | Select-Object -First 1
    if ($jbr) { $env:JAVA_HOME = $jbr; Write-Host "JAVA_HOME not set: using Android Studio's JDK ($jbr)" }
    else { Write-Host "JAVA_HOME not set and Android Studio's JDK not found: the signature check may fail." -ForegroundColor Yellow }
}

if (-not (Test-Path $Apk)) {
    $unsigned = "app\build\outputs\apk\release\app-release-unsigned.apk"
    if (Test-Path $unsigned) { Write-Host "Only an UNSIGNED APK was built: is keystore.properties filled in?" -ForegroundColor Yellow; $Apk = $unsigned }
    else { throw "No release APK found. Run: .\gradlew assembleRelease" }
}
$bt = Get-ChildItem "$Sdk\build-tools" -Directory | Sort-Object { [version]($_.Name -replace '-.*$','') } | Select-Object -Last 1
Write-Host "APK: $Apk`nBuild tools: $($bt.Name)`n"

Write-Host "== 1. Signature ==" -ForegroundColor Cyan
& "$($bt.FullName)\apksigner.bat" verify --print-certs $Apk
if ($LASTEXITCODE -ne 0) { $ok = $false; Write-Host "NOT SIGNED" -ForegroundColor Red }

Write-Host "`n== 2. zipalign (16 KB) ==" -ForegroundColor Cyan
$za = & "$($bt.FullName)\zipalign.exe" -c -P 16 -v 4 $Apk 2>&1
$za | Select-String "lib/|Verification" | ForEach-Object { Write-Host $_ }
if (-not ($za -match "Verification succesful|Verification successful")) { $ok = $false; Write-Host "zipalign check FAILED" -ForegroundColor Red }

Write-Host "`n== 3. ELF LOAD alignment ==" -ForegroundColor Cyan
$readelf = "$Sdk\ndk\$NdkVersion\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
$tmp = Join-Path $env:TEMP "den64-apk-check"
Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
New-Item $tmp -ItemType Directory | Out-Null
Copy-Item $Apk "$tmp\app.zip"
Expand-Archive "$tmp\app.zip" "$tmp\x"
Get-ChildItem "$tmp\x\lib" -Recurse -Filter *.so | ForEach-Object {
    $aligns = & $readelf -lW $_.FullName | Select-String "^\s+LOAD" | ForEach-Object { ($_ -split "\s+")[-1] }
    $bad = $aligns | Where-Object { [Convert]::ToInt64($_, 16) -lt 0x4000 }
    $rel = $_.FullName.Substring("$tmp\x\".Length)
    if ($bad) { $ok = $false; Write-Host "  FAIL $rel  (align $($aligns -join ', '))" -ForegroundColor Red }
    else { Write-Host "  ok   $rel  (align $($aligns | Select-Object -First 1))" }
}
Remove-Item $tmp -Recurse -Force

Write-Host ""
if ($ok) { Write-Host "ALL CHECKS PASSED" -ForegroundColor Green } else { Write-Host "SOME CHECKS FAILED" -ForegroundColor Red; exit 1 }
