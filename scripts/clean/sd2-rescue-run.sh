#!/bin/ksh
# Clean A8 D4 MMI 3G+ Second-SD Rescue / Rollback Card (SD2)
# Restores genuine stock /lsd/lsd.sh, clears all custom boot flags & Engineering entries,
# logs exact verification to SD2/rescue-log.txt, and shows step2.png on success.
# QNX 6.3.2 ksh88 compatible, pure LF, zero bashisms.

SDPATH="${SDPATH:-$1}"
[ -z "$SDPATH" ] && exit 1
[ "$SDPATH" = "/" ] && exit 1
[ -d "$SDPATH" ] || exit 1

renice 54 -p $$ >/dev/null 2>&1

LSD_DIR="${DS1_LSD_DIR:-/lsd}"
LSD_SH="${LSD_DIR}/lsd.sh"
MOD_ROOT="${DS1_MOD_ROOT:-/mnt/mediadisk/ds1gauges}"
STATE_DIR="${DS1_STATE_DIR:-/mnt/efs-persist/ds1gauges}"
PERSIST_MNT="${DS1_PERSIST_MOUNT:-/mnt/efs-persist}"
FLASH_MNT="${DS1_FLASH_MOUNT:-/mnt/efs-system}"
HDD_MNT="${DS1_HDD_MOUNT:-/mnt/mediadisk}"
ENGDEFS="${DS1_ENGDEFS:-/mnt/efs-system/engdefs}"
TMP_DIR="${DS1_TMP:-/tmp}"
LOG="${SDPATH}/rescue-log.txt"

SHOW_PID=""
SHOW_WD_PID=""
drop_picture() {
    if [ -n "$SHOW_WD_PID" ]; then
        kill -9 "$SHOW_WD_PID" 2>/dev/null
        SHOW_WD_PID=""
    fi
    if [ -n "$SHOW_PID" ]; then
        kill "$SHOW_PID" 2>/dev/null
        sleep 1
        kill -9 "$SHOW_PID" 2>/dev/null
        SHOW_PID=""
    fi
}
trap drop_picture EXIT
trap 'exit 1' INT TERM HUP

show_screen_timed() {
    _st_img="$1"
    _st_hold="$2"
    [ -n "$_st_img" ] || return 0
    [ -n "$_st_hold" ] || _st_hold=6
    if [ -f "${SDPATH}/bin/showScreen" ] && [ -f "${SDPATH}/lib/${_st_img}" ]; then
        if cp "${SDPATH}/bin/showScreen" "${TMP_DIR}/showScreen" 2>/dev/null && chmod +x "${TMP_DIR}/showScreen" 2>/dev/null; then
            waitfor /dev/layermanager 5 >/dev/null 2>&1 || true
            if [ "$_st_hold" -le 0 ] 2>/dev/null; then
                "${TMP_DIR}/showScreen" -t 0 "${SDPATH}/lib/${_st_img}" >/dev/null 2>&1
            else
                "${TMP_DIR}/showScreen" -t "$_st_hold" "${SDPATH}/lib/${_st_img}" >/dev/null 2>&1 &
                SHOW_PID=$!
                _wd_max=$((_st_hold + 4))
                ( sleep "$_wd_max"; kill "$SHOW_PID" 2>/dev/null; sleep 1; kill -9 "$SHOW_PID" 2>/dev/null ) >/dev/null 2>&1 &
                SHOW_WD_PID=$!
                wait "$SHOW_PID" 2>/dev/null
                SHOW_PID=""
                kill -9 "$SHOW_WD_PID" 2>/dev/null
                wait "$SHOW_WD_PID" 2>/dev/null
                SHOW_WD_PID=""
            fi
        fi
    fi
    rm -f "${TMP_DIR}/showScreen" 2>/dev/null
}

crc() {
    [ -f "$1" ] || return 1
    set -- $(cksum "$1" 2>/dev/null)
    [ -n "$2" ] || return 1
    echo "$1 $2"
}

is_factory_file() {
    [ -s "$1" ] || return 1
    if grep "WRAPPER" "$1" >/dev/null 2>&1; then return 1; fi
    grep "lsd.jxe" "$1" >/dev/null 2>&1 || return 1
    grep "j9 " "$1" >/dev/null 2>&1 || return 1
    return 0
}

echo "=== A8 D4 MMI Rescue Rollback Card Started ===" > "$LOG" 2>/dev/null

mount -uw "$FLASH_MNT" >> "$LOG" 2>&1 || true
mount -uw "$PERSIST_MNT" >> "$LOG" 2>&1 || true
mount -uw / >> "$LOG" 2>&1 || true

