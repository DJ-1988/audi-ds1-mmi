param(
    [string]$JdkBin = "",
    [string]$BootClasspathJar = "",
    [switch]$RequireOemFiles
)
$ErrorActionPreference = "Stop"
$mmi = Split-Path -Parent $MyInvocation.MyCommand.Path
$repo = Split-Path -Parent $mmi

$stubsOut = Join-Path $mmi "build\stubs-classes"
$appOut = Join-Path $mmi "build\app-classes"
$testOut = Join-Path $mmi "build\test-classes"
$toolsOut = Join-Path $mmi "build\tools-classes"
$jarStage = Join-Path $mmi "build\ds1-jar-stage"

$coreJar = Join-Path $mmi "build\a8d4-ds1-core.jar"
$outJar = Join-Path $mmi "build\ds1-gauges.jar"

if (-not $JdkBin) {
    $jdk8 = Get-ChildItem "C:\Program Files\Eclipse Adoptium","C:\Program Files\Java","C:\jdk*" -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match 'jdk[-_]?1\.8|jdk[-_]?8' } | Select-Object -First 1
    if ($jdk8 -and (Test-Path (Join-Path $jdk8.FullName "bin\javac.exe"))) {
        $JdkBin = Join-Path $jdk8.FullName "bin"
    } else {
        $JdkBin = "C:\jdk-21.0.13.1+2\bin"
    }
}

