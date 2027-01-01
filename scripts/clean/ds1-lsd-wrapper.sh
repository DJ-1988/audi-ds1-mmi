#!/bin/ksh
# DS1-GAUGES-WRAPPER v1
# Installed as /lsd/lsd.sh. Genuine factory start-up file is kept beside it as /lsd/lsd.sh.factory.
#
# Fail-closed design for QNX 6.3.2 / MMI 3G+ K0942_3:
#   - Whenever anything is missing, unverified, disabled, or failed twice to confirm boot.ok,
#     immediately exec the untouched factory /lsd/lsd.sh.factory with zero changes.
#   - Plain ksh88 syntax, pure LF, zero bashisms.

MOD_ROOT="${DS1_MOD_ROOT:-/mnt/mediadisk/ds1gauges}"
STATE_DIR="${DS1_STATE_DIR:-/mnt/efs-persist/ds1gauges}"
LSD_DIR="${DS1_LSD_DIR:-/lsd}"
TMP_DIR="${DS1_TMP:-/tmp}"
KSH="${DS1_KSH:-/bin/ksh}"

JAR_FILE="${MOD_ROOT}/ds1-gauges.jar"
IMG_ROOT="${MOD_ROOT}/active-images"
LOG_FILE="${STATE_DIR}/ds1gauges.log"
MARKER_FILE="${STATE_DIR}/boot.marker"
FAILS_FILE="${STATE_DIR}/boot.fails"
ALIVE_FILE="${STATE_DIR}/boot.ok"
SUSPENDED_FILE="${STATE_DIR}/suspended"
START_STATE_FILE="${STATE_DIR}/start.state"
GEN_FILE="${TMP_DIR}/ds1-lsd-launch.sh"
FALLBACK_LOG="${TMP_DIR}/ds1-start-fallback.txt"

note() {
    [ -d "$STATE_DIR" ] || return 0
    _n_msg="$*"
    if [ -f "$LOG_FILE" ]; then
        set -- $(cksum "$LOG_FILE" 2>/dev/null)
        if [ -n "$2" ] && [ "$2" -gt 32768 ] 2>/dev/null; then
            mv -f "$LOG_FILE" "${LOG_FILE}.old" 2>/dev/null
        fi
    fi
    echo "[start] ${_n_msg}" >> "$LOG_FILE" 2>/dev/null
}

state() {
    [ -d "$STATE_DIR" ] && echo "$*" > "$START_STATE_FILE" 2>/dev/null
}

# Genuine Audi factory lsd.sh: non-empty, NOT any wrapper, contains j9 & lsd.jxe.
is_factory_file() {
    [ -s "$1" ] || return 1
    if grep "WRAPPER" "$1" >/dev/null 2>&1; then return 1; fi
    grep "lsd.jxe" "$1" >/dev/null 2>&1 || return 1
    grep "j9 " "$1" >/dev/null 2>&1 || return 1
    return 0
}

factory_file() {
    for _f in "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd_production.sh" "${STATE_DIR}/lsd.sh.factory.bak" "${MOD_ROOT}/factory-backup/lsd.sh"; do
        if is_factory_file "$_f"; then
            echo "$_f"
            return 0
        fi
    done
    return 1
}

run_factory() {
    _ff="$(factory_file)"
    if [ -n "$_ff" ]; then
        exec "$KSH" "$_ff"
    fi
    note "FATAL: no genuine factory start-up file found in ${LSD_DIR}"
    exit 1
}

# 1. Flash enable flag check (instant without waiting for HDD)
[ -f "${LSD_DIR}/ds1gauges.on" ] || run_factory

# 2. Safe-Start suspended flag on persist flash? Immediate factory boot without delay.
if [ -f "$SUSPENDED_FILE" ]; then
    state "DS1 Gauges suspended after failed starts. Re-apply from Green Menu or SD1 to retry."
    run_factory
fi

# 3. Wait briefly for HDD mount & ds1-gauges.jar
_disk_wait="${DS1_DISK_WAIT:-30}"
if [ ! -s "$JAR_FILE" ]; then
    waitfor "$JAR_FILE" "$_disk_wait" >/dev/null 2>&1
fi
if [ ! -s "$JAR_FILE" ]; then
    echo "[start] HDD not ready after ${_disk_wait}s (${JAR_FILE} missing) - factory start" >> "$FALLBACK_LOG" 2>/dev/null
    note "HDD not ready after ${_disk_wait}s (${JAR_FILE} missing) - factory start"
    run_factory
fi

# 4. Verify staged image tree is complete
STAMP=""
[ -f "${IMG_ROOT}/.complete" ] && STAMP="$(cat "${IMG_ROOT}/.complete" 2>/dev/null)"
if [ "$STAMP" != "ds1gauges" ]; then
    note "active-images incomplete (stamp '${STAMP}') - factory start"
    state "Image folder incomplete. Booted factory HMI."
    run_factory
fi

FACTORY="$(factory_file)"
if [ -z "$FACTORY" ]; then
    note "FATAL: no genuine factory script available"
    exit 1
fi

# 5. Safe-Start 2-Strike verification on /mnt/efs-persist/ds1gauges
_persist_mnt="${DS1_PERSIST_MOUNT:-/mnt/efs-persist}"
if [ ! -d "$_persist_mnt" ]; then
    waitfor "$_persist_mnt" 10 >/dev/null 2>&1
fi
# Re-check suspended flag AFTER persist partition becomes visible
if [ -f "$SUSPENDED_FILE" ]; then
    state "DS1 Gauges suspended after failed starts. Re-apply from Green Menu or SD1 to retry."
    run_factory
