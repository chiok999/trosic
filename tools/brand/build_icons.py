#!/usr/bin/env python3
"""Generate every Trosic brand asset from one source mark.

The mark (a T whose stem is a stack of equalizer bars) lives in
``assets/brand/trosic_mark_source.png`` as pure white on flat #14142A.
Everything else - launcher icons per density, adaptive-icon layers,
monochrome layers, in-app logos, icon-picker previews and the README
banner - is derived from it here, so the whole brand stays consistent
and can be regenerated after any tweak to the mark.

Usage:  python3 tools/brand/build_icons.py     (needs Pillow)
"""

from __future__ import annotations

import pathlib
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCE = ROOT / "assets/brand/trosic_mark_source.png"
RES = ROOT / "android/app/src/main/res"

# Brand palette
INDIGO = (20, 20, 40)  # #141428 - primary background
CORAL = (255, 122, 90)  # #FF7A5A
VIOLET = (123, 92, 255)  # #7B5CFF
PAPER = (244, 244, 246)  # #F4F4F6 - "Ink" variant background

DENSITIES = {  # dir suffix: (legacy icon px, adaptive 108dp px)
    "mdpi": (48, 108),
    "hdpi": (72, 162),
    "xhdpi": (96, 216),
    "xxhdpi": (144, 324),
    "xxxhdpi": (192, 432),
}


def mark_alpha() -> Image.Image:
    """Extract the mark as an L-mode alpha mask, cropped to its bounding box."""
    src = Image.open(SOURCE).convert("RGB")
    lum = src.convert("L")
    # Flat #14142A background -> 0 alpha, white mark -> 255, anti-aliased edges in between.
    alpha = lum.point(lambda v: max(0, min(255, int((v - 40) * 255 / (255 - 40)))))
    bbox = alpha.getbbox()
    if bbox is None:
        sys.exit("source mark is empty")
    return alpha.crop(bbox)


def gradient(size: tuple[int, int], c1=CORAL, c2=VIOLET) -> Image.Image:
    """Diagonal two-colour gradient."""
    w, h = size
    grad = Image.new("RGB", (w, h))
    px = grad.load()
    for y in range(h):
        for x in range(w):
            t = (x / max(w - 1, 1) + y / max(h - 1, 1)) / 2
            px[x, y] = tuple(round(a + (b - a) * t) for a, b in zip(c1, c2))
    return grad


def tinted_mark(mask: Image.Image, height: int, fill) -> Image.Image:
    """Scale the mask to `height` and paint it with a colour or an image."""
    w = max(1, round(mask.width * height / mask.height))
    m = mask.resize((w, height), Image.LANCZOS)
    if isinstance(fill, Image.Image):
        art = fill.convert("RGB").resize((w, height), Image.LANCZOS).convert("RGBA")
    else:
        art = Image.new("RGBA", (w, height), fill)
    art.putalpha(m)
    return art


def rounded_mask(size: int, radius_ratio: float = 0.22) -> Image.Image:
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle(
        (0, 0, size - 1, size - 1), radius=round(size * radius_ratio), fill=255
    )
    return m


def circle_mask(size: int) -> Image.Image:
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).ellipse((0, 0, size - 1, size - 1), fill=255)
    return m


