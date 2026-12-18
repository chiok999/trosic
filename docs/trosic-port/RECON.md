# Trosic v3 native port — historical reconnaissance

Date of original survey: 2026-11-24 (UTC)

This document records the initial Phase 0 survey of the supplied `trosic.html` and Android tree, plus
notes from the port at the time. It is historical, not a description of the current branch or a live
implementation checklist. The native port has advanced; use [`../current-state.md`](../current-state.md)
for current app facts and verification limits.

## 1. Project and runtime

- **Application:** Android-native Kotlin, one `ComponentActivity`, Jetpack Compose / Material 3. This is not a Flutter app and does not host the HTML in a WebView.
- **Modules:** `android/app`, `android/core/{crypto,stream,deezer,lyrics}`. Playback/decryption and the Deezer/lyrics logic are separate from Compose. The core modules have JVM unit tests.
- **UI state and routing:** `MainActivity.kt` owns the activity lifetime, `MediaController`, presenter and settings. `BrowseApp` in `android/app/src/main/java/app/trosic/ui/Screens.kt` collects `BrowsePresenter.state`. `BrowseState` is a sealed state model in `android/core/deezer/.../BrowsePresenter.kt`; `BrowsePresenter` owns the in-memory route stack and caches, and provides `back`, tab, search and detail actions. The screens do not own API calls.
- **Styling:** `TrosicTheme` in `ui/Theme.kt` supplies Material color schemes and typography. Reusable art, tiles, rows and the mini-player are in `ui/Components.kt`; vector icons are in `ui/Icons.kt`; `ui/Player.kt` contains the full player. Theme choice is persisted by `SettingsStore` through the compatibility-preserving `SettingsFile` JSON writer.
- **Build prerequisites:** JDK 17 and Android SDK / compile SDK 35. Gradle Wrapper 8.12 is in `android/gradle/wrapper`.
- **Build/test commands (from `android/`):**
  - `./gradlew clean`
  - `./gradlew test` (JVM/core unit tests)
  - `./gradlew :app:lintDebug`
  - `./gradlew :app:assembleDebug` / `./gradlew :app:assembleRelease`
  - `./gradlew :app:installDebug` requires a connected Android device or emulator.
  Kotlin type checking is part of Gradle compilation; there is no separate Kotlin typecheck script. CI uses the module unit-test tasks, `:app:lintDebug`, and both APK assemble tasks.
- **Current sandbox gates:** `./gradlew test` was attempted once and stopped before Gradle because `JAVA_HOME` is unset and no `java` executable is installed. JDK 17, Android SDK, emulator and `adb` are not available here, so Kotlin compilation, lint, APK builds, install, screenshots and 390×844 comparison cannot run in this sandbox.

## 2. Deezer client and state sources

`android/core/deezer/.../DeezerApi.kt` is the existing client. It is the only client to extend; no replacement client is warranted.

| Route | Existing behavior |
| --- | --- |
| `https://www.deezer.com/ajax/gw-light.php` | Private gateway. Sends the account ARL cookie, session cookies and CSRF token. Used for account/session, home/channel, Flow, search, library and detail data, favourites and mutations. |
| `https://api.deezer.com` | Existing public, unauthenticated JSON path now extended by sample-backed Explore reads: chart tracks/albums/podcasts, genres, and genre artists. Public metadata never supplies the app's stream credentials; chart playback resolves the ID through the existing private gateway before using Media3. |
| `https://pipe.deezer.com/api/` | JWT-authenticated GraphQL used by the existing lyrics lookup; the client falls back to the legacy lyrics gateway. |

Requests use the existing `Http` abstraction and the gateway's `HttpURLConnection` path remains synchronous on the presenter's IO dispatcher. The gateway handles `VALID_TOKEN_REQUIRED` by reauthorizing and retrying once; authorization is single-flight. The new public Explore path has a five-minute per-URL TTL, same-path single-flight deduplication, bounded retries for network errors/429/5xx with `Retry-After` support, and a cancellation handle that disconnects an active public request. These policies are implemented but not yet Gradle-tested, and no live 429 response was observed. Search now debounces keystrokes and discards stale results; its existing private-gateway socket request is still blocking and is not forcibly disconnected mid-call. The presenter retains home/explore/channel/library/search results in memory; the lyrics subsystem has its own on-disk cache and Coil handles artwork loading. There is no browser CORS path in this native app.

