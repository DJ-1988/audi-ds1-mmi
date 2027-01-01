param(
    [switch]$RequireOemFiles
)
$ErrorActionPreference = "Stop"
$toolsDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$mmi = Split-Path -Parent $toolsDir
$repo = Split-Path -Parent $mmi

$jdk8 = Get-ChildItem "C:\Program Files\Eclipse Adoptium","C:\Program Files\Java","C:\jdk*" -Directory -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -match 'jdk[-_]?1\.8|jdk[-_]?8' } | Select-Object -First 1
$JdkBin = Join-Path $jdk8.FullName "bin"

$sd1 = Join-Path $repo "dist\SD1"
$sd2 = Join-Path $repo "dist\SD2"
$jarPath = Join-Path $sd1 "payload\ds1gauges\ds1-gauges.jar"
$qaStage = Join-Path $mmi "build\qa-jar-unpack"
if (Test-Path $qaStage) { Remove-Item -Recurse -Force $qaStage }
New-Item -ItemType Directory -Force -Path $qaStage | Out-Null
Push-Location $qaStage
try {
    & "$JdkBin\jar.exe" xf $jarPath
    if ($LASTEXITCODE -ne 0) { throw "Failed extracting $jarPath" }
} finally {
    Pop-Location
}

Write-Host "=== GATE 1: Zero Nocturne / DashWerkz / s8mod / nx Audit ==="
$forbidden = [regex]'(?i)(nocturne|dashwerkz|s8mod|d4/nx|d4\.nx|WizardWidgetD4|SoftKeyWidgetD4|PartialPopupWidget)'
# Note: Ds1RuntimeHook scans for class names at runtime by exact string literal "de.audi.tghu.hmi.view.d4.WizardWidgetD4" — allow runtime reflection on Widget classes, ONLY forbid Nocturne/DashWerkz/s8mod/d4.nx AND forbid any .class entry of WizardWidgetD4/SoftKeyWidgetD4/PartialPopupWidget in JAR!
$badBrands = [regex]'(?i)(nocturne|dashwerkz|s8mod|d4/nx|d4\.nx|de\.audi\.tghu\.hmi\.view\.PartialPopupWidget)'

$textScanRoots = @(
    $sd1,
    $sd2,
    (Join-Path $repo "scripts\clean"),
    (Join-Path $mmi "com"),
    (Join-Path $mmi "de")
)
foreach ($r in $textScanRoots) {
    foreach ($f in Get-ChildItem -Recurse -File $r) {
        if ($f.Extension -in @('.png','.jar','.class') -or $f.Name -eq 'showScreen') { continue }
        $txt = [System.IO.File]::ReadAllText($f.FullName)
        $m = $badBrands.Match($txt)
        if ($m.Success) {
            throw "GATE 1 FAILED: Forbidden reference '$($m.Value)' in $($f.FullName)"
        }
    }
}

$jarEntries = & "$JdkBin\jar.exe" tf $jarPath
foreach ($e in $jarEntries) {
    if ($e -match 'WizardWidgetD4|SoftKeyWidgetD4|PartialPopupWidget|Nocturne|DashWerkz|s8mod|d4/nx') {
        throw "GATE 1 FAILED: Forbidden JAR entry '$e'"
    }
}
foreach ($cf in Get-ChildItem -Recurse -File $qaStage -Filter *.class) {
    $raw = [System.Text.Encoding]::GetEncoding("ISO-8859-1").GetString([System.IO.File]::ReadAllBytes($cf.FullName))
    $m = $badBrands.Match($raw)
    if ($m.Success) {
        throw "GATE 1 FAILED: Forbidden constant/string '$($m.Value)' inside class $($cf.FullName)"
    }
}
Write-Host "GATE 1 PASS: Zero Nocturne / DashWerkz / s8mod / d4.nx across all sources, scripts, SD1/SD2 & JAR classes."

Write-Host "=== GATE 2: JAR Bytecode Java 1.4 (v48) & Zero Stub-Leak Audit ==="
$jarClasses = Get-ChildItem -Recurse -File $qaStage -Filter *.class | ForEach-Object { $_.FullName }
if ($jarClasses.Count -eq 0) { throw "GATE 2 FAILED: No classes in ds1-gauges.jar" }
$jpOut = & "$JdkBin\javap.exe" -v $jarClasses | Select-String "major version:"
foreach ($ln in $jpOut) {
    if ($ln.Line -notmatch 'major version:\s*48') {
        throw "GATE 2 FAILED: Non-1.4 bytecode in JAR: $($ln.Line)"
    }
}
foreach ($e in $jarEntries) {
    if ($e -match '^(de/dreisoft/|org/osgi/|org/dsi/|de/audi/atip/|fi/hybrid/|de/audi/tghu/hmi/|de/audi/tghu/fwhmi/)') {
        throw "GATE 2 FAILED: Compile-time stub leaked into JAR: $e"
    }
}
Write-Host "GATE 2 PASS: All $($jarClasses.Count) JAR classes are major v48 (Java 1.4) with zero stub leaks."

