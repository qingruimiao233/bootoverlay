package bootoverlay;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * Owns the overlay layer(s) and the renderer attached to them.
 *
 * <p>Two modes:</p>
 * <ul>
 *   <li><b>single</b>: one PNG/JPEG sequence from {@code image.dir} (the classic behaviour);</li>
 *   <li><b>playlist</b>: a list of animations from {@code config/playlist.conf}, played strictly
 *       top to bottom. Each item is a {@code bootanimation.zip} ({@code desc.txt} + parts) or a
 *       plain directory of frames. Items can start together with the stock boot animation or a
 *       number of milliseconds after it disappeared, and can hand over to the next item after a
 *       configurable duration.</li>
 * </ul>
 */
public final class OverlayController {
    private static final class CanvasPipeline {
        SurfaceLayer layer;
        CanvasOverlay overlay;
        FrameSource source;

        long lastFrames;

        void stopRenderer() {
            if (overlay != null) {
                overlay.stop();
                lastFrames = overlay.getDrawnFrames();
                overlay = null;
            }
            if (source != null) {
                source.close();
                source = null;
            }
        }

        void release() {
            stopRenderer();
            if (layer != null) {
                layer.release();
                layer = null;
            }
        }
    }

    private final SurfaceControlFactory factory;
    private final Config config;
    private final File moduleDir;
    private final int screenWidth;
    private final int screenHeight;
    private final boolean hardwareCanvas;
    private final boolean rgb565;
    private final int decodeThreads;

    private CanvasPipeline image;
    private CanvasPipeline playlistLayer;
    private Thread playlistThread;
    private volatile boolean playlistRunning;
    private volatile boolean playlistFinished;
    private volatile boolean playlistMode;
    private volatile long bootEndedAt;
    private volatile long playlistFirstFrameAt;
    private volatile int playlistItemIndex;
    private volatile int playlistItemCount;
    private volatile String playlistItemLabel = "";
    private volatile long playlistFrames;

    public OverlayController(SurfaceControlFactory factory, Config config, File moduleDir,
                             int screenWidth, int screenHeight) {
        this.factory = factory;
        this.config = config;
        this.moduleDir = moduleDir;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.hardwareCanvas = config.getBoolean("hardware_canvas", false);
        this.rgb565 = config.getBoolean("image.rgb565", false);
        this.decodeThreads = config.getInt("image.decode_threads", 0, 0, 6);
    }

    public void start() {
        if (config.getBoolean("playlist.enabled", false) && startPlaylist()) {
            return;
        }
        if (!config.getBoolean("image.enabled", false)) {
            Log.w("overlay: image.enabled is false, nothing to draw");
            return;
        }
        startImage();
    }

    /** Monotonic milliseconds so a wall clock correction during boot cannot shift delays. */
    private static long monotonicMs() {
        return System.nanoTime() / 1000000L;
    }

    /** True when the playlist mode is active (used by Main to disable the after_boot timer). */
    public boolean isPlaylist() {
        return playlistMode;
    }

    /** True when the single animation source loops, so it can never finish by itself. */
    public boolean isLooping() {
        if (playlistMode || image == null || image.overlay == null) {
            return false;
        }
        // A zip with a "p 0" part loops that part even when image.loop is off.
        return config.getBoolean("image.loop", true)
                || (image.source != null && image.source.getLoopStart() >= 0);
    }

    /** Asks the single animation renderer to stop at the end of the loop that is playing. */
    public void requestStopAtLoopEnd() {
        if (!playlistMode && image != null && image.overlay != null) {
            image.overlay.requestStopAtLoopEnd();
        }
    }

    /** Called by Main once the stock boot animation disappeared. */
    public void onBootEnded() {
        if (bootEndedAt == 0) {
            bootEndedAt = monotonicMs();
            Log.i("playlist: stock boot animation ended, 'after' items may start");
        }
    }

    // ---------------------------------------------------------------- single image

    private void startImage() {
        String configured = config.getText("image.dir", "media/sample");
        File source = resolve(configured);
        Log.i("image: loading sequence from " + source.getPath());

        FrameSource frames = openSource(source);
        if (frames == null) {
            return;
        }
        try {
            SurfaceLayer layer = factory.createLayer("BootOverlayImage", screenWidth, screenHeight);
            layer.setZ(SurfaceControlFactory.Z_TOP);
            // A zip with a "p 0" part declares that it loops: honour it even when image.loop=0.
            boolean loop = config.getBoolean("image.loop", true) || frames.getLoopStart() >= 0;
            CanvasOverlay overlay = new CanvasOverlay(layer, frames, screenWidth, screenHeight,
                    config.getFit("image.fit", Geometry.FIT_CONTAIN),
                    config.getInt("image.scale", 100, 1, 2000),
                    config.getInt("image.offset_x", 0, -8192, 8192),
                    config.getInt("image.offset_y", 0, -8192, 8192),
                    config.getInt("image.alpha", 100, 0, 100) * 255 / 100,
                    loop,
                    hardwareCanvas,
                    config.getInt("image.brightness", 100, 0, 200),
                    decodeThreads);
            image = new CanvasPipeline();
            image.layer = layer;
            image.overlay = overlay;
            image.source = frames;
            overlay.start();
        } catch (Throwable t) {
            Log.e("image: overlay could not start", t);
            frames.close();
        }
    }