Models in `core/deezer/Models.kt` remain private-gateway models. `PublicBrowseModels.kt` adds separate models based only on the saved public samples; these preserve public track duration as an unformatted numeric value. The captures verify `explicit_lyrics`, `picture_medium`/`picture_xl`, `cover_medium`/`cover_xl`, and podcast `fans`. Private fields such as `EXPLICIT_LYRICS`, `NB_FAN`, and private duration formatting remain existing parser behavior, not newly live-verified here. `ImageDetails` builds existing CDN URLs at 1000×1000 and 140×140 from private picture hashes.

Existing network actions include `homePage`, `getChannel`, `flow`, `search`, `track`, `album`, `artist`, `playlist` / `fullPlaylist`, `getPlaylists`, `getAlbums`, `getArtists`, `getFavoriteTrackIds`, favourite add/remove, playlist mutations, listen reporting, and show episodes. The home/channel and search pages are already parsed into real typed models; their contents may differ by account, region and Deezer response.

## 3. Existing app features and gaps found

| Feature | Present source / truth | Recon result |
| --- | --- | --- |
| Playback | `playback/PlaybackService.kt`, `ui/PlayerState.kt`, `ui/Player.kt` | Real Media3 player/session, Deezer stream resolver and state/position. No public-preview fallback. |
| Queue | `QueueStore.kt`, `PlaybackService.kt`, `ui/Player.kt` | Queue is persisted/restored from the app's existing playback file; `PlayerActions` can play, jump, remove, seek, shuffle and cycle repeat. `QueueList` is an in-player panel, not a separate tab. |
| Lyrics | `core/lyrics`, `ui/Lyrics.kt`, `Player.kt`, `MainActivity.kt` | Real provider lookup, persistent lyrics cache, synchronized line highlighting, tap-to-seek and plain/instrumental/no-result states. Keep this implementation. |
| Favourites | `DeezerApi.kt`, `BrowsePresenter.showFavourites/removeFavouriteTrack`, `FavouritesScreen` | Standalone tab now reads the account's loved-tracks playlist, plays/shuffles only tracks with real stream credentials, and verifies a removal against a refreshed playlist. Adding favourites from other screens and an all-tracks explicit policy are still not wired. |
| Listening history | `DeezerApi.logListen` exists; old Dart history used local cache | No native history store/list is wired and `logListen` has no current caller. A new history UI cannot claim data until an app-owned store is connected to real player transitions. |
| Downloads | `DownloadService.java`, `DownloadsDatabase.java`, `Download.java`, `Deezer.java` | A real legacy download worker/database is present. No Compose download list/action or service-binding UI is present. Any new download button must use this service, not a notification-only imitation. |
| Settings | `SettingsStore.kt`, `core/deezer/SettingsFile.kt`, `ui/SettingsScreen.kt` | Shared settings JSON preserves unknown legacy keys. Wi-Fi/mobile stream qualities, theme and sign-out are wired. No current UI/API for cache controls, data saver, explicit filtering, autoplay, haptics, notifications, crossfade or normalisation. |
| Themes | `ui/Theme.kt`, `SettingsTheme`, `SettingsFile`, bundled font resources | System/Dark/Light remain persisted and follow system mode. The HTML palette and Manrope/Outfit static font weights are now translated into Compose resources; visual fidelity still needs a device comparison. |
| Album / playlist | `BrowsePresenter.openAlbum/openPlaylist`, `ui/Screens.kt:DetailScreen` | Real detail pages and tracks exist; artist/owner metadata and the `library` flags are modelled. Save/remove is not currently presented in the detail UI. |
| Artist | `BrowsePresenter.openArtist`, `ui/Screens.kt:ArtistProfile` | A real artist profile, albums and top tracks already exist. Route artist targets to this screen rather than synthesizing one. |
| Explore | `BrowsePresenter.showExplore`, `DeezerApi.publicExplore/publicGenreArtists`, `ExploreScreen`, `PublicGenreScreen` | Combines the existing account-backed `channels/explore` feed with sample-backed public chart tracks/albums, genres, podcasts, and a genre-artist route. Chart tracks resolve through the existing private track endpoint before playback; no public preview fallback. New Releases is omitted because the sampled editorial endpoint was empty; duration text is omitted because public units were not independently verified. |
| Local file import | No importer/picker in the native app tree | No local-file library feature or MP3 import screen was found. The playback source can handle ordinary file/HTTPS items, which is not itself an import flow. |
| Output device / cast | Media3 session exists; no route picker or Cast integration in app UI/dependencies | No current in-app output-device feature. Do not show a nonfunctional control. |
| Sleep timer | No timer in the Compose player or playback service | Not present; a real background-capable service command would be needed. |
| Account identity | `DeezerApi.userName`, `userId` | Available after gateway authorization; current Compose shell does not show an avatar/user name. |
| Loading / errors | `BrowseState` errors, spinners, empty/error rows, player error | Some states already exist. Per-screen placeholder/skeleton treatment and offline-specific copy are not consistently present. |

