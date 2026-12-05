#!/system/bin/sh
# =============================================================================
#  BootOverlay - installer (Magisk / KernelSU / APatch)
# =============================================================================

ui_print " "
ui_print "  ================================"
ui_print "        BootOverlay"
ui_print "       开机动画叠加层"
ui_print "  ================================"
ui_print " "

# Magisk, KernelSU and APatch all export set_perm/set_perm_recursive, but a minimal installer
# implementation may not. Fall back to plain chmod so the module still ends up with usable
# permissions instead of a half-installed directory.
if ! command -v set_perm >/dev/null 2>&1; then
    # set_perm <path> <owner> <group> <mode>
    set_perm() {
        chmod "$4" "$1" 2>/dev/null
    }
    # set_perm_recursive <path> <owner> <group> <dir mode> <file mode>
    set_perm_recursive() {
        find "$1" -type d -exec chmod "$4" {} + 2>/dev/null
        find "$1" -type f -exec chmod "$5" {} + 2>/dev/null
    }
fi

[ -f "$MODPATH/module.prop" ] || abort "! module.prop is missing, the ZIP is broken"

version=$(grep -m 1 '^version=' "$MODPATH/module.prop" | cut -d= -f2)
ui_print "- 版本: ${version:-unknown}"

# ---------------------------------------------------------------- integrity
ui_print "- 检查运行时文件"
if [ ! -s "$MODPATH/files/runtime/overlay.jar" ]; then
    abort "! files/runtime/overlay.jar 缺失或为空，安装包不完整"
fi
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
    if [ ! -s "$MODPATH/files/bin/daemonize.$abi" ]; then
        abort "! files/bin/daemonize.$abi 缺失，安装包不完整"
    fi
done
ui_print "  - 运行时与守护进程完整"

# ---------------------------------------------------------------- upgrade in place
# Module updates replace the whole module directory, which used to throw away the
# user's config and media. Copy them over from the installed version first.
OLD_MODULE=/data/adb/modules/bootoverlay
if [ "$OLD_MODULE" != "$MODPATH" ] && [ -f "$OLD_MODULE/config/overlay.conf" ]; then
    ui_print "- 检测到旧版本，保留原有配置与媒体文件"
    cp -f "$OLD_MODULE/config/overlay.conf" "$MODPATH/config/overlay.conf" 2>/dev/null
    if [ -d "$OLD_MODULE/media" ]; then
        # Hard links are instant on the same /data/adb filesystem; fall back to a real copy
        # when the two module directories live on different mounts.
        if ! cp -a -l "$OLD_MODULE/media/." "$MODPATH/media/" 2>/dev/null; then
            cp -rf "$OLD_MODULE/media/." "$MODPATH/media/" 2>/dev/null
        fi
    fi
    # Playlist and any extra config files the user created survive the update too; the ZIP
    # ships a default playlist.conf that would otherwise reset the user's playlist.
    if [ -d "$OLD_MODULE/config" ]; then
        for cfg in "$OLD_MODULE"/config/*.conf; do
            [ -f "$cfg" ] || continue
            cp -f "$cfg" "$MODPATH/config/" 2>/dev/null
        done
    fi
    # The boot animation patch remembers its baseline in run/. Without these files the next
    # --force patch would treat the already patched zip as the original desc.txt.
    mkdir -p "$MODPATH/run" 2>/dev/null
    for state in "$OLD_MODULE/run/bootanim-patch.state" "$OLD_MODULE/run/bootanim-patch.orig-desc"; do
        [ -f "$state" ] || continue
        cp -f "$state" "$MODPATH/run/" 2>/dev/null
    done
fi

# ---------------------------------------------------------------- screen size
ui_print "- 读取屏幕分辨率"
screen_size=$(wm size 2>/dev/null | head -n 1)
screen_size=${screen_size##*: }
width=${screen_size%x*}
height=${screen_size#*x}
case "$width" in ''|*[!0-9]*) width=1080 ;; esac
case "$height" in ''|*[!0-9]*) height=2400 ;; esac
[ "$width" -ge 240 ] 2>/dev/null || width=1080
[ "$width" -le 8192 ] 2>/dev/null || width=1080
[ "$height" -ge 240 ] 2>/dev/null || height=2400
[ "$height" -le 8192 ] 2>/dev/null || height=2400
ui_print "  - ${width} x ${height}"

config="$MODPATH/config/overlay.conf"
if [ -f "$config" ]; then
    sed -i "s/^fallback_width=.*/fallback_width=$width/" "$config" 2>/dev/null
    sed -i "s/^fallback_height=.*/fallback_height=$height/" "$config" 2>/dev/null
    ui_print "  - 已写入当前分辨率"
