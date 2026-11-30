package bootoverlay;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Boot-safe logger.
 *
 * <p>The runtime starts long before the framework is usable, so logging must never throw and
 * must never depend on logd being ready. Every line is appended to a plain file and, when
 * logcat happens to be available, mirrored there so `logcat -s BootOverlay` also works.</p>
 */
public final class Log {
    public static final String TAG = "BootOverlay";

    /** Hard cap for the log file; init() rotates a file that grew beyond this. */
    public static final long MAX_LOG_BYTES = 512L * 1024L;

    private static final Object LOCK = new Object();
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private static OutputStream stream;
    private static File logFile;
    private static boolean debugEnabled;
    private static boolean logcatBroken;

    private Log() {
    }

    /**
     * Opens (and truncates) the log file. A file larger than {@link #MAX_LOG_BYTES} is moved
     * aside first so a boot loop cannot fill the data partition.
     */
    public static void init(File file) {
        synchronized (LOCK) {
            closeLocked();
            logFile = file;
            if (file == null) {
                return;
            }
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                if (file.exists() && file.length() > MAX_LOG_BYTES) {
                    File old = new File(file.getPath() + ".old");
                    old.delete();
                    file.renameTo(old);
                }
                stream = new FileOutputStream(file, true);
            } catch (Throwable t) {
                stream = null;
            }
        }
    }

    public static void setDebug(boolean enabled) {
        debugEnabled = enabled;
    }

    public static boolean isDebug() {
        return debugEnabled;
    }


    public static void d(String message) {
        if (debugEnabled) {
            write("D", message);
        }
    }

    public static void i(String message) {
        write("I", message);
    }

    public static void w(String message) {
        write("W", message);
    }

    public static void e(String message) {
        write("E", message);
    }

    public static void e(String message, Throwable throwable) {
        write("E", message);
        if (throwable != null) {
            write("E", "  " + throwable.getClass().getName() + ": " + throwable.getMessage());
            if (debugEnabled) {
                StackTraceElement[] trace = throwable.getStackTrace();
                for (int i = 0; i < trace.length && i < 24; i++) {
                    write("E", "    at " + trace[i].toString());
                }
            }
            Throwable cause = throwable.getCause();
            if (cause != null && cause != throwable) {
                write("E", "  caused by " + cause.getClass().getName() + ": " + cause.getMessage());
            }
        }
    }

    public static void close() {
        synchronized (LOCK) {
            closeLocked();
        }
    }

    private static void closeLocked() {
        if (stream != null) {
            try {
                stream.flush();
                stream.close();
            } catch (Throwable ignored) {
                // nothing useful to do
            }
            stream = null;
        }
    }

    private static void write(String level, String message) {
        String timestamp;
        synchronized (TIME) {
            timestamp = TIME.format(new Date());
        }
        String line = timestamp + " " + level + " " + (message == null ? "" : message);

        synchronized (LOCK) {
            if (stream != null) {
                try {
                    stream.write((line + "\n").getBytes("UTF-8"));
                    stream.flush();
                } catch (IOException ignored) {
                    stream = null;
                }
            }
        }
        mirrorToLogcat(level, message);
    }

    /** android.util.Log is not available on a desktop JVM, and logd may not be up early. */
    private static void mirrorToLogcat(String level, String message) {
        if (logcatBroken) {
            return;
        }
        try {
            if ("E".equals(level)) {
                android.util.Log.e(TAG, message);
            } else if ("W".equals(level)) {
                android.util.Log.w(TAG, message);
            } else if ("D".equals(level)) {
                android.util.Log.d(TAG, message);
            } else {
                android.util.Log.i(TAG, message);
            }
        } catch (Throwable t) {
            logcatBroken = true;
        }
    }
}