The supplied HTML includes seven embedded font-face declarations (Manrope 400/500/600/700 and Outfit 600/700/800), 45 inline SVG symbols, dark/light token sets, and a mobile layout capped at 430 CSS pixels. Its catalogue, stored preferences, favourites, queue and playback progress are illustrative only and are not application data. No part of those arrays, browser storage or timer logic is a source of truth.

## 4. HTML-to-native screen, component and control map

`NEW` means the behavior/component is not present in the current native tree and must either be added against a real app service or omitted with a blocker. The exact per-control outcome is tracked again in the final status report.

| HTML surface / component | HTML control or interaction | Existing native mapping / implementation target |
| --- | --- | --- |
| App shell / header | T mark and brand | Existing launcher mark resource and `HomeHeader`; adapt shell styling in `Screens.kt`/`Components.kt`. |
| App shell / header | Search button | Home and Explore open the full-screen Compose search overlay; `BrowsePresenter` keeps the previous route and debounces input. Search is not a bottom tab. |
| App shell / header | Theme button | `SettingsTheme`, `SettingsStore`, `TrosicTheme`; direct header toggle is `NEW` presentation over this real setting. |
| App shell / header | Account avatar opens settings | Account is in `SettingsScreen`; use authorized account data where available. |
| Home | Hero and play button | `BrowseState.Home`, parsed `HomePage.sections`, `HomePageItem` and `HomePageItemType.FLOW`; real Flow/details route through `BrowsePresenter.open`. A hero track count/duration requires a real track list, not HTML literals. |
| Home | Mode chips: Flow / Favourites / Recently played / Workout / Chill | Flow exists through `DeezerApi.flow`; loved tracks through library; native history is `NEW`; mood modes need verified real Deezer content. Do not make unsupported chips active. |
| Home | Favourite-artist rail / See all | `DeezerApi.getArtists` and existing artist profile; rail composition is `NEW` and must use actual library/profile data. |
| Home | Made-for-you rail / See all | Use actual home-page sections/items only; any separate rail is `NEW` and must not manufacture recommendations. |
| Home | Mixes rail / See all | Existing `flow`, `smartTrackList`, home-page section and channel routes; only real items are openable. A separately labelled rail is `NEW`. |
| Home | Fresh-picks rail / See all | Real parsed `HomePage.sections` / channel targets; no hardcoded catalogue. |
| Home | Explore-by-category tiles / All categories | `BrowsePresenter.showExplore`, `FeedSection`, `CategoryGrid`, channel paths from the response. |
| Explore | Search entry | `BrowsePresenter.showSearch` / `search`; existing. |
| Explore | Chart rows / playback / See all | `/chart/0/tracks?limit=6` is wired from the saved sample; chart metadata is real. Taps resolve `song.getListData` through the existing private gateway and play only when Media3 credentials are present. Public duration is left unformatted (units unverified); a separate See all chart page is not implemented. Region is left unlabeled because `country=MW` semantics were not established. |
| Explore | New-release cards / See all | `/editorial/0/releases?limit=1` was captured empty, so the UI does not mislabel chart albums as new. A truthful “Top albums” carousel uses `/chart/0/albums?limit=5`; no separate See all route. |
| Explore | Genre tiles / See all | Real `/genre?limit=20` names/images are displayed; a tile opens `/genre/{id}/artists?limit=3` and then the existing private artist detail. The special `All` entry is not presented as an openable tile. |
| Explore | Podcast cards / See all | Four captured `/chart/0/podcasts?limit=4` cards link to their real HTTPS Deezer show page; native podcast episode detail still uses the existing account search/show route. No separate See all page. |
| Explore | Explore-all grid | Full grid of returned public genres plus the existing account-backed explore channel sections; category names are not hardcoded from the prototype. |
| Library | Header/count, new-playlist button | `BrowseState.Library` and `getPlaylists`; creation API `DeezerApi.createPlaylist` exists but has no native UI (creation sheet is `NEW`). |
| Library | Sort cycle / playlist search / All-Personal-Added-Other filters | Search field exists only for the current library tab; sort/filter are `NEW`. Classification can use real playlist/album owner/library model fields only; do not infer labels when fields are absent. |
| Library | Two-column playlist/album grid | Existing library tabs and `ResultRow`; grid is `NEW` composition over real `getPlaylists` / `getAlbums` results. |
| Library | History / Favourites / local files / Top tracks system rows | Favourites route can use loved tracks; history and local-file import are not present; Top charts is not present. Local-files target is blocked. |
| Favourites | Hero/count, Play, Shuffle | `BrowseState.Favourites` and `FavouritesScreen` load the loved-tracks playlist; play/shuffle queues only tracks with the existing stream tokens. |
| Favourites | Remove-heart per row / empty Explore action | Presenter serializes removals and verifies the refreshed Deezer playlist before updating the screen; empty state routes to real Explore. Adding hearts elsewhere is still blocked/unwired. |
| Queue | Current item, Up next, row jump | Existing `PlayerSnapshot`, MediaController queue and `PlayerActions.jumpTo`; style and standalone route are `NEW`. |
| Queue | Clear keeps current | `PlayerActions.clearQueueKeepCurrent` now removes all real queue entries except the current Media3 item; the in-player queue panel exposes Clear when applicable. It is not yet a standalone bottom-tab route. |
| Album / playlist detail | Back, label, art, title, creator, count, duration | Existing `BrowseState.Detail` and `DetailScreen`; adapt to the HTML layout using model fields. |
| Album / playlist detail | Play / Shuffle | Existing Media3 queue actions; shuffle toggle exists on `PlayerActions`, but queue shuffling must preserve a real queue. |
| Album / playlist detail | Save / Saved | Add/remove album/playlist API methods exist; UI/presenter wiring is `NEW`. |
| Album / playlist detail | Track rows / track menu | Existing `TrackRow` and stream-resolved playback; track action sheet is `NEW`. |
| Artist | Artist tile / route | Existing `ArtistProfile` via `BrowsePresenter.openArtist`; use actual artist IDs, not a toast. |
| Search overlay | Close, input, debounce, stale query | Full-screen `SearchScreen` has a close/back action; presenter waits 250 ms, cancels pending debounce jobs and prevents stale responses from replacing current results. Private gateway calls already in a blocking socket read may finish in the background. |
| Search overlay | Recent-play suggestions / Clear | Local recent-play storage is absent natively; `NEW`, only after a real transition store is connected. |
| Search overlay | Browse all / track, artist, playlist results | Existing search models include tracks, albums, artists, playlists and shows; row/order styling is `NEW` UI. |
| Settings sheet | Playback toggles | Only existing playback behavior can be exposed. Autoplay, gapless, crossfade, normalisation and haptics have no current UI-backed implementation. |
| Settings sheet | Quality / theme | Existing Wi-Fi/mobile quality tiers and System/Dark/Light settings; adapt labels only when the actual mapping remains explicit. |
| Settings sheet | Reduce motion / data saver / cache limit / clear cache | No matching native preference/effect is currently wired; new actions need a real implementation or are omitted. |
| Settings sheet | Notifications / privacy / sign out | Android notification permission and sign-out exist; no preference for per-source notifications/history/personalisation exists. Do not add inert toggles. |
| Section sheet | Full-list sections and artist/history grids | `BrowsePresenter.openChannel` and existing browse/detail routes; bottom sheet is `NEW` UI. History section is blocked until history storage exists. |
| Track-action sheet | Favourite add/remove | Existing Deezer API calls; presenter/UI wiring is `NEW`. |
| Track-action sheet | Play next / add to queue | Existing MediaController queue; `PlayerActions` can be extended to insert at the current index. |
| Track-action sheet | Add to playlist | `DeezerApi.addToPlaylist` exists; picker and result/loading states are `NEW`. |
| Track-action sheet | Share | Native `Intent.ACTION_SEND` and a Deezer track URL can be supplied from a real track ID; UI action is `NEW`. |
| Track-action sheet | Download | Existing `DownloadService` and database, but native request/binding UI is absent; integrate with the service rather than simulate success. |
| Track-action sheet | Go to artist | Existing `BrowsePresenter.openArtist`; requires real artist ID from `Track.artists`. |
| Mini-player | Art/title/artist/progress and expand | Existing `MiniPlayer`, `PlayerSnapshot`, and position ticker reading the real MediaController. Add like action only with real favourites wiring. |
| Full player | Minimise, title, art, seek/times, shuffle/previous/play/next/repeat | Existing `NowPlayingScreen`, `PlayerSnapshot`, `PlayerActions`; keep the real engine. Repeat currently cycles Off/All/One, which is richer than the design's single state. |
| Full player | Flip artwork / synchronized lyrics | Existing lyrics panel and provider are more capable; adapt container without replacing lyrics or inventing lines. |
| Full player | Queue | Existing `QueueList`; can remain the real queue panel. |
| Full player | Share | Native share action is `NEW`. |
| Full player | Cast/output | No output-route integration; blocked and must be omitted unless an existing route API is added. |
| Full player | 30-minute sleep timer | No current timer; needs a service-owned/background-capable timer or is blocked. |
| Bottom tabs | Home / Explore / Library / Favourites | `TabBar` now has the four requested tabs. Favourites is its own presenter state; search opens as an overlay rather than replacing the Favourites slot. |
| Common rows/cards | Open, play, loading art, explicit badge | Existing `Tile`, `CoverArt`, `TrackRow`, `ResultRow` and `Track.explicit`; image sizes and explicit data are existing private-model assumptions pending live samples. |
| Common states | Loading, error, empty, offline | Existing `BrowseState` errors/spinners/empty rows; add matching stable layouts and explicit offline state without fabricated content. |
| Common feedback | Toasts, scrim, sheet dismiss, back | Native snackbar/dialog and `BackHandler`/presenter back exist in pieces; new sheet/toast controller is `NEW`. |

