#!/bin/ksh
# A8 D4 (HN+R_US_AU_K0942_3) DS1 MMI SD1 Installer (QNX 6.3.2 ksh88)
# Launched as run.sh from DashWerkz/MMI3GP scriptlauncher (copie_scr.sh) on SD1 insert.
# Aborts cleanly if compiled payload (override.jar + active-images) is missing.

case "$0" in */*) SD_ROOT="${0%/*}" ;; *) SD_ROOT="." ;; esac
MOD_ROOT="/mnt/mediadisk/s8mod"
STATE_DIR="/mnt/efs-persist/s8mod"
LSD_DIR="/lsd"
LOG_FILE="${SD_ROOT}/install-log.txt"

exec >"$LOG_FILE" 2>&1
echo "=== A8 D4 DS1 MMI Installer Starting ==="

# 1. Verify required payload before touching flash
[ -s "${SD_ROOT}/payload/shared/override.jar" ] || {
    echo "ABORT: Missing ${SD_ROOT}/payload/shared/override.jar (Java classes must be compiled for J9 2.3 first)."
    exit 1
}
[ -s "${SD_ROOT}/payload/active-images/.complete" ] || {
    echo "ABORT: Missing ${SD_ROOT}/payload/active-images/.complete."
    exit 1
}
[ -s "${SD_ROOT}/scripts/lsd-wrapper.sh" ] || { echo "ABORT: Missing lsd-wrapper.sh"; exit 1; }
[ -s "${SD_ROOT}/scripts/ds1mmi-ctl.sh" ] || { echo "ABORT: Missing ds1mmi-ctl.sh"; exit 1; }
[ -s "${LSD_DIR}/lsd.sh" ] || { echo "ABORT: Missing ${LSD_DIR}/lsd.sh"; exit 1; }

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

# 2. Remount target partitions RW
mount -uw /mnt/mediadisk >/dev/null 2>&1
mount -uw /mnt/efs-persist >/dev/null 2>&1
mount -uw /mnt/efs-system >/dev/null 2>&1
mount -uw "$LSD_DIR" >/dev/null 2>&1

mkdir -p "${MOD_ROOT}/bin" "${MOD_ROOT}/shared" "${MOD_ROOT}/factory-backup" "${MOD_ROOT}/active-images" "${MOD_ROOT}/logs" "$STATE_DIR"

# 3. Preserve verified factory lsd.sh backup (never overwrite an existing non-wrapper backup)
if ! grep "S8MOD-WRAPPER" "${LSD_DIR}/lsd.sh" >/dev/null 2>&1; then
    [ -s "${LSD_DIR}/lsd.sh.factory" ] || safe_copy "${LSD_DIR}/lsd.sh" "${LSD_DIR}/lsd.sh.factory" || exit 1
    [ -s "${MOD_ROOT}/factory-backup/lsd.sh" ] || safe_copy "${LSD_DIR}/lsd.sh" "${MOD_ROOT}/factory-backup/lsd.sh" || exit 1
fi
[ -s "${LSD_DIR}/lsd.sh.factory" ] || { echo "ABORT: Factory lsd.sh backup missing"; exit 1; }

# 4. Copy payload & control tools
safe_copy "${SD_ROOT}/payload/shared/override.jar" "${MOD_ROOT}/shared/override.jar" || exit 1
cp -R "${SD_ROOT}/payload/active-images/"* "${MOD_ROOT}/active-images/" || exit 1
echo "ok" > "${MOD_ROOT}/active-images/.complete"
echo "A8_D4_DS1=1" > "${MOD_ROOT}/config.env"

safe_copy "${SD_ROOT}/scripts/ds1mmi-ctl.sh" "${MOD_ROOT}/bin/ds1mmi-ctl.sh" || exit 1
cat <<'EOF' > "${MOD_ROOT}/bin/act-status.sh"
#!/bin/ksh
exec /bin/ksh /mnt/mediadisk/s8mod/bin/ds1mmi-ctl.sh status
EOF
cat <<'EOF' > "${MOD_ROOT}/bin/act-save-logs.sh"
#!/bin/ksh
exec /bin/ksh /mnt/mediadisk/s8mod/bin/ds1mmi-ctl.sh save-logs
EOF
cat <<'EOF' > "${MOD_ROOT}/bin/act-factory-restore.sh"
#!/bin/ksh
exec /bin/ksh /mnt/mediadisk/s8mod/bin/ds1mmi-ctl.sh factory-restore
EOF
chmod 755 "${MOD_ROOT}/bin/"*.sh

if [ -s "${SD_ROOT}/scripts/Ds1Mod.esd" ] && [ -d "/mnt/efs-system/engdefs" ]; then
    safe_copy "${SD_ROOT}/scripts/Ds1Mod.esd" "/mnt/efs-system/engdefs/Ds1Mod.esd"
fi

# 5. Clear prior watchdog strike flags and arm lsd-wrapper
rm -f "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.ok" "${STATE_DIR}/suspended" 2>/dev/null
safe_copy "${SD_ROOT}/scripts/lsd-wrapper.sh" "${LSD_DIR}/lsd.sh" || {
    echo "ERROR: Failed to install wrapper; restoring factory lsd.sh"
    safe_copy "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd.sh"
    exit 1
}
echo "1" > "${LSD_DIR}/s8mod.on"

sync
echo "INSTALL COMPLETE. Reboot MMI with: TONE + Center Knob + NE Softkey."
