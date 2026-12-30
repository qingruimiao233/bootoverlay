#!/system/bin/sh
# =============================================================================
#  BootOverlay shared shell helpers.
#
#  Sourced by the module scripts:
#      LIB=${BOOTOVERLAY_DIR:-/data/adb/modules/bootoverlay}/files/lib/common.sh
#      . "$LIB"
#
#  Nothing here runs at load time; every helper is a function, so sourcing has no
#  side effects beyond defining names.
# =============================================================================

# CPU ABI of the device (for example arm64-v8a). Prints an empty string when unknown.
bo_abi() {
    abilist=$(getprop ro.product.cpu.abilist 2>/dev/null)
    [ -n "$abilist" ] || abilist=$(getprop ro.product.cpu.abi 2>/dev/null)
    printf '%s' "${abilist%%,*}"
}

# Picks the best app_process binary and prepares the environment it needs.
# Sets BO_APP (the binary) and BO_LIBDIR; exports the usual app_process variables.
# Callers run this in the current shell, so the exports apply to the following exec.
#   bo_runtime_env "<jar path>" ["<abi>"]
bo_runtime_env() {
    bo_jar=$1
    bo_abi_name=${2:-$(bo_abi)}
    [ -n "$bo_abi_name" ] || bo_abi_name=arm64-v8a
    case "$bo_abi_name" in
        arm64-v8a|x86_64) bo_libdir=lib64 ;;
        *) bo_libdir=lib ;;
    esac
    if [ -x /system/bin/app_process64 ] \
            && { [ "$bo_abi_name" = "arm64-v8a" ] || [ "$bo_abi_name" = "x86_64" ]; }; then
        bo_app=/system/bin/app_process64
    elif [ -x /system/bin/app_process32 ]; then
        bo_app=/system/bin/app_process32
    else
        bo_app=/system/bin/app_process
        bo_libdir=lib
    fi
    BO_APP=$bo_app
    BO_LIBDIR=$bo_libdir
    # Keep the default linker namespace (see launcher): overriding LD_LIBRARY_PATH prevents
    # /system/lib64/libwilhelm.so from finding /system_ext/lib64/libaudiocloudctrl.so on
    # HyperOS Android 17.
    unset LD_LIBRARY_PATH
    export ANDROID_ROOT=/system
    export ANDROID_DATA=/data
    export CLASSPATH="$bo_jar"
    export NO_ADDR_COMPAT_LAYOUT_FIXUP=1
}

# True when /proc/<pid>/cmdline still belongs to the overlay runtime.
bo_pid_is_overlay() {
    case "${1:-}" in
        ''|*[!0-9]*) return 1 ;;
    esac
    [ -r "/proc/$1/cmdline" ] || return 1
    tr '\000' ' ' < "/proc/$1/cmdline" 2>/dev/null | grep -q bootoverlay
}

# Prints the live overlay PID from <pidfile>; returns non-zero when it is stale.
bo_overlay_pid() {
    [ -r "${1:-}" ] || return 1
    bo_pid=$(cat "$1" 2>/dev/null)
    bo_pid_is_overlay "$bo_pid" || return 1
    printf '%s' "$bo_pid"
}
