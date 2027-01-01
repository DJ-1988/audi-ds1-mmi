#!/bin/ksh
# Clean A8 D4 MMI 3G+ DS1 Gauges Installer (QNX 6.3.2 ksh88, pure LF).
# Single-insert fail-closed & idempotent installer:
#   1) Verifies card writability and EVERY file on SD card against manifest.txt FIRST
#   2) Checks if exact payload + active wrapper + active-images are already installed (no-op exit!)
#   3) Switches off boot flag & clears .complete before replacing files (safe power-loss fallback)
#   4) Preserves untouched genuine factory /lsd/lsd.sh.factory (+ redundant SD & persist backups)
#   5) Migrates any existing */ds1_a8.conf on persist flash so user settings & maps stay intact
#   6) Copies & CRC-verifies all files under /mnt/mediadisk/ds1gauges cleanly
#   7) Runs ds1-ctl.sh apply (stages active-images, installs wrapper, writes ds1gauges.on)
#   8) Displays brief install-started banner (step1.png) and final result (step2.png/failed.png)

SDPATH="${SDPATH:-$1}"
[ -z "$SDPATH" ] && exit 1
[ "$SDPATH" = "/" ] && exit 1
[ -d "$SDPATH" ] || exit 1

renice 48 -p $$ >/dev/null 2>&1

LSD_DIR="${DS1_LSD_DIR:-/lsd}"
MOD_ROOT="${DS1_MOD_ROOT:-/mnt/mediadisk/ds1gauges}"
STATE_DIR="${DS1_STATE_DIR:-/mnt/efs-persist/ds1gauges}"
PERSIST_MNT="${DS1_PERSIST_MOUNT:-/mnt/efs-persist}"
FLASH_MNT="${DS1_FLASH_MOUNT:-/mnt/efs-system}"
HDD_MNT="${DS1_HDD_MOUNT:-/mnt/mediadisk}"
ENGDEFS="${DS1_ENGDEFS:-/mnt/efs-system/engdefs}"
TMP_DIR="${DS1_TMP:-/tmp}"
KSH="${DS1_KSH:-/bin/ksh}"
PAY="${SDPATH}/payload"
MANIFEST="${PAY}/manifest.txt"
RETRY_TOKEN="${TMP_DIR}/ds1.retry"

SHOW_PID=""
SHOW_WD_PID=""
SHOW_OUT="${TMP_DIR}/ds1-show.out"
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
show_screen_timed() {
    _st_img="$1"
    _st_hold="$2"
    [ -n "$_st_img" ] || return 0
    [ -n "$_st_hold" ] || _st_hold=4
    rm -f "$SHOW_OUT" 2>/dev/null
    if [ -f "${SDPATH}/bin/showScreen" ] && [ -f "${SDPATH}/lib/${_st_img}" ]; then
        if cp "${SDPATH}/bin/showScreen" "${TMP_DIR}/showScreen" 2>/dev/null && chmod +x "${TMP_DIR}/showScreen" 2>/dev/null; then
            waitfor /dev/layermanager 5 >/dev/null 2>&1 || true
            if [ "$_st_hold" -le 0 ] 2>/dev/null; then
                "${TMP_DIR}/showScreen" -t 0 "${SDPATH}/lib/${_st_img}" >> "$SHOW_OUT" 2>&1
            else
                "${TMP_DIR}/showScreen" -t "$_st_hold" "${SDPATH}/lib/${_st_img}" >> "$SHOW_OUT" 2>&1 &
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
    if [ -s "$SHOW_OUT" ]; then
        echo "[INSTALL] showScreen (${_st_img}): $(cat "$SHOW_OUT" 2>/dev/null)"
    fi
    rm -f "${TMP_DIR}/showScreen" "$SHOW_OUT" 2>/dev/null
}
trap drop_picture EXIT
trap 'exit 1' INT TERM HUP

LOG="${SDPATH}/install-log.txt"
CARD_WRITABLE=yes
if ( echo >> "$LOG" ) 2>/dev/null; then
    exec >> "$LOG" 2>&1