Write-Host "=== GATE 3: K0942_3 / K0942_4 String Table & copie_scr.sh Round-Trip Integrity ==="
$toolsOut = Join-Path $mmi "build\tools-classes"
$stockDir = Join-Path $toolsDir "k0942-stock"
$stockStrings = @(Get-ChildItem -Path $stockDir -Filter "strings_*.data" -File -ErrorAction SilentlyContinue)
$stringsSummary = "0 stock strings_*.data (cleanroom)"
if ($stockStrings.Count -gt 0) {
    python -c "
import os, struct
stock = r'$stockDir'
stage = os.path.join(r'$qaStage', 'resources', 'HMISystemD4')
def parse(p):
    d = open(p, 'rb').read()
    c = struct.unpack_from('>I', d, 0)[0]
    offs = [struct.unpack_from('>I', d, 4 + 4*i)[0] for i in range(c+1)]
    b = 4 + 4*(c+1)
    assert offs[0] == 0 and b + offs[c] == len(d)
    return [d[b+offs[i]:b+offs[i+1]].decode('utf-8') for i in range(c)]
expected = sorted(fn for fn in os.listdir(stock) if fn.startswith('strings_') and fn.endswith('.data'))
assert expected, 'No stock strings_*.data found'
for fn in expected:
    sp = os.path.join(stock, fn)
    mp = os.path.join(stage, fn)
    assert os.path.isfile(sp), f'Missing stock table {sp}'
    assert os.path.isfile(mp), f'Missing packaged table {mp}'
    orig = parse(sp)
    mod = parse(mp)
    assert len(orig) == len(mod) == 414, f'{fn} count mismatch'
    diffs = [i for i in range(414) if orig[i] != mod[i]]
    assert diffs == [126], f'{fn} expected diff ONLY at 126, got {diffs}'
    assert orig[126] == 'Audi connect' and mod[126] == 'DS1 Gauges', f'{fn} diff content bad'
    if fn in ('strings_en_GB.data', 'strings_en_SA.data'):
        assert orig[318] == mod[318] == 'Audi connect', f'{fn} idx 318 was altered!'
        assert orig[366] == mod[366] == 'Audi connect', f'{fn} idx 366 was altered!'
print(f'GATE_3_STRINGS_OK locales={len(expected)} entries=414')
"
    if ($LASTEXITCODE -ne 0) { throw "GATE 3 FAILED: strings_*.data check failed" }
    $stringsSummary = "Stock K0942_3/K0942_4 string tables ($($stockStrings.Count) locales, 414 entries, idx 126 only)"
} elseif ($RequireOemFiles) {
    throw "GATE 3 FAILED: Missing stock strings_*.data in $stockDir (-RequireOemFiles)."
} else {
    $pkgStrings = @(Get-ChildItem -Path (Join-Path $qaStage "resources\HMISystemD4") -Filter "strings_*.data" -File -ErrorAction SilentlyContinue)
    if ($pkgStrings.Count -gt 0) {
        throw "GATE 3 FAILED: Found unexpected packaged strings_*.data in cleanroom JAR: $(($pkgStrings | ForEach-Object { $_.Name }) -join ', ')"
    }
    Write-Host "GATE 3 (strings): Cleanroom build — 0 stock strings_*.data supplied (0 packaged)."
}
$plainCopie = Join-Path $repo "scripts\clean\copie_scr_plain.sh"
& "$JdkBin\java.exe" -cp $toolsOut EncodeCopieScr --verify $plainCopie (Join-Path $sd1 "copie_scr.sh")
if ($LASTEXITCODE -ne 0) { throw "GATE 3 FAILED: SD1 copie_scr.sh verify failed" }
& "$JdkBin\java.exe" -cp $toolsOut EncodeCopieScr --verify $plainCopie (Join-Path $sd2 "copie_scr.sh")
if ($LASTEXITCODE -ne 0) { throw "GATE 3 FAILED: SD2 copie_scr.sh verify failed" }
Write-Host "GATE 3 PASS: $stringsSummary + SD1/SD2 copie_scr.sh verified."

$wslPrefix = (wsl sh -c 'if [ -d /mnt/host/c ]; then echo /mnt/host; else echo /mnt; fi').Trim()
Write-Host "Using WSL drive prefix: $wslPrefix"

