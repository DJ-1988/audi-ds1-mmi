#!/bin/ksh
# A8 D4 MMI 3G+ Second-SD Rescue / Rollback Script (SD2)
# Restores factory /lsd/lsd.sh, disables s8mod overrides, logs to SD2/rescue-log.txt,
# and displays lib/step2.png once complete. QNX 6.3.2 pdksh compatible (pure LF).

SDPATH="${SDPATH:-$1}"
[ -z "$SDPATH" ] && exit 1
[ "$SDPATH" = "/" ] && exit 1
[ -d "$SDPATH" ] || exit 1

renice 54 -p $$ >/dev/null 2>&1

LSD_DIR="/lsd"
LSD_SH="${LSD_DIR}/lsd.sh"
MOD_ROOT="/mnt/mediadisk/s8mod"
STATE_DIR="/mnt/efs-persist/s8mod"
TMP_DIR="/tmp"
LOG="${SDPATH}/rescue-log.txt"

show_once_and_release() {
    [ -n "$1" ] || return 0
    if [ -f "${SDPATH}/bin/showScreen" ] && [ -f "${SDPATH}/lib/$1" ]; then
        if cp "${SDPATH}/bin/showScreen" "${TMP_DIR}/showScreen" 2>/dev/null && chmod +x "${TMP_DIR}/showScreen" 2>/dev/null; then
            "${TMP_DIR}/showScreen" "${SDPATH}/lib/$1" >/dev/null 2>&1 &
            _spid=$!
            sleep 5
            kill "$_spid" 2>/dev/null
            sleep 1
            kill -9 "$_spid" 2>/dev/null
        fi
    fi
}

echo "=== A8 D4 MMI Rescue Card Started ===" > "$LOG" 2>/dev/null

# Remount flash/persist read-write using Audi QNX mount utilities
mount -uw /mnt/efs-system >> "$LOG" 2>&1
mount -uw /mnt/efs-persist >> "$LOG" 2>&1
mount -uw / >> "$LOG" 2>&1

# Disable s8mod theme flag immediately
rm -f "${STATE_DIR}/enabled" "${MOD_ROOT}/enabled" 2>/dev/null
rm -f "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.ok" "${STATE_DIR}/suspended" 2>/dev/null

RESTORED=0
if [ -x "${MOD_ROOT}/bin/s8mod-ctl.sh" ]; then
    "${MOD_ROOT}/bin/s8mod-ctl.sh" factory-restore >> "$LOG" 2>&1 && RESTORED=1
fi

if [ "$RESTORED" -ne 1 ]; then
    SRC=""
    for _cand in \
        "/lsd/lsd.sh.s8bak" \
        "${STATE_DIR}/lsd.sh.factory" \
        "${MOD_ROOT}/factory-backup/lsd.sh" \
        "${SDPATH}/s8mod-factory-backup/lsd.sh"
    do
        if [ -s "$_cand" ]; then
            SRC="$_cand"
            break
        fi
    done

    if [ -n "$SRC" ]; then
        cp "$SRC" "${LSD_SH}.tmp" >> "$LOG" 2>&1 && chmod +x "${LSD_SH}.tmp" 2>/dev/null
        if [ -s "${LSD_SH}.tmp" ]; then
            mv -f "${LSD_SH}.tmp" "$LSD_SH" >> "$LOG" 2>&1 && RESTORED=1
            echo "Restored factory lsd.sh from $SRC" >> "$LOG" 2>&1
        fi
    fi
fi

# Remove custom engineering menu page if present
rm -f "/mnt/efs-system/engdefs/S8Mod.esd" 2>/dev/null
sync

if [ "$RESTORED" -eq 1 ]; then
    echo "RESCUE_SUCCESS=1" >> "$LOG" 2>&1
    show_once_and_release "step2.png"
else
    echo "RESCUE_FAILED=1" >> "$LOG" 2>&1
    show_once_and_release "failed.png"
fi

exit 0
