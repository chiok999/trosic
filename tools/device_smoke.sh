#!/usr/bin/env bash
# Install the app, open it, sign in, and prove the process survived.
#
# This is the gate that did not exist. Every other check in this repository is static - JVM tests,
# lint, compiling, R8 linking - so 1.10.17 and 1.10.18 both shipped green while the first signed-in
# frame threw a draw-time exception and the app died. Nothing here is a claim about visual quality;
# it is only "the app opens, accepts an ARL, and is still alive afterwards".
#
# Deliberately NOT coordinate-driven. Hardcoded taps are guesses that silently stop hitting the
# right control after any layout change, and a smoke test that silently stops testing is worse than
# none. Every step below reads the accessibility tree, finds the node by its text, and taps the
# centre of its real bounds. A node that is not found is a failure with a useful message.
set -uo pipefail

# Default to the path as it looks from the REPOSITORY ROOT. The workflow's `working-directory:
# android` applies to the whole steps sequence in that job, not only to the emulator step, so the
# script starts inside android/ and a repo-relative default doubled the prefix. Callers pass the
# path explicitly for the same reason.
APK=${1:-android/app/build/outputs/apk/debug/app-debug.apk}
PKG=${PKG:-app.trosic.debug}
OUT=${OUT:-/tmp/screens}
# A separate directory the workflow can always find. Uploading `$OUT` failed on the run where the
# script died before taking a screenshot, so the one artefact that would have explained the failure
# was the one thing not kept.
LOG_DIR=${LOG_DIR:-/tmp/smoke-logs}

mkdir -p "$OUT" "$LOG_DIR"

say() { echo "[smoke] $*"; }

fail() {
    echo "::error title=device smoke::$1"
    {
        echo "step failed: $1"
        echo "--- crash buffer ---"
        adb logcat -b crash -d 2>/dev/null | tail -n 120
        echo "--- app log ---"
        adb logcat -d 2>/dev/null | grep -iE "trosic|AndroidRuntime|FATAL" | tail -n 200
        echo "--- visible text ---"
        screen_texts
        echo "--- ui tree ---"
        head -c 8000 /tmp/ui.xml 2>/dev/null
    } > "$LOG_DIR/failure.txt" 2>&1 || true
    echo "--- crash buffer ---" >&2
    adb logcat -b crash -d 2>/dev/null | tail -n 120 >&2 || true
    echo "--- app log ---" >&2
    adb logcat -d 2>/dev/null | grep -iE "trosic|AndroidRuntime|FATAL" | tail -n 200 >&2 || true
    echo "--- last screen ---" >&2
    adb shell screencap -p /sdcard/last.png 2>/dev/null && adb pull /sdcard/last.png "$OUT/failure.png" >/dev/null 2>&1 || true
    echo "--- visible text ---" >&2
    screen_texts >&2 || true
    exit 1
}

# ---------------------------------------------------------------- node helpers

# Dumps the accessibility tree to /sdcard and prints it.
#
# `uiautomator dump /dev/tty` was the first form used here and it is not dependable: on recent
# releases it can print the "dumped to" banner and no document, and it refuses to dump at all while
# the window is animating ("could not get idle state"). Both look like "the screen has no text",
# which is exactly the wrong conclusion. Dump to a file and read the file.
uiautomator_dump() {
    local tries=0
    while [ $tries -lt 4 ]; do
        adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
        adb exec-out cat /sdcard/ui.xml 2>/dev/null > /tmp/ui.xml
        if grep -q '<hierarchy' /tmp/ui.xml 2>/dev/null; then
            cat /tmp/ui.xml
            return 0
        fi
        tries=$((tries + 1))
        sleep 2
    done
    return 1
}

