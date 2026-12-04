package bootoverlay;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Plays a directory of images as an animated sequence.
 *
 * <p>Frames are decoded on demand; the decoder can be called from several threads at once because
 * the bitmap to reuse is passed in by the caller instead of being kept in a field.</p>
 */
public final class PngFrameSource implements FrameSource {
    private static final String[] EXTENSIONS = {".png", ".jpg", ".jpeg", ".webp"};

    private final File[] frames;
    private final int fps;
    private final Bitmap.Config config;
    private volatile boolean reportedReuseFallback;
    private volatile boolean reportedDecodeFailure;

    private PngFrameSource(File[] frames, int fps, Bitmap.Config config) {
        this.frames = frames;
        this.fps = fps;
        this.config = config;
    }

    public static PngFrameSource scan(File directory, int fps) {
        return scan(directory, fps, false);
    }

    /**
     * Scans a directory for frames.
     *
     * @param rgb565 decode without an alpha channel: faster and half the memory, but transparent
     *               pixels become opaque (only for animations that are fully opaque)
     * @return the source, or null when the directory is missing or contains no supported files
     */
    public static PngFrameSource scan(File directory, int fps, boolean rgb565) {
        if (directory == null || !directory.isDirectory()) {
            Log.e("image: not a directory: " + directory);
            return null;
        }
        File[] entries = directory.listFiles();
        if (entries == null) {
            Log.e("image: cannot list " + directory);
            return null;
        }
        List<File> matched = new ArrayList<File>();
        for (int i = 0; i < entries.length; i++) {
            File entry = entries[i];
            if (entry == null || !entry.isFile() || entry.getName().startsWith(".")) {
                continue;
            }
            String lower = entry.getName().toLowerCase(Locale.US);
            for (int e = 0; e < EXTENSIONS.length; e++) {
                if (lower.endsWith(EXTENSIONS[e])) {
                    matched.add(entry);
                    break;
                }
            }
        }
        if (matched.isEmpty()) {
            Log.e("image: no .png/.jpg/.webp frames in " + directory);
            return null;
        }
        String[] names = new String[matched.size()];
        for (int i = 0; i < matched.size(); i++) {
            names[i] = matched.get(i).getName();
        }
        Arrays.sort(names, NaturalOrder.INSTANCE);
        File[] ordered = new File[names.length];
        for (int i = 0; i < names.length; i++) {
            ordered[i] = new File(directory, names[i]);
        }
        Log.i("image: " + ordered.length + " frames from " + directory.getPath()
                + " (" + names[0] + " ... " + names[names.length - 1] + ")"
                + " fps=" + fps + " config=" + (rgb565 ? "RGB_565" : "ARGB_8888"));
        return new PngFrameSource(ordered, fps, rgb565 ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888);
    }

    @Override
    public int getFrameCount() {
        return frames.length;
    }

    @Override
    public int getFps() {
        return fps;
    }

    @Override
    public Bitmap frameAt(int index, Bitmap reuse) {
        if (frames.length == 0) {
            return null;
        }
        int safeIndex = index % frames.length;
        if (safeIndex < 0) {
            safeIndex += frames.length;
        }
        File file = frames[safeIndex];

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = config;
        options.inScaled = false;
        options.inDither = false;
        // Decoded bitmaps are immutable by default, and inBitmap can only reuse a mutable one.
        // Keeping every decoded frame mutable is what makes the reuse below effective.
        options.inMutable = true;
        if (reuse != null && !reuse.isRecycled() && reuse.isMutable()) {
            options.inBitmap = reuse;
        }

        Bitmap decoded = decode(file, options);
        if (decoded == null && options.inBitmap != null) {
            options.inBitmap = null;
            decoded = decode(file, options);
        }
        if (decoded == null && !reportedDecodeFailure) {
            reportedDecodeFailure = true;
            Log.e("image: could not decode " + file.getAbsolutePath());
        }
        return decoded;
    }

    private static Bitmap decode(File file, BitmapFactory.Options options) {
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Throwable t) {
            // inBitmap is only a hint; an incompatible size throws on some releases
            return null;
        }
    }

    @Override
    public void close() {
        // nothing to release: the caller owns the decoded bitmaps
    }
}