$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$verOut = cmd /c "`"$JdkBin\javac.exe`" -version 2>&1" | Out-String
$ErrorActionPreference = $prevEap
if (-not ($verOut -match '1\.8\.')) {
    throw "JDK 8 required to emit Java 1.4 (-source 1.4 -target 1.4, v48.0) bytecode for IBM J9 2.3. Found: $verOut"
}
Write-Host "Using JDK 8 ($JdkBin) -> Clean Zero-Third-Party Java 1.4 bytecode (-source 1.4 -target 1.4, major v48.0)"

foreach ($d in @($stubsOut, $appOut, $testOut, $toolsOut, $jarStage)) {
    if (Test-Path $d) { Remove-Item -Recurse -Force $d }
    New-Item -ItemType Directory -Force -Path $d | Out-Null
}

# 1. Compile compile-only ATIP/HWG/DSITracer stubs (NEVER packaged into ds1-gauges.jar)
$stubFiles = Get-ChildItem -Recurse (Join-Path $mmi "hwg-stubs") -Filter *.java | ForEach-Object { $_.FullName }
& "$JdkBin\javac.exe" -source 1.4 -target 1.4 -d $stubsOut $stubFiles
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# 2. Compile A8 D4 DS1 Java 1.4 classes + TraceConfigurator (zero DashWerkz / zero nx/* / zero modified Audi widgets)
$appFiles = @()
$appFiles += Get-ChildItem -Recurse (Join-Path $mmi "com") -Filter *.java | ForEach-Object { $_.FullName }
$appFiles += Get-ChildItem -Recurse (Join-Path $mmi "de") -Filter *.java | ForEach-Object { $_.FullName }
if ($BootClasspathJar) {
    & "$JdkBin\javac.exe" -source 1.4 -target 1.4 -bootclasspath $BootClasspathJar -cp "$stubsOut" -d $appOut $appFiles
} else {
    & "$JdkBin\javac.exe" -source 1.4 -target 1.4 -cp "$stubsOut" -d $appOut $appFiles
}
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# 3. Verify 100% of compiled classes are Java 1.4 (major version: 48) and CDC 1.1 / J9 2.3 API safe
$compiledClasses = Get-ChildItem -Recurse $appOut -Filter *.class | ForEach-Object { $_.FullName }
$javapFull = & "$JdkBin\javap.exe" -v $compiledClasses
$javapOut = $javapFull | Select-String "major version:"
foreach ($ln in $javapOut) {
    if ($ln.Line -notmatch 'major version:\s*48') {
        throw "Invalid classfile version (expected 48 for IBM J9 2.3): $($ln.Line)"
    }
}
$forbiddenCdc = @(
    'java/io/FileOutputStream."<init>":\(Ljava/io/File;Z\)V',
    'java/lang/Runtime\.maxMemory:\(\)J',
    'java/lang/Runtime\.availableProcessors:\(\)I',
    'java/net/InetAddress\.getByAddress:',
    'java/lang/System\.nanoTime:\(\)J',
    'java/lang/StringBuilder',
    'java/lang/String\.format:',
    'java/lang/String\.split:',
    'java/lang/String\.replaceAll:',
    'java/lang/String\.replaceFirst:',
    'java/lang/String\.matches:',
    'java/lang/String\.contains:',
    'java/lang/String\.isEmpty:',
    'java/lang/Integer\.valueOf:\(I\)Ljava/lang/Integer;',
    'java/lang/Boolean\.parseBoolean:',
    'java/lang/Math\.hypot:',
    'java/lang/Math\.log10:'
)
$cdcPattern = ($forbiddenCdc -join '|')
$badCdc = $javapFull | Select-String -Pattern $cdcPattern
if ($badCdc) {
    $badList = ($badCdc | Select-Object -First 8 | ForEach-Object { $_.Line.Trim() }) -join "; "
    throw "Non-CDC 1.1 API detected in compiled bytecode (breaks IBM J9 2.3): $badList"
}
Write-Host ("Verified Java 1.4 (major version: 48) + CDC 1.1 bytecode safety across all " + $compiledClasses.Count + " compiled classes.")

# 4. Compile tools & package clean ds1-gauges.jar (compiled app classes + patched K0942 strings_*.data)
$toolFiles = Get-ChildItem (Join-Path $mmi "tools") -Filter *.java | ForEach-Object { $_.FullName }
& "$JdkBin\javac.exe" -source 1.4 -target 1.4 -d $toolsOut $toolFiles
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$stockDir = Join-Path $mmi "tools\k0942-stock"
$stockStrings = @(Get-ChildItem -Path $stockDir -Filter "strings_*.data" -File -ErrorAction SilentlyContinue)
if ($stockStrings.Count -gt 0) {
    & "$JdkBin\java.exe" -cp $toolsOut PatchStringsData $stockDir $jarStage
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} elseif ($RequireOemFiles) {
    throw "Missing optional OEM strings_*.data in $stockDir (required by -RequireOemFiles)."
} else {
    Write-Host "Skipping PatchStringsData (cleanroom build: no optional stock strings_*.data in $stockDir; main menu stays 'Audi connect')."
}

$webIconStage = Join-Path $jarStage "resources\web"
& "$JdkBin\java.exe" -cp $toolsOut GenerateInstallerScreens --web-icons $webIconStage
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Copy-Item -Recurse -Force (Join-Path $appOut "*") $jarStage
& "$JdkBin\jar.exe" cf $coreJar -C $appOut com
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$JdkBin\jar.exe" cf $outJar -C $jarStage .
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "Built clean in-car $outJar successfully (zero third-party/override classes)."

# 5. Run all Java unit + HWG runtime-hook self-tests
$testFiles = Get-ChildItem -Recurse (Join-Path $mmi "test") -Filter *.java | ForEach-Object { $_.FullName }
& "$JdkBin\javac.exe" -source 1.4 -target 1.4 -cp "$appOut;$stubsOut" -d $testOut $testFiles
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "$JdkBin\java.exe" -ea -cp "$appOut;$jarStage;$stubsOut;$testOut" A8D4SelfTest
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$JdkBin\java.exe" -ea -cp "$appOut;$jarStage;$stubsOut;$testOut" HwgBridgeSelfTest
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# 6. Assemble 100% clean dist/SD1 (installer) & dist/SD2 (rescue rollback)
$sd1 = Join-Path $repo "dist\SD1"
$sd2 = Join-Path $repo "dist\SD2"
$cleanScripts = Join-Path $repo "scripts\clean"
foreach ($sd in @($sd1, $sd2)) {
    if (Test-Path $sd) { Remove-Item -Recurse -Force $sd }
    New-Item -ItemType Directory -Force -Path $sd | Out-Null
}

# Pure-LF normalization helper for scripts/clean/*
foreach ($f in Get-ChildItem $cleanScripts -Include *.sh,*.esd -Recurse) {
    $txt = [System.IO.File]::ReadAllText($f.FullName).Replace("`r`n", "`n")
    [System.IO.File]::WriteAllText($f.FullName, $txt, (New-Object System.Text.UTF8Encoding($false)))
}

$copiePlain = Join-Path $cleanScripts "copie_scr_plain.sh"
& "$JdkBin\java.exe" -cp $toolsOut EncodeCopieScr --encode $copiePlain (Join-Path $sd1 "copie_scr.sh")
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$JdkBin\java.exe" -cp $toolsOut EncodeCopieScr --verify $copiePlain (Join-Path $sd1 "copie_scr.sh")
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$runTxt = [System.IO.File]::ReadAllText((Join-Path $cleanScripts "run.sh")).Replace("`r`n", "`n")
[System.IO.File]::WriteAllText((Join-Path $sd1 "run.sh"), $runTxt, (New-Object System.Text.UTF8Encoding($false)))

