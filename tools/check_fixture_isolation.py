#!/usr/bin/env python3
"""The screenshot fixture must not be able to reach a release build.

`screenshots` (Phase A of docs/remaining-work-phases.md) exists so the app can draw its own Home
screen with no account and CI can photograph it. It is a canned gateway in `app/src/debug`, gated on
a Gradle property that defaults to false.

That design has three ways to fail silently, and none of them is a compile error:

1. The fixture moves out of `src/debug` into `src/main`. Then a release APK ships a canned
   catalogue - which is the exact class of bug `tools/check_fake_catalogue.py` exists to prevent,
   one layer lower, and it would be invisible to that check because the strings live in a debug
   source set it does not scan.
2. The flag stops defaulting to false. Every build would then start on fixture data, and the
   first symptom would be a user whose account appears to have somebody else's artists.
3. The release half of the seam acquires a body, so a release APK contains a branch that can bind a
   fake transport.

Exit 0 clean, 1 on any violation.
"""

import os
import re
import sys

# Resolved from THIS FILE's location, not the working directory. The workflow runs every tool from
# the repository root and the emulator steps from android/, so a cwd-relative path is a gate that
# passes in one context and crashes in the other - which is exactly what the first CI run of this
# script did. `--root` exists for the same reason a test has a fixture: so the check can be run
# against a copy.
REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
if "--root" in sys.argv:
    REPO = os.path.abspath(sys.argv[sys.argv.index("--root") + 1])

ROOT = os.path.join(REPO, "android/app/src")
MAIN = os.path.join(ROOT, "main")
DEBUG = os.path.join(ROOT, "debug")
RELEASE = os.path.join(ROOT, "release")

failures = []


def read(path):
    with open(path, encoding="utf-8") as handle:
        return handle.read()


def note(ok, message):
    if not ok:
        failures.append(message)


# ---------------------------------------------------------------- 1. the fixture stays in src/debug

# Every file whose *name* marks it as fixture code must be under src/debug. The list is by
# filename rather than by content so a new fixture file is covered without editing this script.
fixture_names = ("FixtureGateway.kt", "FixtureHttp.kt")
for base, _, files in os.walk(MAIN):
    for name in files:
        if name in fixture_names:
            failures.append(
                f"{os.path.relpath(os.path.join(base, name), REPO)} is in src/main: the fixture "
                "must live in src/debug so no release build can contain it"
            )

for base, _, files in os.walk(RELEASE):
    for name in files:
        if name in fixture_names:
            failures.append(
                f"{os.path.relpath(os.path.join(base, name), REPO)} is in src/release: the release "
                "source set holds only the no-op half of the seam"
            )

for name in fixture_names:
    if not os.path.isfile(os.path.join(DEBUG, "java/app/trosic/debug", name)):
        failures.append(f"src/debug/java/app/trosic/debug/{name} is missing - the smoke job needs it")

# ---------------------------------------------------------------- 2. the seam is no-op in release

seam = os.path.join(RELEASE, "java/app/trosic/debug/installIfRequested.kt")
if not os.path.isfile(seam):
    failures.append("the release half of the fixture seam is missing")
else:
    body = read(seam)
    # Strip comments: the doc comment explains what the function must NOT do, and a scan that
    # counted prose would fail on its own explanation.
    code = "\n".join(
        line for line in body.splitlines()
        if not line.strip().startswith("//") and not line.strip().startswith("*")
        and not line.strip().startswith("/*")
    )
    note(
        "FixtureHttp" not in code and "installTransport" not in code and "api.arl =" not in code,
        "src/release/.../installIfRequested.kt does something: the release build must not be able "
        "to bind the fixture transport at all",
    )

# ---------------------------------------------------------------- 3. the flag defaults to false

gradle = read(os.path.join(REPO, "android/app/build.gradle"))
flag = re.search(
    r'buildConfigField\s+"boolean",\s*"FIXTURE_GATEWAY",\s*\n?\s*"([^"]+)"', gradle
)
if not flag:
    failures.append("app/build.gradle no longer generates FIXTURE_GATEWAY - the gate is gone")
