package bootoverlay;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Plays a standard {@code bootanimation.zip}: a {@code desc.txt} header plus {@code partN}
 * folders of numbered frames.
 *
 * <p>desc.txt format (as used by AOSP BootAnimation):</p>
 * <pre>
 * 1220 2712 30                 width height fps
 * p 1 0 part0                  play part0 once, no pause
 * p 0 0 part1                  loop part1 until the end of time
 * c 1 0 part2                  play part2 once and hold the last frame
 * </pre>
 *
 * <p>The parts are expanded into one flat frame list, so {@link CanvasOverlay} can play them in
 * order without knowing anything about the zip format. A part with {@code count=0} (infinite) is
 * expanded a bounded number of times so the list stays finite.</p>
 */
public final class BootAnimZipFrameSource implements FrameSource {
    private static final String[] EXTENSIONS = {".png", ".jpg", ".jpeg", ".webp"};
    private static final int MAX_FRAMES = 20000;

    private final ZipFile zip;
    private final String[] entries;
    private final int fps;
    private final int declaredWidth;
    private final int declaredHeight;
    private final Bitmap.Config config;
    private final int loopStart;
    private final int loopLength;
    private volatile boolean reportedDecodeFailure;

    private BootAnimZipFrameSource(ZipFile zip, String[] entries, int fps,
                                   int declaredWidth, int declaredHeight, Bitmap.Config config,
                                   int loopStart, int loopLength) {
        this.zip = zip;
        this.entries = entries;
        this.fps = fps;
        this.declaredWidth = declaredWidth;
        this.declaredHeight = declaredHeight;
        this.config = config;
        this.loopStart = loopStart;
        this.loopLength = loopLength;
    }

    public static BootAnimZipFrameSource open(File file, int fpsFallback) {
        return open(file, fpsFallback, false);
    }

