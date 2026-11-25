#!/usr/bin/env python3
"""Rewrite vector-drawable path data so Android parses its arcs correctly.

Only arc commands are touched, and only their flags: geometry is preserved exactly. An arc is
`a rx ry rotation large-arc-flag sweep-flag x y`; the two flags are single characters and may
legally be written with no separator, which Android's parser mis-reads (see
`check_vector_arcs.py` for the whole story). This emits them with spaces.

Paths without arcs come back byte-identical, so running it twice changes nothing and running it
over an already-correct file is a no-op.

Usage:  python3 tools/normalize_vector_arcs.py [drawable-dir ...]
"""
import re
import sys
from pathlib import Path

NUMBER = re.compile(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")


def _number(text, i):
    while i < len(text) and text[i] in " ,\n\t\r":
        i += 1
    match = NUMBER.match(text, i)
    if not match:
        return None, i
    return match.group(0), match.end()


def _arc_at(text, i):
    """Parse one arc's arguments from index i, or (None, i) when it is not a valid arc."""
    values = []
    for _ in range(3):  # rx, ry, x-axis-rotation
        value, i = _number(text, i)
        if value is None:
            return None, i
        values.append(value)
    flags = []
    for _ in range(2):  # one character each - this is the whole fix
        while i < len(text) and text[i] in " ,\n\t\r":
            i += 1
        if i >= len(text) or text[i] not in "01":
            return None, i
        flags.append(text[i])
        i += 1
    for _ in range(2):  # x, y
        value, i = _number(text, i)
        if value is None:
            return None, i
        values.append(value)
    return (values[0], values[1], values[2], flags[0], flags[1], values[3], values[4]), i


def normalize(path_data):
    """The same path with every arc's flags separated."""
    out = []
    i = 0
    while i < len(path_data):
        ch = path_data[i]
        if ch in "aA":
            parsed, end = _arc_at(path_data, i + 1)
            if parsed is None:
                out.append(ch)
                i += 1
                continue
            rx, ry, rot, large, sweep, x, y = parsed
            out.append(f"{ch}{rx} {ry} {rot} {large} {sweep} {x} {y}")
            i = end
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def main(argv):
    roots = argv[1:] or ["app/src/main/res/drawable"]
    touched = 0
    for root in roots:
        for xml_file in sorted(Path(root).rglob("*.xml")):
            try:
                text = xml_file.read_text()
            except OSError:
                continue
            new = re.sub(
                r'android:pathData="([^"]*)"',
                lambda m: 'android:pathData="' + normalize(m.group(1)) + '"',
                text,
            )
            if new != text:
                xml_file.write_text(new)
                touched += 1
                print(f"  rewrote {xml_file}")
    print(f"{touched} file(s) rewritten")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
