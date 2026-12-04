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
    private final int maxLoops;
    private final boolean hardwareCanvas;
    /** 0..200 percent; 100 keeps the source colours. */
    private final int brightness;
    /** Worker threads used to decode frames ahead of the render loop. */
    private final int decodeThreads;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final int[] fitRect = new int[4];
    private final Rect destination = new Rect();
    private final Thread thread;

    private volatile boolean running;
    private volatile boolean finished;
    /** When set, a looping source stops after the loop that is currently playing. */
    private volatile boolean stopAtLoopEnd;
    private volatile String status = STATUS_STARTING;
    private volatile long drawnFrames;
    private volatile long averageDecodeMs;
    private volatile long firstFrameAt;

    public CanvasOverlay(SurfaceLayer layer, FrameSource source, int screenWidth, int screenHeight,
                         String fit, int scalePercent, int offsetX, int offsetY, int alpha,
                         boolean loop, boolean hardwareCanvas, int brightness,
                         int decodeThreads) {
        this(layer, source, screenWidth, screenHeight, fit, scalePercent, offsetX, offsetY, alpha,
                loop, 0, hardwareCanvas, brightness, decodeThreads);
    }

    /**
     * @param maxLoops 0 = loop forever; N &gt; 0 = stop after N loops (playlist "loop xN")
     */
    public CanvasOverlay(SurfaceLayer layer, FrameSource source, int screenWidth, int screenHeight,
                         String fit, int scalePercent, int offsetX, int offsetY, int alpha,
                         boolean loop, int maxLoops, boolean hardwareCanvas, int brightness,
                         int decodeThreads) {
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
        this.maxLoops = Math.max(0, maxLoops);
        this.hardwareCanvas = hardwareCanvas;
        this.brightness = brightness;
        this.decodeThreads = decodeThreads <= 0 ? defaultDecodeThreads() : decodeThreads;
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

    /**
     * Four decoders are needed to keep a 1220x2712 60 fps sequence going: one big PNG frame takes
     * ~30 ms to decode, and the phone still has boot work on the little cores.
     */
    static int defaultDecodeThreads() {
        int cores = Runtime.getRuntime().availableProcessors();
        if (cores >= 8) {
            return 4;
        }
        return cores >= 4 ? 2 : 1;
    }

    public void start() {
        running = true;
        thread.start();
    }

    /**
     * Asks a looping source to finish the loop that is currently playing and then stop.
     * Used by the playlist when the phone reaches the system: the next animation should start
     * at a loop boundary, like the stock boot animation's "p 0" parts.
     */
    public void requestStopAtLoopEnd() {
        stopAtLoopEnd = true;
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
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        } catch (Throwable ignored) {
            // not fatal
        }
        int fps = Math.max(1, source.getFps());
        int frameCount = Math.max(1, source.getFrameCount());
        long frameNanos = 1_000_000_000L / fps;
        int consecutiveFailures = 0;

        status = STATUS_RUNNING;
        long startedAt = System.nanoTime();
        long deadline = startedAt;
        FrameDecoder decoder = new FrameDecoder(source, frameCount, loop, decodeThreads, maxLoops);
        decoder.start();
        Log.i("canvas: start fps=" + fps + " frames=" + frameCount + " loop=" + loop
                + " decoderLoop=" + decoder.isLooping()
                + " hardware=" + hardwareCanvas + " decodeThreads=" + decoder.getThreadCount());

        // Frames are decoded ahead by FrameDecoder and drawn here strictly in order. When the
        // decoders keep up the loop is paced by fps; when they cannot, it plays a little slower
        // instead of skipping frames.
        while (running) {
            long now = System.nanoTime();
            if (now < deadline) {
                sleepNanos(Math.min(deadline - now, 20_000_000L));
                continue;
            }
            FrameDecoder.Frame frame;
            try {
                frame = decoder.takeNext(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (frame == null) {
                if (decoder.isExhausted()) {
                    finished = true;
                    status = STATUS_FINISHED;
                    break;
                }
                continue;
            }
            // A loop boundary is a frame whose sequence is a multiple of frameCount. When the
            // playlist asked to hand over at the end of the current loop, stop before drawing
            // the first frame of the next loop.
            if (decoder.isLooping() && stopAtLoopEnd
                    && decoder.isLoopBoundary(frame.sequence)) {
                decoder.release(frame.bitmap);
                finished = true;
                status = STATUS_FINISHED;
                break;
            }
            if (frame.bitmap == null) {
                consecutiveFailures++;
                if (consecutiveFailures >= FAILURE_LIMIT) {
                    status = STATUS_FAILED;
                    Log.e("canvas: giving up after " + consecutiveFailures + " failed frames");
                    break;
                }
                continue;
            }
            boolean drawn = draw(frame.bitmap);
            decoder.release(frame.bitmap);
            if (!drawn) {
                consecutiveFailures++;
                if (consecutiveFailures >= FAILURE_LIMIT) {
                    status = STATUS_FAILED;
                    break;
                }
            } else {
                consecutiveFailures = 0;
                drawnFrames++;
                if (firstFrameAt == 0) {
                    firstFrameAt = System.currentTimeMillis();
                }
            }
            deadline += frameNanos;
            if (deadline < System.nanoTime()) {
                deadline = System.nanoTime();
            }
        }

        averageDecodeMs = decoder.getAverageDecodeMs();
        decoder.stop();
        if (STATUS_RUNNING.equals(status)) {
            status = STATUS_STOPPED;
        }
        // The render loop is done for good (finished, stopped or failed): after_boot=finish must
        // not keep waiting for content that will never be drawn again.
        finished = true;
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
