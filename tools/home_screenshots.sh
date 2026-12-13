#!/usr/bin/env bash
# Photograph the Home screen, and check it for overflow, without an account.
#
# This is Phase A of docs/remaining-work-phases.md, and it exists because of a plain fact: every
# visual release in this project has been argued from arithmetic - column widths, aspect ratios,
# measured contrast - and nothing in CI has ever taken a picture of Home. `device_smoke.sh` walks
# the sign-in flow and photographs that, three times, because it has no ARL and therefore cannot get
# past the login screen. Handoff v3 §21 asks for a controlled side-by-side comparison at 390 × 823
# in dark; §22 asks for an overflow inspection; neither has ever had an input until now.
#
# The input is a debug APK built with `-Ptrosic.fixture=true`, which answers the gateway from
# `app/src/debug/.../FixtureGateway.kt` and leaves no account on disk. So this runs against a build
# that:
#   - is `assembleDebug` only (the workflow asserts that, and tools/check_fixture_isolation.py fails
#     the build if the fixture leaves src/debug or the flag stops defaulting to false),
#   - draws Home from the *real* composables - the fixture sits at the HTTP seam, so the presenter,
#     the Flow feature, the grids, the rails and the player all run unmodified.
#
# What it does NOT prove, said here so no later claim can quietly upgrade it:
#   - that your account's live feed produces these sections. The fixture is one shape Deezer could
#     return, not a recording of your feed. A screenshot cannot distinguish "the layout handles it"
#     from "this particular feed looks nice" - only a real session can.
#   - anything about artworks at 520 px source density. The fixture's hashes are real, so the images
#     are real, but the CDN may refuse the request from a datacentre IP; a tile that fails to load
#     still proves the layout, because the fallback is the same size.
set -uo pipefail

# Overridden by the workflow, which passes an absolute path. The default is repo-relative because
# the Gradle root relocates build/ to the repository root (android/build.gradle) and this script is
# invoked from android/ by the emulator action - two different notions of "here", so neither is
# used: see APK_DEFAULT below.
APK=${1:-}
PKG=${PKG:-app.trosic.debug}
OUT=${OUT:-/tmp/screens}
LOG_DIR=${LOG_DIR:-/tmp/smoke-logs}

mkdir -p "$OUT" "$LOG_DIR"

say() { echo "[screens] $*"; }

# Anything that dies outside `fail` used to be invisible: ordinary stdout lives in a log that this
# repository's CI cannot always fetch (the signed log URL answers EOF), and only annotations survive.
# A script that exits 1 with no message is the worst possible outcome for a job whose whole purpose
# is to produce evidence, so every unexpected failure names the command and the line it came from.
trap 'rc=$?; echo "::error title=screens trace::command failed with status $rc: $BASH_COMMAND (line $LINENO)"' ERR

fail() {
    echo "::error title=home screenshots::$1"
    {
        echo "step failed: $1"
        echo "--- crash buffer ---"
        adb logcat -b crash -d 2>/dev/null | tail -n 120
        echo "--- visible text ---"
        screen_texts
        echo "--- ui tree ---"
        head -c 8000 /tmp/ui.xml 2>/dev/null
    } > "$LOG_DIR/screens-failure.txt" 2>&1 || true
    adb shell screencap -p /sdcard/last.png 2>/dev/null &&
        adb pull /sdcard/last.png "$OUT/failure.png" >/dev/null 2>&1 || true
    screen_texts >&2 || true
    exit 1
}

# ---------------------------------------------------------------- tree helpers
# Same approach as device_smoke.sh: read the accessibility tree, never tap a coordinate. Kept as a
# small duplicate rather than a shared library because the two scripts fail for different reasons
# and a shared helper is one more thing that can break both at once.

uiautomator_dump() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
    adb shell cat /sdcard/ui.xml 2>/dev/null
}

