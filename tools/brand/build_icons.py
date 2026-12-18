#!/usr/bin/env python3
"""Generate every Trosic brand asset from the supplied music-note mark.

Source artwork:
- ``assets/brand/trosic_mark_source.png``: the blue/cyan note on black.
- ``assets/brand/trosic_logo_lockup_source.jpg``: the supplied app-icon + wordmark lockup.

The black-backed note is extracted as a transparency mask and recoloured for each theme.
Launcher icons, adaptive layers, in-app branding, icon-picker previews and the README banner are
all regenerated here so the new mark is used consistently.

Usage:  python3 tools/brand/build_icons.py     (needs Pillow)
"""

from __future__ import annotations

import pathlib

from PIL import Image, ImageDraw, ImageOps

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCE = ROOT / "assets/brand/trosic_mark_source.png"
LOCKUP_SOURCE = ROOT / "assets/brand/trosic_logo_lockup_source.jpg"
RES = ROOT / "android/app/src/main/res"

# New brand palette, sampled to stay close to the supplied icon.
NAVY = (8, 25, 68)  # #081944
CYAN = (0, 229, 224)
BLUE = (0, 133, 255)
CORAL = (255, 122, 90)
VIOLET = (123, 92, 255)
PAPER = (244, 244, 246)
INK = (18, 21, 35)

DENSITIES = {  # dir suffix: (legacy icon px, adaptive 108dp px)
    "mdpi": (48, 108),
    "hdpi": (72, 162),
    "xhdpi": (96, 216),
    "xxhdpi": (144, 324),
    "xxxhdpi": (192, 432),
}


def mark_alpha() -> Image.Image:
    """Extract the note silhouette from its black background, preserving antialiased edges."""
    src = Image.open(SOURCE).convert("RGBA")
    # The supplied PNG already carries the note's antialiased transparency. Preserve that channel:
    # its transparent pixels contain arbitrary RGB values that must not be mistaken for artwork.
    alpha = src.getchannel("A")
    # The transparent background includes a little low-alpha image noise. Find the actual symbol
    # with a conservative coverage threshold, then suppress that noise while retaining antialiased
    # edges inside the symbol's bounds.
    bbox = alpha.point(lambda value: 255 if value >= 32 else 0).getbbox()
    if bbox is None:
        raise SystemExit("source note mark is empty")
    return alpha.crop(bbox).point(
        lambda value: 0 if value < 16 else round((value - 16) * 255 / (255 - 16))
    )


