package bootoverlay;

import java.io.File;

/**
 * Owns the overlay layer and the renderer attached to it.
 *
 * <p>The project only supports PNG/JPEG sequences: the video path was removed because
 * MediaPlayer/MediaMetadataRetriever need an Android {@code Context}, which a process started
 * with {@code app_process} does not have.</p>
 */
public final class OverlayController {
    private static final class CanvasPipeline {
        SurfaceLayer layer;
        CanvasOverlay overlay;
        FrameSource source;

        void release() {
            if (overlay != null) {
                overlay.stop();
                overlay = null;
            }
            if (source != null) {
                source.close();
                source = null;
            }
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

    private CanvasPipeline image;
    private int backgroundColor;

    public OverlayController(SurfaceControlFactory factory, Config config, File moduleDir,
                             int screenWidth, int screenHeight) {
        this.factory = factory;
        this.config = config;
        this.moduleDir = moduleDir;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.hardwareCanvas = config.getBoolean("hardware_canvas", false);
        this.backgroundColor = parseColor(config.getText("background_color", "#00000000"));
    }

    /** Canvas layers get an optional solid background so a linger can hide the launcher. */
    private static int parseColor(String value) {
        if (value == null || value.trim().length() == 0) {
            return 0;
        }
        try {
            return android.graphics.Color.parseColor(value.trim());
        } catch (Throwable t) {
            Log.w("overlay: background_color '" + value + "' is not a valid color, ignoring it");
            return 0;
        }
    }

    public void start() {
        if (!config.getBoolean("image.enabled", false)) {
            Log.w("overlay: image.enabled is false, nothing to draw");
            return;
        }
        startImage();
    }

    // ---------------------------------------------------------------- image sequence

    private void startImage() {
        String configured = config.getText("image.dir", "media/sample");
        File directory = resolve(configured);
        int fps = config.getInt("image.fps", 15, 1, 240);
        Log.i("image: loading sequence from " + directory.getPath());

        PngFrameSource source = PngFrameSource.scan(directory, fps);
        if (source == null) {
            return;
        }
        try {
            SurfaceLayer layer = factory.createLayer("BootOverlayImage", screenWidth, screenHeight);
            layer.setZ(SurfaceControlFactory.Z_TOP);
            CanvasOverlay overlay = new CanvasOverlay(layer, source, screenWidth, screenHeight,
                    config.getFit("image.fit", Geometry.FIT_CONTAIN),
                    config.getInt("image.scale", 100, 1, 2000),
                    config.getInt("image.offset_x", 0, -8192, 8192),
                    config.getInt("image.offset_y", 0, -8192, 8192),
                    config.getInt("image.alpha", 100, 0, 100) * 255 / 100,
                    config.getBoolean("image.loop", true),
                    hardwareCanvas,
                    backgroundColor,
                    config.getInt("image.brightness", 100, 0, 200));
            image = new CanvasPipeline();
            image.layer = layer;
            image.overlay = overlay;
            image.source = source;
            overlay.start();
        } catch (Throwable t) {
            Log.e("image: overlay could not start", t);
            source.close();
        }
    }

    // ---------------------------------------------------------------- status / teardown

    public boolean hasContent() {
        return image != null;
    }

    /** Frames drawn by the canvas layer so far; used by the frames based linger. */
    public long getDrawnFrames() {
        return image == null ? 0L : image.overlay.getDrawnFrames();
    }

    /** Wall clock time of the first canvas frame, or 0 when nothing was drawn yet. */
    public long getFirstFrameAt() {
        return image == null ? 0L : image.overlay.getFirstFrameAt();
    }

    /**
     * True when the animation has played through (non looping sources only).
     * Looping sources never finish, which is why the linger also has a time cap.
     */
    public boolean isContentFinished() {
        return image == null || image.overlay.isFinished();
    }

    /** Human readable snapshot used by the periodic debug log line. */
    public String describe() {
        return "image=" + (image == null
                ? "off"
                : image.overlay.getStatus() + "/" + image.overlay.getDrawnFrames());
    }

    public void stopAll() {
        if (image != null) {
            image.release();
            image = null;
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