# Clear custom flags and Safe-Start state immediately
rm -f "${LSD_DIR}"/*.on 2>/dev/null
rm -f "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.ok" "${STATE_DIR}/suspended" 2>/dev/null
for _sf in "${PERSIST_MNT}"/*/boot.marker "${PERSIST_MNT}"/*/boot.fails "${PERSIST_MNT}"/*/boot.ok "${PERSIST_MNT}"/*/suspended; do
    [ -e "$_sf" ] && rm -f "$_sf" 2>/dev/null
done

RESTORED=0
SRC=""
for _cand in \
    "${LSD_DIR}/lsd.sh.factory" \
    "${LSD_DIR}/lsd_production.sh" \
    "${STATE_DIR}/lsd.sh.factory.bak" \
    "${MOD_ROOT}/factory-backup/lsd.sh" \
    "${SDPATH}/factory-lsd.sh.bak" \
    "${PERSIST_MNT}"/*/lsd.sh.factory \
    "${PERSIST_MNT}"/*/lsd.sh.factory.bak \
    "${HDD_MNT}"/*/factory-backup/lsd.sh
do
    if is_factory_file "$_cand"; then
        SRC="$_cand"
        break
    fi
done

if [ -n "$SRC" ]; then
    _want="$(crc "$SRC")"
    rm -f "${LSD_SH}.rescue" 2>/dev/null
    if cp "$SRC" "${LSD_SH}.rescue" >> "$LOG" 2>&1 && chmod 755 "${LSD_SH}.rescue" 2>/dev/null; then
        _got="$(crc "${LSD_SH}.rescue")"
        if [ -n "$_want" ] && [ "$_got" = "$_want" ]; then
            if mv -f "${LSD_SH}.rescue" "$LSD_SH" >> "$LOG" 2>&1; then
                if is_factory_file "$LSD_SH" && [ "$(crc "$LSD_SH")" = "$_want" ]; then
                    RESTORED=1
                    echo "Restored genuine stock lsd.sh from ${SRC} (crc=${_want})" >> "$LOG" 2>&1
                fi
            fi
        else
            rm -f "${LSD_SH}.rescue" 2>/dev/null
            echo "CRC mismatch while staging rescue copy from ${SRC}" >> "$LOG" 2>&1
        fi
    fi
else
    echo "ERROR: No genuine factory lsd.sh candidate found!" >> "$LOG" 2>&1
fi

# Clean custom engineering menu pages
rm -f "${ENGDEFS}/DS1Gauges.esd" 2>/dev/null
for _esd in "${ENGDEFS}"/*.esd; do
    [ -f "$_esd" ] || continue
    if grep "act-apply.sh" "$_esd" >/dev/null 2>&1; then
        rm -f "$_esd" 2>/dev/null
    fi
done

# Restore any factory boot splashscreens backed up prior to flash customization
_sp_dir=""
for _cand_sp in "${FLASH_MNT}/etc/splashscreens" "/etc/splashscreens" "${FLASH_MNT}/splashscreens"; do
    if [ -d "$_cand_sp" ]; then
        _sp_dir="$_cand_sp"
        break
    fi
done
if [ -n "$_sp_dir" ]; then
    for _bdir in "${STATE_DIR}/factory-splash" "${MOD_ROOT}/factory-splash" "${PERSIST_MNT}"/*/factory-splash "${HDD_MNT}"/*/factory-splash; do
        [ -d "$_bdir" ] || continue
        for _sbak in "$_bdir"/*.png; do
            [ -s "$_sbak" ] || continue
            _spn="${_sbak##*/}"
            [ -n "$_spn" ] || continue
            _swant="$(crc "$_sbak")"
            if cp "$_sbak" "${_sp_dir}/${_spn}.rescue" >> "$LOG" 2>&1; then
                _sgot="$(crc "${_sp_dir}/${_spn}.rescue")"
                if [ -n "$_swant" ] && [ "$_sgot" = "$_swant" ]; then
                    mv -f "${_sp_dir}/${_spn}.rescue" "${_sp_dir}/${_spn}" >> "$LOG" 2>&1
                    echo "Restored factory splash ${_spn} from ${_sbak}" >> "$LOG" 2>&1
                else
                    rm -f "${_sp_dir}/${_spn}.rescue" 2>/dev/null
                fi
            fi
        done
    done
fi

sync 2>/dev/null

if [ "$RESTORED" -eq 1 ]; then
    echo "RESCUE_SUCCESS=1" >> "$LOG" 2>&1
    show_screen_timed "step2.png" "${DS1_HOLD:-6}"
else
    echo "RESCUE_FAILED=1" >> "$LOG" 2>&1
    show_screen_timed "failed.png" "${DS1_HOLD:-6}"
fi

exit 0
