# Trosic current state

**Status snapshot: 2026-12-17.** This is the current-state reference for the Android app. The source
configuration is v1.10.75 (version code 126); the latest published release is v1.10.74 (version
code 125). The README summarizes this page. Older plans and audits in `docs/` preserve what was
proposed or found at their own baselines; they are not a current backlog unless explicitly
re-audited here.

## Release and platform

- Source build configuration: **v1.10.75 (126), unreleased**. Latest published release: **v1.10.74
  (125)** — [release page](https://github.com/chiok999/trosic/releases/tag/v1.10.74), [APK
  download](https://github.com/chiok999/trosic/releases/download/v1.10.74/app-release.apk).
- Android application ID: `app.trosic`; debug screenshot-fixture application ID: `app.trosic.debug`.
- Native Kotlin/Jetpack Compose app. The former Flutter UI/playback implementation is not the shipped
  app.
- JDK 17, AGP 9.5.3, Kotlin 2.5.0, min SDK 26, target SDK 37, compile SDK 37.1.
- Playback runs through Media3 and the app's media-session service. There are four Kotlin core
  modules: crypto, stream, Deezer gateway/models, and lyrics.

## What the app currently offers

The UI is backed by the account/session and catalogue responses; it does not ship a canned music
catalogue.

- **Account:** manual ARL session sign-in, session persistence, sign-out, and family-profile
  selection for accounts for which Deezer exposes family profiles. Password/OAuth sign-in is not
  available because this build has no Deezer client ID.
- **Browse:** Home's Deezer feed, Explore/public browse, search, Library, Favourites, artist and
  album/playlist details, shows/episodes, and the queue. Track playback resolves the selected
  catalogue item through the playback path when credentials are not already present; a failed
  resolution is reported rather than replaced with invented playback data.
- **Playback:** Media3 transport, queue operations, repeat/autoplay integration, sleep timer,
  playback error feedback, lyrics lookup/cache, and the in-app mini/full player. The sealed stream
  vault caches completed playback and now also supports explicit offline saves: a full track is
  read through the existing authorized playback source, its pre-decryption bytes are sealed with
  AES-GCM in app-private storage, and a pinned entry is excluded from LRU eviction. Playback uses
  that entry without resolving a network stream when the saved quality matches the request. These
  are in-app offline copies, not portable audio files.
- **Settings:** a full-screen destination with back navigation. It includes the implemented
  autoplay/normalization and explicit-content switches, separate Wi-Fi/mobile quality, System/
  Dark/Light theme, accent choices, reduced motion and haptics, cache-size and cache-clear controls,
  listening-history preference, account/family actions, crash-log sharing when a log exists,
  app-updates entry, and About. Downloads lists explicit offline saves, can play them and remove
  them; Local music remains a discoverable placeholder and does not scan device audio. Storage
  shows the automatic playback-cache and metadata-cache sizes and exposes the existing cache-limit
  setting;
  the page's clear-cache actions remain placeholders. The feature list reflects current source, not
  complete parity with all historical ReFreezer settings.
- **App updates:** a separate full-screen page that checks GitHub releases and can download and
  launch Android's installer for an APK. The user still confirms installation in Android.
- **Brand:** nine supplied flat soundwave adaptive launcher icons (Midnight, Electric, Ocean,
  Emerald, Gold, Crimson, Sunset, Neon Pink, and Acid Lime). Midnight is the fresh-install default;
  the Appearance → App icons picker switches the active system launcher alias. Android 13+
  receives the shared monochrome layer for themed icons.

Availability and content remain subject to what Deezer returns for the account, region, session,
and track. Empty or unsupported responses are not filled with made-up catalogue data.

## What is not implemented as a user feature

- Exporting offline tracks as portable music files, a download folder, or a local library scanner.
  Offline copies stay encrypted and app-private.
- A language selector, lyrics-provider settings, scrobbling, or a share-card workflow.
- Full parity with every preference, context menu, importer, or utility from the former Flutter
  application.
- A guarantee that every Deezer track is playable: availability, rights, session validity, and
  provider responses can prevent resolution or playback.

The Android **app updater's APK download** is separate from music downloads. The **automatic stream
cache** is separate from a user-facing offline library.

## What CI verifies—and does not

The v1.10.74 release workflow
[run 50636066531](https://github.com/chiok999/trosic/actions/runs/50636066531) passed the 961 JVM
tests, zero-warning lint, instrumentation-test compilation, debug and signed R8 release builds,
16 KB alignment, device smoke test, Home screenshots, signing verification, and release publication.
The APK is 3,642,747 bytes. This environment has no Java/JDK or `adb`, so local Gradle execution and
a live-account offline-playback run were not possible; the device smoke test covers an invalid-ARL
rejection flow, not playback using a valid account.

That is not equivalent to end-to-end validation of every feature:

- The device smoke test submits a deliberately invalid ARL and checks that the process survives the
  login/rejection flow. It does **not** establish that a valid account can sign in or that a real
  track plays.
- The Home screenshots use a debug-only fixture gateway. The fixture is used to exercise layout
  without a user account and is checked not to enter the release APK. It is not real account data
  and is not shipped as catalogue content.
- The CI screenshot/probe coverage is for Home. There is no equivalent automated interaction test
  for every Settings or App updates control on a range of devices.
- JVM tests prove tested logic and source-level guards; they do not prove visual fidelity, actual
  touch behavior on every device, Deezer service availability, audio quality, Android Auto behavior,
  or APK installation on every Android version.

The Settings and App updates pages use a non-consuming full-screen hit-test fence so taps remain in
the page while its own controls and scroll gesture handling receive the events. This is a source
implementation guarantee; the current CI does not contain a dedicated end-to-end test for every
control on those pages.

## Documentation map

- [`README.md`](../README.md): installation/build entry point and concise feature/limit summary.
- [`native-playback-migration.md`](native-playback-migration.md): historical migration record. The
  migration is complete; do not use its original phase table as a live plan.
- [`remaining-work.md`](remaining-work.md), [`remaining-work-phases.md`](remaining-work-phases.md),
  [`ui-2026-phased-plan.md`](ui-2026-phased-plan.md), and the other phase/audit documents: historical
  snapshots. Their baselines and proposed work may predate shipped changes.
- [`native-compose-refresh-audit.md`](native-compose-refresh-audit.md): source-backed UI wiring map,
  updated with the current Settings and App updates routes.
- [`upstream-README.md`](upstream-README.md) and [`sonora/`](sonora/): upstream material and
  protocol references, not statements that every referenced feature is implemented by Trosic.
