#!/usr/bin/env python3
"""Generates the bundled sample frame sequence for BootOverlay.

The module ships a tiny transparent animation so a freshly installed module shows something
immediately. The frames are committed to the repository, so this script only has to be run when
the artwork changes:

    python3 tools/make_sample_frames.py

Requires Pillow.
"""

import math
import os

from PIL import Image, ImageDraw, ImageFilter

SIZE = 480
SUPERSAMPLE = 2
FRAMES = 20
FPS = 10
OUTPUT_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                          "module", "media", "sample")


def render_frame(index):
    scale = SIZE * SUPERSAMPLE
    canvas = Image.new("RGBA", (scale, scale), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)
    center = scale / 2.0
    radius = scale * 0.355
    phase = index / float(FRAMES)

    # Faint guide ring.
    draw.ellipse(
        [center - radius, center - radius, center + radius, center + radius],
        outline=(70, 160, 220, 80),
        width=max(1, int(scale * 0.0035)),
    )

    # Rotating highlight arc with a short comet tail behind the head.
    start_angle = -90.0 + phase * 360.0
    sweep = 84.0
    for tail in range(4, 0, -1):
        tail_start = start_angle - sweep * 0.35 * tail
        draw.arc(
            [center - radius, center - radius, center + radius, center + radius],
            tail_start,
            tail_start + sweep * 0.9,
            fill=(120, 215, 255, 40 + 20 * (4 - tail)),
            width=max(2, int(scale * 0.009)),
        )
    draw.arc(
        [center - radius, center - radius, center + radius, center + radius],
        start_angle,
        start_angle + sweep,
        fill=(140, 230, 255, 245),
        width=max(2, int(scale * 0.013)),
    )

    # Small comet head at the leading edge of the arc.
    head_angle = math.radians(start_angle + sweep)
    head_x = center + radius * math.cos(head_angle)
    head_y = center + radius * math.sin(head_angle)
    head_r = scale * 0.016
    draw.ellipse([head_x - head_r, head_y - head_r, head_x + head_r, head_y + head_r],
                 fill=(220, 245, 255, 255))

    # Breathing core.
    pulse = 0.5 + 0.5 * math.sin(phase * 2.0 * math.pi)
    core_r = scale * (0.045 + 0.012 * pulse)
    glow = Image.new("RGBA", (scale, scale), (0, 0, 0, 0))
    glow_draw = ImageDraw.Draw(glow)
    glow_draw.ellipse([center - core_r, center - core_r, center + core_r, center + core_r],
                      fill=(120, 220, 255, int(90 + 60 * pulse)))
    glow = glow.filter(ImageFilter.GaussianBlur(radius=scale * 0.02))
    canvas = Image.alpha_composite(canvas, glow)
    draw = ImageDraw.Draw(canvas)
    draw.ellipse([center - core_r * 0.55, center - core_r * 0.55,
                  center + core_r * 0.55, center + core_r * 0.55],
                 fill=(245, 252, 255, 255))

    return canvas.resize((SIZE, SIZE), Image.LANCZOS)


def main():
    os.makedirs(OUTPUT_DIR, exist_ok=True)
    for name in os.listdir(OUTPUT_DIR):
        if name.lower().endswith(".png"):
            os.remove(os.path.join(OUTPUT_DIR, name))
    total = 0
    for index in range(FRAMES):
        frame = render_frame(index)
        path = os.path.join(OUTPUT_DIR, "frame_%03d.png" % (index + 1))
        frame.save(path, optimize=True)
        total += os.path.getsize(path)
    print("wrote %d frames at %dfps to %s (%.1f KiB)"
          % (FRAMES, FPS, OUTPUT_DIR, total / 1024.0))


if __name__ == "__main__":
    main()
