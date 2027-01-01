#!/bin/ksh
# Clean A8 D4 MMI 3G+ DS1 Gauges Control Script (QNX 6.3.2 ksh88, pure LF).
# Commands: status | apply | disable | factory-restore | reset-safe-start | save-logs

MOD_ROOT="${DS1_MOD_ROOT:-/mnt/mediadisk/ds1gauges}"
STATE_DIR="${DS1_STATE_DIR:-/mnt/efs-persist/ds1gauges}"
LSD_DIR="${DS1_LSD_DIR:-/lsd}"
ENGDEFS="${DS1_ENGDEFS:-/mnt/efs-system/engdefs}"
PERSIST_MNT="${DS1_PERSIST_MOUNT:-/mnt/efs-persist}"
FLASH_MNT="${DS1_FLASH_MOUNT:-/mnt/efs-system}"
HDD_MNT="${DS1_HDD_MOUNT:-/mnt/mediadisk}"

LSD_SH="${LSD_DIR}/lsd.sh"
LSD_FACTORY="${LSD_DIR}/lsd.sh.factory"
LSD_PROD="${LSD_DIR}/lsd_production.sh"
ENABLE_FLAG="${LSD_DIR}/ds1gauges.on"
WRAPPER_SRC="${MOD_ROOT}/bin/ds1-lsd-wrapper.sh"
JAR_FILE="${MOD_ROOT}/ds1-gauges.jar"
ACTIVE_IMG="${MOD_ROOT}/active-images"
CUSTOM_IMG="${MOD_ROOT}/images"
BACKUP_DIR="${MOD_ROOT}/factory-backup"
LOG_FILE="${STATE_DIR}/ds1gauges.log"

log_msg() {
    [ -d "$STATE_DIR" ] || return 0
    _lm_msg="$*"
    if [ -f "$LOG_FILE" ]; then
        set -- $(cksum "$LOG_FILE" 2>/dev/null)
        if [ -n "$2" ] && [ "$2" -gt 32768 ] 2>/dev/null; then
            mv -f "$LOG_FILE" "${LOG_FILE}.old" 2>/dev/null
        fi
    fi
    echo "[ctl] ${_lm_msg}" >> "$LOG_FILE" 2>/dev/null
}

crc_of() {
    [ -f "$1" ] || return 1
    set -- $(cksum "$1" 2>/dev/null)
    [ -n "$2" ] || return 1
    echo "$1 $2"
}

same_file() {
    [ -f "$1" ] && [ -f "$2" ] || return 1
    _c1="$(crc_of "$1")"
    _c2="$(crc_of "$2")"
    [ -n "$_c1" ] && [ "$_c1" = "$_c2" ]
}

safe_copy() {
    _sc_src="$1"
    _sc_dst="$2"
    _sc_mode="$3"
    [ -f "$_sc_src" ] || return 1
    _sc_want="$(crc_of "$_sc_src")"
    [ -n "$_sc_want" ] || return 1
    _sc_tmp="${_sc_dst}.ds1new"
    rm -f "$_sc_tmp" 2>/dev/null
    cp "$_sc_src" "$_sc_tmp" || { rm -f "$_sc_tmp" 2>/dev/null; return 1; }
    [ "$_sc_mode" = "x" ] && chmod 755 "$_sc_tmp" 2>/dev/null
    if [ "$(crc_of "$_sc_tmp")" != "$_sc_want" ]; then
        rm -f "$_sc_tmp" 2>/dev/null
        return 1
    fi
    mv -f "$_sc_tmp" "$_sc_dst" || { rm -f "$_sc_tmp" 2>/dev/null; return 1; }
    return 0
}

