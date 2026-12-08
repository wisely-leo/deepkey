#!/usr/bin/env python3
"""
Generate DeepKey Android launcher icon assets (Adaptive Icon XMLs + monochrome +
legacy mipmap WebPs) from the kept vector designs.

Usage:
  python tools/icon/build_icon_assets.py --variant c2-light
  python tools/icon/build_icon_assets.py --variant c1-c2

Design source SVGs are preserved under tools/icon/designs/.
"""

from __future__ import annotations

import argparse
import math
from pathlib import Path
from typing import Iterable, Tuple

from PIL import Image, ImageDraw

REPO_ROOT = Path(__file__).resolve().parents[2]
RES_DIR = REPO_ROOT / "app" / "src" / "main" / "res"

DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

# Exact geometric D-arc path strings matching tools/icon/designs/*.svg
C2_ARC_LARGE = (
    "M51.2,38.7 H54.4 C63.2,38.7 68.5,44 68.5,52 C68.5,60 63.2,65.3 54.4,65.3 "
    "H51.2 A2.5,2.5 0 0,1 51.2,60.3 H54.2 C59.8,60.3 63.1,57.1 63.1,52 "
    "C63.1,46.9 59.8,43.7 54.2,43.7 H51.2 A2.5,2.5 0 0,1 51.2,38.7 Z"
)

C2_ARC_LARGE_MONO = (
    "M51.2,39.2 H54.4 C63.2,39.2 68.5,44.5 68.5,52.5 C68.5,60.5 63.2,65.8 54.4,65.8 "
    "H51.2 A2.5,2.5 0 0,1 51.2,60.8 H54.2 C59.8,60.8 63.1,57.6 63.1,52.5 "
    "C63.1,47.4 59.8,44.2 54.2,44.2 H51.2 A2.5,2.5 0 0,1 51.2,39.2 Z"
)

C2_ARC_COMPACT = (
    "M55.6,39.4 H58.3 C65.4,39.4 69.7,43.7 69.7,50.25 C69.7,56.8 65.4,61.1 58.3,61.1 "
    "H55.6 A2.1,2.1 0 0,1 55.6,56.9 H58.1 C62.6,56.9 65.2,54.3 65.2,50.25 "
    "C65.2,46.2 62.6,43.6 58.1,43.6 H55.6 A2.1,2.1 0 0,1 55.6,39.4 Z"
)


def fmt(v: float) -> str:
    s = f"{v:.3f}".rstrip("0").rstrip(".")
    return s if s else "0"


def round_rect_path(x: float, y: float, w: float, h: float, r: float) -> str:
    r = min(r, w / 2.0, h / 2.0)
    x2 = x + w
    y2 = y + h
    parts = [f"M{fmt(x + r)},{fmt(y)}"]
    if x2 - r > x + r + 1e-6:
        parts.append(f"H{fmt(x2 - r)}")
    parts.append(f"A{fmt(r)},{fmt(r)} 0 0,1 {fmt(x2)},{fmt(y + r)}")
    if y2 - r > y + r + 1e-6:
        parts.append(f"V{fmt(y2 - r)}")
    parts.append(f"A{fmt(r)},{fmt(r)} 0 0,1 {fmt(x2 - r)},{fmt(y2)}")
    if x2 - r > x + r + 1e-6:
        parts.append(f"H{fmt(x + r)}")
    parts.append(f"A{fmt(r)},{fmt(r)} 0 0,1 {fmt(x)},{fmt(y2 - r)}")
    if y2 - r > y + r + 1e-6:
        parts.append(f"V{fmt(y + r)}")
    parts.append(f"A{fmt(r)},{fmt(r)} 0 0,1 {fmt(x + r)},{fmt(y)} Z")
    return " ".join(parts)


def vector_gradient(
    start_x: float,
    start_y: float,
    end_x: float,
    end_y: float,
    c0: str,
    c1: str,
) -> str:
    return (
        '        <aapt:attr name="android:fillColor">\n'
        '            <gradient\n'
        f'                android:startX="{fmt(start_x)}"\n'
        f'                android:startY="{fmt(start_y)}"\n'
        f'                android:endX="{fmt(end_x)}"\n'
        f'                android:endY="{fmt(end_y)}"\n'
        '                android:type="linear">\n'
        f'                <item android:color="{c0}" android:offset="0.0" />\n'
        f'                <item android:color="{c1}" android:offset="1.0" />\n'
        '            </gradient>\n'
        '        </aapt:attr>'
    )


