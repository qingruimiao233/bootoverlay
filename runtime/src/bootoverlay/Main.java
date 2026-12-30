package bootoverlay;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * Entry point of the overlay runtime.
 *
 * <p>Lifecycle: connect to SurfaceFlinger, wait for the stock boot animation, start the configured
 * overlays, then supervise them until the boot animation finishes (or a configured limit is
 * reached) and release every layer again.</p>
 */
public final class Main {
    /** Fallback when module.prop cannot be read; module.prop is the real version. */
    public static final String VERSION = "1.3.11";

    private static final String DEFAULT_MODULE_DIR = "/data/adb/modules/bootoverlay";
    /** Default log inside the module directory; --log can override it. */
    private static final String DEFAULT_LOG_FILE = "log/bootoverlay.log";

    /** Supervisor period. Property reads are cheap, so 200 ms is fine. */
    private static final long TICK_MS = 200;

    /** Absolute safety net so a broken stop condition can never leave a layer on top of the UI. */
    private static final long HARD_LIFETIME_MS = 5L * 60L * 1000L;

    /** A renderer that draws nothing for this long is considered stuck. */
    private static final long RENDER_STALL_MS = 6000L;
    /** The first frame may take a while on a cold cache or a slow GPU. */
    private static final long RENDER_START_GRACE_MS = 15000L;

    /** Monotonic clock (ms) for durations; wall clock jumps during boot must not affect timers. */
    static long monotonicMs() {
        return System.nanoTime() / 1000000L;
    }

    private Main() {
    }

    public static void main(String[] args) {
        int exitCode;
        try {
            exitCode = new Session(args).run();
        } catch (Throwable t) {
            Log.e("fatal error", t);
            exitCode = 1;
        }
        Log.close();
        System.exit(exitCode);
    }

    private static final class Session {
        private final File moduleDir;
        private final File configFile;
        private final File logFile;
        private final int argumentWidth;
        private final int argumentHeight;
        private final long argumentDisplayId;
        /** Preview mode: run on an already booted phone, skip every boot time gate. */
        private final boolean preview;

        private Config config;
        private SurfaceControlFactory factory;
        private OverlayController controller;
        private Handler handler;
        private long startedAt;
        private long startedMonoMs;
        private boolean stopping;
        private Runnable tickRunnable;
        private Runnable finishRunnable;
        private String afterBootMode = "finish";
        private int afterBootMs;
        private int afterBootFrames;
        private boolean bootEndSeen;
        private long bootEndedAt;
        private long bootEndedMonoMs;
        private long framesAtBootEnd;
        private long watchdogFrames = -1L;
        private long watchdogAt;
        private boolean bootanimPatchEnabled;
        private int bootanimWatchdogMs;
        private long bootCompletedAt;
        private long exitSignalAt;
        private boolean bootanimKilled;
        private String shutdownReason = "";
        private boolean statusWritten;
        private Runnable stopRunnable;

        Session(String[] args) {
            String module = DEFAULT_MODULE_DIR;
            String configPath = null;
            String logPath = DEFAULT_LOG_FILE;
            int width = 0;
            int height = 0;
            long displayId = 0L;
            boolean previewMode = false;
            for (int i = 0; i < args.length; i++) {
                String argument = args[i];
                if ("--module".equals(argument) && i + 1 < args.length) {
                    module = args[++i];
                } else if ("--config".equals(argument) && i + 1 < args.length) {
                    configPath = args[++i];
                } else if ("--log".equals(argument) && i + 1 < args.length) {
                    logPath = args[++i];
                } else if ("--width".equals(argument) && i + 1 < args.length) {
                    width = parseInt(args[++i], 0);
                } else if ("--height".equals(argument) && i + 1 < args.length) {
                    height = parseInt(args[++i], 0);
                } else if ("--display-id".equals(argument) && i + 1 < args.length) {
                    displayId = parseLong(args[++i], 0L);
                } else if ("--preview".equals(argument)) {
                    previewMode = true;
                }
            }
            moduleDir = new File(module);
            configFile = configPath == null
                    ? new File(moduleDir, "config/overlay.conf") : new File(configPath);
            File candidate = new File(logPath);
            logFile = candidate.isAbsolute() ? candidate : new File(moduleDir, logPath);
            argumentWidth = width;
            argumentHeight = height;
            argumentDisplayId = displayId;
            preview = previewMode;
        }

