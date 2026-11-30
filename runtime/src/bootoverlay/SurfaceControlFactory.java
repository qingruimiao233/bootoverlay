package bootoverlay;

import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.util.SparseIntArray;
import android.view.Surface;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Creates overlay layers directly on SurfaceFlinger, without an APK, an Activity or a Context.
 *
 * <p>Android has no public API to build a top level surface from a plain {@code app_process}
 * program, so the hidden {@code SurfaceSession}/{@code SurfaceControl} classes are used through
 * reflection. Their constructors and the transaction mechanism changed several times between
 * Android 8 and Android 16, therefore every variant is probed in order and the first one that
 * works is remembered. The approach follows Chainfire's libcfsurface (Apache-2.0), which powers
 * the original LiveBoot runtime.</p>
 */
public final class SurfaceControlFactory {
    /** Highest z-order; the stock boot animation uses 0x40000000. */
    public static final int Z_TOP = 0x7FFFFFFF;

    private static final int MODE_UNRESOLVED = 0;
    private static final int MODE_TRANSACTION = 1;
    private static final int MODE_GLOBAL = 2;
    private static final int MODE_LEGACY = 3;

    private final int apiLevel = Build.VERSION.SDK_INT;

    private Class<?> classSurfaceSession;
    private Class<?> classSurfaceControl;
    private Object session;
    private Constructor<?> surfaceControlConstructor;

    private Constructor<?> transactionConstructor;
    private Method transactionSetLayer;
    private Method transactionSetAlpha;
    private Method transactionSetPosition;
    private Method transactionApply;
    private Method globalTransactionGetter;
    private Method surfaceControlSetLayer;
    private Method surfaceControlSetAlpha;
    private Method surfaceControlSetPosition;
    private Method surfaceControlRelease;
    private Method openTransaction;
    private Method closeTransaction;
    private Constructor<?> surfaceConstructor;
    private Method surfaceCopyFrom;

    private int transactionMode = MODE_UNRESOLVED;
    private boolean reportedSetLayerFailure;


    /**
     * Opens the SurfaceFlinger session and resolves every reflective entry point.
     *
     * @throws Exception when SurfaceFlinger is not reachable yet; callers retry with a delay
     */
    public void connect() throws Exception {
        if (session != null) {
            return;
        }
        classSurfaceSession = Class.forName("android.view.SurfaceSession");
        Constructor<?> sessionConstructor = classSurfaceSession.getDeclaredConstructor();
        sessionConstructor.setAccessible(true);
        Object created = sessionConstructor.newInstance();
        try {
            classSurfaceControl = Class.forName("android.view.SurfaceControl");
            resolveConstructor();
            resolveSurfaceHelpers();
            resolveTransactions();
            if (surfaceControlConstructor == null) {
                throw new IllegalStateException("no usable SurfaceControl constructor");
            }
            session = created;
        } catch (Throwable t) {
            session = null;
            if (t instanceof Exception) {
                throw (Exception) t;
            }
            throw new IllegalStateException(String.valueOf(t));
        }
    }

    /** Creates a visible, buffer-less layer. Nothing is drawn until a frame is posted. */
    public SurfaceLayer createLayer(String name, int width, int height) throws Exception {
        if (session == null) {
            throw new IllegalStateException("SurfaceControlFactory is not connected");
        }
        Object control;
        try {
            control = surfaceControlConstructor.newInstance(buildConstructorArgs(name, width, height));
        } catch (Throwable t) {
            throw new IllegalStateException("SurfaceControl constructor failed: " + t);
        }
        Surface surface = newSurface(control);
        Log.i("surface: layer '" + name + "' created (" + width + "x" + height + ")");
        return new SurfaceLayer(this, name, control, surface, width, height);
    }

    // ---------------------------------------------------------------- layer operations

    void setLayerZ(SurfaceLayer layer, int z) {
        Object control = layer.getControl();
        boolean ok = perform("setLayer", control,
                transactionSetLayer, new Object[]{control, Integer.valueOf(z)},
                surfaceControlSetLayer, new Object[]{Integer.valueOf(z)});
        if (!ok && !reportedSetLayerFailure) {
            reportedSetLayerFailure = true;
            Log.e("surface: could not raise layer '" + layer.getName()
                    + "' above the boot animation; it may stay invisible");
        }
    }