mkdir_p() {
    _mp_d="$1"
    [ -d "$_mp_d" ] && return 0
    _mp_b=""
    case "$_mp_d" in /*) _mp_b="/" ;; esac
    _mp_old="$IFS"
    IFS="/"
    set -- $_mp_d
    IFS="$_mp_old"
    for _mp_s in "$@"; do
        [ -z "$_mp_s" ] && continue
        _mp_b="${_mp_b}${_mp_s}"
        [ -d "$_mp_b" ] || mkdir "$_mp_b" 2>/dev/null
        _mp_b="${_mp_b}/"
    done
    [ -d "$_mp_d" ]
}

is_factory_file() {
    [ -s "$1" ] || return 1
    if grep "WRAPPER" "$1" >/dev/null 2>&1; then return 1; fi
    grep "lsd.jxe" "$1" >/dev/null 2>&1 || return 1
    grep "j9 " "$1" >/dev/null 2>&1 || return 1
    return 0
}

is_wrapper_file() {
    [ -s "$1" ] && grep "DS1-GAUGES-WRAPPER" "$1" >/dev/null 2>&1
}

find_factory_source() {
    for _cand in \
        "$LSD_FACTORY" \
        "$LSD_SH" \
        "$LSD_PROD" \
        "${STATE_DIR}/lsd.sh.factory.bak" \
        "${BACKUP_DIR}/lsd.sh" \
        "${PERSIST_MNT}"/*/lsd.sh.factory \
        "${PERSIST_MNT}"/*/lsd.sh.factory.bak \
        "${HDD_MNT}"/*/factory-backup/lsd.sh
    do
        if is_factory_file "$_cand"; then
            echo "$_cand"
            return 0
        fi
    done
    return 1
}

remount_rw() {
    mount -uw "$FLASH_MNT" >/dev/null 2>&1 || true
    mount -uw "$PERSIST_MNT" >/dev/null 2>&1 || true
    mount -uw "$HDD_MNT" >/dev/null 2>&1 || true
    mount -uw / >/dev/null 2>&1 || true
}

ensure_factory_backups() {
    _src="$(find_factory_source)"
    [ -n "$_src" ] || return 1
    mkdir_p "$STATE_DIR" || return 1
    mkdir_p "$BACKUP_DIR" || return 1

    if is_factory_file "$LSD_FACTORY"; then
        :
    else
        safe_copy "$_src" "$LSD_FACTORY" x || return 1
    fi
    if is_factory_file "${STATE_DIR}/lsd.sh.factory.bak"; then
        :
    else
        safe_copy "$LSD_FACTORY" "${STATE_DIR}/lsd.sh.factory.bak" x || return 1
    fi
    if is_factory_file "${BACKUP_DIR}/lsd.sh"; then
        :
    else
        safe_copy "$LSD_FACTORY" "${BACKUP_DIR}/lsd.sh" x || return 1
    fi
    return 0
}

LINK_BATCH="${DS1_LINK_BATCH:-64}"
link_batch() {
    ln -s "$@" "${_lb_dest}/" 2>/dev/null && return 0
    _lb_rc=0
    for _lb_item in "$@"; do
        _lb_bn="${_lb_item##*/}"
        [ -e "${_lb_dest}/${_lb_bn}" ] && continue
        ln -s "$_lb_item" "${_lb_dest}/${_lb_bn}" 2>/dev/null || _lb_rc=1
    done
    return $_lb_rc
}

build_image_tree() {
    _stock_img="${LSD_DIR}/images"
    [ -d "$_stock_img" ] || return 1
    [ -d "${CUSTOM_IMG}/HMISystemD4" ] || return 1

    _new="${ACTIVE_IMG}.new"
    _old="${ACTIVE_IMG}.old"
    rm -rf "$_new" "$_old" 2>/dev/null
    mkdir_p "${_new}/HMISystemD4" || return 1

    # Symlink stock subdirectories directly except HMISystemD4 and a8d4
    for _entry in "$_stock_img"/*; do
        [ -e "$_entry" ] || continue
        _en="${_entry##*/}"
        [ "$_en" = "HMISystemD4" ] && continue
        [ "$_en" = "a8d4" ] && continue
        ln -s "$_entry" "${_new}/${_en}" || return 1
    done

    # Link custom gauge assets (a8d4) + custom Main Menu gauge icons (9088, 9089, 9090)
    [ -d "${CUSTOM_IMG}/a8d4" ] && { ln -s "${CUSTOM_IMG}/a8d4" "${_new}/a8d4" || return 1; }
    for _icon in 9088.png 9089.png 9090.png; do
        [ -f "${CUSTOM_IMG}/HMISystemD4/${_icon}" ] || return 1
        ln -s "${CUSTOM_IMG}/HMISystemD4/${_icon}" "${_new}/HMISystemD4/${_icon}" || return 1
    done

    # Batch-link remaining stock HMISystemD4 files
    _lb_dest="${_new}/HMISystemD4"
    _link_rc=0
    set -- _; shift
    for _sf in "${_stock_img}/HMISystemD4"/*; do
        [ -f "$_sf" ] || continue
        _sn="${_sf##*/}"
        case "$_sn" in
            9088.png|9089.png|9090.png) continue ;;
        esac
        set -- "$@" "$_sf"
        if [ "$#" -ge "$LINK_BATCH" ]; then
            link_batch "$@" || _link_rc=1
            set -- _; shift
        fi
    done
    if [ "$#" -gt 0 ]; then
        link_batch "$@" || _link_rc=1
    fi
    [ "$_link_rc" = "0" ] || return 1

    echo "ds1gauges" > "${_new}/.complete" || return 1
    if [ -d "$ACTIVE_IMG" ] || [ -L "$ACTIVE_IMG" ]; then
        mv "$ACTIVE_IMG" "$_old" || return 1
    fi
    mv "$_new" "$ACTIVE_IMG" || { mv "$_old" "$ACTIVE_IMG" 2>/dev/null; return 1; }
    rm -rf "$_old" 2>/dev/null
    return 0
}