else
    CARD_WRITABLE=no
    LOG="${TMP_DIR}/ds1-install-log.txt"
    if ( echo >> "$LOG" ) 2>/dev/null; then exec >> "$LOG" 2>&1; else exec > /dev/null 2>&1; fi
fi

echo "============================================================"
echo "[INSTALL] A8 D4 DS1 Gauges clean installer started $(date 2>/dev/null) muver=${MUVER:-unknown} train=${SWTRAIN:-unknown} card_writable=${CARD_WRITABLE} pid=$$"

finish() {
    if [ "$CARD_WRITABLE" = "yes" ]; then
        [ -f "${STATE_DIR}/ds1gauges.log" ] && (atomic_copy "${STATE_DIR}/ds1gauges.log" "${SDPATH}/ds1gauges-car.log" || echo "[INSTALL] warning: could not copy ds1gauges.log to SD (full?)")
        [ -f "${STATE_DIR}/ds1gauges.log.old" ] && (atomic_copy "${STATE_DIR}/ds1gauges.log.old" "${SDPATH}/ds1gauges-car.log.old" || echo "[INSTALL] warning: could not copy ds1gauges.log.old to SD (full?)")
        [ -f "${STATE_DIR}/j9-boot.log" ] && (atomic_copy "${STATE_DIR}/j9-boot.log" "${SDPATH}/j9-boot.log" || echo "[INSTALL] warning: could not copy j9-boot.log to SD (full?)")
        for _ld in "${STATE_DIR}/logs" "${MOD_ROOT}/logs" "${PERSIST_MNT}"/*/logs; do
            [ -d "$_ld" ] || continue
            for _lf in "$_ld"/*.csv "$_ld"/car_gps_probe.txt; do
                [ -f "$_lf" ] || continue
                mkdir_p "${SDPATH}/DS1_logs" 2>/dev/null
                _bn="${_lf##*/}"
                if [ "$_bn" = "car_gps_probe.txt" ] || [ ! -f "${SDPATH}/DS1_logs/${_bn}" ]; then
                    atomic_copy "$_lf" "${SDPATH}/DS1_logs/${_bn}" || echo "[INSTALL] warning: could not copy ${_bn} to SD (full?)"
                fi
            done
        done
    fi
    echo "[INSTALL] finished: $1"
    show_screen_timed "$2" "${DS1_HOLD:-12}"
    [ "$1" = "failed" ] && exit 1
    exit 0
}

give_up_screen() {
    _gus_img="$1"
    shift
    echo "[INSTALL] STOPPED: $*"
    finish failed "$_gus_img"
}

give_up() {
    give_up_screen failed.png "$*"
}

crc() {
    [ -f "$1" ] || return 1
    set -- $(cksum "$1" 2>/dev/null)
    [ -n "$2" ] || return 1
    echo "$1 $2"
}