        int run() {
            Log.init(logFile);
            Log.i("=== BootOverlay runtime " + VERSION + " (module " + readModuleVersion() + ") ===");
            Log.i("module=" + moduleDir.getPath() + " config=" + configFile.getPath());
            logEnvironment();

            try {
                config = Config.load(configFile);
            } catch (Throwable t) {
                Log.e("cannot read " + configFile.getPath(), t);
                config = Config.empty();
            }
            Log.setDebug(config.getBoolean("debug", false));
            config.dumpSummary();

            if (!config.getBoolean("enabled", true)) {
                Log.i("main: module is disabled in the config, exiting");
                writeStatus("skipped", "module disabled", 0);
                return 0;
            }
            if (preview) {
                Log.i("main: preview mode, boot state gates are disabled");
            } else if ("1".equals(Props.get("sys.boot_completed"))) {
                Log.i("main: boot already completed, nothing to overlay");
                writeStatus("skipped", "boot already completed", 0);
                return 0;
            }

            try {
                Looper.prepareMainLooper();
            } catch (Throwable t) {
                Log.w("main: main looper was already prepared: " + t);
            }

            factory = new SurfaceControlFactory();
            if (!connectSurfaceFlinger()) {
                writeStatus("failed", "SurfaceFlinger unreachable", 0);
                return 0;
            }

            if (!waitForBootAnimation()) {
                writeStatus("skipped", "boot animation already finished", 0);
                return 0;
            }

            // Asked only now: the runtime starts before the boot animation (to overlap the JVM
            // startup), and SurfaceFlinger does not always report the physical display id that
            // early, which used to fall back to the launcher size.
            int[] size = resolveDisplaySize();
            int screenWidth = size[0];
            int screenHeight = size[1];

            controller = new OverlayController(factory, config, moduleDir, screenWidth, screenHeight);
            controller.start();
            if (!controller.hasContent()) {
                Log.w("main: no overlay content could be started, exiting");
                controller.stopAll();
                writeStatus("failed", "no overlay content", 0);
                return 0;
            }

            afterBootMode = resolveAfterBootMode();
            afterBootMs = config.getInt("after_boot_ms", 3000, 0, 600000);
            afterBootFrames = config.getInt("after_boot_frames", 60, 0, 100000);
            if (controller.isPlaylist() && !preview) {
                // Every playlist item carries its own start/duration, so the global after_boot
                // timer would cut the list short; keep it as a safety net only.
                afterBootMode = "finish";
                afterBootMs = 0;
                Log.i("main: playlist mode, after_boot timer disabled (the playlist owns timing)");
            }
            Log.i("main: after_boot=" + afterBootMode + " after_boot_ms=" + afterBootMs
                    + " after_boot_frames=" + afterBootFrames);
            bootanimPatchEnabled = config.getBoolean("bootanim_patch", false);
            bootanimWatchdogMs = config.getInt("bootanim_watchdog_ms", 30000, 0, 600000);
            if (bootanimPatchEnabled) {
                Log.i("main: bootanim patch is enabled, watchdog=" + bootanimWatchdogMs + "ms");
            }

            startedAt = System.currentTimeMillis();
            startedMonoMs = monotonicMs();
            // In preview mode the after_boot clock is anchored to the first frame that
            // actually reached the screen (set in tick()); anchoring it to the process start
            // cut a few frames off every preview.
            stopRunnable = new Runnable() {
                @Override
                public void run() {
                    beginShutdown("after_boot=" + afterBootMode + " satisfied");
                }
            };
            tickRunnable = new Runnable() {
                @Override
                public void run() {
                    tick();
                }
            };
            finishRunnable = new Runnable() {
                @Override
                public void run() {
                    finish();
                }
            };
            handler = new Handler(Looper.getMainLooper());
            Log.i("main: supervising, screen=" + screenWidth + "x" + screenHeight);
            if (bootEndSeen) {
                scheduleAfterBootStop();
            }
            handler.postDelayed(tickRunnable, TICK_MS);
            Looper.loop();
            return 0;
        }

