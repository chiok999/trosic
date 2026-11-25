#!/usr/bin/env python3
"""Fail the build if the deleted static catalogue, or an unwired setting, comes back.

Three releases shipped a design preview whose shelves held a fixed catalogue: 30 tracks, 16
playlists, ten "favourite" artists (with a real artist credited as the curator), fake charts,
fake new releases, fake podcasts, ten genres, 36 categories, and a hero that claimed
"60 tracks · 3h 12m" for every account regardless of what the session held. Nothing in it came
from Deezer, which is why it looked real: a fabricated tile and a live tile are the same pixels.

The catalogue is deleted and every surface now reads `LiveBrowse.kt` (live data) or an explicit
empty state. This script is the part of that change a compiler cannot give us. A `DESIGN_*` list
reintroduced tomorrow compiles, renders, and reviews fine - and ships the same lie again.

Two checks:

  * Hardcoded catalogue names. `DESIGN_<SHELF>` identifiers are the shape the fakes took. The
    live mapping has no reason to declare one; if it does, it is a static list by another name.
  * Unwired settings. Crossfade, gapless, data saver, the cache-limit slider and the two
    notification toggles were removed *because nothing read them*. A toggle that changes no
    behaviour is worse than a missing feature: the user sets it and believes it took effect.

Comments are stripped before scanning. The deletions are documented in the doc blocks above the
code that replaced them - naming the invented string is how the next reader learns why it must
not return. Only executable code is a regression.

Usage:  python3 tools/check_fake_catalogue.py [source-root]
Exit:   0 clean, 1 something came back, 2 no sources found (misconfigured path)
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

# `DESIGN_PALETTE`, `designArt` and `designHash` are design language, not account data: a tile's
# colour is derived from its own title and asserts nothing about the user. Only the shelves were
# fabricated, so only they are forbidden.
FORBIDDEN_CATALOGUE = re.compile(
    r"\bDESIGN_(?:TRACKS|PLAYLISTS|ARTISTS|FAVOURITE_ARTISTS|HOME_MADE|MIXES|FRESH_PICKS"
    r"|NEW_RELEASES|PODCASTS|GENRES|CATEGORIES|EXPLORE_TILES|LIBRARY_ITEMS|HOME_MODES|MOODS|CHARTS)\b"
)

# The two invented claims that are not merely stale but actively misleading.
FORBIDDEN_CLAIMS = {
    r"curated by": "a real artist was credited as a playlist curator",
    r"3h 12m": 'the hero printed "60 tracks · 3h 12m" for every account',
}

# A control whose backing implementation does not exist. Restoring any of these is only correct
# together with the code that honours it, and that must be a deliberate, reviewed change.
FORBIDDEN_SETTINGS = re.compile(
    r"\b(?:crossfade|gapless|dataSaver|cacheLimit|notifyNewMusic|notifyPlaylistUpdates"
    r"|personalised)\b",
    re.IGNORECASE,
)


def code_only(text: str) -> str:
    """Drop comment lines so documentation about a deleted fake never trips the check."""
    kept = [
        line
        for line in text.splitlines()
        if not line.lstrip().startswith(("//", "*", "/*"))
    ]
    return "\n".join(kept)


def main(argv: list[str]) -> int:
    root = Path(argv[1]) if len(argv) > 1 else Path("android/app/src/main/java")
    if not root.is_dir():
        print(f"::error title=fake catalogue gate::source root not found: {root}")
        return 2

    sources = sorted(root.rglob("*.kt"))
    if not sources:
        print(f"::error title=fake catalogue gate::no Kotlin sources under {root}")
        return 2

    problems: list[str] = []
    for path in sources:
        code = code_only(path.read_text(encoding="utf-8"))
        where = path.name

        for match in FORBIDDEN_CATALOGUE.finditer(code):
            problems.append(f"{where}: static catalogue `{match.group(0)}`")
        for pattern, why in FORBIDDEN_CLAIMS.items():
            if re.search(pattern, code, re.IGNORECASE):
                problems.append(f"{where}: {why}")
        for match in FORBIDDEN_SETTINGS.finditer(code):
            problems.append(f"{where}: `{match.group(0)}` has no implementation")

    if problems:
        for problem in problems:
            print(f"::error title=fake catalogue gate::{problem}")
        print(
            "\nThe deleted catalogue came back. Build the surface from live Deezer data\n"
            "(app/trosic/ui/LiveBrowse.kt) or show an empty state - never a plausible fake.\n"
            "If a setting is genuinely implemented now, wire it and remove it from\n"
            "tools/check_fake_catalogue.py in the same change.\n"
        )
        return 1

    print(f":notice title=fake catalogue gate::clean - {len(sources)} UI files, no static catalogue")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
