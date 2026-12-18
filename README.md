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
| **Package** | `app.trosic` (debug: `app.trosic.debug`) |
| **Platform** | Android — Kotlin 2.1.20, AGP 8.10, min SDK 26, target SDK 35 |
| **License** | GPL-3.0 ([`LICENSE`](./LICENSE)) — derivative of ReFreezer, © the ReFreezer & Freezer contributors |

## What's ours

- **Logo & brand assets** — the supplied cyan-to-blue music note and `Trosic` wordmark, deep-navy
  launcher icon, previews and README banner. The source artwork is kept in
  [`assets/brand/`](./assets/brand/): the standalone mark at
  [`trosic_mark_source.png`](./assets/brand/trosic_mark_source.png) and the supplied icon/wordmark
  lockup at [`trosic_logo_lockup_source.jpg`](./assets/brand/trosic_logo_lockup_source.jpg).
  [`tools/brand/build_icons.py`](./tools/brand/build_icons.py) regenerates the launcher, adaptive,
  Compose UI, preview and banner images from those actual image sources:

  ```bash
  python3 -m pip install pillow
  python3 tools/brand/build_icons.py
  ```

- **Three launcher-icon styles** — `Default` (cyan/blue note on navy), `Aurora` (white note on the
  existing coral/violet gradient), `Ink` (dark note on paper). With the app's min SDK of 26, each
  ships as an adaptive icon with a background, density-scaled foreground, and monochrome layer;
  preview images live in `assets/icons/`,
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
assets/                  Fonts, icons, logo, banner
  screenshots/           ReFreezer's, not Trosic's - see below
  brand/                 Source artwork the icon pipeline starts from
tools/brand/             Icon/banner generator
docs/                    Migration record, playback surface, upstream README
  sonora/                Sonora protocol reference + what is already ported
```

`assets/screenshots/` is upstream's, not ours. Every file in it predates the native rewrite and
shows a **different application**: a Home/Search/Library tab bar where the app now has
Home/Explore/Library/Favourites, a download arrow in the header, "daily" tiles and a landscape
player — none of which exist in this source tree. They are kept because
[`docs/upstream-README.md`](./docs/upstream-README.md) is upstream's README verbatim and embeds
them by path. Nothing claims they are Trosic's.

The four `core/*` modules are plain Kotlin with no Android imports where it can be avoided, which is
why they can be unit-tested on a JVM with no emulator and no network — 719 tests across the five
test source sets, run in CI on every pull request.

That number used to say 340 while CI was enforcing a floor of 655, and the gap was the point: the
count was written to look settled rather than to be checked. Test counts are the one claim here
that costs nothing to verify, which makes getting it wrong a signal about the rest.

No test in this repository runs the app. A JVM test cannot compose a screen or open a socket, so
"CI is green" has never meant "the app opens" — 1.10.17 and 1.10.18 both shipped green with a
draw-time exception on every signed-in screen. The device smoke job in `build.yml` is the first
gate that installs and launches the APK; until it existed, the only thing that ever ran the app
was a user.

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
./gradlew test                    # the 340 core unit tests
```

APKs land in `build/app/outputs/apk/{debug,release}/` at the repository root — `android/build.gradle`
puts the build directory one level up, which is a leftover of the Flutter layout and is kept so
`build/` stays in one gitignored place.

There is no code generation step. The Dart build needed `build_runner` for `envied`,
`json_serializable` and the generated i18n; the Kotlin side parses JSON by walking a `JsonElement`
tree (`core/deezer/Json.kt`) and has no generated sources at all.

## What the native build does not do yet

Stated plainly, because "it builds and CI is green" is not the same as "it works":

- **No icon picker, download folder or language UI.** The settings sheet does expose theme,
  separate Wi-Fi/mobile stream quality and family-profile switching, all persisted to
  `settings.json`.
- **No download UI or library scanner.** The unreachable download service was quarantined under
  `android/legacy/` and its manifest service and storage permissions removed. Recently played
  encrypted tracks are kept in the sealed cache for instant replay; playlist Save is live.
- **No scrobbling and no share card.** The in-app updater *does* exist and checks GitHub releases.
- **Compose typography uses bundled Manrope/Outfit fonts.** The `MabryPro*.otf` files in
  `assets/fonts/` are upstream leftovers and are not used.
- **Nothing has run on a device.** CI proves the Kotlin compiles, links, shrinks under R8 and passes
  its tests. Launch, the deep links, the notification, gaplessness and the queue restore have all
  never been observed working on a phone.

  This is not a hypothetical risk. **v1.7.0 could not play a single track**, and CI was green.
  `DeezerDataSource` tees each stream into the sealed replay cache, opening its temp file in a
  field initialiser; the cache only created `filesDir/stream-vault` when it *finished* a
  download, so on a fresh install the very first `open()` threw `FileNotFoundException` and
  every song failed with "Track unavailable". Fixed in v1.7.1 by creating the directory in the
  cache's constructor and by making the tee fail open — the cache is an accelerator and may
  never be able to fail a stream. `TeeByteSourceTest` now covers the un-cacheable track.

  **v1.7.2** fixes the follow-on report: songs skipping by themselves.

  1. *Every* failure was treated as the track's fault. A phone in a tunnel, a dropped socket or a
     busy CDN spent the track's 45 s budget and then skipped — and repeated that for every song.
     `FailureArbiter` now ports Sonora's split: `offline`/`slow`/`busy`/`blocked`/`expired` are the
     connection and are re-attempted on a 2 s → 30 s throttle ladder, held paused past six
     refusals; only a track's own failure earns one skip; and three dead tracks in a row stop the
     queue instead of emptying it. Covered by `PlaybackPolicyTest` and `SonoraStreamTest`.
  2. The classifier had no Android vocabulary. A dropped mobile connection arrives as
     "Software caused connection abort" / "broken pipe" / "No address associated with hostname",
     none of which were in the offline list, so a dead network read as a dead track. Added.
  3. Defence in depth, *not* the cause: `SonoraLoadPolicy.getFallbackSelectionFor` now always
     returns `null`. media3's default blacklists a URI and substitutes another source on
     403/404/410/500/503, which advances the queue without any error reaching the app. For a
     single progressive track media3 does not consult that hook (`ProgressiveMediaPeriod` only
     asks for the retry delay), so this closes the hole if a multi-track source is ever added.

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

Sonora is the other upstream that matters, but it is a Rust desktop client that is read rather
than merged: [`docs/sonora/`](./docs/sonora/) holds the protocol reference for its Deezer
handshake, streaming ladder and queue policy, and records which of its recommendations are
already implemented here — so a future fix starts from the current state rather than from a
stale to-do list.

## Legal

Trosic is **not** affiliated with, endorsed by, or approved by Deezer. The Deezer name and brand are
trademarks of their respective owner. This project exists for educational and private use, it may be
illegal to use it in your country, and it is not intended for piracy. Deezer's terms apply to any
use of their service: <https://www.deezer.com/legal/cgu>.

Trosic is free software under the GPL-3.0. It is a derivative work of ReFreezer by
[DJDoubleD](https://github.com/DJDoubleD) and the Freezer project by
[exttex](https://github.com/exttex); those copyrights and the original licenses remain in force —
see [`NOTICE`](./NOTICE) and [`docs/upstream-README.md`](./docs/upstream-README.md#disclaimer--legal).