mkdir_p() {
    _d="$1"
    [ -d "$_d" ] && return 0
    _b=""
    case "$_d" in /*) _b="/" ;; esac
    _old="$IFS"
    IFS="/"
    set -- $_d
    IFS="$_old"
    for _s in "$@"; do
        [ -z "$_s" ] && continue
        _b="${_b}${_s}"
        [ -d "$_b" ] || mkdir "$_b" 2>/dev/null
        _b="${_b}/"
    done
    [ -d "$_d" ]
}

atomic_copy() {
    _ac_src="$1"
    _ac_dst="$2"
    _ac_want="$3"
    _ac_tmp="${_ac_dst}.ds1new"
    rm -f "$_ac_tmp" 2>/dev/null
    cp "$_ac_src" "$_ac_tmp" || { rm -f "$_ac_tmp" 2>/dev/null; return 1; }
    [ -n "$_ac_want" ] || _ac_want="$(crc "$_ac_src")"
    if [ -z "$_ac_want" ] || [ "$(crc "$_ac_tmp")" != "$_ac_want" ]; then
        rm -f "$_ac_tmp" 2>/dev/null
        return 1
    fi
    mv -f "$_ac_tmp" "$_ac_dst" || { rm -f "$_ac_tmp" 2>/dev/null; return 1; }
    return 0
}

is_factory_file() {
    [ -s "$1" ] || return 1
    if grep "WRAPPER" "$1" >/dev/null 2>&1; then return 1; fi
    grep "lsd.jxe" "$1" >/dev/null 2>&1 || return 1
    grep "j9 " "$1" >/dev/null 2>&1 || return 1
    return 0
}

flush_crc_batch() {
    [ -n "$_vb_batch" ] || return 0
    (set -f; cd "$_vb_base" 2>/dev/null && cksum $_vb_batch 2>/dev/null) | while read -r _gc _gs _gp; do
        [ -n "$_gp" ] && echo "${_gc} ${_gs} ${_gp}"
    done > "$_vb_gotf"
    _ecrc="$(crc "$_vb_expf")"
    _gcrc="$(crc "$_vb_gotf")"
    if [ -z "$_ecrc" ] || [ -z "$_gcrc" ] || [ "$_gcrc" != "$_ecrc" ]; then
        while read -r _ec _es _er; do
            [ -n "$_er" ] || continue
            _fc="$(crc "${_vb_base}/${_er}")"
            if [ -z "$_fc" ] || [ "$_fc" != "${_ec} ${_es}" ]; then
                _vb_bad=1
                [ "$_vb_quiet" != "quiet" ] && echo "[INSTALL] damaged or missing: ${_vb_base}/${_er}"
            fi
        done < "$_vb_expf"
    fi
    rm -f "$_vb_expf" "$_vb_gotf" 2>/dev/null
    _vb_batch=""
    _vb_cnt=0
}

verify_manifest_dir() {
    _vb_base="$1"
    _vb_strip="$2"
    _vb_quiet="$3"
    _vb_bad=0
    _vb_seen=0
    _vb_batch=""
    _vb_cnt=0
    _vb_expf="${TMP_DIR}/ds1-vb-exp.$$"
    _vb_gotf="${TMP_DIR}/ds1-vb-got.$$"
    rm -f "$_vb_expf" "$_vb_gotf" 2>/dev/null
    while read -r _c _s _p; do
        [ -n "$_p" ] || continue
        case "$_p" in
            /*|*/|*..*|*[!A-Za-z0-9._/-]*)
                _vb_bad=1
                [ "$_vb_quiet" != "quiet" ] && echo "[INSTALL] invalid manifest path: ${_p}"
                continue
                ;;
        esac
        _rel="$_p"
        if [ -n "$_vb_strip" ]; then
            case "$_p" in
                "${_vb_strip}/"*) _rel="${_p#${_vb_strip}/}" ;;
                *) continue ;;
            esac
        fi
        _vb_seen=$((_vb_seen + 1))
        if [ ! -f "${_vb_base}/${_rel}" ]; then
            _vb_bad=1
            [ "$_vb_quiet" != "quiet" ] && echo "[INSTALL] missing: ${_vb_base}/${_rel}"
            continue
        fi
        echo "${_c} ${_s} ${_rel}" >> "$_vb_expf"
        if [ -z "$_vb_batch" ]; then _vb_batch="$_rel"; else _vb_batch="${_vb_batch} ${_rel}"; fi
        _vb_cnt=$((_vb_cnt + 1))
        if [ "$_vb_cnt" -ge 16 ]; then
            flush_crc_batch
            if [ "$_vb_bad" != "0" ] && [ "$_vb_quiet" = "quiet" ]; then
                rm -f "$_vb_expf" "$_vb_gotf" 2>/dev/null
                return 1
            fi
        fi
    done < "$MANIFEST"
    flush_crc_batch
    rm -f "$_vb_expf" "$_vb_gotf" 2>/dev/null
    [ "$_vb_seen" -gt 0 ] || return 1
    [ "$_vb_bad" = "0" ]
}

