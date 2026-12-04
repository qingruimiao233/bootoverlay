package bootoverlay;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Parser for {@code config/playlist.conf}.
 *
 * <p>One animation per line, played top to bottom:</p>
 * <pre>
 * # source|start|delay_ms|duration_ms
 * media/anim1.zip|boot|0|0
 * media/sample|after|3000|10000
 * </pre>
 *
 * <ul>
 *   <li>{@code source}: {@code media/x.zip} (bootanimation.zip) or {@code media/dir} (PNG frames)</li>
 *   <li>{@code start}: {@code boot} = start with the stock boot animation (first item),
 *       {@code after} = start {@code delay_ms} after the stock animation disappeared,
 *       {@code prev} = start {@code delay_ms} after the previous item finished</li>
 *   <li>{@code duration_ms}: 0 = play the whole source, &gt;0 = hand over to the next item after
 *       that many milliseconds</li>
 *   <li>{@code loop_until_boot} (optional, 5th field): 1 = loop this item until the phone reaches
 *       the system, finish the loop that is playing, then continue with the next item</li>
 *   <li>{@code loop_count} (optional, 6th field): 0 = default (play once), N &gt;= 2 = play the
 *       item N times, then continue. Ignored when loop_until_boot is 1.</li>
 * </ul>
 */
final class PlaylistPlan {
    /** Start together with the stock boot animation (only meaningful for the first item). */
    static final int START_BOOT = 0;
    /** Start delayMs after the stock boot animation disappeared. */
    static final int START_AFTER_BOOT = 1;
    /** Start delayMs after the previous playlist item finished. */
    static final int START_AFTER_PREVIOUS = 2;

    static final class Item {
        final String source;
        final int startMode;
        final int delayMs;
        final int durationMs;
        /** Loop until the phone reaches the system, then hand over at the next loop boundary. */
        final boolean loopUntilBoot;
        /** 0 = play once; N &gt;= 2 = repeat the item N times. Ignored when loopUntilBoot. */
        final int loopCount;

        Item(String source, int startMode, int delayMs, int durationMs, boolean loopUntilBoot,
             int loopCount) {
            this.source = source;
            this.startMode = startMode;
            this.delayMs = delayMs;
            this.durationMs = durationMs;
            this.loopUntilBoot = loopUntilBoot;
            this.loopCount = loopCount;
        }

        @Override
        public String toString() {
            String mode;
            if (startMode == START_AFTER_PREVIOUS) {
                mode = "prev+" + delayMs + "ms";
            } else if (startMode == START_AFTER_BOOT) {
                mode = "after-boot+" + delayMs + "ms";
            } else {
                mode = "boot";
            }
            return source + " (" + mode + ", "
                    + (loopUntilBoot ? "loop-until-boot"
                            : (durationMs > 0 ? durationMs + "ms" : "full"))
                    + (loopCount > 1 ? ", loop x" + loopCount : "") + ")";
        }
    }

    private PlaylistPlan() {
    }

    static List<Item> load(File file) {
        List<Item> items = new ArrayList<Item>();
        if (file == null || !file.isFile()) {
            Log.w("playlist: " + file + " does not exist");
            return items;
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.length() == 0 || line.startsWith("#")) {
                    continue;
                }
                String[] fields = line.split("\\|");
                if (fields.length < 4) {
                    Log.w("playlist: ignoring malformed line: " + abbreviate(line));
                    continue;
                }
                String source = fields[0].trim();
                String start = fields[1].trim().toLowerCase(java.util.Locale.US);
                int delay = parseInt(fields[2], 0);
                int duration = parseInt(fields[3], 0);
                boolean loopUntilBoot = fields.length >= 5 && "1".equals(fields[4].trim());
                int loopCount = fields.length >= 6 ? parseInt(fields[5], 0) : 0;
                if (loopCount < 0) {
                    loopCount = 0;
                }
                if (loopCount > 1000) {
                    loopCount = 1000;
                }
                if (source.length() == 0 || source.indexOf("..") >= 0) {
                    Log.w("playlist: ignoring unsafe source: " + source);
                    continue;
                }
                int startMode;
                if (start.equals("after")) {
                    startMode = START_AFTER_BOOT;
                } else if (start.equals("prev")) {
                    startMode = START_AFTER_PREVIOUS;
                } else {
                    if (!start.equals("boot")) {
                        Log.w("playlist: unsupported start mode '" + start + "', using boot");
                    }
                    startMode = START_BOOT;
                }
                if (delay < 0) {
                    delay = 0;
                }
                if (duration < 0) {
                    duration = 0;
                }
                items.add(new Item(source, startMode, delay, duration, loopUntilBoot, loopCount));
            }
        } catch (Throwable t) {
            Log.e("playlist: cannot read " + file.getPath(), t);
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
        // Only the first animation may start with the stock animation; everything after it
        // starts when the previous one finished, otherwise several items would race at boot.
        for (int i = 1; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.startMode != START_AFTER_PREVIOUS) {
                Log.w("playlist: item " + (i + 1) + " may not start at boot, using 'prev'");
                items.set(i, new Item(item.source, START_AFTER_PREVIOUS, item.delayMs,
                        item.durationMs, item.loopUntilBoot, item.loopCount));
            }
        }
        Log.i("playlist: " + items.size() + " item(s) from " + file.getPath());
        return items;
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static String abbreviate(String text) {
        return text.length() <= 70 ? text : text.substring(0, 70) + "...";
    }
}
