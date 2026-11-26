#!/usr/bin/env python3
"""Prove the PO token bridge survives R8, in the APK that would ship.

`po_token.html` calls seven methods on `PoTokenBridge` by name, as string literals. R8 cannot see
through a string, so a rename or a strip removes the bridge and nothing in the build reports it.
The symptom is a WebView that loads, calls into nothing, and times out - which on a phone reads as
"YouTube does not work here" rather than "our bridge was shrunk away".

AGP's default rules do keep `@JavascriptInterface` members today. This check exists because
"today" is not a guarantee: proguard-rules.pro keeps the class explicitly, and this verifies the
kept names are present in the **shrunk release artifact** rather than in the source that produced
it. Reading the source would make the check vacuous, since the source obviously has them.

What it reads: the DEX string pool of the release APK. If the names survive, they are in there as
strings regardless of which DEX file the class landed in.

Usage:  python3 tools/check_r8_bridge.py [path/to/app-release.apk]
Exit:   0 all names present, 1 one is missing, 2 the APK could not be read.
"""
from __future__ import annotations

import sys
import zipfile
from pathlib import Path

# The methods po_token.html invokes on the injected object. A literal list rather than something
# scraped from the Kotlin source: scraping would pass automatically whenever the source and the APK
# lost the same method, which is the exact failure this exists to catch. When a method is added it
# is added here deliberately, and the diff says so.
BRIDGE_METHODS = (
    "downloadAndRunBotguard",
    "onJsInitializationError",
    "onJsInitializationProgress",
    "onMinterCreated",
    "onRunBotguardResult",
    "onTokenError",
    "onTokenResult",
)

# As injected: webView.addJavascriptInterface(this, "PoTokenBridge").
BRIDGE_NAME = "PoTokenBridge"

DEFAULT_APK = "android/app/build/outputs/apk/release/app-release.apk"


def names_present(apk: Path) -> set[str]:
    """Which of the expected names appear in the APK's DEX data.

    DEX stores strings as length-prefixed MUTF-8 and a full parser buys nothing here: the question
    is only whether each name is present at all, so a byte search across the joined DEX payload is
    both simpler and stricter than a decode that might normalise something away.
    """
    blobs: list[bytes] = []
    with zipfile.ZipFile(apk) as zf:
        for name in zf.namelist():
            if name.startswith("classes") and name.endswith(".dex"):
                blobs.append(zf.read(name))
    if not blobs:
        raise ValueError("no classes*.dex inside the APK")
    combined = b"\x00".join(blobs)
    wanted = (BRIDGE_NAME, *BRIDGE_METHODS)
    return {name for name in wanted if name.encode("utf-8") in combined}


def main(argv: list[str]) -> int:
    apk = Path(argv[1]) if len(argv) > 1 else Path(DEFAULT_APK)
    if not apk.is_file():
        print(f"error: no APK at {apk}", file=sys.stderr)
        return 2
    try:
        present = names_present(apk)
    except (OSError, zipfile.BadZipFile, ValueError) as exc:
        print(f"error: cannot read {apk}: {exc}", file=sys.stderr)
        return 2

    missing = [n for n in (BRIDGE_NAME, *BRIDGE_METHODS) if n not in present]
    if missing:
        print(
            "error: the PO token JavaScript bridge did not survive R8 in the release APK.\n"
            f"  missing from {apk.name}: {', '.join(missing)}\n"
            "  po_token.html calls these by name; a rename or a strip breaks the minter silently.\n"
            "  Check the -keep rule for app.trosic.youtube.potoken.BotGuardPoTokenMinter in\n"
            "  android/app/proguard-rules.pro.",
            file=sys.stderr,
        )
        return 1

    print(
        f"all {len(BRIDGE_METHODS)} bridge methods and the '{BRIDGE_NAME}' interface name are "
        f"present in {apk.name}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
