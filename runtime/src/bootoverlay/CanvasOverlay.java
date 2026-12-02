package bootoverlay;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.view.Surface;

/**
 * Software canvas renderer for a {@link FrameSource}.
 *
 * <p>Everything is drawn into a translucent RGBA layer that sits above the stock boot animation,
 * so PNG transparency is preserved and the animation keeps showing through. Frames advance strictly
 * in order; when decoding or drawing cannot keep up the loop plays a little slower instead of
 * skipping frames.</p>
 */
public final class CanvasOverlay implements Runnable {
    public static final String STATUS_STARTING = "starting";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_FINISHED = "finished";
    public static final String STATUS_STOPPED = "stopped";
    public static final String STATUS_FAILED = "failed";

    private static final int FAILURE_LIMIT = 10;

    private final SurfaceLayer layer;
    private final FrameSource source;
    private final int screenWidth;
    private final int screenHeight;
    private final String fit;
    private final int scalePercent;
    private final int offsetX;
    private final int offsetY;
    private final int alpha;
    private final boolean loop;
    private final boolean hardwareCanvas;
    /** Optional solid ARGB background painted under every frame (alpha 0 = transparent). */
    private final int background;
    /** 0..200 percent; 100 keeps the source colours. */
    private final int brightness;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final int[] fitRect = new int[4];
    private final Rect destination = new Rect();
    private final Thread thread;

    private volatile boolean running;
    private volatile boolean finished;
    private volatile String status = STATUS_STARTING;
    private volatile long drawnFrames;
    private volatile long averageDecodeMs;
    private volatile long firstFrameAt;

    public CanvasOverlay(SurfaceLayer layer, FrameSource source, int screenWidth, int screenHeight,
                         String fit, int scalePercent, int offsetX, int offsetY, int alpha,
                         boolean loop, boolean hardwareCanvas, int background, int brightness) {
        this.layer = layer;
        this.source = source;
        this.screenWidth = Math.max(1, screenWidth);
        this.screenHeight = Math.max(1, screenHeight);
        this.fit = fit;
        this.scalePercent = scalePercent;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.alpha = Math.max(0, Math.min(255, alpha));
        this.loop = loop;
        this.hardwareCanvas = hardwareCanvas;
        this.background = background;
        this.brightness = brightness;
        this.paint.setAlpha(this.alpha);
        if (brightness != 100) {
            float factor = Math.max(0, Math.min(200, brightness)) / 100f;
            android.graphics.ColorMatrix matrix = new android.graphics.ColorMatrix();
            matrix.setScale(factor, factor, factor, 1f);
            this.paint.setColorFilter(
                    new android.graphics.ColorMatrixColorFilter(matrix));
        }
        this.thread = new Thread(this, "BootOverlayCanvas");
        this.thread.setDaemon(true);
    }

    public void start() {
        running = true;
        thread.start();
    }