        // ------------------------------------------------------------ startup helpers

        private boolean connectSurfaceFlinger() {
            long timeout = config.getInt("surfaceflinger_timeout_ms", 30000, 1000, 300000);
            long deadline = System.currentTimeMillis() + timeout;
            int attempts = 0;
            while (true) {
                attempts++;
                try {
                    factory.connect();
                    Log.i("surface: connected to SurfaceFlinger on attempt " + attempts);
                    return true;
                } catch (Throwable t) {
                    if (System.currentTimeMillis() >= deadline) {
                        Log.e("surface: SurfaceFlinger is unreachable after " + timeout + "ms", t);
                        return false;
                    }
                    if (attempts % 10 == 1) {
                        Log.d("surface: not ready yet (" + t + "), retrying");
                    }
                    sleepQuietly(150L);
                }
            }
        }

        private int[] resolveDisplaySize() {
            int[] detected = factory.detectDisplaySize(argumentDisplayId);
            int width = 0;
            int height = 0;
            if (detected != null && detected[0] >= 240 && detected[1] >= 240) {
                width = detected[0];
                height = detected[1];
            } else if (argumentWidth >= 240 && argumentHeight >= 240) {
                width = argumentWidth;
                height = argumentHeight;
                Log.w("display: SurfaceFlinger did not report the size, using the launcher value");
            } else {
                width = config.getInt("fallback_width", 1080, 240, 8192);
                height = config.getInt("fallback_height", 2400, 240, 8192);
                Log.w("display: using the configured fallback size");
            }
            if (width <= 0 || height <= 0) {
                width = 1080;
                height = 2400;
            }
            Log.i("display: overlay surface will be " + width + "x" + height);
            cacheScreenSize(width, height);
            return new int[]{width, height};
        }

        /**
         * Decides what happens once the stock boot animation is gone. {@code finish} is the
         * default: keep the overlay until the configured animation has played through, which is
         * what makes short boot animations cover the phone's black gap and a longer custom
         * animation play to its end.
         */
        private String resolveAfterBootMode() {
            String configured = config.getText("after_boot", "").trim()
                    .toLowerCase(java.util.Locale.US);
            if (configured.length() > 0) {
                if ("stop".equals(configured) || "finish".equals(configured)
                        || "time".equals(configured) || "frames".equals(configured)) {
                    return configured;
                }
                Log.w("config: after_boot has unsupported value '" + configured
                        + "', using finish");
                return "finish";
            }
            if (config.has("stop_on_boot_complete")) {
                boolean stop = config.getBoolean("stop_on_boot_complete", true);
                Log.w("config: stop_on_boot_complete is deprecated, use after_boot="
                        + (stop ? "stop" : "finish"));
                return stop ? "stop" : "finish";
            }
            return "finish";
        }

        private boolean waitForBootAnimation() {
            if (preview) {
                Log.i("boot: preview mode, starting immediately");
                return true;
            }
            if (!config.getBoolean("wait_for_bootanim", true)) {
                Log.i("boot: wait_for_bootanim is disabled");
                return !isBootAnimationDone();
            }
            if (!"running".equals(Props.get("init.svc.bootanim")) && isBootAnimationDone()) {
                Log.i("boot: boot animation already finished before the overlay started");
                return false;
            }
            long timeout = config.getInt("bootanim_wait_timeout_ms", 20000, 0, 300000);
            long deadline = monotonicMs() + timeout;
            while (monotonicMs() < deadline) {
                if ("running".equals(Props.get("init.svc.bootanim"))) {
                    Log.i("boot: boot animation is running");
                    return true;
                }
                if (isBootAnimationDone()) {
                    Log.i("boot: boot animation finished while waiting");
                    return false;
                }
                sleepQuietly(100L);
            }
            if (isBootAnimationDone()) {
                Log.i("boot: boot animation finished while waiting");
                return false;
            }
            Log.w("boot: no boot animation detected after " + timeout
                    + "ms; showing the overlay anyway");
            return true;
        }

