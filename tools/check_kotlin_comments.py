#!/usr/bin/env python3
"""Catches a Kotlin block comment that was terminated early by its own content.

The bug this exists for: a KDoc documenting an HTTP header list that contains a wildcard
media type. That literal contains the two characters that close a block comment, so the
comment ends mid-sentence, every following line parses as a top-level declaration, and the
compiler reports a cascade of "Expecting a top level declaration" syntax errors twenty lines
away from the real cause.

It has now cost this project two CI rounds. It later reported a false positive of the same kind
against a test name containing an apostrophe, because it did not lex backtick identifiers. Brace counting cannot see it - the braces balance
perfectly, because the mis-lexed text is not code being counted. So this walks each file the
way a lexer would, tracking string and comment state.

Usage:  python3 tools/check_kotlin_comments.py $(find android/app/src -name '*.kt')
Exit:   0 clean, 1 something found.
"""

import sys


def scan(path):
    """Returns a list of (line_number, message) for comment problems."""
    src = open(path, encoding="utf-8").read()
    i, n = 0, len(src)
    issues = []
    in_string = False
    in_char = False

    while i < n:
        c = src[i]

        if in_string:
            if c == "\\":
                i += 2
                continue
            if c == '"':
                in_string = False
            i += 1
            continue

        if in_char:
            if c == "\\":
                i += 2
                continue
            if c == "'":
                in_char = False
            i += 1
            continue

        # A backtick-quoted identifier - which in practice means a test name, since that is
        # where Kotlin allows them - can contain spaces, apostrophes and comment markers.
        # Without this, a name like `client's fault` opens a phantom char literal and every
        # quote after it desynchronises the scan. That produced a false "unterminated block
        # comment" on a file with no comments problem at all.
        if c == "`":
            end = src.find("`", i + 1)
            if end < 0:
                issues.append((src[:i].count("\n") + 1, "unterminated backtick identifier"))
                break
            i = end + 1
            continue

        # A triple-quoted string can contain anything, including comment markers.
        if src.startswith('"""', i):
            end = src.find('"""', i + 3)
            if end < 0:
                issues.append((src[:i].count("\n") + 1, "unterminated raw string"))
                break
            i = end + 3
            continue

        if c == '"':
            in_string = True
            i += 1
            continue

        if c == "'":
            in_char = True
            i += 1
            continue

        if src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j < 0 else j + 1
            continue

        if src.startswith("/*", i):
            line_no = src[:i].count("\n") + 1
            end = src.find("*/", i + 2)
            if end < 0:
                issues.append((line_no, "unterminated block comment"))
                break
            body = src[i + 2 : end]
            # The signature of the bug: the block ends on a line that also holds content
            # after the terminator, and the body's last line looks like a continuation of a
            # sentence or a code line rather than a comment terminator. A legitimate
            # trailing block comment (`/* ... */ foo()`) is rare and almost always single
            # line, so a multi-line block followed by code on the same line is the warning.
            after = src[end + 2 : end + 60]
            same_line_after = after.split("\n")[0]
            if body.count("\n") > 0 and same_line_after.strip() and not same_line_after.strip().startswith("}"):
                issues.append(
                    (
                        line_no,
                        f"block comment at this line ends early, with code after it: "
                        f"{same_line_after.strip()[:40]!r}",
                    )
                )
            i = end + 2
            continue

        i += 1

    return issues


def main(argv):
    bad = False
    # Only Kotlin. The tool is named for it, and feeding it anything else produces false
    # positives: a Markdown file's inline code fences look exactly like backtick identifiers,
    # and this scanner has already cried wolf once on a mechanism it did not understand.
    paths = [p for p in argv[1:] if p.endswith(".kt")]
    for path in paths:
        for line, msg in scan(path):
            print(f"{path}:{line}: {msg}")
            bad = True
    if not bad:
        print(f"all {len(paths)} Kotlin files lexically clean")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
