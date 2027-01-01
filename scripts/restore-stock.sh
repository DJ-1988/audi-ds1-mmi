#!/bin/ksh
# A8 D4 (HN+R_US_AU_K0942_3) Second-SD Rescue & Stock Restore Script (QNX 6.3.2 ksh88)
# Place on Rescue SD Card #2 alongside MMI3GP copie_scr.sh -> rename/copy to run.sh.
# Restores factory lsd.sh, disables s8mod flags, and logs verification back to SD2.

case "$0" in */*) SD_ROOT="${0%/*}" ;; *) SD_ROOT="." ;; esac
MOD_ROOT="/mnt/mediadisk/s8mod"
STATE_DIR="/mnt/efs-persist/s8mod"
LSD_DIR="/lsd"
LOG_FILE="${SD_ROOT}/restore-result.txt"

exec >"$LOG_FILE" 2>&1
echo "=== A8 D4 MMI 3G+ Rescue Rollback ==="

mount -uw /mnt/efs-system >/dev/null 2>&1
mount -uw /mnt/efs-persist >/dev/null 2>&1
mount -uw /mnt/mediadisk >/dev/null 2>&1
mount -uw "$LSD_DIR" >/dev/null 2>&1

crc_of() {
    set -- $(cksum "$1" 2>/dev/null)
    [ -n "$2" ] && echo "$1 $2"
}

safe_copy() {
    _src="$1"; _dst="$2"
    [ -s "$_src" ] || return 1
    _tmp="${_dst}.new"
    cp "$_src" "$_tmp" || { rm -f "$_tmp" 2>/dev/null; return 1; }
    [ "$(crc_of "$_src")" = "$(crc_of "$_tmp")" ] || { rm -f "$_tmp" 2>/dev/null; return 1; }
    chmod 755 "$_tmp" 2>/dev/null
    mv "$_tmp" "$_dst"
}

# 1. Disable custom boot flag & clear watchdog state immediately
rm -f "${LSD_DIR}/s8mod.on" /tmp/a8ds1-lsd.sh 2>/dev/null
rm -f "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.ok" "${STATE_DIR}/suspended" 2>/dev/null

# 2. Restore original factory lsd.sh if wrapper is present
if grep "S8MOD-WRAPPER" "${LSD_DIR}/lsd.sh" >/dev/null 2>&1; then
    _src=""
    for _f in "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd_production.sh" "${MOD_ROOT}/factory-backup/lsd.sh"; do
        if [ -s "$_f" ] && ! grep "S8MOD-WRAPPER" "$_f" >/dev/null 2>&1; then
            _src="$_f"; break
        fi
    done
    if [ -n "$_src" ]; then
        safe_copy "$_src" "${LSD_DIR}/lsd.sh" && echo "Restored factory ${LSD_DIR}/lsd.sh from ${_src}" || echo "ERROR: Restore copy failed!"
    else
        echo "ERROR: No verified factory lsd.sh backup found!"
    fi
else
    echo "${LSD_DIR}/lsd.sh is already stock (no wrapper marker)."
fi

# 3. Remove Green Menu entry so stock GEM remains clean
rm -f /mnt/efs-system/engdefs/Ds1Mod.esd 2>/dev/null

sync
echo "Rollback finished. Reboot MMI cleanly: hold TONE + Center Rotary Knob + NE Softkey."
