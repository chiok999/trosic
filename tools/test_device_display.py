#!/usr/bin/env python3
"""Test the display-size parsing in tools/home_screenshots.sh, without a device.

This is the second bug of the same family in that script, and the more expensive one: the first
version read `adb shell wm size` with `sed 's/.*: //'`, which works only while the device has no
override. Once `wm size` has been set it prints two lines -

    Physical size: 1080x2376
    Override size: 1080x1920

- so the result was a two-line string, and the `$(( ... ))` that consumed it aborted the script
with no message and no annotation. Everything before it had passed, so the run looked like a
mysterious exit 1.

The parsers are extracted from the shell script so that what is tested is what ships. Each fixture
below is a shape `adb` really produces.
"""

import os
import re
import subprocess
import sys

REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
SCRIPT = os.path.join(REPO, "tools", "home_screenshots.sh")


def extract(function_name):
    """Pull one shell function body out of the script, by name."""
    with open(SCRIPT, encoding="utf-8") as handle:
        source = handle.read()
    match = re.search(
        rf"^{function_name}\(\) \{{\n(.*?)^\}}", source, re.S | re.M
    )
    if not match:
        raise SystemExit(f"could not find {function_name}() in {SCRIPT}")
    return match.group(1)


def run_parser(function_name, adb_output):
    """Run the parser with `adb shell ...` replaced by a here-string of canned output."""
    body = extract(function_name)
    # The body is `adb shell <what> 2>/dev/null | tr -d '\r' | python3 -c '...'`. Only the python
    # program matters for parsing, so lift it out and feed it the canned text directly: this tests
    # the parsing rule, not the plumbing that fetches it.
    program = re.search(r"python3 -c '(.*?)'\n", body, re.S)
    if not program:
        raise SystemExit(f"{function_name} no longer pipes into a python -c program")
    return subprocess.run(
        [sys.executable, "-c", program.group(1)],
        input=adb_output,
        capture_output=True,
        text=True,
    ).stdout.strip()


CASES = [
    # (name, size output, expected)
    ("override present", "Physical size: 1080x2376\nOverride size: 1080x1920\n", "1080x1920"),
    ("no override", "Physical size: 1080x2376\n", "1080x2376"),
    ("windows line endings", "Physical size: 1080x2376\r\nOverride size: 1080x1920\r\n", "1080x1920"),
    ("reset only", "Physical size: 1080x1920\n", "1080x1920"),
    ("empty", "", ""),
    ("error text", "error: device offline\n", ""),
]

DENSITY_CASES = [
    ("override present", "Physical density: 480\nOverride density: 480\n", "480"),
    ("no override", "Physical density: 420\n", "420"),
    ("windows line endings", "Physical density: 560\r\nOverride density: 432\r\n", "432"),
    ("empty", "", ""),
]


def check(label, function_name, adb_output, expected):
    got = run_parser(function_name, adb_output)
    ok = got == expected
    print(f"{'ok  ' if ok else 'FAIL'} {label:24} -> {got!r} (expected {expected!r})")
    return ok


def main():
    results = [check(name, "device_display", output, want) for name, output, want in CASES]
    results += [check(name, "device_density", output, want) for name, output, want in DENSITY_CASES]

    # The specific regression this file exists for: a two-line answer must never reach arithmetic.
    two_line = run_parser("device_display", "Physical size: 1080x2376\nOverride size: 1080x1920\n")
    ok = "\n" not in two_line and "x" in two_line
    print(f"{'ok  ' if ok else 'FAIL'} never returns a two-line value")
    results.append(ok)

    if all(results):
        print(f"\n{len(results)} display fixtures behaved as expected")
        return 0
    print(f"\n{results.count(False)} of {len(results)} failed", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
