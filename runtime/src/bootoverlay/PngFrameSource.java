package bootoverlay;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Plays a directory of images as an animated sequence.
 *
 * <p>Frames are decoded on demand and the decoder output buffer is reused whenever the next file
 * has the same dimensions. Allocating a fresh 1080p bitmap 15 times per second during boot causes
 * avoidable GC pauses, so reuse matters here.</p>
 */
public final class PngFrameSource implements FrameSource {
    private static final String[] EXTENSIONS = {".png", ".jpg", ".jpeg", ".webp"};

    private final File[] frames;
    private final int fps;
    private Bitmap reusable;
    private boolean reportedReuseFallback;
    private boolean reportedDecodeFailure;

    private PngFrameSource(File[] frames, int fps) {
        this.frames = frames;
        this.fps = fps;
    }

    /**
     * Scans a directory for frames.
     *
     * @return the source, or null when the directory is missing or contains no supported files
     */
    public static PngFrameSource scan(File directory, int fps) {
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
            String lower = entry.getName().toLowerCase(java.util.Locale.US);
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
                + " fps=" + fps);
        return new PngFrameSource(ordered, fps);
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
    public Bitmap frameAt(int index) {
        if (frames.length == 0) {
            return null;
        }
        int safeIndex = index % frames.length;
        if (safeIndex < 0) {
            safeIndex += frames.length;
        }
        File file = frames[safeIndex];

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inScaled = false;
        options.inDither = false;
        // Decoded bitmaps are immutable by default, and inBitmap can only reuse a mutable one.
        // Keeping every decoded frame mutable is what makes the reuse below effective.
        options.inMutable = true;
        Bitmap reuse = reusable;
        if (reuse != null && !reuse.isRecycled() && reuse.isMutable()) {
            options.inBitmap = reuse;
        }

        Bitmap decoded = null;
        try {
            decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Throwable t) {
            // inBitmap is only a hint; an incompatible size throws on some releases
            if (!reportedReuseFallback) {
                reportedReuseFallback = true;
                Log.d("image: bitmap reuse rejected (" + t + "), decoding without it");
            }
        }
        if (decoded == null && options.inBitmap != null) {
            options.inBitmap = null;
            try {
                decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            } catch (Throwable t) {
                Log.w("image: decode failed for " + file.getName() + ": " + t);
            }
        }
        if (decoded == null) {
            if (!reportedDecodeFailure) {
                reportedDecodeFailure = true;
                Log.e("image: could not decode " + file.getAbsolutePath());
            }
            return null;
        }
        reusable = decoded;
        return decoded;
    }

    @Override
    public void close() {
        if (reusable != null && !reusable.isRecycled()) {
            reusable.recycle();
        }
        reusable = null;
    }
}
