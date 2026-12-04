package bootoverlay;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Batch converts a frame directory to WebP.
 *
 * <p>Used by the WebUI "格式转换" card: WebP files are much smaller than PNG and decode faster,
 * which takes load off the frame decoder during boot. The converter runs in its own process
 * started by {@code files/convert-webp} and reports progress through a small status file so the
 * WebUI can poll it without blocking the command bridge.</p>
 *
 * <p>usage: {@code ConvertWebp <srcDir> <dstDir> <quality> <statusFile>}</p>
 */
public final class ConvertWebp {
    private static final String[] EXTENSIONS = {".png", ".jpg", ".jpeg", ".webp"};

    public static void main(String[] args) {
        if (args.length < 4) {
            System.err.println("usage: ConvertWebp <srcDir> <dstDir> <quality> <statusFile>");
            System.exit(2);
        }
        File source = new File(args[0]);
        File target = new File(args[1]);
        int quality = clamp(parseInt(args[2], 80), 1, 100);
        File status = new File(args[3]);

        writeStatus(status, "starting", 0, 0, target.getPath(), "");
        try {
            List<File> frames = listFrames(source);
            if (frames.isEmpty()) {
                writeStatus(status, "failed", 0, 0, target.getPath(),
                        "source directory has no png/jpg frames");
                System.exit(3);
            }
            if (!target.isDirectory() && !target.mkdirs()) {
                writeStatus(status, "failed", 0, frames.size(), target.getPath(),
                        "cannot create " + target.getPath());
                System.exit(4);
            }
            int done = 0;
            int skipped = 0;
            for (int i = 0; i < frames.size(); i++) {
                File frame = frames.get(i);
                String base = baseName(frame.getName());
                File output = new File(target, base + ".webp");
                if (output.isFile() && output.length() > 0
                        && output.lastModified() >= frame.lastModified()) {
                    done++;
                    skipped++;
                } else {
                    Bitmap bitmap = decode(frame);
                    if (bitmap == null) {
                        skipped++;
                    } else {
                        boolean ok;
                        try {
                            ok = compress(bitmap, quality, output);
                        } finally {
                            bitmap.recycle();
                        }
                        if (ok) {
                            done++;
                        } else {
                            skipped++;
                        }
                    }
                }
                writeStatus(status, "running", done, frames.size(), target.getPath(), "");
            }
            writeStatus(status, "done", done, frames.size(), target.getPath(),
                    skipped > 0 ? skipped + " frame(s) skipped" : "");
            System.exit(0);
        } catch (Throwable t) {
            writeStatus(status, "failed", 0, 0, target.getPath(), String.valueOf(t));
            System.exit(1);
        }
    }

    private static List<File> listFrames(File directory) {
        List<File> matched = new ArrayList<File>();
        File[] entries = directory.listFiles();
        if (entries == null) {
            return matched;
        }
        for (int i = 0; i < entries.length; i++) {
            File entry = entries[i];
            if (entry == null || !entry.isFile()) {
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
        File[] sorted = matched.toArray(new File[0]);
        Arrays.sort(sorted, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return NaturalOrder.INSTANCE.compare(a.getName(), b.getName());
            }
        });
        return Arrays.asList(sorted);
    }

    private static Bitmap decode(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inScaled = false;
        options.inDither = false;
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean compress(Bitmap bitmap, int quality, File output) {
        try {
            return compressWith(bitmap, Bitmap.CompressFormat.WEBP_LOSSY, quality, output);
        } catch (Throwable lossyMissing) {
            try {
                return compressWith(bitmap, Bitmap.CompressFormat.WEBP, quality, output);
            } catch (Throwable t) {
                return false;
            }
        }
    }

    private static boolean compressWith(Bitmap bitmap, Bitmap.CompressFormat format, int quality,
                                        File output) {
        FileOutputStream stream = null;
        try {
            stream = new FileOutputStream(output);
            boolean ok = bitmap.compress(format, quality, stream);
            stream.flush();
            return ok;
        } catch (Throwable t) {
            return false;
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static void writeStatus(File status, String state, int done, int total,
                                    String target, String error) {
        Writer writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(status, false), "UTF-8");
            writer.write("state=" + state + "\n");
            writer.write("pid=" + android.os.Process.myPid() + "\n");
            writer.write("done=" + done + "\n");
            writer.write("total=" + total + "\n");
            writer.write("target=" + target + "\n");
            writer.write("error=" + (error == null ? "" : error) + "\n");
        } catch (Throwable ignored) {
            // the status file is best effort
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }
}
