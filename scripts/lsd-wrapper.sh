#!/bin/ksh
# A8 D4 (HN+R_US_AU_K0942_3) Boot Wrapper with 2-Strike Safe Start
# Adapted from DashWerkz lsd-wrapper.sh for QNX 6.3.2 / pdksh.
# Preserves BoseG3_D4 DSP, parking/camera passthrough, and factory fallback.

MOD_ROOT="${S8MOD_ROOT:-/mnt/mediadisk/s8mod}"
STATE_DIR="${S8MOD_STATE_DIR:-/mnt/efs-persist/s8mod}"
LSD_DIR="${S8MOD_LSD_DIR:-/lsd}"
TMP_DIR="${S8MOD_TMP:-/tmp}"
KSH="${S8MOD_KSH:-/bin/ksh}"

CFG_FILE="${MOD_ROOT}/config.env"
DS1_CFG="${STATE_DIR}/ds1_a8.conf"
MARKER_FILE="${STATE_DIR}/boot.marker"
FAILS_FILE="${STATE_DIR}/boot.fails"
ALIVE_FILE="${STATE_DIR}/boot.ok"
SUSPENDED_FILE="${STATE_DIR}/suspended"
IMG_ROOT="${MOD_ROOT}/active-images"
GEN_FILE="${TMP_DIR}/a8ds1-lsd.sh"

run_factory() {
    for _f in "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd_production.sh"; do
        if [ -s "$_f" ] && ! grep "S8MOD-WRAPPER" "$_f" >/dev/null 2>&1; then
            exec "$KSH" "$_f"
        fi
    done
    exit 1
}

# 1. Require active flash flag
[ -f "${LSD_DIR}/s8mod.on" ] || run_factory

# 2. Respect suspension after 2 consecutive boot failures
[ -f "$SUSPENDED_FILE" ] && run_factory

# 3. Wait up to 30s for HDD mount
[ -f "$CFG_FILE" ] || waitfor "$CFG_FILE" 30 >/dev/null 2>&1
[ -f "$CFG_FILE" ] || run_factory

# 4. Safe-start strike counter on persistent flash
[ -d "$STATE_DIR" ] || { mount -uw /mnt/efs-persist >/dev/null 2>&1; mkdir "$STATE_DIR" 2>/dev/null; }
FAILS=0
if [ -f "$MARKER_FILE" ]; then
    if [ -s "$ALIVE_FILE" ] && grep "ok" "$ALIVE_FILE" >/dev/null 2>&1; then
        rm -f "$FAILS_FILE" 2>/dev/null
    else
        [ -f "$FAILS_FILE" ] && FAILS="$(cat "$FAILS_FILE" 2>/dev/null)"
        case "$FAILS" in ''|*[!0-9]*) FAILS=0 ;; esac
        FAILS=$((FAILS + 1))
        echo "$FAILS" > "$FAILS_FILE" 2>/dev/null
    fi
fi
if [ "$FAILS" -ge 2 ]; then
    echo "suspended" > "$SUSPENDED_FILE" 2>/dev/null
    rm -f "$MARKER_FILE" "$FAILS_FILE" 2>/dev/null
    run_factory
fi

# 5. Locate factory start script & override jar
FACTORY=""
for _f in "${LSD_DIR}/lsd.sh.factory" "${LSD_DIR}/lsd_production.sh"; do
    if [ -s "$_f" ] && ! grep "S8MOD-WRAPPER" "$_f" >/dev/null 2>&1; then
        FACTORY="$_f"; break
    fi
done
[ -n "$FACTORY" ] || run_factory

OVERRIDE_JAR="${MOD_ROOT}/shared/override.jar"
[ -s "$OVERRIDE_JAR" ] || run_factory
[ "$(cat "${IMG_ROOT}/.complete" 2>/dev/null)" != "" ] || run_factory

# 6. Generate themed/DS1 boot script in /tmp (RAM) without modifying flash factory file
rm -f "$GEN_FILE" 2>/dev/null
sed -e "s|-DImageRoot=/lsd/images|-DImageRoot=${IMG_ROOT}|" \
    -e "s|^BOOTCLASSPATH=-Xbootclasspath\$|BOOTCLASSPATH=-Xbootclasspath:${OVERRIDE_JAR}|" \
    -e "s|^MODULAR=no\$|MODULAR=yes|" \
    "$FACTORY" > "$GEN_FILE" 2>/dev/null

[ -s "$GEN_FILE" ] || run_factory
grep "BOOTCLASSPATH=-Xbootclasspath:${OVERRIDE_JAR}" "$GEN_FILE" >/dev/null 2>&1 || run_factory

VMOPTIONS="-Dnocturne.alivefile=${ALIVE_FILE} -Da8ds1.conf=${DS1_CFG} -Da8ds1.parking=passthrough"
export VMOPTIONS

rm -f "$ALIVE_FILE" 2>/dev/null
echo "starting" > "$MARKER_FILE" 2>/dev/null

exec "$KSH" "$GEN_FILE"
