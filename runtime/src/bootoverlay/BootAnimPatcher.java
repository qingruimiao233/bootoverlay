package bootoverlay;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Optional patch for the stock boot animation zip.
 *
 * <p>The stock animation on many phones is a one-shot clip whose duration is baked into
 * {@code desc.txt} (for example {@code p 1 0 part0}). This class copies the animation into the
 * module as a Magisk/KernelSU overlay with only {@code desc.txt} rewritten:</p>
 *
 * <ul>
 *   <li>{@code loop} - {@code p 0 0 part} makes the animation repeat until the system signals
 *       {@code service.bootanim.exit}, which removes the black gap between the end of the
 *       animation and the launcher;</li>
 *   <li>{@code repeat N} - {@code p N 0 part} plays the animation N times, a deterministic way to
 *       lengthen (or shorten) the second screen.</li>
 * </ul>
 *
 * <p>Everything is opt-in ({@code bootanim_patch=1}): the source path differs per firmware, so
 * the zip is detected, the result is verified, and nothing is written when the switch is off.</p>
 */
public final class BootAnimPatcher {
    public static final String DESC_ENTRY = "desc.txt";

    /** Known stock locations, in the order Android/AOSP and common ROMs look them up. */
    private static final String[] CANDIDATES = {
            "/product/media/bootanimation.zip",
            "/system/media/bootanimation.zip",
            "/oem/media/bootanimation.zip",
            "/system_ext/media/bootanimation.zip",
            "/vendor/media/bootanimation.zip",
    };

    private static final String STATE_NAME = "run/bootanim-patch.state";
    /** Original desc.txt, kept because once the overlay is mounted the stock file is hidden. */
    private static final String BASE_NAME = "run/bootanim-patch.orig-desc";
    private static final long MAX_FILE_BYTES = 256L * 1024L * 1024L;

    private BootAnimPatcher() {
    }

    /** Outcome of {@link #ensure}. */
    public static final class Result {
        public boolean changed;
        public boolean active;
        public String sourcePath = "";
        public String overlayPath = "";
        public String message = "";
        public String description = "";

        @Override
        public String toString() {
            return message + (sourcePath.length() > 0 ? " source=" + sourcePath : "")
                    + (overlayPath.length() > 0 ? " overlay=" + overlayPath : "")
                    + " active=" + active;
        }
    }

    // ------------------------------------------------------------------ public API

    /**
     * Creates (or removes) the patched overlay so it takes effect on the next boot.
     *
     * @param force rebuild even when the recorded state looks up to date
     */
    public static Result ensure(Config config, File moduleDir, boolean force) {
        Result result = new Result();
        boolean enabled = config.getBoolean("bootanim_patch", false);
        File stateFile = new File(moduleDir, STATE_NAME);

        if (!enabled) {
            String removed = removeGenerated(moduleDir);
            result.message = removed == null
                    ? "bootanim_patch is off, nothing to do"
                    : "bootanim_patch is off, removed " + removed;
            return result;
        }

        String mode = normalizeMode(config.getText("bootanim_patch_mode", "loop"));
        int repeat = config.getInt("bootanim_repeat", 2, 1, 100);

        File source = resolveSource(config, stateFile);
        if (source == null) {
            result.message = "no boot animation zip found in " + join(CANDIDATES);
            return result;
        }
        result.sourcePath = source.getAbsolutePath();

        String overlayRelative = mapToOverlayPath(source);
        if (overlayRelative == null) {
            result.message = "cannot overlay " + source.getAbsolutePath()
                    + " (only /system, /product, /system_ext, /vendor and /oem are supported)";
            return result;
        }
        File overlayFile = new File(moduleDir, overlayRelative);
        result.overlayPath = overlayFile.getAbsolutePath();

        File baseFile = new File(moduleDir, BASE_NAME);
        String originalDesc = loadBaseDesc(baseFile, source);
        if (originalDesc == null) {
            result.message = "cannot read " + DESC_ENTRY + " from " + source;
            return result;
        }
        StringBuilder notes = new StringBuilder();
        String patchedDesc = transformDesc(originalDesc, mode, repeat, notes);
        result.description = notes.toString();
        if (patchedDesc == null) {
            result.message = "unsupported " + DESC_ENTRY + ": " + notes;
            return result;
        }

        if (!force && stateMatches(stateFile, source, mode, repeat, overlayFile, patchedDesc)) {
            result.active = isActive(source, patchedDesc);
            result.message = "patch is up to date (" + mode
                    + (repeat > 0 && "repeat".equals(mode) ? " x" + repeat : "") + ")"
                    + (result.active ? ", active now" : ", waiting for the next boot");
            return result;
        }

        try {
            writePatchedZip(source, patchedDesc, overlayFile);
        } catch (Throwable t) {
            result.message = "failed to write " + overlayFile + ": " + t;
            deleteQuietly(overlayFile);
            return result;
        }

        String verification = verify(source, overlayFile, patchedDesc);
        if (verification != null) {
            deleteQuietly(overlayFile);
            result.message = "verification failed: " + verification;
            return result;
        }

        saveBaseDesc(baseFile, source, originalDesc, moduleDir);
        writeState(stateFile, source, mode, repeat, overlayRelative);
        result.changed = true;
        result.active = isActive(source, patchedDesc);
        result.message = "patched " + mode
                + (repeat > 0 && "repeat".equals(mode) ? " x" + repeat : "")
                + ", takes effect on the next boot";
        if (result.description.length() > 0) {
            result.message = result.message + " (" + result.description + ")";
        }
        return result;
    }

