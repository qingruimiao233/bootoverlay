package bootoverlay;

import android.view.Surface;

import java.lang.reflect.Method;

/**
 * One SurfaceFlinger layer handed to us by {@link SurfaceControlFactory}.
 *
 * <p>A layer is created with no buffers, so it is invisible until the first frame is posted. That
 * is why visibility is never toggled through transactions: the overlay simply appears when the
 * renderer draws, and disappears when the layer is released. This keeps the boot-time reflection
 * surface as small as possible.</p>
 */
public final class SurfaceLayer {
    private final SurfaceControlFactory factory;
    private final String name;
    private final Object control;
    private final Surface surface;

    private int width;
    private int height;
    private boolean released;

    SurfaceLayer(SurfaceControlFactory factory, String name, Object control, Surface surface,
                 int width, int height) {
        this.factory = factory;
        this.name = name;
        this.control = control;
        this.surface = surface;
        this.width = width;
        this.height = height;
    }

    public String getName() {
        return name;
    }

    public Object getControl() {
        return control;
    }

    public Surface getSurface() {
        return surface;
    }


    public void setZ(int z) {
        if (!released) {
            factory.setLayerZ(this, z);
        }
    }

    public void setAlpha(float alpha) {
        if (!released) {
            factory.setAlpha(this, alpha);
        }
    }

    public void setPosition(float x, float y) {
        if (!released) {
            factory.setPosition(this, x, y);
        }
    }


    /**
     * Detaches the layer from SurfaceFlinger. Safe to call more than once; the process may still be
     * tearing down, so every step is best effort.
     */
    public void release() {
        if (released) {
            return;
        }
        released = true;
        try {
            surface.release();
        } catch (Throwable t) {
            Log.d("layer[" + name + "]: surface release: " + t);
        }
        factory.releaseControl(this);
    }
}
