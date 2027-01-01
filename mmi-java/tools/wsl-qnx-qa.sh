#!/bin/sh
# End-to-End QNX 6.3.2 Mock Filesystem QA Harness (Tests A-F) for Clean V5 Build.
# Executes the UNMODIFIED SD1/run.sh, ds1-lsd-wrapper.sh, ds1-ctl.sh, and SD2/run.sh
# against genuine stock HN+R_US_AU_K0942_3 /lsd/lsd.sh inside an isolated temp sandbox.

set -eu
SD1_DIR="$1"
SD2_DIR="$2"
STOCK_LSD="$3"

WORK="$(mktemp -d /tmp/a8d4_qnx_qa.XXXXXX)"
trap 'rm -rf "$WORK"' EXIT

STOCK_MD5="$(md5sum "$STOCK_LSD" | awk '{print $1}')"
echo "[QA-WSL] Stock K0942_3 lsd.sh MD5=${STOCK_MD5}"

init_mock_car() {
    ROOT="${WORK}/car"
    rm -rf "$ROOT"
    mkdir -p \
        "${ROOT}/bin" \
        "${ROOT}/lsd/images/HMISystemD4" \
        "${ROOT}/lsd/images/HMICarD4" \
        "${ROOT}/lsd/images/AppNavi" \
        "${ROOT}/efs-system/engdefs" \
        "${ROOT}/efs-system/etc/splashscreens" \
        "${ROOT}/efs-persist" \
        "${ROOT}/mediadisk" \
        "${ROOT}/tmp" \
        "${ROOT}/sd1" \
        "${ROOT}/sd2"

    cp -R "${SD1_DIR}/." "${ROOT}/sd1/"
    cp -R "${SD2_DIR}/." "${ROOT}/sd2/"
    cp "$STOCK_LSD" "${ROOT}/lsd/lsd.sh"
    cp "$STOCK_LSD" "${ROOT}/lsd/lsd_production.sh"
    chmod 755 "${ROOT}/lsd/lsd.sh" "${ROOT}/lsd/lsd_production.sh"

    echo "stock_app_navi" > "${ROOT}/lsd/images/AppNavi/logo_map.png"
    echo "stock_car_68155" > "${ROOT}/lsd/images/HMICarD4/68155.png"
    echo "stock_car_other" > "${ROOT}/lsd/images/HMICarD4/68156.png"
    echo "stock_splash_a8" > "${ROOT}/efs-system/etc/splashscreens/startup-A8.png"
    for _img in 8089.png 8094.png 8099.png 8104.png 9088.png 9089.png 9090.png; do
        echo "stock_${_img}" > "${ROOT}/lsd/images/HMISystemD4/${_img}"
    done

    # Mock QNX utilities on PATH
    cat > "${ROOT}/bin/waitfor" <<'EOF'
#!/bin/sh
[ -e "$1" ]
EOF
    cat > "${ROOT}/bin/mount" <<'EOF'
#!/bin/sh
exit 0
EOF
    cat > "${ROOT}/bin/renice" <<'EOF'
#!/bin/sh
exit 0
EOF
    cat > "${ROOT}/bin/pidin" <<'EOF'
#!/bin/sh
exit 0
EOF
    cat > "${ROOT}/bin/sync" <<'EOF'
#!/bin/sh
exit 0
EOF
    cat > "${ROOT}/bin/j9" <<'EOF'
#!/bin/sh
echo "J9_ARGS: $*" >> "${DS1_MOCK_J9_LOG}"
if [ "${DS1_MOCK_WRITE_OK:-0}" = "1" ]; then
    for _a in "$@"; do
        case "$_a" in
            -Dds1.alivefile=*)
                _af="${_a#-Dds1.alivefile=}"
                mkdir -p "$(dirname "$_af")"
                echo "ok" > "$_af"
                ;;
        esac
    done
fi
EOF
    chmod 755 "${ROOT}/bin/"*

    export PATH="${ROOT}/bin:${PATH}"
    export DS1_LSD_DIR="${ROOT}/lsd"
    export DS1_MOD_ROOT="${ROOT}/mediadisk/ds1gauges"
    export DS1_STATE_DIR="${ROOT}/efs-persist/ds1gauges"
    export DS1_HDD_MOUNT="${ROOT}/mediadisk"
    export DS1_PERSIST_MOUNT="${ROOT}/efs-persist"
    export DS1_FLASH_MOUNT="${ROOT}/efs-system"
    export DS1_ENGDEFS="${ROOT}/efs-system/engdefs"
    export DS1_TMP="${ROOT}/tmp"
    export DS1_KSH="/bin/sh"
    export DS1_DISK_WAIT="1"
    export DS1_START_HOLD="0"
    export DS1_HOLD="0"
    export DS1_MOCK_J9_LOG="${ROOT}/tmp/j9-calls.log"
    export DS1_MOCK_WRITE_OK="0"
    export MUVER="MMI3GP"
    export SWTRAIN="HN+R_US_AU_K0942_3"
    export DS1_SWTRAIN_FILE="${ROOT}/tmp/sw_trainname.txt"
    echo "HN+R_US_AU_K0942_3" > "${DS1_SWTRAIN_FILE}"

    # Install showScreen spy script outside payload/manifest.txt to assert display sequence & zero-op behavior
    cat > "${ROOT}/sd1/bin/showScreen" <<'EOF'