    /** Human readable status for {@code files/bootanim-patch status}. */
    public static String status(Config config, File moduleDir) {
        StringBuilder builder = new StringBuilder();
        File stateFile = new File(moduleDir, STATE_NAME);
        boolean enabled = config.getBoolean("bootanim_patch", false);
        builder.append("bootanim_patch=").append(enabled ? "1" : "0").append('\n');
        builder.append("mode=").append(normalizeMode(config.getText("bootanim_patch_mode", "loop")))
                .append(" repeat=").append(config.getInt("bootanim_repeat", 2, 1, 100)).append('\n');

        String configured = config.getText("bootanim_zip", "");
        builder.append("configured zip=")
                .append(configured.length() == 0 ? "(auto)" : configured).append('\n');
        String effective = detectEffectiveZip();
        builder.append("zip used by the running animation=")
                .append(effective == null ? "(none detected)" : effective).append('\n');

        File source = resolveSource(config, stateFile);
        builder.append("source=")
                .append(source == null ? "(not found)" : source.getAbsolutePath()).append('\n');
        if (source != null) {
            String relative = mapToOverlayPath(source);
            File baseFile = new File(moduleDir, BASE_NAME);
            String baseDesc = loadBaseDesc(baseFile, source);
            builder.append("original desc.txt (base)=")
                    .append(baseDesc == null ? "(unreadable)" : baseDesc.replace("\n", " | "))
                    .append('\n');
            builder.append("overlay=")
                    .append(relative == null ? "(unsupported path)" : relative).append('\n');
            builder.append("overlay exists=")
                    .append(relative != null && new File(moduleDir, relative).isFile() ? "yes" : "no")
                    .append('\n');
            StringBuilder notes = new StringBuilder();
            String patched = baseDesc == null ? null : transformDesc(baseDesc, normalizeMode(
                    config.getText("bootanim_patch_mode", "loop")),
                    config.getInt("bootanim_repeat", 2, 1, 100), notes);
            builder.append("patched desc.txt=")
                    .append(patched == null ? "(unsupported: " + notes + ")"
                            : patched.replace("\n", " | ")).append('\n');
            if (relative != null) {
                builder.append("active now=")
                        .append(isActive(source, patched) ? "yes" : "no")
                        .append('\n');
            }
        }
        return builder.toString();
    }

    /** Deletes a generated overlay and its state file; the original desc.txt is kept. */
    public static String removeGenerated(File moduleDir) {
        File stateFile = new File(moduleDir, STATE_NAME);
        List<String> removed = new ArrayList<String>();
        if (stateFile.isFile()) {
            String overlay = readStateValue(stateFile, "overlay");
            if (overlay != null && overlay.length() > 0) {
                File file = new File(moduleDir, overlay);
                if (file.isFile() && file.delete()) {
                    removed.add(file.getAbsolutePath());
                    pruneEmptyParents(file, moduleDir);
                }
            }
            if (stateFile.delete()) {
                removed.add(stateFile.getAbsolutePath());
            }
        }
        return removed.isEmpty() ? null : join(removed.toArray(new String[0]));
    }

    /** Like {@link #removeGenerated} but also forgets the remembered original desc.txt. */
    public static String reset(File moduleDir) {
        String removed = removeGenerated(moduleDir);
        File baseFile = new File(moduleDir, BASE_NAME);
        if (baseFile.isFile() && baseFile.delete()) {
            removed = (removed == null ? "" : removed + ", ") + baseFile.getAbsolutePath();
        }
        return removed;
    }