# Prints every distinct piece of text currently on screen. Used in failures so the report says what
# was actually displayed instead of only what was expected.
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
# Exits non-zero when there is no such node, so a caller can report which step failed.
node_centre() {
    local wanted=$1
    uiautomator_dump > /tmp/ui.xml || return 1
    python3 - "$wanted" /tmp/ui.xml <<'PY_PARSE'
import re, sys

wanted = sys.argv[1]
raw = open(sys.argv[2], 'r', errors='replace').read()

# uiautomator writes a single <hierarchy> document; cut to the first '<' so the parse never sees
# the "UI hierchary dumped to:" banner.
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
    bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if not bounds:
        continue
    x1, y1, x2, y2 = (int(g) for g in bounds.groups())
    if x2 <= x1 or y2 <= y1:
        continue
    print((x1 + x2) // 2, (y1 + y2) // 2)
    sys.exit(0)

sys.exit(1)
PY_PARSE
}

# Taps the centre of the first node matching $1, or fails the run naming that step.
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

# Taps a system dialog's button if one is showing, and reports nothing otherwise.
#
# Post-launch dialogs are not the app's layout: a permission prompt does not mean the control the
# step wanted is missing, and failing on it reports the wrong cause. This clears the way instead,
# and each dismissal is logged so the run's history is not silently rewritten.
dismiss_dialog() {
    local centre
    for label in "Allow" "Don’t allow" "Don't allow" "OK" "Got it" "Close app" "Wait"; do
        if centre=$(node_centre "$label" 2>/dev/null); then
            adb shell input tap $centre
            say "dismissed system dialog: \"$label\""
            sleep 1
            return 0
        fi
    done
    return 0
}

shot() {
    adb shell screencap -p "/sdcard/$1.png" 2>/dev/null &&
        adb pull "/sdcard/$1.png" "$OUT/$1.png" >/dev/null 2>&1 &&
        say "screenshot $1.png" || say "screenshot $1 failed (not fatal)"
}

# ---------------------------------------------------------------- run

say "waiting for device"
adb wait-for-device || fail "no device"
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 2; done' || true

say "installing $(realpath "$APK" 2>/dev/null || echo "$APK")"
[ -f "$APK" ] || fail "no APK at $APK - the build step did not produce one, or the path is wrong"
install_output=$(adb install -r -t "$APK" 2>&1) || {
    echo "$install_output" >&2
    fail "the APK would not install"
}
say "$install_output"

adb logcat -c || true
adb shell am force-stop "$PKG" || true

# Grant POST_NOTIFICATIONS up front.
#
# MainActivity asks for it from onCreate on API 33+, so the very first frame is behind a system
# dialog reading "Allow Trosic to send you notifications?" - the run failed here, on a screen where
# "Paste cookies manually" was genuinely not visible because the dialog was on top of it. Pre-
# granting is the same end state as tapping Allow, and the app already treats the answer as one it
# may not get. minSdk is 26, where the permission does not exist and this is a harmless no-op.
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 ||
    say "POST_NOTIFICATIONS not granted (expected below API 33)"

# monkey resolves the launcher activity rather than naming it: the launcher entry is an
# activity-alias whose component differs between the release and debug application ids, and
# hardcoding either form is exactly the kind of guess that rots.
say "launching"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/tmp/monkey.log 2>&1 ||
    fail "the launcher could not start the app"

sleep 5
alive || fail "the process died within seconds of launch"
say "app is running after launch"
dismiss_dialog
shot "01-signed-out"

# A fresh install opens the offline-capable Home shell. Follow its Deezer CTA into the sign-in
# page before looking for the manual ARL field. Older landing-only builds already show the trigger,
# so tolerate either starting surface.
dismiss_dialog
if node_centre "Paste cookies manually" >/dev/null 2>&1; then
    say "already on the sign-in page"
else
    tap_node "Connect Deezer" "open Deezer sign-in"
    sleep 1
    alive || fail "the process died opening Deezer sign-in"
fi

# The manual field is behind a "Paste cookies manually" trigger that is REPLACED by the field once
# it is open, so the two are mutually exclusive by design (DesignScreens.kt:1602). A run that
# arrives to find the field already open has not skipped a step - it has nothing left to open. The
# first run to reach this point did exactly that, after the tap that dismissed the notification
# prompt landed on the trigger underneath, and the assertion failed on a screen that was already
# where it wanted to be.
if node_centre "Paste your ARL or cookies" >/dev/null 2>&1; then
    say "open the ARL field: already open"
else
    tap_node "Paste cookies manually" "open the ARL field"
    sleep 1
    alive || fail "the process died opening the ARL field"

    # Tap the text field itself. The placeholder is drawn by the field's decorator, so it is the
    # stable label to look for.
    tap_node "Paste your ARL or cookies" "focus the ARL field"
    sleep 1
fi

# A 192-character token is what pasting a real ARL does, and the length was load-bearing: the
# mirror that crashed relied on a long paste landing in one snapshot write.
TOKEN=$(printf 'a%.0s' $(seq 1 192))
say "typing ${#TOKEN} characters"
adb shell input text "$TOKEN" >/dev/null 2>&1 || true
sleep 2
alive || fail "the process died after typing into the ARL field"
# Close the software keyboard so the sheet's submit action is in the visible accessibility tree.
adb shell input keyevent 4 >/dev/null 2>&1 || true
sleep 1

# Submitting is the exact action that crashed. A real ARL is not available here, so Deezer will
# refuse this one - a refusal is the CORRECT outcome. What must not happen is the process dying.
tap_node "Use these cookies" "submit the ARL"
sleep 6
alive || fail "the process died after submitting the ARL"
shot "02-after-submit"

# A crash with the process already reaped by the platform can leave `pidof` empty without the
# failure being visible above; the crash buffer is the authority either way.
if adb logcat -b crash -d 2>/dev/null | grep -q "FATAL EXCEPTION"; then
    fail "FATAL EXCEPTION in the crash buffer after submit"
fi

# The first signed-in frame is the one that used to detonate. If the ARL was refused the app is
# back on the login screen, and that is a pass: nothing crashed, and the field survived a paste.
shot "03-final"

# The sign-in page returns to the offline-capable Home shell even though the fake ARL was rejected.
# Navigate through the real Library row to verify the device-local screen without any provider
# session, and without confusing it with Deezer's separate Downloads page.
tap_node "Continue offline" "return to offline Home"
sleep 2
alive || fail "the process died returning to offline Home"
tap_node "Library" "open offline Library"
sleep 1
tap_node "Local music" "open device-local music"
sleep 1
node_centre "Audio files on device" >/dev/null ||
    fail "offline route did not show the device-local library"
shot "04-local-library"

say "PASS: launched, submitted a 192-character cookie, and opened local music without Deezer"
