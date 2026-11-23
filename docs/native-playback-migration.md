# Trosic → native Android: the plan we are executing

This document is authoritative. It supersedes `docs/audio-migration.md` (the earlier
"Stage A only, keep the Flutter UI" plan), which is kept only for its notes on the Dart seam
and the 16 KB work.

Every number in the facts section was measured in this repo, not estimated.

## 1. What the repo actually contains

| | |
|---|---|
| Dart | 36,774 lines in `lib/`, of which 11,176 are `languages/crowdin.dart` → **25,598 lines of real Dart** |
| Biggest Dart files | settings_screen 1952, library 1373, definitions 1337, details_screens 1288, player_screen 1200, blowfish 1170, audio_service 1106, search 1018 |
| Java/Kotlin today | `Deezer` (728), `DownloadService` (971), `MainActivity` (420), `StreamServer` (315), `DeezerDecryptor` (129), `DownloadsDatabase`, `ChangeIconPlugin`, `Download`, `DownloadLog` + `playback/*.kt` |
| Tests | 127 Flutter tests in 10 files; 16 KB native-lib CI check; release APKs published per tag |
| Playback | Dart `AudioPlayerHandler` + just_audio, `StreamServer` on `localhost:36958` decrypting in-flight, media3 service already built but inert |
| Storage | `sqflite` + JSON files (`settings.json`, saved queue) + Java `DownloadsDatabase` (SQLite). **No Hive.** |

Two corrections to the earlier plan document, both verified:

* `lib/utils/blowfish.dart` (1170 lines) has **no importers** — dead code. The live crypto is
  Java: `DeezerDecryptor` + `Deezer.generateTrackUrl`.
* `startVisualizer()`'s body is commented out upstream, so the visualiser emits nothing
  today. Parity for it means silence, not a working FFT.

## 2. Strategy: build the native app *inside* this repository, in place

The alternative — a standalone greenfield project — cannot satisfy "shippable after every PR"
or "device-test the engine each phase", because for months there is nothing to ship. So:

* Kotlin core modules are Gradle modules of `android/` and compile into **the same APK** the
  Flutter UI ships in. Each one is released and device-tested on its own.
* The Flutter UI talks to them through the hand-written channels in `lib/playback/`
  (`app.trosic/playback`, `app.trosic/playback_events`).
* Compose arrives module by module behind flags; Flutter is deleted only at the end, after
  parity tests exist for lyrics.

This keeps `applicationId app.trosic`, the existing signing key, the 16 KB guard and the
release pipeline. No second app ID, no cutover cliff, no lost months of shippability.

## 3. Deviations from the review plan, and why

| Plan | Decision | Why |
|---|---|---|
| Pigeon bridge | hand-written method + event channels | Codegen cannot run in every environment that builds this app; committed generated code nobody can regenerate drifts silently. Surface is ~20 small methods. |
| `minSdk 24` | **26** (already) | Removes the pre-O notification/FGS branches from the support matrix; media3 only needs 21. |
| Multi-module with `build-logic` convention plugins + Hilt from day one | started with `:core:*` only | Each extra module and DI framework costs build time and CI round trips before it earns anything. Add when the pain is real. |
| Lyrics "1.5 weeks" | treated as the largest risk | 13 files, 6 providers, 3 parsers, ranking, karaoke, share card, plus tests. Ported last, with parity tests first. |
| Greenfield repo | in-place modules | keeps every PR shippable (see §2) |

## 4. Phases and status

| Phase | Scope | Status |
|---|---|---|
| **P0** | Dart seam frozen, unused deps removed, 16 KB check in CI, surface inventory | **done** (`docs/playback-surface.md`) |
| **P1** | media3 `MediaSessionService` + ExoPlayer, channel bridge, `engine = Dart \| Native` flag | service + bridge merged and inert; flag pending |
| **P1.5** | `:core:crypto` — key derivation, chunk decryption, URL signing, with golden vectors | **done** (this PR) |
| **P2** | decrypting `DataSource` in Kotlin; delete `StreamServer`/nanohttpd | next |
| **P3** | queue/download parity, `DownloadsDatabase` → Room, WorkManager, lyrics models unified | |
| **P4** | `MediaLibraryService` (Android Auto), QS tile, widget | |
| **P5** | Compose screens behind flags, foundations first, lyrics last after parity tests | |
| **P6** | delete Flutter, Pigeon leftovers, just_audio, audio_service; R8, shrinking, ABI splits, Baseline Profiles | |

## 5. How crypto is verified (the P1.5 exit criteria)

There is no JDK, no emulator and no live Deezer in the environment that writes this code, so
the Kotlin is held to golden vectors produced **independently of it**:

1. `tools/gen_crypto_fixtures.py` derives keys with `hashlib` (MD5) and decrypts with
   OpenSSL's legacy Blowfish provider.
2. OpenSSL was itself validated two ways: it passes the classic zero-key Blowfish
   known-answer vector (`0000000000000000 → 4EF997456198DD78`), and it agrees byte-for-byte
   with a from-scratch Blowfish built on the S-boxes in `lib/utils/blowfish.dart`.
3. `:core:crypto` is tested against those vectors in CI (`./gradlew :core:crypto:testDebugUnitTest`).

Known caveat, recorded because it cost time: OpenSSL pads Blowfish keys shorter than 16 bytes,
so 8-byte published vectors do not reproduce. Deezer keys are always 16 bytes and the
generator asserts it.

Still required before P2 ships: run the review's `Gen.java` against the **real**
`DeezerDecryptor.getKey/decryptChunk/decryptFile` and `Deezer.generateTrackUrl` and diff it
with `fixtures.properties`. Golden vectors generated from a *copy* of the algorithm prove the
copy, not the app.

## 6. Not verifiable here (device only)

Audio feel, silence at track start, seek accuracy, gapless, Bluetooth handoff, headphone
unplug, audio focus, background kill/resume, battery, Android Auto. CI proves compilation,
unit logic and packaging only.

## 7. Definition of done

Native-only APK, feature parity, lyrics ranking and timing at parity with fixtures, Android
Auto working, and reported baseline-vs-final memory, cold start and APK size per ABI.
