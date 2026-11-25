#!/usr/bin/env python3
"""Fail the build if this APK would re-use a version that has already shipped.

This caught a real release-blocker: the deleted-catalogue work sat on `versionCode 34` and
`versionName "1.7.2"` - exactly what v1.7.2 shipped as. Three things then go wrong, and none of
them fail locally:

  * The release job compares the pushed tag to `versionName` and exits 1, so the tag cannot be cut.
  * The tag cannot be cut twice, so the version cannot simply be reused.
  * `AppUpdateNotifier` compares `BuildConfig.VERSION_NAME` against the latest GitHub release. A
    build numbered as an older release never prompts - and Android refuses to install a lower
    `versionCode` over a higher one, so those users cannot be moved forward at all.

CI passes green in all three cases, because nothing else reads the version. So the check lives
here and runs before Gradle, alongside the catalogue gate.

What it verifies, using the tags this checkout actually has:

  * `versionCode` is greater than every tag's `versionCode` on `v*` tags.
  * `versionName` matches no existing `v*` tag.

Usage:  python3 tools/check_release_version.py [android/app/build.gradle] [git-root]
Exit:   0 clear to release, 1 a collision, 2 the file could not be read or parsed.
"""
from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

VERSION_CODE = re.compile(r'^\s*versionCode\s+(\d+)', re.MULTILINE)
VERSION_NAME = re.compile(r'^\s*versionName\s+"([^"]+)"', re.MULTILINE)


def tag_versions(root: Path) -> dict[str, int]:
    """versionName -> versionCode for every v* tag reachable in this checkout."""
    try:
        names = subprocess.run(
            ["git", "-C", str(root), "tag", "-l", "v*"],
            capture_output=True, text=True, check=True,
        ).stdout.split()
    except (OSError, subprocess.CalledProcessError):
        # No git, or not a repository: nothing to compare against. Not a failure - CI has tags,
        # a source tarball does not, and failing there would be a false alarm.
        return {}

    out: dict[str, int] = {}
    for name in names:
        try:
            blob = subprocess.run(
                ["git", "-C", str(root), "show", f"refs/tags/{name}:android/app/build.gradle"],
                capture_output=True, text=True, check=True,
            ).stdout
        except subprocess.CalledProcessError:
            # A tag from before build.gradle lived at this path; skip rather than guess.
            continue
        code = VERSION_CODE.search(blob)
        if code:
            out[name.removeprefix("v")] = int(code.group(1))
    return out


def main(argv: list[str]) -> int:
    gradle = Path(argv[1]) if len(argv) > 1 else Path("android/app/build.gradle")
    root = Path(argv[2]) if len(argv) > 2 else Path(".")

    if not gradle.is_file():
        print(f"::error title=release version::not found: {gradle}")
        return 2
    text = gradle.read_text(encoding="utf-8")
    code_match = VERSION_CODE.search(text)
    name_match = VERSION_NAME.search(text)
    if not code_match or not name_match:
        print(f"::error title=release version::could not read versionCode/versionName from {gradle}")
        return 2

    code = int(code_match.group(1))
    name = name_match.group(1)

    shipped = tag_versions(root)
    problems: list[str] = []

    if name in shipped:
        problems.append(f'versionName "{name}" is already the tag v{name}')
    highest = max(shipped.values(), default=0)
    if code <= highest:
        clash = sorted(n for n, c in shipped.items() if c == code)
        problems.append(
            f"versionCode {code} is not greater than the highest shipped versionCode "
            f"{highest}" + (f" (already used by v{clash[0]})" if clash else ""),
        )

    if problems:
        for problem in problems:
            print(f"::error title=release version::{problem}")
        print(
            f"\nThis build would ship as {name} ({code}), which does not postdate the tags in\n"
            "this checkout. Bump versionCode and versionName together in\n"
            "android/app/build.gradle before merging or tagging.\n"
        )
        return 1

    print(f":notice title=release version::{name} ({code}) postdates every shipped tag")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
