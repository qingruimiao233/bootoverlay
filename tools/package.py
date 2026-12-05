#!/usr/bin/env python3
"""Package the BootOverlay module payload into a flashable KernelSU/Magisk ZIP.

The archive is written deterministically (fixed timestamps, sorted entries) and stores correct
Unix modes in the zip external attributes, because Magisk/KernelSU execute the hook scripts and
the native helpers straight out of the module directory.

Usage:
    python3 tools/package.py --stage build/stage --out dist/BootOverlay-v1.0.0.zip
"""

import argparse
import hashlib
import os
import stat
import sys
import zipfile

FIXED_DATE = (1980, 1, 1, 0, 0, 0)
PREFERRED_ORDER = [
    "module.prop",
    "customize.sh",
    "post-fs-data.sh",
    "service.sh",
    "uninstall.sh",
]
EXECUTABLE_FILES = {
    "customize.sh",
    "post-fs-data.sh",
    "service.sh",
    "uninstall.sh",
    "files/launcher",
    "files/preview",
    "files/bootanim-patch",
    "files/webui",
    "files/convert-webp",
}
EXECUTABLE_PREFIXES = ("files/bin/",)
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
# Files that must be LF only: shell scripts break on the device when they contain CR.
TEXT_EXTENSIONS = (".sh", ".conf", ".prop", ".html", ".js", ".css", ".json",
                   ".md", ".txt", ".java")
REQUIRED_FILES = [
    "module.prop",
    "customize.sh",
    "post-fs-data.sh",
    "service.sh",
    "uninstall.sh",
    "files/launcher",
    "files/preview",
    "files/bootanim-patch",
    "files/webui",
    "files/convert-webp",
    "files/lib/common.sh",
    "files/runtime/overlay.jar",
    "webroot/index.html",
    "webroot/assets/app.js",
    "webroot/assets/strings.js",
    "webroot/assets/style.css",
    "config/overlay.conf",
    "config/playlist.conf",
    "media/README.txt",
]
SKIP_NAMES = {".DS_Store", "Thumbs.db", "desktop.ini", "__pycache__"}


def read_prop(path, key):
    with open(path, "r", encoding="utf-8") as handle:
        for raw in handle:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            if "=" in line:
                name, value = line.split("=", 1)
                if name.strip() == key:
                    return value.strip()
    return None


def is_executable(relative):
    if relative in EXECUTABLE_FILES:
        return True
    return any(relative.startswith(prefix) for prefix in EXECUTABLE_PREFIXES)


def collect(stage):
    entries = []
    for base, directories, files in os.walk(stage):
        directories[:] = sorted(d for d in directories if d not in SKIP_NAMES)
        for name in sorted(files):
            if name in SKIP_NAMES:
                continue
            full = os.path.join(base, name)
            relative = os.path.relpath(full, stage).replace(os.sep, "/")
            entries.append((relative, full))

    def order(item):
        relative = item[0]
        if relative in PREFERRED_ORDER:
            return (0, PREFERRED_ORDER.index(relative), relative)
        return (1, 0, relative)

    entries.sort(key=order)
    return entries


def write_zip(stage, output):
    entries = collect(stage)
    if not entries:
        raise SystemExit("error: stage directory is empty: %s" % stage)
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for relative, full in entries:
            mode = 0o755 if is_executable(relative) else 0o644
            info = zipfile.ZipInfo(relative, FIXED_DATE)
            info.create_system = 3  # unix
            info.external_attr = (stat.S_IFREG | mode) << 16
            info.compress_type = zipfile.ZIP_DEFLATED
            with open(full, "rb") as handle:
                data = handle.read()
            if relative.endswith(TEXT_EXTENSIONS) and b"\r" in data:
                raise SystemExit("error: CRLF line endings in text entry: %s" % relative)
            archive.writestr(info, data)
    return entries


def verify(archive_path, expected_version):
    problems = []
    with zipfile.ZipFile(archive_path) as archive:
        infos = {info.filename: info for info in archive.infolist()}
        names = list(infos.keys())

        for required in REQUIRED_FILES:
            if required not in infos:
                problems.append("missing required entry: %s" % required)
            elif infos[required].file_size == 0:
                problems.append("empty required entry: %s" % required)

        for abi in ABIS:
            name = "files/bin/daemonize.%s" % abi
            if name not in infos:
                problems.append("missing native helper: %s" % name)
            elif infos[name].file_size < 1024:
                problems.append("native helper looks truncated: %s" % name)

        for relative in sorted(EXECUTABLE_FILES):
            info = infos.get(relative)
            if info is None:
                continue
            mode = (info.external_attr >> 16) & 0o777
            if mode != 0o755:
                problems.append("%s is not 0755 in the archive (mode %o)"
                                % (relative, mode))

        for name in names:
            if name.startswith("/") or "\\" in name or ".." in name.split("/"):
                problems.append("unsafe path in archive: %s" % name)
            info = infos[name]
            if info.filename.endswith("/"):
                problems.append("unexpected directory entry: %s" % name)

        if "module.prop" in infos:
            version = None
            with archive.open("module.prop") as handle:
                for raw in handle.read().decode("utf-8", "replace").splitlines():
                    if raw.strip().startswith("version="):
                        version = raw.split("=", 1)[1].strip()
                        break
            if expected_version and version != expected_version:
                problems.append("module.prop version is %r, expected %r"
                                % (version, expected_version))
        return problems


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main():
    parser = argparse.ArgumentParser(description="Build the BootOverlay module ZIP")
    parser.add_argument("--stage", required=True, help="staged module directory")
    parser.add_argument("--out", required=True, help="output ZIP path")
    parser.add_argument("--expect-version", default=None,
                        help="fail when module.prop has a different version")
    arguments = parser.parse_args()

    stage = os.path.abspath(arguments.stage)
    output = os.path.abspath(arguments.out)
    if not os.path.isdir(stage):
        raise SystemExit("error: stage directory does not exist: %s" % stage)

    os.makedirs(os.path.dirname(output) or ".", exist_ok=True)
    if os.path.exists(output):
        os.remove(output)

    entries = write_zip(stage, output)
    problems = verify(output, arguments.expect_version)
    if problems:
        for problem in problems:
            print("error: %s" % problem, file=sys.stderr)
        raise SystemExit(1)

    total = sum(os.path.getsize(full) for _, full in entries)
    print("packaged %d files, %.1f KiB payload" % (len(entries), total / 1024.0))
    print("archive: %s (%.1f KiB)" % (output, os.path.getsize(output) / 1024.0))
    print("sha256 : %s" % sha256(output))


if __name__ == "__main__":
    main()
