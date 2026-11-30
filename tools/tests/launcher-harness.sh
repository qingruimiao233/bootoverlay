#!/bin/bash
# Host-side harness for module/files/launcher.
# Runs on a Linux host: rewrites the Android paths to fakes and checks the control flow.
# usage: bash launcher_harness.sh <path-to-BootOverlay-repo>
set -u
REPO=${1:?repo path required}
LAUNCHER="$REPO/module/files/launcher"
WORK=/tmp/bootoverlay-harness
PASS=0
FAIL=0

rm -rf "$WORK"
mkdir -p "$WORK/fake" "$WORK/module/config" "$WORK/module/files/runtime"
printf 'placeholder-dex' > "$WORK/module/files/runtime/overlay.jar"

cat > "$WORK/fake/getprop" <<'EOF'
#!/bin/sh
[ -r "$HARNESS_PROPS" ] || exit 0
grep "^$1=" "$HARNESS_PROPS" | head -n 1 | cut -d= -f2-
EOF
chmod +x "$WORK/fake/getprop"

cat > "$WORK/fake/app_process" <<'EOF'
#!/bin/sh
{
    echo "INVOKED"
    for arg in "$@"; do echo "ARG|$arg"; done
    echo "ENV|CLASSPATH|$CLASSPATH"
    echo "ENV|NO_ADDR_COMPAT_LAYOUT_FIXUP|$NO_ADDR_COMPAT_LAYOUT_FIXUP"
    echo "ENV|LD_LIBRARY_PATH|$LD_LIBRARY_PATH"
} > "$HARNESS_RESULT"
exit 0
EOF
chmod +x "$WORK/fake/app_process"

sed -e "s#/system/bin/getprop#$WORK/fake/getprop#g" \
    -e "s#/system/bin/app_process64#$WORK/fake/app_process#g" \
    -e "s#/system/bin/app_process32#$WORK/fake/app_process#g" \
    -e "s#/system/bin/app_process#$WORK/fake/app_process#g" \
    "$LAUNCHER" > "$WORK/launcher_test.sh"

export HARNESS_PROPS="$WORK/props"
export HARNESS_RESULT="$WORK/result.txt"
export BOOTOVERLAY_DIR="$WORK/module"
export BOOTOVERLAY_LOG="$WORK/run.log"

default_config() {
    cat > "$WORK/module/config/overlay.conf" <<'EOF'
# config used by the harness
enabled=1
debug=1
image.enabled=1
image.fps=15
video.enabled = 0
wait_for_bootanim=1
bootanim_wait_timeout_ms=400
surfaceflinger_timeout_ms=400
EOF
}

reset_state() {
    rm -f "$WORK/result.txt" "$WORK/run.log" "$WORK/props"
    rm -rf "$WORK/module/run"
    default_config
}

ok() {
    echo "  PASS  $1"
    PASS=$((PASS + 1))
}

no() {
    echo "  FAIL  $1"
    FAIL=$((FAIL + 1))
}

expect() { # label expected actual
    if [ "$2" = "$3" ]; then
        ok "$1"
    else
        no "$1 (expected '$2', got '$3')"
    fi
}

expect_log() { # label pattern
    if grep -q "$2" "$WORK/run.log" 2>/dev/null; then
        ok "$1"
    else
        no "$1 (log: $(tail -n 3 "$WORK/run.log" 2>/dev/null | tr '\n' '|'))"
    fi
}

expect_no_log() { # label pattern
    if grep -q "$2" "$WORK/run.log" 2>/dev/null; then
        no "$1"
    else
        ok "$1"
    fi
}

run_launcher() {
    sh "$WORK/launcher_test.sh"
    LAST_EXIT=$?
}

echo "== case 1: disabled in config =="
reset_state
cat > "$WORK/module/config/overlay.conf" <<'EOF'
enabled=0
wait_for_bootanim=1
EOF
printf 'init.svc.surfaceflinger=running\ninit.svc.bootanim=running\n' > "$WORK/props"
run_launcher
expect "exit code" "0" "$LAST_EXIT"
expect "does not start app_process" "absent" "$([ -f "$WORK/result.txt" ] && echo present || echo absent)"
expect_log "logs the disabled reason" "disabled in the config"

