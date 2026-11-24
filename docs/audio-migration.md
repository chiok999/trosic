> **Historical proposal.** The migration it describes was completed: the native media3
> playback layer is live, the Dart UI is gone, and the sealed pre-decryption cache now lives in
> `android/app/src/main/java/app/trosic/SealedStreamCache.kt`.

# Audio migration: Dart playback → Kotlin media3

**Status:** approved, not started.
**Scope:** the playback layer only. The Flutter UI, the lyrics pipeline and the provider stack
are out of scope and must not change.
**Decision:** port the 8% of the app that is a platform island (2,937 lines of Java, one
localhost HTTP hop, and a Dart-owned media session) to a Kotlin `MediaSessionService`. Keep the
92% that is Dart UI (35,804 lines across 64 files).

---

## 1. Why, in numbers

| Fact | Number |
|---|---|
| Dart UI | 64 files, 35,804 lines |
| Native Java already in the app | 2,937 lines (`DownloadService` 971, `Deezer` 728, `MainActivity` 420, `StreamServer` 315, `DeezerDecryptor` 129, rest small) |
| Files that import `audio_service` | **8** |
| Files that import `just_audio` | **2** |
| Playback API the UI actually uses | ~28 members, all on `AudioPlayerHandler` |
| APK | 19.8 MB, 55 plugins |
| Where audio bytes come from today | `StreamServer` (nanohttpd) on `http://localhost:36958`, decrypting Deezer's stream in flight, played by `just_audio` → ExoPlayer |

The architecture already admits the real shape of the problem: the hard parts are **already
native**. What is wrong is the seam — a loopback HTTP server in a music player, a
Blowfish decryptor that lives on the wrong side of the boundary, and a media session owned by a
Dart plugin that is in maintenance mode.

What this migration buys, in order of user-visible value:

1. **No localhost hop.** One less copy, one less socket, no `Connection: close` stalls at track
   changes, accurate `Content-Length`/range handling, and seek that does not wait for a socket.
2. **A media session the OS owns.** `MediaSessionService` survives background killing the way
   the platform intends, without an engine kept warm for a Dart isolate.
3. **A real `MediaLibraryService`** for Android Auto and Cast later (P4) — not reachable from
   Flutter at any price.
4. **Two fewer life-support dependencies**, and ~2–3 MB off the APK.

## 2. What does not change

* Every screen, widget and animation. Zero UI diffs in P0–P5.
* `lib/lyrics/**` and `test/**` for lyrics: untouched. 100 tests stay as they are.
* Provider ranking, karaoke, share cards, settings: untouched.
* The signing keystore, release workflow and asset names: untouched.

## 3. Architecture

Today:

```
Flutter UI ──► AudioPlayerHandler (Dart, audio_service)
                   │  just_audio (ExoPlayer inside the plugin's AAR)
                   │        └─ HTTP GET http://localhost:36958/?id=…&token=…
                   ▼
              StreamServer.java (nanohttpd)
                   │ range mapping → Deezer CDN offsets
                   │ Blowfish/CBC decrypt of every 3rd 2048-byte chunk
                   ▼
                Deezer CDN
```

Target:

```
Flutter UI ──► PlaybackEngine (Dart interface) ──► Pigeon ──► PlaybackService (Kotlin)
                                                                 │ MediaSessionService
                                                                 │ ExoPlayer + DeezerDataSource
                                                                 ▼
                                                              Deezer CDN
```

`StreamServer`, `nanohttpd` and the localhost URL disappear in P2. `DeezerDecryptor`'s logic
moves into `DeezerDataSource`.

## 4. The Dart seam (frozen in P0, before any Kotlin)

New file `lib/playback/playback.dart`. The UI may talk to **nothing else** for playback; a
`grep` guard in CI enforces it after P5.

```dart
abstract class PlaybackEngine {
  Stream<PlayerSnapshot> get state;
  Stream<NowPlaying?> get nowPlaying;
  Stream<QueueSnapshot> get queue;
  Stream<List<double>> get visualizer;

  Future<void> play();
  Future<void> pause();
  Future<void> stop();
  Future<void> seek(Duration position);
  Future<void> skipToNext();
  Future<void> skipToPrevious();
  Future<void> skipToIndex(int index);

  Future<void> setQueue(List<TrackRef> tracks, {int initialIndex = 0});
  Future<void> addToQueue(List<TrackRef> tracks);
  Future<void> insertNext(List<TrackRef> tracks);
  Future<void> removeAt(int index);
  Future<void> move(int from, int to);
  Future<void> clearQueue();
  Future<void> setRepeat(RepeatMode mode);
  Future<void> setShuffle(bool enabled);

  Future<void> startVisualizer();
  Future<void> stopVisualizer();
  Future<void> openEqualizer();

  /// Anything the old handler exposed through `customAction`.
  Future<Map<String, dynamic>?> custom(String action, Map<String, dynamic> args);
}
```

