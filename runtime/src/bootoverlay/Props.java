package bootoverlay;

import java.lang.reflect.Method;

/**
 * Read-only access to Android system properties through the hidden
 * {@code android.os.SystemProperties} class.
 *
 * <p>Properties are used instead of Binder calls on purpose: at post-fs-data time the framework is
 * not running yet, while properties already work and are cheap to poll.</p>
 */
public final class Props {
    private static Method getMethod;
    private static boolean initialized;
    private static boolean available;

    private Props() {
    }

    private static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            Class<?> clazz = Class.forName("android.os.SystemProperties");
            getMethod = clazz.getMethod("get", String.class, String.class);
            available = true;
        } catch (Throwable t) {
            available = false;
            Log.w("props: SystemProperties is unavailable: " + t);
        }
    }

    /** Returns the property value, or an empty string when unset/unreadable. */
    public static String get(String key) {
        init();
        if (!available) {
            return "";
        }
        try {
            Object value = getMethod.invoke(null, key, "");
            return value == null ? "" : (String) value;
        } catch (Throwable t) {
            available = false;
            return "";
        }
    }


}