#!/bin/sh
echo "CALLED $*" >> "${DS1_TMP}/showscreen-calls.log"
exit 0
EOF
    chmod 755 "${ROOT}/sd1/bin/showScreen"
    cp "${ROOT}/sd1/bin/showScreen" "${ROOT}/sd2/bin/showScreen"
    rm -f "${DS1_TMP}/showscreen-calls.log"
}

run_wrapper_boot() {
    rm -f "$DS1_MOCK_J9_LOG"
    /bin/sh "${DS1_LSD_DIR}/lsd.sh"
    sleep 0.15
}

fail_qa() {
    echo "QA_WSL_FAILED: $*"
    [ -f "${ROOT}/sd1/install-log.txt" ] && { echo "--- install-log.txt ---"; cat "${ROOT}/sd1/install-log.txt"; }
    [ -f "${ROOT}/sd2/rescue-log.txt" ] && { echo "--- rescue-log.txt ---"; cat "${ROOT}/sd2/rescue-log.txt"; }
    exit 1
}

# --- TEST A: Fresh stock K0942_3 install + launch verification ---
echo "[QA-WSL] Running Test A: Fresh Stock Install..."
init_mock_car
SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test A run.sh failed"

[ -f "${DS1_TMP}/showscreen-calls.log" ] || fail_qa "Test A missing showscreen-calls.log"
[ "$(wc -l < "${DS1_TMP}/showscreen-calls.log" | tr -d ' ')" = "2" ] || fail_qa "Test A expected exactly 2 showScreen calls (step1.png then step2.png)"
sed -n '1p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 0 .*/lib/step1\.png$" || fail_qa "Test A call 1 was not step1.png"
sed -n '2p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 0 .*/lib/step2\.png$" || fail_qa "Test A call 2 was not step2.png"