Write-Host "=== GATE 4: QNX 6.3.2 Pure LF + POSIX Syntax (sh -n) + Zero Bashisms ==="
$shBashism = [regex]'(\[\[|\blocal\s+|grep\s+-E|\bprintf\s+|pipefail)'
foreach ($r in @($sd1, $sd2, (Join-Path $repo "scripts\clean"))) {
    foreach ($f in Get-ChildItem -Recurse -File $r -Include *.sh,*.esd,*.txt) {
        if ($f.Name -eq 'copie_scr.sh') { continue }
        $bytes = [System.IO.File]::ReadAllBytes($f.FullName)
        if ($bytes -contains 13) {
            throw "GATE 4 FAILED: CR (0x0D) byte found in $($f.FullName)"
        }
        $txt = [System.Text.Encoding]::UTF8.GetString($bytes)
        if ($f.Extension -eq '.sh') {
            $m = $shBashism.Match($txt)
            if ($m.Success) {
                throw "GATE 4 FAILED: Forbidden bashism '$($m.Value)' in $($f.FullName)"
            }
            # QNX 6.3.2 ksh88 rejects case ... ) patterns inside $(...) command substitutions
            $idxSub = 0
            while ($true) {
                $startSub = $txt.IndexOf('$' + '(', $idxSub)
                if ($startSub -lt 0) { break }
                $depth = 1
                $pos = $startSub + 2
                $inSq = $false
                while ($pos -lt $txt.Length -and $depth -gt 0) {
                    $ch = $txt[$pos]
                    if ($ch -eq "'" -and ($pos -eq 0 -or $txt[$pos - 1] -ne '\')) {
                        $inSq = -not $inSq
                    } elseif (-not $inSq) {
                        if ($ch -eq '(') { $depth++ }
                        elseif ($ch -eq ')') { $depth-- }
                    }
                    $pos++
                }
                $subLen = if ($depth -eq 0) { $pos - $startSub - 3 } else { $pos - $startSub - 2 }
                if ($subLen -gt 0) {
                    $subBody = $txt.Substring($startSub + 2, $subLen)
                    if ($subBody -match '(?m)(^|[\s;|&(])case\s+') {
                        throw "GATE 4 FAILED: QNX ksh88 forbids 'case' inside `$(...) in $($f.FullName)"
                    }
                }
                $idxSub = $startSub + 2
            }
            $wslPath = "$wslPrefix/" + $f.FullName.Substring(0,1).ToLower() + $f.FullName.Substring(2).Replace('\','/')
            wsl sh -n "$wslPath"
            if ($LASTEXITCODE -ne 0) {
                throw "GATE 4 FAILED: wsl sh -n syntax error in $($f.FullName)"
            }
        }
    }
}
foreach ($png in @('step1.png','step2.png','already.png','failed.png','wrong_hw.png','wrong_fw.png')) {
    foreach ($sdRoot in @($sd1, $sd2)) {
        $p = Join-Path $sdRoot ("lib\" + $png)
        if (-not (Test-Path $p) -or (Get-Item $p).Length -lt 1024) {
            throw "GATE 4 FAILED: Missing or truncated installer screen $p"
        }
    }
}
$sd1Step2Hash = (Get-FileHash -Algorithm SHA256 (Join-Path $sd1 "lib\step2.png")).Hash
$sd2Step2Hash = (Get-FileHash -Algorithm SHA256 (Join-Path $sd2 "lib\step2.png")).Hash
if ($sd1Step2Hash -eq $sd2Step2Hash) {
    throw "GATE 4 FAILED: SD2 rescue step2.png must differ from SD1 install step2.png (keep Remove SD2 instruction)"
}
Write-Host "GATE 4 PASS: All scripts pure LF, zero bashisms, POSIX sh -n clean, 6 installer PNGs verified."

Write-Host "=== GATE 5: End-to-End Simulated QNX Safety & Rollback Tests in WSL (Tests A-N) ==="
$lsdSrc = Join-Path $stockDir "lsd.sh"
if (Test-Path $lsdSrc) {
    $qaWslScript = Join-Path $toolsDir "wsl-qnx-qa.sh"
    $wslTxt = [System.IO.File]::ReadAllText($qaWslScript).Replace("`r`n", "`n")
    [System.IO.File]::WriteAllText($qaWslScript, $wslTxt, (New-Object System.Text.UTF8Encoding($false)))

    $toWsl = { param($p) "$wslPrefix/" + $p.Substring(0,1).ToLower() + $p.Substring(2).Replace('\','/') }
    $wQa = & $toWsl $qaWslScript
    $wSd1 = & $toWsl $sd1
    $wSd2 = & $toWsl $sd2
    $wLsd = & $toWsl $lsdSrc

    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $wslOut = cmd /c "wsl sh `"$wQa`" `"$wSd1`" `"$wSd2`" `"$wLsd`" 2>&1"
    $wslExit = $LASTEXITCODE
    $ErrorActionPreference = $prevEap
    $wslOut | ForEach-Object { Write-Host $_ }
    if ($wslExit -ne 0) { throw "GATE 5 FAILED: WSL QNX safety tests failed (exit=$wslExit)" }
    if (-not (($wslOut | Out-String) -match 'ALL_WSL_QNX_SAFETY_TESTS_PASSED=14')) {
        throw "GATE 5 FAILED: Expected ALL_WSL_QNX_SAFETY_TESTS_PASSED=14"
    }
    Write-Host "ALL_CLEAN_QA_GATES_PASSED=5"
} elseif ($RequireOemFiles) {
    throw "GATE 5 FAILED: Missing stock lsd.sh in $stockDir (-RequireOemFiles)."
} else {
    Write-Host "GATE 5 SKIPPED: Optional stock lsd.sh not present in $stockDir (cleanroom build)."
    Write-Host "ALL_CLEAN_QA_GATES_PASSED=4 (Gate 5 skipped: cleanroom)"
}
