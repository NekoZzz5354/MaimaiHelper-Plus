# PowerShell port of build-win.sh (same 6 steps, same outputs).
# Used because this sandbox blocks the MSYS signal pipe needed by Git Bash.
set-strictmode -Version Latest
$ErrorActionPreference = 'Stop'

function Invoke-Native {
    param([string]$Exe, [string[]]$Arguments, [string]$Label)
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE" }
}

$PROJ = $PSScriptRoot
$APP = Join-Path $PROJ 'app'

# ---------------- toolchain ----------------
$BT = if ($env:BT) { $env:BT } else { 'C:\MH\env\android\build-tools\34.0.0' }
$AJ = if ($env:AJ) { $env:AJ } else { 'C:\MH\env\android\platforms\android-34-ext12\android.jar' }
$ZX = if ($env:ZX) { $env:ZX } else { Join-Path $PROJ 'libs\core-3.5.3.jar' }
$FLAVOR = if ($env:FLAVOR) { $env:FLAVOR } else { 'md3' }
$JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\MH\env\jdk21' }
$JAVA = Join-Path $JAVA_HOME 'bin\java.exe'
$JAVAC = Join-Path $JAVA_HOME 'bin\javac.exe'

$PY = (Get-Command python -ErrorAction SilentlyContinue | Select-Object -First 1).Source
if (-not $PY) { throw 'Python 3 not found in PATH' }

# ---------------- version ----------------
# VERSION 首行为「版本号 versionCode」，其余行为更新摘要
$verLine = ((Get-Content -Encoding UTF8 (Join-Path $PROJ 'VERSION')) | Select-Object -First 1).Trim()
$parts = $verLine -split '\s+'
$VER = $parts[0]
$CODE = $parts[1]
$CHANNEL = ''
$channelFile = Join-Path $PROJ 'CHANNEL'
if (Test-Path $channelFile) { $CHANNEL = (Get-Content -Raw $channelFile) -replace '\s', '' }
$VERFULL = $VER
if ($CHANNEL) { $VERFULL = "$VER-$CHANNEL" }

switch ($FLAVOR) {
    'md3' {
        $APKNAME = "maimaihelper-plus-$VERFULL-md3.apk"
        $KS = if ($env:KS) { $env:KS } else { Join-Path $PROJ 'maimaihelper-ui.keystore' }
        $KSPASS = if ($env:KSPASS) { $env:KSPASS } else { 'maimaihelper' }
    }
    default { throw "Unknown flavor: $FLAVOR (only md3 is supported since 2.2.2)" }
}

$OUT = Join-Path $PROJ "out\$FLAVOR"
$APK = Join-Path $PROJ "out\$APKNAME"

