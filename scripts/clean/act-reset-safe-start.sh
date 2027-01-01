#!/bin/ksh
exec "${DS1_KSH:-/bin/ksh}" "${0%/*}/ds1-ctl.sh" reset-safe-start