    public void stop() {
        running = false;
        thread.interrupt();
        try {
            thread.join(1200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) {
            Log.w("canvas: render thread did not stop in time");
        }
    }

    public boolean isFinished() {
        return finished;
    }

    public String getStatus() {
        return status;
    }

    public long getDrawnFrames() {
        return drawnFrames;
    }

    /** Wall clock time of the first frame that reached the screen, or 0. */
    public long getFirstFrameAt() {
        return firstFrameAt;
    }

    /** Average decode time per frame in milliseconds (0 before the first sample). */
    public long getAverageDecodeMs() {
        return averageDecodeMs;
    }


    @Override
    public void run() {
        int fps = Math.max(1, source.getFps());
        int frameCount = Math.max(1, source.getFrameCount());
        long frameNanos = 1_000_000_000L / fps;
        int nextIndex = 0;
        int consecutiveFailures = 0;
        long decodeTotalNanos = 0;
        int decodeSamples = 0;

        status = STATUS_RUNNING;
        long startedAt = System.nanoTime();
        long deadline = startedAt;
        Log.i("canvas: start fps=" + fps + " frames=" + frameCount + " loop=" + loop
                + " hardware=" + hardwareCanvas);

        // Frames advance strictly one by one. The earlier version derived the frame index
        // from the wall clock, so a draw that was a little late silently skipped frames and
        // the picture looked like it was jumping. Playback now runs as fast as this device
        // can draw (never faster than `fps`), and every frame is shown in order.
        while (running) {
            long now = System.nanoTime();
            if (now < deadline) {
                sleepNanos(Math.min(deadline - now, 50_000_000L));
                continue;
            }

            long decodeStart = System.nanoTime();
            Bitmap frame = source.frameAt(nextIndex);
            long decodeNanos = System.nanoTime() - decodeStart;
            decodeTotalNanos += decodeNanos;
            decodeSamples++;

            if (frame == null) {
                consecutiveFailures++;
                if (consecutiveFailures >= FAILURE_LIMIT) {
                    status = STATUS_FAILED;
                    Log.e("canvas: giving up after " + consecutiveFailures
                            + " failed frames");
                    break;
                }
            } else {
                consecutiveFailures = 0;
                if (!draw(frame)) {
                    consecutiveFailures++;
                    if (consecutiveFailures >= FAILURE_LIMIT) {
                        status = STATUS_FAILED;
                        break;
                    }
                } else {
                    drawnFrames++;
                    if (firstFrameAt == 0) {
                        firstFrameAt = System.currentTimeMillis();
                    }
                }
            }

            nextIndex++;
            if (nextIndex >= frameCount) {
                if (loop) {
                    nextIndex = 0;
                } else {
                    finished = true;
                    status = STATUS_FINISHED;
                    break;
                }
            }

            deadline += frameNanos;
            if (deadline < System.nanoTime()) {
                // Drawing is slower than the requested fps: continue immediately with the
                // next frame instead of skipping ahead on the timeline.
                deadline = System.nanoTime();
            }
        }

        if (decodeSamples > 0) {
            averageDecodeMs = decodeTotalNanos / decodeSamples / 1_000_000L;
        }
        if (STATUS_RUNNING.equals(status)) {
            status = STATUS_STOPPED;
        }
        long elapsedMs = Math.max(1L, (System.nanoTime() - startedAt) / 1_000_000L);
        Log.i("canvas: stopped status=" + status + " frames=" + drawnFrames
                + " avgDecode=" + averageDecodeMs + "ms elapsed=" + elapsedMs
                + "ms effectiveFps=" + (drawnFrames * 1000L / elapsedMs));
    }

    private boolean draw(Bitmap bitmap) {
        Surface surface = layer.getSurface();
        Canvas canvas = null;
        try {
            canvas = hardwareCanvas ? surface.lockHardwareCanvas() : surface.lockCanvas(null);
        } catch (Throwable t) {
            Log.w("canvas: lockCanvas failed: " + t);
            sleepNanos(20_000_000L);
            return false;
        }
        if (canvas == null) {
            Log.w("canvas: lockCanvas returned null");
            sleepNanos(20_000_000L);
            return false;
        }
        try {
            // Clear to fully transparent first: every frame is composited from scratch so PNG
            // alpha keeps working and no stale pixels survive a frame size change.
            canvas.drawColor(0, PorterDuff.Mode.CLEAR);
            if ((background >>> 24) != 0) {
                canvas.drawColor(background);
            }
            Geometry.fit(bitmap.getWidth(), bitmap.getHeight(), screenWidth, screenHeight, fit,
                    scalePercent, offsetX, offsetY, fitRect);
            destination.set(fitRect[0], fitRect[1], fitRect[2], fitRect[3]);
            canvas.drawBitmap(bitmap, null, destination, paint);
            return true;
        } catch (Throwable t) {
            Log.w("canvas: draw failed: " + t);
            return false;
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas);
            } catch (Throwable t) {
                Log.w("canvas: unlockCanvasAndPost failed: " + t);
            }
        }
    }

    private static void sleepNanos(long nanos) {
        if (nanos <= 0) {
            return;
        }
        long millis = nanos / 1_000_000L;
        int remainder = (int) (nanos % 1_000_000L);
        try {
            Thread.sleep(millis, remainder);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