[ -f "${DS1_LSD_DIR}/lsd.sh.factory" ] || fail_qa "Test A factory backup missing"
FMD5="$(md5sum "${DS1_LSD_DIR}/lsd.sh.factory" | awk '{print $1}')"
[ "$FMD5" = "$STOCK_MD5" ] || fail_qa "Test A lsd.sh.factory MD5 mismatch (${FMD5} vs ${STOCK_MD5})"
grep -q "DS1-GAUGES-WRAPPER" "${DS1_LSD_DIR}/lsd.sh" || fail_qa "Test A lsd.sh not wrapper"
[ -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test A ds1gauges.on missing"
[ "$(cat "${DS1_MOD_ROOT}/active-images/.complete")" = "ds1gauges" ] || fail_qa "Test A .complete bad"
# Verify 9088..9090 point to custom icons while 8089..8104 point to stock
[ -L "${DS1_MOD_ROOT}/active-images/HMISystemD4/9088.png" ] || fail_qa "Test A 9088 symlink missing"
! grep -q "stock_" "${DS1_MOD_ROOT}/active-images/HMISystemD4/9088.png" || fail_qa "Test A 9088 points to stock instead of custom"
grep -q "stock_8089" "${DS1_MOD_ROOT}/active-images/HMISystemD4/8089.png" || fail_qa "Test A 8089 does not point to stock"
[ -L "${DS1_MOD_ROOT}/active-images/a8d4" ] || fail_qa "Test A a8d4 asset symlink missing"

DS1_MOCK_WRITE_OK=1
run_wrapper_boot
grep -q "${DS1_MOD_ROOT}/ds1-gauges.jar" "$DS1_MOCK_J9_LOG" || fail_qa "Test A j9 missing ds1-gauges.jar on bootclasspath"
grep -q "DImageRoot=${DS1_MOD_ROOT}/active-images" "$DS1_MOCK_J9_LOG" || fail_qa "Test A j9 missing active-images ImageRoot"
grep -q "Dds1.alivefile=${DS1_STATE_DIR}/boot.ok" "$DS1_MOCK_J9_LOG" || fail_qa "Test A j9 missing alivefile"
grep -q "de.dreisoft.lsd.LSD" "$DS1_MOCK_J9_LOG" || fail_qa "Test A j9 missing modular LSD entry"
[ -s "${DS1_STATE_DIR}/boot.ok" ] || fail_qa "Test A boot.ok not written"
echo "[QA-WSL] PASS Test A"

# --- TEST B: Safe migration from user's prior legacy install on car ---
echo "[QA-WSL] Running Test B: Migration from existing prior car setup..."
init_mock_car
echo "#!/bin/ksh
# LEGACY-WRAPPER v4" > "${DS1_LSD_DIR}/lsd.sh"
cp "$STOCK_LSD" "${DS1_LSD_DIR}/lsd.sh.factory"
echo "on" > "${DS1_LSD_DIR}/legacy.on"
mkdir -p "${ROOT}/efs-persist/legacy_prev"
echo "tireCircFactor=1.015" > "${ROOT}/efs-persist/legacy_prev/ds1_a8.conf"
echo "script act-apply.sh" > "${DS1_ENGDEFS}/LegacyMenu.esd"

DS1_START_HOLD=1 DS1_HOLD=1 SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test B run.sh migration failed"
[ -f "${DS1_TMP}/showscreen-calls.log" ] || fail_qa "Test B missing showscreen-calls.log"
sed -n '1p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 1 .*/lib/step1\.png$" || fail_qa "Test B call 1 was not timed step1.png (-t 1)"
sed -n '2p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 1 .*/lib/step2\.png$" || fail_qa "Test B call 2 was not timed step2.png (-t 1)"
FMD5_B="$(md5sum "${DS1_LSD_DIR}/lsd.sh.factory" | awk '{print $1}')"
[ "$FMD5_B" = "$STOCK_MD5" ] || fail_qa "Test B overwrote genuine lsd.sh.factory!"
[ ! -f "${DS1_LSD_DIR}/legacy.on" ] || fail_qa "Test B failed to clean obsolete .on flag"
[ ! -f "${DS1_ENGDEFS}/LegacyMenu.esd" ] || fail_qa "Test B failed to clean obsolete menu .esd"
[ -f "${DS1_ENGDEFS}/DS1Gauges.esd" ] || fail_qa "Test B missing DS1Gauges.esd"
grep -q "tireCircFactor=1.015" "${DS1_STATE_DIR}/ds1_a8.conf" || fail_qa "Test B failed to migrate ds1_a8.conf!"
[ -f "${ROOT}/sd1/factory-lsd.sh.bak" ] || fail_qa "Test B did not write SD factory backup"
echo "[QA-WSL] PASS Test B"

# --- TEST C: 2-Strike Safe-Start Automatic Rollback ---
echo "[QA-WSL] Running Test C: 2-Strike Safe-Start Automatic Rollback..."
DS1_MOCK_WRITE_OK=0
rm -f "${DS1_STATE_DIR}/boot.marker" "${DS1_STATE_DIR}/boot.fails" "${DS1_STATE_DIR}/boot.ok" "${DS1_STATE_DIR}/suspended"
# Boot 1: modded runs, no boot.ok written
run_wrapper_boot
grep -q "de.dreisoft.lsd.LSD" "$DS1_MOCK_J9_LOG" || fail_qa "Test C Boot 1 did not attempt modded launch"
# Boot 2: strike 1 detected -> j9-boot.log capture + retry modded
run_wrapper_boot
grep -q "de.dreisoft.lsd.LSD" "$DS1_MOCK_J9_LOG" || fail_qa "Test C Boot 2 did not attempt strike-2 modded launch"
[ "$(cat "${DS1_STATE_DIR}/boot.fails")" = "1" ] || fail_qa "Test C Boot 2 expected boot.fails=1"
# Boot 3: strike 2 detected -> auto-suspends & falls back to genuine stock factory lsd.sh!
run_wrapper_boot
[ -f "${DS1_STATE_DIR}/suspended" ] || fail_qa "Test C Boot 3 did not create suspended flag"
grep -q -- "-jxe /lsd/lsd.jxe" "$DS1_MOCK_J9_LOG" || fail_qa "Test C Boot 3 did not fall back to stock -jxe /lsd/lsd.jxe!"
if grep -q "ds1-gauges.jar" "$DS1_MOCK_J9_LOG"; then fail_qa "Test C Boot 3 leaked modded jar into stock fallback"; fi
# Boot 4: suspended flag -> instant stock factory
run_wrapper_boot
grep -q -- "-jxe /lsd/lsd.jxe" "$DS1_MOCK_J9_LOG" || fail_qa "Test C Boot 4 did not stay on stock fallback"
echo "[QA-WSL] PASS Test C"

# --- TEST D: Missing JAR & Incomplete active-images Fail-Closed Fallback ---
echo "[QA-WSL] Running Test D: Missing JAR & Incomplete Image Tree Fail-Closed..."
rm -f "${DS1_STATE_DIR}/suspended" "${DS1_STATE_DIR}/boot.fails" "${DS1_STATE_DIR}/boot.marker"
DS1_MOCK_WRITE_OK=1
# Missing .complete
rm -f "${DS1_MOD_ROOT}/active-images/.complete"
run_wrapper_boot
grep -q -- "-jxe /lsd/lsd.jxe" "$DS1_MOCK_J9_LOG" || fail_qa "Test D.1 incomplete images did not fall back to stock"
echo "ds1gauges" > "${DS1_MOD_ROOT}/active-images/.complete"
# Missing JAR
mv "${DS1_MOD_ROOT}/ds1-gauges.jar" "${DS1_MOD_ROOT}/ds1-gauges.jar.hide"
run_wrapper_boot
grep -q -- "-jxe /lsd/lsd.jxe" "$DS1_MOCK_J9_LOG" || fail_qa "Test D.2 missing jar did not fall back to stock"
mv "${DS1_MOD_ROOT}/ds1-gauges.jar.hide" "${DS1_MOD_ROOT}/ds1-gauges.jar"
echo "[QA-WSL] PASS Test D"

# --- TEST E: Corrupt SD Payload Manifest Fail-Closed Abort ---
echo "[QA-WSL] Running Test E: Corrupt SD Card Fail-Closed Abort..."
init_mock_car
ORIG_LIVE_MD5="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
printf "X" >> "${ROOT}/sd1/payload/ds1gauges/ds1-gauges.jar"
if SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test E should have failed on corrupt SD JAR!"
fi
AFTER_LIVE_MD5="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
[ "$ORIG_LIVE_MD5" = "$AFTER_LIVE_MD5" ] || fail_qa "Test E modified /lsd/lsd.sh despite damaged SD card!"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test E set ds1gauges.on on failed install!"
grep -q -- "/lib/failed\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test E did not display failed.png"
if grep -q -- "/lib/step1\.png$" "${DS1_TMP}/showscreen-calls.log"; then fail_qa "Test E displayed step1.png on corrupt SD card!"; fi
echo "[QA-WSL] PASS Test E"

# --- TEST F: Standalone SD2 Rescue Rollback ---
echo "[QA-WSL] Running Test F: Standalone SD2 Rescue Rollback..."
init_mock_car
SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test F setup install failed"
rm -f "${DS1_TMP}/showscreen-calls.log"
SDPATH="${ROOT}/sd2" /bin/sh "${ROOT}/sd2/run.sh" "${ROOT}/sd2" || fail_qa "Test F SD2 rescue failed"
grep -q -- "-t 0 .*/lib/step2\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test F SD2 rescue did not display step2.png"
grep -q "RESCUE_SUCCESS=1" "${ROOT}/sd2/rescue-log.txt" || fail_qa "Test F missing RESCUE_SUCCESS=1"
RESCUED_MD5="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
[ "$RESCUED_MD5" = "$STOCK_MD5" ] || fail_qa "Test F rescued lsd.sh MD5 (${RESCUED_MD5}) != stock (${STOCK_MD5})"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test F ds1gauges.on still present after rescue"
[ ! -f "${DS1_ENGDEFS}/DS1Gauges.esd" ] || fail_qa "Test F DS1Gauges.esd still present after rescue"
echo "[QA-WSL] PASS Test F"

# --- TEST G: Idempotent Re-Insert (zero flash/HDD writes, zero showScreen hold) ---
echo "[QA-WSL] Running Test G: Idempotent Re-Insert..."
init_mock_car
SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test G initial install failed"
JAR_STAT_BEFORE="$(stat -c '%i:%Y:%s' "${DS1_MOD_ROOT}/ds1-gauges.jar")"
LSD_STAT_BEFORE="$(stat -c '%i:%Y:%s' "${DS1_LSD_DIR}/lsd.sh")"
# Clear spy log from initial install (bin/showScreen spy is already installed by init_mock_car) to prove ZERO calls on no-op re-insert
rm -f "${DS1_TMP}/showscreen-calls.log"
: > "${ROOT}/sd1/install-log.txt"

SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test G re-insert failed"
grep -q "already installed - nothing done" "${ROOT}/sd1/install-log.txt" || fail_qa "Test G did not take idempotent no-op path"
JAR_STAT_AFTER="$(stat -c '%i:%Y:%s' "${DS1_MOD_ROOT}/ds1-gauges.jar")"
LSD_STAT_AFTER="$(stat -c '%i:%Y:%s' "${DS1_LSD_DIR}/lsd.sh")"
[ "$JAR_STAT_BEFORE" = "$JAR_STAT_AFTER" ] || fail_qa "Test G touched ds1-gauges.jar on idempotent re-insert (${JAR_STAT_BEFORE} vs ${JAR_STAT_AFTER})"
[ "$LSD_STAT_BEFORE" = "$LSD_STAT_AFTER" ] || fail_qa "Test G touched lsd.sh on idempotent re-insert (${LSD_STAT_BEFORE} vs ${LSD_STAT_AFTER})"
[ ! -e "${DS1_TMP}/showscreen-calls.log" ] || fail_qa "Test G invoked showScreen on already-installed no-op!"
echo "[QA-WSL] PASS Test G"

# --- TEST H: Green Menu DS1Gauges.esd & act-*.sh Integrity ---
echo "[QA-WSL] Running Test H: Green Menu .esd & act-*.sh Integrity..."
[ -s "${DS1_ENGDEFS}/DS1Gauges.esd" ] || fail_qa "Test H DS1Gauges.esd missing"
grep -q "^screen  *ds1gauges  *Main" "${DS1_ENGDEFS}/DS1Gauges.esd" || fail_qa "Test H DS1Gauges.esd missing 'screen ds1gauges Main'"
_esd_count=0
while IFS= read -r _line; do
    case "$_line" in
        *value*sys*0x0100*\"*\")
            _spath="${_line#*\"}"
            _spath="${_spath%%\"*}"
            case "$_spath" in
                ""|*" "*) fail_qa "Test H invalid script path with arguments/spaces in .esd: ${_spath}" ;;
            esac
            _mapped="${DS1_MOD_ROOT}${_spath#/mnt/mediadisk/ds1gauges}"
            [ -f "$_mapped" ] || fail_qa "Test H .esd script missing: ${_mapped}"
            [ -x "$_mapped" ] || fail_qa "Test H .esd script not executable: ${_mapped}"
            _esd_count=$((_esd_count + 1))
            ;;
    esac