cmd_apply() {
    remount_rw
    [ -s "$JAR_FILE" ] || { echo "ERROR: ds1-gauges.jar missing"; return 1; }
    is_wrapper_file "$WRAPPER_SRC" || { echo "ERROR: ds1-lsd-wrapper.sh missing"; return 1; }
    ensure_factory_backups || { echo "ERROR: could not verify genuine factory lsd.sh"; return 1; }
    rm -rf "${MOD_ROOT}/custom-visuals" "${MOD_ROOT}/images/a8d4/carbuilder" "${MOD_ROOT}/.staging" "${STATE_DIR}/.staging" 2>/dev/null
    for _ed in "${MOD_ROOT}/logs" "${STATE_DIR}/logs" "${MOD_ROOT}/ds1_tools/dyno_runs" "${MOD_ROOT}/ds1_tools/drag_slips" "${MOD_ROOT}/ds1_tools" "${STATE_DIR}/ds1_tools/dyno_runs" "${STATE_DIR}/ds1_tools/drag_slips" "${STATE_DIR}/ds1_tools" "${MOD_ROOT}/dyno_runs" "${STATE_DIR}/dyno_runs" "${MOD_ROOT}/drag_slips" "${STATE_DIR}/drag_slips"; do
        [ -d "$_ed" ] && rmdir "$_ed" 2>/dev/null || true
    done
    restore_factory_splash || { echo "ERROR: failed restoring factory splashscreens"; return 1; }
    echo "[APPLY] building active-images tree"
    build_image_tree || { echo "ERROR: failed to build active-images"; return 1; }
    [ "$(cat "${ACTIVE_IMG}/.complete" 2>/dev/null)" = "ds1gauges" ] || { echo "ERROR: .complete stamp check failed"; return 1; }
    echo "[APPLY] installing ds1-lsd-wrapper.sh"
    if same_file "$WRAPPER_SRC" "$LSD_SH"; then :; else
        safe_copy "$WRAPPER_SRC" "$LSD_SH" x || { echo "ERROR: could not write ${LSD_SH}"; return 1; }
    fi
    echo "on" > "$ENABLE_FLAG" || { echo "ERROR: could not write ${ENABLE_FLAG}"; return 1; }
    rm -f "${STATE_DIR}/suspended" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.marker" "${STATE_DIR}/j9-boot.log" "${STATE_DIR}/last-launch-lsd.sh" 2>/dev/null
    log_msg "APPLY complete (factory_crc=$(crc_of "$LSD_FACTORY"))"
    echo "[APPLY] DS1 Gauges enabled. Reboot MMI (3-finger) to load."
    return 0
}

cmd_disable() {
    remount_rw
    rm -f "$ENABLE_FLAG" 2>/dev/null
    log_msg "DISABLED (factory MMI will boot on next reboot)"
    echo "DS1 Gauges disabled. Factory Audi MMI will boot on next reboot."
    return 0
}

cmd_reset_safe_start() {
    remount_rw
    rm -f "${STATE_DIR}/suspended" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.ok" 2>/dev/null
    log_msg "Safe-Start counters reset"
    echo "Safe-Start state cleared."
    return 0
}