fi
[ -d "$STATE_DIR" ] || mkdir "$STATE_DIR" 2>/dev/null
_state_writable=no
if echo probe > "${STATE_DIR}/ds1.probe" 2>/dev/null; then
    rm -f "${STATE_DIR}/ds1.probe" 2>/dev/null
    _state_writable=yes
else
    mount -uw "$_persist_mnt" >/dev/null 2>&1 || mount -u "$_persist_mnt" >/dev/null 2>&1 || true
    [ -d "$STATE_DIR" ] || mkdir "$STATE_DIR" 2>/dev/null
    if echo probe > "${STATE_DIR}/ds1.probe" 2>/dev/null; then
        rm -f "${STATE_DIR}/ds1.probe" 2>/dev/null
        _state_writable=yes
    fi
fi
if [ "$_state_writable" != "yes" ]; then
    echo "[start] STATE_DIR (${STATE_DIR}) not writable - factory start" >> "$FALLBACK_LOG" 2>/dev/null
    run_factory
fi

FAILS=0
if [ -f "$MARKER_FILE" ]; then
    if [ -s "$ALIVE_FILE" ] && grep "ok" "$ALIVE_FILE" >/dev/null 2>&1; then
        rm -f "$FAILS_FILE" "${STATE_DIR}/j9-boot.log" "${STATE_DIR}/last-launch-lsd.sh" 2>/dev/null
    else
        [ -f "$FAILS_FILE" ] && FAILS="$(cat "$FAILS_FILE" 2>/dev/null)"
        case "$FAILS" in ''|*[!0-9]*) FAILS=0 ;; esac
        FAILS=$((FAILS + 1))
        echo "$FAILS" > "$FAILS_FILE" 2>/dev/null
        note "previous DS1 Gauges start did not confirm boot.ok (consecutive fails: ${FAILS})"
    fi
fi
if [ "$FAILS" -ge 2 ]; then
    echo "ds1gauges" > "$SUSPENDED_FILE" 2>/dev/null
    rm -f "$MARKER_FILE" "$FAILS_FILE" 2>/dev/null
    note "2 failed starts in a row - auto-suspended, booting factory HMI"
    state "Auto-suspended after 2 failed boots. Booted factory HMI."
    run_factory
fi

# 6. Build transient launch script in /tmp from untouched factory lsd.sh & verify every substitution
rm -f "$GEN_FILE" 2>/dev/null
sed -e "s|-DImageRoot=/lsd/images|-DImageRoot=${IMG_ROOT}|" \
    -e "s|^BOOTCLASSPATH=-Xbootclasspath\$|BOOTCLASSPATH=-Xbootclasspath:${JAR_FILE}|" \
    -e "s|^MODULAR=no\$|MODULAR=yes|" \
    "$FACTORY" > "$GEN_FILE" 2>/dev/null

GEN_OK=yes
[ -s "$GEN_FILE" ] || GEN_OK=no
grep "DImageRoot=${IMG_ROOT}\"" "$GEN_FILE" >/dev/null 2>&1 || GEN_OK=no
grep "^BOOTCLASSPATH=-Xbootclasspath:${JAR_FILE}\$" "$GEN_FILE" >/dev/null 2>&1 || GEN_OK=no
grep "^MODULAR=yes\$" "$GEN_FILE" >/dev/null 2>&1 || GEN_OK=no
if grep "DImageRoot=/lsd/images" "$GEN_FILE" >/dev/null 2>&1; then GEN_OK=no; fi
if [ "$GEN_OK" != "yes" ]; then
    rm -f "$GEN_FILE" 2>/dev/null
    note "generated launch script failed verification against ${FACTORY} - factory start"
    state "Unexpected factory lsd.sh layout. Booted factory HMI."
    run_factory
fi

# 7. Arm Safe-Start marker + capture strike-2 J9 boot log if retrying after failure
VMOPTIONS="-Dds1.alivefile=${ALIVE_FILE}"
export VMOPTIONS

rm -f "$ALIVE_FILE" 2>/dev/null
if [ -e "$ALIVE_FILE" ]; then
    note "could not clear previous boot.ok - factory start"
    run_factory
fi
echo "starting" > "$MARKER_FILE" 2>/dev/null

if [ "$FAILS" = "1" ] && [ -d "$STATE_DIR" ]; then
    note "strike-2 diagnostic capture enabled"
    rm -f "${STATE_DIR}/j9-boot.log" 2>/dev/null
    VMOPTIONS="${VMOPTIONS} -Dds1.j9log=${STATE_DIR}/j9-boot.log"
    export VMOPTIONS
    cp "$GEN_FILE" "${STATE_DIR}/last-launch-lsd.sh" 2>/dev/null
    _diag="${GEN_FILE}.diag"
    if sed -e "s|de.dreisoft.lsd.LSD &\$|de.dreisoft.lsd.LSD >>${STATE_DIR}/j9-boot.log 2>\\&1 \\&|" "$GEN_FILE" > "$_diag" 2>/dev/null \
        && grep "j9-boot.log" "$_diag" >/dev/null 2>&1; then
        mv "$_diag" "$GEN_FILE" 2>/dev/null
    else
        rm -f "$_diag" 2>/dev/null
    fi
fi

state "Started DS1 Gauges (boot strike=${FAILS})"
note "launching DS1 Gauges (strike=${FAILS})"

for _rw in "$_persist_mnt" /mnt/sdcard* /fs/sd*; do
    [ -d "$_rw" ] && { mount -uw "$_rw" >/dev/null 2>&1 || mount -u "$_rw" >/dev/null 2>&1 || true; }
done

exec "$KSH" "$GEN_FILE"
