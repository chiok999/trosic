#!/usr/bin/env python3
"""Generate Trosic's launcher artwork from the flat soundwave adaptive icon pack.

Source: assets/brand/icon_variants (the supplied nine-theme icon pack).
Outputs: Android adaptive layers, in-app previews, Play Store icon, and app branding marks.

Usage: python3 tools/brand/build_icons.py (needs Pillow and resvg-py)
"""
from __future__ import annotations

import io
import json
import pathlib
import re

from PIL import Image
from resvg_py import svg_to_bytes

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCE = ROOT / "assets/brand/icon_variants"
RES = ROOT / "android/app/src/main/res"
ASSET_ICONS = ROOT / "assets/icons"
PACK = json.loads((SOURCE / "manifest.json").read_text(encoding="utf-8"))
VARIANTS = PACK["variants"]
SIZE = 432


def rasterize(path: pathlib.Path, size: int = SIZE) -> Image.Image:
    png = svg_to_bytes(svg_path=str(path), width=size, height=size)
    return Image.open(io.BytesIO(png)).convert("RGBA")


def write_png(image: Image.Image, path: pathlib.Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, format="PNG", optimize=True)


def clean_stale_outputs(icon_ids: set[str]) -> None:
    """Remove generated artwork/resources from variants no longer in the supplied pack."""
    drawables = RES / "drawable-nodpi"
    generated_png = re.compile(r"(?:launcher_.+_(?:foreground|background)|app_icon_preview_.+)\.png")
    for path in drawables.glob("*.png"):
        if generated_png.fullmatch(path.name):
            match = re.match(r"(?:launcher_|app_icon_preview_)(.+?)(?:_(?:foreground|background))?\.png$", path.name)
            if (
                match
                and match.group(1) not in icon_ids
                and match.group(1) != "monochrome"
                and path.name != "launcher_soundwave_foreground.png"
            ):
                path.unlink()

    # Every theme uses the same soundwave silhouette. Keep one shared foreground layer
    # rather than duplicate PNGs that trigger Android's IconDuplicates lint check.
    for path in drawables.glob("launcher_*_foreground.png"):
        if path.name != "launcher_soundwave_foreground.png":
            path.unlink()

    valid_xml = {"ic_launcher.xml", "ic_launcher_round.xml"}
    valid_xml.update(f"ic_launcher_{icon_id}.xml" for icon_id in icon_ids)
    for directory in (RES / "mipmap-anydpi", RES / "mipmap-anydpi-v33"):
        if directory.exists():
            for path in directory.glob("ic_launcher*.xml"):
                if path.name not in valid_xml:
                    path.unlink()

    # The previous pack generated density-specific bitmap launchers; adaptive resources now own
    # the launcher identity, so don't leave legacy bitmap icons beside them.
    for directory in RES.glob("mipmap-*"):
        if "anydpi" in directory.name:
            continue
        for path in directory.glob("ic_launcher*.png"):
            path.unlink()

    ASSET_ICONS.mkdir(parents=True, exist_ok=True)
    valid_asset_icons = {
        "".join(part.capitalize() for part in icon_id.split("_")) + "Icon.png"
        for icon_id in icon_ids
    }
    for path in ASSET_ICONS.glob("*Icon.png"):
        if path.name not in valid_asset_icons:
            path.unlink()


def adaptive_xml(background: str, monochrome: bool) -> str:
    mono = f'\n    <monochrome android:drawable="@drawable/launcher_monochrome" />' if monochrome else ""
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        f'    <background android:drawable="@drawable/launcher_{background}_background" />\n'
        '    <foreground android:drawable="@drawable/launcher_soundwave_foreground" />'
        f'{mono}\n'
        '</adaptive-icon>\n'
    )


def main() -> None:
    drawables = RES / "drawable-nodpi"
    mipmaps = RES / "mipmap-anydpi"
    mipmaps_v33 = RES / "mipmap-anydpi-v33"
    icon_ids = {variant["id"] for variant in VARIANTS}
    if "midnight" not in icon_ids:
        raise SystemExit("the supplied icon pack must contain the Midnight default")
    clean_stale_outputs(icon_ids)
    mipmaps.mkdir(parents=True, exist_ok=True)
    mipmaps_v33.mkdir(parents=True, exist_ok=True)

    monochrome = rasterize(SOURCE / PACK["monochrome_svg"])
    write_png(monochrome, drawables / "launcher_monochrome.png")

    previews: dict[str, Image.Image] = {}
    shared_foreground = rasterize(SOURCE / VARIANTS[0]["foreground_svg"])
    write_png(shared_foreground, drawables / "launcher_soundwave_foreground.png")
    for variant in VARIANTS:
        icon_id = variant["id"]
        if not re.fullmatch(r"[a-z][a-z0-9_]*", icon_id):
            raise SystemExit(f"unsafe variant id: {icon_id!r}")
        background = rasterize(SOURCE / variant["background_svg"])
        preview = rasterize(SOURCE / variant["preview_squircle_svg"])
        write_png(background, drawables / f"launcher_{icon_id}_background.png")
        write_png(preview, drawables / f"app_icon_preview_{icon_id}.png")
        previews[icon_id] = preview
        for directory, has_monochrome in ((mipmaps, False), (mipmaps_v33, True)):
            (directory / f"ic_launcher_{icon_id}.xml").write_text(
                adaptive_xml(icon_id, has_monochrome), encoding="utf-8"
            )

    default = previews["midnight"].resize((512, 512), Image.Resampling.LANCZOS)
    write_png(default, ROOT / "assets/icon.png")
    write_png(default, ROOT / "android/app/src/main/ic_launcher-playstore.png")
    write_png(default, drawables / "trosic_brand_icon.png")
    for variant in VARIANTS:
        name = "".join(part.capitalize() for part in variant["id"].split("_"))
        preview = previews[variant["id"]].resize((192, 192), Image.Resampling.LANCZOS)
        write_png(preview, ASSET_ICONS / f"{name}Icon.png")

    # Keep the existing wordmark and pair it with the new Midnight soundwave mark.
    wordmark_path = ROOT / "assets/brand/trosic_wordmark.png"
    if wordmark_path.is_file():
        wordmark = Image.open(wordmark_path).convert("RGBA")
        banner = Image.new("RGBA", (1754, 500), (255, 255, 255, 255))
        banner_icon = default.resize((380, 380), Image.Resampling.LANCZOS)
        banner.alpha_composite(banner_icon, (125, 60))
        target_height = 190
        target_width = round(wordmark.width * target_height / wordmark.height)
        wordmark = wordmark.resize((target_width, target_height), Image.Resampling.LANCZOS)
        banner.alpha_composite(wordmark, (610, (500 - target_height) // 2))
        write_png(banner, ROOT / "assets/banner.png")

    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        for directory, has_monochrome in ((mipmaps, False), (mipmaps_v33, True)):
            (directory / name).write_text(
                adaptive_xml("midnight", has_monochrome), encoding="utf-8"
            )

    print(f"Generated {len(VARIANTS)} adaptive icon variants from {SOURCE.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