Value types (`NowPlaying`, `PlayerSnapshot`, `QueueSnapshot`, `TrackRef`, `RepeatMode`) are
plain Dart classes with explicit `toMediaItem()`/`fromMediaItem()` adapters, so the eight files
that import `audio_service` today migrate mechanically in **P0.5** — no behaviour change, both
engines still alive.

Three details were settled while implementing P0:

* **`queueStream`, not `queue`.** `BaseAudioHandler` already owns a `queue` notifier and a
  member cannot shadow it, so the interface names that stream `queueStream`. Every other
  member is named exactly as sketched above.
* **Adapters live in `lib/playback/media_item_adapter.dart`.** `playback.dart` therefore
  imports no plugin at all, which is what the post-P5 grep guard wants to enforce. The adapter
  file is the only file that knows both sides, and P5 deletes it.
* **`custom()` returns null for an unknown action** instead of throwing, so a newer UI can
  never crash an older engine over an optional extra.

**Rules**

* `PlaybackEngine` has no ExoPlayer concepts in it: no `DataSource`, no buffered ranges beyond
  `PlayerSnapshot.buffered`, no plugin names.
* `lib/service/audio_service.dart` keeps working unchanged until P5; it simply implements
  `PlaybackEngine`.

## 5. Wire protocol (hand-written channels)

*Revised during P1: this is one method channel plus one event channel, not Pigeon.*

The original plan generated a `PlaybackHost` with Pigeon. That was dropped for two reasons:
the generator cannot run in every environment that has to build this app (it could not run in
the one this was written in), and committing generated code that nobody can regenerate on
demand means the Kotlin side silently drifts from the `.dart` source. The surface is ~20 small
methods and three event shapes, so the boilerplate is cheaper than the generator.

| | |
|---|---|
| `app.trosic/playback` | `MethodChannel` — commands, one map of arguments |
| `app.trosic/playback_events` | `EventChannel` — `state`, `nowPlaying`, `queue` maps |
| `PlaybackBridge.kt` | owns the `MediaController`, dispatches commands, emits events |
| `PlaybackMessages.kt` | the map ⇄ `MediaItem` codec, the only place that knows field names |
| `lib/playback/native_messages.dart` | the same codec in Dart, tested against the Kotlin shapes |
| `lib/playback/media3_engine.dart` | `PlaybackEngine` over the channels; not yet registered in DI |

Method calls are fire-and-forget `Future<void>` except where the UI needs an answer
(`getState`). The wire table is unchanged:

| Pigeon | Kotlin | Notes |
|---|---|---|
| `attach()` / `detach()` | bind `MediaController` | one client; `attach` is lazy |
| `stateChanged(PlayerStateMsg)` | `Player.Listener` → callback | position + playing + repeat + shuffle + buffered + error |
| `nowPlayingChanged(NowPlayingMsg?)` | `MediaMetadata` mapping | keeps `MediaItem` fields: id, title, artist, album, artUri, duration, extras |
| `queueChanged(QueueMsg)` | `MediaController.getQueue` | ids + current index, ordered |
| `play/pause/seek/skipTo…` | `MediaController` | trivial mapping |
| `setQueue(List<TrackMsg>)` | `mediaSession.setItems` | replaces the `ConcatenatingAudioSource` |
| `visualizer(List<double>)` | mic FFT in Kotlin | replaces the Dart `AudioHandler` visualizer stream |
| `openEqualizer()` | `AudioEffect` intent to the app's EQ screen | the EQ UI stays in Flutter |

Track payload is **the same map the app already builds** (`MediaItem.extras` with
`thumb`, `streamTrackId`, `token`, `md5origin`, `mediaVersion`, `offlinePath`, `isEpisode`), so
`lib/utils/mediaitem_converter.dart` remains the single place that knows the shape.

## 6. Phases

Each phase is one PR, green CI, one sideloadable APK, and a rollback that does not need a revert.

| Phase | Deliverable | Size | Rollback |
|---|---|---|---|
| **P0** | `PlaybackEngine` + value types; `AudioPlayerHandler` implements it; UI migrated to the interface | 2 days | n/a (no behaviour change) |
| **P1** | Kotlin `PlaybackService` (media3 `MediaSessionService` + ExoPlayer), Pigeon host, plain-HTTP playback only, **behind a hidden flag** | 3–5 days | flag |
| **P2** | `DeezerDataSource` (decrypt + range mapping), StreamServer/nanohttpd deleted, quality fallback moved to Kotlin | 1–2 weeks | flag |
| **P3** | Queue/download parity: offline files, prefetch, `DownloadService` hand-off, scrobbling hooks, listen logging | 1–2 weeks | flag |
| **P4** | System surfaces: `MediaLibraryService` (Android Auto), QS tile, notification polish | 1–2 weeks | — |
| **P5** | Delete `just_audio`, `audio_service`, the old handler; flag removed | 2–3 days | revert |

