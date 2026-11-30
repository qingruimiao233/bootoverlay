package bootoverlay;

import android.graphics.Bitmap;

/**
 * A looping source of frames for {@link CanvasOverlay}.
 *
 * <p>Implementations own their bitmaps: the bitmap returned by {@link #frameAt(int)} may be
 * recycled or overwritten by the next call, so callers must draw it immediately and never cache
 * it.</p>
 */
public interface FrameSource {
    /** Number of frames in one loop; at least 1. */
    int getFrameCount();

    /** Frames per second used for pacing. */
    int getFps();


    /**
     * Decodes one frame.
     *
     * @param index zero based frame index inside one loop
     * @return the frame, or null when it cannot be decoded
     */
    Bitmap frameAt(int index);

    /** Releases native resources. Safe to call more than once. */
    void close();
}
