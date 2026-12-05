#!/system/bin/sh
# =============================================================================
#  BootOverlay - late_start service hook
#
#  Only diagnostics plus one guarded retry: the overlay is normally started much
#  earlier from post-fs-data.sh. This hook must never block the boot.
# =============================================================================

MODDIR=/data/adb/modules/bootoverlay
LOG=$MODDIR/log/bootoverlay.log
PIDFILE="$MODDIR/run/overlay.pid"
LIB="$MODDIR/files/lib/common.sh"
[ -r "$LIB" ] && . "$LIB"

log() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] service: $*" >> "$LOG"
}

# Echoes the PID of a live overlay process, or nothing.
overlay_pid() {
    bo_overlay_pid "$PIDFILE" 2>/dev/null
}

pid=$(overlay_pid)
boot_completed=$(/system/bin/getprop sys.boot_completed 2>/dev/null)
bootanim=$(/system/bin/getprop init.svc.bootanim 2>/dev/null)

if [ -n "$pid" ]; then
    log "overlay process is alive (pid $pid), bootanim=$bootanim boot_completed=$boot_completed"
    exit 0
fi

log "no overlay process at the service stage, bootanim=$bootanim boot_completed=$boot_completed"

if [ "$boot_completed" != "1" ] && [ "$bootanim" = "running" ]; then
    log "retrying the launch from the service stage"
    ( /system/bin/sh "$MODDIR/files/launcher" >> "$LOG" 2>&1 & )
else
    log "no retry: the boot animation is no longer showing"
fi

exit 0
