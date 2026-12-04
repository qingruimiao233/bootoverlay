package bootoverlay;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parser for the flat {@code key=value} configuration file.
 *
 * <p>The format is deliberately shell-friendly so the launcher script can read the two keys it
 * needs with the same rules: {@code #} or {@code ;} start a full-line comment, blank lines are
 * ignored, keys are case-insensitive and surrounded whitespace is trimmed.</p>
 */
public final class Config {
    private static final String[] KNOWN_KEYS = {
            "enabled",
            "debug",
            "fallback_width",
            "fallback_height",
            "hardware_canvas",
            "image.enabled",
            "image.dir",
            "image.fps",
            "image.loop",
            "image.fit",
            "image.scale",
            "image.offset_x",
            "image.offset_y",
            "image.alpha",
            "image.brightness",
            // legacy: accepted so old config files do not log a warning, no longer rendered
            "background_color",
            "image.decode_threads",
            "image.rgb565",
            "playlist.enabled",
            "playlist.file",
            "preview_ms",
            "after_boot",
            "bootanim_patch",
            "bootanim_patch_mode",
            "bootanim_repeat",
            "bootanim_zip",
            "bootanim_watchdog_ms",
            "after_boot_ms",
            "after_boot_frames",
            "background_color",
            "wait_for_bootanim",
            "bootanim_wait_timeout_ms",
            "surfaceflinger_timeout_ms",
            "stop_on_boot_complete",
            "hold_ms",
            "max_duration_ms",
    };

    private final Map<String, String> values = new LinkedHashMap<String, String>();
    private final File file;

    private Config(File file) {
        this.file = file;
    }

    public static Config empty() {
        return new Config(null);
    }

    public static Config load(File file) throws IOException {
        Config config = new Config(file);
        Set<String> known = new LinkedHashSet<String>(Arrays.asList(KNOWN_KEYS));
        Set<String> reportedUnknown = new LinkedHashSet<String>();

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), "UTF-8"));
        try {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                if (first) {
                    first = false;
                    if (line.length() > 0 && line.charAt(0) == '\uFEFF') {
                        line = line.substring(1);
                    }
                }
                line = line.trim();
                if (line.length() == 0) {
                    continue;
                }
                char firstChar = line.charAt(0);
                if (firstChar == '#' || firstChar == ';') {
                    continue;
                }
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    Log.w("config: ignoring line without '=': " + abbreviate(line));
                    continue;
                }
                String key = line.substring(0, equals).trim().toLowerCase(Locale.US);
                String value = line.substring(equals + 1).trim();
                if (key.length() == 0) {
                    continue;
                }
                config.values.put(key, value);
                if (!known.contains(key) && reportedUnknown.add(key)) {
                    Log.w("config: unknown key '" + key + "' (typo?)");
                }
            }
        } finally {
            try {
                reader.close();
            } catch (IOException ignored) {
                // nothing useful to do
            }
        }
        return config;
    }


    public boolean has(String key) {
        return values.containsKey(key);
    }


    /** Non-empty value, or fallback when the key is missing or blank. */
    public String getText(String key, String fallback) {
        String value = values.get(key);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        return value;
    }

    public boolean getBoolean(String key, boolean fallback) {
        String value = values.get(key);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        String normalized = value.trim().toLowerCase(Locale.US);
        if (normalized.equals("1") || normalized.equals("true") || normalized.equals("yes")
                || normalized.equals("on")) {
            return true;
        }
        if (normalized.equals("0") || normalized.equals("false") || normalized.equals("no")
                || normalized.equals("off")) {
            return false;
        }
        Log.w("config: '" + key + "' is not a boolean ('" + value + "'), using " + fallback);
        return fallback;
    }

    public int getInt(String key, int fallback, int min, int max) {
        String value = values.get(key);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        int parsed;
        try {
            parsed = Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            Log.w("config: '" + key + "' is not a number ('" + value + "'), using " + fallback);
            return fallback;
        }
        if (parsed < min || parsed > max) {
            int clamped = parsed < min ? min : max;
            Log.w("config: '" + key + "'=" + parsed + " is out of range [" + min + ", " + max
                    + "], using " + clamped);
            return clamped;
        }
        return parsed;
    }

    public float getFloat(String key, float fallback, float min, float max) {
        String value = values.get(key);
        if (value == null || value.length() == 0) {
            return fallback;
        }
        float parsed;
        try {
            parsed = Float.parseFloat(value.trim());
        } catch (NumberFormatException e) {
            Log.w("config: '" + key + "' is not a number ('" + value + "'), using " + fallback);
            return fallback;
        }
        if (parsed < min || parsed > max) {
            float clamped = parsed < min ? min : max;
            Log.w("config: '" + key + "'=" + parsed + " is out of range, using " + clamped);
            return clamped;
        }
        return parsed;
    }

    /** Normalizes a fit/alignment token to one of the values understood by Geometry. */
    public String getFit(String key, String fallback) {
        String value = getText(key, fallback).trim().toLowerCase(Locale.US);
        if (Geometry.isFitMode(value)) {
            return value;
        }
        Log.w("config: '" + key + "' has unsupported value '" + value + "', using " + fallback);
        return fallback;
    }

    public void dumpSummary() {
        Log.i("config: file=" + (file == null ? "(none)" : file.getPath()));
        Log.i("config: enabled=" + getBoolean("enabled", true)
                + " debug=" + getBoolean("debug", false)
                + " image=" + getBoolean("image.enabled", false));
        if (getBoolean("image.enabled", false)) {
            Log.i("config: image dir=" + getText("image.dir", "")
                    + " fps=" + getInt("image.fps", 15, 1, 240)
                    + " loop=" + getBoolean("image.loop", true)
                    + " fit=" + getText("image.fit", "contain"));
        }
    }

    private static String abbreviate(String text) {
        return text.length() <= 60 ? text : text.substring(0, 60) + "...";
    }
}