def build_c2_light_xmls() -> Tuple[str, str, str]:
    bg = f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
{vector_gradient(0, 0, 0, 108, "#FFE4EAF2", "#FFCCD5E2")}
    </path>
</vector>
"""

    fg = f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Soft key drop shadow -->
    <path
        android:fillColor="#2E2A3A52"
        android:pathData="{round_rect_path(26.5, 32.0, 55.0, 52.5, 13.0)}" />
    <!-- Keycap lower skirt -->
    <path
        android:fillColor="#FFB5C0D0"
        android:pathData="{round_rect_path(26.5, 29.5, 55.0, 52.5, 12.5)}" />
    <!-- Pure white keycap top face -->
    <path android:pathData="{round_rect_path(26.5, 26.0, 55.0, 52.0, 12.0)}">
{vector_gradient(54, 26, 54, 78, "#FFFFFFFF", "#FFF6F8FB")}
    </path>
    <!-- Subtle top bevel highlight -->
    <path
        android:fillColor="#00000000"
        android:pathData="{round_rect_path(27.2, 26.7, 53.6, 50.6, 11.3)}"
        android:strokeWidth="1"
        android:strokeColor="#FFFFFFFF" />
    <!-- Blue typing cursor stem -->
    <path android:pathData="{round_rect_path(41.5, 38.0, 5.4, 28.0, 2.7)}">
{vector_gradient(44.2, 38, 44.2, 66, "#FF2294FF", "#FF0068EB")}
    </path>
    <!-- Geometric negative-space D arc -->
    <path
        android:fillColor="#FF1A1F2B"
        android:pathData="{C2_ARC_LARGE}" />
</vector>
"""

    mono = f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#00000000"
        android:pathData="{round_rect_path(26.5, 26.5, 55.0, 54.0, 12.5)}"
        android:strokeWidth="3.4"
        android:strokeColor="#FFFFFFFF" />
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="{round_rect_path(41.5, 38.5, 5.4, 28.0, 2.7)}" />
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="{C2_ARC_LARGE_MONO}" />
</vector>
"""
    return bg, fg, mono


def build_c1_c2_xmls() -> Tuple[str, str, str]:
    bg = f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
{vector_gradient(0, 0, 108, 108, "#FF141E36", "#FF0A101F")}
    </path>
</vector>
"""

    fg = f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Lower offset blue keycap (depth layer) -->
    <path android:pathData="{round_rect_path(26.5, 34.5, 46.5, 46.5, 11.0)}">
{vector_gradient(26.5, 34.5, 73.0, 81.0, "#FF2F8CFF", "#FF0A66E8")}
    </path>
    <!-- Cast shadow from upper keycap -->
    <path
        android:fillColor="#57071530"
        android:pathData="{round_rect_path(33.5, 29.0, 47.0, 47.0, 11.0)}" />
    <!-- Upper white keycap -->
    <path android:pathData="{round_rect_path(35.0, 27.0, 46.5, 46.5, 11.0)}">
{vector_gradient(58.25, 27.0, 58.25, 73.5, "#FFFFFFFF", "#FFECF1F8")}
    </path>
    <!-- Blue typing cursor stem -->
    <path android:pathData="{round_rect_path(47.4, 38.8, 4.6, 22.9, 2.3)}">
{vector_gradient(49.7, 38.8, 49.7, 61.7, "#FF2290FF", "#FF0066EB")}
    </path>
    <!-- Geometric negative-space D arc -->
    <path
        android:fillColor="#FF111A2E"
        android:pathData="{C2_ARC_COMPACT}" />
</vector>
"""

    mono = f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#6BFFFFFF"
        android:pathData="M32,37 H35 V63.5 A9.5,9.5 0 0,0 44.5,73 H71 V75 A6,6 0 0,1 65,81 H36 A9.5,9.5 0 0,1 26.5,71.5 V42.5 A5.5,5.5 0 0,1 32,37 Z" />
    <path
        android:fillColor="#00000000"
        android:pathData="{round_rect_path(35.0, 27.0, 46.5, 46.5, 10.5)}"
        android:strokeWidth="3.4"
        android:strokeColor="#FFFFFFFF" />
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="{round_rect_path(47.4, 38.8, 4.6, 22.9, 2.3)}" />
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="{C2_ARC_COMPACT}" />
</vector>
"""
    return bg, fg, mono


