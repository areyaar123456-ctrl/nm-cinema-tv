#!/usr/bin/env python3
"""Generate crisp 320x180 Android TV / Fire Stick banner PNG."""
import math
import os
import struct
import sys
import zlib

W, H = 320, 180

GLYPHS = {
    "N": ["10001", "11001", "10101", "10011", "10001", "10001", "10001"],
    "M": ["10001", "11011", "10101", "10101", "10001", "10001", "10001"],
    "C": ["01110", "10001", "10000", "10000", "10000", "10001", "01110"],
    "I": ["111", "010", "010", "010", "010", "010", "111"],
    "E": ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    "A": ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    "V": ["10001", "10001", "10001", "10001", "01010", "01010", "00100"],
}


def main():
    out = sys.argv[1]
    os.makedirs(os.path.dirname(out), exist_ok=True)
    canvas = [[None] * W for _ in range(H)]
    for y in range(H):
        for x in range(W):
            dx = (x - 76) / 145.0
            dy = (y - 90) / 115.0
            glow = max(0.0, 1.0 - (dx * dx + dy * dy))
            glow = glow * glow
            r = min(255, int(6 + glow * 64 + (1.0 - y / H) * 4))
            g = min(255, int(6 + glow * 6 + (1.0 - y / H) * 4))
            b = min(255, int(10 + glow * 14 + (1.0 - y / H) * 8))
            canvas[y][x] = [r, g, b]

    def blend(x, y, col, a):
        if 0 <= x < W and 0 <= y < H and a > 0:
            dst = canvas[y][x]
            inv = 1.0 - a
            dst[0] = int(dst[0] * inv + col[0] * a)
            dst[1] = int(dst[1] * inv + col[1] * a)
            dst[2] = int(dst[2] * inv + col[2] * a)

    def rounded_rect(x0, y0, x1, y1, rad, col, a=1.0):
        for y in range(max(0, y0 - 1), min(H, y1 + 2)):
            for x in range(max(0, x0 - 1), min(W, x1 + 2)):
                cx = min(max(x, x0 + rad), x1 - rad)
                cy = min(max(y, y0 + rad), y1 - rad)
                dist = math.hypot(x - cx, y - cy) - rad
                cov = max(0.0, min(1.0, 0.5 - dist))
                if cov > 0:
                    blend(x, y, col, cov * a)

    rounded_rect(4, 4, W - 5, H - 5, 10, (255, 255, 255), 0.04)
    rounded_rect(6, 6, W - 7, H - 7, 9, (10, 10, 14), 0.35)
    rounded_rect(32, 48, 116, 132, 18, (229, 9, 20), 1.0)
    for y in range(62, 118):
        for x in range(48, 100):
            left = 50 <= x <= 62
            right = 86 <= x <= 98
            diag_x = 56 + (y - 62) * (36.0 / 56.0)
            diag = abs(x - diag_x) <= 6.2
            if diag:
                blend(x, y, (255, 255, 255), 1.0)
            elif left or right:
                blend(x, y, (238, 232, 232), 0.92)

    def draw_text(text, x0, y0, scale, gap, col):
        x = x0
        for ch in text:
            g = GLYPHS[ch]
            gw = len(g[0])
            for ry, row in enumerate(g):
                for rx, bit in enumerate(row):
                    if bit == "1":
                        for sy in range(scale):
                            for sx in range(scale):
                                blend(x + rx * scale + sx, y0 + ry * scale + sy, col, 1.0)
            x += (gw * scale) + gap

    draw_text("NM", 136, 54, 4, 5, (255, 255, 255))
    draw_text("CINEMA", 136, 92, 4, 4, (255, 255, 255))
    rounded_rect(200, 52, 258, 82, 7, (229, 9, 20), 1.0)
    draw_text("TV", 210, 57, 3, 4, (255, 255, 255))
    rounded_rect(136, 128, 276, 130, 1, (229, 9, 20), 0.85)

    rows = [bytes([0]) + b"".join(bytes(px) for px in canvas[y]) for y in range(H)]
    raw = b"".join(rows)

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b"")
    with open(out, "wb") as f:
        f.write(png)


if __name__ == "__main__":
    main()