done < "${DS1_ENGDEFS}/DS1Gauges.esd"
[ "$_esd_count" -ge 6 ] || fail_qa "Test H expected >=6 act-*.sh entries in DS1Gauges.esd, got ${_esd_count}"
_st_out="$(/bin/sh "${DS1_MOD_ROOT}/bin/act-status.sh")" || fail_qa "Test H act-status.sh failed"
echo "$_st_out" | grep -q "Flag: ENABLED" || fail_qa "Test H act-status.sh missing ENABLED"
echo "$_st_out" | grep -q "lsd.sh: DS1-GAUGES-WRAPPER" || fail_qa "Test H act-status.sh missing DS1-GAUGES-WRAPPER"
echo "[QA-WSL] PASS Test H (${_esd_count} .esd scripts verified)"

# --- TEST I: Wrong Hardware / Vehicle / Region Fails Closed With wrong_hw.png ---
echo "[QA-WSL] Running Test I: Wrong Hardware / Vehicle / Region Checks..."
init_mock_car
ORIG_LSD_MD5_I="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
if MUVER="MMI3GH" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test I.1 should reject MUVER=MMI3GH"
fi
grep -q -- "/lib/wrong_hw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test I.1 did not show wrong_hw.png"
if grep -q -- "/lib/step1\.png$" "${DS1_TMP}/showscreen-calls.log"; then fail_qa "Test I.1 showed step1.png"; fi
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')" = "$ORIG_LSD_MD5_I" ] || fail_qa "Test I.1 modified lsd.sh!"

