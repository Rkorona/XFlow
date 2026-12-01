#!/usr/bin/env python3
"""生成扩展图标（纯标准库，无 Pillow 依赖）。

形状：靛蓝圆角方块 + 白色书签丝带（底部 V 型缺口）。
用 4x 超采样再降采样，所以小尺寸也不会出现锯齿。

用法：python3 tools/gen_icons.py
输出：extension/icons/icon{16,32,48,128}.png
"""
import struct
import zlib
from pathlib import Path

BG = (0x4F, 0x46, 0xE5)
FG = (0xFF, 0xFF, 0xFF)
SS = 4  # 超采样倍数
SIZES = (16, 32, 48, 128)


def rounded_rect(x: float, y: float, inset: float, radius: float) -> bool:
    lo, hi = inset, 1.0 - inset
    if not (lo <= x <= hi and lo <= y <= hi):
        return False
    cx = min(max(x, lo + radius), hi - radius)
    cy = min(max(y, lo + radius), hi - radius)
    return (x - cx) ** 2 + (y - cy) ** 2 <= radius ** 2


def bookmark(x: float, y: float) -> bool:
    left, right = 0.355, 0.645
    top = 0.225
    if not (left <= x <= right and y >= top):
        return False
    # 底部 V 型缺口：中间抬到 0.60，两侧落在 0.795
    half = (right - left) / 2
    depth = 0.195
    bottom = 0.795 - depth * (1.0 - abs(x - 0.5) / half)
    return y <= bottom


def render(size: int) -> bytes:
    rows = []
    for py in range(size):
        row = bytearray()
        for px in range(size):
            bg_hits = 0
            fg_hits = 0
            for sy in range(SS):
                for sx in range(SS):
                    x = (px + (sx + 0.5) / SS) / size
                    y = (py + (sy + 0.5) / SS) / size
                    if not rounded_rect(x, y, inset=0.02, radius=0.23):
                        continue
                    bg_hits += 1
                    if bookmark(x, y):
                        fg_hits += 1
            total = SS * SS
            if bg_hits == 0:
                row += bytes((0, 0, 0, 0))
                continue
            alpha = round(255 * bg_hits / total)
            fg_ratio = fg_hits / bg_hits
            r = round(BG[0] * (1 - fg_ratio) + FG[0] * fg_ratio)
            g = round(BG[1] * (1 - fg_ratio) + FG[1] * fg_ratio)
            b = round(BG[2] * (1 - fg_ratio) + FG[2] * fg_ratio)
            row += bytes((r, g, b, alpha))
        rows.append(bytes(row))
    return png(size, size, rows)


def png(width: int, height: int, rows) -> bytes:
    raw = b"".join(b"\x00" + r for r in rows)

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (
            struct.pack(">I", len(data))
            + tag
            + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
        )

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)  # 8-bit RGBA
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )


def main() -> None:
    out = Path(__file__).resolve().parent.parent / "extension" / "icons"
    out.mkdir(parents=True, exist_ok=True)
    for size in SIZES:
        path = out / f"icon{size}.png"
        path.write_bytes(render(size))
        print(f"{path}  {path.stat().st_size} bytes")


if __name__ == "__main__":
    main()
