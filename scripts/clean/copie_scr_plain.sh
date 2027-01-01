#!/bin/ksh
# Clean A8 D4 MMI 3G+ SD Script Launcher
export SDPATH="$1"
[ -n "$SDPATH" ] || exit 1
export PATH="${PATH}:${SDPATH}/bin"
export MUVER="n/a"
export SWTRAIN="n/a"
if [ -e /etc/pci-3g_9304.cfg ]; then
    MUVER="MMI3GB"
elif [ -e /etc/pci-3g_9308.cfg ]; then
    MUVER="MMI3GH"
elif [ -e /etc/pci-3g_9411.cfg ]; then
    MUVER="MMI3GP"
    [ -r /dev/shmem/sw_trainname.txt ] && SWTRAIN="$(cat /dev/shmem/sw_trainname.txt 2>/dev/null)"
fi
mount -u "$SDPATH" >/dev/null 2>&1
cd "$SDPATH" || exit 1
exec ksh ./run.sh "$SDPATH"