**The flag.** `settings.nativePlayback`, default **off**, reachable by long-pressing the version
row in Settings → About (no visible switch for normal users). Both engines ship in P1–P4; the
flag is removed in P5.

### Phase exit criteria

* **P0** — no behaviour change; `flutter test test/` 100/100; app runs identically on the Dart
  engine; `grep -r "package:audio_service" lib/ui` returns only adapter imports.
* **P1** — with the flag on: a locally served plain file plays, pauses, seeks, skips, and
  survives 10 minutes in the background with the screen off; with the flag off, nothing differs
  from 1.4.1.
* **P2** — a real Deezer track plays from start to finish, seek to 90% is immediate (<400 ms),
  track change has no audible gap on album mixes, no `localhost` socket is opened, and
  `StreamServer` no longer exists in the tree.
* **P3** — an offline download plays with the network off; a queue built from an album, a
  playlist and a mix all behave; scrobbles still land.
* **P4** — Android Auto shows the queue and can skip from the car; the notification has art,
  seek and correct actions.
* **P5** — APK shrinks by ≥2 MB; `just_audio`/`audio_service` gone from `pubspec.yaml`; all
  device checks from P1–P4 pass on the default engine.

## 7. The decrypting `DataSource` (P2, the real work)

What the Java does today, transcribed from `DeezerDecryptor.java` and `StreamServer.java`:

* Key (`DeezerDecryptor.getKey`): hex `md5(trackId)`; for `i` in 0..15 the key byte is
  `hex[i] ^ hex[i + 16] ^ secret[i]` with the 16-character secret `g4el58wc0zvf9na1`.
* Because the key is XOR-mixed with hex digits, it is a Blowfish key of 16 bytes — not a hash
  of the track, so it must be derived exactly, not hashed again.
* Cipher: `Blowfish/CBC/NoPadding`, IV `{0,1,2,3,4,5,6,7}`.
* Stream layout: 2048-byte chunks; **every third chunk (`index % 3 == 0`) is encrypted**, the
  other two are plaintext.
* Range mapping: a requested byte range is rounded down to a `6144`-byte boundary
  (3 × 2048), the Deezer request is made from that boundary, and the unaligned prefix is
  discarded before handing bytes to the decoder.
* Quality fallback: if the CDN answers 403/404 (track not available at that quality), the next
  quality is tried — today this lives in `_getTrackUrl`/`StreamServer`.

Target shape:

```kotlin
class DeezerDataSource(
    private val track: TrackSpec,          // id, token, md5origin, mediaVersion, quality ladder
    private val upstream: Call.Factory,    // OkHttp (or HttpDataSource)
) : BaseDataSource(/* isNetwork = */ true) {
    override fun open(dataSpec: DataSpec): Long   // opens at a 6144 boundary, skips the prefix
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int
    override fun close()
}
```

Constraints that have burned other implementations:

1. **Chunk-aligned seeks.** `open()` must never start mid-block; keep `blockStart` and a
   `skipInside` counter.
2. **The CBC state per chunk.** Each encrypted chunk is decrypted independently with the same
   IV; do not carry the cipher across chunks.
3. **Short reads at the tail.** The final chunk may be shorter than 2048 and must be passed
   through untouched.
4. **`Content-Length` for seek.** Report the full track length so ExoPlayer's seek bar is
   honest; the existing `StreamServer` already learns it from the CDN response.
5. **The FLAC extension.** `libs/extension-flac.aar` stays registered; the old-Android decoder
   path must not regress.

## 8. Tests

**JVM unit tests** (`android/app/src/test/…`, run in CI with `./gradlew :app:testDebugUnitTest`)
cover the parts I can actually verify without a device:

* `DeezerKeyTest` — known trackId → known key bytes.
* `DecryptorTest` — a captured 6144-byte block: chunk 0 decrypted, chunks 1–2 unchanged,
  tail-short block passthrough, and an all-plain block.
* `RangeMathTest` — request 5000..9000 → CDN 0..9000 with a 5000-byte discard; exact
  boundaries; open-ended ranges; range beyond EOF.
* `QualityLadderTest` — 403 at FLAC → next quality tried exactly once; all fail → error mapped.

