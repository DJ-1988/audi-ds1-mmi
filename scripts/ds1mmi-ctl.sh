#!/bin/ksh
# A8 D4 MMI 3G+ Control & Safe Stock-Restore Tool (QNX 6.3.2 ksh88)

MOD_ROOT="${S8MOD_ROOT:-/mnt/mediadisk/s8mod}"
STATE_DIR="${S8MOD_STATE_DIR:-/mnt/efs-persist/s8mod}"
LSD_DIR="${S8MOD_LSD_DIR:-/lsd}"

LSD_SH="${LSD_DIR}/lsd.sh"
LSD_FACTORY="${LSD_DIR}/lsd.sh.factory"
LSD_SPARE="${LSD_DIR}/lsd_production.sh"
FLAG_ON="${LSD_DIR}/s8mod.on"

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

case "${1:-status}" in
    status)
        echo "=== A8 D4 DS1 MMI Status ==="
        [ -f "$FLAG_ON" ] && echo "Custom UI : ON" || echo "Custom UI : OFF (Stock)"
        [ -f "${STATE_DIR}/suspended" ] && echo "Watchdog  : SUSPENDED (re-apply to arm)" || echo "Watchdog  : ARMED"
        [ -f "${STATE_DIR}/ds1_a8.conf" ] && cat "${STATE_DIR}/ds1_a8.conf" 2>/dev/null
        ;;
    factory-restore)
        mount -uw /mnt/efs-system >/dev/null 2>&1
        rm -f "$FLAG_ON" "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.fails" "${STATE_DIR}/suspended" 2>/dev/null
        if grep "S8MOD-WRAPPER" "$LSD_SH" >/dev/null 2>&1; then
            _src=""
            for _f in "$LSD_FACTORY" "$LSD_SPARE" "${MOD_ROOT}/factory-backup/lsd.sh"; do
                if [ -s "$_f" ] && ! grep "S8MOD-WRAPPER" "$_f" >/dev/null 2>&1; then
                    _src="$_f"; break
                fi
            done
            [ -n "$_src" ] || { echo "ERROR: No factory lsd.sh backup found"; exit 1; }
            safe_copy "$_src" "$LSD_SH" || { echo "ERROR: Restore write failed"; exit 1; }
        fi
        echo "Factory lsd.sh restored. Reboot MMI: TONE + KNOB + NE."
        ;;
    save-logs)
        for _sd in /fs/sdb0 /fs/sda0 /mnt/sdcard20t11 /mnt/sdcard10t11; do
            if [ -d "$_sd" ]; then
                mount -uw "$_sd" >/dev/null 2>&1
                if [ -w "$_sd" ]; then
                    mkdir -p "${_sd}/a8ds1-logs" 2>/dev/null
                    cp "${STATE_DIR}"/* "${_sd}/a8ds1-logs/" 2>/dev/null
                    echo "Logs saved to ${_sd}/a8ds1-logs/"
                    exit 0
                fi
            fi
        done
        echo "ERROR: No writable SD card found"
        exit 1
        ;;
    *)
        echo "Usage: $0 {status|factory-restore|save-logs}"
        exit 1
        ;;
esac