    // ---------------------------------------------------------------- playlist

    private boolean startPlaylist() {
        File file = resolve(config.getText("playlist.file", "config/playlist.conf"));
        final List<PlaylistPlan.Item> items = PlaylistPlan.load(file);
        if (items.isEmpty()) {
            Log.w("playlist: enabled but " + file.getPath() + " has no items, falling back");
            return false;
        }
        try {
            SurfaceLayer layer = factory.createLayer("BootOverlayPlaylist", screenWidth, screenHeight);
            layer.setZ(SurfaceControlFactory.Z_TOP);
            playlistLayer = new CanvasPipeline();
            playlistLayer.layer = layer;
        } catch (Throwable t) {
            Log.e("playlist: cannot create the overlay layer", t);
            return false;
        }
        playlistMode = true;
        playlistItemCount = items.size();
        playlistRunning = true;
        playlistThread = new Thread(new Runnable() {
            @Override
            public void run() {
                runPlaylist(items);
            }
        }, "BootOverlayPlaylist");
        playlistThread.setDaemon(true);
        playlistThread.start();
        Log.i("playlist: started " + items.size() + " item(s)");
        return true;
    }

    private void runPlaylist(List<PlaylistPlan.Item> items) {
        long overlayStart = monotonicMs();
        long previousEndedAt = 0L;
        int index = 0;
        while (playlistRunning && index < items.size()) {
            PlaylistPlan.Item item = items.get(index);
            playlistItemIndex = index + 1;
            playlistItemLabel = item.source;

            long due;
            if (item.startMode == PlaylistPlan.START_AFTER_PREVIOUS && previousEndedAt > 0) {
                due = previousEndedAt + item.delayMs;
            } else if (item.startMode == PlaylistPlan.START_BOOT) {
                due = overlayStart;
            } else {
                while (playlistRunning && bootEndedAt == 0) {
                    sleepQuietly(50);
                }
                due = bootEndedAt == 0 ? monotonicMs() : bootEndedAt + item.delayMs;
            }
            while (playlistRunning && monotonicMs() < due) {
                sleepQuietly(20);
            }
            if (!playlistRunning) {
                break;
            }

            CanvasPipeline pipeline = startItem(item, index);
            if (pipeline == null) {
                previousEndedAt = monotonicMs();
                index++;
                continue;
            }
            long endAt = item.durationMs > 0
                    ? monotonicMs() + item.durationMs : Long.MAX_VALUE;
            boolean stopRequested = false;
            while (playlistRunning) {
                if (monotonicMs() >= endAt) {
                    break;
                }
                if (item.loopUntilBoot && pipeline.overlay != null) {
                    if (!stopRequested && bootEndedAt != 0) {
                        // Ask the renderer to stop at the end of the loop that is playing now,
                        // so the next item starts on a loop boundary (stock boot animation
                        // behaves the same way for "p 0" parts).
                        pipeline.overlay.requestStopAtLoopEnd();
                        stopRequested = true;
                        Log.i("playlist: item " + (index + 1) + " will hand over at the loop end"
                                + " (system booted)");
                    }
                    if (pipeline.overlay.isFinished()) {
                        break;
                    }
                } else if (item.durationMs <= 0 && pipeline.overlay != null
                        && pipeline.overlay.isFinished()) {
                    break;
                }
                sleepQuietly(20);
            }
            long itemFrames = pipeline.overlay == null ? 0L : pipeline.overlay.getDrawnFrames();
            playlistFrames += itemFrames;
            Log.i("playlist: item " + (index + 1) + "/" + items.size() + " finished ("
                    + item.source + ", " + itemFrames + " frames)");
            pipeline.stopRenderer();
            previousEndedAt = monotonicMs();
            index++;
        }
        playlistFinished = true;
        Log.i("playlist: all items finished, overlay stays on the last frame");
    }