restore_factory_splash() {
    _sp_dir=""
    for _cand_sp in "${FLASH_MNT}/etc/splashscreens" "/etc/splashscreens" "${FLASH_MNT}/splashscreens"; do
        if [ -d "$_cand_sp" ]; then
            _sp_dir="$_cand_sp"
            break
        fi
    done
    [ -n "$_sp_dir" ] || return 0
    for _bdir in "${STATE_DIR}/factory-splash" "${MOD_ROOT}/factory-splash"; do
        [ -d "$_bdir" ] || continue
        for _sbak in "$_bdir"/*.png; do
            [ -s "$_sbak" ] || continue
            _spn="${_sbak##*/}"
            [ -n "$_spn" ] || continue
            [ "$_bdir" = "${MOD_ROOT}/factory-splash" ] && [ -s "${STATE_DIR}/factory-splash/${_spn}" ] && continue
            same_file "$_sbak" "${_sp_dir}/${_spn}" && continue
            safe_copy "$_sbak" "${_sp_dir}/${_spn}" || return 1
            log_msg "Restored factory splash ${_spn} from ${_sbak}"
        done
    done
    return 0
}

cmd_factory_restore() {
    remount_rw
    _src="$(find_factory_source)"
    [ -n "$_src" ] || { echo "ERROR: no genuine factory lsd.sh found to restore"; return 1; }
    safe_copy "$_src" "$LSD_SH" x || { echo "ERROR: failed restoring ${LSD_SH}"; return 1; }
    restore_factory_splash || { echo "ERROR: failed restoring factory splashscreens"; return 1; }
    rm -f "${LSD_DIR}"/*.on "${ENGDEFS}/DS1Gauges.esd" 2>/dev/null
    rm -f "${STATE_DIR}/suspended" "${STATE_DIR}/boot.fails" "${STATE_DIR}/boot.marker" "${STATE_DIR}/boot.ok" "${STATE_DIR}/j9-boot.log" "${STATE_DIR}/last-launch-lsd.sh" 2>/dev/null
    sync 2>/dev/null
    log_msg "FACTORY RESTORED from ${_src} (crc=$(crc_of "$LSD_SH"))"
    echo "Factory /lsd/lsd.sh restored from ${_src}. Reboot MMI."
    return 0
}

sd_copy_checked() {
    cp "$1" "$2" 2>/dev/null || { rm -f "$2" 2>/dev/null; _sd_copy_err=1; }
}

get_mount_free_kb() {
    (df -kP "$1" 2>/dev/null || df -k "$1" 2>/dev/null) | while read -r _c1 _c2 _c3 _c4 _c5 _c6 _rest; do
        _df_cand=""
        case "$_c5" in
            [0-9]*%) _df_cand="$_c4" ;;
            *)
                case "$_c4" in
                    [0-9]*%) _df_cand="$_c3" ;;
                esac
                ;;
        esac
        case "$_df_cand" in
            ''|*[!0-9]*) ;;
            *) echo "$_df_cand" ;;
        esac
    done
}

cmd_save_logs() {
    _sd_out=""
    for _sd in /mnt/sdcard10t12 /mnt/sdcard10t11 /fs/sda0 /fs/sdb0 /mnt/sdcard20t12 /mnt/sdcard20t11; do
        if [ -d "$_sd" ]; then
            mount -uw "$_sd" >/dev/null 2>&1 || mount -u "$_sd" >/dev/null 2>&1 || true
            if mkdir_p "${_sd}/DS1_logs"; then
                if ( echo ok > "${_sd}/DS1_logs/.wprobe" ) 2>/dev/null; then
                    rm -f "${_sd}/DS1_logs/.wprobe" 2>/dev/null
                    _sd_out="${_sd}/DS1_logs"
                    break
                fi
            fi
        fi
    done
    if [ -z "$_sd_out" ]; then
        for _sd in /mnt/sdcard10t12 /mnt/sdcard10t11 /fs/sda0 /fs/sdb0 /mnt/sdcard20t12 /mnt/sdcard20t11; do
            [ -d "$_sd" ] || continue
            _sd_pop=0
            for _se in "$_sd"/*; do
                if [ -e "$_se" ]; then _sd_pop=1; break; fi
            done
            [ "$_sd_pop" = "1" ] || continue
            _sd_raw="$(get_mount_free_kb "$_sd")"
            _sd_full_kb=""
            for _df_tok in $_sd_raw; do
                _sd_full_kb="$_df_tok"
            done
            case "$_sd_full_kb" in
                ''|*[!0-9]*) ;;
                *)
                    if [ "$_sd_full_kb" -lt 64 ] 2>/dev/null; then
                        echo "SD card full (${_sd_full_kb} KB free) - cannot save logs."
                        return 1
                    fi
                    ;;
            esac
        done
        echo "No writable SD card found."
        return 1
    fi
    _sd_copy_err=0
    [ -f "$LOG_FILE" ] && sd_copy_checked "$LOG_FILE" "${_sd_out}/ds1gauges.log"
    [ -f "${LOG_FILE}.old" ] && sd_copy_checked "${LOG_FILE}.old" "${_sd_out}/ds1gauges.log.old"
    [ -f "${STATE_DIR}/j9-boot.log" ] && sd_copy_checked "${STATE_DIR}/j9-boot.log" "${_sd_out}/j9-boot.log"
    if ! {
        echo "=== ls -ld /tmp /dev/shmem ==="
        ls -ld /tmp /dev/shmem 2>/dev/null || true
        echo "=== ls -ld SD mounts ==="
        ls -ld /mnt/sdcard10t12 /mnt/sdcard10t11 /fs/sda0 /fs/sdb0 2>/dev/null || true
        echo "=== mount ==="
        mount 2>/dev/null || true
        echo "=== df -k ==="
        df -k /mnt/efs-persist /mnt/efs-system /mnt/mediadisk /tmp /dev/shmem 2>/dev/null || true
        echo "=== ls -l STATE_DIR ==="
        ls -l "$STATE_DIR" 2>/dev/null || true
        echo "=== ls -l MOD_ROOT ==="
        ls -l "$MOD_ROOT" 2>/dev/null || true
    } > "${_sd_out}/mmi-storage-check.txt" 2>/dev/null; then
        rm -f "${_sd_out}/mmi-storage-check.txt" 2>/dev/null
        _sd_copy_err=1
    fi
    for _ld in "${STATE_DIR}/logs" "${MOD_ROOT}/logs" "${PERSIST_MNT}"/*/logs; do
        [ -d "$_ld" ] || continue
        for _lf in "$_ld"/*.csv "$_ld"/car_gps_probe.txt; do
            [ -f "$_lf" ] || continue
            _bn="${_lf##*/}"
            sd_copy_checked "$_lf" "${_sd_out}/${_bn}"
        done
    done
    if [ "$_sd_copy_err" != "0" ]; then
        echo "WARNING: SD card full or write error - some logs could not be copied"
        return 1
    fi
    echo "Saved diagnostics to ${_sd_out}"
    return 0
}