    void setAlpha(SurfaceLayer layer, float alpha) {
        Object control = layer.getControl();
        perform("setAlpha", control,
                transactionSetAlpha, new Object[]{control, Float.valueOf(alpha)},
                surfaceControlSetAlpha, new Object[]{Float.valueOf(alpha)});
    }

    void setPosition(SurfaceLayer layer, float x, float y) {
        Object control = layer.getControl();
        perform("setPosition", control,
                transactionSetPosition, new Object[]{control, Float.valueOf(x), Float.valueOf(y)},
                surfaceControlSetPosition, new Object[]{Float.valueOf(x), Float.valueOf(y)});
    }


    void releaseControl(SurfaceLayer layer) {
        try {
            if (surfaceControlRelease != null) {
                surfaceControlRelease.invoke(layer.getControl());
            }
        } catch (Throwable t) {
            Log.d("surface: release failed: " + t);
        }
    }

    // ---------------------------------------------------------------- construction helpers

    private void resolveConstructor() {
        Class<?> sc = classSurfaceControl;
        Class<?>[][] candidates = new Class<?>[][]{
                // Android 11+ (S): debug name and a WeakReference used by ViewRootImpl
                {classSurfaceSession, String.class, int.class, int.class, int.class, int.class,
                        sc, SparseIntArray.class, WeakReference.class, String.class},
                // Android 10 (Q)
                {classSurfaceSession, String.class, int.class, int.class, int.class, int.class,
                        sc, SparseIntArray.class},
                // Android 9 (P) variants
                {classSurfaceSession, String.class, int.class, int.class, int.class, int.class,
                        sc, int.class, int.class, boolean.class},
                {classSurfaceSession, String.class, int.class, int.class, int.class, int.class,
                        sc, int.class, int.class},
                // Android 8 (O)
                {classSurfaceSession, String.class, int.class, int.class, int.class, int.class,
                        int.class, int.class},
                // Android 7 and older
                {classSurfaceSession, String.class, int.class, int.class, int.class, int.class},
        };
        for (int i = 0; i < candidates.length; i++) {
            try {
                Constructor<?> constructor = sc.getDeclaredConstructor(candidates[i]);
                constructor.setAccessible(true);
                surfaceControlConstructor = constructor;
                Log.i("surface: SurfaceControl constructor #" + i + " " + describe(candidates[i]));
                return;
            } catch (Throwable ignored) {
                // try the next variant
            }
        }

        // Unknown firmware: report every constructor, then try them in declaration order.
        Log.e("surface: known SurfaceControl constructors do not match API " + apiLevel);
        for (Constructor<?> constructor : sc.getDeclaredConstructors()) {
            Log.e("surface:   constructor " + describe(constructor.getParameterTypes()));
        }
        for (Constructor<?> constructor : sc.getDeclaredConstructors()) {
            try {
                constructor.setAccessible(true);
                Object probe = constructor.newInstance(buildConstructorArgs("BootOverlayProbe", 2, 2,
                        constructor.getParameterTypes()));
                if (probe != null) {
                    surfaceControlConstructor = constructor;
                    Log.w("surface: guessed constructor " + describe(constructor.getParameterTypes()));
                    return;
                }
            } catch (Throwable ignored) {
                // keep guessing
            }
        }
    }

    private Object[] buildConstructorArgs(String name, int width, int height) {
        return buildConstructorArgs(name, width, height,
                surfaceControlConstructor.getParameterTypes());
    }