**Flutter tests** stay at 100 and must stay green; `lyrics_style_test` and friends are the
regression net for the UI they do not touch.

**Device matrix — you run this, per phase** (about 10 minutes):

| # | Check | P1 | P2 | P3 | P4 |
|---|---|---|---|---|---|
| 1 | Play a track to the end; no silence at the start | ✓ | ✓ | ✓ | ✓ |
| 2 | Seek to 90%, to 10%, then scrub backwards | ✓ | ✓ | ✓ | ✓ |
| 3 | Skip next/previous rapidly 10 times | ✓ | ✓ | ✓ | ✓ |
| 4 | Play an album straight through — gapless between tracks | | ✓ | ✓ | ✓ |
| 5 | Background 10 min, screen off, then unlock and pause | ✓ | ✓ | ✓ | ✓ |
| 6 | Bluetooth headset: play, disconnect, reconnect | | ✓ | ✓ | ✓ |
| 7 | Incoming call: ducks, pauses, resumes | | ✓ | ✓ | ✓ |
| 8 | Offline download, then airplane mode | | | ✓ | ✓ |
| 9 | Scrobble (Last.fm) and Deezer listen logging | | | ✓ | ✓ |
| 10 | Android Auto: queue visible, skip from head unit | | | | ✓ |
| 11 | Lyric sync stays in step over 5 minutes | ✓ | ✓ | ✓ | ✓ |
| 12 | Battery: 30 min playback, compare %/h with the Dart engine | | ✓ | ✓ | |

Anything that fails a row stops the phase; the flag goes back to off and we fix before moving.

## 9. CI changes

1. **Gradle unit tests** — a new step `./gradlew :app:testDebugUnitTest` before the APK build,
   with the failing test name surfaced as an annotation (same trick as the Flutter step).
2. **16 KB page alignment** — the Play requirement for Android 15+ targets. Verify, do not
   assume: `zipalign -c -P 16 -v 4 app-release.apk` plus an ELF `p_align` check on
   `libflutter.so`, `libapp.so` and the FLAC extension. Add now; it is a one-line step.
3. **Import guard** after P5 — fail the build if `lib/ui/` imports `just_audio` or
   `audio_service` again.

## 10. Risks

| Risk | Severity | Mitigation |
|---|---|---|
| ExoPlayer version clash between media3 (explicit) and the copy inside `just_audio`'s AAR | high | P1 pins `androidx.media3:*` explicitly and excludes the transitive copy; both engines ship until P5, so the clash must be solved in P1, not discovered in P5 |
| Audio bugs I cannot hear (silence, drift, one-channel) | high | your device matrix; JVM tests for the maths; the flag |
| Kotlin compile errors cost 5–15 min per CI round | medium | small PRs, one concern per PR, `./gradlew` compile step added to CI |
| Deezer changes the chunk scheme | medium | the scheme is 8 years old and shared by every client; a single `DecryptorTest` fixture tells us immediately |
| Downloads (`DownloadService`, 971 lines) coupled to the old stream URL | medium | P3 owns it; until then the download path keeps using the Java decryptor, which stays until P3 |
| Scrobbling/listen logging runs in the Dart handler and dies in P5 | medium | P3 moves those hooks to Kotlin callbacks before P5 removes the Dart handler |
| Visualizer (mic FFT) moves from Dart to Kotlin | low | trivial to port; the UI keeps consuming `Stream<List<double>>` |
| Battery regresses because two engines exist during P1–P4 | low | only one engine runs at a time; the flag decides at startup |

## 11. Out of scope, deliberately

* **Compose UI rewrite.** 35,804 lines, 3–6 months, all UI verified only by screenshots. Not
  worth it while the platform island is the actual problem. Revisit only if Android Auto/Cast
  becomes a launch requirement, we get <10 MB as a hard goal, or iOS is ruled out and a second
  Android engineer joins.
* Lyrics providers, ranking, karaoke, share cards: untouched.
* A design system or theme rewrite.

## 12. Sequence and gates

```
P0 seam ──► P1 engine behind flag ──► P2 decrypting DataSource ──► P3 parity ──► P4 systems ──► P5 delete
  2 d            3–5 d                    1–2 w                    1–2 w          1–2 w         2–3 d
```

Gate rules:

* No phase starts until the previous phase's **device matrix rows pass with the flag on**.
* Every phase ships as a version bump; the flag stays off in the release until its exit criteria
  are met, then flips default in the *next* release — so a bad build is one update away from a
  rollback, not one hotfix away from a disaster.
* If P2 slips past three weeks, we stop and reassess: the fallback is to keep the localhost
  server and only take P1/P3/P4 (session + systems), which is still worth most of the value.