# 1. Verify writable SD card and SD card payload integrity BEFORE touching flash or HDD (fail-closed)
[ "$CARD_WRITABLE" = "yes" ] || give_up "SD card is write-protected (check lock switch)"
[ -s "$MANIFEST" ] || give_up "manifest.txt missing on SD card"
echo "[INSTALL] verifying SD payload integrity..."
verify_manifest_dir "$PAY" "" || give_up "SD payload checksum verification failed"
echo "[INSTALL] SD payload verified (${_vb_seen} files)"

# 2. Verify compatible US/EU/RoW Audi D4/C7 MMI 3G+ hardware & K0942 firmware BEFORE touching flash or HDD (fail-closed)
if [ -z "${MUVER:-}" ] || [ "$MUVER" = "n/a" ]; then
    if [ -e /etc/pci-3g_9304.cfg ]; then
        MUVER="MMI3GB"
    elif [ -e /etc/pci-3g_9308.cfg ]; then
        MUVER="MMI3GH"
    elif [ -e /etc/pci-3g_9411.cfg ]; then
        MUVER="MMI3GP"
    fi
fi
_sw_train_file="${DS1_SWTRAIN_FILE:-/dev/shmem/sw_trainname.txt}"
if [ -z "${SWTRAIN:-}" ] || [ "$SWTRAIN" = "n/a" ] || [ "$SWTRAIN" = "unknown" ]; then
    [ -r "$_sw_train_file" ] && SWTRAIN="$(cat "$_sw_train_file" 2>/dev/null)"
fi
_sw_train=""
set -f
for _sw_tok in ${SWTRAIN:-}; do
    _sw_train="${_sw_train}${_sw_tok}"
done
set +f
echo "[INSTALL] Hardware probe: muver=${MUVER:-n/a} swtrain=${_sw_train:-n/a}"

[ "${MUVER:-}" = "MMI3GP" ] || give_up_screen wrong_hw.png "Incompatible MMI hardware (MUVER=${MUVER:-n/a}; requires MMI 3G+)."
if [ -n "$_sw_train" ] && [ "$_sw_train" != "n/a" ] && [ "$_sw_train" != "unknown" ]; then
    case "$_sw_train" in
        HN+R_US_AU_*|HN+R_EU_AU_*) ;;
        *) give_up_screen wrong_hw.png "Incompatible MMI region/train (${_sw_train}; requires MMI 3G+ HN+R_US_AU_* or HN+R_EU_AU_*)." ;;
    esac
fi
[ -s "${LSD_DIR}/lsd.sh" ] || give_up_screen wrong_hw.png "Missing ${LSD_DIR}/lsd.sh - incompatible MMI unit."
if [ ! -d "${LSD_DIR}/images/HMISystemD4" ] || [ ! -f "${LSD_DIR}/images/HMISystemD4/9088.png" ]; then
    give_up_screen wrong_hw.png "Missing HMISystemD4 resources - requires Audi D4/C7 MMI 3G+."