echo "== case 2: normal start while the boot animation runs =="
reset_state
printf 'init.svc.surfaceflinger=running\ninit.svc.bootanim=running\n' > "$WORK/props"
run_launcher
expect "exit code" "0" "$LAST_EXIT"
expect "starts app_process" "present" "$([ -f "$WORK/result.txt" ] && echo present || echo absent)"
expect "passes the parent dir argument" "1" "$(grep -c '^ARG|/system/bin$' "$WORK/result.txt")"
expect "passes the main class" "1" "$(grep -c '^ARG|bootoverlay.Main$' "$WORK/result.txt")"
expect "passes --module" "1" "$(grep -c "^ARG|$WORK/module\$" "$WORK/result.txt")"
expect "passes --config" "1" "$(grep -c "^ARG|$WORK/module/config/overlay.conf\$" "$WORK/result.txt")"
expect "passes --width" "1" "$(grep -c '^ARG|--width$' "$WORK/result.txt")"
expect "passes numeric width and height" "2" "$(grep -cE '^ARG\|[0-9]{3,}$' "$WORK/result.txt")"
expect "passes --display-id" "1" "$(grep -c '^ARG|--display-id$' "$WORK/result.txt")"
expect "exports CLASSPATH to the jar" "1" "$(grep -c '^ENV|CLASSPATH|.*overlay.jar$' "$WORK/result.txt")"
expect "sets NO_ADDR_COMPAT_LAYOUT_FIXUP" "1" "$(grep -c '^ENV|NO_ADDR_COMPAT_LAYOUT_FIXUP|1$' "$WORK/result.txt")"
expect "exports LD_LIBRARY_PATH" "1" "$(grep -c '^ENV|LD_LIBRARY_PATH|/system/' "$WORK/result.txt")"
expect "writes the pid file" "present" "$([ -r "$WORK/module/run/overlay.pid" ] && echo present || echo absent)"
expect_log "logs the boot animation detection" "boot animation is running"

echo "== case 3: boot already completed =="
reset_state
printf 'sys.boot_completed=1\ninit.svc.surfaceflinger=running\n' > "$WORK/props"
run_launcher
expect "exit code" "0" "$LAST_EXIT"
expect "does not start app_process" "absent" "$([ -f "$WORK/result.txt" ] && echo present || echo absent)"
expect_log "logs the completion reason" "already finished"

echo "== case 4: no boot animation, timeout then start anyway =="
reset_state
printf 'init.svc.surfaceflinger=running\n' > "$WORK/props"
START=$(date +%s%N)
run_launcher
END=$(date +%s%N)
expect "exit code" "0" "$LAST_EXIT"
expect "still starts app_process" "present" "$([ -f "$WORK/result.txt" ] && echo present || echo absent)"
expect_log "logs the timeout" "no boot animation after"
ELAPSED_MS=$(( (END - START) / 1000000 ))
if [ "$ELAPSED_MS" -ge 400 ]; then
    ok "waited at least the configured timeout (${ELAPSED_MS}ms)"
else
    no "waited at least the configured timeout (${ELAPSED_MS}ms)"
fi

echo "== case 5: SurfaceFlinger never starts =="
reset_state
printf 'sys.boot_completed=0\n' > "$WORK/props"
run_launcher
if [ "$LAST_EXIT" -ne 0 ]; then ok "exits non-zero"; else no "exits non-zero (got $LAST_EXIT)"; fi
expect "does not start app_process" "absent" "$([ -f "$WORK/result.txt" ] && echo present || echo absent)"
expect_log "logs the SurfaceFlinger timeout" "SurfaceFlinger did not start"

echo "== case 6: missing runtime jar =="
reset_state
printf 'init.svc.surfaceflinger=running\ninit.svc.bootanim=running\n' > "$WORK/props"
mv "$WORK/module/files/runtime/overlay.jar" "$WORK/overlay.jar.bak"
run_launcher
if [ "$LAST_EXIT" -ne 0 ]; then ok "exits non-zero"; else no "exits non-zero (got $LAST_EXIT)"; fi
expect_log "logs the missing jar" "runtime jar is missing"
mv "$WORK/overlay.jar.bak" "$WORK/module/files/runtime/overlay.jar"

echo "== case 7: padded keys, comments and wait_for_bootanim=false =="
reset_state
printf 'init.svc.surfaceflinger=running\ninit.svc.bootanim=running\n' > "$WORK/props"
cat > "$WORK/module/config/overlay.conf" <<'EOF'
# comment line
; another comment
VRAM=1
  enabled = 1
  wait_for_bootanim = false
surfaceflinger_timeout_ms = 500
EOF
run_launcher
expect "exit code" "0" "$LAST_EXIT"
expect "starts app_process" "present" "$([ -f "$WORK/result.txt" ] && echo present || echo absent)"
expect_no_log "does not wait for the animation" "boot animation is running"

echo
echo "passed: $PASS  failed: $FAIL"
[ "$FAIL" -eq 0 ]