cmd_status() {
    echo "=== A8 D4 DS1 Gauges Status ==="
    if [ -f "$ENABLE_FLAG" ]; then echo "Flag: ENABLED (${ENABLE_FLAG})"; else echo "Flag: DISABLED"; fi
    if is_wrapper_file "$LSD_SH"; then echo "lsd.sh: DS1-GAUGES-WRAPPER"; elif is_factory_file "$LSD_SH"; then echo "lsd.sh: STOCK FACTORY"; else echo "lsd.sh: UNKNOWN"; fi
    if is_factory_file "$LSD_FACTORY"; then echo "Factory Backup: OK ($(crc_of "$LSD_FACTORY"))"; else echo "Factory Backup: MISSING"; fi
    if [ -f "${STATE_DIR}/suspended" ]; then echo "Safe-Start: SUSPENDED"; else echo "Safe-Start: ARMED (fails=$(cat "${STATE_DIR}/boot.fails" 2>/dev/null || echo 0))"; fi
    if [ -s "$JAR_FILE" ]; then echo "JAR: OK ($(crc_of "$JAR_FILE"))"; else echo "JAR: MISSING"; fi
    if [ -f "${STATE_DIR}/start.state" ]; then echo "Last Boot: $(cat "${STATE_DIR}/start.state" 2>/dev/null)"; fi
}

case "$1" in
    apply)            cmd_apply ;;
    disable)          cmd_disable ;;
    reset-safe-start) cmd_reset_safe_start ;;
    factory-restore)  cmd_factory_restore ;;
    save-logs)        cmd_save_logs ;;
    status|"")        cmd_status ;;
    *)                echo "Usage: $0 {status|apply|disable|reset-safe-start|factory-restore|save-logs}"; exit 1 ;;
esac