fi
_hw_factory_lsd=""
for _hfc in "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd.sh" "${LSD_DIR}/lsd_production.sh" "${PERSIST_MNT}"/*/lsd.sh.factory "${PERSIST_MNT}"/*/lsd.sh.factory.bak "${HDD_MNT}"/*/factory-backup/lsd.sh; do
    if is_factory_file "$_hfc"; then
        _hw_factory_lsd="$_hfc"
        break
    fi
done
[ -n "$_hw_factory_lsd" ] || give_up_screen wrong_hw.png "No genuine factory lsd.sh found - incompatible or modified MMI unit."

EXPECTED_US_K0942_LSD_CRC="3694739701 3684"
EXPECTED_EU_K0942_LSD_CRC="3702683410 3682"
_fac_crc="$(crc "$_hw_factory_lsd")"
echo "[INSTALL] Factory lsd.sh candidate=${_hw_factory_lsd} crc='${_fac_crc}'"
if [ -n "$_sw_train" ] && [ "$_sw_train" != "n/a" ] && [ "$_sw_train" != "unknown" ]; then
    case "$_sw_train" in
        HN+R_US_AU_K0942_3|HN+R_US_AU_K0942_3_*|HN+R_US_AU_K0942|HN+R_EU_AU_K0942_4|HN+R_EU_AU_K0942_4_*)
            echo "[INSTALL] Verified compatible MMI 3G+ K0942 firmware (${_sw_train})"
            ;;
        *)
            give_up_screen wrong_fw.png "Older/unsupported MMI firmware (${_sw_train}). Upgrade MMI to HN+R_US_AU_K0942_3 (US) or HN+R_EU_AU_K0942_4 (EU/RoW) first."
            ;;
    esac
else
    if [ "$_fac_crc" != "$EXPECTED_US_K0942_LSD_CRC" ] && [ "$_fac_crc" != "$EXPECTED_EU_K0942_LSD_CRC" ]; then
        give_up_screen wrong_fw.png "Unable to confirm K0942_3/K0942_4 firmware (SWTRAIN unavailable and factory lsd.sh CRC '${_fac_crc}' != US '${EXPECTED_US_K0942_LSD_CRC}' or EU '${EXPECTED_EU_K0942_LSD_CRC}'). Upgrade MMI first."
    fi
    echo "[INSTALL] Verified K0942 stock lsd.sh CRC (${_fac_crc}) with SWTRAIN unavailable"
fi

# 2b. Verify expected HDD/symlink layout (never touch unexpected symlinks/mounts)
HDD_PARENT="${MOD_ROOT%/*}"
if [ -L "$HDD_PARENT" ] || [ -L "$HDD_MNT" ]; then
    give_up "hard disk path is a symlink (parking mode?) - wait for MMI startup and retry"
fi
[ -d "$HDD_MNT" ] || give_up "${HDD_MNT} missing"

# 3. Idempotent re-insert check (leaving SD card in slot for logs causes ZERO flash/HDD writes!)
INSTALLED=no
if [ -d "$MOD_ROOT" ] && verify_manifest_dir "$MOD_ROOT" "ds1gauges" quiet; then
    INSTALLED=yes
fi
ENABLED=no
if [ -f "${LSD_DIR}/ds1gauges.on" ] \
    && grep "DS1-GAUGES-WRAPPER" "${LSD_DIR}/lsd.sh" >/dev/null 2>&1 \
    && [ "$(cat "${MOD_ROOT}/active-images/.complete" 2>/dev/null)" = "ds1gauges" ]; then
    ENABLED=yes
fi
SUSPENDED=no
[ -f "${STATE_DIR}/suspended" ] && SUSPENDED=yes

echo "[INSTALL] state: installed=${INSTALLED} enabled=${ENABLED} suspended=${SUSPENDED}"

if [ "$INSTALLED" = "yes" ] && [ "$ENABLED" = "yes" ] && [ "$SUSPENDED" = "yes" ]; then
    mount -uw "$FLASH_MNT" >/dev/null 2>&1 || true
    mount -uw "$PERSIST_MNT" >/dev/null 2>&1 || true
    if [ -f "$RETRY_TOKEN" ]; then
        rm -f "$RETRY_TOKEN" 2>/dev/null
        echo "[INSTALL] retry confirmed - re-applying with 1-strike safe-start protection"
        "$KSH" "${MOD_ROOT}/bin/ds1-ctl.sh" apply || give_up "could not re-apply after safe-start suspension"
        [ -d "$STATE_DIR" ] && echo "1" > "${STATE_DIR}/boot.fails" 2>/dev/null
        finish "re-armed with 1-strike safe start, restart MMI" step2.png
    else
        echo "armed" > "$RETRY_TOKEN" 2>/dev/null
        echo "[INSTALL] DS1 Gauges suspended after failed starts - insert card once more during this power cycle to retry"
        finish "suspended after failed starts - insert card again to retry" ""
    fi
fi

if [ "$INSTALLED" = "yes" ] && [ "$ENABLED" = "yes" ] && [ "$SUSPENDED" = "no" ]; then
    finish "already installed - nothing done" ""
fi

# 3b. Show brief self-exiting install-started banner now that an actual install/update is confirmed
echo "[INSTALL] showing install-started banner (step1.png)..."
show_screen_timed "step1.png" "${DS1_START_HOLD:-4}"
if [ "${DS1_START_HOLD:-4}" -gt 0 ] 2>/dev/null; then
    sleep 1
fi

# 4. Ensure flash, persist, and HDD partitions are writable before install/update
mount -uw "$FLASH_MNT" >/dev/null 2>&1 || true
mount -uw "$PERSIST_MNT" >/dev/null 2>&1 || true
mount -uw "$HDD_MNT" >/dev/null 2>&1 || true
mount -uw / >/dev/null 2>&1 || true

[ -d "$LSD_DIR" ] || give_up "${LSD_DIR} missing"
mkdir_p "$STATE_DIR" || give_up "cannot create ${STATE_DIR}"
mkdir_p "$MOD_ROOT" || give_up "cannot create ${MOD_ROOT}"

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

check_hdd_space() {
    _df_raw="$(get_mount_free_kb "$HDD_MNT")"
    _df_kb=""
    for _df_tok in $_df_raw; do
        _df_kb="$_df_tok"
    done
    case "$_df_kb" in
        ''|*[!0-9]*) ;;
        *)
            if [ "$_df_kb" -lt 4096 ] 2>/dev/null; then
                give_up "insufficient space on ${HDD_MNT} (${_df_kb} KB free, need >= 4096 KB)"
            fi
            echo "[INSTALL] ${HDD_MNT} free space: ${_df_kb} KB"
            ;;
    esac
}
check_hdd_space

# Probe flash writability before making any edits
if ( echo probe > "${LSD_DIR}/.ds1_flash_probe" ) 2>/dev/null; then
    rm -f "${LSD_DIR}/.ds1_flash_probe" 2>/dev/null
else
    give_up "flash partition (${LSD_DIR}) is read-only"
fi

# 5. Preserve genuine factory /lsd/lsd.sh.factory untouched & save redundant SD/persist backups
_factory_src=""
for _fc in "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd.sh" "${LSD_DIR}/lsd_production.sh" "${PERSIST_MNT}"/*/lsd.sh.factory "${PERSIST_MNT}"/*/lsd.sh.factory.bak "${HDD_MNT}"/*/factory-backup/lsd.sh; do
    if is_factory_file "$_fc"; then
        _factory_src="$_fc"
        break
    fi
