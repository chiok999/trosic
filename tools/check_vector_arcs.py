#!/usr/bin/env python3
"""Fail the build if a vector drawable uses arc flags Android's parser cannot read.

Android's PathParser reads path data as a flat stream of numbers and a command takes a fixed
number of them (an arc takes 7). A flag is a single `0` or `1` and, per the SVG grammar, needs no
separator - so `a5.5 5.5 0 00-7.8 0` is legal SVG meaning large-arc 0, sweep 0, x -7.8, y 0.
Android instead reads `00` as ONE number, the arc comes up short, the parser runs into the next
command letter, and every subsequent coordinate is shifted.

The symptom is not an error. It is a wrong shape: the heart drew as a kite or a spade, with
straight lines where the curves should be. That is how this was found - on a phone, in shipped
1.8.1 - and it is invisible in every renderer that follows the SVG spec, including every browser
and every desktop preview. So it cannot be caught by looking at the SVG, and it cannot be caught
by a compiler: the XML is valid and the resource loads fine.

What the check does: tokenise each arc the way Android does, and require that it can take all
seven of its arguments without running into a command letter. Paths that are fine are untouched -
this only complains about the packed form.

The fix for a flagged path is to space the flags: `a5.5 5.5 0 0 0 -7.8 0`. Geometry is identical;
only the tokenisation changes. `res/drawable` was normalised wholesale when this was added, and
`tools/normalize_vector_arcs.py` does the rewrite.

Usage:  python3 tools/check_vector_arcs.py [res-dir ...]
Exit:   0 every arc is parseable by Android, 1 at least one is not.
"""

import re
import sys
from pathlib import Path

# Arguments each command consumes. Only A matters here, but the table makes the intent explicit.
ARITY = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Q": 4, "T": 2, "A": 7, "Z": 0}

NUMBER = re.compile(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")


def android_tokens(path_data):
    """Split path data into command letters and number tokens, the way Android's parser does.

    The separator rules are the point: whitespace, a comma, a leading `-`, or a second `.` ends a
    token. A run of digits like `00` is a single token. That last rule is the bug being guarded.
    """
    tokens = []
    i = 0
    n = len(path_data)
    while i < n:
        ch = path_data[i]
        if ch in " ,\t\n\r":
            i += 1
            continue
        if ch.isalpha():
            tokens.append(ch)
            i += 1
            continue
        start = i
        dots = 0
        while i < n:
            ch = path_data[i]
            if ch in " ,\t\n\r":
                break
            if ch == "-" and i != start:
                break
            if ch.isalpha():
                break
            if ch == ".":
                dots += 1
                if dots > 1:
                    break
            i += 1
        tokens.append(path_data[start:i])
    return tokens


def short_arcs(path_data):
    """Every arc command that cannot draw [ARITY] numbers without hitting a letter."""
    tokens = android_tokens(path_data)
    stream = [("letter", t) if t.isalpha() else ("number", t) for t in tokens]
    shorts = []
    for index, (kind, value) in enumerate(stream):
        if kind != "letter":
            continue
        want = ARITY.get(value.upper(), 0)
        if not want:
            continue
        got = 0
        j = index + 1
        while j < len(stream) and stream[j][0] == "number" and got < want:
            got += 1
            j += 1
        if got < want:
            shorts.append((value, got, want))
    return shorts


def path_data_of(xml):
    return re.findall(r'android:pathData="([^"]*)"', xml)


def main(argv):
    roots = argv[1:] or ["app/src/main/res", "core"]
    checked = 0
    failures = []
    for root in roots:
        base = Path(root)
        if not base.exists():
            continue
        for xml_file in base.rglob("*.xml"):
            if "drawable" not in xml_file.parts and "vector" not in xml_file.read_text(errors="ignore"):
                continue
            try:
                text = xml_file.read_text(errors="ignore")
            except OSError:
                continue
            if "<vector" not in text:
                continue
            for data in path_data_of(text):
                checked += 1
                shorts = short_arcs(data)
                if shorts:
                    failures.append((xml_file, shorts, data))
    if failures:
        print(f"::error title=vector arcs::{len(failures)} path(s) Android cannot parse")
        for xml_file, shorts, data in failures:
            detail = ", ".join(f"'{c}' took {got}/{want}" for c, got, want in shorts)
            print(f"  {xml_file}: {detail}")
            print(f"    {data[:160]}")
        print()
        print("Space the arc flags: 'a5.5 5.5 0 0 0 -7.8 0', not 'a5.5 5.5 0 00-7.8 0'.")
        print("Run: python3 tools/normalize_vector_arcs.py <drawable-dir>")
        return 1
    print(f":notice title=vector arcs::clean - {checked} path(s) parse on Android")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
