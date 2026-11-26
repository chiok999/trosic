# Trosic

<p align="center">
  <img src="./assets/banner.png" alt="Trosic" width="100%">
</p>

**Trosic** is an independent, open-source music streaming & downloading client for Android —
a Deezer client you run yourself, written in Kotlin.

It descends from [ReFreezer](https://github.com/DJDoubleD/refreezer), which in turn descends from
Freezer. The full lineage, licenses and per-file provenance are recorded in
[`VENDORING.md`](./VENDORING.md) and [`NOTICE`](./NOTICE); the original upstream README is kept
verbatim at [`docs/upstream-README.md`](./docs/upstream-README.md).

> **This is the native build.** Trosic was a Flutter app; the Dart UI was removed once the Kotlin
> one could browse, play and carry a queue across a restart. Everything the Dart did is still
> readable in git history — `git show f249c38:lib/ui/settings.dart`, and so on — and
> [`docs/native-playback-migration.md`](./docs/native-playback-migration.md) records what was
> ported, what was deliberately not, and what is still missing below.

| | |
|---|---|
| **App name** | Trosic (`music, unfrozen`) |
| **Latest release** | **v1.8.2** — [APK](https://github.com/chiok999/trosic/releases/latest) |
| **Device test build** | **v1.9.0-test.1** — [APK](https://github.com/chiok999/trosic/releases/download/v1.9.0-test.1/app-release.apk) · the second catalogue, unproven on a phone. A prerelease, so it is not offered as an update to existing installs |
| **Package** | `app.trosic` (debug: `app.trosic.debug`) |
| **Platform** | Android — Kotlin 2.1.20, AGP 8.10, min SDK 26, target SDK 35 |
| **License** | GPL-3.0 ([`LICENSE`](./LICENSE)) — derivative of ReFreezer, © the ReFreezer & Freezer contributors |

It browses, searches, plays, keeps a queue across a restart, shows lyrics, switches family
profiles and updates itself. It has now been installed and used on a real phone, which is where
the defects in [Releases and what was broken](#releases-and-what-was-broken) were found — and CI
was green for every one of them.

## What's ours

- **Logo & brand assets** — the mark (a *T* whose stem is a stack of equalizer bars), the indigo /
  coral / violet palette, launcher icons and banner. Source mark:
  [`assets/brand/trosic_mark_source.png`](./assets/brand/trosic_mark_source.png); every derived asset
  is generated from it by [`tools/brand/build_icons.py`](./tools/brand/build_icons.py):

  ```bash
  python3 -m pip install pillow
  python3 tools/brand/build_icons.py     # rewrites all icons, in-app logos, banner
  ```

- **Three launcher-icon styles** — `Default` (gradient mark on indigo), `Aurora` (white mark on the
  brand gradient), `Ink` (dark mark on paper). Each ships as a legacy PNG per density, an adaptive
  icon (background + 108dp foreground + monochrome layer). Preview images live in `assets/icons/`,
  but there is no in-app picker: they are `activity-alias` entries in the manifest and the system
  remembers the choice across updates. Enable one by hand with `adb shell pm enable
  app.trosic/.AuroraIconActivity` if you want it today.
- **Rebranded internals** — Java package `app.trosic`, notification channels `trosicdownloads` and
  `trosic_updates`, log file `trosic.log`, and the in-app updater pointing at this repository's
  releases instead of upstream's.

## Layout

```
android/                 The app. One Gradle project, no Flutter.
  app/                   UI (Jetpack Compose), playback service, download service
    src/main/java/app/trosic/
      MainActivity.kt    Launcher activity, hosts the Compose tree
      ui/                Compose screens, theme, player state
      playback/          media3 MediaLibraryService: ExoPlayer, session, Android Auto
  core/crypto/           Blowfish-CBC key derivation and chunk decryption   (JVM-tested)
  core/stream/           Byte-range and chunk arithmetic                    (JVM-tested)
  core/deezer/           Gateway client, models, ARL login, queue/settings   (JVM-tested)
  core/lyrics/           Four providers, ranking, fan-out, cache            (JVM-tested)
assets/                  Fonts, icons, logo, banner, screenshots
  brand/                 Source artwork the icon pipeline starts from
tools/brand/             Icon/banner generator
docs/                    Migration record, playback surface, upstream README
```

The four `core/*` modules are plain Kotlin with no Android imports where it can be avoided, which is
why they can be unit-tested on a JVM with no emulator and no network — **415 tests**, run in CI on
every pull request.

CI runs three checks before Gradle, each guarding something a compiler cannot see:

| Gate | Fails when |
|---|---|
| [`check_fake_catalogue.py`](./tools/check_fake_catalogue.py) | a hand-written list of invented tracks/playlists reappears in the UI |
| [`check_release_version.py`](./tools/check_release_version.py) | a pull request would merge a `versionCode` that has already shipped |
| [`check_r8_bridge.py`](./tools/check_r8_bridge.py) | the PO token JavaScript bridge did not survive R8 in the release APK |
| [`check_vector_arcs.py`](./tools/check_vector_arcs.py) | an icon uses arc flags Android's path parser mis-reads |

The third one exists because of a real release: see the arc-flag entry below.

## Signing in

This build has no Deezer client id, so password sign-in is not available — the button says so
rather than failing quietly. You sign in with an **ARL**, the session cookie from a browser that
is already logged in to Deezer:

1. Sign in at <https://www.deezer.com> in a desktop browser.
2. Open DevTools (F12) → **Application** → **Cookies** → `https://www.deezer.com`.
   (Firefox: Storage → Cookies.)
3. Copy the value of the `arl` cookie. It is a long hex string, around 192 characters.
4. Paste it into the app's ARL field and tap **Use this ARL**.

The bare value, a lone `arl=…` pair, or the whole `Cookie` header all work — whatever your cookie
editor puts on the clipboard. Anything that is not a hex token of at least 32 characters is
refused on the spot rather than sent, because a malformed ARL and an expired one get the same
answer from Deezer and only one of them is fixed by pasting again.

The app sends it to Deezer to exchange for a session; only once Deezer accepts it is it written to
`settings.json`, so a rejected ARL leaves nothing behind. A bad or expired ARL returns you to the
login screen with "Deezer did not accept that ARL" rather than an empty app.

ARLs expire — when one does, sign in again the same way.

## Build from source

```bash
# Needs a JDK 17 and an Android SDK (ANDROID_HOME set, or android/local.properties with sdk.dir).
# The Gradle wrapper is committed, so no Gradle install is needed.

cd android
./gradlew :app:assembleDebug      # debug APK, no keystore needed
./gradlew :app:assembleRelease    # release APK, R8 on; debug-signed without key.properties
./gradlew test                    # the 415 unit tests
```

APKs land in `build/app/outputs/apk/{debug,release}/` at the repository root — `android/build.gradle`
puts the build directory one level up, which is a leftover of the Flutter layout and is kept so
`build/` stays in one gitignored place.

There is no code generation step. The Dart build needed `build_runner` for `envied`,
`json_serializable` and the generated i18n; the Kotlin side parses JSON by walking a `JsonElement`
tree (`core/deezer/Json.kt`) and has no generated sources at all.

## What the native build does not do yet

Stated plainly, because the parts that have been checked on a phone should not imply the parts
that have not:

- **No icon picker, download folder or language UI.** The settings sheet does expose theme,
  separate Wi-Fi/mobile stream quality and family-profile switching, all persisted to
  `settings.json`.
- **No download UI or library scanner.** The unreachable download service was quarantined under
  `android/legacy/` and its manifest service and storage permissions removed. Recently played
  encrypted tracks are kept in the sealed cache for instant replay; playlist Save is live.
- **No scrobbling and no share card.** The in-app updater *does* exist and checks GitHub releases.
- **Compose typography uses bundled Manrope/Outfit fonts.** The `MabryPro*.otf` files in
  `assets/fonts/` are upstream leftovers and are not used.
- **Some paths are still unexercised.** Deep links, Android Auto, gaplessness and the sleep timer
  have not been observed working on a phone. The core loop has: sign-in, browse, search, play,
  queue restore and the updater.

## Releases and what was broken

CI proves the Kotlin compiles, links, shrinks under R8 and passes its tests. It cannot prove the
app *works* — every entry below was shipped green and found by using it on a phone. They are kept
here because each one names a class of bug that "the build passed" did not catch.

**v1.7.0 could not play a single track.** `DeezerDataSource` tees each stream into the sealed
replay cache, opening its temp file in a field initialiser; the cache only created
`filesDir/stream-vault` when it *finished* a download, so on a fresh install the very first
`open()` threw `FileNotFoundException` and every song failed with "Track unavailable". Fixed in
v1.7.1 by creating the directory in the cache's constructor and by making the tee fail open — the
cache is an accelerator and may never be able to fail a stream. `TeeByteSourceTest` covers the
un-cacheable track.

**v1.7.2 — songs skipped by themselves.** *Every* failure was treated as the track's fault, so a
tunnel, a dropped socket or a busy CDN spent the track's 45 s budget and skipped, for every song.
`FailureArbiter` ports Sonora's split: `offline`/`slow`/`busy`/`blocked`/`expired` are the
connection and are re-attempted on a 2 s → 30 s throttle ladder, held paused past six refusals;
only a track's own failure earns one skip; three dead tracks in a row stop the queue instead of
emptying it. The classifier also gained Android's vocabulary — "Software caused connection abort",
"broken pipe", "No address associated with hostname" — none of which had been in the offline list.

**v1.8.0 — the design preview stopped lying.** It shipped a static catalogue of invented data: fake
charts, fake new releases, ten "favourite" artists, and a hero claiming "60 tracks · 3h 12m" for
every account. Every surface now reads live Deezer data or shows an honest empty state, and
`check_fake_catalogue.py` fails the build if a hand-written list returns.

**v1.8.1 — three controls that did not control anything.** Autoplay could become untogglable (it
compared against storage instead of the player, so a user could reach a state where tapping it did
nothing); the Library tab failed silently and offered sort/filter options for data the app never
loads; and the lyrics animation ignored the reduce-motion setting.

**v1.8.2 — the release that made the phone stop lying.** Six separate defects, all reported from
use:

1. **A stalled CDN stream was classified as a dead track.** `"cdn stream stalled"` and
   `"cdn refused the stream with 403"` are thrown by `DeezerDataSource` and matched no keyword
   list, so they fell through to the `TRACK` default — the verdict that skips. A wifi/data
   handover therefore skipped the current song while the recording was fine. A stall is now
   `SLOW` (never a skip, never `OFFLINE`: nothing says the network died, only that this transfer
   stopped) and a refusal is `EXPIRED` (renewable, never the track's fault).
2. **An expired signature retried for ever.** The `EXPIRED` branch returned
   `RetrySameTrack(250 ms)` before consulting any counter, so a CDN answering 403 to every
   renewal looped silently: no skip, no hold, no message. Renewals now share the same refusal
   budget as every other connection failure.
3. **The notification promised a resume that nothing implemented.** "Will resume with the same
   track when the network is back" was posted and no code ever checked. A
   `ConnectivityManager` callback now resumes the held track when a network appears — at most
   twice per outage, because "a network exists" is not "the internet works", and only while the
   user has not paused.
4. **A reconnect spent the track's budget even when it worked**, and the reconnect job bypassed
   the one-failure-at-a-time guard, so one failure could be decided twice. The verdict is now
   taken only when a reconnect fails, and the job is tracked like every other retry.
5. **Repeat One never survived a reconnect.** Autoplay was re-applied on every controller
   connection and *writes* the player's repeat mode, so a track left on repeat-one resumed on
   repeat-all or off. The screen now reads the mode and only the switch writes it. The repeat
   button also shows which mode it is in — it previously drew the same glyph for all three.
6. **Swiping the app away killed playback mid-recovery.** `onTaskRemoved` asked "is something
   playing right now", which is false for a held queue, a retry counting down or a re-authorisation
   in flight, so it stopped the service and destroyed the recovery.

Two more, both reported as "the icon looks wrong":

- **The heart drew as a kite or a spade.** The vector used packed arc flags
  (`a5.5 5.5 0 00-7.8 0`), which is valid SVG — a flag is one character and needs no separator.
  Android's path parser reads `00` as a *single number*, so the arc came up an argument short,
  the parser ran into the next command letter and every following coordinate shifted. The XML was
  valid, the resource loaded, and every browser drew it correctly. **27 of 51 icons were wrong the
  same way.** All were normalised by separating the flags, which changes no geometry, and
  `check_vector_arcs.py` now fails the build on any arc Android cannot parse.
- **Two accounts shared one queue.** Signing out of account A with a track playing and into
  account B left A's track selected and still playing. The saved queue had no owner recorded, the
  restore never asked, and signing out never stopped the player. The queue now records its owner
  *when it is written* (not at sign-in — that would launder a stale queue into the next account's
  ownership), restore refuses a mismatch, and signing out empties the player.

Every failure verdict is also appended to `filesDir/playback-errors.log` (last 40 lines), so a
user report can name the cause without a logcat session.

## Release signing

Tag builds are signed with the project's own key, supplied to CI as repository secrets
(Settings → Secrets and variables → Actions) — the keystore is never committed:

| Secret | Contents |
|---|---|
| `KEYSTORE_BASE64` | base64 of the `.p12` keystore (`base64 -w0 trosic-release.p12`) |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias inside the keystore |
| `KEY_PASSWORD` | key password |

CI writes `android/key.properties` from them and `android/app/build.gradle` signs with that key;
locally, drop your own `android/key.properties` + keystore and the same config applies. Without any
keystore the build falls back to the debug key, which is only good for testing — APKs signed with
different keys cannot be installed over each other.

Every release job prints the signing certificate's SHA-256 via `apksigner verify --print-certs`, so
a published APK can be checked against the keystore (`openssl pkcs12 … | openssl x509 -outform der |
sha256sum`).

The current signing certificate (created 2026-11-21, RSA 2048, `CN=Trosic`, valid to 2053) has the
SHA-256 fingerprint:

```
8B:13:D9:F5:66:94:D2:99:6B:69:46:DC:CD:85:09:0B:5B:53:1F:89:D3:14:CA:51:3F:8E:72:03:48:63:8D:5A
```

Keep a backup of the `.p12` and its password somewhere durable: **losing it means no future build
can update an installed app** — Android refuses an update signed by a different key.

> The first two releases (1.0.0, 1.0.1) predate this and are **debug-signed**: uninstall once before
> installing a properly signed build.

## APK size and 16 KB pages

The Flutter release APK was ~19 MB per ABI, and the bulk of it was `libapp.so` (the Dart AOT
snapshot, ~19.5 MB uncompressed), `libflutter.so` (~11 MB) and ~16 MB of unminified dex.

This APK contains **no native code at all**. There is nothing to split per ABI, so CI builds one
APK instead of three. R8 is on for release (`minifyEnabled true`, `shrinkResources true`), with the
keep rules that matter in [`android/app/proguard-rules.pro`](./android/app/proguard-rules.pro) —
chiefly jaudiotagger, which resolves tag classes by name out of a table of strings and therefore
looks completely unreferenced to R8.

The 16 KB page-size check in [`tools/check_16kb.py`](./tools/check_16kb.py) still runs in CI and now
reports "no native libraries (nothing to check)". It is kept because it is what fails loudly the day
a dependency ships a 4 KB aligned `.so`.

## Syncing with upstream

Upstream ReFreezer still gets fixes worth having, but it is still a Flutter app and this tree no
longer is — so **`rsync` from upstream would restore the deleted Dart and undo this work.** Re-import
into a scratch clone instead, and port by hand:

```bash
git clone --recurse-submodules https://github.com/DJDoubleD/refreezer.git /tmp/refreezer
git -C /tmp/refreezer log --oneline <last-synced>..HEAD -- lib/api lib/service
# then port what matters into android/core/deezer or android/app/src/main/java/app/trosic
```

Behaviour deliberately *not* ported, because it was wrong rather than merely unfinished, is listed
in [`docs/native-playback-migration.md`](./docs/native-playback-migration.md).

## Legal

Trosic is **not** affiliated with, endorsed by, or approved by Deezer. The Deezer name and brand are
trademarks of their respective owner. This project exists for educational and private use, it may be
illegal to use it in your country, and it is not intended for piracy. Deezer's terms apply to any
use of their service: <https://www.deezer.com/legal/cgu>.

Trosic is free software under the GPL-3.0. It is a derivative work of ReFreezer by
[DJDoubleD](https://github.com/DJDoubleD) and the Freezer project by
[exttex](https://github.com/exttex); those copyrights and the original licenses remain in force —
see [`NOTICE`](./NOTICE) and [`docs/upstream-README.md`](./docs/upstream-README.md#disclaimer--legal).