done
[ -n "$_factory_src" ] || give_up "no genuine factory lsd.sh found on unit"
if is_factory_file "${LSD_DIR}/lsd.sh.factory"; then
    echo "[INSTALL] preserved existing genuine ${LSD_DIR}/lsd.sh.factory ($(crc "${LSD_DIR}/lsd.sh.factory"))"
else
    atomic_copy "$_factory_src" "${LSD_DIR}/lsd.sh.factory" || give_up "failed saving ${LSD_DIR}/lsd.sh.factory"
    chmod 755 "${LSD_DIR}/lsd.sh.factory" 2>/dev/null
fi
atomic_copy "${LSD_DIR}/lsd.sh.factory" "${STATE_DIR}/lsd.sh.factory.bak" || give_up "failed saving persist factory backup"
atomic_copy "${LSD_DIR}/lsd.sh.factory" "${SDPATH}/factory-lsd.sh.bak" || echo "[INSTALL] warning: could not write SD factory backup"

# 6. Switch off previous boot flag & .complete BEFORE replacing files so power loss boots stock cleanly
rm -f "${LSD_DIR}"/*.on 2>/dev/null
[ ! -f "${LSD_DIR}/ds1gauges.on" ] || give_up "could not switch off previous boot flag before update"
rm -f "${MOD_ROOT}/active-images/.complete" 2>/dev/null

# 7. Safe migration of existing ds1_a8.conf from any prior persist subfolder (keeps user maps/tire/settings)
if [ ! -f "${STATE_DIR}/ds1_a8.conf" ]; then
    for _oldcfg in "${PERSIST_MNT}"/*/ds1_a8.conf; do
        [ -s "$_oldcfg" ] || continue
        if atomic_copy "$_oldcfg" "${STATE_DIR}/ds1_a8.conf"; then
            echo "[INSTALL] migrated user settings from ${_oldcfg}"
            break
        fi
    done