    private Object[] buildConstructorArgs(String name, int width, int height, Class<?>[] types) {
        Object[] args = new Object[types.length];
        int intSlot = 0;
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i];
            if (type == int.class) {
                switch (intSlot) {
                    case 0:
                        args[i] = Integer.valueOf(width);
                        break;
                    case 1:
                        args[i] = Integer.valueOf(height);
                        break;
                    case 2:
                        args[i] = Integer.valueOf(PixelFormat.RGBA_8888);
                        break;
                    default:
                        // flags and parent/display handles must stay zero to keep the layer
                        // visible and parented to the default display
                        args[i] = Integer.valueOf(0);
                        break;
                }
                intSlot++;
            } else if (type == String.class) {
                args[i] = name;
            } else if (type == SparseIntArray.class) {
                args[i] = new SparseIntArray(0);
            } else if (type == boolean.class) {
                args[i] = Boolean.FALSE;
            } else {
                args[i] = null;
            }
        }
        return args;
    }

    private void resolveSurfaceHelpers() throws Exception {
        surfaceConstructor = Surface.class.getDeclaredConstructor();
        surfaceConstructor.setAccessible(true);
        surfaceCopyFrom = Surface.class.getDeclaredMethod("copyFrom", classSurfaceControl);
        surfaceCopyFrom.setAccessible(true);
    }

    private Surface newSurface(Object control) throws Exception {
        Surface surface = (Surface) surfaceConstructor.newInstance();
        surfaceCopyFrom.invoke(surface, control);
        return surface;
    }

    private void resolveTransactions() {
        try {
            Class<?> transaction = Class.forName("android.view.SurfaceControl$Transaction");
            transactionConstructor = transaction.getDeclaredConstructor();
            transactionConstructor.setAccessible(true);
            transactionSetLayer = find(transaction, "setLayer", classSurfaceControl, int.class);
            transactionSetAlpha = find(transaction, "setAlpha", classSurfaceControl, float.class);
            transactionSetPosition =
                    find(transaction, "setPosition", classSurfaceControl, float.class, float.class);
            transactionApply = find(transaction, "apply");
        } catch (Throwable t) {
            Log.w("surface: Transaction class unavailable: " + t);
        }

        openTransaction = find(classSurfaceControl, "openTransaction");
        closeTransaction = find(classSurfaceControl, "closeTransaction");
        surfaceControlSetLayer = find(classSurfaceControl, "setLayer", int.class);
        surfaceControlSetAlpha = find(classSurfaceControl, "setAlpha", float.class);
        surfaceControlSetPosition = find(classSurfaceControl, "setPosition", float.class, float.class);
        surfaceControlRelease = find(classSurfaceControl, "release");
        globalTransactionGetter = find(classSurfaceControl, "getGlobalTransaction");

        boolean modern = transactionConstructor != null && transactionSetLayer != null
                && transactionApply != null;
        boolean legacy = surfaceControlSetLayer != null && openTransaction != null
                && closeTransaction != null;
        boolean global = globalTransactionGetter != null && transactionSetLayer != null;

        if (apiLevel <= 30 && legacy) {
            // Android 8..11: the static open/set/close API is the documented path.
            transactionMode = MODE_LEGACY;
        } else if (modern) {
            transactionMode = MODE_TRANSACTION;
        } else if (global) {
            transactionMode = MODE_GLOBAL;
        } else if (legacy) {
            transactionMode = MODE_LEGACY;
        } else {
            transactionMode = MODE_UNRESOLVED;
            Log.e("surface: no usable SurfaceControl transaction mechanism");
        }
        Log.i("surface: transaction mode " + modeName() + " (API " + apiLevel + ")"
                + " legacySetters=" + (surfaceControlSetLayer != null)
                + " transaction=" + (transactionConstructor != null)
                + " global=" + (globalTransactionGetter != null));
    }

    /** Runs an operation inside one transaction, falling back to the legacy static API. */
    private boolean perform(String what, Object legacyTarget, Method transactionMethod,
                            Object[] transactionArgs, Method legacyMethod, Object[] legacyArgs) {
        boolean done = false;
        boolean transactionCapable =
                transactionMode == MODE_TRANSACTION || transactionMode == MODE_GLOBAL;
        if (transactionCapable && transactionMethod != null) {
            Object transaction = beginTransaction();
            if (transaction != null) {
                try {
                    transactionMethod.invoke(transaction, transactionArgs);
                    done = true;
                } catch (Throwable t) {
                    Log.w("surface: " + what + " transaction failed: " + t);
                }
                endTransaction(transaction);
            } else {
                invokeCloseLegacy();
            }
        }
        if (!done && legacyMethod != null) {
            try {
                invokeOpenLegacy();
                try {
                    legacyMethod.invoke(legacyTarget, legacyArgs);
                    done = true;
                } finally {
                    invokeCloseLegacy();
                }
            } catch (Throwable t) {
                Log.w("surface: " + what + " legacy call failed: " + t);
            }
        }
        return done;
    }

    private Object beginTransaction() {
        invokeOpenLegacy();
        try {
            if (transactionMode == MODE_TRANSACTION) {
                return transactionConstructor.newInstance();
            }
            if (transactionMode == MODE_GLOBAL) {
                return globalTransactionGetter.invoke(null);
            }
        } catch (Throwable t) {
            Log.w("surface: could not begin transaction: " + t);
        }
        return null;
    }

    private void endTransaction(Object transaction) {
        if (transaction != null && transactionApply != null) {
            try {
                transactionApply.invoke(transaction);
            } catch (Throwable t) {
                Log.w("surface: transaction apply failed: " + t);
            }
        }
        invokeCloseLegacy();
    }

    private void invokeOpenLegacy() {
        if (openTransaction != null) {
            try {
                openTransaction.invoke(null);
            } catch (Throwable ignored) {
                // optional on newer releases
            }
        }
    }

    private void invokeCloseLegacy() {
        if (closeTransaction != null) {
            try {
                closeTransaction.invoke(null);
            } catch (Throwable ignored) {
                // optional on newer releases
            }
        }
    }

    // ---------------------------------------------------------------- display size

    /**
     * Reads the panel size from SurfaceFlinger. This works before the framework is running, which
     * DisplayManager/WindowManager do not.
     *
     * <p>Android 14 removed the {@code getPhysicalDisplayIds()}/{@code getDisplayConfigs()} Java
     * helpers; from API 34 on the only remaining query is
     * {@code getDynamicDisplayInfo(long physicalDisplayId)}, which needs the real physical display
     * id (an EDID derived 64 bit value, not 0). The launcher reads it from
     * {@code dumpsys SurfaceFlinger --display-id} and passes it with {@code --display-id}.</p>
     *
     * @param displayId physical display id from the launcher, or 0 when unknown
     * @return {@code {width, height}} or null when it cannot be determined
     */
    public int[] detectDisplaySize(long displayId) {
        if (displayId > 0) {
            int[] size = readDynamicDisplayInfo(displayId);
            if (isPlausible(size)) {
                Log.i("display: " + size[0] + "x" + size[1] + " from display id " + displayId);
                return size;
            }
            Log.w("display: getDynamicDisplayInfo(" + displayId + ") returned nothing");
        }

        Object token = findDefaultDisplayToken();
        if (token != null) {
            int[] size = readDynamicDisplayInfo(token);
            if (isPlausible(size)) {
                Log.i("display: " + size[0] + "x" + size[1] + " from the display token");
                return size;
            }
            size = readDisplayConfigs(token);
            if (isPlausible(size)) {
                Log.i("display: " + size[0] + "x" + size[1] + " from getDisplayConfigs");
                return size;
            }
        } else {
            Log.w("display: this build exposes no display token/display id query");
        }

        // Some firmwares still answer for id 0.
        int[] size = readDynamicDisplayInfo(0L);
        if (isPlausible(size)) {
            Log.i("display: " + size[0] + "x" + size[1] + " from display id 0");
            return size;
        }
        return null;
    }

    private static boolean isPlausible(int[] size) {
        return size != null && size[0] >= 240 && size[1] >= 240
                && size[0] <= 8192 && size[1] <= 8192;
    }

    private Object findDefaultDisplayToken() {
        try {
            Method getBuiltInDisplay = find(classSurfaceControl, "getBuiltInDisplay", int.class);
            if (getBuiltInDisplay != null) {
                Object token = getBuiltInDisplay.invoke(null, Integer.valueOf(0));
                if (token != null) {
                    return token;
                }
            }
        } catch (Throwable ignored) {
            // removed on newer releases
        }
        try {
            Method getIds = find(classSurfaceControl, "getPhysicalDisplayIds");
            Method getToken = find(classSurfaceControl, "getPhysicalDisplayToken", long.class);
            if (getIds != null && getToken != null) {
                long[] ids = (long[]) getIds.invoke(null);
                if (ids != null && ids.length > 0) {
                    return getToken.invoke(null, Long.valueOf(ids[0]));
                }
            }
        } catch (Throwable t) {
            Log.d("display: physical display token lookup failed: " + t);
        }
        return null;
    }

    /** {@code getDynamicDisplayInfo(long)}: available on API 34+ (and required for it). */
    private int[] readDynamicDisplayInfo(long displayId) {
        Method method = find(classSurfaceControl, "getDynamicDisplayInfo", long.class);
        if (method == null) {
            return null;
        }
        try {
            return extractDisplaySize(method.invoke(null, Long.valueOf(displayId)));
        } catch (Throwable t) {
            Log.d("display: getDynamicDisplayInfo(" + displayId + ") failed: " + t);
            return null;
        }
    }

    /** {@code getDynamicDisplayInfo(IBinder)}: API 31..33. */
    private int[] readDynamicDisplayInfo(Object token) {
        Method method = find(classSurfaceControl, "getDynamicDisplayInfo", IBinder.class);
        if (method == null) {
            return null;
        }
        try {
            return extractDisplaySize(method.invoke(null, token));
        } catch (Throwable t) {
            Log.d("display: getDynamicDisplayInfo(token) failed: " + t);
            return null;
        }
    }

    private int[] extractDisplaySize(Object info) {
        if (info == null) {
            return null;
        }
        Field modesField = findField(info.getClass(), "supportedDisplayModes");
        if (modesField == null) {
            return null;
        }
        Object modesValue;
        try {
            modesValue = modesField.get(info);
        } catch (Throwable t) {
            return null;
        }
        if (!(modesValue instanceof Object[])) {
            return null;
        }
        Object[] modes = (Object[]) modesValue;
        if (modes.length == 0) {
            return null;
        }
        Object chosen = modes[0];
        Field activeIdField = findField(info.getClass(), "activeDisplayModeId");
        if (activeIdField != null) {
            try {
                int activeId = activeIdField.getInt(info);
                for (int i = 0; i < modes.length; i++) {
                    // "id" on API 34+, "modeId" on the earlier internal variants.
                    Field modeId = findField(modes[i].getClass(), "id");
                    if (modeId == null) {
                        modeId = findField(modes[i].getClass(), "modeId");
                    }
                    if (modeId != null && modeId.getInt(modes[i]) == activeId) {
                        chosen = modes[i];
                        break;
                    }
                }
            } catch (Throwable ignored) {
                // keep the first mode
            }
        }
        return readSize(chosen);
    }

    private int[] readDisplayConfigs(Object token) {
        try {
            Method getConfigs = find(classSurfaceControl, "getDisplayConfigs", IBinder.class);
            if (getConfigs == null) {
                return null;
            }
            Object[] configs = (Object[]) getConfigs.invoke(null, token);
            if (configs == null || configs.length == 0) {
                return null;
            }
            Object chosen = configs[0];
            try {
                Method getActiveConfig = find(classSurfaceControl, "getActiveConfig", IBinder.class);
                if (getActiveConfig != null) {
                    Object value = getActiveConfig.invoke(null, token);
                    if (value instanceof Integer) {
                        int index = ((Integer) value).intValue();
                        if (index >= 0 && index < configs.length) {
                            chosen = configs[index];
                        }
                    }
                }
            } catch (Throwable ignored) {
                // keep the first config
            }
            return readSize(chosen);
        } catch (Throwable t) {
            Log.d("display: getDisplayConfigs failed: " + t);
            return null;
        }
    }

    private int[] readSize(Object config) {
        if (config == null) {
            return null;
        }
        Field widthField = findField(config.getClass(), "width");
        Field heightField = findField(config.getClass(), "height");
        if (widthField != null && heightField != null) {
            try {
                return new int[]{widthField.getInt(config), heightField.getInt(config)};
            } catch (Throwable ignored) {
                // fall through to the accessor methods
            }
        }
        try {
            Method getWidth = config.getClass().getMethod("getWidth");
            Method getHeight = config.getClass().getMethod("getHeight");
            return new int[]{((Integer) getWidth.invoke(config)).intValue(),
                    ((Integer) getHeight.invoke(config)).intValue()};
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------- reflection utilities

    private static Method find(Class<?> owner, String name, Class<?>... parameterTypes) {
        try {
            Method method = owner.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field findField(Class<?> owner, String name) {
        Class<?> current = owner;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (Throwable t) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private String modeName() {
        switch (transactionMode) {
            case MODE_TRANSACTION:
                return "transaction";
            case MODE_GLOBAL:
                return "global-transaction";
            case MODE_LEGACY:
                return "legacy-static";
            default:
                return "unresolved";
        }
    }

    private static String describe(Class<?>[] types) {
        StringBuilder builder = new StringBuilder("(");
        for (int i = 0; i < types.length; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(types[i] == null ? "?" : types[i].getSimpleName());
        }
        return builder.append(')').toString();
    }
}
