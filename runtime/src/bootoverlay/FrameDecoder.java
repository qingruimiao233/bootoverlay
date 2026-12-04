package bootoverlay;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Decodes frames ahead of the render loop on a few worker threads.
 *
 * <p>The previous renderer decoded and drew on the same thread, so a 40 ms PNG decode capped the
 * animation at ~24 fps no matter how fast the GPU was. Here the workers decode into a small pool of
 * reusable bitmaps while the render thread draws the frame before, which overlaps the two costs.</p>
 *
 * <p>Frames are handed to the consumer strictly in order: workers may finish out of order, so the
 * results are stored by sequence number and the consumer waits for the next one. A semaphore limits
 * the number of frames in flight, which keeps memory bounded and gives the workers back pressure.</p>
 */
final class FrameDecoder {
    static final class Frame {
        final long sequence;
        final Bitmap bitmap;

        Frame(long sequence, Bitmap bitmap) {
            this.sequence = sequence;
            this.bitmap = bitmap;
        }
    }

    /** Marker for a frame that could not be decoded: the consumer skips it. */
    private static final Object FAILED = new Object();

    private final FrameSource source;
    private final int frameCount;
    private final boolean loop;
    private final int loopStart;
    private final int loopLength;
    private final long sequenceLimit;
    private final int threadCount;
    private final Semaphore permits;
    private final ArrayBlockingQueue<Bitmap> free;
    private final ConcurrentHashMap<Long, Object> completed = new ConcurrentHashMap<Long, Object>();
    private final AtomicLong nextSequence = new AtomicLong();
    private final AtomicLong expectedSequence = new AtomicLong();
    private final AtomicLong decodeNanos = new AtomicLong();
    private final AtomicInteger decodeSamples = new AtomicInteger();
    private final List<Thread> workers = new ArrayList<Thread>();

    private volatile boolean stopped;
    private volatile int failures;

    FrameDecoder(FrameSource source, int frameCount, boolean loop, int threads) {
        this(source, frameCount, loop, threads, 0);
    }

    /**
     * @param maxLoops 0 = loop forever; N &gt; 0 = stop after N loops (playlist "loop xN")
     */
    FrameDecoder(FrameSource source, int frameCount, boolean loop, int threads, int maxLoops) {
        this.source = source;
        this.frameCount = Math.max(1, frameCount);
        int sourceLoopStart = source.getLoopStart();
        int sourceLoopLength = source.getLoopLength();
        if (sourceLoopStart >= 0 && sourceLoopLength > 0 && sourceLoopStart < this.frameCount) {
            this.loopStart = sourceLoopStart;
            this.loopLength = Math.min(sourceLoopLength, this.frameCount - sourceLoopStart);
        } else {
            this.loopStart = -1;
            this.loopLength = 0;
        }
        // The caller decides whether to loop (single image mode treats a zip's "p 0" as a
        // loop, playlist items only when they are marked loop-until-boot).
        this.loop = loop;
        if (loop && maxLoops > 0) {
            this.sequenceLimit = loopStart >= 0
                    ? (long) loopStart + (long) loopLength * maxLoops
                    : (long) this.frameCount * maxLoops;
        } else {
            this.sequenceLimit = Long.MAX_VALUE;
        }
        this.threadCount = Math.max(1, Math.min(6, threads));
        // One slot per decoder plus the one currently being drawn.
        this.permits = new Semaphore(this.threadCount + 1);
        this.free = new ArrayBlockingQueue<Bitmap>(this.threadCount + 1);
    }

    int getThreadCount() {
        return threadCount;
    }

