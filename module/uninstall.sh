#!/system/bin/sh
# =============================================================================
#  BootOverlay - uninstall hook
#
#  Stops the overlay process so it cannot keep a layer on top of the launcher
#  after the module directory is gone.
# =============================================================================

MODDIR=/data/adb/modules/bootoverlay
PIDFILE="$MODDIR/run/overlay.pid"

if [ -r "$PIDFILE" ]; then
    pid=$(cat "$PIDFILE" 2>/dev/null)
    case "$pid" in
        ''|*[!0-9]*) ;;
        *)
            # Only kill the PID when it still belongs to the overlay: the file may be stale.
            if [ -r "/proc/$pid/cmdline" ] \
                    && tr '\000' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q "bootoverlay"; then
                kill -9 "$pid" 2>/dev/null
            fi
            ;;
    esac
fi

rm -rf "$MODDIR/run" 2>/dev/null
exit 0
