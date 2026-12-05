#!/system/bin/sh
# =============================================================================
#  BootOverlay - uninstall hook
#
#  Stops the overlay process so it cannot keep a layer on top of the launcher
#  after the module directory is gone.
# =============================================================================

MODDIR=/data/adb/modules/bootoverlay
PIDFILE="$MODDIR/run/overlay.pid"
LIB="$MODDIR/files/lib/common.sh"
[ -r "$LIB" ] && . "$LIB"

if [ -r "$PIDFILE" ]; then
    pid=$(bo_overlay_pid "$PIDFILE" 2>/dev/null)
    [ -n "$pid" ] && kill -9 "$pid" 2>/dev/null
fi

rm -rf "$MODDIR/run" 2>/dev/null
exit 0