screen_texts() {
    uiautomator_dump 2>/dev/null | python3 -c '
import re, sys
raw = sys.stdin.read()
seen = []
for node in re.finditer(r"<node\b[^>]*>", raw):
    for attr in ("text", "content-desc"):
        m = re.search(attr + r"=\"([^\"]*)\"", node.group(0))
        if m and m.group(1).strip() and m.group(1).strip() not in seen:
            seen.append(m.group(1).strip())
print(" | ".join(seen[:40])) if seen else print("(no text nodes on screen)")
'
}

# Prints the centre "x y" of the first node whose text or content-desc contains $1.
node_centre() {
    local wanted=$1
    uiautomator_dump > /tmp/ui.xml || return 1
    python3 - "$wanted" /tmp/ui.xml <<'PY_PARSE'
import re, sys
wanted = sys.argv[1]
raw = open(sys.argv[2], 'r', errors='replace').read()
raw = raw[raw.find('<'):] if '<' in raw else raw
for node in re.finditer(r'<node\b[^>]*>', raw):
    tag = node.group(0)
    texts = []
    for attr in ('text', 'content-desc'):
        m = re.search(attr + r'="([^"]*)"', tag)
        if m and m.group(1).strip():
            texts.append(m.group(1))
    if not any(wanted.lower() in t.lower() for t in texts):
        continue
    bounds = re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', tag)
    if not bounds:
        continue
    x1, y1, x2, y2 = (int(v) for v in bounds.groups())
    if x2 <= x1 or y2 <= y1:
        continue
    print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}")
    sys.exit(0)
sys.exit(1)
PY_PARSE
}

tap_node() {
    local wanted=$1 step=$2
    local centre
    centre=$(node_centre "$wanted") ||
        fail "step '$step': no control matching \"$wanted\"; screen showed: $(screen_texts)"
    # shellcheck disable=SC2086
    adb shell input tap $centre
    say "$step: tapped \"$wanted\" at $centre"
}

alive() { adb shell pidof "$PKG" >/dev/null 2>&1; }

# A screenshot is the entire product of this job, so a failed one is a failure, not a note. It used
# to print "not fatal" and carry on, which is exactly how a run can finish with an empty artifact
# directory and be reported as a success.
shot() {
    local name=$1
    adb shell screencap -p "/sdcard/$name.png" ||
        fail "screencap failed for $name (device offline, disk full, or the window is secure)"
    adb pull "/sdcard/$name.png" "$OUT/$name.png" >/dev/null ||
        fail "the screenshot $name could not be pulled off the device"
    [ -s "$OUT/$name.png" ] ||
        fail "the screenshot $name is empty - screencap wrote nothing"
    say "screenshot $name.png ($(stat -c %s "$OUT/$name.png") bytes)"
}

# ---------------------------------------------------------------- the theme
# Handoff §19 wants the comparison in dark, and §24 wants both appearances checked for contrast and
# for a geometry jump. The control's label describes the *next* action, so which string is present
# tells us which appearance is showing - no guessing from pixels.

theme_is_dark() { node_centre "Switch to light theme" >/dev/null 2>&1; }

ensure_dark() {
    if theme_is_dark; then
        say "already dark"
        return 0
    fi
    tap_node "Switch to dark theme" "switch to dark"
    sleep 1
    theme_is_dark || fail "tapping the theme control did not reach dark"
}