def gradient(size: tuple[int, int], c1=CYAN, c2=BLUE) -> Image.Image:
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
    """Scale the note to `height` and paint it with a colour or image."""
    w = max(1, round(mask.width * height / mask.height))
    m = mask.resize((w, height), Image.Resampling.LANCZOS)
    if isinstance(fill, Image.Image):
        art = fill.convert("RGB").resize((w, height), Image.Resampling.LANCZOS).convert("RGBA")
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
    """A complete launcher icon: a themed field with the supplied music-note mark."""
    bg = gradient((size, size), CORAL, VIOLET) if background == "gradient" else Image.new("RGB", (size, size), background)
    canvas = bg.convert("RGBA")
    art = tinted_mark(MARK, round(size * 0.68), art_fill)
    canvas.alpha_composite(art, ((size - art.width) // 2, (size - art.height) // 2))
    canvas.putalpha(circle_mask(size) if round_ else rounded_mask(size))
    return canvas


def adaptive_foreground(size: int, art_fill) -> Image.Image:
    """108dp adaptive foreground with the note inside Android's safe zone."""
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    art = tinted_mark(MARK, round(size * 0.66), art_fill)
    canvas.alpha_composite(art, ((size - art.width) // 2, (size - art.height) // 2))
    return canvas


def mono_layer(size: int) -> Image.Image:
    return adaptive_foreground(size, (255, 255, 255, 255))


def write(img: Image.Image, path: pathlib.Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)


def wordmark_image() -> Image.Image:
    """Extract the supplied Trosic wordmark as transparent artwork, not recreated type."""
    source = Image.open(LOCKUP_SOURCE).convert("RGB")
    # The lockup's wordmark sits below the app tile. Invert luminance to turn its white paper
    # background into alpha while keeping the supplied lettering and its antialiased edges.
    crop = source.crop((250, 700, 775, 875))
    alpha = ImageOps.invert(ImageOps.grayscale(crop)).point(
        lambda value: max(0, min(255, round((value - 14) * 255 / (255 - 14))))
    )
    bbox = alpha.getbbox()
    if bbox is None:
        raise SystemExit("wordmark could not be extracted from the lockup source")
    alpha = alpha.crop(bbox)
    wordmark = Image.new("RGBA", alpha.size, INK + (255,))
    wordmark.putalpha(alpha)
    return wordmark


def banner() -> Image.Image:
    """Wide README banner using the new icon and the exact supplied wordmark artwork."""
    width, height = 1754, 500
    canvas = Image.new("RGBA", (width, height), (255, 255, 255, 255))

    icon = app_icon(380, NAVY, gradient((380, 380), CYAN, BLUE))
    canvas.alpha_composite(icon, (125, 60))

    wordmark = WORDMARK.copy()
    target_height = 190
    target_width = round(wordmark.width * target_height / wordmark.height)
    wordmark = wordmark.resize((target_width, target_height), Image.Resampling.LANCZOS)
    canvas.alpha_composite(wordmark, (610, (height - target_height) // 2))
    return canvas


MARK = mark_alpha()
WORDMARK = wordmark_image()

if __name__ == "__main__":
    cyan_blue = gradient((512, 512), CYAN, BLUE)

    # Launcher icons + adaptive layers, per density. The three legacy choices remain available;
    # every style now uses the new note mark rather than the retired equaliser-T artwork.
    for density, (legacy, fg) in DENSITIES.items():
        mip = RES / f"mipmap-{density}"

        write(app_icon(legacy, NAVY, gradient((legacy, legacy), CYAN, BLUE)), mip / "ic_launcher.png")
        write(app_icon(legacy, NAVY, gradient((legacy, legacy), CYAN, BLUE), round_=True), mip / "ic_launcher_round.png")
        write(adaptive_foreground(fg, gradient((fg, fg), CYAN, BLUE)), mip / "ic_launcher_foreground.png")

        write(app_icon(legacy, "gradient", (255, 255, 255, 255)), mip / "ic_launcher_aurora.png")
        write(app_icon(legacy, "gradient", (255, 255, 255, 255), round_=True), mip / "ic_launcher_aurora_round.png")
        write(adaptive_foreground(fg, (255, 255, 255, 255)), mip / "ic_launcher_aurora_foreground.png")

        write(app_icon(legacy, PAPER, INK + (255,)), mip / "ic_launcher_ink.png")
        write(app_icon(legacy, PAPER, INK + (255,), round_=True), mip / "ic_launcher_ink_round.png")
        write(adaptive_foreground(fg, INK + (255,)), mip / "ic_launcher_ink_foreground.png")

    # Full-color app icon and transparent note used by the actual Compose header and sign-in UI.
    icon = app_icon(512, NAVY, cyan_blue)
    write(icon, ROOT / "assets/icon.png")
    write(icon, RES / "drawable-nodpi/trosic_brand_icon.png")
    write(adaptive_foreground(512, cyan_blue), RES / "drawable-nodpi/trosic_brand_mark.png")

    # Exact wordmark art from the supplied reference; generated once for README and Android UI.
    write(WORDMARK, ROOT / "assets/brand/trosic_wordmark.png")
    write(WORDMARK, RES / "drawable-nodpi/trosic_wordmark.png")

    # Icon-picker previews retain the three existing styles but carry the replacement mark.
    for name, bg, fill in (
        ("DefaultIcon", NAVY, gradient((192, 192), CYAN, BLUE)),
        ("AuroraIcon", "gradient", (255, 255, 255, 255)),
        ("InkIcon", PAPER, INK + (255,)),
    ):
        write(app_icon(192, bg, fill), ROOT / f"assets/icons/{name}.png")

    # README banner: new app icon + the supplied logo wordmark.
    write(banner(), ROOT / "assets/banner.png")
    print("new Trosic brand assets written")
