package bootoverlay;

import android.graphics.Bitmap;

/**
 * A source of frames for {@link CanvasOverlay}.
 *
 * <p>Decoding is done by worker threads, so implementations must be safe to call from several
 * threads at once: {@link #frameAt(int, Bitmap)} receives the bitmap to decode into and keeps no
 * per-frame state of its own.</p>
 */
public interface FrameSource {
    /** Number of frames in one loop; at least 1. */
    int getFrameCount();

    /** Frames per second used for pacing. */
    int getFps();

    /**
     * First frame of the segment that repeats, or -1 when the whole timeline repeats.
     * bootanimation.zip uses this for its last "p 0" part: the intro plays once, then the
     * loop part repeats until the system is up.
     */
    default int getLoopStart() {
        return -1;
    }

    /** Length of the repeating segment in frames; 0 when the whole timeline repeats. */
    default int getLoopLength() {
        return 0;
    }

    /**
     * Decodes one frame into {@code reuse} when possible.
     *
     * @param index zero based frame index inside one loop
     * @param reuse bitmap that may be reused as the decode target (may be null)
     * @return the decoded frame (either {@code reuse} or a new bitmap), or null on failure
     */
    Bitmap frameAt(int index, Bitmap reuse);

    /** Single threaded convenience wrapper. */
    default Bitmap frameAt(int index) {
        return frameAt(index, null);
    }

    /** Releases native resources. Safe to call more than once. */
    void close();
}