## 5. Phase 1 evidence and constraints

- The earlier direct `curl` attempts to `api.deezer.com` and `www.deezer.com` failed during TLS setup. A later `functions.fetch_page` call did return public JSON bodies. Trimmed, genuine response subsets and their requested URLs are now saved under [`samples/`](samples/README.md), before any app-source or endpoint/model wiring edits.
- The live public captures verify: `/chart/0/tracks` includes numeric `duration`, boolean `explicit_lyrics`, nested artist/album IDs and `position`; public image sizes include `picture_medium`/`picture_xl` and `cover_medium`/`cover_xl`; artist detail uses `nb_fan` and `nb_album`; album detail uses `nb_tracks` and numeric `duration`; chart podcasts use `fans` and `picture_medium`/`picture_xl`. The captured track duration is 209 and album duration is 2626, consistent with seconds. These samples do not verify private-gateway field casing.
- `/editorial/0/releases?limit=1` returned `{\"data\":[],\"total\":0}`, so that response cannot back a New releases rail. `/chart/0/tracks?limit=1&country=MW` returned the same first track ID as `/chart/0/tracks?limit=1`; this alone does not establish a country-specific chart. The route's region semantics still need confirmation before labelling it Global or country-specific.
- The `preview` field was present in the live track response, but its signed audio URL failed to fetch with HTTP 500. Preview length (including whether it is exactly 30 seconds) is unverified; public previews will not be used for app playback. The Android app is native, so browser CORS does not apply. No 429/rate-limit response was observed, so rate-limit behavior remains unknown.
- The existing app's model tests and old Dart history are code/test material, **not** live response samples. They cannot be substituted for the required public captures. Authenticated `gw-light.php`, pipe GraphQL, Flow, favourites/library mutations, and account-scoped channels were not called live because no account session was supplied; their current code paths remain unchanged.
- ReFreezer's GitHub release metadata is accessible; its APK asset download redirects to a release-assets host unavailable in this environment. Sonora source and the historical Trosic Dart source are available for behavior/reference review. `NOTICE` records the GPL-3.0 obligations and attribution; preserve it and do not copy assets/code without its license/provenance.