    private CanvasPipeline startItem(PlaylistPlan.Item item, int index) {
        File source = resolve(item.source);
        FrameSource frames = openSource(source);
        if (frames == null) {
            Log.e("playlist: cannot open source " + source.getPath());
            return null;
        }
        try {
            // loopUntilBoot wins over loop_count: it repeats until the system is up.
            boolean loop = item.loopUntilBoot || item.loopCount >= 2;
            int maxLoops = item.loopUntilBoot ? 0 : item.loopCount;
            CanvasOverlay overlay = new CanvasOverlay(playlistLayer.layer, frames,
                    screenWidth, screenHeight,
                    config.getFit("image.fit", Geometry.FIT_CONTAIN),
                    config.getInt("image.scale", 100, 1, 2000),
                    config.getInt("image.offset_x", 0, -8192, 8192),
                    config.getInt("image.offset_y", 0, -8192, 8192),
                    config.getInt("image.alpha", 100, 0, 100) * 255 / 100,
                    loop,
                    maxLoops,
                    hardwareCanvas,
                    config.getInt("image.brightness", 100, 0, 200),
                    decodeThreads);
            playlistLayer.overlay = overlay;
            playlistLayer.source = frames;
            overlay.start();
            Log.i("playlist: item " + (index + 1) + "/" + playlistItemCount + " " + item
                    + " frames=" + frames.getFrameCount() + " fps=" + frames.getFps());
            return playlistLayer;
        } catch (Throwable t) {
            Log.e("playlist: item " + item.source + " could not start", t);
            frames.close();
            return null;
        }
    }

    private FrameSource openSource(File file) {
        int fps = config.getInt("image.fps", 15, 1, 240);
        if (file.isDirectory()) {
            return PngFrameSource.scan(file, fps, rgb565);
        }
        String lower = file.getName().toLowerCase(Locale.US);
        if (lower.endsWith(".zip")) {
            return BootAnimZipFrameSource.open(file, fps, rgb565);
        }
        Log.e("playlist: unsupported source " + file.getPath());
        return null;
    }

    // ---------------------------------------------------------------- status / teardown

    public boolean hasContent() {
        return playlistMode ? playlistLayer != null : image != null;
    }

    /** Frames drawn so far, including the items of the playlist that already finished. */
    public long getDrawnFrames() {
        if (playlistMode) {
            CanvasOverlay overlay = playlistLayer == null ? null : playlistLayer.overlay;
            return playlistFrames + (overlay == null ? 0L : overlay.getDrawnFrames());
        }
        CanvasOverlay overlay = activeOverlay();
        return overlay == null ? 0L : overlay.getDrawnFrames();
    }

    /** Wall clock time of the first frame that reached the screen, or 0. */
    public long getFirstFrameAt() {
        if (playlistMode) {
            if (playlistFirstFrameAt != 0) {
                return playlistFirstFrameAt;
            }
            CanvasOverlay overlay = activeOverlay();
            if (overlay != null && overlay.getFirstFrameAt() > 0) {
                playlistFirstFrameAt = overlay.getFirstFrameAt();
            }
            return playlistFirstFrameAt;
        }
        return image == null ? 0L : image.overlay.getFirstFrameAt();
    }

    /**
     * True when the current content has played through. In playlist mode that means every item
     * was shown (the layer keeps the last frame until the overlay is stopped).
     */
    public boolean isContentFinished() {
        if (playlistMode) {
            return playlistFinished;
        }
        return image == null || image.overlay.isFinished();
    }

    /** Human readable snapshot used by the periodic debug log line. */
    public String describe() {
        CanvasOverlay overlay = activeOverlay();
        if (playlistMode) {
            return "playlist=" + playlistItemIndex + "/" + playlistItemCount
                    + " item=" + playlistItemLabel
                    + " state=" + (playlistFinished ? "finished" : (playlistRunning ? "running" : "stopped"))
                    + (overlay == null ? "" : " frames=" + overlay.getDrawnFrames()
                            + " avgDecode=" + overlay.getAverageDecodeMs() + "ms");
        }
        return "image=" + (image == null
                ? "off"
                : image.overlay.getStatus() + "/" + image.overlay.getDrawnFrames());
    }

    public void stopAll() {
        playlistRunning = false;
        if (playlistThread != null) {
            try {
                playlistThread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            playlistThread = null;
        }
        if (playlistLayer != null) {
            playlistLayer.release();
            playlistLayer = null;
        }
        if (image != null) {
            image.release();
            image = null;
        }
    }

    private CanvasOverlay activeOverlay() {
        if (playlistMode) {
            return playlistLayer == null ? null : playlistLayer.overlay;
        }
        return image == null ? null : image.overlay;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private File resolve(String path) {
        File file = new File(path);
        if (file.isAbsolute()) {
            return file;
        }
        return new File(moduleDir, path);
    }
}
