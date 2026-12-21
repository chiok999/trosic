#!/usr/bin/env python3
"""Print the JUnit XML failures Gradle leaves behind, with their messages.

`gradle test` tells you *which* test failed and nothing else; the assertion message and the
first stack frames only exist in the XML report and in the log file, and the log file lives on
the runner. When the tests run in CI and the only window into them is a workflow annotation,
"BrowsePresenterTest > some test FAILED" is not enough to fix anything.

Usage: tools/show_test_failures.py [build-root ...]

Prints `classname.test: message` followed by the first few stack frames that are inside this
project, for every failed test case it can find. Exits 0 whether or not it found failures, so
it is safe to call unconditionally from a workflow's failure path.
"""

from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

DEFAULT_ROOTS = ("build", "android")
FRAMES = 4


def failures_in(report: Path):
    """Every failed or errored test case in one JUnit XML report."""
    try:
        tree = ET.parse(report)
    except (ET.ParseError, OSError):
        return
    for case in tree.iter("testcase"):
        for problem in list(case.iter("failure")) + list(case.iter("error")):
            yield case, problem


def our_frames(text: str) -> list[str]:
    """The stack frames that point at this project, which are the only ones worth reading."""
    return [
        line.strip()
        for line in text.splitlines()
        if "app.trosic" in line
    ][:FRAMES]


def main(argv: list[str]) -> int:
    roots = [Path(root) for root in argv] or [Path(root) for root in DEFAULT_ROOTS]
    reports = sorted(
        {
            report
            for root in roots
            if root.exists()
            for report in root.rglob("TEST-*.xml")
        }
    )

    found = 0
    for report in reports:
        for case, problem in failures_in(report):
            found += 1
            message = (problem.get("message") or "").strip()
            name = f"{case.get('classname', '?')}.{case.get('name', '?')}"
            print(f"FAIL {name}")
            if message:
                print(f"  {message}")
            # Android instrumentation XML often leaves the JUnit `message` attribute empty and
            # puts the actual assertion/Compose error in the first line of the failure body.
            # Keep that diagnostic as well as the project stack frames; names alone are not
            # enough to debug a failing UI test from the CI annotation.
            detail_lines = (problem.text or "").splitlines()
            for line in detail_lines[:3]:
                if line.strip() and line.strip() != message:
                    print(f"  {line.strip()[:500]}")
            for frame in our_frames(problem.text or ""):
                print(f"  {frame}")
    if found:
        print(f"{found} test(s) failed.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
