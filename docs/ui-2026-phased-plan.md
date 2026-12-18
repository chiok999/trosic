# Trosic UI — 2026 direction, historical phased plan

> **Historical roadmap snapshot.** This plan was based on v1.10.21 (code 72). Subsequent releases
> completed or changed multiple phases. It is retained as design history, not as a current task
> list; see [`docs/current-state.md`](current-state.md) for the present app and its known limits.

Source: `trosic-2026-design-direction.md`. The original intent was to split changes into shippable,
independently verifiable phases.

---

## 0. Why phases, in one paragraph

v1.10.16 was a nine-item UI remediation delivered as one patch. It introduced seventeen negative
paddings and a tab bar that filled the screen, and both shipped because no gate in this repository
ever ran the app. The failure was not the size of the change by itself — it was that a large change
arrived with no way to tell whether it worked. So each phase below is one PR, one version, one
release, and it does not start until the phase before it is on a device.

**Hard rules for every phase**

1. One phase = one PR. No phase bundles the next one "while I'm here".
2. A phase is not finished until it is installed and opened on a phone, in **both themes**.
3. Every phase ends with a version bump and a tag. Rolling back is `git checkout <prev tag>`.
4. If a phase breaks something, the next action is revert, not patch-forward.
5. Nothing in a phase may remove the ability to verify it (see Phase 0).

---

## Phase 0 — A way to see it running

**Nothing visual changes.** This phase exists because every phase after it is unverifiable without
it, and unverifiable is exactly how 1.10.16, 1.10.17 and 1.10.18 shipped green and broken.

| Work | Detail |
|---|---|
| Device smoke job | Install the debug APK on an emulator, launch, walk the sign-in field, paste a 192-char ARL, submit, assert the process survives. Fail the build on a FATAL in the crash buffer. |
| Make it load-bearing | `release` depends on `smoke`, not only `apk`. A tag must not publish an APK that has never launched. |
| Screenshots as artifacts | `adb shell screencap` on Home, Library, Player, Search at 360×640 dp and 412×915 dp, dark and light. Uploaded per run so a phase can be compared against the one before. |

**Why it can't wait:** §17 "definition of done" is six checkboxes, and five of them are things only a
running app can answer.

**Risk:** the emulator runner needs KVM on `ubuntu-latest`; that is standard, but the job is new and
may need a retry or two to go green. Time cost is ~8-10 minutes per run.

**Evidence it worked:** a deliberately broken build (e.g. one negative padding re-added) fails CI.

---

## Phase 1 — Foundation: type scale, spacing, radius

**Invisible on purpose.** Every later phase is cheaper once these exist, and a design direction
built on raw literals cannot be tuned.

**Real bugs to fix here (not taste):**
- `Theme.kt:216` `explicit` — **9 sp**. The badge that says a track is explicit is the smallest
  text in the app.
- `DesignPlayer.kt:144` `LowerPill`, `:145` `LowerToolLabel` — 10 sp.
- `Theme.kt:191` `fullLabel` — 10.5 sp, in an all-caps tracked style, which is the hardest
  combination to read at size.

**Status:** shipped in two releases, one fix each.
- **1.10.23 (74)** — the 11 sp floor. Seven tokens raised (`detailKicker`, `fullLabel`,
  `groupTitle`, `queueTitle` 10.5→11, `explicit` 9→11, `LowerPill`/`LowerToolLabel` 10→11), tracking
  scaled by 10.5/11 so the all-caps labels keep their optical width. `TypeFloorTest` enforces it.
- **1.10.24 (75)** — `Spacing` and `Radius` from §15, plus `SpacingScaleTest` as a **ratchet**: 207
  off-grid spacing literals exist and the count may only fall. Chosen over a 207-literal rewrite
  because that is a 500-line visual change with only a build to vouch for it — the exact batching
  this plan exists to prevent.

**Work:**
- Adopt the §3 scale: Display 40, Page title 32, Section 20, Title 15, Body 14, Caption 12,
  Label 11. Enforce 11 sp as a floor with a source-scan test, not a promise. — **done, 1.10.23.**
- `object Spacing` on the 4 dp grid (4/8/12/16/20/24/32/40/56) and `object Radius`
  (8/12/14/20/28/full). 795 raw `.dp` literals exist today; this phase introduces the tokens and
  moves the *high-traffic* call sites, not all 795. A full sweep is not worth the risk.
- Secondary text: `t2` where the text is information, `t3` where it is decoration (§3 rule).

**Touches:** `Theme.kt`, plus token adoption in `DesignComponents.kt` and `DesignScreens.kt`.
**Risk:** medium — text size changes re-flow every layout. This is why it goes before anything visual.