    /**
     * Opens a bootanimation.zip; returns null and logs when it cannot be used.
     *
     * @param rgb565 decode without alpha (faster, half the memory); only for opaque animations
     */
    public static BootAnimZipFrameSource open(File file, int fpsFallback, boolean rgb565) {
        ZipFile zip = null;
        try {
            zip = new ZipFile(file);
            String desc = readDesc(zip);
            if (desc == null) {
                Log.e("zip: " + file.getName() + " has no desc.txt");
                zip.close();
                return null;
            }
            List<String> frames = new ArrayList<String>();
            int[] header = new int[]{0, 0, 0};
            int[] loopInfo = new int[]{-1, 0};
            parseDesc(zip, desc, header, frames, loopInfo);
            if (loopInfo[0] >= 0) {
                loopInfo[1] = frames.size() - loopInfo[0];
            }
            if (frames.isEmpty()) {
                Log.e("zip: " + file.getName() + " has no usable part frames");
                zip.close();
                return null;
            }
            int fps = header[2] > 0 ? header[2] : fpsFallback;
            Log.i("zip: " + file.getName() + " " + header[0] + "x" + header[1] + " fps=" + fps
                    + " frames=" + frames.size() + " (desc.txt + " + countParts(frames)
                    + " part(s), loopStart=" + loopInfo[0] + " loopLength=" + loopInfo[1] + ")");
            return new BootAnimZipFrameSource(zip, frames.toArray(new String[0]), fps,
                    header[0], header[1],
                    rgb565 ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888,
                    loopInfo[0], loopInfo[1]);
        } catch (Throwable t) {
            Log.e("zip: cannot open " + file.getPath(), t);
            if (zip != null) {
                try {
                    zip.close();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
            return null;
        }
    }

    private static int countParts(List<String> frames) {
        int parts = 0;
        String last = null;
        for (String frame : frames) {
            int slash = frame.indexOf('/');
            String folder = slash > 0 ? frame.substring(0, slash) : frame;
            if (!folder.equals(last)) {
                parts++;
                last = folder;
            }
        }
        return parts;
    }

    private static String readDesc(ZipFile zip) throws IOException {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            String lower = name.toLowerCase(Locale.US);
            if (lower.equals("desc.txt") || lower.endsWith("/desc.txt")) {
                InputStreamReader reader = new InputStreamReader(zip.getInputStream(entry), "UTF-8");
                BufferedReader buffered = new BufferedReader(reader);
                StringBuilder text = new StringBuilder();
                try {
                    String line;
                    while ((line = buffered.readLine()) != null && text.length() < 256 * 1024) {
                        text.append(line).append('\n');
                    }
                } finally {
                    buffered.close();
                }
                return text.toString();
            }
        }
        return null;
    }

    private static void parseDesc(ZipFile zip, String desc, int[] header, List<String> frames,
                                  int[] loopInfo) {
        String[] lines = desc.split("\n");
        boolean headerSeen = false;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.length() == 0 || line.startsWith("#")) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            if (!headerSeen) {
                headerSeen = true;
                if (tokens.length >= 3) {
                    header[0] = parseInt(tokens[0], 0);
                    header[1] = parseInt(tokens[1], 0);
                    header[2] = parseInt(tokens[2], 0);
                }
                continue;
            }
            if (tokens.length < 4) {
                continue;
            }
            String type = tokens[0].toLowerCase(Locale.US);
            if (!type.equals("p") && !type.equals("c")) {
                continue;
            }
            int count = parseInt(tokens[1], 1);
            int pause = parseInt(tokens[2], 0);
            String folder = tokens[3];
            List<String> part = listPart(zip, folder);
            if (part.isEmpty()) {
                Log.w("zip: part '" + folder + "' is missing or has no images");
                continue;
            }
            // "p 0" means "repeat forever": the part is played once inside the timeline and
            // everything from its first frame on repeats until the overlay is stopped.
            if (count <= 0 && loopInfo[0] < 0) {
                loopInfo[0] = frames.size();
            }
            int repeat = count <= 0 ? 1 : count;
            for (int r = 0; r < repeat && frames.size() < MAX_FRAMES; r++) {
                for (int i = 0; i < part.size() && frames.size() < MAX_FRAMES; i++) {
                    frames.add(part.get(i));
                }
                if (pause > 0 && header[2] > 0) {
                    int hold = Math.min(pause * header[2], 600);
                    for (int i = 0; i < hold && frames.size() < MAX_FRAMES; i++) {
                        frames.add(part.get(part.size() - 1));
                    }
                }
            }
        }
    }

    private static List<String> listPart(ZipFile zip, String folder) {
        String prefix = folder.endsWith("/") ? folder : folder + "/";
        List<String> matched = new ArrayList<String>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            if (!name.startsWith(prefix)) {
                continue;
            }
            String rest = name.substring(prefix.length());
            if (rest.indexOf('/') >= 0) {
                continue;
            }
            String lower = rest.toLowerCase(Locale.US);
            boolean image = false;
            for (String extension : EXTENSIONS) {
                if (lower.endsWith(extension)) {
                    image = true;
                    break;
                }
            }
            if (image) {
                matched.add(name);
            }
        }
        String[] names = matched.toArray(new String[0]);
        Arrays.sort(names, NaturalOrder.INSTANCE);
        matched.clear();
        for (String name : names) {
            matched.add(name);
        }
        return matched;
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    public int getDeclaredWidth() {
        return declaredWidth;
    }

    public int getDeclaredHeight() {
        return declaredHeight;
    }

    @Override
    public int getFrameCount() {
        return entries.length;
    }

    @Override
    public int getLoopStart() {
        return loopStart;
    }

    @Override
    public int getLoopLength() {
        return loopLength;
    }

    @Override
    public int getFps() {
        return fps;
    }

    @Override
    public Bitmap frameAt(int index, Bitmap reuse) {
        if (entries.length == 0) {
            return null;
        }
        int safeIndex = index % entries.length;
        if (safeIndex < 0) {
            safeIndex += entries.length;
        }
        ZipEntry entry = zip.getEntry(entries[safeIndex]);
        if (entry == null) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = config;
        options.inScaled = false;
        options.inDither = false;
        options.inMutable = true;
        if (reuse != null && !reuse.isRecycled() && reuse.isMutable()) {
            options.inBitmap = reuse;
        }
        Bitmap decoded = decode(entry, options);
        if (decoded == null && options.inBitmap != null) {
            options.inBitmap = null;
            decoded = decode(entry, options);
        }
        if (decoded == null && !reportedDecodeFailure) {
            reportedDecodeFailure = true;
            Log.e("zip: cannot decode " + entries[safeIndex]);
        }
        return decoded;
    }

    private Bitmap decode(ZipEntry entry, BitmapFactory.Options options) {
        InputStream input = null;
        try {
            input = zip.getInputStream(entry);
            return BitmapFactory.decodeStream(input, null, options);
        } catch (Throwable t) {
            Log.d("zip: decode failed for " + entry.getName() + ": " + t);
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
    }

    @Override
    public void close() {
        try {
            zip.close();
        } catch (Throwable ignored) {
            // nothing to do
        }
    }
}