        private boolean isBootAnimationDone() {
            if (preview) {
                return true;
            }
            if ("1".equals(Props.get("sys.boot_completed"))) {
                return true;
            }
            if ("1".equals(Props.get("service.bootanim.exit"))) {
                return true;
            }
            return "stopped".equals(Props.get("init.svc.bootanim"));
        }

        // ------------------------------------------------------------ supervision

        private void tick() {
            try {
                if (stopping) {
                    return;
                }
                long elapsed = monotonicMs() - startedMonoMs;


                if (!bootEndSeen && preview && controller.getFirstFrameAt() > 0) {
                    bootEndSeen = true;
                    bootEndedAt = controller.getFirstFrameAt();
                    framesAtBootEnd = controller.getDrawnFrames();
                    Log.i("preview: first frame shown, after_boot clock starts now");
                    controller.onBootEnded();
                    scheduleAfterBootStop();
                }
                if (!bootEndSeen && isBootAnimationDone()) {
                    bootEndSeen = true;
                    bootEndedAt = System.currentTimeMillis();
                    bootEndedMonoMs = monotonicMs();
                    framesAtBootEnd = controller.getDrawnFrames();
                    Log.i("boot: stock animation is gone after " + elapsed
                            + "ms, after_boot=" + afterBootMode
                            + " frames=" + framesAtBootEnd);
                    controller.onBootEnded();
                    scheduleAfterBootStop();
                    if ("finish".equals(afterBootMode) && controller.isLooping()) {
                        // A looping sequence never "finishes"; stop at the end of the loop that
                        // is playing when the system comes up instead of waiting for the 5
                        // minute hard limit.
                        controller.requestStopAtLoopEnd();
                        Log.i("main: animation loops, will stop at the end of the current loop");
                    }
                }
                if (bootEndSeen && shouldStopAfterBoot(monotonicMs() - bootEndedMonoMs)) {
                    beginShutdown("after_boot=" + afterBootMode + " satisfied");
                    return;
                }
                // Renderer watchdog: if SurfaceFlinger stalls the buffer queue (seen once when the
                // GPU was not ready yet) the canvas thread stops drawing and a frozen overlay
                // would stay on top of the system until the hard lifetime. Take it down instead.
                if (!preview && controller != null && !controller.isContentFinished()) {
                    long frames = controller.getDrawnFrames();
                    long now = monotonicMs();
                    if (frames != watchdogFrames) {
                        watchdogFrames = frames;
                        watchdogAt = now;
                    } else if (watchdogAt > 0) {
                        long limit = frames > 0 ? RENDER_STALL_MS : RENDER_START_GRACE_MS;
                        if (now - watchdogAt >= limit) {
                            Log.w("main: renderer stalled at " + frames + " frames for "
                                    + (now - watchdogAt) + "ms, removing the overlay");
                            beginShutdown("renderer stalled");
                            return;
                        }
                    }
                }
                int maxDuration = config.getInt("max_duration_ms", 0, 0, 3600000);
                if (maxDuration > 0 && elapsed >= maxDuration) {
                    beginShutdown("max_duration_ms reached (" + maxDuration + "ms)");
                    return;
                }
                if (elapsed >= HARD_LIFETIME_MS) {
                    beginShutdown("hard lifetime reached");
                    return;
                }
                if (bootanimPatchEnabled && bootanimWatchdogMs > 0) {
                    enforceBootAnimationExit();
                }
                if (Log.isDebug() && (elapsed / TICK_MS) % 20 == 0) {
                    Log.d("status: " + controller.describe() + " elapsed=" + elapsed + "ms");
                }
            } catch (Throwable t) {
                Log.e("supervisor: tick failed", t);
            }
            if (!stopping) {
                handler.postDelayed(tickRunnable, TICK_MS);
            }
        }

