# Trosic → native Android: migration record

> **Historical plan and implementation record.** The native migration is complete: the current app
> is Kotlin/Compose with Media3, and the Flutter UI is no longer shipped. The phase table and
> implementation notes below describe the migration at their recorded baselines; they are not a
> live task list. For current features, omissions, and verification limits, see
> [`docs/current-state.md`](current-state.md).

This document supersedes `docs/audio-migration.md` as a record of the migration that actually
shipped. The earlier proposal is retained for its notes on the Dart seam and 16 KB work.


## 1. What the repo actually contains

| | |
|---|---|
| Dart | 36,774 lines in `lib/`, of which 11,176 are `languages/crowdin.dart` → **25,598 lines of real Dart** |
| Biggest Dart files | settings_screen 1952, library 1373, definitions 1337, details_screens 1288, player_screen 1200, blowfish 1170, audio_service 1106, search 1018 |
| Java/Kotlin today | `Deezer` (728), `DownloadService` (971), `MainActivity` (420), `StreamServer` (315), `DeezerDecryptor` (129), `DownloadsDatabase`, `ChangeIconPlugin`, `Download`, `DownloadLog` + `playback/*.kt` |
| Kotlin core modules | `:core:crypto` (191), `:core:stream` (301), `:core:deezer` (1,662 — gateway client, models, ARL login) |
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
| **P1.5** | `:core:crypto` — key derivation, chunk decryption, URL signing, with golden vectors | **done** (PR #35) |
| **P2** | decrypting `DataSource` in Kotlin, `:core:stream` range/chunk arithmetic | **done, inert** (PR #36) |
| **P2.5** | ARL primes the native resolver, debug probe plays a real track through media3 | **done** (this PR) — evidence gathering, not a cutover |
| **P3** | player port (`PlayerPort`), then a media3 implementation of it behind a setting | **port done** (this PR) — `JustAudioPlayerPort` keeps behaviour identical |
| **P3.5** | flip to the media3 port, Dart stops calling `startServer`, delete `StreamServer` + nanohttpd, `getStreamInfo` replaced | **done** (this PR) — the first audible change; media3 is the only engine |
| **P4** | queue/download parity, `DownloadsDatabase` → Room, WorkManager, lyrics models unified | **Apple Music/Binimum + TTML done** (§5i–§5k, 101 lyrics tests) **and the queue survives a restart** (§5l): `playback.json` and the quality settings are shared with the Dart, not duplicated. Musixmatch, Room and WorkManager still to do |
| **P4a** | `:core:deezer` — the gateway client, the models and the ARL login in Kotlin | **done** (this PR) — the data half P5 needs; nothing in the Flutter app calls it yet |
| **P4.5** | `MediaLibraryService` (Android Auto), QS tile, widget | **Auto** (this PR) — `PlaybackService` is a media library: favourites, playlists, albums and artists, browsable and playable from a head unit. QS tile and widget still to do |
| **P5** | Compose screens behind flags, foundations first, lyrics last after parity tests | Native sign-in, browse, player and lyrics are reached from `MainActivity`. The Settings page is now reachable from Home and covers account, Wi-Fi/mobile quality, theme, app updates and About; broader settings parity remains open. |
| **P6** | delete Flutter, Pigeon leftovers, just_audio, audio_service; R8, shrinking, ABI splits, Baseline Profiles | **done** (this PR) — see §5m. Flutter deleted, R8 on, ABI splits and Baseline Profiles deliberately skipped |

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

Still required before P3 ships: run the review's `Gen.java` against the **real**
`DeezerDecryptor.getKey/decryptChunk/decryptFile` and `Deezer.generateTrackUrl` and diff it
with `fixtures.properties`. Golden vectors generated from a *copy* of the algorithm prove the
copy, not the app.

## 5b. How the streaming path is verified (the P2 exit criteria)

`StreamServer` was 315 lines of HTTP proxy whose delicate part was arithmetic: which 2048-byte
chunk a seek lands in, whether that chunk is one of the encrypted ones, and how many bytes of it
belong to before the requested position. That arithmetic is now `:core:stream`
(`ChunkAlignment`, `ChunkedDecryptingStream`) with JVM tests that read from offsets on both
sides of a chunk boundary (0, 1, 2047, 2048, 2049, 4095, 4096, 4097, 5000, and two that land in
the middle of an encrypted chunk), with buffer sizes from 1 byte to 4096 and short upstream
reads of 61 bytes, comparing against the original plaintext - plus a negative test that shows a
wrong chunk index produces wrong bytes.

What is *not* proven: that a real CDN range response behaves like a byte array (HTTP 206,
redirects, 403 on an expired URL), and that ExoPlayer seeks the way the tests assume. Those are
device facts.

## 5d. Why the engine swap needs a port first

`AudioPlayerHandler` called just_audio's `AudioPlayer` directly from 57 places. Swapping the
engine without that seam means rewriting the handler's queue bookkeeping, event plumbing and
completion handling in the same commit that changes what produces audio - one PR, two failure
modes, no way to bisect a silent app.

`lib/playback/player_port.dart` is that seam: 30 members, exactly what the handler uses.
`JustAudioPlayerPort` delegates each one, so behaviour is unchanged and CI verifies the
extraction by compiling the whole app against it. The media3 implementation is then a new file,
and the swap is the two `_player = ...` lines in `_startSession`.

Three semantic gaps found while starting the media3 port, all real:

1. **The playlist is live-bound in just_audio.** The handler edits its `ConcatenatingAudioSource`
   in place in eight places and expects the player to follow. media3's queue is a snapshot, not
   a component, so `PlayerPort.playlistChanged()` exists and the media3 port will re-set the
   queue preserving index and position.
2. **Shuffle order is not exposed by media3.** just_audio publishes `shuffleIndices`; media3
   keeps its order internal. The port will report an identity order and let media3 do the
   shuffling, which changes one thing a user can see: the queue sheet will list queue order
   rather than playback order while shuffled.
3. **`ProcessingState.error` does not exist.** just_audio reports errors on
   `playbackEventStream`; the port will do the same from `PlayerSnapshot.error`.

## 5c. The debug probe (how P2.5 is verified)

Settings → **Native playback probe** (debug builds only) plays the track currently in the queue
through the media3 engine, using a real `trosic-stream://` URI, and prints a timestamped report:

1. `resolver: state=ready` — the ARL primed an authorized client. A `failed` line means the
   authorization, not the player, is the problem.
2. Phase transitions with positions. `audio is flowing: 2100ms decoded` is the pass condition:
   decrypted bytes reached the decoder. It says nothing about what they sounded like.
3. Seeks to 50% and 90% with `advanced=` and `near=`, which is where the chunk arithmetic in
   `:core:stream` either holds or produces noise.

It pauses the normal player first, plays several seconds of real audio, and is not reachable in
release builds.

## 5f. P3.5: the cutover, and the three things it nearly broke

Deleting a 315-line HTTP proxy is the easy part. What the cutover actually had to answer:

**1. The ARL handover lived inside `startServer`.** `MainActivity` both started the proxy and
called `DeezerStreaming.prime(arl)`; Dart's one call did both. The method is now
`primeResolver`, which only authorizes the native resolver. Nothing else about the handover
changed.

**2. The equalizer would have gone silent.** `AudioPlayerHandler` attaches
`equalizer_flutter` to whatever comes out of `androidAudioSessionIdStream`, and
`Media3PlayerPort` answered that with `Stream.empty()` - a documented gap, and a real
regression the moment just_audio stopped being the fallback. `MediaController` does not expose
the session id, so the service now answers it as a **custom session command**
(`app.trosic.audioSessionId`, advertised in `onConnect`, handled in `onCustomCommand`), the
bridge turns it into an `audioSessionId` method call, and the port emits it on the stream when
it changes. `AudioTrack` allocates the id on first output, so the port asks on every state
change until it gets a non-zero answer. `test/native_port_test.dart` covers the Dart half,
including "a repeated id is not re-emitted", because the handler re-opens the equalizer on
every value it receives.

**3. The quality chip's data source disappeared with the proxy.** `StreamServer` recorded
format and size per track because every byte went through it. `StreamInfoLog` replaces it:
`DeezerDataSource` records on open, using `upstreamPosition + sourceLength` - the same
arithmetic the proxy used, and correct for a seek as well as for track start - and the format
comes from the quality the resolver actually *served*, not the one the setting asked for.
Downloaded tracks never reach a `DataSource` at all, so that answer is read off the file, with
the format sniffed from the `fLaC` magic bytes exactly as the proxy did. The chip's 200 ms
retry is now bounded, because a track that never plays would otherwise poll forever.

Also removed, both obsolete rather than merely unused: the `nativePlayback` setting (there is
no other engine to fall back to) and `ignoreInterruptions` (media3 sets `handleAudioFocus` and
`setHandleAudioBecomingNoisy` itself, so the choice is no longer ours to offer). A stored value
for either key is ignored.

What CI proves and what it does not: compilation, the Dart test suite including the new port
tests, and packaging. It does **not** prove audio. Seek behaviour, gaplessness, the equalizer
actually attaching, and the notification surviving a background kill are device facts, and this
is the first phase where a mistake is audible rather than visible.

## 5e. The native data layer (`:core:deezer`, P4a)

P5 cannot start with a screen: a Compose screen is the last thing to write, because it needs
something in Kotlin to ask for data. `lib/api/deezer.dart` (601 lines) and
`lib/api/definitions.dart` (1337 lines) are that something, and they are now
`android/core/deezer/` — 1,662 lines of Kotlin, 48 JVM tests.

| Kotlin | Dart it replaces |
|---|---|
| `DeezerApi` | `DeezerAPI` — gw-light, the public API, the pipe GraphQL endpoint, the CSRF refresh, the single-flight `authorize()`, link parsing |
| `DeezerLogin` | `DeezerLogin.getArlByEmailAndPassword` — the three-hop ARL exchange and its cookie chain |
| `Models.kt`, `Home.kt` | `Track`, `Album`, `Artist`, `Playlist`, `SearchResults`, `Show`, `ShowEpisode`, `SmartTrackList`, `HomePage` and friends |
| `Http`, `Json`, `CookieJar` | `package:http`, Dart's `dynamic` map access, `lib/utils/cookie_manager.dart` |

Design points that are worth knowing before reading the code:

* **`Http` is an interface with one `HttpURLConnection` implementation.** That is what makes
  the client testable on the JVM at all — the tests hand it a `FakeHttp` and assert on the URL,
  headers and body that went out, which is the half of this client that fails silently. Swapping
  in OkHttp later is one file.
* **Nothing throws on a missing field.** The Dart read `json['SNG_TITLE']` into a non-nullable
  `String`, so a key Deezer omitted was a `TypeError` in the middle of building a list. Here
  every read goes through `optString`/`optInt`/`objects`, which treat JSON null and absent the
  same way and return null.
* **`playbackDetails` is a typed `StreamSource`**, not a `List<String>` whose index 0 is the md5
  origin, 1 the media version and 2 the token. Those indices were read in four places in Dart.
  `Track.deezerStreamUri(quality)` is the only place that builds a playback URI, and it uses
  `:core:stream`'s `DeezerStreamUri`, including the fallback rule from
  `AudioPlayerHandler._getTrackUrl` (when Deezer offers a fallback, its id and its tokens are
  what get played).
* **Durations are `Int` seconds**, not `Duration`. Same number, and it is what a media3
  `MediaItem` takes.
* **No serialisation yet.** `toJson`/`toSQL` twins would be a second thing to keep in step with
  `sqflite` and the JSON files while the storage port has not happened.

Deliberate behaviour changes, all of them fixes:

| Was | Now |
|---|---|
| `callGwApi` recursed on `VALID_TOKEN_REQUIRED` | one refresh and one retry, then the error is handed back — a token Deezer keeps rejecting was an infinite loop |
| `SearchResults.fromPrivateJson` indexed `json['SHOW']['data']` unconditionally | a section Deezer omitted is an empty list |
| `ImageDetails.fromPrivateString(null)` threw | no hash means no URLs, not a URL containing "null" |
| `CookieManager` skipped `path`/`expires`/`domain`/`sameSite` by exact name | attribute matching is case-insensitive and includes `Max-Age`, so attributes are no longer sent back as cookies |
| `Set-Cookie` read as `headers['set-cookie']` | matched case-insensitively, and repeated values stay a list |

What is **not** verified: nothing here has spoken to a real Deezer. The fixtures are the shapes
the Dart reads, written by hand, plus MD5 vectors from `hashlib` for the login. A field this
port mis-reads shows up as a null on a device, not as a red CI — which is the same caveat
`docs/audio-migration.md` §5 records for the crypto, and the reason P4a is not a cutover:
`lib/api/deezer.dart` is untouched and still what the shipping app uses.

## 5g. P5 foundations: the presenter, the shared settings file, and the first real screens

P5 is the biggest phase in the plan and it is not one PR. This one is the part that has to be
right before any screen is worth looking at, and it is the part that can be tested: a state
machine, a file contract, and screens thin enough that reading them is checking them.

**`BrowsePresenter` (`:core:deezer`) owns every decision the UI would otherwise make.** It is
Android-free — no `Context`, no Compose — so `BrowsePresenterTest` (14 tests) drives it on the
JVM with the same `FakeHttp` the client is tested with, and asserts on the things a person
tapping a phone would not think to check:

| Question | Answer it pins |
|---|---|
| What does a rejected ARL show? | `SignedOut(error)`, and the ARL is **not** stored — storing it would make every later launch fail before the user could correct it |
| What does a failed home page do? | keeps the sections that were already on screen and sets `error`; an empty home screen reads as a logged-out account |
| What does `back` cost? | nothing: it restores the cached home state and issues no request |
| What does a failed album do? | `Detail(error)`, not an exception — no call here is worth a crash |
| What does a tap on a flow tile do? | nothing, because there is no flow screen yet; navigating somewhere empty is worse |

The Compose layer above it (`ui/Screens.kt`) is a `when` over `BrowseState` plus
`PlayerSnapshot`, and holds no logic of its own beyond "tap the playing row to pause it, tap
any other row to queue the list from there".

**One settings file, two writers, unknown keys preserved.** `lib/settings.dart:556` writes
`settings.json` into the documents directory, which on Android *is* `filesDir`, so the native
UI can read the ARL and quality choices the Flutter app already saved. A fresh `{"arl":"…"}`
object would delete the user's language, cache flags and download folder, so every write goes
through a `SettingsFile.with…` function which changes the relevant existing key(s) and
re-serialises the parsed document. JVM tests pin that nested and unrecognised fields survive.
The native Settings page now writes the existing `wifiQuality`, `mobileQuality`, `theme` and
`useSystemTheme` keys, so the old Dart build can still read them.

**The first native Settings page.** Home's sliders button opens a reachable page with the
Deezer account/sign-out action, Wi-Fi and mobile stream quality, System/Dark/Light theme,
App updates and About. It deliberately does not expose a switch for an unimplemented effect.
Quality changes apply to the next queue, matching the existing `StreamQuality` behavior.

App updates now match the old app's GitHub release flow: a manual check/download/install page,
plus a once-a-day startup check that posts a notification when a newer compatible release is
available. Downloads are restricted to this repository's HTTPS release assets. Trosic checks the APK's
package identity and that its `versionCode` is higher; Android's package installer verifies the
signing certificate before an update can replace the installed app. Debug builds are identified
as such and cannot pretend a stable release will replace their separate `.debug` package. The
tagged release workflow now requires the tag to match `versionName`; maintainers must also bump
`versionCode` before publishing, or the installer will correctly refuse the downgrade.

The existing manual Deezer sign-in paths remain: browser capture is primary and pasting a
session cookie remains available beneath it. The page does not prune the easier sign-in route.

The glyphs are hand-drawn `ImageVector`s rather than `material-icons-extended`. That library
carries several thousand vectors and the debug APK is a number this plan tracks; it would have
added more weight than the whole `:core:deezer` module to save forty lines.

Search and the library arrived on the same shape. Both are states the presenter publishes
(`BrowseState.Search`, `BrowseState.Library`), and the decisions around them are the ones that
are easy to get subtly wrong: an empty query clears the results instead of asking Deezer, which
would answer with the charts; every request carries a generation number, so typing "daft" ends
with the results for "daft" even when the reply for "d" lands last; a failed search keeps the
results that were on screen; `back` is a stack, so back from an album found by search returns
to the search and not to the home page. Ten more tests cover that, and `:core:deezer` is at 78.

What CI proves here is compilation plus the 78 `:core:deezer` tests. What it cannot prove is
anything about the screens: layout, the coil cache, whether a home page renders in a second,
whether the seek bar tracks. That is §6's list, and it now includes "the native UI is usable",
which no test in this repo can answer.

## 5h. P4.5: Android Auto, and why the browse tree is in `:core:deezer`

Auto is an acceptance criterion, and it is the first native surface that does not need the
Flutter app to be running at all: a head unit binds the service directly, browses, and plays.

`PlaybackService` is now a `MediaLibraryService`. The tree it serves is favourites, playlists,
albums and artists; a folder asks for children, a track plays.

The id scheme and the row mapping live in `:core:deezer` (`AutoLibrary`, 13 tests) rather than
in the service, because the part that breaks in front of a user is not the fetching - it is an
id. A head unit holds on to ids across process restarts and asks for them again, so
`parse("album:")` (a truncated id, the kind a log line produces) has to be a null that becomes
`RESULT_ERROR_BAD_VALUE`, not an exception in the service that is also making sound. That is
testable on a JVM; the service above it is then only "ask Deezer, map the rows".

**Playable rows carry their `StreamSource`.** A track that reaches a browser already has its
`trosic-stream://` URI, so tapping it in a car plays it with no second round trip to resolve
anything, and the service needs no `onAddMediaItems` hook. The cost is that a track Deezer will
not serve tokens for is dropped from the tree - which is the right trade: a row that plays
silence is worse than no row.

Everything is verified against media3 **1.4.1** at its tag, not trunk. Two traps in that API,
both of the same shape: `MediaLibrarySession` **and** `LibraryParams` are nested inside
`MediaLibraryService`, so a top-level `androidx.media3.session.LibraryParams` import does not
compile - inside a subclass they resolve unqualified, which is what makes the mistake easy. And
`LibraryResult.ofItem`/`ofItemList` take a nullable `LibraryParams`.

Still not done in P4.5: the QS tile and the home-screen widget.

## 5i. P4b: the lyrics pipeline, and why it is ported rule-for-rule

`:core:lyrics` is the models, the text matching, the ranking and the LRC parser from
`lib/lyrics/{models,text,rank,lrc}.dart` — 4 files, 30 JVM tests.

Ported **rule-for-rule rather than rewritten**. The ranking constants are not independent
tunables but an equilibrium: a word-timed sheet scores +400, a synced one +200, a sheet that
stops before 60 % of the track is demoted −500, a title match is +40, an artist match +30, an
album match +15. Change one and a different provider wins on real songs. So the port changes no
number, and `LyricsTest` pins the *outcomes* — which source wins, what grade a truncated sheet
gets, when two sheets collapse into one — rather than restating the arithmetic.

Two deliberate deviations, both of them the safe direction:

* **The normalisation sort is stable.** Dart's `List.sort` is not, so two lines starting at the
  same instant with different text came back in an arbitrary order. Stable keeps them in the
  order the provider sent, which is the only order that means anything. Nothing in the ranking
  depends on it.
* **Times are `Long` milliseconds**, not a duration type, because that is what media3 and every
  other player API here already speaks.

One behaviour worth knowing, found by writing the tests rather than by reading the code:
Sonora's `alike` accepts a same-stem sequel. Its rule is "the shorter string is at least half
the longer one and is contained in it", so `"Song"` matches `"Song II"` (4 × 2 ≥ 6). The Dart
file's comment claims it does not; the code says it does, and the port follows the code and
says so in the test. Duration is what actually keeps a wrong song out.

The LRC parser keeps every dialect in the wild, because a sheet that is a quarter second early
on every line is the difference between lyrics that feel synced and lyrics that feel broken:
one-, two- or three-digit fractions (read by digit count, not as a decimal — the most common
way to parse LRC wrongly), `.` or `:` before them, several stamps on one line for a repeated
hook, and `[offset:±n]`.

The providers that feed this ranking, and the fan-out that asks them, are §5j.

## 5j. P4c: the lyrics providers, and why a failing one is an empty answer

`:core:lyrics` now also carries `Source.kt` (the provider seam), `Krc.kt` (KuGou KRC, NetEase
YRC and the packed wrapper KuGou serves them in), `Providers.kt` (LRCLIB, NetEase, KuGou,
Deezer) and `Lookup.kt` (the fan-out), plus `DeezerApi.lyrics()` in `:core:deezer` for the two
endpoints that serve the catalogue's own sheets. 35 more JVM tests.

**Every provider is a `suspend` function over `:core:deezer`'s `Http`.** That is the one
structural decision here: it is why all four can be tested with a fake that answers by URL, and
why no test in this module can pass because the machine running it happens to have a route to
`lrclib.net`. The fake is routed rather than queued on purpose — the providers ask several hosts
concurrently, so a queue would make every test depend on the order coroutines finish in.

**A provider that fails, times out, throws or answers nonsense is an empty answer, never a
failed lookup.** One host being down, one 429, one HTML error page where JSON was expected: all
of them have to leave the other providers' sheets on screen. The alternative — the lookup
propagating the first exception — blanks the lyrics screen for a song that three other sources
had, and looks to the user like a song with no lyrics. The whole fan-out is bounded (9 s per
provider) so a slow source cannot hold the screen hostage either; the timeout is a constructor
parameter only so a test can watch that path.

Two things the port fixes rather than reproduces:

* `LyricsFull` read the pipe API's error as `errors['message']`, indexing a *list* with a key,
  which throws. The message is on the first element.
* `SynchronizedLyric` read `int.parse(json['duration'].toString())` unconditionally, so a line
  Deezer sent without a duration threw while the sheet was being built — and a sheet that fails
  to parse looks exactly like a song with no lyrics. A missing duration is ordinary: the line
  runs until the next one starts.

Musixmatch is **not** ported and the default list leaves it out, for the reason the Dart gives:
its anonymous desktop token stopped being honoured for search, so every query came back as the
same canned match which the ranker then threw away. A request per lookup for nothing is worse
than not asking. The Apple/Binimum TTML source **is** ported: `Ttml.kt` parses the sheets and
`BinimumProvider` asks the catalogue, at trust 180 - above Deezer's own catalogue, because a
syllable-timed sheet from a different master still beats a line-timed one from the right one.
It was additive for exactly the reason given here: one class, one line in `defaultProviders`.

Also not here: the cache (`lib/lyrics/cache.dart` needs a file, and files belong to the app) and
the screen itself. `LyricsLookup.best()` is the whole contract the UI will need.

## 5k. P4d: the cache, and the first screen that shows any of it

`:core:lyrics` gains `Cache.kt`; `:app` gains `ui/Lyrics.kt` and a queue/lyrics toggle on the
player screen. 15 more JVM tests.

**A cached *miss* is the point of the cache.** A sheet that is stored saves one fan-out; a miss
that is stored saves four requests on *every* open of the player, forever, for a track whose
answer is not going to change. That is why `LyricsCache` stores a slot with no hit in it rather
than storing nothing, and why `lookup()` writes the ranking's answer either way. Misses age out
in six hours and sheets in sixty days, so a track that gets transcribed next week is not marked
as hopeless for good.

**The file is behind a two-method seam** (`LyricsCacheStore`) for the same reason `Http` is: the
interesting part of the cache is the ageing and the 400-track cap, and none of it can be tested
on a JVM if reading it means opening a file. Writes are debounced by 800 ms, because skipping
through a queue of forty songs is not forty reasons to touch flash storage.

One thing the Dart carried is deliberately **not** ported: its `_memory` list, appended to and
trimmed on every read and write and never read by anything — a leftover of Sonora's two-tier
ladder. Here there is one tier, so a list that exists only to be trimmed is a lie about how the
cache works.

The panel itself is deliberately thin. It reads `LyricsLookup.lookup()`, keeps one flag for
queue-vs-lyrics, and scrolls to the line being sung until the user drags it — `DragInteraction`
is the only scroll that is the user's, so the panel's own `animateScrollToItem` does not switch
following off. A tap on a line seeks to it, which is the reason a synced sheet is worth having
over a plain one. Not ported from the Flutter lyrics screen: karaoke word highlighting, the
share card, the palette derived from the artwork, and line selection. The word timing is already
in the model (`LyricsLine.words`), so highlighting is drawing, not plumbing.

## 5l. P4 storage: two files, two writers, and who decides the format

The native side now reads and writes the two files the Flutter app already owned:
`settings.json` for the stream quality, and `playback.json` for the queue. Neither gets a
native twin, for the reason `SettingsFile` already gives — two stores means two places a
signed-in user can be signed out of, and every migration ends with whichever one nobody updated.

**The reader that was here first decides the format.** Dart's `MediaItemConverter` casts
`duration`, `playable` and `extras` with no null check, and its loader answers a throw by
*deleting* `playback.json`. So `QueueEntry.toJson` always writes a number, a boolean and an
object, whether or not this side knows the value. A queue missing one of them passes every
native test and silently empties the user's queue the next time they open the Flutter UI, which
is the kind of bug that is invisible from the side that introduced it. `QueueFileTest` asserts
exactly those three fields, field by field, the way the Dart reads them.

Three more things worth writing down:

* **The URI is not saved, and that is correct.** A `trosic-stream://` URI carries a Deezer track
  token and those expire; a queue restored from yesterday's URIs resolves to nothing and plays
  silence one track at a time. The Dart re-resolves on restore for the same reason, so the id is
  the contract and the native restore fetches every track again.
* **The restore runs only when the player is empty**, and it lives in the activity rather than
  the service because a service cannot tell who is about to connect. A user who reaches the
  native UI from the Flutter settings screen already has a queue the Flutter side restored, so
  the native path does nothing and the two never race.
* **A restored queue does not start playing.** It is a queue the user can press play on.

`loopMode` is an index into `just_audio`'s `LoopMode.values`, which happens to be `[off, one,
all]` — the same order as media3's `REPEAT_MODE_*`. That is a coincidence between two libraries
and not a contract, so the test says so out loud rather than letting a future media3 quietly
turn "repeat one" into "repeat all".

The quality is read by *name* — `"MP3_320"`, not `3` — because that is how json_serializable
writes the Dart's `AudioQuality` enum, and a port that guessed the wire format would read the
default for every user. Which of the two settings applies depends on the connection, so
`ACCESS_NETWORK_STATE` is now declared: streaming FLAC to someone who set MP3 128 for mobile
data is a bill, and picking one setting for both is not a choice the user made.

Still to do in P4: Room for `DownloadsDatabase`, and WorkManager for the download queue. Both
are already native Java; neither is on the path to a native-only APK.

## 5m. P6: deleting Flutter, and the three things it does not get

**555 files and 60,409 lines left the tree, 49,612 of them Dart** (`lib/` 36,590, `test/` 2,103,
the five vendored Flutter packages the rest). What is left in `android/` is 14,131 lines of Kotlin
and Java. The Dart was not ported first: the decision was to take the fast path and lean on git
history for reference, because 13,639 lines of Flutter UI against 2,122 lines of Compose is not a
gap that closes by itself, and every day the two UIs coexist is a day the shared files
(`settings.json`, `playback.json`) need a compatibility story.

It is all still readable, which is what "for reference" actually required:

```
git ls-tree -r --name-only f249c38 lib/     # what was there
git show f249c38:lib/service/audio_service.dart
```

### The cut itself

Only three native files referenced Flutter at all — `MainActivity.java`, `playback/PlaybackBridge.kt`
and `ChangeIconPlugin.java` — and all three were deleted rather than edited. Everything else that
matched "flutter" was either a comment or build plumbing.

`NativeUiActivity` became `MainActivity`, in package `app.trosic`, **keeping the old class's fully
qualified name**. That is not tidiness: the manifest's six deep-link `intent-filter`s and all three
launcher-icon `activity-alias` entries point at `app.trosic.MainActivity`, and an alias whose
`targetActivity` resolves to nothing is an app with no launcher icon. Renaming would have compiled
cleanly and shipped an app that does not appear in the drawer.

`${applicationName}` in `<application>` went with it. That is a manifest placeholder the Flutter
Gradle plugin resolves; without the plugin it is an unresolved placeholder and the build fails, not
a warning.

**The Gradle wrapper had to be committed.** Flutter's `android/.gitignore` ignored `/gradlew`,
`/gradlew.bat` and `gradle-wrapper.jar`, because `flutter build` regenerates them every time — so
the repository carried `gradle-wrapper.properties` and nothing that could read it. That is invisible
while Flutter is in charge and fatal the moment it is not: CI failed with
`./gradlew: No such file or directory`, exit 127. `gradle/wrapper/gradle-wrapper.jar` is now the one
from Gradle 8.12 itself, matching the distribution URL beside it, and the three negations in
`android/.gitignore` keep it that way.

### What P6 promised and does not deliver

The phase row says "ABI splits, Baseline Profiles". Neither is in this PR, for different reasons:

- **ABI splits are pointless now, not deferred.** This APK contains no native code. There is not a
  single `.so`, `.aar`, `jniLibs/` directory or native build file under `android/` — the Flutter
  engine's libraries were the only ones, and they were the entire reason the debug APK was
  122,303,406 bytes. `splits { abi {} }` exists so a device does not download other architectures'
  libraries; with no libraries it would emit three byte-identical APKs with different names. If
  native code comes back, so does the block.
- **Baseline Profiles need a device.** Recording one means running the app on hardware or an
  emulator and capturing the hot path. That has never been available here, and a profile written by
  hand is worse than none.

`tools/check_16kb.py` still runs in CI and now prints `no native libraries (nothing to check)`,
exit 0 — verified against a synthetic APK with no `.so` in it, not assumed. The 16 KB question
evaporated with the engine, but the guard is cheap and it is what fails loudly the first day a
dependency ships a 4 KB aligned library.

### R8

On for `release` only, with `shrinkResources`. `android/app/proguard-rules.pro` is short, and the
reasons it is short are the interesting part:

- **jaudiotagger is kept whole.** It resolves tag and frame-body classes by name out of a table of
  strings, so R8 cannot see the references and would strip them. The failure mode is the worst
  available one: it compiles, it links, and it throws on the first MP3 whose tags are read — which
  is the library scanner, i.e. the first thing a new user touches.
- **Gson needs nothing.** This codebase never binds JSON to a class: `core/deezer/Json.kt` walks a
  `JsonElement` tree by key, and `JsonParser.parseString` is the only entry point. Keeping model
  fields "just in case" would cost kilobytes for nothing.

CI now builds `:app:assembleRelease` on every pull request, so a missing keep rule is a PR failure
rather than a broken tag build. What CI *cannot* prove is that the shrunk APK still behaves — see
below.

### What was lost, and what is now unreachable

Deleted with the Dart and **not** replaced:

- **142 Dart tests and the live lyrics probe.** The Kotlin build currently has 297 JVM tests
  (14 crypto, 26 stream, 138 Deezer, 101 lyrics, 18 app tests). The probe that hit live lyrics
  providers on every build is gone; provider drift is now something you find out about from a user.
- The full Settings implementation (1,960 Dart lines) is only partially ported: account, quality,
  theme, updates and About are present, while download settings, lyrics-source controls, language,
  cache management and other preferences remain. The context menu (857), importer (710), share
  card (542) and downloads screen (366) are still missing; the 971-line `DownloadService` remains.
- `translations/` and the i18n plumbing. The native app is English-only.
- `POST_NOTIFICATIONS` used to be requested by `main.dart`. `MainActivity` asks for it now; without
  that, Android 13+ silently denies it and both notifications just stop appearing.

Still in the manifest but with no screen to reach them: the three launcher-icon aliases (switchable
only with `adb shell pm enable`), and the six Deezer deep links, which will open the app but do not
yet navigate to the album the link points at.

### What CI proves and what it does not

The last successful merged CI run (PR #67) compiled, linked, packaged and passed 283 JVM tests
(14 crypto, 26 stream, 135 Deezer, 101 lyrics and 7 app tests). The current Settings/updater
worktree contains 297 test cases; they could not be run in this sandbox because no JDK or Gradle
installation is available. PR #68 CI has now passed the Kotlin test/count checks, lint step,
debug and R8 release APK builds, and the 16 KB alignment check. CI cannot prove the app runs.

Sign-in and playback have been confirmed on a device. The new Settings screens and updater,
queue restore, update notification, deep links, launcher aliases, gaplessness and the shrunk
release build still need their respective device checks.

## 6. Not verifiable here (device only)

Audio feel, silence at track start, seek accuracy, gapless, Bluetooth handoff, headphone
unplug, audio focus, background kill/resume, battery, Android Auto, and — since P6 — cold start,
the notification permission prompt, the deep links and anything R8 may have stripped. CI proves
compilation, unit logic and packaging only.

## 7. Definition of done

Native-only APK, feature parity, lyrics ranking and timing at parity with fixtures, Android
Auto working, and reported baseline-vs-final memory, cold start and APK size per ABI.