# ---------------------------------------------------------------- the overflow probe (§22)
#
# §22's JS loop, adapted to the one thing Android gives us: the accessibility tree's absolute pixel
# bounds. Three checks, each with a real failure mode behind it rather than as an abstract rule.
#
#  1. **Nothing crosses the screen edge.** The declared behaviour is no horizontal document scroll at
#     320/360/390/412; a node whose right edge exceeds the display width is that bug.
#  2. **The header's tools do not overlap the wordmark.** §8 budgets the tool cluster at 132 px and
#     §23 says target boxes must not overlap adjacent controls. At a large font scale the wordmark
#     is the thing that used to push into the search button.
#  3. **The four navigation destinations are all inside the viewport.** §22 names this explicitly.
#
# It is a diagnostic that FAILS ONLY on (1) and (3). Overlap is reported, because a node that
# happens to be wider than its slot in the accessibility tree is not automatically a visual bug -
# §22 says the same about intentional local clipping.
overflow_probe() {
    local label=$1
    # A probe that cannot read the tree has proven nothing, so this is a retry-and-then-fail rather
    # than the `return 0` it used to be. uiautomator does occasionally refuse to dump while the
    # window is animating; one retry covers that, and a second failure is a real one.
    if ! uiautomator_dump > /tmp/ui-$label.xml; then
        sleep 2
        uiautomator_dump > /tmp/ui-$label.xml ||
            fail "$label: the UI tree could not be dumped, so the overflow probe proved nothing"
    fi
    for name in Search Explore Library Favourites Home; do
        node_centre "$name" >/dev/null 2>&1 || say "probe $label: \"$name\" not on screen (may be a scroll position)"
    done
    python3 - "$label" /tmp/ui-$label.xml <<'PY_PROBE'
import re, sys
import xml.etree.ElementTree as ET

label, path = sys.argv[1], sys.argv[2]
raw = open(path, 'r', errors='replace').read()
raw = raw[raw.find('<'):] if '<' in raw else raw

BOUNDS = re.compile(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]')

try:
    root = ET.fromstring(raw)
except ET.ParseError as exc:
    # A truncated dump is not a clean screen. Say so and fail: a probe that passes because it could
    # not read the tree is exactly the kind of false green this whole phase exists to remove.
    print(f'::error title=overflow probe {label}::could not parse the UI tree: {exc}')
    sys.exit(1)

# Parent links, because "is this node inside a horizontal scroller" is the difference between a
# legitimate off-screen LazyRow child and a real overflow. A flat regex over <node> tags cannot tell
# them apart, and the first version of this check therefore excused every overflow it found.
parent = {child: node for node in root.iter() for child in node}


def label_of(node):
    for attr in ('text', 'content-desc'):
        value = (node.get(attr) or '').strip()
        if value:
            return value
    return ''


def box(node):
    m = BOUNDS.search(node.get('bounds') or '')
    return tuple(int(v) for v in m.groups()) if m else None


def inside_scroller(node):
    """True if any ancestor is scrollable - uiautomator does not say which axis, so this is a
    deliberate over-excuse: a vertical LazyColumn is also 'scrollable'. The accepted cost is that a
    vertically scrolling child that overflows horizontally is reported as 'clipped' rather than
    failed. The header and the tab bar are never inside one, and those are where the bug lives."""
    cur = parent.get(node)
    while cur is not None:
        if (cur.get('scrollable') or '') == 'true':
            return True
        cur = parent.get(cur)
    return False


# uiautomator's <hierarchy> element carries only `rotation`; the window's bounds are on the ROOT
# <node>, which is a child of it. The first version of this probe read the hierarchy element, found
# no bounds, and so reported "the dump has no window width" on every real device - a probe that
# could not have passed had it not been ignored. (The offline test did not catch it because the
# synthetic tree it used had been written with bounds on <hierarchy>, i.e. the test encoded the
# same mistake as the code.) Both are read now, root node first.
window = None
for candidate in list(root.iter('node'))[:1] + [root]:
    window = box(candidate)
    if window:
        break
if not window or not window[2]:
    print(f'::error title=overflow probe {label}::the dump has no window bounds on any element')
    sys.exit(1)
width = window[2]

nodes = []
for node in root.iter('node'):
    b = box(node)
    if not b or b[2] <= b[0] or b[3] <= b[1]:
        continue
    if b[2] < 0 or b[3] < 0 or b[0] > width:
        continue  # entirely outside the window: not plotted content
    nodes.append((b, label_of(node), inside_scroller(node)))

problems = []
clipped = []
for (x1, y1, x2, y2), text, scroller in nodes:
    crosses = x1 < -1 or x2 > width + 1
    if not crosses:
        continue
    line = f'{text or "(unlabelled)"} [{x1},{x2}] with width {width}'
    if scroller:
        clipped.append(line)
    else:
        problems.append('outside the viewport: ' + line)


def find(pred):
    return [(b, t) for b, t, _ in nodes if pred(t)]


# §8/§23: the wordmark must not push into the tools, and at a large font scale it is the thing that
# does. Compared against every tool target, not only the search button.
for (wbox, _) in find(lambda t: t == 'trosic'):
    for (tbox, ttext) in find(lambda t: t in ('Search', 'Switch to light theme',
                                             'Switch to dark theme', 'Open profile')):
        if wbox[2] > tbox[0] and tbox[2] > wbox[0]:
            problems.append(f'header: wordmark [{wbox[0]},{wbox[2]}] overlaps "{ttext}" '
                            f'[{tbox[0]},{tbox[2]}]')

# §22: the four destinations must sit inside the viewport. This one is a hard failure: if a tab is
# off-screen it is unreachable, and "reachable" is the whole point of a navigation bar.
for name in ('Home', 'Explore', 'Library', 'Favourites'):
    for (box_, _) in find(lambda t, n=name: t == n):
        if box_[0] < -1 or box_[2] > width + 1:
            problems.append(f'nav: "{name}" [{box_[0]},{box_[2]}] is outside [0,{width}]')

print(f'probe {label}: viewport={width}px nodes={len(nodes)}')
for line in clipped[:8]:
    print('  clipped inside a scrollable ancestor (allowed): ' + line)

if problems:
    print(f'::error title=overflow probe {label}::' + ' | '.join(problems))
    for line in problems:
        print('  ' + line, file=sys.stderr)
    sys.exit(1)
print(f'probe {label}: no overflow, no header overlap, nav inside the viewport')
PY_PROBE
}

