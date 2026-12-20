#!/usr/bin/env python3
"""Generate Trosic's launcher artwork from the supplied ten-variant 3D icon pack.

Source: assets/brand/icon_variants (the user's updated Android adaptive-icon artwork).
Outputs: Android adaptive icon layers, picker previews, and the default in-app/Play Store marks.

Usage: python3 tools/brand/build_icons.py (needs Pillow and resvg-py)
"""
from __future__ import annotations

import io
import json
import pathlib
import re

from PIL import Image, ImageDraw
from resvg_py import svg_to_bytes

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCE = ROOT / "assets/brand/icon_variants"
RES = ROOT / "android/app/src/main/res"
PACK = json.loads((SOURCE / "manifest.json").read_text(encoding="utf-8"))
VARIANTS = PACK["variants"]
SIZE = 432
def rasterize(path: pathlib.Path, size: int = SIZE) -> Image.Image:
    png = svg_to_bytes(svg_path=str(path), width=size, height=size)
    return Image.open(io.BytesIO(png)).convert("RGBA")


def write_png(image: Image.Image, path: pathlib.Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, format="PNG", optimize=True)


def rounded_tile(image: Image.Image) -> Image.Image:
    image = image.convert("RGBA")
    mask = Image.new("L", image.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        (0, 0, image.width - 1, image.height - 1),
        radius=round(min(image.size) * 0.22),
        fill=255,
    )
    image.putalpha(mask)
    return image


def adaptive_xml(background: str, foreground: str, monochrome: bool) -> str:
    mono = f'\n    <monochrome android:drawable="@drawable/launcher_monochrome" />' if monochrome else ""
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        f'    <background android:drawable="@drawable/launcher_{background}_background" />\n'
        f'    <foreground android:drawable="@drawable/launcher_{foreground}_foreground" />'
        f'{mono}\n'
        '</adaptive-icon>\n'
    )


def main() -> None:
    drawables = RES / "drawable-nodpi"
    mipmaps_v26 = RES / "mipmap-anydpi-v26"
    mipmaps_v33 = RES / "mipmap-anydpi-v33"
    mipmaps_v26.mkdir(parents=True, exist_ok=True)
    mipmaps_v33.mkdir(parents=True, exist_ok=True)
    mono = rasterize(SOURCE / PACK["monochrome"])
    write_png(mono, drawables / "launcher_monochrome.png")

    previews: dict[str, Image.Image] = {}
    for variant in VARIANTS:
        icon_id = variant["id"]
        if not re.fullmatch(r"[a-z][a-z0-9_]*", icon_id):
            raise SystemExit(f"unsafe variant id: {icon_id!r}")
        foreground = rasterize(SOURCE / variant["foreground_svg"])
        background = rasterize(SOURCE / variant["background_svg"])
        write_png(foreground, drawables / f"launcher_{icon_id}_foreground.png")
        write_png(background, drawables / f"launcher_{icon_id}_background.png")
        preview = background.copy()
        preview.alpha_composite(foreground)
        previews[icon_id] = preview
        write_png(rounded_tile(preview), drawables / f"app_icon_preview_{icon_id}.png")
        for directory, has_monochrome in ((mipmaps_v26, False), (mipmaps_v33, True)):
            (directory / f"ic_launcher_{icon_id}.xml").write_text(
                adaptive_xml(icon_id, icon_id, has_monochrome), encoding="utf-8"
            )

    default = previews["midnight"].resize((512, 512), Image.Resampling.LANCZOS)
    default_tile = rounded_tile(default)
    write_png(default_tile, ROOT / "assets/icon.png")
    write_png(default, ROOT / "android/app/src/main/ic_launcher-playstore.png")
    write_png(default_tile, drawables / "trosic_brand_icon.png")
    for variant in VARIANTS:
        name = "".join(part.capitalize() for part in variant["id"].split("_"))
        preview = previews[variant["id"]].resize((192, 192), Image.Resampling.LANCZOS)
        write_png(rounded_tile(preview), ROOT / f"assets/icons/{name}Icon.png")

    # Keep the existing wordmark, but pair it with the new 3D Midnight mark in the README banner.
    wordmark = Image.open(ROOT / "assets/brand/trosic_wordmark.png").convert("RGBA")
    banner = Image.new("RGBA", (1754, 500), (255, 255, 255, 255))
    banner_icon = default_tile.resize((380, 380), Image.Resampling.LANCZOS)
    banner.alpha_composite(banner_icon, (125, 60))
    target_height = 190
    target_width = round(wordmark.width * target_height / wordmark.height)
    wordmark = wordmark.resize((target_width, target_height), Image.Resampling.LANCZOS)
    banner.alpha_composite(wordmark, (610, (500 - target_height) // 2))
    write_png(banner, ROOT / "assets/banner.png")

    # Android's application/round-icon fallback and the alias for Midnight share the same art.
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        for directory, has_monochrome in ((mipmaps_v26, False), (mipmaps_v33, True)):
            (directory / name).write_text(
                adaptive_xml("midnight", "midnight", has_monochrome), encoding="utf-8"
            )

    print(f"Generated {len(VARIANTS)} adaptive icon variants from {SOURCE.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