init_mock_car
rm -f "${DS1_LSD_DIR}/images/HMISystemD4/9088.png"
if SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test I.2 should reject non-D4 missing HMISystemD4/9088.png"
fi
grep -q -- "/lib/wrong_hw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test I.2 did not show wrong_hw.png"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test I.2 created ds1gauges.on!"

init_mock_car
echo "HN+R_JP_AU_K0942_3" > "${DS1_SWTRAIN_FILE}"
if SWTRAIN="HN+R_JP_AU_K0942_3" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test I.3 should reject unsupported region train HN+R_JP_AU_K0942_3"
fi
grep -q -- "/lib/wrong_hw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test I.3 did not show wrong_hw.png"
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')" = "$ORIG_LSD_MD5_I" ] || fail_qa "Test I.3 modified lsd.sh!"
echo "[QA-WSL] PASS Test I"

# --- TEST J: Older / Unaudited US & EU MMI 3G+ Firmware Fails Closed With wrong_fw.png ---
echo "[QA-WSL] Running Test J: Older / Unaudited Firmware Checks..."
init_mock_car
ORIG_LSD_MD5_J="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
echo "HN+R_US_AU_P0715" > "${DS1_SWTRAIN_FILE}"
if SWTRAIN="HN+R_US_AU_P0715" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test J.1 should reject older firmware HN+R_US_AU_P0715"
fi
grep -q -- "/lib/wrong_fw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test J.1 did not show wrong_fw.png"
if grep -q -- "/lib/step1\.png$" "${DS1_TMP}/showscreen-calls.log"; then fail_qa "Test J.1 showed step1.png"; fi
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')" = "$ORIG_LSD_MD5_J" ] || fail_qa "Test J.1 modified lsd.sh!"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test J.1 created ds1gauges.on!"

init_mock_car
ORIG_LSD_MD5_J2="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
echo "HN+R_EU_AU_K0900" > "${DS1_SWTRAIN_FILE}"
if SWTRAIN="HN+R_EU_AU_K0900" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test J.2 should reject older EU firmware HN+R_EU_AU_K0900"
fi
grep -q -- "/lib/wrong_fw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test J.2 did not show wrong_fw.png"
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')" = "$ORIG_LSD_MD5_J2" ] || fail_qa "Test J.2 modified lsd.sh!"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test J.2 created ds1gauges.on!"

init_mock_car
ORIG_LSD_MD5_J3="$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')"
echo "HN+R_EU_AU_P1001" > "${DS1_SWTRAIN_FILE}"
if SWTRAIN="HN+R_EU_AU_P1001" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test J.3 should reject unaudited EU firmware HN+R_EU_AU_P1001"
fi
grep -q -- "/lib/wrong_fw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test J.3 did not show wrong_fw.png"
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh" | awk '{print $1}')" = "$ORIG_LSD_MD5_J3" ] || fail_qa "Test J.3 modified lsd.sh!"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test J.3 created ds1gauges.on!"

init_mock_car
echo "HN+R_EU_AU_K0942_3" > "${DS1_SWTRAIN_FILE}"
if SWTRAIN="HN+R_EU_AU_K0942_3" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test J.4 should reject non-_4 EU train HN+R_EU_AU_K0942_3"
fi
grep -q -- "/lib/wrong_fw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test J.4 did not show wrong_fw.png"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test J.4 created ds1gauges.on!"
echo "[QA-WSL] PASS Test J"