# ---------------------------------------------------------------------------
# High-resolution software rasterizer (8x supersampled) for legacy WebP icons
# ---------------------------------------------------------------------------

def parse_hex_rgba(hex_color: str) -> Tuple[int, int, int, int]:
    h = hex_color.lstrip("#")
    if len(h) == 6:
        return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255
    if len(h) == 8:
        return int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16), int(h[0:2], 16)
    raise ValueError(f"Unsupported color: {hex_color}")


def make_linear_gradient(
    size: int,
    p0: Tuple[float, float],
    p1: Tuple[float, float],
    c0_hex: str,
    c1_hex: str,
) -> Image.Image:
    c0 = parse_hex_rgba(c0_hex)
    c1 = parse_hex_rgba(c1_hex)
    x0, y0 = p0
    x1, y1 = p1
    dx, dy = x1 - x0, y1 - y0
    denom = dx * dx + dy * dy or 1.0

    # Fast path for vertical gradient
    if abs(dx) < 1e-6:
        img = Image.new("RGBA", (size, size))
        px = img.load()
        for y in range(size):
            t = max(0.0, min(1.0, (y - y0) / (dy or 1.0)))
            r = int(round(c0[0] + (c1[0] - c0[0]) * t))
            g = int(round(c0[1] + (c1[1] - c0[1]) * t))
            b = int(round(c0[2] + (c1[2] - c0[2]) * t))
            a = int(round(c0[3] + (c1[3] - c0[3]) * t))
            for x in range(size):
                px[x, y] = (r, g, b, a)
        return img

    img = Image.new("RGBA", (size, size))
    px = img.load()
    for y in range(size):
        ty = (y - y0) * dy
        for x in range(size):
            t = max(0.0, min(1.0, ((x - x0) * dx + ty) / denom))
            r = int(round(c0[0] + (c1[0] - c0[0]) * t))
            g = int(round(c0[1] + (c1[1] - c0[1]) * t))
            b = int(round(c0[2] + (c1[2] - c0[2]) * t))
            a = int(round(c0[3] + (c1[3] - c0[3]) * t))
            px[x, y] = (r, g, b, a)
    return img


def composite_round_rect_solid(
    canvas: Image.Image,
    scale: float,
    x: float,
    y: float,
    w: float,
    h: float,
    r: float,
    color_hex: str,
) -> None:
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    draw.rounded_rectangle(
        [x * scale, y * scale, (x + w) * scale, (y + h) * scale],
        radius=r * scale,
        fill=parse_hex_rgba(color_hex),
    )
    canvas.alpha_composite(layer)


def composite_round_rect_stroke(
    canvas: Image.Image,
    scale: float,
    x: float,
    y: float,
    w: float,
    h: float,
    r: float,
    color_hex: str,
    width: float,
) -> None:
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    draw.rounded_rectangle(
        [x * scale, y * scale, (x + w) * scale, (y + h) * scale],
        radius=r * scale,
        outline=parse_hex_rgba(color_hex),
        width=max(1, int(round(width * scale))),
    )
    canvas.alpha_composite(layer)


def composite_round_rect_gradient(
    canvas: Image.Image,
    scale: float,
    x: float,
    y: float,
    w: float,
    h: float,
    r: float,
    p0: Tuple[float, float],
    p1: Tuple[float, float],
    c0: str,
    c1: str,
) -> None:
    grad = make_linear_gradient(
        canvas.size[0],
        (p0[0] * scale, p0[1] * scale),
        (p1[0] * scale, p1[1] * scale),
        c0,
        c1,
    )
    mask = Image.new("L", canvas.size, 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle(
        [x * scale, y * scale, (x + w) * scale, (y + h) * scale],
        radius=r * scale,
        fill=255,
    )
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    layer.paste(grad, (0, 0), mask)
    canvas.alpha_composite(layer)


def cubic_bezier(
    p0: Tuple[float, float],
    p1: Tuple[float, float],
    p2: Tuple[float, float],
    p3: Tuple[float, float],
    steps: int = 48,
) -> Iterable[Tuple[float, float]]:
    for i in range(1, steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0]
        y = mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1]
        yield (x, y)