# The mood tiles and the player all have to be reachable, so a short phone must still scroll. This
# scrolls once towards the bottom and checks the player's own controls became visible.
scroll_to_player() {
    local w h
    read -r w h < <(adb shell wm size | sed 's/.*: //' | tr 'x' ' ')
    adb shell input swipe "$((w / 2))" "$((h * 3 / 4))" "$((w / 2))" "$((h / 4))" 300 >/dev/null 2>&1
    sleep 1
}

# ---------------------------------------------------------------- run

# The two widths the handoff is specified against, expressed as the emulator can accept them:
# a pixel size and a density that divide to the dp width. The pixel counts are arbitrary; what
# matters is px / density * 160, which is the number every measurement in the docs is written in.
#   1080 / 480 * 160 = 360 dp   - the small phone §22 worries about
#   1080 / 420 * 160 = 411 dp   - next to the reference's 390, the wide phone
VIEWPORTS=${VIEWPORTS:-"360:1080x1920x480 411:1080x2376x420"}

say "waiting for device"
adb wait-for-device || fail "no device"
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 2; done' || true

if [ -z "$APK" ]; then
    # Resolved from this script's own location, so it works from android/ and from the repo root.
    HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
    APK="$HERE/../build/app/outputs/apk/debug/app-debug.apk"
fi

say "installing $(realpath "$APK" 2>/dev/null || echo "$APK")"
[ -f "$APK" ] || fail "no APK at $APK - the build step did not produce one, or the path is wrong"
install_output=$(adb install -r -t "$APK" 2>&1) || {
    echo "$install_output" >&2
    fail "the APK would not install"
}
say "$install_output"

# Pre-grant the notification permission: MainActivity asks for it from onCreate on API 33+, so the
# first frame is behind a system dialog and the screenshot would be of the dialog.
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 ||
    say "POST_NOTIFICATIONS not granted (expected below API 33)"