        /**
         * {@code after_boot=time} is scheduled on the handler so the overlay really lives for
         * exactly {@code after_boot_ms} milliseconds instead of a multiple of the tick period.
         */
        private void scheduleAfterBootStop() {
            if (!"time".equals(afterBootMode) || afterBootMs <= 0 || handler == null) {
                return;
            }
            long due = afterBootMs - (monotonicMs() - bootEndedMonoMs);
            if (due < 0) {
                due = 0;
            }
            handler.postDelayed(stopRunnable, due);
        }

        /** Writes run/last-run so the WebUI can report what the previous run did. */
        private void writeStatus(String result, String reason, long frames) {
            if (statusWritten) {
                return;
            }
            statusWritten = true;
            long ended = System.currentTimeMillis();
            StringBuilder text = new StringBuilder();
            text.append("result=").append(result).append('\n');
            text.append("mode=").append(preview ? "preview" : "boot").append('\n');
            text.append("started=").append(startedAt).append('\n');
            text.append("ended=").append(ended).append('\n');
            long durationMs = startedMonoMs > 0 ? monotonicMs() - startedMonoMs : 0;
            text.append("duration_ms=").append(durationMs).append('\n');
            text.append("frames=").append(frames).append('\n');
            text.append("after_boot=").append(afterBootMode).append('\n');
            text.append("reason=").append(reason == null ? "" : reason).append('\n');
            text.append("version=").append(VERSION).append('\n');
            File runDir = new File(moduleDir, "run");
            if (!runDir.isDirectory() && !runDir.mkdirs()) {
                return;
            }
            java.io.FileOutputStream output = null;
            try {
                output = new java.io.FileOutputStream(new File(runDir, "last-run"), false);
                output.write(text.toString().getBytes("UTF-8"));
            } catch (Throwable t) {
                Log.w("status: cannot write run/last-run: " + t);
            } finally {
                if (output != null) {
                    try {
                        output.close();
                    } catch (Throwable ignored) {
                        // nothing to do
                    }
                }
            }
        }

        private void cacheScreenSize(int width, int height) {
            File runDir = new File(moduleDir, "run");
            if (!runDir.isDirectory() && !runDir.mkdirs()) {
                return;
            }
            try {
                java.io.FileOutputStream output =
                        new java.io.FileOutputStream(new File(runDir, "screen"), false);
                try {
                    output.write((width + "x" + height).getBytes("UTF-8"));
                } finally {
                    output.close();
                }
            } catch (Throwable t) {
                Log.d("display: cannot cache the screen size: " + t);
            }
        }

        /**
         * @param sinceBootEnd milliseconds since the stock boot animation disappeared
         */
        private boolean shouldStopAfterBoot(long sinceBootEnd) {
            if ("stop".equals(afterBootMode)) {
                return true;
            }
            if ("time".equals(afterBootMode)) {
                return sinceBootEnd >= afterBootMs;
            }
            if ("frames".equals(afterBootMode)) {
                long drawn = controller.getDrawnFrames() - framesAtBootEnd;
                return drawn >= afterBootFrames;
            }
            // finish: play the animation to its end, but never longer than after_boot_ms so a
            // looping animation cannot keep covering the launcher forever.
            if (controller.isContentFinished()) {
                return true;
            }
            return afterBootMs > 0 && sinceBootEnd >= afterBootMs;
        }

        private void beginShutdown(String reason) {
            if (stopping) {
                return;
            }
            stopping = true;
            shutdownReason = reason;
            Log.i("shutdown: " + reason);
            Log.i("shutdown: status " + controller.describe()
                    + " drawnFrames=" + controller.getDrawnFrames());
            int hold = config.getInt("hold_ms", 0, 0, 60000);
            if (hold > 0) {
                Log.i("shutdown: holding the last frame for " + hold + "ms");
                handler.postDelayed(finishRunnable, hold);
            } else {
                finish();
            }
        }

