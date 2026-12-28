#!/usr/bin/env python3
"""Fail the build if code writes into a cache folder FileProvider cannot serve.

`FileProvider.getUriForFile` throws IllegalArgumentException for any file outside the roots
declared in `res/xml/app_update_paths.xml`. The lyrics-share export wrote renders into
`cacheDir/lyrics-share/` for two releases while that folder was missing from the paths file:
every Share tap failed, the exception was swallowed, and the sheet told the user their line
count was the problem. One declared path is the whole fix - and one forgotten folder is the
whole regression, so the declaration gets a gate of its own.

The check is one-directional: every `cacheDir/<folder>` the Kotlin sources construct must be
declared. Extra declarations are harmless (the replay folders sit there for the same reason).

Comments are stripped before scanning.

Usage:  python3 tools/check_fileprovider_paths.py [source-root] [paths-xml]
Exit:   0 clean, 1 undeclared folder found, 2 no sources found (misconfigured path)
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

# cacheDir subfolders as constructed in code: File(context.cacheDir, "name"), File(cacheDir, "name"),
# or a const val holding the name. String templates with interpolation are skipped on purpose.
CACHE_DIR_LITERAL = re.compile(r"""cacheDir\s*,\s*"([^"$]{1,64})\"""")
CACHE_DIR_CONST = re.compile(r"""=\s*"([^"$]{1,64})\"\s*$""", re.MULTILINE)
PATH_ATTR = re.compile(r"""path="([^"]+)\"""")
LINE_COMMENT = re.compile(r"//[^\n]*")


def strip_comments(text: str) -> str:
    return LINE_COMMENT.sub("", text)


def main(argv: list[str]) -> int:
    source_root = Path(argv[1]) if len(argv) > 1 else Path("android/app/src/main/java")
    paths_xml = Path(argv[2]) if len(argv) > 2 else Path("android/app/src/main/res/xml/app_update_paths.xml")

    if not source_root.is_dir() or not paths_xml.is_file():
        print(f"missing inputs: {source_root} / {paths_xml}", file=sys.stderr)
        return 2

    declared = {p.rstrip("/") for p in PATH_ATTR.findall(paths_xml.read_text(encoding="utf-8"))}

    used: dict[str, list[str]] = {}
    files = list(source_root.rglob("*.kt"))
    if not files:
        print(f"no Kotlin sources under {source_root}", file=sys.stderr)
        return 2
    for f in files:
        text = strip_comments(f.read_text(encoding="utf-8", errors="replace"))
        candidates: set[str] = set()
        for m in CACHE_DIR_LITERAL.finditer(text):
            candidates.add(m.group(1))
        # Folder constants are passed to File(...): track simple `const val X_DIR = "folder"`
        # declarations only — a name ending in DIR is a folder by declaration, where a mere
        # SHARE in the name also matches SharedPreferences names ("lyrics_share" prefs).
        for m in re.finditer(r"""(?:const\s+)?val\s+(\w*DIR)\s*=\s*"([^"$]{1,64})\"""", text):
            candidates.add(m.group(2))
        for name in candidates:
            # A dotted name is a file (replay26/soundtrack-v3.wav), not a cache folder.
            if "." in name:
                continue
            used.setdefault(name.rstrip("/"), []).append(str(f))

    missing = {name: sites for name, sites in used.items() if name not in declared and name != ""}
    if missing:
        print("cache folders handed to FileProvider but not declared in app_update_paths.xml:", file=sys.stderr)
        for name, sites in sorted(missing.items()):
            for site in sites[:3]:
                print(f"  {name}/  <- {site}", file=sys.stderr)
        print("Add <cache-path name=... path=\"<folder>/\" /> for each.", file=sys.stderr)
        return 1
    print(f"fileprovider paths ok: {len(used)} cache folder(s) declared")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