$showScreenSrc = Join-Path $mmi "tools\bin\showScreen"
New-Item -ItemType Directory -Force -Path (Join-Path $sd1 "bin") | Out-Null
if (Test-Path $showScreenSrc) {
    Copy-Item -Force $showScreenSrc (Join-Path $sd1 "bin\showScreen")
} elseif ($RequireOemFiles) {
    throw "Missing optional OEM binary $showScreenSrc (required by -RequireOemFiles)."
} else {
    Write-Host "Skipping showScreen copy (cleanroom build: installer/rescue runs in log-only mode)."
}
& "$JdkBin\java.exe" -cp $toolsOut GenerateInstallerScreens (Join-Path $sd1 "lib")
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$sd1Pay = Join-Path $sd1 "payload"
$sd1Mod = Join-Path $sd1Pay "ds1gauges"
$sd1Bin = Join-Path $sd1Mod "bin"
$sd1Eng = Join-Path $sd1Mod "engdefs"
$sd1SysImg = Join-Path $sd1Mod "images\HMISystemD4"
$sd1A8Img = Join-Path $sd1Mod "images\a8d4"
New-Item -ItemType Directory -Force -Path $sd1Bin, $sd1Eng, $sd1SysImg, $sd1A8Img | Out-Null

Copy-Item -Force $outJar (Join-Path $sd1Mod "ds1-gauges.jar")
foreach ($pair in @(
    @("ds1-lsd-wrapper.sh",   (Join-Path $sd1Bin "ds1-lsd-wrapper.sh")),
    @("ds1-ctl.sh",           (Join-Path $sd1Bin "ds1-ctl.sh")),
    @("act-status.sh",        (Join-Path $sd1Bin "act-status.sh")),
    @("act-apply.sh",         (Join-Path $sd1Bin "act-apply.sh")),
    @("act-disable.sh",       (Join-Path $sd1Bin "act-disable.sh")),
    @("act-reset-safe-start.sh", (Join-Path $sd1Bin "act-reset-safe-start.sh")),
    @("act-save-logs.sh",     (Join-Path $sd1Bin "act-save-logs.sh")),
    @("act-factory-restore.sh", (Join-Path $sd1Bin "act-factory-restore.sh")),
    @("DS1Gauges.esd",        (Join-Path $sd1Eng "DS1Gauges.esd"))
)) {
    $t = [System.IO.File]::ReadAllText((Join-Path $cleanScripts $pair[0])).Replace("`r`n", "`n")
    [System.IO.File]::WriteAllText($pair[1], $t, (New-Object System.Text.UTF8Encoding($false)))
}

& "$JdkBin\java.exe" -cp $toolsOut GenerateInstallerScreens --menu-icons $sd1SysImg
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$JdkBin\java.exe" -cp $toolsOut GenerateInstallerScreens --ds1-assets (Join-Path $mmi "tools\assets") $sd1A8Img
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$stalePackZip = Join-Path $repo "dist\carbuilder-pack.zip"
if (Test-Path $stalePackZip) { Remove-Item -Force $stalePackZip }

# Regenerate payload/manifest.txt AFTER every single payload file is written in pure LF
$sd1Manifest = Join-Path $sd1Pay "manifest.txt"
& "$JdkBin\java.exe" -cp $toolsOut PosixCksum --rebuild $sd1Pay $sd1Manifest
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# Stage standalone SD2 Rescue / Rollback card
Copy-Item -Force (Join-Path $sd1 "copie_scr.sh") (Join-Path $sd2 "copie_scr.sh")
New-Item -ItemType Directory -Force -Path (Join-Path $sd2 "bin") | Out-Null
if (Test-Path $showScreenSrc) {
    Copy-Item -Force $showScreenSrc (Join-Path $sd2 "bin\showScreen")
}
Copy-Item -Recurse -Force (Join-Path $sd1 "lib") (Join-Path $sd2 "lib")
& "$JdkBin\java.exe" -cp $toolsOut GenerateInstallerScreens --sd2-step2 (Join-Path $sd2 "lib")
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$rescueTxt = [System.IO.File]::ReadAllText((Join-Path $cleanScripts "sd2-rescue-run.sh")).Replace("`r`n", "`n")
[System.IO.File]::WriteAllText((Join-Path $sd2 "run.sh"), $rescueTxt, (New-Object System.Text.UTF8Encoding($false)))
& "$JdkBin\java.exe" -cp $toolsOut EncodeCopieScr --verify $copiePlain (Join-Path $sd2 "copie_scr.sh")
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "Staged clean zero-third-party SD1 ($sd1) and SD2 rescue ($sd2)."
