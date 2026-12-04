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
 *   <li>{@code start}: {@code boot} = start with the stock boot animation,
 *       {@code after} = start {@code delay_ms} after the stock animation disappeared</li>
 *   <li>{@code duration_ms}: 0 = play the whole source, &gt;0 = hand over to the next item after
 *       that many milliseconds</li>
 *   <li>{@code loop_until_boot} (optional, 5th field): 1 = loop this item until the phone reaches
 *       the system, finish the loop that is playing, then continue with the next item</li>
 * </ul>
 */
final class PlaylistPlan {
    static final class Item {
        final String source;
        final boolean startWithBoot;
        final int delayMs;
        final int durationMs;
        /** Loop until the phone reaches the system, then hand over at the next loop boundary. */
        final boolean loopUntilBoot;

        Item(String source, boolean startWithBoot, int delayMs, int durationMs,
             boolean loopUntilBoot) {
            this.source = source;
            this.startWithBoot = startWithBoot;
            this.delayMs = delayMs;
            this.durationMs = durationMs;
            this.loopUntilBoot = loopUntilBoot;
        }

        @Override
        public String toString() {
            return source + " (" + (startWithBoot ? "boot" : "after+" + delayMs + "ms")
                    + ", " + (loopUntilBoot ? "loop-until-boot"
                            : (durationMs > 0 ? durationMs + "ms" : "full")) + ")";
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
                if (source.length() == 0 || source.indexOf("..") >= 0) {
                    Log.w("playlist: ignoring unsafe source: " + source);
                    continue;
                }
                if (!start.equals("boot") && !start.equals("after")) {
                    Log.w("playlist: unsupported start mode '" + start + "', using boot");
                    start = "boot";
                }
                if (delay < 0) {
                    delay = 0;
                }
                if (duration < 0) {
                    duration = 0;
                }
                items.add(new Item(source, start.equals("boot"), delay, duration, loopUntilBoot));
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
