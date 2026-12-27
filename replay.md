# Replay 26: implementation and verification notes

This document describes the current Android Replay path. The older Python-renderer audit has been retired: `ReplayYearPythonVisuals.kt` is not part of this renderer.

## Current architecture

- `ui/ReplayYearModel.kt` builds the annual summary from locally stored playback sessions. `ui/Replay26Adapter.kt` adapts it into `replay26/data/ReplayData.kt` and fetches a capped set of cover images concurrently.
- `replay26/scenes/Timeline.kt` drives the deterministic OpenGL film. The genre chapter is removed when there is no genre data. `Replay26PlayerScreen.kt` hosts playback controls and accessibility narration; `ShareExport.kt` renders portrait, square-summary, and selected-scene PNGs.
- `playback/PlaybackServiceReplay.kt` listens to Media3 transitions and playback state. `ReplayRecorder.kt` measures active playback intervals, qualifies a session once, and emits version-2 snapshots. `TrosicPreviewStore.kt` upserts checkpoints by session ID in a profile-scoped JSONL history file. Deezer history is scoped to account/profile; local playback uses the separate `local-device` scope.
- The annual Replay needs at least one current-year record. The former 30-record / 7-day gate is removed. The pill is still seasonal: December shows the current year and January the preceding year.
- Turning off “Save listening history” prevents new Replay records and does not delete existing records. Existing unscoped history remains intentionally unmigrated because it has no reliable owner.
- User-facing Replay copy is loaded from Android string resources and passed into the film model. Only the default English resource set is supplied in this checkout; no additional translated locale files were present to target.
- `ReplayCues.kt` is the shared timing sheet for scene cuts, wipes, haptics, and the bundled-soundtrack generator. The generator reads cue constants from that file.

## Source review checklist

“Source confirmed” describes implementation/tests in the repository. It does not mean the app was run on a device.

| Item | Current source status |
|---|---|
| One-play eligibility and season | **Implemented.** One valid listen can create the story; December/January window remains. Unit test covers one listen on one day. |
| Qualifying play recording | **Implemented.** Only active playback time accrues; a play qualifies after half the track or 30 seconds, whichever is less (unknown duration: 30 seconds). |
| History save, scope, and upsert | **Implemented and instrumented-test source exists.** Disabled history does not add records; Deezer and `local-device` histories are separate; version-2 checkpoints upsert by session ID. |
| Local-only Replay presentation | **Fixed.** Opening the annual story is no longer blocked by local-only, offline, or signed-out flags; the local-device history scope is preserved. |
| Data and scene choreography | **Implemented.** Real recorded totals and available cover art feed the film. The empty-genre chapter and its haptic/wipe cues are omitted when genres are absent. A unit test checks the reduced timeline, haptics, and active wipe cues. |
| Copy and accessibility | **Implemented at source level.** Film, settings, range-page, error, and accessibility copy uses resources, including the Replay home-pill label; scene names are localized through the same resource set. Additional locale translations still need translation files. |
| Reduced motion and haptics | **Implemented at source level.** Reduced motion uses settled poses/fades and disables punch/wipes; haptics have their own setting and follow the cue sheet. Device behavior is not verified. |
| Export | **Implemented.** Portrait summary, 1080 × 1080 square summary (share and save), and the selected film scene (share) are supported. Instrumentation-test source checks dimensions and visible pixels. |
| Render hot path | **Improved in source.** Text paint, image shader, matrix, and rectangle objects are reused. The per-frame CRC32 fingerprint over the whole overlay was removed (hashing cost more than the upload it saved; the overlay now uploads directly). Shadows use 4 hardware-filtered compare taps instead of a 3x3 loop and are skipped for fully emissive tiles; the post pass takes a single sample when there is no RGB split. Live playback renders at most 900 px wide (720 px on low-RAM devices; exports stay 1080 px), `Assets` is cached per `FilmView` across surface recreations, and a size change that does not alter the capped render width no longer restarts the render loop. The player clock advances by real elapsed time (capped at 5 s) instead of discarding frames over 250 ms, which previously froze the film below ~4 fps. The render loop keeps its Choreographer chain alive until the first frame marks the clock ready (ready flips via a runnable posted after that paint, so gating on running alone froze the picture on frame 1 while the clock advanced invisibly), and the screen pokes `requestFrame()` on every clock transition via `snapshotFlow`, since `AndroidView.update` is skipped when its lambdas are unchanged and tap handlers never poked the loop. Remaining animation allocations and frame-time impact still need profiling. |
| Soundtrack | **Runtime synthesis removed.** A 72-second PCM WAV is bundled in assets; `Soundtrack.kt` copies it to cache. `tools/generate_replay26_soundtrack.py` can regenerate it from the Kotlin cue sheet (requires NumPy). |
| Match-cut/cue consistency | **Improved and source-tested.** Scene transitions use named cue constants; a test checks wipe times against cut scenes. No visual/audio timing was profiled on hardware. |

## Verification still required

No Android unit/instrumentation tests, lint, or APK build could be run here: `./gradlew :app:testDebugUnitTest` stops because this workspace has no Java runtime (`java` is unavailable and `JAVA_HOME` is unset). No phone or emulator run was performed. In particular, screen-off playback, pause/resume, repeat-one, audio focus/ducking, TalkBack, large-font behavior, reduced motion, real Deezer metadata/artwork, portrait/square export quality, and low-end frame time/memory still need device verification.

The repository contains source for Replay unit tests and instrumentation tests, including `ReplayHistoryStoreTest.kt` and `ReplayExportTest.kt`. The export instrumentation tests now cover portrait, square, and selected-scene images; the store test covers session upsert and local/account separation. These are not reported as passing because they could not be run here.

Before release, run the Android unit and instrumentation suites, lint, and debug/release builds in a Java-equipped environment; exercise the cases above on a phone and profile frame time and memory on lower-end hardware. Source inspection cannot establish which Replay implementation was in a previously installed release.
