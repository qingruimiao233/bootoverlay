#!/bin/bash
# Host-side harness for module/customize.sh.
# Simulates a module manager install: extracts nothing (the caller passes a staged module dir),
# provides ui_print/abort/wm stubs and checks that the config is patched and permissions are set.
# usage: bash customize_harness.sh <path-to-module-dir>
set -u
MODDIR=${1:?module directory required}
WORK=/tmp/bootoverlay-install
PASS=0
FAIL=0

# A previous run may have left unreadable directories behind (the installer changes modes).
chmod -R u+rwX "$WORK" 2>/dev/null
rm -rf "$WORK"
mkdir -p "$WORK/bin" "$WORK/module"
cp -R "$MODDIR/." "$WORK/module/"
chmod -R u+rwx "$WORK/module"

cat > "$WORK/bin/wm" <<'EOF'
#!/bin/sh
if [ "$1" = "size" ]; then
    echo "Physical size: 1440x3200"
fi
EOF
chmod +x "$WORK/bin/wm"
export PATH="$WORK/bin:$PATH"

cat > "$WORK/installer.sh" <<'EOF'
ui_print() {
    echo "ui_print: $*"
}

abort() {
    echo "ABORT: $*"
    exit 9
}

MODPATH=$HARNESS_MODPATH
. "$HARNESS_MODPATH/customize.sh"
EOF

ok() {
    echo "  PASS  $1"
    PASS=$((PASS + 1))
}

no() {
    echo "  FAIL  $1"
    FAIL=$((FAIL + 1))
}

run_install() {
    HARNESS_MODPATH="$WORK/module" sh "$WORK/installer.sh"
    LAST_EXIT=$?
}

echo "== install succeeds =="
run_install > "$WORK/output.txt" 2>&1
if [ "$LAST_EXIT" -eq 0 ]; then ok "installer exits 0"; else
    no "installer exits 0 (got $LAST_EXIT)"
    cat "$WORK/output.txt"
fi
if grep -q "安装完成" "$WORK/output.txt"; then ok "prints the summary"; else no "prints the summary"; fi
if grep -q "1440 x 3200" "$WORK/output.txt"; then ok "reads the screen size"; else
    no "reads the screen size"
fi

CONFIG="$WORK/module/config/overlay.conf"
if grep -q '^fallback_width=1440$' "$CONFIG"; then ok "writes fallback_width"; else
    no "writes fallback_width"
fi
if grep -q '^fallback_height=3200$' "$CONFIG"; then ok "writes fallback_height"; else
    no "writes fallback_height"
fi
if grep -q '^image.dir=media/sample$' "$CONFIG"; then ok "keeps unrelated keys"; else
    no "keeps unrelated keys"
fi

MODE_POST=$(stat -c '%a' "$WORK/module/post-fs-data.sh")
MODE_LAUNCHER=$(stat -c '%a' "$WORK/module/files/launcher")
MODE_JAR=$(stat -c '%a' "$WORK/module/files/runtime/overlay.jar")
MODE_CONFIG=$(stat -c '%a' "$CONFIG")
if [ "$MODE_POST" = "755" ]; then ok "post-fs-data.sh is 0755"; else no "post-fs-data.sh is 0755 ($MODE_POST)"; fi
if [ "$MODE_LAUNCHER" = "755" ]; then ok "launcher is 0755"; else no "launcher is 0755 ($MODE_LAUNCHER)"; fi
if [ "$MODE_JAR" = "644" ]; then ok "overlay.jar is 0644"; else no "overlay.jar is 0644 ($MODE_JAR)"; fi
if [ "$MODE_CONFIG" = "644" ]; then ok "config is 0644"; else no "config is 0644 ($MODE_CONFIG)"; fi

echo "== install aborts when the runtime is missing =="
rm -f "$WORK/module/files/runtime/overlay.jar"
run_install > "$WORK/output2.txt" 2>&1
if [ "$LAST_EXIT" -ne 0 ]; then ok "aborts without a runtime"; else no "aborts without a runtime"; fi
if grep -q "overlay.jar" "$WORK/output2.txt"; then ok "explains the missing runtime"; else
    no "explains the missing runtime"
fi

echo
echo "passed: $PASS  failed: $FAIL"
[ "$FAIL" -eq 0 ]
