#!/usr/bin/env python3
"""Test the §22 overflow probe without an emulator.

The probe is a Python heredoc inside `tools/home_screenshots.sh`, which means it cannot be imported
and has nowhere to live if it is not also shipped. This extracts it from the script - so the thing
tested is exactly the thing that runs, not a copy that can drift - and feeds it synthetic UI trees.

Why this file exists at all: the probe's first real device run failed on every capture with "the
dump has no window width", and the job around it still reported success. The offline test that
preceded it had passed, because its fixture put `bounds` on `<hierarchy>` - which uiautomator does
not do. The test had encoded the same wrong assumption as the code and so confirmed it. Every
fixture below is therefore shaped like real output: `<hierarchy rotation="0">` with bounds only on
the root `<node>`.

Real output is one line, quoted with single quotes, ending in a self-closing tag. That shape broke
two of the shell script's parsers on the first device run, so it is what these fixtures use.
"""

import os
import re
import subprocess
import sys
import textwrap

REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
SCRIPT = os.path.join(REPO, "tools/home_screenshots.sh")


def extract_probe():
    with open(SCRIPT, encoding="utf-8") as handle:
        source = handle.read()
    match = re.search(r"<<'PY_PROBE'\n(.*?)\nPY_PROBE", source, re.S)
    if not match:
        raise SystemExit("could not find the PY_PROBE heredoc in tools/home_screenshots.sh")
    return textwrap.dedent(match.group(1))


def node(bounds, text="", desc="", scrollable=False, children=""):
    """One `<node>` in the shape uiautomator writes it."""
    return (
        f'<node index="0" text="{text}" resource-id="" class="android.widget.TextView" '
        f'package="app.trosic.debug" content-desc="{desc}" checkable="false" checked="false" '
        f'clickable="false" enabled="true" focusable="false" focused="false" '
        f'scrollable="{"true" if scrollable else "false"}" long-clickable="false" password="false" '
        f'selected="false" bounds="{bounds}">{children}</node>'
    )


def tree(children, width=1080, height=1920):
    """A complete document: declaration, `<hierarchy rotation="0">` (no bounds), root node."""
    return (
        "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n"
        f'<hierarchy rotation="0">{node(f"[0,0][{width},{height}]", children=children)}</hierarchy>'
    )


def run(name, document, expect_pass, must_mention=None):
    path = f"/tmp/probe-fixture-{name}.xml"
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(document)
    result = subprocess.run(
        [sys.executable, PROBE, name, path], capture_output=True, text=True
    )
    passed = result.returncode == 0
    out = (result.stdout + result.stderr).strip()
    problems = []
    if passed != expect_pass:
        problems.append(f"expected {'pass' if expect_pass else 'failure'}, got {'pass' if passed else 'failure'}")
    if must_mention and must_mention not in out:
        problems.append(f"output should mention {must_mention!r}")
    status = "ok  " if not problems else "FAIL"
    print(f"{status} {name}")
    if problems or os.environ.get("VERBOSE"):
        for problem in problems:
            print(f"       {problem}")
        for line in out.splitlines()[:6]:
            print(f"       | {line}")
    return not problems


def main():
    global PROBE
    PROBE = "/tmp/home-probe-under-test.py"
    with open(PROBE, "w", encoding="utf-8") as handle:
        handle.write(extract_probe())

    nav = "".join(
        node(f"[{i * 270},1800][{(i + 1) * 270},1920]", desc=label)
        for i, label in enumerate(("Home", "Explore", "Library", "Favourites"))
    )
    header = (
        node("[100,30][300,90]", text="trosic")
        + node("[700,20][820,140]", desc="Search")
        + node("[820,20][940,140]", desc="Switch to dark theme")
        + node("[940,20][1060,140]", desc="Open profile")
    )

    cases = [
        # The baseline: a clean screen in real output shape. If the bounds are ever read from the
        # wrong element again, this is the fixture that catches it.
        ("clean", tree(header + node("[40,900][700,980]", text="Artists you play") + nav), True, None),

        # A node crossing the right edge outside any scroller is document-level overflow: §22 says
        # no horizontal document scroll, so this must fail and say which node it was.
        (
            "document-overflow",
            tree(header + node("[40,900][1180,980]", text="Artists you play") + nav),
            False,
            "outside the viewport",
        ),

        # The same overflow inside a horizontally scrollable ancestor is legitimate (§22 says so
        # explicitly), so it is reported and passes.
        (
            "clipped-in-scroller",
            tree(header + node("[0,700][1080,1100]", scrollable=True,
                               children=node("[1000,720][1300,1080]", text="Far right chip")) + nav),
            True,
            "clipped inside a scrollable ancestor",
        ),

        # §8/§23: at a large font scale the wordmark is what pushes into the tools.
        (
            "header-overlap",
            tree(node("[100,30][760,90]", text="trosic") + node("[700,20][820,140]", desc="Search") + nav),
            False,
            "overlaps",
        ),

        # §22 names this: a navigation destination outside the viewport is unreachable, which is
        # the one thing a navigation bar cannot be.
        (
            "nav-outside",
            tree(header + node("[0,0][1080,1800]", children=nav.replace("[1080,1920]", "[1300,1920]"))),
            False,
            "is outside",
        ),

        # A truncated dump is not a clean screen. Failing loudly beats passing on no evidence.
        ("truncated", '<hierarchy rotation="0"><node bounds="[0,0]', False, "could not parse"),

        # A dump with no bounds anywhere cannot be probed at all. This is the case that produced a
        # false pass on the device: the probe could not find a width and the caller ignored it.
        ("no-bounds", '<?xml version="1.0" encoding="UTF-8" standalone="yes" ?><hierarchy rotation="0"><node text="trosic" bounds="" /></hierarchy>', False, "no window bounds"),

        # A tall phone where the player is below the fold: nothing is out of bounds, so this passes.
        ("landscape-wide", tree(header + node("[40,300][1040,700]", text="Made for you"), width=1920, height=1080), True, None),
    ]

    results = [run(*case) for case in cases]
    if all(results):
        print(f"\n{len(results)} probe fixtures behaved as expected")
        return 0
    print(f"\n{results.count(False)} of {len(results)} probe fixtures failed", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
