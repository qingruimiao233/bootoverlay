package bootoverlay;

/**
 * Pure geometry helpers shared by the image and video renderers.
 *
 * <p>No Android types are used here so the same code can be exercised by the host side tests.</p>
 */
public final class Geometry {
    public static final String FIT_CONTAIN = "contain";
    public static final String FIT_COVER = "cover";
    public static final String FIT_STRETCH = "stretch";
    public static final String FIT_ORIGINAL = "original";

    private Geometry() {
    }

    public static boolean isFitMode(String mode) {
        return FIT_CONTAIN.equals(mode) || FIT_COVER.equals(mode)
                || FIT_STRETCH.equals(mode) || FIT_ORIGINAL.equals(mode);
    }

    /**
     * Computes the destination rectangle for content of {@code contentWidth x contentHeight} on a
     * {@code screenWidth x screenHeight} canvas.
     *
     * @return {@code {left, top, right, bottom}} in screen pixels; never null and never empty
     */
    public static int[] fit(int contentWidth, int contentHeight, int screenWidth, int screenHeight,
                            String mode, int scalePercent, int offsetX, int offsetY) {
        int[] out = new int[4];
        fit(contentWidth, contentHeight, screenWidth, screenHeight, mode, scalePercent, offsetX,
                offsetY, out);
        return out;
    }

    /**
     * Allocation free variant of {@link #fit} used by the render loop.
     *
     * @param out receives {@code {left, top, right, bottom}}
     */
    public static void fit(int contentWidth, int contentHeight, int screenWidth, int screenHeight,
                           String mode, int scalePercent, int offsetX, int offsetY, int[] out) {
        int screenW = Math.max(1, screenWidth);
        int screenH = Math.max(1, screenHeight);
        int contentW = Math.max(0, contentWidth);
        int contentH = Math.max(0, contentHeight);

        if (contentW == 0 || contentH == 0 || FIT_STRETCH.equals(mode)) {
            out[0] = offsetX;
            out[1] = offsetY;
            out[2] = offsetX + screenW;
            out[3] = offsetY + screenH;
            return;
        }

        float factor;
        if (FIT_ORIGINAL.equals(mode)) {
            factor = 1.0f;
        } else {
            float scaleX = (float) screenW / contentW;
            float scaleY = (float) screenH / contentH;
            if (FIT_COVER.equals(mode)) {
                factor = Math.max(scaleX, scaleY);
            } else {
                factor = Math.min(scaleX, scaleY);
            }
        }
        float percent = Math.max(1, scalePercent) / 100.0f;
        factor *= percent;

        int width = Math.max(1, Math.round(contentW * factor));
        int height = Math.max(1, Math.round(contentH * factor));
        int left = (screenW - width) / 2 + offsetX;
        int top = (screenH - height) / 2 + offsetY;
        out[0] = left;
        out[1] = top;
        out[2] = left + width;
        out[3] = top + height;
    }

    /** Width of a rectangle returned by {@link #fit}. */
    public static int width(int[] rect) {
        return rect[2] - rect[0];
    }

    /** Height of a rectangle returned by {@link #fit}. */
    public static int height(int[] rect) {
        return rect[3] - rect[1];
    }
}