def app_icon(size: int, background, art_fill, round_: bool = False) -> Image.Image:
    """A plain launcher icon: coloured background + centred mark."""
    bg = gradient((size, size)) if background == "gradient" else Image.new("RGB", (size, size), background)
    canvas = bg.convert("RGBA")
    art = tinted_mark(MARK, round(size * 0.60), art_fill)
    canvas.alpha_composite(art, ((size - art.width) // 2, (size - art.height) // 2))
    canvas.putalpha(circle_mask(size) if round_ else rounded_mask(size))
    return canvas


def adaptive_foreground(size: int, art_fill) -> Image.Image:
    """108dp adaptive foreground, mark inside the 66% safe zone."""
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    art = tinted_mark(MARK, round(size * 0.60), art_fill)
    canvas.alpha_composite(art, ((size - art.width) // 2, (size - art.height) // 2))
    return canvas


def mono_layer(size: int) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    art = tinted_mark(MARK, round(size * 0.60), (255, 255, 255, 255))
    canvas.alpha_composite(art, ((size - art.width) // 2, (size - art.height) // 2))
    return canvas


def write(img: Image.Image, path: pathlib.Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)


def banner() -> Image.Image:
    """README banner: mark + TROSIC wordmark + tagline."""
    W, H = 1754, 500
    canvas = Image.new("RGBA", (W, H), INDIGO + (255,))
    # subtle corner glow
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for i in range(90, 0, -1):
        gd.ellipse(
            (W - 520 - i * 6, -260 - i * 6, W + 220 + i * 6, 460 + i * 6),
            fill=(123, 92, 255, 1),
        )
    canvas.alpha_composite(glow)

    art = tinted_mark(MARK, 300, gradient((400, 400)))
    canvas.alpha_composite(art, (150, (H - art.height) // 2))

    bold = ROOT / "assets/fonts/MabryProBlack.otf"
    regular = ROOT / "assets/fonts/MabryPro.otf"
    if bold.exists():
        draw = ImageDraw.Draw(canvas)
        f_big = ImageFont.truetype(str(bold), 150)
        f_small = ImageFont.truetype(str(regular), 40)
        draw.text((560, 168), "TROSIC", font=f_big, fill=(255, 255, 255, 255))
        draw.text((566, 330), "music, unfrozen", font=f_small, fill=(200, 195, 230, 255))
    return canvas


MARK = mark_alpha()

if __name__ == "__main__":
    # Launcher icons + adaptive layers, per density
    for density, (legacy, fg) in DENSITIES.items():
        mip = RES / f"mipmap-{density}"
        drawable = RES / f"drawable-{density}"

        # Default: gradient mark on deep indigo
        write(app_icon(legacy, INDIGO, gradient((legacy, legacy))), mip / "ic_launcher.png")
        write(app_icon(legacy, INDIGO, gradient((legacy, legacy)), round_=True), mip / "ic_launcher_round.png")
        write(adaptive_foreground(fg, gradient((fg, fg))), mip / "ic_launcher_foreground.png")
        write(mono_layer(fg), drawable / "ic_launcher_mono_foreground.png")

        # Aurora: white mark on coral -> violet gradient
        write(app_icon(legacy, "gradient", (255, 255, 255, 255)), mip / "ic_launcher_aurora.png")
        write(app_icon(legacy, "gradient", (255, 255, 255, 255), round_=True), mip / "ic_launcher_aurora_round.png")
        write(adaptive_foreground(fg, (255, 255, 255, 255)), mip / "ic_launcher_aurora_foreground.png")
        write(mono_layer(fg), drawable / "ic_launcher_aurora_mono_foreground.png")

        # Ink: dark mark on paper
        write(app_icon(legacy, PAPER, INDIGO + (255,)), mip / "ic_launcher_ink.png")
        write(app_icon(legacy, PAPER, INDIGO + (255,), round_=True), mip / "ic_launcher_ink_round.png")
        write(adaptive_foreground(fg, INDIGO + (255,)), mip / "ic_launcher_ink_foreground.png")
        write(mono_layer(fg), drawable / "ic_launcher_ink_mono_foreground.png")

    # In-app logo (home screen title, settings header): transparent gradient mark
    logo = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    art = tinted_mark(MARK, 440, gradient((512, 512)))
    logo.alpha_composite(art, ((512 - art.width) // 2, (512 - art.height) // 2))
    write(logo, ROOT / "assets/icon.png")

    # Icon-picker previews
    for name, bg, fill in (
        ("DefaultIcon", INDIGO, gradient((192, 192))),
        ("AuroraIcon", "gradient", (255, 255, 255, 255)),
        ("InkIcon", PAPER, INDIGO + (255,)),
    ):
        write(app_icon(192, bg, fill), ROOT / f"assets/icons/{name}.png")

    # README banner
    write(banner(), ROOT / "assets/banner.png")
    print("brand assets written")