## 6. Port constraints to carry forward

1. Existing state, auth, playback, queue, lyrics, library/favourite API, downloads, settings storage and detail routing remain authoritative.
2. No prototype catalogue, browser persistence, timer ticker or hardcoded account data is ported. Where current services cannot support an HTML control, omit it and record the exact blocker.
3. Reuse actual artwork/model values. Do not draw the prototype's decorative cover text/shapes over real album art; missing/loading art can retain a same-size visual fallback.
4. CSS colors/typography and static Manrope/Outfit font files are now represented in Compose; component-by-component visual fidelity and font rendering remain unverified until a device capture is available.
5. Public sample-backed Explore, Favourites, search debounce/overlay, and queue-clear wiring are in source. Gradle tests/lint/build, device screenshots, HTML comparison, and several UI/service integrations remain open.

## 7. Work completed since the initial survey and remaining gates

- Added static Manrope 400/500/600/700 and Outfit 600/700/800 TTF assets plus OFL notices. `fontTools` confirmed static outlines/glyph maps; no Android font resource/build verification is available yet.
- Updated Material 3 light/dark colors and typography, image sizes/borders, mini-player surface and pills. The SVG icon paths and much of the existing layout are still Compose-native approximations, not a verified pixel match.
- Added `PublicBrowseModels.kt`, `DeezerApi.publicExplore/publicGenreArtists`, five-minute URL cache, per-path single-flight, bounded retry/backoff, and cancellable public requests. The public chart/genre additions use only the captured sample fields and do not use public previews.
- Added public Explore sections, genre-to-artist navigation, a four-tab Home/Explore/Library/Favourites bar, a real loved-tracks page with verified removal, a full-screen debounced search overlay, and a Media3 clear-queue action that keeps the current item.
- `./gradlew test` was attempted from `android/` and stopped before Gradle started: `JAVA_HOME is not set and no 'java' command could be found in your PATH`. The same environment has no Android SDK/emulator/adb, so lint, APK builds, install, screenshots, and 390×844 comparison remain unrun.
- Remaining data/feature blockers: the editorial releases capture was empty; global-vs-country chart semantics were not established; public duration units and preview length remain unverified; authenticated gateway fields/mutations were not captured live; no native history, local-file importer, favourites-add UI, explicit-content policy, cast/output route, sleep timer, track-action sheet, download binding UI, or system library categorization exists.