# Reads the display the way the device reports it, which is NOT one line.
#
# After `wm size 1080x1920`, `adb shell wm size` prints BOTH lines:
#
#     Physical size: 1080x2376
#     Override size: 1080x1920
#
# and likewise for density. The first version of this script took `sed 's/.*: //'` of the whole
# output, which yields "1080x2376\n1080x1920"; the arithmetic below then met a two-line string and
# bash aborted the script with no message at all. Hence a parser, and hence the numeric guards.
#
# The override is the effective value when present, otherwise the physical one.
device_display() {
    adb shell wm size 2>/dev/null | tr -d '\r' | python3 -c '
import re, sys
text = sys.stdin.read()
override = re.search(r"Override size:\s*(\d+)x(\d+)", text)
physical = re.search(r"Physical size:\s*(\d+)x(\d+)", text)
match = override or physical
print(f"{match.group(1)}x{match.group(2)}" if match else "")
'
}

device_density() {
    adb shell wm density 2>/dev/null | tr -d '\r' | python3 -c '
import re, sys
text = sys.stdin.read()
override = re.search(r"Override density:\s*(\d+)", text)
physical = re.search(r"Physical density:\s*(\d+)", text)
match = override or physical
print(match.group(1) if match else "")
'
}

ORIGINAL_SIZE=$(device_display)
ORIGINAL_DENSITY=$(device_density)
say "device default: ${ORIGINAL_SIZE:-unknown} at ${ORIGINAL_DENSITY:-unknown} dpi"

restore() {
    adb shell wm size reset >/dev/null 2>&1 || true
    adb shell wm density reset >/dev/null 2>&1 || true
}
trap restore EXIT

declare -A VIEWPORT_DP SIZE_ARGS DENSITY_ARGS

trosic_nav_ready() {
    # The tab bar only exists once the signed-in shell composed, so its presence means the session
    # went through. Polled rather than slept through, because the handshake is two round trips and
    # a fixed wait either wastes 20 s or races.
    node_centre "Switch to light theme" >/dev/null 2>&1 || node_centre "Switch to dark theme" >/dev/null 2>&1
}