# --- TEST K: SWTRAIN Unavailable Fallback CRC (K0942_3 Passes, Mismatched CRC Fails With wrong_fw.png) ---
echo "[QA-WSL] Running Test K: SWTRAIN Unavailable CRC Fallback..."
init_mock_car
rm -f "${DS1_SWTRAIN_FILE}"
SWTRAIN="n/a" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test K.1 stock K0942_3 CRC fallback should succeed when SWTRAIN=n/a"
sed -n '2p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 0 .*/lib/step2\.png$" || fail_qa "Test K.1 did not complete install cleanly"

init_mock_car
rm -f "${DS1_SWTRAIN_FILE}"
echo "# older-d4-firmware-build" >> "${DS1_LSD_DIR}/lsd.sh"
echo "# older-d4-firmware-build" >> "${DS1_LSD_DIR}/lsd_production.sh"
if SWTRAIN="" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1"; then
    fail_qa "Test K.2 should reject empty SWTRAIN with non-K0942_3 factory CRC"
fi
grep -q -- "/lib/wrong_fw\.png$" "${DS1_TMP}/showscreen-calls.log" || fail_qa "Test K.2 did not show wrong_fw.png"
[ ! -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test K.2 created ds1gauges.on!"
echo "[QA-WSL] PASS Test K"

# --- TEST L: Legacy Visual Cleanup & Factory Splash Rollback ---
echo "[QA-WSL] Running Test L: Legacy Visual Cleanup & Factory Splash Rollback..."
init_mock_car
STOCK_SPLASH_MD5="$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup-A8.png" | awk '{print $1}')"
echo "stock_splash_s6" > "${ROOT}/efs-system/etc/splashscreens/startup-S6.png"
echo "stock_splash_gen" > "${ROOT}/efs-system/etc/splashscreens/startup_generic.png"
STOCK_S6_MD5="$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup-S6.png" | awk '{print $1}')"
STOCK_GEN_MD5="$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup_generic.png" | awk '{print $1}')"
mkdir -p "${DS1_MOD_ROOT}/custom-visuals" "${DS1_MOD_ROOT}/images/a8d4/carbuilder" "${DS1_STATE_DIR}/factory-splash"
echo "custom_car_68155" > "${DS1_MOD_ROOT}/custom-visuals/68155.png"
echo "legacy_pack_asset" > "${DS1_MOD_ROOT}/images/a8d4/carbuilder/dummy.png"
cp "${ROOT}/efs-system/etc/splashscreens/startup-A8.png" "${DS1_STATE_DIR}/factory-splash/startup-A8.png"
cp "${ROOT}/efs-system/etc/splashscreens/startup-S6.png" "${DS1_STATE_DIR}/factory-splash/startup-S6.png"
cp "${ROOT}/efs-system/etc/splashscreens/startup_generic.png" "${DS1_STATE_DIR}/factory-splash/startup_generic.png"
echo "custom_splash_a8" > "${ROOT}/efs-system/etc/splashscreens/startup-A8.png"
echo "custom_splash_s6" > "${ROOT}/efs-system/etc/splashscreens/startup-S6.png"
echo "custom_splash_gen" > "${ROOT}/efs-system/etc/splashscreens/startup_generic.png"
SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test L setup install failed"
[ ! -d "${DS1_MOD_ROOT}/custom-visuals" ] || fail_qa "Test L apply did not remove legacy custom-visuals/"
[ ! -d "${DS1_MOD_ROOT}/images/a8d4/carbuilder" ] || fail_qa "Test L apply did not remove legacy carbuilder/"
[ -L "${DS1_MOD_ROOT}/active-images/HMICarD4" ] || fail_qa "Test L active-images/HMICarD4 is not a stock symlink"
[ "$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup-A8.png" | awk '{print $1}')" = "$STOCK_SPLASH_MD5" ] || fail_qa "Test L apply did not restore startup-A8.png"
[ "$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup-S6.png" | awk '{print $1}')" = "$STOCK_S6_MD5" ] || fail_qa "Test L apply did not restore startup-S6.png"
[ "$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup_generic.png" | awk '{print $1}')" = "$STOCK_GEN_MD5" ] || fail_qa "Test L apply did not restore startup_generic.png"
# Simulate flashed custom splash -> restore via ds1-ctl factory-restore
echo "custom_splash_a8_fr" > "${ROOT}/efs-system/etc/splashscreens/startup-A8.png"
/bin/sh "${DS1_MOD_ROOT}/bin/ds1-ctl.sh" factory-restore || fail_qa "Test L factory-restore failed"
[ "$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup-A8.png" | awk '{print $1}')" = "$STOCK_SPLASH_MD5" ] || fail_qa "Test L ds1-ctl factory-restore did not restore startup-A8.png"
# Simulate flashed custom splash -> restore via standalone SD2 rescue
echo "custom_splash_a8_2" > "${ROOT}/efs-system/etc/splashscreens/startup-A8.png"
SDPATH="${ROOT}/sd2" /bin/sh "${ROOT}/sd2/run.sh" "${ROOT}/sd2" || fail_qa "Test L SD2 rescue failed"
[ "$(md5sum "${ROOT}/efs-system/etc/splashscreens/startup-A8.png" | awk '{print $1}')" = "$STOCK_SPLASH_MD5" ] || fail_qa "Test L SD2 rescue did not restore startup-A8.png"
echo "[QA-WSL] PASS Test L"

