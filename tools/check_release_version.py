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

  * `versionCode` is greater than every *other* shipped tag's `versionCode`.
  * `versionName` matches no *other* shipped tag.

"Other" matters, and getting it wrong broke the v1.8.0 release: on a tag push the
runner checks out the tag being built, so that tag is in the list. Comparing the
build against itself reported `versionName "1.8.0" is already the tag v1.8.0`
and blocked the release of the very version it was validating. `GITHUB_REF_NAME`,
when it is a v* tag, is the tag under test and is excluded.

The three kinds of run are therefore not the same question:

  * A tag build is asking "may this version ship?" - it must beat every *other* tag.
  * A pull request is asking "may this merge?" - it must beat every tag, because a
    merged version that re-uses a shipped tag can never be released.
  * A push to the default branch is the code that just shipped. Its version
    legitimately equals the newest tag, so there is no question to ask and the
    check steps aside. Without this, every merge to main would turn red until
    somebody bumped a version that had only just been released.

Usage:  python3 tools/check_release_version.py [android/app/build.gradle] [git-root]
Exit:   0 clear to release, 1 a collision, 2 the file could not be read or parsed.
"""
from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path

VERSION_CODE = re.compile(r'^\s*versionCode\s+(\d+)', re.MULTILINE)
VERSION_NAME = re.compile(r'^\s*versionName\s+"([^"]+)"', re.MULTILINE)


def tag_under_test() -> str | None:
    """The v* tag this run is building, if it is a tag run rather than a branch run.

    `GITHUB_REF_NAME` is the branch name on a push to a branch and the tag name on a tag
    push. Only a `v*` value means there is a tag whose own version must not be held
    against it.
    """
    name = os.environ.get("GITHUB_REF_NAME", "")
    return name if name.startswith("v") else None


def is_post_release_default_branch() -> bool:
    """True on the push to the default branch that carries an already-shipped version.

    `GITHUB_REF` is `refs/heads/main` for that run and `refs/pull/N/merge` for a pull
    request, so a pull request is never mistaken for it. Outside Actions there is no
    `GITHUB_REF` and the check runs in full.
    """
    ref = os.environ.get("GITHUB_REF", "")
    if not ref.startswith("refs/heads/"):
        return False
    # `GITHUB_EVENT_NAME` is "push" for both a branch push and a tag push; the tag case is
    # already handled by tag_under_test, and refs/tags/ never reaches here.
    return os.environ.get("GITHUB_EVENT_NAME", "") == "push"


def tag_versions(root: Path, exclude: str | None = None) -> dict[str, int]:
    """versionName -> versionCode for every shipped v* tag except [excluding]."""
    try:
        names = subprocess.run(
            ["git", "-C", str(root), "tag", "-l", "v*"],
            capture_output=True, text=True, check=True,
        ).stdout.split()
    except (OSError, subprocess.CalledProcessError):
        # No git, or not a repository: nothing to compare against. Not a failure - CI has tags,
        # a source tarball does not, and failing there would be a false alarm.
        return {}

    if exclude:
        names = [n for n in names if n != exclude]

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

    if is_post_release_default_branch():
        # This is the code that just shipped, pushed to the default branch by the merge.
        # Its version equals the newest tag by definition.
        print(f":notice title=release version::{name} ({code}) is the default branch carrying a shipped version")
        return 0

    under_test = tag_under_test()
    shipped = tag_versions(root, exclude=under_test)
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

    comparing = "every other shipped tag" if under_test else "every shipped tag"
    suffix = f"; building {under_test}" if under_test else ""
    print(f":notice title=release version::{name} ({code}) postdates {comparing}{suffix}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