---

## Phase 2 — Colour from the music

**The single biggest "premium" jump**, and §4's living hero and §8's player background both depend
on it, so it must land before either.

**Work:**
- Cover palette extraction, cached per URL, 600 ms `animateColorAsState` on change.
- Full player: gradient `cover.darken(35%)` → `bg` at 70% height.
- Mini player: 12-16% cover tint over `s2`, progress bar in the cover colour.
- Album / playlist / artist headers: gradient fading into the page.
- Contrast guard: below 4.5:1 against white, darken a further 15%.

**Two decisions made now, not later:**
- **Extraction route:** Coil already decodes the image. Feed the palette from Coil's loaded result
  and cache by URL, rather than adding `androidx.palette` plus a second bitmap decode per cover.
- **`minSdk 26`:** anything using `RenderEffect` keeps a solid-colour fallback. This is the same
  category of mistake as the toolchain jump, and it will not be repeated.

**Touches:** `DesignPlayer.kt`, `DesignComponents.kt`, `DesignScreens.kt` (detail headers), new
`CoverPalette.kt`.
**Risk:** low-medium. Colour is easy to get wrong visually but hard to break functionally.

---

## Phase 3 — Home

- Greeting header.
- Living hero: fanned covers, 20 s gradient drift, 64 dp spring play button, swipe to change mood.
- Rail types from §4C: compact 2-row grid, large square mixes, 112 dp artist circles, numbered
  chart rows, 280×120 wide new releases, 140 dp podcast tiles.
- §4D radius per type.

**Depends on:** Phase 2 (the hero is coloured from its covers).
**Touches:** `DesignScreens.kt` (the largest file, 3,725 lines), `DesignComponents.kt`.
**Risk:** high — new rail components, and the hero is the first thing anyone sees.

---

## Phase 4 — The player

The emotional core, and the largest single surface.

- Cover-coloured background plus blurred artwork at 25%.
- Cover: `width − 44`, max 340 dp, breathing at 1.0↔1.02 while playing, 0.92 paused.
- Seek bar 4→8 dp on drag, thumb only while touching, haptic every 10%.
- Controls: 72 dp play, 48 dp neighbours, dot under active shuffle/repeat.
- Swipe cover to skip; swipe down to minimise.
- Karaoke lyrics: 28 sp current line, 22 sp at 40%, current line in the upper third, tap to jump.
- Shared-element morph from cover to mini player on minimise.
- Cover minimum 160 dp (the collapse guard from the audit).

**Risk:** highest. Six new interaction behaviours, each of which can fight the existing gesture
handling. Split into two PRs if it goes badly — gestures and visuals are separable.

---

## Phase 5 — Library and detail pages

- Real covers everywhere (already true as of 1.10.21) plus **2×2 mosaics** for playlists with none.
- Grid/list toggle, remembered.
- Pinned "Liked songs" card with count.
- Shrinking header on album/playlist/artist with cover-coloured gradient.
- Artist page: full-width photo, 40 sp name over it, outlined follow pill.
- Playing row shows an animated equaliser instead of a number.

**Touches:** `DesignScreens.kt`, `DesignCatalog.kt`.

---

## Phase 6 — Motion and states

- Shared-element transitions, spring press, like burst, cross-fade on track change.
- Skeletons shaped like the real layout, 1.2 s shimmer.
- Empty and error copy from §11 — the current strings are developer wording
  (`DesignScreens.kt:1782` "No categories came back.").
- Offline amber banner.

All of it through `designMotionDuration`, so reduce-motion keeps working.

---

## Phase 7 — Brand and platform

- Logo mark, wordmark in Outfit 800, themed icon, splash with one ring animation.
- Warm light mode (§12) — **but see the rule below**.
- Edge-to-edge audit, predictive back, Glance widgets, QS tile, large notification art.

**Light mode is not a phase.** §12 is a token change, so it belongs in Phase 1, and every phase
from 1 onward is checked in both themes. Deferring it to Phase 7 would mean six phases built and
verified against one theme — the same single-path blind spot that produced every regression so far.
Phase 7 then only *refines* light mode, it does not introduce it.

---

## What I cannot promise

I cannot see your screen. The only thing that tells me a phase works is (a) CI launching the app in
Phase 0's job, and (b) you opening the build and sending a screenshot. Both are cheap. Neither is
optional if we are avoiding another 1.10.16.

## Open decision

Phase 0 costs a phase and shows nothing. The alternative is to go straight to Phase 1's type scale
and get visible improvement in the first release. My recommendation is Phase 0 first, because the
type scale is the change most likely to silently reflow a layout, and it is the one I would least
like to ship unverified.