fi

# ---------------------------------------------------------------- permissions
ui_print "- 设置文件权限"
# Only the module's own files. media/ holds the user's animations (often thousands of frames and
# hundreds of MB); walking it with the manager's set_perm_recursive (chown+chmod+chcon per file)
# made this step take minutes - measured ~115 s for 2000 files. The runtime reads media/ as root,
# so their mode does not matter.
find "$MODPATH" -path "$MODPATH/media" -prune -o -type d -exec chmod 0755 {} + 2>/dev/null
find "$MODPATH" -path "$MODPATH/media" -prune -o -type d -exec chown 0:0 {} + 2>/dev/null
find "$MODPATH" -path "$MODPATH/media" -prune -o -type f -exec chmod 0644 {} + 2>/dev/null
find "$MODPATH" -path "$MODPATH/media" -prune -o -type f -exec chown 0:0 {} + 2>/dev/null
[ -d "$MODPATH/media" ] && set_perm "$MODPATH/media" 0 0 0755
set_perm "$MODPATH/post-fs-data.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755
set_perm "$MODPATH/files/launcher" 0 0 0755
set_perm "$MODPATH/files/preview" 0 0 0755
set_perm "$MODPATH/files/bootanim-patch" 0 0 0755
set_perm "$MODPATH/files/webui" 0 0 0755
set_perm "$MODPATH/files/convert-webp" 0 0 0755
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
    if [ -f "$MODPATH/files/bin/daemonize.$abi" ]; then
        set_perm "$MODPATH/files/bin/daemonize.$abi" 0 0 0755
    fi
done
set_perm "$MODPATH/files/runtime/overlay.jar" 0 0 0644

# ---------------------------------------------------------------- optional boot animation patch
if grep -q '^bootanim_patch=1' "$MODPATH/config/overlay.conf" 2>/dev/null; then
    ui_print "- 开机动画补丁已开启，重新生成补丁文件"
    if [ -x /system/bin/app_process64 ]; then
        APP=/system/bin/app_process64
        LIBDIR=lib64
    else
        APP=/system/bin/app_process
        [ -x "$APP" ] || APP=/system/bin/app_process32
        LIBDIR=lib
    fi
    LD_LIBRARY_PATH="/system/$LIBDIR:/system/$LIBDIR/hw:/vendor/$LIBDIR"
    CLASSPATH="$MODPATH/files/runtime/overlay.jar"
    ANDROID_ROOT=/system
    ANDROID_DATA=/data
    NO_ADDR_COMPAT_LAYOUT_FIXUP=1
    export LD_LIBRARY_PATH CLASSPATH ANDROID_ROOT ANDROID_DATA NO_ADDR_COMPAT_LAYOUT_FIXUP
    "$APP" /system/bin bootoverlay.BootAnimPatcher \
        --module "$MODPATH" --config "$MODPATH/config/overlay.conf" --force 2>&1 \
        | while IFS= read -r line; do ui_print "  $line"; done
fi

# ---------------------------------------------------------------- summary
frames=$(ls "$MODPATH/media/sample" 2>/dev/null | wc -l | tr -d ' ')
ui_print "- 示例动画: ${frames:-0} 帧"

ui_print " "
ui_print "- 安装完成，重启手机生效"
ui_print "- 配置: /data/adb/modules/bootoverlay/config/overlay.conf"
ui_print "- 内容: /data/adb/modules/bootoverlay/media/"
ui_print "- 日志: $MODDIR/log/bootoverlay.log"
ui_print "- 升级模块前请备份自定义的 media/ 与 config/"
ui_print " "