        private void finish() {
            long frames = controller == null ? 0L : controller.getDrawnFrames();
            Log.i("shutdown: releasing overlay layers");
            try {
                if (controller != null) {
                    controller.stopAll();
                }
            } catch (Throwable t) {
                Log.e("shutdown: cleanup failed", t);
            }
            writeStatus("ok", shutdownReason, frames);
            ensureBootAnimPatch();
            Log.i("shutdown: done after " + (monotonicMs() - startedMonoMs) + "ms");
            Log.close();
            System.exit(0);
        }

        /**
         * The stock animation normally exits on its own. With a loop patch it waits for
         * {@code service.bootanim.exit}; if a firmware never sends that signal the phone would
         * sit on the animation forever, so force the exit and, as a last resort, kill it.
         */
        private void enforceBootAnimationExit() {
            if (!"1".equals(Props.get("sys.boot_completed"))) {
                return;
            }
            long now = System.currentTimeMillis();
            if (bootCompletedAt == 0) {
                bootCompletedAt = now;
                return;
            }
            if (!"running".equals(Props.get("init.svc.bootanim"))) {
                return;
            }
            if (now - bootCompletedAt < bootanimWatchdogMs) {
                return;
            }
            if (exitSignalAt == 0) {
                exitSignalAt = now;
                Log.w("bootanim: still running " + bootanimWatchdogMs
                        + "ms after boot_completed, forcing service.bootanim.exit=1");
                runCommand("/system/bin/setprop", "service.bootanim.exit", "1");
                return;
            }
            if (!bootanimKilled && now - exitSignalAt >= 5000) {
                bootanimKilled = true;
                String pid = BootAnimPatcher.findBootAnimationPid();
                Log.w("bootanim: exit signal was ignored, killing bootanimation pid " + pid);
                if (pid != null) {
                    runCommand("/system/bin/kill", "-9", pid);
                }
            }
        }

        /** Generates or removes the optional boot animation patch for the next boot. */
        private void ensureBootAnimPatch() {
            try {
                Log.i("bootanim: checking the optional boot animation patch");
                BootAnimPatcher.Result result =
                        BootAnimPatcher.ensure(config, moduleDir, false);
                Log.i("bootanim: " + result);
            } catch (Throwable t) {
                Log.e("bootanim: patch handling failed", t);
            }
        }

        private static void runCommand(String... command) {
            try {
                ProcessBuilder builder = new ProcessBuilder(command);
                builder.redirectErrorStream(true);
                Process process = builder.start();
                process.waitFor();
            } catch (Throwable t) {
                Log.w("command failed: " + command[0] + " (" + t + ")");
            }
        }

        private String readModuleVersion() {
            File moduleProp = new File(moduleDir, "module.prop");
            try {
                String content = new String(readAllBytes(moduleProp), "UTF-8");
                String[] lines = content.split("\r?\n");
                for (int i = 0; i < lines.length; i++) {
                    if (lines[i].startsWith("version=")) {
                        return lines[i].substring("version=".length()).trim();
                    }
                }
            } catch (Throwable ignored) {
                // fall through to the build version
            }
            return VERSION;
        }

        // ------------------------------------------------------------ misc

        private void logEnvironment() {
            try {
                Log.i("device: " + Build.MANUFACTURER + " " + Build.MODEL
                        + " android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
                        + ") build " + Build.ID);
                Log.i("device: abilist=" + Props.get("ro.product.cpu.abilist")
                        + " incremental=" + Props.get("ro.build.version.incremental"));
                Log.i("boot: bootanim=" + describeProp("init.svc.bootanim")
                        + " surfaceflinger=" + describeProp("init.svc.surfaceflinger")
                        + " boot_completed=" + describeProp("sys.boot_completed"));
            } catch (Throwable t) {
                Log.w("device: environment log failed: " + t);
            }
        }

        private static String describeProp(String key) {
            String value = Props.get(key);
            return value.length() == 0 ? "(unset)" : value;
        }
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static byte[] readAllBytes(File file) throws java.io.IOException {
        java.io.FileInputStream input = new java.io.FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[64 * 1024];
            int read;
            while ((read = input.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        } finally {
            input.close();
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
