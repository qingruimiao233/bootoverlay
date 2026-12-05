#!/bin/sh
# =============================================================================
#  Builds the BootOverlay runtime (dex jar + native helpers) and packages the
#  flashable module ZIP. Works on Linux, macOS, WSL and Termux.
#
#  Requirements:
#    * JDK 17                     JAVA_HOME or javac on PATH
#    * android.jar                ANDROID_JAR, or ANDROID_SDK_ROOT/platforms/*
#    * d8.jar                     D8_JAR, or ANDROID_SDK_ROOT/build-tools/*/lib
#    * Android NDK                ANDROID_NDK_HOME / ANDROID_NDK_ROOT
#    * python3                    for tools/package.py
#
#  Environment overrides:
#    BOOTOVERLAY_NATIVE_DIR=<dir> use pre-built daemonize.<abi> binaries
#    BOOTOVERLAY_SKIP_TESTS=1     skip the host side tests
#    BOOTOVERLAY_DIST_DIR=<dir>   write the ZIP somewhere else
#
#  Usage: sh tools/build.sh
# =============================================================================
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
MODULE_DIR="$ROOT/module"
RUNTIME_SRC="$ROOT/runtime/src"
TESTS_DIR="$ROOT/tools/tests"
WORK="$ROOT/build"
CLASSES="$WORK/classes"
TEST_CLASSES="$WORK/test-classes"
ARTIFACTS="$WORK/artifacts"
STAGE="$WORK/stage"
NATIVE_OUT="$WORK/native"
NATIVE_PREBUILT="$WORK/native-prebuilt"
DIST="${BOOTOVERLAY_DIST_DIR:-$ROOT/dist}"
API=26
CFLAGS="-O2 -Wall -Wextra -Werror -fPIE -pie -fstack-protector-strong -D_FORTIFY_SOURCE=2 -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"

step() {
    printf '\n==> %s\n' "$1"
}

note() {
    printf '    %s\n' "$1"
}

fail() {
    printf 'error: %s\n' "$1" >&2
    exit 1
}

# ---------------------------------------------------------------- module metadata
[ -f "$MODULE_DIR/module.prop" ] || fail "module.prop not found in $MODULE_DIR"
VERSION=$(grep -m 1 '^version=' "$MODULE_DIR/module.prop" | cut -d= -f2 | tr -d ' \r')
VERSION_CODE=$(grep -m 1 '^versionCode=' "$MODULE_DIR/module.prop" | cut -d= -f2 | tr -d ' \r')
[ -n "$VERSION" ] || fail "module.prop has no version="
[ -n "$VERSION_CODE" ] || fail "module.prop has no versionCode="

step "BootOverlay $VERSION (versionCode $VERSION_CODE)"

# ---------------------------------------------------------------- toolchain
step "Locating the toolchain"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
    JAVAC="$JAVA_HOME/bin/javac"
    JAVA="$JAVA_HOME/bin/java"
else
    JAVAC=$(command -v javac 2>/dev/null || true)
    JAVA=$(command -v java 2>/dev/null || true)
fi
[ -n "$JAVAC" ] && [ -n "$JAVA" ] || fail "javac/java not found (set JAVA_HOME)"
note "JDK: $(dirname "$JAVAC")"

SDK_ROOTS="${ANDROID_SDK_ROOT:-} ${ANDROID_HOME:-}"

if [ -z "${ANDROID_JAR:-}" ]; then
    for root in $SDK_ROOTS; do
        for candidate in "$root"/platforms/android-*/android.jar; do
            [ -f "$candidate" ] && ANDROID_JAR=$candidate && break
        done
        [ -n "${ANDROID_JAR:-}" ] && break
    done
    [ -n "${ANDROID_JAR:-}" ] || ANDROID_JAR="$ROOT/.toolchain/android.jar"
fi
[ -f "${ANDROID_JAR:-}" ] || fail "android.jar not found (set ANDROID_JAR or ANDROID_SDK_ROOT)"
ANDROID_JAR=$(CDPATH= cd -- "$(dirname -- "$ANDROID_JAR")" && pwd)/$(basename -- "$ANDROID_JAR")
note "android.jar: $ANDROID_JAR"