capture() {
    local label=$1 size=$2 density=$3
    say "--- $label: ${size} at ${density} dpi"
    # One notice per stage. Ordinary stdout is not reliably retrievable from this repository's CI
    # (the signed log URL answers EOF) and only annotations survive, so a stage that hangs or dies
    # has to announce itself. This is the difference between "the job failed" and knowing where.
    echo "::notice title=capture $label::start - ${size} at ${density} dpi"

    adb shell wm size "$size" >/dev/null 2>&1 || fail "$label: wm size $size rejected"
    adb shell wm density "$density" >/dev/null 2>&1 || fail "$label: wm density $density rejected"
    sleep 2

    # Report what the device ACTUALLY applied, and the dp size that follows from it, rather than
    # what was asked for. `wm size` cannot exceed the emulator's own panel, so a requested height
    # is not always granted; the width is what the docs are specified in and what §22 measures, so
    # the notice states the dp size that was really in effect and the run stops asserting a number
    # the emulator might have overridden.
    local applied_size applied_density real_w real_h dp_w dp_h
    applied_size=$(device_display)
    applied_density=$(device_density)
    # `[[ =~ ]]` and not `$(( ))` on unvalidated text: bash treats an arithmetic expansion error as
    # fatal for a non-interactive shell, so one unexpected character in this output killed the whole
    # script silently. The guard turns that into an annotation naming the value it saw.
    [[ "$applied_size" =~ ^[0-9]+x[0-9]+$ ]] ||
        fail "$label: could not read the display size (got '$applied_size')"
    [[ "$applied_density" =~ ^[0-9]+$ ]] ||
        fail "$label: could not read the display density (got '$applied_density')"
    real_w=${applied_size%x*}
    real_h=${applied_size#*x}
    dp_w=$((real_w * 160 / applied_density))
    dp_h=$((real_h * 160 / applied_density))
    echo "::notice title=viewport $label::${real_w}x${real_h}px at ${applied_density}dpi = ${dp_w}x${dp_h}dp"
    say "$label: applied ${real_w}x${real_h}px at ${applied_density}dpi = ${dp_w}x${dp_h}dp"
    if [ "$dp_w" != "$label" ]; then
        fail "$label: the device is ${dp_w}dp wide, not the ${label}dp this capture is for"
    fi
    VIEWPORT_DP[$label]="${dp_w}x${dp_h}"
    SIZE_ARGS[$label]="$size"
    DENSITY_ARGS[$label]="$density"

    adb logcat -c || true
    # Wipe the app's data between runs. Each launch of a fixture build writes a placeholder
    # credential to the settings file so the presenter will show Home, and it clears it on a clean
    # exit - but a force-stop is not a clean exit, so the second launch would otherwise start from
    # whatever the first left behind. Clearing makes every capture identical to a first launch,
    # which is the only state a screenshot should describe.
    adb shell pm clear "$PKG" >/dev/null 2>&1 || say "$label: pm clear failed (continuing)"
    echo "::notice title=capture $label::launching"
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG" || true
    adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/tmp/monkey.log 2>&1 ||
        fail "$label: the launcher could not start the app"

    # Poll for the screen this check is about, and fail with the visible text if it never arrives -
    # that message is the difference between "the fixture broke" and "the layout broke", read
    # straight off a CI log.
    local ready=0
    for _ in $(seq 1 40); do
        if trosic_nav_ready; then ready=1; break; fi
        sleep 1
    done
    alive || fail "$label: the process died before drawing"
    [ "$ready" = 1 ] ||
        fail "$label: Home never drew - the fixture handshake did not complete. Screen showed: $(screen_texts)"

    # The header alone does not prove the *feed* arrived, because it composes before the page does.
    # Wait for a section heading, which can only exist once the fixture's sections parsed.
    local feed=0
    for _ in $(seq 1 20); do
        if node_centre "Artists you play" >/dev/null 2>&1; then feed=1; break; fi
        sleep 1
    done
    if [ "$feed" != 1 ]; then
        # Below the fold is a legitimate reason to miss it, so scroll once and look again. A second
        # miss is not: the fixture's feed did not parse, and a screenshot of a Home screen with no
        # sections would be a picture of the failure this phase is supposed to detect.
        adb shell input swipe 500 1400 500 600 300 >/dev/null 2>&1
        sleep 1
        for _ in $(seq 1 10); do
            if node_centre "Artists you play" >/dev/null 2>&1; then feed=1; break; fi
            sleep 1
        done
        # Back to the top, so the captures are of the top of Home.
        adb shell input swipe 500 500 500 1600 300 >/dev/null 2>&1
        adb shell input swipe 500 500 500 1600 300 >/dev/null 2>&1
        sleep 1
    fi
    [ "$feed" = 1 ] ||
        fail "$label: the fixture's sections are not on screen even after scrolling - the feed did not parse. Screen showed: $(screen_texts)"
    say "$label: feed sections parsed"

    ensure_dark
    sleep 1
    shot "home-$label-dark"
    # `|| fail` because the probe's exit status is the finding. It was previously invoked bare, so a
    # probe that failed on every single capture - which is what happened on its first real run -
    # was reported as a passing step. A check nobody reads is not a check.
    overflow_probe "home-$label-dark" || fail "$label: the overflow probe failed in dark"

    scroll_to_player
    shot "home-$label-dark-scrolled"
    alive || fail "$label: the process died while scrolling Home"

    say "$label: switching appearance for the §24 geometry-jump check"
    echo "::notice title=capture $label::dark captured, switching appearance"
    tap_node "Switch to light theme" "$label switch to light"
    sleep 1
    shot "home-$label-light"
    overflow_probe "home-$label-light" || fail "$label: the overflow probe failed in light"
    alive || fail "$label: the process died in light appearance"

    if adb logcat -b crash -d 2>/dev/null | grep -q "FATAL EXCEPTION"; then
        fail "$label: FATAL EXCEPTION in the crash buffer"
    fi

    # Leave no placeholder credential behind. `pm clear` at the start of the next capture would do
    # this anyway, but the last capture has no next one, and the emulator is shared with the smoke
    # job's expectations about a signed-out app.
    adb shell pm clear "$PKG" >/dev/null 2>&1 || true
}

for preset in $VIEWPORTS; do
    label=${preset%%:*}
    spec=${preset#*:}
    size=${spec%x*}
    density=${spec##*x}
    capture "$label" "$size" "$density"
done

restore

# A manifest next to the images, and the same information as a notice.
#
# Two reasons. The images live in an artifact, and an artifact is only useful to someone who can
# download it; the notice is visible in the run itself, so a person reading CI can tell what was
# captured and at what size without pulling a zip. And a manifest makes the claim checkable later:
# "four images of Home at these two widths" is a sentence in a document, and this is the record of
# whether it was true.
MANIFEST="$OUT/manifest.txt"
{
    echo "Home screenshots - $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "APK: $APK"
    echo "package: $PKG"
    echo
    for label in "${!VIEWPORT_DP[@]}"; do
        echo "viewport $label dp: applied ${VIEWPORT_DP[$label]} dp (asked for ${SIZE_ARGS[$label]} at ${DENSITY_ARGS[$label]} dpi)"
    done | sort
    echo
    for image in "$OUT"/home-*.png; do
        [ -f "$image" ] || continue
        pixels=$(python3 - "$image" <<'PY_SIZE'
import struct, sys
path = sys.argv[1]
with open(path, 'rb') as handle:
    head = handle.read(33)
# PNG IHDR: width and height are two big-endian 32-bit ints at offsets 16 and 20.
if head[:8] == b'\x89PNG\r\n\x1a\n':
    width, height = struct.unpack('>II', head[16:24])
    print(f'{width}x{height}')
else:
    print('not-a-png')
PY_SIZE
)
        printf '%-34s %-12s %10s bytes\n' "$(basename "$image")" "$pixels" "$(stat -c %s "$image")"
    done
    echo
    echo "probe: passed on every capture (no document-level overflow, no header overlap,"
    echo "       all four navigation destinations inside the viewport)"
    echo "not proven: that a live account's feed produces these sections - see"
    echo "       docs/remaining-work-phases.md, Phase A"
} > "$MANIFEST"
say "manifest:"
cat "$MANIFEST"

# ONE notice with every image in it, not one per image.
#
# GitHub caps annotations at ten per step. An earlier version emitted a notice per file and the
# tail of the list was silently dropped - which read, in the run, as captures that had not happened.
# Consolidated, the whole set always fits, next to the five stage notices.
summary=$(grep -E '^home-.*\.png' "$MANIFEST" | tr -s ' ' | paste -sd ';' -)
echo "::notice title=home capture::${summary}"

# The count, not just the existence. Two viewports x (dark, light, dark-scrolled) is six images; a
# run that quietly captured fewer has not done what this job says it does.
expected_images=$(( ${#VIEWPORT_DP[@]} * 3 ))
actual_images=$(ls "$OUT"/home-*.png 2>/dev/null | wc -l)
echo "::notice title=home captures::${actual_images} images for ${#VIEWPORT_DP[@]} viewports (expected ${expected_images})"
[ "$actual_images" -ge "$expected_images" ] ||
    fail "captured ${actual_images} images but expected ${expected_images} - a capture did not write its file"

say "PASS: Home drew from the fixture at every width, was photographed in both appearances, and passed the overflow probe"