else:
    expression = flag.group(1).strip()

    # The expression may be the property test itself or a name bound to it (a local `def`, so the
    # value cannot depend on which DSL object is the delegate). Follow one level of indirection:
    # a check that reads only the literal string would reject the tidier form, and a check that
    # accepted any name would accept a `def` hardcoded to true.
    #
    # "Driven by an explicit Gradle property" names two spellings of the same test:
    # `project.hasProperty(...)` (the original) and `providers.gradleProperty(...)` — Gradle 9.6
    # deprecates the hasProperty/property lookup (removed in Gradle 10), so the provider call is
    # the form app/build.gradle uses now. Both read only a property the build was handed, which
    # is the property this gate exists to prove; API hygiene is the build-warning gate's job.
    def driven_by_property(expr):
        return "gradleProperty" in expr or "hasProperty" in expr

    if not (driven_by_property(expression) and "'true'" in expression):
        bound = re.fullmatch(r'\$\{?([A-Za-z_][A-Za-z0-9_]*)\}?', expression) or \
            re.fullmatch(r'\$\{?([A-Za-z_][A-Za-z0-9_]*)\}?\.toString\(\)', expression)
        definition = None
        if bound:
            name = re.escape(bound.group(1))
            match = re.search(rf'def\s+{name}\s*=\s*\n?\s*(.+)', gradle)
            if match:
                definition = match.group(1).strip()
        if definition is None:
            failures.append(
                f"FIXTURE_GATEWAY is {expression!r}: it must be an explicit Gradle property "
                "test (providers.gradleProperty(...) or project.hasProperty(...)) == 'true', "
                "so a build that does not ask for the fixture cannot get it"
            )
            expression = None
        else:
            expression = definition

    if expression is not None:
        note(
            driven_by_property(expression),
            f"FIXTURE_GATEWAY resolves to {expression!r}: it must be driven by an explicit Gradle "
            "property, so a build that does not ask for the fixture cannot get it",
        )
        note(
            "'true'" in expression,
            f"FIXTURE_GATEWAY resolves to {expression!r}: without an == 'true' test any value, "
            "including 'false', would enable it",
        )
        note(
            expression != "true",
            "FIXTURE_GATEWAY is hardcoded to true",
        )

# ---------------------------------------------------------------- 4. the fixture is not on a path
# to a shipped release, and the smoke job only ever uses a debug build.

workflow = os.path.join(REPO, ".github/workflows/build.yml")
if os.path.isfile(workflow):
    text = read(workflow)
    if "trosic.fixture" in text:
        note(
            "assembleDebug" in text,
            "the workflow enables the fixture but does not build a debug APK: a fixture release "
            "APK would be a fabricated build",
        )
        # The artefact-level half of the same rule. Without this, the workflow could build a
        # fixture release APK and nothing here would notice, because the check above is about the
        # source tree and this one is about what CI actually assembles.
        note(
            "assembleRelease -Ptrosic.fixture" not in text
            and ":app:assembleRelease --console=plain -Ptrosic.fixture" not in text,
            "the workflow passes -Ptrosic.fixture to a release build: the shipped APK would draw "
            "a canned catalogue",
        )
        note(
            "trosic-fixture-apk" in text,
            "the fixture debug APK is built but not uploaded: the screenshots job has nothing to "
            "install",
        )
        # A screenshots job without the offline probe test is a job whose only assertion runs on an
        # emulator - which is how the probe failed on every capture and the run still went green.
        note(
            "test_device_display.py" in text,
            "the workflow does not run tools/test_device_display.py: the capture script's display "
            "parsing would then only be exercised on an emulator, where it has already failed twice",
        )
        note(
            "test_home_probe.py" in text,
            "the workflow does not run tools/test_home_probe.py: the overflow probe would then have "
            "no test that does not need an emulator",
        )

if failures:
    print("::error title=fixture isolation::" + " | ".join(failures))
    for item in failures:
        print(f"  - {item}", file=sys.stderr)
    sys.exit(1)

print(":notice title=fixture isolation::clean - fixture confined to src/debug, flag off by default")