if [ -z "${D8_JAR:-}" ]; then
    for root in $SDK_ROOTS; do
        newest=""
        for candidate in "$root"/build-tools/*/lib/d8.jar; do
            [ -f "$candidate" ] && newest=$candidate
        done
        [ -n "$newest" ] && D8_JAR=$newest && break
    done
    [ -n "${D8_JAR:-}" ] || D8_JAR="$ROOT/.toolchain/d8.jar"
fi
[ -f "${D8_JAR:-}" ] || fail "d8.jar not found (set D8_JAR or ANDROID_SDK_ROOT)"
note "d8.jar: $D8_JAR"

NATIVE_SOURCE_DIR="${BOOTOVERLAY_NATIVE_DIR:-}"
if [ -n "$NATIVE_SOURCE_DIR" ]; then
    [ -d "$NATIVE_SOURCE_DIR" ] || fail "BOOTOVERLAY_NATIVE_DIR is not a directory: $NATIVE_SOURCE_DIR"
    note "native helpers: $NATIVE_SOURCE_DIR (prebuilt)"
else
    NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
    if [ -z "$NDK" ]; then
        for root in $SDK_ROOTS; do
            newest=""
            for candidate in "$root"/ndk/*; do
                [ -d "$candidate" ] && newest=$candidate
            done
            [ -n "$newest" ] && NDK=$newest && break
        done
    fi
    [ -n "$NDK" ] || fail "Android NDK not found (set ANDROID_NDK_HOME or BOOTOVERLAY_NATIVE_DIR)"
    case "$(uname -s)" in
        Linux) HOST_TAG=linux-x86_64 ;;
        Darwin) HOST_TAG=darwin-x86_64 ;;
        *) fail "unsupported build host: $(uname -s) (use tools/build.ps1 on Windows)" ;;
    esac
    CC_DIR="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
    [ -d "$CC_DIR" ] || fail "NDK compiler directory missing: $CC_DIR"
    note "NDK: $NDK"
fi

# ---------------------------------------------------------------- work tree
step "Preparing the work tree"
rm -rf "$CLASSES" "$TEST_CLASSES" "$ARTIFACTS" "$STAGE" "$NATIVE_OUT" "$NATIVE_PREBUILT"
mkdir -p "$CLASSES" "$TEST_CLASSES" "$ARTIFACTS" "$STAGE"

# ---------------------------------------------------------------- compile runtime
step "Compiling the Java runtime"
SOURCE_LIST="$WORK/sources.txt"
find "$RUNTIME_SRC" -name '*.java' | sort > "$SOURCE_LIST"
[ -s "$SOURCE_LIST" ] || fail "no Java sources under $RUNTIME_SRC"
note "$(wc -l < "$SOURCE_LIST" | tr -d ' ') source files"
# Word splitting is intentional: the paths never contain spaces in this tree.
# shellcheck disable=SC2046
"$JAVAC" -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -encoding UTF-8 \
    -Xlint:-options -d "$CLASSES" $(cat "$SOURCE_LIST")

# ---------------------------------------------------------------- host tests
if [ "${BOOTOVERLAY_SKIP_TESTS:-0}" != "1" ]; then
    step "Running host side tests"
    "$JAVAC" -encoding UTF-8 -classpath "$CLASSES" -d "$TEST_CLASSES" \
        "$TESTS_DIR/bootoverlay/HostTests.java"
    mkdir -p "$WORK/test-tmp"
    "$JAVA" -cp "$CLASSES:$TEST_CLASSES" bootoverlay.HostTests "$WORK/test-tmp" \
        "$MODULE_DIR/config/overlay.conf"
fi

# ---------------------------------------------------------------- dex
step "Dexing the runtime with d8"
CLASS_LIST="$WORK/classes.txt"
find "$CLASSES" -name '*.class' | sort > "$CLASS_LIST"
RUNTIME_JAR="$ARTIFACTS/overlay.jar"
# shellcheck disable=SC2046
"$JAVA" -Xmx1g -cp "$D8_JAR" com.android.tools.r8.D8 --min-api "$API" --release \
    --lib "$ANDROID_JAR" --output "$RUNTIME_JAR" $(cat "$CLASS_LIST")
[ -f "$RUNTIME_JAR" ] || fail "d8 did not produce $RUNTIME_JAR"

if command -v python3 >/dev/null 2>&1; then
    python3 - "$RUNTIME_JAR" <<'PY'
import sys, zipfile
path = sys.argv[1]
with zipfile.ZipFile(path) as archive:
    names = archive.namelist()
    if "classes.dex" not in names:
        raise SystemExit("error: overlay.jar does not contain classes.dex")
    print("    overlay.jar: %d bytes, classes.dex %d bytes"
          % (len(open(path, "rb").read()), archive.getinfo("classes.dex").file_size))
PY
fi

# ---------------------------------------------------------------- native helpers
step "Building the native helpers"
if [ -n "$NATIVE_SOURCE_DIR" ]; then
    mkdir -p "$NATIVE_PREBUILT"
    for abi in arm64-v8a armeabi-v7a x86_64 x86; do
        [ -f "$NATIVE_SOURCE_DIR/daemonize.$abi" ] \
            || fail "prebuilt helper missing: $NATIVE_SOURCE_DIR/daemonize.$abi"
        cp "$NATIVE_SOURCE_DIR/daemonize.$abi" "$NATIVE_PREBUILT/daemonize.$abi"
    done
    NATIVE_DIR="$NATIVE_PREBUILT"
else
    mkdir -p "$NATIVE_OUT"
    NATIVE_DIR="$NATIVE_OUT"
    for spec in \
        "arm64-v8a:aarch64-linux-android" \
        "armeabi-v7a:armv7a-linux-androideabi" \
        "x86_64:x86_64-linux-android" \
        "x86:i686-linux-android"
    do
        abi=${spec%%:*}
        target=${spec#*:}
        compiler="$CC_DIR/$target$API-clang"
        [ -x "$compiler" ] || fail "NDK compiler missing: $compiler"
        # shellcheck disable=SC2086
        "$compiler" $CFLAGS -o "$NATIVE_OUT/daemonize.$abi" "$ROOT/native/daemonize.c"
    done
fi
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
    size=$(wc -c < "$NATIVE_DIR/daemonize.$abi" | tr -d ' ')
    [ "$size" -ge 1024 ] || fail "native helper looks wrong: daemonize.$abi ($size bytes)"
    note "daemonize.$abi: $size bytes"
done

# ---------------------------------------------------------------- stage
step "Staging the module payload"
cp -R "$MODULE_DIR/." "$STAGE/"
mkdir -p "$STAGE/files/runtime" "$STAGE/files/bin"
cp "$RUNTIME_JAR" "$STAGE/files/runtime/overlay.jar"
# Cache busting for the WebUI: assets/app.js?v=<module version>
if [ -f "$STAGE/webroot/index.html" ]; then
    sed -i "s/@VERSION@/$VERSION/g" "$STAGE/webroot/index.html"
fi
cp "$NATIVE_DIR"/daemonize.* "$STAGE/files/bin/"
note "staged at $STAGE"

# ---------------------------------------------------------------- package
step "Packaging the flashable ZIP"
command -v python3 >/dev/null 2>&1 || fail "python3 is required to package the module"
mkdir -p "$DIST"
ZIP="$DIST/BootOverlay-$VERSION.zip"
python3 "$ROOT/tools/package.py" --stage "$STAGE" --out "$ZIP" --expect-version "$VERSION"

rm -rf "$STAGE"

printf '\nBootOverlay %s built successfully\n' "$VERSION"
printf '  zip     : %s\n' "$ZIP"
printf '  runtime : %s\n' "$RUNTIME_JAR"
printf '  helpers : %s\n' "$NATIVE_DIR"
printf '  flash it with KernelSU / Magisk / APatch, then reboot.\n'