def semicircle_left(cx: float, cy: float, r: float, bottom_to_top: bool, steps: int = 24) -> Iterable[Tuple[float, float]]:
    # Left-side semicircle cap centered at (cx, cy) with radius r.
    start = math.pi / 2.0 if bottom_to_top else -math.pi / 2.0
    end = 3.0 * math.pi / 2.0 if bottom_to_top else -3.0 * math.pi / 2.0
    for i in range(1, steps + 1):
        t = i / steps
        ang = start + (end - start) * t
        yield (cx + r * math.cos(ang), cy + r * math.sin(ang))


def sample_d_arc_polygon(variant: str) -> list[Tuple[float, float]]:
    if variant == "c2-light":
        pts: list[Tuple[float, float]] = [(51.2, 38.7), (54.4, 38.7)]
        pts.extend(cubic_bezier((54.4, 38.7), (63.2, 38.7), (68.5, 44.0), (68.5, 52.0)))
        pts.extend(cubic_bezier((68.5, 52.0), (68.5, 60.0), (63.2, 65.3), (54.4, 65.3)))
        pts.append((51.2, 65.3))
        pts.extend(semicircle_left(51.2, 62.8, 2.5, bottom_to_top=True))
        pts.append((54.2, 60.3))
        pts.extend(cubic_bezier((54.2, 60.3), (59.8, 60.3), (63.1, 57.1), (63.1, 52.0)))
        pts.extend(cubic_bezier((63.1, 52.0), (63.1, 46.9), (59.8, 43.7), (54.2, 43.7)))
        pts.append((51.2, 43.7))
        pts.extend(semicircle_left(51.2, 41.2, 2.5, bottom_to_top=True))
        return pts

    # c1-c2 compact arc
    pts = [(55.6, 39.4), (58.3, 39.4)]
    pts.extend(cubic_bezier((58.3, 39.4), (65.4, 39.4), (69.7, 43.7), (69.7, 50.25)))
    pts.extend(cubic_bezier((69.7, 50.25), (69.7, 56.8), (65.4, 61.1), (58.3, 61.1)))
    pts.append((55.6, 61.1))
    pts.extend(semicircle_left(55.6, 59.0, 2.1, bottom_to_top=True))
    pts.append((58.1, 56.9))
    pts.extend(cubic_bezier((58.1, 56.9), (62.6, 56.9), (65.2, 54.3), (65.2, 50.25)))
    pts.extend(cubic_bezier((65.2, 50.25), (65.2, 46.2), (62.6, 43.6), (58.1, 43.6)))
    pts.append((55.6, 43.6))
    pts.extend(semicircle_left(55.6, 41.5, 2.1, bottom_to_top=True))
    return pts


def render_full_canvas(variant: str, scale: int = 8) -> Image.Image:
    size = 108 * scale
    if variant == "c2-light":
        canvas = make_linear_gradient(size, (0, 0), (0, size), "#FFE4EAF2", "#FFCCD5E2")
        composite_round_rect_solid(canvas, scale, 26.5, 32.0, 55.0, 52.5, 13.0, "#2E2A3A52")
        composite_round_rect_solid(canvas, scale, 26.5, 29.5, 55.0, 52.5, 12.5, "#FFB5C0D0")
        composite_round_rect_gradient(
            canvas, scale, 26.5, 26.0, 55.0, 52.0, 12.0, (54, 26), (54, 78), "#FFFFFFFF", "#FFF6F8FB"
        )
        composite_round_rect_stroke(canvas, scale, 27.2, 26.7, 53.6, 50.6, 11.3, "#FFFFFFFF", 1.0)
        composite_round_rect_gradient(
            canvas, scale, 41.5, 38.0, 5.4, 28.0, 2.7, (44.2, 38), (44.2, 66), "#FF2294FF", "#FF0068EB"
        )
        poly = [(x * scale, y * scale) for x, y in sample_d_arc_polygon("c2-light")]
        layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
        ImageDraw.Draw(layer).polygon(poly, fill=parse_hex_rgba("#FF1A1F2B"))
        canvas.alpha_composite(layer)
        return canvas

    canvas = make_linear_gradient(size, (0, 0), (size, size), "#FF141E36", "#FF0A101F")
    composite_round_rect_gradient(
        canvas, scale, 26.5, 34.5, 46.5, 46.5, 11.0, (26.5, 34.5), (73.0, 81.0), "#FF2F8CFF", "#FF0A66E8"
    )
    composite_round_rect_solid(canvas, scale, 33.5, 29.0, 47.0, 47.0, 11.0, "#57071530")
    composite_round_rect_gradient(
        canvas, scale, 35.0, 27.0, 46.5, 46.5, 11.0, (58.25, 27.0), (58.25, 73.5), "#FFFFFFFF", "#FFECF1F8"
    )
    composite_round_rect_gradient(
        canvas, scale, 47.4, 38.8, 4.6, 22.9, 2.3, (49.7, 38.8), (49.7, 61.7), "#FF2290FF", "#FF0066EB"
    )
    poly = [(x * scale, y * scale) for x, y in sample_d_arc_polygon("c1-c2")]
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).polygon(poly, fill=parse_hex_rgba("#FF111A2E"))
    canvas.alpha_composite(layer)
    return canvas