# --- TEST M: V6.53 Internal Memory Caps & Hardening (S1, S2, S4, S5) ---
echo "[QA-WSL] Running Test M: V6.53 Internal Memory Caps & Hardening..."
init_mock_car
# Seed legacy V6.0-V6.19 internal data folders + unrelated s8mod file (must stay untouched!)
mkdir -p "${DS1_MOD_ROOT}/logs" "${DS1_MOD_ROOT}/.staging" "${DS1_MOD_ROOT}/ds1_tools/dyno_runs" "${DS1_PERSIST_MOUNT}/s8mod"
echo "time,rpm" > "${DS1_MOD_ROOT}/logs/old_pull.csv"
echo "partial_seg" > "${DS1_MOD_ROOT}/.staging/.ds1_seg_0.tmp"
echo "peakHp=550" > "${DS1_MOD_ROOT}/ds1_tools/dyno_runs/old.dyno"
echo "unrelated_keep" > "${DS1_PERSIST_MOUNT}/s8mod/keep.txt"
OLD_CSV_MD5="$(md5sum "${DS1_MOD_ROOT}/logs/old_pull.csv" | awk '{print $1}')"
OLD_DYNO_MD5="$(md5sum "${DS1_MOD_ROOT}/ds1_tools/dyno_runs/old.dyno" | awk '{print $1}')"
SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test M run.sh failed"
# S2: wrapper must NOT remount /mnt/mediadisk in boot loop
if grep -q '^for _rw in.*mediadisk' "${DS1_LSD_DIR}/lsd.sh"; then
    fail_qa "Test M wrapper still remounts /mnt/mediadisk RW at boot!"
fi
# S4: legacy files rescued to SD with matching CRC, internal dirs purged, unrelated s8mod untouched
[ -f "${ROOT}/sd1/DS1_logs/old_pull.csv" ] || fail_qa "Test M did not rescue old_pull.csv to SD1"
[ "$(md5sum "${ROOT}/sd1/DS1_logs/old_pull.csv" | awk '{print $1}')" = "$OLD_CSV_MD5" ] || fail_qa "Test M rescued old_pull.csv MD5 mismatch"
[ -f "${ROOT}/sd1/ds1_tools/dyno_runs/old.dyno" ] || fail_qa "Test M did not rescue old.dyno to SD1"
[ "$(md5sum "${ROOT}/sd1/ds1_tools/dyno_runs/old.dyno" | awk '{print $1}')" = "$OLD_DYNO_MD5" ] || fail_qa "Test M rescued old.dyno MD5 mismatch"
[ ! -d "${DS1_MOD_ROOT}/logs" ] || fail_qa "Test M did not purge empty legacy logs dir"
[ ! -d "${DS1_MOD_ROOT}/.staging" ] || fail_qa "Test M did not purge legacy .staging dir"
[ ! -d "${DS1_MOD_ROOT}/ds1_tools" ] || fail_qa "Test M did not purge empty legacy ds1_tools dir"
[ "$(cat "${DS1_PERSIST_MOUNT}/s8mod/keep.txt")" = "unrelated_keep" ] || fail_qa "Test M touched unrelated s8mod/keep.txt!"
# S5: ds1gauges.log rotates to .old once > 32768 bytes
awk 'BEGIN { for (i = 0; i < 1100; i++) print "0123456789012345678901234567890" }' > "${DS1_STATE_DIR}/ds1gauges.log"
DS1_MOCK_WRITE_OK=1
run_wrapper_boot
[ -s "${DS1_STATE_DIR}/ds1gauges.log.old" ] || fail_qa "Test M did not rotate oversized ds1gauges.log to .old"
_new_log_sz="$(wc -c < "${DS1_STATE_DIR}/ds1gauges.log" | tr -d ' ')"
[ "$_new_log_sz" -lt 1024 ] || fail_qa "Test M rotated ds1gauges.log still large (${_new_log_sz} B)"
# S1: strike-2 boot passes -Dds1.j9log= and uses append >>; reset-safe-start preserves; healthy boot cleans up
DS1_MOCK_WRITE_OK=0
rm -f "${DS1_STATE_DIR}/boot.marker" "${DS1_STATE_DIR}/boot.fails" "${DS1_STATE_DIR}/boot.ok" "${DS1_STATE_DIR}/suspended"
run_wrapper_boot
run_wrapper_boot
grep -q "Dds1.j9log=${DS1_STATE_DIR}/j9-boot.log" "$DS1_MOCK_J9_LOG" || fail_qa "Test M strike-2 missing -Dds1.j9log"
grep -q ">>${DS1_STATE_DIR}/j9-boot.log" "${DS1_TMP}/ds1-lsd-launch.sh" || fail_qa "Test M strike-2 launch script missing append >> redirect"
echo "strike2_trace" >> "${DS1_STATE_DIR}/j9-boot.log"
/bin/sh "${DS1_MOD_ROOT}/bin/ds1-ctl.sh" reset-safe-start || fail_qa "Test M reset-safe-start failed"
[ -s "${DS1_STATE_DIR}/j9-boot.log" ] || fail_qa "Test M reset-safe-start prematurely deleted j9-boot.log!"
# Now simulate healthy boot confirming boot.ok, followed by next boot cleaning up j9-boot.log & last-launch-lsd.sh
DS1_MOCK_WRITE_OK=1
run_wrapper_boot
run_wrapper_boot
[ ! -e "${DS1_STATE_DIR}/j9-boot.log" ] || fail_qa "Test M healthy boot did not remove j9-boot.log"
[ ! -e "${DS1_STATE_DIR}/last-launch-lsd.sh" ] || fail_qa "Test M healthy boot did not remove last-launch-lsd.sh"
echo "[QA-WSL] PASS Test M"

