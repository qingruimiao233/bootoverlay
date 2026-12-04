#!/system/bin/sh
# =============================================================================
#  BootOverlay - post-fs-data hook
#
#  Runs very early (before zygote). It only detaches the launcher and returns,
#  because a slow post-fs-data hook delays the whole boot.
# =============================================================================

MODDIR=/data/adb/modules/bootoverlay
LOG=$MODDIR/log/bootoverlay.log
LAUNCHER="$MODDIR/files/launcher"

# Module managers and ZIP tools sometimes drop the executable bits.
chmod 0755 "$MODDIR/post-fs-data.sh" "$MODDIR/service.sh" "$MODDIR/uninstall.sh" \
    "$LAUNCHER" 2>/dev/null
chmod 0755 "$MODDIR"/files/bin/daemonize.* 2>/dev/null
chmod 0755 "$MODDIR/files/convert-webp" 2>/dev/null

# Keep the previous boot's log for post-mortem debugging.
if [ -f "$LOG" ]; then
    mv -f "$LOG" "$LOG.old" 2>/dev/null
fi

abi=$(/system/bin/getprop ro.product.cpu.abilist 2>/dev/null)
[ -n "$abi" ] || abi=$(/system/bin/getprop ro.product.cpu.abi 2>/dev/null)
abi=${abi%%,*}
case "$abi" in
    arm64-v8a|x86_64|armeabi-v7a|x86) ;;
    *) abi=arm64-v8a ;;
esac

HELPER="$MODDIR/files/bin/daemonize.$abi"
if [ -x "$HELPER" ]; then
    # The helper forks, calls setsid(), redirects stdio to the log and execs the
    # launcher, so the overlay survives after this hook exits.
    "$HELPER" "$LOG" /system/bin/sh "$LAUNCHER"
else
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] post-fs-data: no daemonize helper for $abi," \
        "falling back to a plain background launch" >> "$LOG" 2>/dev/null
    ( /system/bin/sh "$LAUNCHER" >> "$LOG" 2>&1 & )
fi

exit 0