def write_legacy_webps(variant: str) -> None:
    scale = 8
    full = render_full_canvas(variant, scale=scale)
    # Crop visible adaptive icon 72x72dp viewport (18..90)
    visible = full.crop((18 * scale, 18 * scale, 90 * scale, 90 * scale))
    vis_size = visible.size[0]  # 576

    # Build rounded-square and circular masked masters with slight standard outer inset
    inset = int(round(vis_size * 0.04))
    inner_size = vis_size - 2 * inset
    resized_inner = visible.resize((inner_size, inner_size), Image.Resampling.LANCZOS)

    square_master = Image.new("RGBA", (vis_size, vis_size), (0, 0, 0, 0))
    sq_mask = Image.new("L", (inner_size, inner_size), 0)
    ImageDraw.Draw(sq_mask).rounded_rectangle(
        [0, 0, inner_size - 1, inner_size - 1],
        radius=inner_size * 0.22,
        fill=255,
    )
    square_master.paste(resized_inner, (inset, inset), sq_mask)

    round_master = Image.new("RGBA", (vis_size, vis_size), (0, 0, 0, 0))
    rd_mask = Image.new("L", (inner_size, inner_size), 0)
    ImageDraw.Draw(rd_mask).ellipse([0, 0, inner_size - 1, inner_size - 1], fill=255)
    round_master.paste(resized_inner, (inset, inset), rd_mask)

    for density, px in DENSITIES.items():
        out_dir = RES_DIR / f"mipmap-{density}"
        out_dir.mkdir(parents=True, exist_ok=True)
        square_master.resize((px, px), Image.Resampling.LANCZOS).save(
            out_dir / "ic_launcher.webp", "WEBP", quality=95, method=6
        )
        round_master.resize((px, px), Image.Resampling.LANCZOS).save(
            out_dir / "ic_launcher_round.webp", "WEBP", quality=95, method=6
        )


def write_adaptive_xmls(variant: str) -> None:
    bg, fg, mono = build_c2_light_xmls() if variant == "c2-light" else build_c1_c2_xmls()
    drawable_dir = RES_DIR / "drawable"
    anydpi_dir = RES_DIR / "mipmap-anydpi"
    anydpi_dir.mkdir(parents=True, exist_ok=True)

    (drawable_dir / "ic_launcher_background.xml").write_text(bg, encoding="utf-8", newline="\n")
    (drawable_dir / "ic_launcher_foreground.xml").write_text(fg, encoding="utf-8", newline="\n")
    (drawable_dir / "ic_launcher_monochrome.xml").write_text(mono, encoding="utf-8", newline="\n")

    adaptive = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
"""
    (anydpi_dir / "ic_launcher.xml").write_text(adaptive, encoding="utf-8", newline="\n")
    (anydpi_dir / "ic_launcher_round.xml").write_text(adaptive, encoding="utf-8", newline="\n")


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate DeepKey launcher icon resources.")
    parser.add_argument(
        "--variant",
        choices=["c2-light", "c1-c2"],
        default="c2-light",
        help="Icon design variant to install into app/src/main/res (default: c2-light).",
    )
    args = parser.parse_args()
    write_adaptive_xmls(args.variant)
    write_legacy_webps(args.variant)
    print(f"Generated DeepKey icon assets for variant: {args.variant}")


if __name__ == "__main__":
    main()