# --- TEST N: Verified EU/RoW HN+R_EU_AU_K0942_4 Install, Launch, Watchdog & Fallback CRC ---
echo "[QA-WSL] Running Test N: EU/RoW HN+R_EU_AU_K0942_4 Install & Fallback CRC..."
EU_LSD="${WORK}/eu_lsd.sh"
sed -e 's/## NAR server/## EU server/' -e 's/audi-online\.com/audi-online.de/' "$STOCK_LSD" > "$EU_LSD"
EU_CRC="$(set -- $(cksum "$EU_LSD"); echo "$1 $2")"
[ "$EU_CRC" = "3702683410 3682" ] || fail_qa "Test N synthesized EU lsd.sh CRC mismatch (${EU_CRC} != 3702683410 3682)"
EU_MD5="$(md5sum "$EU_LSD" | awk '{print $1}')"

# Test N.1: Full EU K0942_4 install + modded launch + missing .complete fallback to EU stock
init_mock_car
cp "$EU_LSD" "${DS1_LSD_DIR}/lsd.sh"
cp "$EU_LSD" "${DS1_LSD_DIR}/lsd_production.sh"
chmod 755 "${DS1_LSD_DIR}/lsd.sh" "${DS1_LSD_DIR}/lsd_production.sh"
echo "HN+R_EU_AU_K0942_4" > "${DS1_SWTRAIN_FILE}"
SWTRAIN="HN+R_EU_AU_K0942_4" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test N.1 EU K0942_4 install failed"
[ "$(wc -l < "${DS1_TMP}/showscreen-calls.log" | tr -d ' ')" = "2" ] || fail_qa "Test N.1 expected 2 showScreen calls"
sed -n '1p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 0 .*/lib/step1\.png$" || fail_qa "Test N.1 call 1 was not step1.png"
sed -n '2p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 0 .*/lib/step2\.png$" || fail_qa "Test N.1 call 2 was not step2.png"
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh.factory" | awk '{print $1}')" = "$EU_MD5" ] || fail_qa "Test N.1 lsd.sh.factory MD5 mismatch"
[ -f "${DS1_LSD_DIR}/ds1gauges.on" ] || fail_qa "Test N.1 ds1gauges.on missing"
DS1_MOCK_WRITE_OK=1
run_wrapper_boot
grep -q "de.dreisoft.lsd.LSD" "$DS1_MOCK_J9_LOG" || fail_qa "Test N.1 j9 missing modular LSD entry"
[ -s "${DS1_STATE_DIR}/boot.ok" ] || fail_qa "Test N.1 boot.ok not written"
rm -f "${DS1_MOD_ROOT}/active-images/.complete"
run_wrapper_boot
grep -q -- "-jxe /lsd/lsd.jxe" "$DS1_MOCK_J9_LOG" || fail_qa "Test N.1 missing .complete did not fall back to stock EU -jxe"
if grep -q "ds1-gauges.jar" "$DS1_MOCK_J9_LOG"; then fail_qa "Test N.1 leaked modded jar into EU stock fallback"; fi

# Test N.2: SWTRAIN unavailable fallback CRC passes for verified EU stock lsd.sh
init_mock_car
cp "$EU_LSD" "${DS1_LSD_DIR}/lsd.sh"
cp "$EU_LSD" "${DS1_LSD_DIR}/lsd_production.sh"
chmod 755 "${DS1_LSD_DIR}/lsd.sh" "${DS1_LSD_DIR}/lsd_production.sh"
rm -f "${DS1_SWTRAIN_FILE}"
SWTRAIN="n/a" SDPATH="${ROOT}/sd1" /bin/sh "${ROOT}/sd1/run.sh" "${ROOT}/sd1" || fail_qa "Test N.2 EU CRC fallback should succeed when SWTRAIN=n/a"
sed -n '2p' "${DS1_TMP}/showscreen-calls.log" | grep -q -- "-t 0 .*/lib/step2\.png$" || fail_qa "Test N.2 did not display step2.png"
[ "$(md5sum "${DS1_LSD_DIR}/lsd.sh.factory" | awk '{print $1}')" = "$EU_MD5" ] || fail_qa "Test N.2 lsd.sh.factory MD5 mismatch"
echo "[QA-WSL] PASS Test N"

echo "ALL_WSL_QNX_SAFETY_TESTS_PASSED=14"
