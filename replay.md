# Replay 26: implementation and verification notes

This document describes the current Android Replay path. The older Python-renderer audit has been retired: `ReplayYearPythonVisuals.kt` is not part of this renderer.

## Current architecture

- `ui/ReplayYearModel.kt` builds the annual summary from locally stored playback sessions. `ui/Replay26Adapter.kt` adapts it into `replay26/data/ReplayData.kt` and fetches a capped set of cover images concurrently.
- `replay26/scenes/Timeline.kt` drives the 12-scene, deterministic OpenGL film. `Replay26PlayerScreen.kt` hosts playback controls and accessibility narration; `ShareExport.kt` renders the 1080 × 1920 summary PNG off-screen.
- `playback/PlaybackServiceReplay.kt` listens to Media3 transitions and playback state. `ReplayRecorder.kt` measures active playback intervals, qualifies a session once, and emits version-2 snapshots. `TrosicPreviewStore.kt` upserts checkpoints by session ID in a profile-scoped JSONL history file.
- Turning off “Save listening history” prevents new Replay records and does not delete existing records. Existing unscoped history remains intentionally unmigrated because it has no reliable owner.

## Source-level safeguards added

- Replay scenes use real daily and monthly totals and real album/artist/song artwork where available; the top-song cover remains hidden until its reveal cue.
- Annual Replay is withheld until there are at least 30 records across at least 7 listening days. January keeps the preceding year's Replay available.
- Reduced-motion mode presents settled scene poses with short fades instead of camera movement, particle bursts, and wipes. Haptics remain governed by their separate setting.
- Playback recording accumulates only while Media3 reports active playback, supports pause/resume and repeat sessions, stores checkpoints, and resolves available track and album metadata asynchronously.
- Export pixel, store-upsert, recorder, model, adapter, and song-reveal tests are present in source.

## Verification still required

No device or emulator run has verified screen-off playback, pause/resume, repeat-one, audio focus/ducking, TalkBack, large-font behavior, reduced motion, or real Deezer metadata/artwork. The current workspace has no Java runtime (`java` is not installed and `JAVA_HOME` is unset), so Gradle tests, lint, and APK builds could not be run here. Do not treat source edits as device or build verification.

Before release, run the Android unit and instrumentation suites, lint and debug/release builds in a Java-equipped environment; exercise the cases above on a phone and profile frame time and memory on lower-end hardware. Known audit items still open include full string-resource localization, a dynamic timeline that omits an empty genre scene, square export and scene-specific sharing, cached text-layer uploads/per-frame allocation work, replacing the runtime soundtrack synthesis with an encoded asset, and the broader match-cut/cue-sheet animation polish. The recent lower-MSAA, 9-tap shadow, low-RAM texture, and idle-render changes are source-level mitigations, not profiled results.
