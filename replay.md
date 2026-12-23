# Trosic Replay Animation Audit & 2026 Production Playbook

> **Implementation checklist:** this file is the working checklist for the Replay repair. Check boxes only after the matching code/test or device evidence exists. A source-level fix does not count as device verification.

## Current repair checklist

### Implemented in source (GitHub Actions build-verified)

- [x] Route all 13 card types through the Compose card renderer; remove the obsolete native Canvas prototype from the active source tree.
- [x] Provide ranked artists with the most representative saved track cover, honest accessible wording, a Unicode monogram fallback, and rank-one podium/crown placement.
- [x] Apply reduced-motion final-state rendering in the story clock, disable continuous decorative movement where implemented, and suppress Replay haptics in reduced-motion mode.
- [x] Replace the fixed story page constant with per-card timeline specs, derived page holds, and timeline-based month-carousel timing.
- [x] Bound opener artwork count and prefetch a capped set of current/next-card artwork URLs.
- [x] Add 48 dp mute/close/share targets, density-converted swipe threshold, drag-cancel reset, and lifecycle/share pause handling.
- [x] Keep the final summary visible and expose Replay again / Close actions; the persistent Share control remains available.
- [x] Move share artwork decode, bitmap drawing, and PNG writing to IO; include selected-card copy, representative artwork/fallback palette, progress/error/retry UI, and share-sheet pause handling.
- [x] Add JVM checks for timeline invariants, extended reveal/carousel timing, artist-cover selection/accessibility text, and Unicode monograms.
- [x] Bump release metadata from shipped `1.10.91`/142 to `1.10.92`/143 so the repository's strict Actions release-version gate can validate this branch.
- [x] Publish [Trosic v1.10.92](https://github.com/chiok999/trosic/releases/tag/v1.10.92); the tag workflow built and signature-verified the signed APK and attached `app-release.apk`.

### Remaining implementation and verification

- [ ] Finish auditing dynamic text sizing/localization and accessible descriptions across every card; device font-scale, RTL, and screen-reader checks are not run.
- [ ] Complete timeline migration for remaining card-internal choreography beats and choose an explicit audio-readiness/silent-fallback policy; audio and visuals are not yet synchronized to a shared playback clock.
- [ ] Verify reduced-motion visuals, long-press/swipe/control gesture arbitration, lifecycle/share resume behavior, exported-card fidelity, and all 13 cards on a device/emulator.
- [ ] Add Compose interaction/accessibility and deterministic screenshot/golden-export tests; the current additions are JVM tests only.
- [ ] Profile frame time/allocations and verify palette/backdrop overdraw on representative devices; no profiler or device evidence is available here.
- [x] GitHub Actions Build succeeded for code commit `1baaf40069c55de8345d906625d8477e2daddb86` (run [51293049354](https://github.com/chiok999/trosic/actions/runs/51293049354)): JVM tests, instrumentation-source compile, lint, debug/release APK builds, and workflow screenshot/device-smoke jobs passed. The device jobs did not specifically inspect Replay cards, so Replay-specific device checks remain open.
- [ ] Run locale, large-font, TalkBack, visual, and frame-time checks only when device evidence is available; do not mark them complete from source inspection.

---

**Repository audited:** `chiok999/trosic`\
**Source revision:** `04685dc7ef68f26c3238659ac64fd7935d5531f8`\
**Scope:** all 13 Replay Year card types, their renderer, routing, model, motion utilities, playback controller, song reveal, and sharing path.\
**Deliverable type:** static source audit and implementation playbook; not a claim that the animations were visually verified on a device.

---

## 1. Executive diagnosis

The idea is strong: one story clock, data-backed scenes, synchronized haptics, hold-to-pause, reduced-motion intent, and artwork-driven palettes are the right foundations. The main reason the cards feel broken is **not a lack of effects**. It is that the project currently has **two competing renderers and two motion dialects**.

`ReplayYearSlides.kt` contains a substantial Compose card implementation, but its only live route immediately delegates every card to `ReplayYearPythonCard` (`ReplayYearSlides.kt:64-72`). The active path then draws most content with `android.graphics.Canvas` and overlays selected artwork with Compose (`ReplayYearPythonVisuals.kt:78-219`). Meanwhile, `ReplayYearMotion.kt` and `ReplayYearSongReveal.kt` contain a more testable Compose motion system that the active card path largely bypasses.

That split causes five systemic failures:

1. **Visual and behavioral drift:** text, placeholders, artwork, palettes, and haptics do not always share a timeline or design system.
2. **Severe frame-time pressure:** the renderer constructs paints, shaders, paths, lists, random generators, and formatted strings inside frame drawing. One scene draws 420 particles with a new `Paint` per particle per frame.
3. **Accessibility is incomplete:** the native renderer checks `reduceMotion` only for the portal mask; native spins, pulses, drifting, shake, confetti, and continuous motion still run.
4. **Text and artwork correctness are fragile:** glyph-by-glyph drawing breaks kerning/shaping, plain `text()` does not wrap or clip, and ranked artists currently receive `artworkUrl = null`.
5. **There is no animation regression gate:** the only Replay Year test covers model construction, not frame poses, timing, gestures, lifecycle, screenshots, accessibility, or performance.

### Recommended direction

**Stop tuning the native renderer one symptom at a time. Restore a single authoritative Compose renderer, keep one story clock, make every card timeline explicit, and add deterministic frame/screenshot/performance tests before adding more visual flair.**

A fast emergency patch is possible, but it should be treated as stabilization only. The professional result requires the structural cleanup in Phases 1–4 below.

### Audit confidence and limits

- **High confidence:** source-level routing, missing artist artwork, timing mismatches, allocation hotspots, reduced-motion gaps, missing tests, and text-layout limitations are directly visible in the code.
- **Needs device verification:** exact dropped-frame counts, thermal throttling, blur cost, gesture arbitration on specific devices, and perceived visual quality.
- **Not performed:** screenshot capture, frame profiling, or an instrumented Replay run. The repository targets Android SDK 37.1, while this audit environment exposes SDK 34–36, so no clean local Android build was claimed.

---

## 2. Scope clarification: 13 cards, not 113 implementations

`ReplayYearSlide` declares exactly 13 card types (`ReplayYearModel.kt:10-23`). A story can contain fewer because cards are conditionally added (`ReplayYearModel.kt:101-115`). If “113” refers to 113 observed failures, states, screenshots, or instances, preserve that separate defect inventory; the source itself has 13 card implementations.

| Card | Purpose | Typical duration risk |
|---|---|---|
| `OPENER` | Year reveal and flying artwork wall | Very high: up to 46 animated Compose artworks plus native particles |
| `MINUTES` | Count-up, converging particles, impact | Very high: 420 native particles and late final copy |
| `BUSIEST_DAY` | 3D day grid and highlight | Very high: roughly 365 cells, sorting, paths, multiple polygons per cell |
| `LISTENING_HOURS` | Circular rhythm plot and peak hour | High: blur, interpolated path, comet, continuous pulse |
| `TOP_GENRE` | Genre bubbles and percentages | Medium/high: radial shaders and blurred shadows |
| `TOP_ARTIST` | Suspense, artist reveal, impact | High: spinning rays, spectrum, confetti; artist art absent upstream |
| `TOP_ARTISTS` | Podium plus ranks 4–5 | High: crown/rank error and art/text timing mismatch |
| `SONG_OF_YEAR` | Mystery sleeve and vinyl reveal | High: duplicate native and Compose implementations exist |
| `TOP_SONGS` | Ranked song rows | High: unbounded text, per-row animation, native vinyl |
| `TOP_ALBUMS` | Album carousel and lower rank cards | High: draw order, artwork count assumptions, clipped lower content |
| `MONTHS` | Month-by-month carousel | Medium/high: fixed travel duration and possible text jumps |
| `DISCOVERY` | Star tunnel and three count-ups | Very high: 330 streaks plus 12 animated artworks |
| `SUMMARY` | Shareable recap poster | High: native/Compose transforms are duplicated and can diverge |

---

## 3. Priority findings

Severity meanings:

- **P0 — correctness blocker:** can make the story visibly wrong or prevent a trustworthy release.
- **P1 — quality blocker:** likely jank, incoherence, clipping, or inaccessible motion.
- **P2 — polish/maintainability:** not the first fix, but necessary for a durable professional system.

### P0-1: The intended Compose cards are unreachable

**Evidence:** `ReplayYearSlides.kt:64-72` routes directly to `ReplayYearPythonCard`. The `when` routing previously used by the Compose card functions was replaced, while those private functions remain in the file (`ReplayYearSlides.kt:86-609`). The active renderer also reimplements spring, beat, window, and easing helpers (`ReplayYearPythonVisuals.kt:1035-1057`) instead of using the equivalents in `ReplayYearMotion.kt`.

**Impact:** fixes to `enter`, `SpringText`, `SongRevealStage`, palettes, or the older Compose card functions may appear to do nothing. Developers can patch the wrong implementation repeatedly. Dead code still imports, compiles, and misleads reviewers.

**Required action:** choose one renderer explicitly. Recommended: restore the Compose route and delete or archive the native prototype after extracting any desired visual ideas. Do not keep two public/live paths without a debug-only renderer switch and parity tests.

### P0-2: Ranked artist artwork is always empty

**Evidence:** `rankArtistItems` creates `ReplayRankedItem(name, "", matches.size, null)` (`Replays.kt:143-153`). `TOP_ARTIST` and `TOP_ARTISTS` both try to display `item.artworkUrl` (`ReplayYearPythonVisuals.kt:121-143`), and `PrototypeArt` returns immediately for null/blank URLs (`ReplayYearPythonVisuals.kt:281`).

**Impact:** the hero artist scene and podium cannot show their promised artwork from current Replay data. Adding image animation in the renderer will not fix this; the model supplies no image.

**Required action:** either resolve artist artwork through a legitimate metadata lookup and cache it, or assign a deterministic representative track/album cover in the ranking layer. Label fallback imagery honestly; do not imply a track cover is an artist portrait if the design requires a portrait. Provide a branded monogram fallback when no image is available.

### P0-3: Reduced motion is bypassed by the active renderer

**Evidence:** `reduceMotion` appears only in the portal decision in `ReplayYearPythonVisuals.kt:62`. Yet the same file continuously animates backdrops (`343-366`), rotates artwork, spins sleeves, shakes scenes, fires shockwaves/confetti, and runs synthetic beat effects. The story only changes the outer transition (`ReplayYearStoryScreen.kt:294-300`).

**Impact:** users who disable system animations still receive intense motion and flashes. This is both an accessibility defect and a release-quality problem.

**Required action:** route one immutable motion policy into every visual system. Reduced mode should produce a composed final or near-final still state, immediate count values, no continuous drift/spin/particles/shake, and a short crossfade only where appropriate. Add a test that samples the scene at multiple times and proves decorative poses do not change in reduced mode.

### P0-4: Native text rendering is not production-safe

**Evidence:** `glyphsUp` measures and draws each `Char` independently (`ReplayYearPythonVisuals.kt:1001-1011`); `text` draws a raw string with no width management (`1014-1017`); `fitText` only shrinks to an unbounded minimum (`1019-1023`). Text is hard-coded in English in multiple scenes. Artist names, song titles, album titles, and dates are user/locale data.

**Impact:** broken Arabic/Indic shaping, ligatures, combining marks, emoji sequences, kerning, and bidirectional text; long titles can collide or leave the frame; tiny fitted text can become unreadable. Native glyph animation also lacks normal Compose semantics.

**Required action:** use Compose `Text`/`BasicText` with max lines, sensible overflow, autosizing where appropriate, and semantics. Animate text via clipping/graphics layers or measured `TextLayoutResult`, not independent platform glyphs. Test long unbroken strings, mixed RTL/LTR, Arabic, Hindi, Japanese, emoji, large fonts, and locales with long dates.

### P1-1: The renderer allocates heavily on every frame

**Evidence:** the native file contains 111 source matches for allocation/formatting patterns such as `Paint`, `Random`, `listOf`, `NativePath`, `RectF`, gradients, and string formatting. This count is a hotspot indicator, not an exact allocation total. Concrete examples:

- `drawFluidBackdrop` builds multiple gradients and a random star field every frame (`ReplayYearPythonVisuals.kt:343-366`).
- `drawMinutes` recreates random particle state and up to 420 `Paint` objects per frame (`392-412`).
- `drawBusiest` reconstructs and sorts all day cells and creates polygon point lists/paths per frame (`434-479`).
- `drawConfetti` regenerates random particle properties and objects throughout its active interval (`954-972`).
- `drawVinyl`, `glassPanel`, `line`, `text`, and `glow` create new drawing objects on each call (`925-994`).

**Impact:** garbage collection, CPU saturation, GPU upload/draw overhead, heat, battery drain, and inconsistent frame pacing. More easing will not compensate for missed frames.

**Required action:** precompute immutable scene geometry from story data and seeded random values; reuse `Paint`, `Path`, arrays, shaders, and text layouts where safe; move static backgrounds to cached layers; cap particle counts by quality tier; profile before and after. Never perform ranking, date grouping, or random-scene generation in a draw loop.

### P1-2: Timing constants are scattered and some scenes overrun their reading window

**Evidence:** `PAGE_MS` is 5,400 ms (`ReplayYearStoryScreen.kt:72`). Reveal timings also live in `ReplayYearSlide.revealAtMs` (`ReplayYearModel.kt:25-32`), in each draw function, and in separate Compose components. Examples:

- The minutes count lands at 3.5 s and detail starts at 3.9 s (`ReplayYearPythonVisuals.kt:392-431`), leaving little settled reading time before the 5.4 s transition.
- Discovery’s third metric starts at 2.7 s and its count lasts 1.2 s (`823-859`), then confetti continues; the last state has little rest.
- Top-artist copy can still be entering around 4.3 s plus its glyph stagger (`589-638`).
- The outer transition lasts 600 ms (`ReplayYearStoryScreen.kt:294-300`), further reducing clean hold time.

**Impact:** users see motion but cannot comfortably read the result. A card feels “broken” when its most important content is still entering while it leaves.

**Required action:** define a `CardTimeline` per card with named beats and an explicit `readableByMs`. Enforce `readableByMs + minimumHoldMs + exitMs <= pageDurationMs`, or derive page duration from the timeline. Long reveals should get longer pages, not compressed typography.

### P1-3: Top Artists has concrete choreography and rank defects

**Evidence:**

- Ranks 4–5 native panels begin at `reveal + .55 = 2.15 s` (`ReplayYearPythonVisuals.kt:710-717`), while their Compose artwork begins at `4.0 s` (`140-143`): about **1.85 s of mismatch**.
- The podium arrays place artist #1 at center, #2 left, #3 right (`686-702`), but the crown condition is `i == 2` (`703`), so it crowns **#3**.
- Artwork stage ordering uses different coordinate/reveal arrays (`125-143`), increasing the chance of divergence.

**Required action:** make one ranked podium view-model per position containing rank, item, bounds, reveal time, and artwork. Use it for text, pedestal, crown, haptic, and image. Crown rank 1. Add frame assertions at 0.55, 1.0, 1.6, 2.15, and 4.0 seconds.

### P1-4: Artwork is loaded too late and without a deliberate loading lifecycle

**Evidence:** dozens of `AsyncImage` instances are composed together, including up to 46 on the opener and 12 in discovery. `ReplayArt` has only a generic music placeholder and direct `AsyncImage` (`ReplayYearSlides.kt:611-624`). There is no Replay-level preload gate or next-card prefetch.

**Impact:** empty cards, pop-in during reveals, network contention, image decode on critical frames, and placeholder/art mismatch. Reduced-data or offline states are not choreographed.

**Required action:** prefetch current and next card artwork at bounded display sizes; preload the hero image before releasing its reveal; use stable keys and memory caching; fade successful loads only when that does not delay the main beat; keep deterministic branded fallbacks. Limit how many large offscreen images are actually composed.

### P1-5: Palettes have two sources of truth

**Evidence:** the story computes artwork palettes and passes `accent`/`confetti` (`ReplayYearStoryScreen.kt:136-142`), but `ReplayYearPythonCard` never uses those parameters and `cardPalette` supplies independent hard-coded colors (`ReplayYearPythonVisuals.kt:51-59, 308-340`). `ReplayYearBackdrop` separately draws another gradient behind the native full-frame background.

**Impact:** an artwork palette update may not affect the actual scene; transitions can flash between unrelated colors; unused parameters hide the problem.

**Required action:** create one immutable `ReplayVisualSpec` per card: background, accent, on-accent, confetti, type scale, and fallback palette. Both preview and share output must consume the same semantic spec. Remove the unused parameters or wire them fully.

### P1-6: Playback is paused by visuals/lifecycle, but not by sharing or audio readiness

**Evidence:** hold and lifecycle pause `progress` (`ReplayYearStoryScreen.kt:129-134`), but there is no external `paused` state for a share sheet. `onShare` starts an Android share flow from the caller without notifying the story clock. `onPlayRecord` is called on index/mute changes (`110-113`), while the visual timeline starts independently; there is no audio-ready gate or common playback clock.

**Impact:** the story advances behind the share sheet; returning can show a different card. Music can begin late or out of sync with the reveal. The synthetic 120 ms/0.5 s beat pulse is explicitly not audio analysis (`ReplayYearMotion.kt:421-430`).

**Required action:** introduce a `ReplayPlaybackState` with pause reasons (hold, hidden, sharing, buffering, system dialog). Resume only when all reasons clear. Start the visual timeline after required media is ready, or define a deliberate silent fallback. Do not claim beat synchronization until a real audio position/envelope drives it.

### P1-7: Gestures and controls need explicit ownership

**Evidence:** the whole story content handles taps, presses, and horizontal drags (`ReplayYearStoryScreen.kt:158-178`), while mute, close, and share controls sit above it. The swipe threshold is a fixed 120 physical pixels (`74,176`), so density changes the physical gesture distance. `onDragCancel` is not handled. Controls use `.clickable` followed by `.semantics` rather than one clearly merged interactive semantics owner (`242-254,212-219`). Close/mute targets are 30 dp, below the usual 48 dp touch-target recommendation.

**Impact:** accidental navigation, difficult accessibility interaction, density-dependent swipes, stuck/inconsistent drag state after cancellation, and weak screen-reader descriptions.

**Required action:** use a clear gesture owner and exclude controls from story navigation; convert a dp threshold to px; reset on cancel; support velocity as well as distance; ensure at least 48×48 dp targets and meaningful roles/actions. Add tests for taps, long hold, short swipe, fling, cancellation, and control taps that must not advance.

### P1-8: Auto-close makes the summary a poor ending

**Evidence:** when the last page finishes, `onClose()` is called (`ReplayYearStoryScreen.kt:131-134`). The summary is the most useful recap/share card, yet it disappears automatically.

**Required action:** hold the final card and show explicit **Replay again**, **Share**, and **Close** actions. Autoplay may end at the summary; it should not erase the user’s destination.

### P2-1: Sharing is not the same visual product

**Evidence:** `ReplayYearShare.kt:55-109` generates a separate generic 1080×1920 text card. It does not render the selected scene, its artwork, or its final animation pose. Bitmap generation and PNG compression run synchronously in `shareReplayCard` (`17-24`).

**Impact:** share output does not match the polished experience and can jank the UI while being created.

**Required action:** share the semantic final pose of the selected card through a separate offline-capable export renderer, or a verified screenshot strategy with artwork decoded. Generate on a background dispatcher, show progress, handle failure, and pause playback until the sheet closes. Add golden export tests.

### P2-2: Locale and tie-breaking need hardening

**Evidence:** some month uppercase operations omit an explicit locale (`ReplayYearPythonVisuals.kt:809`), while others correctly provide one. Hour labels `12a/6a/12p/6p` are hard-coded (`524-526`) despite `formatReplayHour` being locale-aware. Several rankings rely on case-insensitive lexical tie-breaking without a fully specified locale policy.

**Required action:** centralize formatting in locale-aware model/formatters, use locale arguments consistently, and add deterministic tie-break tests. Keep source copy in string resources if localization is in scope.

---

## 4. Target architecture

### 4.1 One renderer, one clock, one timeline

Use this dependency direction:

```text
Replay records
    ↓
ReplayYearStory / ranked view data
    ↓
ReplayCardSpec (content + visual spec + timeline)
    ↓
ReplayYearStoryScreen (playback state and navigation)
    ↓
ReplayYearSlideContent (single router)
    ↓
13 Compose card scenes + shared motion/drawing primitives
    ↓
Preview frames / instrumentation tests / export renderer
```

Rules:

1. **Model owns facts, not seconds.** Move `revealAtMs` out of `ReplayYearSlide`; a card type should not be a timing database.
2. **Timeline owns beats.** All entrances, haptics, audio cues, and exit readiness reference named beats.
3. **Renderer owns presentation only.** No ranking, grouping, network calls, or random generation in draw functions.
4. **Playback owns pause reasons.** Every consumer reads the same monotonic story time.
5. **Motion policy is mandatory.** No scene may silently ignore reduced motion or quality tier.

### 4.2 Suggested card contract

```kotlin
@Immutable
data class ReplayCardSpec(
    val slide: ReplayYearSlide,
    val visual: ReplayVisualSpec,
    val timeline: ReplayCardTimeline,
)

@Immutable
data class ReplayCardTimeline(
    val introMs: Long = 0,
    val revealMs: Long,
    val supportingCopyMs: Long,
    val readableByMs: Long,
    val minimumHoldMs: Long = 900,
    val exitMs: Long = 360,
) {
    val pageDurationMs: Long
        get() = maxOf(5_400L, readableByMs + minimumHoldMs + exitMs)
}
```

Validate specs in unit tests. For a reveal-heavy card, a 6.5–7.5 second page is better than cutting off the payoff. Provide a fast-forward gesture for experienced users rather than making every card rushed.

### 4.3 Explicit playback state

```kotlin
enum class PauseReason { USER_HOLD, LIFECYCLE, SHARE_SHEET, BUFFERING, SYSTEM_DIALOG }

data class ReplayPlaybackState(
    val index: Int,
    val elapsedMs: Float,
    val pauseReasons: Set<PauseReason>,
    val direction: Int,
    val muted: Boolean,
)
```

The clock advances only when `pauseReasons` is empty. Seeking and backward navigation must be deterministic. On backgrounding, save index and elapsed time if product requirements call for resume. Do not key everything only to `index` if a replay restart must reset internal state.

### 4.4 Prefer Compose unless profiling proves otherwise

Use native `Canvas` only for bounded, measured drawing kernels where Compose drawing is demonstrably insufficient. Even then:

- expose immutable precomputed geometry;
- draw through one consistent coordinate system;
- reuse native objects safely;
- keep text, semantics, gestures, and images in Compose;
- pass story time and motion policy explicitly;
- verify output with golden frames.

The fixed 720×1280 design space is acceptable as an internal coordinate system, but non-uniform scaling (`size.width / 720`, `size.height / 1280`) should be reviewed. Prefer a uniform scale plus deliberate crop/letterbox behavior to avoid distortion on unusual frames.

---

## 5. Reusable “Replay Motion Skill”

Use this as the working standard for every future card and every AI-assisted code change.

### Skill name

**`replay-motion-director` — design, implement, debug, and verify data-driven story-card animation in Jetpack Compose.**

### Inputs required before coding

1. Card’s single storytelling sentence.
2. Primary data/artwork and fallback behavior.
3. Named beats: intro, anticipation, reveal, support, settle, exit.
4. Target devices and minimum acceptable frame rate.
5. Reduced-motion pose.
6. Final still/share pose.
7. Test timestamps and fixture data.

### Non-negotiable principles

#### A. Clarity before spectacle

Every card needs one dominant idea. The user should understand it with sound off, haptics off, and after motion ends. Decoration must not compete with the primary number/name.

#### B. Motion must communicate state

- **Translate:** physical entry/exit or reordering.
- **Scale:** focus, impact, or depth.
- **Rotate:** object turning, not arbitrary excitement.
- **Fade:** visibility change; avoid fade-only as a substitute for all meaningful choreography except reduced mode.
- **Particles:** rare reward, not permanent wallpaper.

#### C. Anticipation → action → settle

A premium reveal usually has a short anticipation, a decisive reveal, and a calm settle. Continuous oscillation everywhere removes hierarchy. Let each card become still enough to read.

#### D. One clock, pure pose functions

A pose should be derivable from `elapsedMs`, immutable scene data, and motion policy. That makes hold, seek, backward navigation, screenshots, and export predictable.

```kotlin
fun revealPose(tMs: Float, startMs: Long, reduceMotion: Boolean): RevealPose {
    if (reduceMotion) return RevealPose(scale = 1f, alpha = 1f)
    val p = window(tMs, startMs, 480L)
    val e = easeOutBack(p)
    return RevealPose(scale = 0.82f + 0.18f * e, alpha = easeOutCubic(p))
}
```

Do not launch unrelated coroutines for individual decorations. Do not mix wall-clock time with story time.

#### E. Springs need constraints

Clamp overshoot where it can create negative scale/alpha, layout collisions, or unreadable text. Use stronger damping for large typography and important artwork. An impact should not make the whole viewport shake repeatedly.

#### F. Text is content, not particles

Use complete text-layout runs for shaping and semantics. For word-by-word animation, preserve normal spacing and line breaking. For per-character Latin display titles, use measured boundaries and keep a single semantic label. Fall back to whole-line animation for complex scripts.

#### G. Artwork is part of the beat

The hero reveal must not begin before its hero asset is ready unless a designed fallback is the intended final visual. Preload, decode at display size, and share the same image request key between preview and hero when possible.

#### H. Haptics are sparse punctuation

Use ticks only for meaningful steps, taps for secondary landings, and stronger feedback for one primary reveal. Coalesce nearby cues. Respect system settings and reduced motion. Never emit 24 chart ticks plus count-up ticks plus confetti simply because they are available.

#### I. No fake audio reactivity

A periodic sine wave or `beatPulse(120f)` is decorative motion. Name it accordingly. Real beat sync requires playback position and a tempo/onset/envelope source, with graceful fallback.

#### J. Accessibility is a separate composition, not disabled polish

Reduced mode should still look intentionally designed: final number, final artwork, static accent treatment, short opacity transition, complete semantics, and enough display time.

### Performance budget

Set budgets before visual sign-off:

- **P95 frame time:** ≤16.7 ms for a 60 Hz target on the agreed mid-range test device; report 90/120 Hz separately if supported.
- **Long frames:** no repeated >32 ms frames during steady-state scenes; investigate every visible hitch during reveals.
- **Allocations:** no per-frame scene-list generation, random generation, text shaping, date formatting, or particle creation.
- **Images:** no full-resolution decode for small thumbnails; bounded concurrent requests.
- **Particles:** start near 40–80 for normal bursts, fewer on low tier; reduce/disable continuous emitters.
- **Blur:** limit large dynamic `BlurMaskFilter` and offscreen layers; compare against pre-rendered or lower-cost alternatives.
- **Overdraw:** remove the redundant backdrop when a scene paints an opaque full-frame background.

These are acceptance targets to measure, not claims about current performance.

### Definition of done for every card

- [ ] Correct with minimal, typical, and maximal data.
- [ ] No blank hero caused by missing metadata.
- [ ] No unbounded or unshaped text.
- [ ] All beats use one card timeline.
- [ ] Artwork, text, and haptics agree on reveal time.
- [ ] Stable final pose with at least 900 ms of clean reading time.
- [ ] Hold freezes visuals, progress, and intended audio behavior.
- [ ] Back/forward/restart produces deterministic poses.
- [ ] Reduced-motion mode is static except approved fades.
- [ ] Lifecycle and sharing pause correctly.
- [ ] 48 dp controls and complete semantics.
- [ ] Golden frames at early/reveal/final/exit timestamps.
- [ ] Profiled on a mid-range physical device.
- [ ] Share/export output matches the approved final pose.

---

## 6. Card-by-card repair matrix

| Card | Current risk / defect | Required correction | Premium direction after stabilization |
|---|---|---|---|
| Opener | Up to 46 rotating images plus native particles; blank if all URLs absent; reveal copy late | Preload a bounded subset, cache wall geometry, branded fallback, unify image/native timing | Short depth rush, decisive year slam, then calm; one hero accent |
| Minutes | 420 particles/new paints; late readable state; fixed font size can overflow huge values | Precompute particles, reuse draw objects, adaptive numeric layout, extend/derive page duration | Converge → count → single impact → fully still result |
| Busiest Day | Full grid rebuilt/sorted each frame; expensive 3D polygons; hard cut artwork at 2.3 s | Cache projected base geometry and depth order, animate only heights/impact, use one reveal timeline | Controlled camera push and highlighted day; avoid continuous grid noise |
| Listening Hours | Blur-heavy path, comet and beat wobble; hard-coded clock labels | Cache normalized samples, use locale labels, bound glow cost, static reduced pose | One radial sweep, peak emphasis, settle into readable clock |
| Top Genre | Bubble sizes/positions assume up to five; continuous wobble; marquee can clutter | Layout for 1–5 and long genre names, constrain bubbles, remove constant motion after settle | Ranked scale hierarchy and one primary bubble reveal |
| Top Artist | No artist art from model; fake spectrum; late name; continuous rays | Fix metadata/fallback, shared reveal pose, label decorative spectrum honestly | Suspense no longer than needed, one memorable hero landing |
| Top Artists | Crown on #3; rank 4/5 art delayed ~1.85 s; missing artist art | Single podium spec per rank, correct crown, synchronize all layers | Pedestals rise in rank order, #1 lands last, restrained spotlight |
| Song of Year | Native and Compose implementations diverge; fake spin/spectrum; missing-art fallback | Choose one scene, preload hero, unify sleeve/vinyl/image transforms | Keep the strong sleeve/vinyl idea; clean anticipation and one flip |
| Top Songs | Raw native text can overflow; heavy repeated vinyl/shadow drawing | Compose rows with constraints, cap details, cache vinyl geometry | Staggered deck-to-list movement, stable ranks and final reading hold |
| Top Albums | Artwork angle assumes five even when fewer; native and Compose scales differ; lower cards near bottom | Derive geometry from actual item count, shared pose, test 1–5 albums | Smooth carousel deceleration, hero settles, supporting ranks fade in |
| Months | Fixed 4.4 s travel regardless of month count; selected text can jump; long titles | Duration based on count, snap/ease deliberately, crossfade label, locale-safe month formatting | Card-focused carousel with clear active month and gentle depth |
| Discovery | 330 streaks + 12 images + three late count-ups; continuous high load | Quality-tier tunnel, precompute rays, limit images, guarantee readable final metrics | One accelerating tunnel into three clean stats, then stop |
| Summary | Duplicated native/Compose poster transforms; separate share design; auto-closes | One final poster spec/renderer, align all layers, hold final page, background export | Calm foil sheen once, readable recap, explicit replay/share/close |

---

## 7. Implementation roadmap

### Phase 0 — Capture reality before editing (0.5–1 day)

1. Record a full Replay on a low/mid-range physical device and a flagship.
2. Save current screenshots at fixed timestamps for every card.
3. Log card index, elapsed story time, frame time, image readiness, pause reasons, and audio start.
4. Preserve the user’s separate defect list if “113” means 113 observed cases.
5. Add debug controls: previous/next, pause, scrub, reduced motion, fake slow image loading, and fixture selector.

**Exit criteria:** reproducible defects with device, card, timestamp, and expected behavior.

### Phase 1 — Stop correctness bugs (1–2 days)

1. Restore Compose routing or explicitly select the native route behind a temporary debug switch; recommended target is Compose.
2. Fix artist artwork data/fallback.
3. Fix crown rank and podium timing.
4. Implement reduced motion across the entire active scene.
5. Replace raw native text with constrained Compose text on the live path.
6. Pause for share/lifecycle and stop auto-closing the summary.
7. Remove unused duplicate implementations once parity is verified.

**Exit criteria:** no known blank hero, wrong rank, unbounded text, ignored reduced-motion setting, or share-time advancement.

### Phase 2 — Centralize choreography (1–2 days)

1. Introduce `ReplayCardSpec`, `ReplayVisualSpec`, and `ReplayCardTimeline`.
2. Move all timing out of the enum and drawing functions.
3. Derive page duration from the last meaningful beat plus reading hold.
4. Define one palette and one coordinate system per card.
5. Make all animation poses functions of story time.
6. Keep haptics registered from those same beats, with stricter density limits.

**Exit criteria:** changing a reveal beat moves art, text, haptic, and readiness together; no orphaned timing constants.

### Phase 3 — Make frame time boring (2–4 days, including profiling)

1. Precompute seeded particles and static scene geometry.
2. Cache native objects only where native drawing remains justified.
3. Remove redundant full-screen backgrounds and unnecessary offscreen composition.
4. Preload/prefetch current and next images at bounded sizes.
5. Add quality tiers and reduced particle/blur paths.
6. Profile CPU, GPU, allocations, image decode, and thermal behavior.

**Exit criteria:** agreed P95 frame-time and long-frame budgets pass on the reference mid-range device, not only a flagship.

### Phase 4 — Professional art direction (2–4 days)

1. Give each card one dominant motion motif.
2. Standardize type scale, spacing, corner radii, stroke widths, and contrast.
3. Use short anticipation, decisive reveal, and calm settle.
4. Reduce simultaneous effects by at least half during review; add back only what improves comprehension.
5. Create one intentional reduced-motion composition per card.
6. Align final summary and sharing visuals.

**Exit criteria:** design review approves every card’s final still and its motion in real time and at 0.25× speed.

### Phase 5 — Regression protection and release (ongoing)

1. Run JVM tests for model, timeline, easing bounds, pause state, and formatting.
2. Run Compose tests for navigation, hold, lifecycle, controls, semantics, and reduced motion.
3. Run golden screenshots at deterministic timestamps on multiple sizes/font scales/locales.
4. Run macrobenchmark/frame-timing tests on physical devices.
5. Test offline, missing art, slow network, huge values, one-item lists, and maximum lists.
6. Only then remove feature flags/debug scaffolding and prepare release.

---

## 8. Test plan

### 8.1 Pure JVM tests

- Every `ReplayCardTimeline` satisfies its duration/readability contract.
- `window`, easing, and spring outputs remain finite and bounded where required.
- Reduced motion returns final counts and static decorative poses.
- `HapticBeats.strongestBetween` handles same-ms cues, skipped frames, pause/resume, and backward seeks intentionally.
- Ranking ties are deterministic; artist artwork fallback is present when expected.
- One, two, three, five, and very large item counts do not break geometry.
- Formatting works for locale, large numbers, RTL, and long strings.

### 8.2 Deterministic frame tests

Expose a debug/test entry point that accepts card, elapsed time, story fixture, viewport, and motion policy. Capture at minimum:

```text
0 ms
just before reveal
reveal frame
reveal + 120 ms
settled/readable frame
just before exit
reduced-motion settled frame
```

Assertions should cover both golden images and semantic state. Do not rely on screenshot tolerance to hide unstable random output.

### 8.3 Playback/instrumentation tests

- Tap left/right boundaries.
- Swipe below threshold, above threshold, fling, and cancellation at multiple densities.
- Hold freezes progress and all visual poses.
- Background/foreground resumes at the same position.
- Share sheet pauses and returns to the same card/time.
- Mute, close, and share never advance the story.
- Last card remains visible with actions.
- System animator disable produces the reduced experience.
- Screen reader sees one meaningful card description and usable buttons.

### 8.4 Fixture matrix

| Dimension | Cases |
|---|---|
| Data volume | 1 play, sparse year, normal year, very large history |
| Rank counts | 1, 2, 3, 4, 5 items |
| Artwork | all present, missing artist, missing album, slow, failed, offline |
| Text | short, long, unbroken, Arabic, Hindi, Japanese, emoji, mixed bidi |
| Numbers | 0, 999, 100000+, extreme but valid duration |
| Locale | US English, Turkish, Arabic, German, Hindi, 12/24-hour locales |
| Display | small phone, tall phone, tablet, font scale 1.0/1.3/2.0 |
| Motion | normal, app reduced, system animators disabled |
| Performance | low/mid device, flagship, cold cache, warm cache |

### 8.5 Performance verification

Use Macrobenchmark or an equivalent frame-timing workflow and record:

- P50/P95/P99 frame duration per card;
- long-frame count during reveal;
- allocations/GC during 10 seconds per heavy card;
- image decode/request completion relative to reveal;
- CPU/GPU utilization where available;
- temperature/thermal throttling after several full loops.

Store results with device model, Android version, build hash, and quality tier.

---

## 9. Concrete code-review rules for the next pull requests

Reject a Replay PR if it:

- adds another independent animation clock;
- adds timing directly to `ReplayYearSlide` or a draw loop;
- creates `Paint`, shaders, random particles, date formatters, or large lists per frame without measured justification;
- adds native text drawing for new copy;
- ignores `LocalReduceMotion` or the story motion policy;
- launches many unbounded image requests;
- adds continuous motion without a settled state;
- changes a visual beat without moving haptics/readiness with it;
- lacks a reduced-motion final pose and deterministic test timestamps;
- claims audio reactivity from sine waves;
- changes the live scene without updating the share/final-pose behavior;
- adds effects before frame-time evidence is available.

---

## 10. What “professional in 2026” should mean here

Not more glow, more particles, or more motion. Professional means:

- **Readable:** the story remains understandable at real playback speed.
- **Responsive:** touch, hold, seek, and share behave predictably.
- **Consistent:** one design system, one timeline, one palette, one source of truth.
- **Smooth:** verified frame pacing on ordinary hardware.
- **Inclusive:** reduced motion, semantics, localization, font scaling, and contrast are designed in.
- **Honest:** no fake audio analysis presented as real synchronization.
- **Exportable:** the shared card is as good as the in-app card.
- **Maintainable:** a future edit cannot silently animate only half a scene.

The strongest existing asset is the shared-clock concept. Preserve it. The biggest liability is the duplicate renderer and native drawing implementation that bypasses the safer Compose system. Fix that architecture first; the visual polish will then become much easier and cheaper.

---

## 11. First five commits to make

1. **`test: add deterministic Replay card fixtures and frame captures`**\
   Establish baseline coverage before changing visuals.

2. **`fix: restore a single Replay Compose renderer and correct artist assets`**\
   Remove ambiguity, fix artist fallback, crown, and rank 4/5 synchronization.

3. **`fix: honor reduced motion and constrain Replay typography`**\
   Replace unsafe native text on the live path and implement static accessible poses.

4. **`refactor: introduce Replay card timelines and playback pause reasons`**\
   Unify visual beats, haptics, page duration, hold, lifecycle, and sharing.

5. **`perf: precompute Replay scenes and preload bounded artwork`**\
   Profile before/after; only then begin the final art-direction pass.

Do not start with “make particles bigger.” Start with one renderer, correct data, deterministic frames, and a measurable performance budget.