    void start() {
        for (int i = 0; i < threadCount; i++) {
            Thread worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    work();
                }
            }, "BootOverlayDecode" + i);
            worker.setDaemon(true);
            workers.add(worker);
            worker.start();
        }
    }

    private void work() {
        // The runtime is started as root before the boot animation; without a higher priority
        // the boot animation (and the rest of the boot) starves the PNG decoders.
        try {
            android.os.Process.setThreadPriority(
                    android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
        } catch (Throwable ignored) {
            // not fatal: the default priority still works
        }
        while (!stopped) {
            long sequence = nextSequence.getAndIncrement();
            if (!loop && sequence >= frameCount) {
                return;
            }
            if (sequence >= sequenceLimit) {
                return;
            }
            int index = sourceIndex(sequence);
            try {
                permits.acquire();
            } catch (InterruptedException e) {
                return;
            }
            if (stopped) {
                permits.release();
                return;
            }
            Bitmap target = free.poll();
            long started = System.nanoTime();
            Bitmap decoded = null;
            try {
                decoded = source.frameAt(index, target);
            } catch (Throwable t) {
                decoded = null;
            }
            decodeNanos.addAndGet(System.nanoTime() - started);
            decodeSamples.incrementAndGet();
            if (target != null && decoded != target && !target.isRecycled()) {
                free.offer(target);
            }
            if (decoded == null) {
                failures++;
                completed.put(sequence, FAILED);
            } else {
                completed.put(sequence, decoded);
            }
        }
    }

    /** Maps a (possibly unbounded for looping sources) sequence number to a source index. */
    private int sourceIndex(long sequence) {
        if (loopStart < 0) {
            return (int) (sequence % frameCount);
        }
        if (sequence < loopStart) {
            return (int) sequence;
        }
        return loopStart + (int) ((sequence - loopStart) % loopLength);
    }

    /**
     * True when the frame with this sequence starts a new loop. Used to stop at the loop end
     * after the system came up (the intro plays once, the "p 0" part repeats).
     */
    boolean isLoopBoundary(long sequence) {
        if (!loop) {
            return false;
        }
        if (loopStart < 0) {
            return sequence > 0 && sequence % frameCount == 0;
        }
        return sequence >= (long) loopStart + loopLength
                && (sequence - loopStart) % loopLength == 0;
    }

    /**
     * Waits for the next frame in order.
     *
     * @return the frame, or null when nothing arrived within {@code timeoutMs}
     */
    Frame takeNext(long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1000000L;
        while (!stopped) {
            long sequence = expectedSequence.get();
            Object value = completed.remove(sequence);
            if (value != null) {
                expectedSequence.incrementAndGet();
                permits.release();
                return new Frame(sequence, value == FAILED ? null : (Bitmap) value);
            }
            // Non looping sources: every sequence below frameCount was claimed by a worker, so
            // once that many frames were consumed nothing else can arrive. (Using
            // "completed.isEmpty()" here would end the animation while the last frame is still
            // being decoded.)
            if (!loop && expectedSequence.get() >= frameCount) {
                return null;
            }
            if (expectedSequence.get() >= sequenceLimit) {
                return null;
            }
            if (System.nanoTime() >= deadline) {
                return null;
            }
            Thread.sleep(1L);
        }
        return null;
    }

    /** True when the decoder keeps looping (whole timeline or the "p 0" segment). */
    boolean isLooping() {
        return loop;
    }

    /** True when every frame was handed out (non looping sources only). */
    boolean isExhausted() {
        return (!loop && expectedSequence.get() >= frameCount)
                || expectedSequence.get() >= sequenceLimit;
    }

    int getFailures() {
        return failures;
    }

    long getAverageDecodeMs() {
        int samples = decodeSamples.get();
        return samples == 0 ? 0L : decodeNanos.get() / samples / 1000000L;
    }

    /** Returns a drawn bitmap to the pool so a worker can decode into it again. */
    void release(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            free.offer(bitmap);
        }
    }

    void stop() {
        stopped = true;
        for (Thread worker : workers) {
            worker.interrupt();
        }
        for (Thread worker : workers) {
            try {
                worker.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        for (Object value : completed.values()) {
            if (value instanceof Bitmap) {
                free.offer((Bitmap) value);
            }
        }
        completed.clear();
        Bitmap bitmap;
        while ((bitmap = free.poll()) != null) {
            if (!bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }
}