# ---------------- toolchain check ----------------
$missing = @()
foreach ($p in @(
    (Join-Path $BT 'aapt2.exe'),
    (Join-Path $BT 'lib\d8.jar'),
    (Join-Path $BT 'zipalign.exe'),
    (Join-Path $BT 'lib\apksigner.jar'),
    $AJ, $JAVA, $KS
)) { if (-not (Test-Path $p)) { $missing += $p } }
if ($missing.Count -gt 0) { throw "Missing toolchain files:`n$($missing -join "`n")" }

if (Test-Path $OUT) { Remove-Item -Recurse -Force $OUT }
New-Item -ItemType Directory -Force -Path (Join-Path $OUT 'gen'), (Join-Path $OUT 'classes'), (Join-Path $OUT 'dex') | Out-Null

$PKG = 'vip.cdms.maimaihelper'
$manifest = [IO.File]::ReadAllText((Join-Path $APP 'AndroidManifest.xml'))
$manifest = $manifest.Replace('__SHIZUKU_AUTHORITY__', "$PKG.shizuku")
[IO.File]::WriteAllText((Join-Path $OUT 'AndroidManifest.xml'), $manifest, (New-Object Text.UTF8Encoding($false)))

$buildInfo = @"
package vip.cdms.maimaihelper;

/** 构建期写入的版本信息（供小组件在无 Activity 时读取）。 */
final class BuildInfo {
    static final String VERSION_NAME = "$VERFULL";

    private BuildInfo() {
    }
}
"@
[IO.File]::WriteAllText((Join-Path $APP 'src\vip\cdms\maimaihelper\BuildInfo.java'), $buildInfo.Replace("`r`n", "`n"), (New-Object Text.UTF8Encoding($false)))

Write-Host "[1/6] aapt2 compile ($FLAVOR, v$VERFULL / $CODE)"
Invoke-Native -Exe $PY -Arguments @((Join-Path $PROJ 'gen_miuix_embed.py')) -Label 'gen_miuix_embed.py' | Out-Null
$RES_DIR = Join-Path $OUT 'res-merged'
Invoke-Native -Exe $PY -Arguments @((Join-Path $PROJ 'merge_res.py'), (Join-Path $APP 'res'), $RES_DIR, (Join-Path $APP 'res-miuix-embed')) -Label 'merge_res.py' | Out-Null
Invoke-Native -Exe (Join-Path $BT 'aapt2.exe') -Arguments @('compile', '--dir', $RES_DIR, '-o', (Join-Path $OUT 'res.zip')) -Label 'aapt2 compile'

Write-Host "[2/6] aapt2 link"
Invoke-Native -Exe (Join-Path $BT 'aapt2.exe') -Arguments @(
    'link',
    '-o', (Join-Path $OUT 'base.apk'),
    '-I', $AJ,
    '--manifest', (Join-Path $OUT 'AndroidManifest.xml'),
    '--min-sdk-version', '21',
    '--target-sdk-version', '33',
    '--version-code', $CODE,
    '--version-name', $VERFULL,
    '--java', (Join-Path $OUT 'gen'),
    '--no-version-vectors',
    '--auto-add-overlay',
    '-A', (Join-Path $APP 'assets'),
    (Join-Path $OUT 'res.zip')
) -Label 'aapt2 link'

Write-Host "[3/6] javac"
$sources = @()
$sources += Get-ChildItem (Join-Path $APP 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$sources += Get-ChildItem (Join-Path $OUT 'gen') -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$sources = $sources | ForEach-Object { $_.Replace('\', '/') }
[IO.File]::WriteAllLines((Join-Path $OUT 'sources.txt'), $sources, (New-Object Text.UTF8Encoding($false)))
$CP = "$($AJ.Replace('\','/'));$($ZX.Replace('\','/'));$((Join-Path $PROJ 'libs').Replace('\','/'))/*"
Invoke-Native -Exe $JAVAC -Arguments @('--release', '11', '-encoding', 'UTF-8', '-nowarn', '-cp', $CP, '-d', (Join-Path $OUT 'classes'), "@$(Join-Path $OUT 'sources.txt')") -Label 'javac'

Write-Host "[4/6] dex (R8, fall back to d8)"
$classes = Get-ChildItem (Join-Path $OUT 'classes') -Recurse -Filter *.class | ForEach-Object { $_.FullName.Replace('\', '/') }
[IO.File]::WriteAllLines((Join-Path $OUT 'classes.txt'), $classes, (New-Object Text.UTF8Encoding($false)))
$libjars = Get-ChildItem (Join-Path $PROJ 'libs') -Filter *.jar | ForEach-Object { $_.FullName.Replace('\', '/') }
$d8jar = Join-Path $BT 'lib\d8.jar'
$dexArgs = @('--release', '--min-api', '21', '--lib', $AJ.Replace('\','/'), '--output', (Join-Path $OUT 'dex'),
    '--pg-conf', (Join-Path $PROJ 'proguard.txt'), "@$(Join-Path $OUT 'classes.txt')") + $libjars
$r8out = Join-Path $OUT 'r8.log'
& $JAVA @('-cp', $d8jar, 'com.android.tools.r8.R8') @dexArgs *> $r8out
if ($LASTEXITCODE -ne 0) {
    Write-Host "    R8 failed, falling back to d8 (see out/$FLAVOR/r8.log)"
    Invoke-Native -Exe $JAVA -Arguments (@('-cp', $d8jar, 'com.android.tools.r8.D8', '--min-api', '21', '--lib', $AJ.Replace('\','/'), '--release', '--output', (Join-Path $OUT 'dex'), "@$(Join-Path $OUT 'classes.txt')") + $libjars) -Label 'd8'
}

Write-Host "[5/6] package"
Copy-Item (Join-Path $OUT 'base.apk') (Join-Path $OUT 'unsigned.apk') -Force
Invoke-Native -Exe $PY -Arguments @((Join-Path $PROJ 'tools\zipadd.py'), (Join-Path $OUT 'unsigned.apk'), (Join-Path $OUT 'dex\classes.dex'), 'classes.dex') -Label 'zipadd.py'
$jni = Join-Path $APP 'jniLibs'
if (Test-Path $jni) {
    Get-ChildItem $jni -Recurse -File -Filter *.so | ForEach-Object {
        $rel = $_.FullName.Substring($jni.Length + 1).Replace('\', '/')
        Invoke-Native -Exe $PY -Arguments @((Join-Path $PROJ 'tools\zipadd.py'), (Join-Path $OUT 'unsigned.apk'), $_.FullName, ("lib/" + $rel)) -Label 'zipadd.py native'
    } | Out-Null
}
Invoke-Native -Exe (Join-Path $BT 'zipalign.exe') -Arguments @('-f', '-p', '4', (Join-Path $OUT 'unsigned.apk'), (Join-Path $OUT 'aligned.apk')) -Label 'zipalign'

Write-Host "[6/6] sign"
Invoke-Native -Exe $JAVA -Arguments @(
    '-jar', (Join-Path $BT 'lib\apksigner.jar'), 'sign',
    '--ks', $KS, '--ks-pass', "pass:$KSPASS", '--key-pass', "pass:$KSPASS",
    '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'true', '--v3-signing-enabled', 'true',
    '--out', $APK, (Join-Path $OUT 'aligned.apk')
) -Label 'apksigner sign'
Invoke-Native -Exe $JAVA -Arguments @('-jar', (Join-Path $BT 'lib\apksigner.jar'), 'verify', $APK) -Label 'apksigner verify'

Write-Host $APK