fi

# 8. Atomic copy of every clean payload file into MOD_ROOT & post-copy verification
echo "[INSTALL] copying payload to ${MOD_ROOT}..."
while read -r _mc _ms _mp; do
    [ -n "$_mp" ] || continue
    case "$_mp" in
        ds1gauges/*)
            _mrel="${_mp#ds1gauges/}"
            _dst="${MOD_ROOT}/${_mrel}"
            _dstdir="${_dst%/*}"
            mkdir_p "$_dstdir" || give_up "mkdir failed for ${_dstdir}"
            atomic_copy "${PAY}/${_mp}" "$_dst" "${_mc} ${_ms}" || give_up "copy/verify failed for ${_mp}"
            case "$_mrel" in
                bin/*.sh) chmod 755 "$_dst" 2>/dev/null ;;
            esac
            ;;
    esac
done < "$MANIFEST"

rm -f "${MOD_ROOT}/ds1-gauges.jar.new" "${MOD_ROOT}/ds1-gauges.jar.prev" 2>/dev/null
verify_manifest_dir "$MOD_ROOT" "ds1gauges" || give_up "post-copy HDD verification failed"
echo "[INSTALL] HDD payload verified"

rescue_and_purge_legacy_dir() {
    _rl_src="$1"
    _rl_dst="$2"
    [ -d "$_rl_src" ] || return 0
    _rl_all_ok=yes
    for _rl_f in "$_rl_src"/*; do
        [ -f "$_rl_f" ] || continue
        _rl_bn="${_rl_f##*/}"
        mkdir_p "$_rl_dst" 2>/dev/null || { _rl_all_ok=no; continue; }
        _rl_sc="$(crc "$_rl_f")"
        [ -n "$_rl_sc" ] || { _rl_all_ok=no; continue; }
        _rl_target="${_rl_dst}/${_rl_bn}"
        if [ -f "$_rl_target" ]; then
            if [ "$(crc "$_rl_target")" = "$_rl_sc" ]; then
                rm -f "$_rl_f" 2>/dev/null || _rl_all_ok=no
                continue
            fi
            _rl_n=1
            while [ -f "${_rl_dst}/legacy${_rl_n}_${_rl_bn}" ] && [ "$(crc "${_rl_dst}/legacy${_rl_n}_${_rl_bn}")" != "$_rl_sc" ] && [ "$_rl_n" -lt 20 ]; do
                _rl_n=$((_rl_n + 1))
            done
            _rl_target="${_rl_dst}/legacy${_rl_n}_${_rl_bn}"
            if [ -f "$_rl_target" ] && [ "$(crc "$_rl_target")" = "$_rl_sc" ]; then
                rm -f "$_rl_f" 2>/dev/null || _rl_all_ok=no
                continue
            fi
            if [ -f "$_rl_target" ]; then
                _rl_all_ok=no
                echo "[INSTALL] warning: too many legacy collisions for ${_rl_f} (kept)"
                continue
            fi
        fi
        if atomic_copy "$_rl_f" "$_rl_target" "$_rl_sc"; then
            rm -f "$_rl_f" 2>/dev/null || _rl_all_ok=no
            echo "[INSTALL] rescued legacy file ${_rl_f} -> ${_rl_target}"
        else
            _rl_all_ok=no
            echo "[INSTALL] warning: could not rescue legacy file ${_rl_f} (kept)"
        fi
    done
    for _rl_h in "$_rl_src"/.ds1_seg_*.tmp "$_rl_src"/ds1_write_probe.tmp; do
        [ -f "$_rl_h" ] && rm -f "$_rl_h" 2>/dev/null
    done
    if [ "$_rl_all_ok" = "yes" ]; then
        rmdir "$_rl_src" 2>/dev/null || true
    fi
}