    // ------------------------------------------------------------------ desc.txt handling

    /** Normalizes the configured mode to {@code loop} or {@code repeat}. */
    static String normalizeMode(String configured) {
        String mode = configured == null ? "" : configured.trim().toLowerCase(Locale.US);
        if ("repeat".equals(mode) || "times".equals(mode)) {
            return "repeat";
        }
        return "loop";
    }

    /**
     * Rewrites {@code desc.txt}.
     *
     * @return the new content, or null when the file cannot be handled
     */
    static String transformDesc(String original, String mode, int repeat, StringBuilder notes) {
        if (original == null || original.trim().length() == 0) {
            notes.append("empty desc.txt");
            return null;
        }
        String[] lines = original.split("\r?\n");
        List<String> output = new ArrayList<String>();
        int lastPlayIndex = -1;
        boolean headerSeen = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.length() == 0) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            if (!headerSeen && !isPartLine(tokens)) {
                output.add(line);
                headerSeen = true;
                continue;
            }
            if (isPartLine(tokens)) {
                char type = tokens[0].charAt(0);
                int count;
                try {
                    count = Integer.parseInt(tokens[1]);
                } catch (NumberFormatException e) {
                    notes.append("bad count in '").append(line).append("'; ");
                    count = 1;
                }
                int pause = 0;
                try {
                    pause = Integer.parseInt(tokens[2]);
                } catch (NumberFormatException ignored) {
                    // keep 0
                }
                if ("repeat".equals(mode) && count > 0) {
                    long multiplied = (long) count * Math.max(1, repeat);
                    count = multiplied > 1000L ? 1000 : (int) multiplied;
                }
                output.add("p " + count + " " + pause + " " + tokens[3]);
                if (type == 'p') {
                    lastPlayIndex = output.size() - 1;
                }
                continue;
            }
            output.add(line);
        }

        if (output.size() < 2) {
            notes.append("no animation parts found");
            return null;
        }
        if ("loop".equals(mode)) {
            if (lastPlayIndex < 0) {
                notes.append("no 'p' part to loop; original:\n").append(original.trim());
                return null;
            }
            String[] tokens = output.get(lastPlayIndex).split("\\s+");
            output.set(lastPlayIndex, "p 0 " + tokens[2] + " " + tokens[3]);
        }

        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < output.size(); i++) {
            builder.append(output.get(i)).append('\n');
        }
        if ("loop".equals(mode)) {
            notes.append("loop: the animation repeats until the system signals exit");
        } else {
            notes.append("repeat x").append(Math.max(1, repeat))
                    .append(": the animation plays that many times, then exits");
        }
        return builder.toString();
    }

    private static boolean isPartLine(String[] tokens) {
        if (tokens == null || tokens.length < 4) {
            return false;
        }
        if (!"p".equals(tokens[0]) && !"c".equals(tokens[0])) {
            return false;
        }
        try {
            Integer.parseInt(tokens[1]);
            Integer.parseInt(tokens[2]);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ zip handling

    private static String readDesc(File zip) throws IOException {
        ZipFile archive = new ZipFile(zip);
        try {
            ZipEntry entry = archive.getEntry(DESC_ENTRY);
            if (entry == null) {
                throw new IOException("no " + DESC_ENTRY + " entry");
            }
            InputStream input = archive.getInputStream(entry);
            try {
                return new String(readAll(input), "UTF-8");
            } finally {
                input.close();
            }
        } finally {
            archive.close();
        }
    }

    /**
     * Rewrites the animation into the module directory. Everything except {@code desc.txt} is
     * copied as stored data, so the 30 MB copy is a plain byte copy instead of a re-compression.
     */
    private static void writePatchedZip(File source, String patchedDesc, File output)
            throws IOException {
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("cannot create " + parent);
        }
        File temporary = new File(output.getPath() + ".tmp");
        deleteQuietly(temporary);

        byte[] descBytes = patchedDesc.getBytes("UTF-8");
        CRC32 descCrc = new CRC32();
        descCrc.update(descBytes);

        ZipFile input = new ZipFile(source);
        ZipOutputStream out = null;
        try {
            out = new ZipOutputStream(new BufferedOutputStream(
                    new FileOutputStream(temporary), 128 * 1024));
            byte[] buffer = new byte[128 * 1024];
            Enumeration<? extends ZipEntry> entries = input.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) {
                    continue;
                }
                ZipEntry copy = new ZipEntry(name);
                copy.setTime(entry.getTime());
                copy.setMethod(ZipEntry.STORED);
                if (DESC_ENTRY.equals(name)) {
                    copy.setSize(descBytes.length);
                    copy.setCompressedSize(descBytes.length);
                    copy.setCrc(descCrc.getValue());
                    out.putNextEntry(copy);
                    out.write(descBytes);
                    out.closeEntry();
                    continue;
                }
                long size = entry.getSize();
                long crc = entry.getCrc();
                if (size < 0 || crc < 0) {
                    throw new IOException("unsupported compressed entry without size/crc: " + name);
                }
                if (size > MAX_FILE_BYTES) {
                    throw new IOException("entry too large: " + name);
                }
                copy.setSize(size);
                copy.setCompressedSize(size);
                copy.setCrc(crc);
                out.putNextEntry(copy);
                InputStream in = input.getInputStream(entry);
                try {
                    int read;
                    long total = 0;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        total += read;
                    }
                    if (total != size) {
                        throw new IOException("short read for " + name + ": " + total + "/" + size);
                    }
                } finally {
                    in.close();
                }
                out.closeEntry();
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // reported by the verification step
                }
            }
            input.close();
        }

        if (!temporary.renameTo(output)) {
            deleteQuietly(temporary);
            throw new IOException("cannot publish " + output);
        }
    }

    /** @return null when the generated archive looks right, otherwise the problem */
    private static String verify(File source, File output, String patchedDesc) {
        if (!output.isFile() || output.length() < 1024) {
            return "output is missing or too small";
        }
        try {
            ZipFile expected = new ZipFile(source);
            ZipFile actual = new ZipFile(output);
            try {
                int expectedEntries = 0;
                Enumeration<? extends ZipEntry> entries = expected.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    expectedEntries++;
                    ZipEntry copied = actual.getEntry(entry.getName());
                    if (copied == null) {
                        return "missing entry " + entry.getName();
                    }
                    if (!DESC_ENTRY.equals(entry.getName())) {
                        if (copied.getSize() != entry.getSize() || copied.getCrc() != entry.getCrc()) {
                            return "entry changed: " + entry.getName();
                        }
                    }
                }
                int actualEntries = 0;
                entries = actual.entries();
                while (entries.hasMoreElements()) {
                    if (!entries.nextElement().isDirectory()) {
                        actualEntries++;
                    }
                }
                if (actualEntries != expectedEntries) {
                    return "entry count " + actualEntries + " != " + expectedEntries;
                }
                String desc = readDesc(output);
                if (!patchedDesc.equals(desc)) {
                    return "desc.txt did not round-trip";
                }
            } finally {
                actual.close();
                expected.close();
            }
        } catch (Throwable t) {
            return String.valueOf(t);
        }
        return null;
    }

    // ------------------------------------------------------------------ state / paths

    /**
     * A rewrite is skipped when the recorded state still describes exactly what is on disk and
     * what the current configuration would produce. Sizes are not compared: once the overlay is
     * mounted the stock path serves our own file.
     */
    private static boolean stateMatches(File stateFile, File source, String mode, int repeat,
                                        File overlayFile, String expectedDesc) {
        if (!stateFile.isFile() || !overlayFile.isFile()) {
            return false;
        }
        String path = readStateValue(stateFile, "source");
        String savedMode = readStateValue(stateFile, "mode");
        String savedRepeat = readStateValue(stateFile, "repeat");
        if (!source.getAbsolutePath().equals(path)
                || !mode.equals(savedMode)
                || !String.valueOf(repeat).equals(savedRepeat)) {
            return false;
        }
        try {
            return expectedDesc.equals(readDesc(overlayFile));
        } catch (Throwable t) {
            return false;
        }
    }

    /** Loads the original desc.txt: from the saved base when it belongs to the same zip. */
    static String loadBaseDesc(File baseFile, File source) {
        if (baseFile.isFile()) {
            try {
                String content = new String(readAll(new FileInputStream(baseFile)), "UTF-8");
                int separator = content.indexOf("\n---\n");
                if (separator > 0) {
                    String header = content.substring(0, separator);
                    String savedSource = null;
                    String[] lines = header.split("\r?\n");
                    for (int i = 0; i < lines.length; i++) {
                        int equals = lines[i].indexOf('=');
                        if (equals > 0 && "source".equals(lines[i].substring(0, equals).trim())) {
                            savedSource = lines[i].substring(equals + 1).trim();
                        }
                    }
                    if (source.getAbsolutePath().equals(savedSource)) {
                        return content.substring(separator + "\n---\n".length());
                    }
                }
            } catch (Throwable ignored) {
                // fall back to reading the zip
            }
        }
        try {
            return readDesc(source);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void saveBaseDesc(File baseFile, File source, String desc, File moduleDir) {
        try {
            File parent = baseFile.getParentFile();
            if (parent != null && !parent.isDirectory()) {
                parent.mkdirs();
            }
            StringBuilder builder = new StringBuilder();
            builder.append("source=").append(source.getAbsolutePath()).append('\n');
            builder.append("---\n");
            builder.append(desc);
            BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(baseFile));
            try {
                out.write(builder.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable t) {
            Log.w("bootanim: cannot save the original desc.txt: " + t);
        }
    }

    private static void writeState(File stateFile, File source, String mode, int repeat,
                                   String overlayRelative) {
        File parent = stateFile.getParentFile();
        if (parent != null && !parent.isDirectory()) {
            parent.mkdirs();
        }
        StringBuilder builder = new StringBuilder();
        builder.append("source=").append(source.getAbsolutePath()).append('\n');
        builder.append("sourceSize=").append(source.length()).append('\n');
        builder.append("sourceMtime=").append(source.lastModified()).append('\n');
        builder.append("mode=").append(mode).append('\n');
        builder.append("repeat=").append(repeat).append('\n');
        builder.append("overlay=").append(overlayRelative).append('\n');
        builder.append("generatedAt=").append(System.currentTimeMillis()).append('\n');
        try {
            BufferedOutputStream out = new BufferedOutputStream(
                    new FileOutputStream(stateFile));
            try {
                out.write(builder.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable t) {
            Log.w("bootanim: cannot write " + stateFile + ": " + t);
        }
    }

    private static String readStateValue(File stateFile, String key) {
        try {
            String content = new String(readAll(new FileInputStream(stateFile)), "UTF-8");
            String[] lines = content.split("\r?\n");
            for (int i = 0; i < lines.length; i++) {
                int equals = lines[i].indexOf('=');
                if (equals > 0 && lines[i].substring(0, equals).trim().equals(key)) {
                    return lines[i].substring(equals + 1).trim();
                }
            }
        } catch (Throwable ignored) {
            // treated as missing
        }
        return null;
    }

    /** Maps a stock path to the module overlay path understood by Magisk/KernelSU. */
    static String mapToOverlayPath(File source) {
        String path = source.getAbsolutePath();
        String name = source.getName();
        if (path.startsWith("/system/media/")) {
            return "system/media/" + name;
        }
        if (path.startsWith("/product/media/")) {
            return "system/product/media/" + name;
        }
        if (path.startsWith("/system_ext/media/")) {
            return "system/system_ext/media/" + name;
        }
        if (path.startsWith("/vendor/media/")) {
            return "system/vendor/media/" + name;
        }
        if (path.startsWith("/oem/media/")) {
            return "system/oem/media/" + name;
        }
        return null;
    }

    /** Reads the zip path the boot animation process actually mapped. */
    static String detectEffectiveZip() {
        File proc = new File("/proc");
        File[] processes = proc.listFiles();
        if (processes == null) {
            return null;
        }
        String found = null;
        for (int i = 0; i < processes.length; i++) {
            String name = processes[i].getName();
            if (name.length() == 0 || !Character.isDigit(name.charAt(0))) {
                continue;
            }
            File maps = new File(processes[i], "maps");
            if (!maps.isFile() || !maps.canRead()) {
                continue;
            }
            try {
                String content = new String(readAll(new FileInputStream(maps)), "UTF-8");
                String[] lines = content.split("\n");
                for (int l = 0; l < lines.length; l++) {
                    int marker = lines[l].indexOf("bootanimation.zip");
                    if (marker < 0) {
                        continue;
                    }
                    int start = lines[l].lastIndexOf(' ', marker);
                    if (start < 0) {
                        continue;
                    }
                    String path = lines[l].substring(start + 1, marker + "bootanimation.zip".length());
                    if (path.startsWith("/") && new File(path).isFile()) {
                        found = path;
                    }
                }
            } catch (Throwable ignored) {
                // unreadable maps are normal for other processes
            }
        }
        return found;
    }

    /** @return the pid of the running bootanimation process, or null */
    public static String findBootAnimationPid() {
        File proc = new File("/proc");
        File[] processes = proc.listFiles();
        if (processes == null) {
            return null;
        }
        for (int i = 0; i < processes.length; i++) {
            String name = processes[i].getName();
            if (name.length() == 0 || !Character.isDigit(name.charAt(0))) {
                continue;
            }
            File cmdline = new File(processes[i], "cmdline");
            if (!cmdline.isFile() || !cmdline.canRead()) {
                continue;
            }
            try {
                String content = new String(readAll(new FileInputStream(cmdline)), "UTF-8");
                if (content.indexOf("bootanimation") >= 0 && content.indexOf("BootOverlay") < 0) {
                    return name;
                }
            } catch (Throwable ignored) {
                // unreadable cmdline
            }
        }
        return null;
    }

    private static File resolveSource(Config config, File stateFile) {
        String configured = config.getText("bootanim_zip", "").trim();
        if (configured.length() > 0) {
            File file = new File(configured);
            if (file.isFile() && file.canRead()) {
                return file;
            }
            Log.w("bootanim: configured zip is not readable: " + configured);
        }
        String saved = readStateValue(stateFile, "source");
        if (saved != null && saved.length() > 0) {
            File file = new File(saved);
            if (file.isFile() && file.canRead()) {
                return file;
            }
        }
        String effective = detectEffectiveZip();
        if (effective != null) {
            return new File(effective);
        }
        for (int i = 0; i < CANDIDATES.length; i++) {
            File file = new File(CANDIDATES[i]);
            if (file.isFile() && file.canRead()) {
                return file;
            }
        }
        return null;
    }

    /**
     * True when the stock path already serves the patched zip. Sizes cannot be compared: a stored
     * rewrite of the same animation is byte sized identically when desc.txt keeps its length, so
     * the cheap and accurate check is to read desc.txt back from the live path.
     */
    static boolean isActive(File target, String expectedDesc) {
        if (expectedDesc == null) {
            return false;
        }
        try {
            return target.isFile() && expectedDesc.equals(readDesc(target));
        } catch (Throwable t) {
            return false;
        }
    }

    private static void pruneEmptyParents(File file, File stopAt) {
        File current = file.getParentFile();
        String stop = stopAt.getAbsolutePath();
        while (current != null && current.getAbsolutePath().startsWith(stop)
                && !current.getAbsolutePath().equals(stop)) {
            String[] children = current.list();
            if (children == null || children.length > 0) {
                return;
            }
            if (!current.delete()) {
                return;
            }
            current = current.getParentFile();
        }
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[64 * 1024];
        int read;
        while ((read = input.read(chunk)) > 0) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.isFile()) {
            file.delete();
        }
    }

    private static String join(String[] values) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(values[i]);
        }
        return builder.toString();
    }

    // ------------------------------------------------------------------ command line

    /** Entry point for {@code files/bootanim-patch}. */
    public static void main(String[] args) {
        String modulePath = "/data/adb/modules/bootoverlay";
        String configPath = null;
        boolean statusOnly = false;
        boolean force = false;
        boolean remove = false;
        boolean reset = false;
        for (int i = 0; i < args.length; i++) {
            if ("--module".equals(args[i]) && i + 1 < args.length) {
                modulePath = args[++i];
            } else if ("--config".equals(args[i]) && i + 1 < args.length) {
                configPath = args[++i];
            } else if ("--status".equals(args[i])) {
                statusOnly = true;
            } else if ("--force".equals(args[i])) {
                force = true;
            } else if ("--remove".equals(args[i])) {
                remove = true;
            } else if ("--reset".equals(args[i])) {
                reset = true;
            }
        }

        File moduleDir = new File(modulePath);
        Config config;
        try {
            config = Config.load(new File(moduleDir, "config/overlay.conf"));
        } catch (Throwable t) {
            System.out.println("cannot read config: " + t);
            config = Config.empty();
        }
        if (configPath != null) {
            try {
                config = Config.load(new File(configPath));
            } catch (Throwable t) {
                System.out.println("cannot read " + configPath + ": " + t);
            }
        }

        if (statusOnly) {
            System.out.print(status(config, moduleDir));
            return;
        }
        if (reset) {
            String removed = reset(moduleDir);
            System.out.println(removed == null ? "nothing to reset" : "removed " + removed);
            return;
        }
        if (remove) {
            String removed = removeGenerated(moduleDir);
            System.out.println(removed == null ? "nothing to remove" : "removed " + removed);
            return;
        }
        Result result = ensure(config, moduleDir, force);
        System.out.println(result.toString());
        if (result.changed) {
            System.out.println("reboot to apply the patched boot animation");
        }
    }
}
