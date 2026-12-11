"""Draws the iPhone app icon from the shapes in the Android launcher icon
(app/src/main/res/drawable/oxide_launcher_foreground.xml). Standard library only."""

import math
import struct
import zlib
from pathlib import Path

SIZE = 1024
# The part of the 576-unit Android viewport that fills the icon, centred on 288.
CROP = 432
SCALE = SIZE / CROP
ORIGIN = 288 - CROP / 2

# x, top, bottom of each sound-wave bar, in viewport units.
BARS = [(219, 266, 312), (253, 234, 344), (288, 218, 358), (323, 234, 344), (357, 266, 312)]
RING_RADIUS, RING_WIDTH, BAR_WIDTH = 145, 30, 21


def mix(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def coverage(distance):
    """How much of a pixel a shape covers, given the distance to its edge in viewport units."""
    return min(1.0, max(0.0, 0.5 - distance * SCALE))


def pixel(px, py):
    x, y = ORIGIN + (px + 0.5) / SCALE, ORIGIN + (py + 0.5) / SCALE
    height = (py + 0.5) / SIZE

    # A dark brown that is a little lighter towards the top, with a soft glow in the middle.
    colour = mix((0x2C, 0x17, 0x0E), (0x10, 0x08, 0x05), height)
    from_centre = math.hypot(x - 288, y - 288)
    glow = max(0.0, 1 - from_centre / 230) ** 2
    colour = mix(colour, (0x5A, 0x28, 0x10), glow * 0.55)

    ring = abs(from_centre - RING_RADIUS) - RING_WIDTH / 2
    if (cover := coverage(ring)) > 0:
        orange = mix((0xFF, 0x86, 0x3D), (0xEE, 0x55, 0x1E), min(1.0, max(0.0, (y - 128) / 320)))
        colour = mix(colour, orange, cover)

    for bar_x, top, bottom in BARS:
        distance = math.hypot(x - bar_x, y - min(bottom, max(top, y))) - BAR_WIDTH / 2
        if (cover := coverage(distance)) > 0:
            colour = mix(colour, (0xFF, 0xF1, 0xE4), cover)

    return bytes(round(c) for c in colour)


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def main():
    # Each row starts with filter type 0. No alpha channel: iOS icons are opaque.
    rows = b"".join(b"\0" + b"".join(pixel(x, y) for x in range(SIZE)) for y in range(SIZE))
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(rows, 9))
        + chunk(b"IEND", b"")
    )
    icon = Path(__file__).parent / "Assets.xcassets" / "AppIcon.appiconset" / "icon.png"
    icon.parent.mkdir(parents=True, exist_ok=True)
    icon.write_bytes(png)
    print(icon)


if __name__ == "__main__":
    main()