# 8b. Purge temp .staging unconditionally & rescue-then-purge legacy V6.0-V6.19 internal data folders
rm -rf "${MOD_ROOT}/.staging" "${STATE_DIR}/.staging" 2>/dev/null
rescue_and_purge_legacy_dir "${MOD_ROOT}/logs" "${SDPATH}/DS1_logs"
rescue_and_purge_legacy_dir "${STATE_DIR}/logs" "${SDPATH}/DS1_logs"
rescue_and_purge_legacy_dir "${MOD_ROOT}/ds1_tools/dyno_runs" "${SDPATH}/ds1_tools/dyno_runs"
rescue_and_purge_legacy_dir "${STATE_DIR}/ds1_tools/dyno_runs" "${SDPATH}/ds1_tools/dyno_runs"
rescue_and_purge_legacy_dir "${MOD_ROOT}/dyno_runs" "${SDPATH}/ds1_tools/dyno_runs"
rescue_and_purge_legacy_dir "${STATE_DIR}/dyno_runs" "${SDPATH}/ds1_tools/dyno_runs"
rescue_and_purge_legacy_dir "${MOD_ROOT}/ds1_tools/drag_slips" "${SDPATH}/ds1_tools/drag_slips"
rescue_and_purge_legacy_dir "${STATE_DIR}/ds1_tools/drag_slips" "${SDPATH}/ds1_tools/drag_slips"
rescue_and_purge_legacy_dir "${MOD_ROOT}/drag_slips" "${SDPATH}/ds1_tools/drag_slips"
rescue_and_purge_legacy_dir "${STATE_DIR}/drag_slips" "${SDPATH}/ds1_tools/drag_slips"
[ -d "${MOD_ROOT}/ds1_tools" ] && rmdir "${MOD_ROOT}/ds1_tools" 2>/dev/null || true
[ -d "${STATE_DIR}/ds1_tools" ] && rmdir "${STATE_DIR}/ds1_tools" 2>/dev/null || true

# 9. Install clean Green Engineering Menu entry (non-fatal if ENGDEFS missing) & activate ds1gauges
if mkdir_p "$ENGDEFS" 2>/dev/null; then
    atomic_copy "${MOD_ROOT}/engdefs/DS1Gauges.esd" "${ENGDEFS}/DS1Gauges.esd" || echo "[INSTALL] warning: could not write DS1Gauges.esd"
else
    echo "[INSTALL] warning: ${ENGDEFS} not writable - skipping engineering menu entry"
fi

"$KSH" "${MOD_ROOT}/bin/ds1-ctl.sh" apply || give_up "ds1-ctl.sh apply failed"

# 10. Verify live /lsd/lsd.sh + factory backup + flag before cleaning obsolete legacy menus
is_factory_file "${LSD_DIR}/lsd.sh.factory" || give_up "post-apply factory backup validation failed"
[ -f "${LSD_DIR}/ds1gauges.on" ] || give_up "ds1gauges.on flag missing after apply"
grep "DS1-GAUGES-WRAPPER" "${LSD_DIR}/lsd.sh" >/dev/null 2>&1 || give_up "lsd.sh does not contain DS1-GAUGES-WRAPPER after apply"

for _oldflag in "${LSD_DIR}"/*.on; do
    [ -f "$_oldflag" ] || continue
    [ "$_oldflag" = "${LSD_DIR}/ds1gauges.on" ] && continue
    rm -f "$_oldflag" 2>/dev/null
    echo "[INSTALL] removed obsolete boot flag ${_oldflag}"
done
for _oldesd in "${ENGDEFS}"/*.esd; do
    [ -f "$_oldesd" ] || continue
    [ "$_oldesd" = "${ENGDEFS}/DS1Gauges.esd" ] && continue
    if grep "act-apply.sh" "$_oldesd" >/dev/null 2>&1; then
        rm -f "$_oldesd" 2>/dev/null
        echo "[INSTALL] removed obsolete menu ${_oldesd}"
    fi
done

sync 2>/dev/null
echo "[INSTALL] CLEAN V6 INSTALL COMPLETE"
finish ok step2.png
