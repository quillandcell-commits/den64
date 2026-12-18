# Den64 screenshot runner (adapted from Cartridge Den's): reads steps.txt, logs to store-assets\screenshots\raw\log.txt
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = (Resolve-Path (Join-Path $here '..\..')).Path
$raw = Join-Path $proj 'store-assets\screenshots\raw'
New-Item -ItemType Directory -Force $raw | Out-Null
$log = Join-Path $raw 'log.txt'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
"=== run $(Get-Date) ===" | Out-File $log -Encoding utf8
function L($s) { "$s" | Out-File $log -Append -Encoding utf8 }
function A { & $adb @args 2>&1 | ForEach-Object { L $_ } }
function Q { & $adb @args 2>$null }
function FindNode($what) {
  Q shell uiautomator dump /sdcard/d64shoot/_t.xml | Out-Null
  $tx = Join-Path $raw '_t.xml'
  Q pull /sdcard/d64shoot/_t.xml $tx | Out-Null
  [xml]$doc = Get-Content $tx -Encoding UTF8
  $nodes = $doc.SelectNodes('//node')
  $n = $nodes | Where-Object { $_.text -eq $what -or $_.'content-desc' -eq $what } | Select-Object -First 1
  if ($n -eq $null) { $n = $nodes | Where-Object { $_.text -like "*$what*" -or $_.'content-desc' -like "*$what*" } | Select-Object -First 1 }
  return $n
}
function Center($n) {
  $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
  return @([int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2), [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2))
}
$abort = $false
foreach ($line in Get-Content (Join-Path $here 'steps.txt') -Encoding UTF8) {
  $t = $line.Trim()
  if ($t -eq '' -or $t.StartsWith('#')) { continue }
  $sp = $t.IndexOf(' ')
  if ($sp -lt 0) { $cmd = $t; $rest = '' } else { $cmd = $t.Substring(0, $sp); $rest = $t.Substring($sp + 1) }
  L "> $t"
  switch ($cmd) {
    'sh'   { A shell $rest }
    'wait' { Start-Sleep -Milliseconds ([int]([double]$rest * 1000)) }
    'shot' { A shell screencap -p "/sdcard/d64shoot/$rest.png"; A pull "/sdcard/d64shoot/$rest.png" (Join-Path $raw "$rest.png") }
    'dump' { A shell uiautomator dump "/sdcard/d64shoot/$rest.xml"; A pull "/sdcard/d64shoot/$rest.xml" (Join-Path $raw "$rest.xml") }
    'pull' { $p = $rest.Split('|'); A pull $p[0].Trim() (Join-Path $proj $p[1].Trim()) }
    'push' { $p = $rest.Split('|'); A push (Join-Path $proj $p[0].Trim()) $p[1].Trim() }
    'tapt' {
      $n = FindNode $rest
      if ($n -eq $null) { L "ABORT: text not found: $rest"; $abort = $true }
      else { $c = Center $n; L "tap '$rest' at $($c[0]) $($c[1])"; A shell input swipe $c[0] $c[1] $c[0] $c[1] 120 }
    }
    # tapo: like tapt but carries on when the text isn't there
    'tapo' {
      $n = FindNode $rest
      if ($n -eq $null) { L "skip: text not found: $rest" }
      else { $c = Center $n; L "tap '$rest' at $($c[0]) $($c[1])"; A shell input swipe $c[0] $c[1] $c[0] $c[1] 120 }
    }
    # tapn: tap the n-th exact match (1-based): tapn 3x|2
    'tapn' {
      $p = $rest.Split('|'); $want = $p[0].Trim(); $k = [int]$p[1]
      Q shell uiautomator dump /sdcard/d64shoot/_t.xml | Out-Null
      $tx = Join-Path $raw '_t.xml'; Q pull /sdcard/d64shoot/_t.xml $tx | Out-Null
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $all = @($doc.SelectNodes('//node') | Where-Object { $_.text -eq $want -or $_.'content-desc' -eq $want })
      if ($all.Count -lt $k) { L "ABORT: only $($all.Count) matches for $want"; $abort = $true }
      else { $c = Center $all[$k - 1]; L "tap '$want' #$k at $($c[0]) $($c[1])"; A shell input swipe $c[0] $c[1] $c[0] $c[1] 120 }
    }
    # seek: scroll (swipe up in the middle of the screen) until the text is on screen, away from the edges
    'seek' {
      $found = $false
      for ($i = 0; $i -lt 12 -and -not $found; $i++) {
        Q shell uiautomator dump /sdcard/d64shoot/_t.xml | Out-Null
        $tx = Join-Path $raw '_t.xml'; Q pull /sdcard/d64shoot/_t.xml $tx | Out-Null
        [xml]$doc = Get-Content $tx -Encoding UTF8
        $root = [regex]::Match($doc.hierarchy.node.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $sw = [int]$root.Groups[3].Value; $shh = [int]$root.Groups[4].Value
        $n = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $rest -or $_.'content-desc' -eq $rest } | Select-Object -First 1
        if ($n -ne $null) { $c = Center $n; if ($c[1] -gt ($shh * 0.15) -and $c[1] -lt ($shh * 0.6)) { $found = $true; L "seek: '$rest' at $($c[1])"; break } }
        $x = [int]($sw / 2)
        A shell input swipe $x ([int]($shh * 0.75)) $x ([int]($shh * 0.45)) 400
        Start-Sleep -Milliseconds 600
      }
      if (-not $found) { L "seek: '$rest' not placed (carrying on)" }
    }
    'key' { A shell input keyevent $rest }
    # top: scroll back to the top (swipe down a few times in the middle of the screen)
    'top' {
      $sz = (Q shell wm size) -join ' '
      $m = [regex]::Match($sz, '(\d+)x(\d+)')
      $sw = [int]$m.Groups[1].Value; $shh = [int]$m.Groups[2].Value
      $rot = (Q shell dumpsys input | Select-String 'SurfaceOrientation' | Select-Object -First 1) -join ''
      if ($rot -match 'SurfaceOrientation: [13]') { $t = $sw; $sw = $shh; $shh = $t }
      $x = [int]($sw / 2)
      for ($i = 0; $i -lt 6; $i++) { A shell input swipe $x ([int]($shh * 0.3)) $x ([int]($shh * 0.85)) 250; Start-Sleep -Milliseconds 300 }
    }
    'win'    { cmd /c $rest 2>&1 | ForEach-Object { L $_ } }
    'start'  { Start-Process -FilePath 'cmd.exe' -ArgumentList "/c $rest" -WindowStyle Minimized; L 'started' }
    'serial' { $env:ANDROID_SERIAL = $rest; L "serial = $rest" }
    'boot' {
      A wait-for-device
      $ok = $false
      for ($i = 0; $i -lt 120; $i++) { if ((Q shell getprop sys.boot_completed) -match '1') { $ok = $true; break }; Start-Sleep 2 }
      if ($ok) { L 'booted'; A shell mkdir -p /sdcard/d64shoot } else { L 'ABORT: no boot'; $abort = $true }
    }
    'need' {
      $p = $rest.Split('|'); $f = Join-Path $proj $p[0].Trim(); $min = [long]$p[1]
      if ((Test-Path $f) -and ((Get-Item $f).Length -ge $min)) { L "ok: $((Get-Item $f).Length) bytes" }
      else { L "ABORT: $f missing or smaller than $min bytes"; $abort = $true }
    }
  }
  if ($abort) { break }
}
L "=== done $(Get-Date) ==="
