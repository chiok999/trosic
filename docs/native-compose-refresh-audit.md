# Native Compose refresh: reference and wiring audit

> This feature map was updated for the v1.10.63 source. It describes source wiring, not proof that
> every interaction has been tested on physical devices. See [`docs/current-state.md`](current-state.md)
> for the full current-state and CI limitations.

Reference reviewed: `/tmp/arena-coding-uploads/deezer_mobile_home (1).html`.

## What the HTML actually does

The HTML is a visual prototype, not a service-backed client. Its JavaScript declares the artist, playlist, mix, podcast, and player data in local arrays (for example, `favouriteArtists`, `weekndProfileData`, and `sampleQueue`); it contains no fetch/XHR/API calls. Several visible actions only call `showToast` (including “View all”, quizzes/concerts, playlist creation/sorting, and artist sharing). Its player changes DOM labels and cycles a fixed sample queue; it does not start audio. The static Weeknd biography, similar artists, discography, and playlists are also mock data.

The Compose port therefore uses the HTML for layout cues only. It does not import those sample names, artwork, counts, or fake actions.

## Feature-to-implementation check

| Reference area | Native implementation and data source | Wiring check |
| --- | --- | --- |
| Brand header | The supplied music-note app icon and `Trosic` wordmark are rendered from generated `R.drawable.trosic_brand_icon` and `R.drawable.trosic_wordmark` artwork; no Deezer logo/wordmark is shown. | Search, theme, and profile controls remain native actions. |
| Home feed / “For you” | `DeezerApi.homePage()` (`page.get`, `PAGE=home`) supplies sections and items at runtime. | Cards open their corresponding album, artist, playlist, channel, Flow, smart track list, or show. “View all” is only rendered when the service returns a target. |
| Explore | `DeezerApi.getChannel("channels/explore")` supplies the page. Static decorative category cards were removed. | Service section targets open channels; search submits through `BrowsePresenter.search()`. |
| Search | `DeezerApi.search()` supplies tracks, albums, artists, playlists, shows, and episodes. | IDs route to details; playable tracks and direct-stream episodes enter the Media3 queue. Results containing only shows/episodes are not treated as empty. |
| Library | `getAlbums()`, `getArtists()`, `getPlaylists()`, and the account’s favourite-track playlist supply the lists. | Section tabs fetch their service-backed list; the text filter is applied to those returned items. No mock “recently played” sort/create controls are presented. |
| Artist detail | `deezer.pageArtist` supplies the artist, top tracks, and albums. | Album cards open album detail; available tracks queue and play. The HTML’s static biography/similar-artist/playlist panels are not fabricated in the native UI. |
| Shows / podcasts | `deezer.pageShow` supplies episodes for a show; search and home show tiles use the same live models. | Show pages list episodes and direct episode URLs are played through Media3’s normal HTTPS data source. |
| Mini/full player | Reads the actual Media3 session and current queue, not the HTML’s `sampleQueue`. | Expand, play/pause, next, seek, lyrics, and queue controls act on the player session. |
| Settings | `TrosicSettingsPage` hosts the existing settings controls as a full-screen page; values are supplied by the app settings store and live player/session state. | Back, settings controls, and scrolling remain in the full-screen destination. A non-consuming hit-test fence blocks fall-through without cancelling child gestures. |
| App updates | `AppUpdatesScreen` checks the repository's GitHub releases and hands the selected APK to Android's package installer. | Separate full-screen, scrollable destination with back navigation; install still requires user confirmation in Android. |

## Verification added

`BrowsePresenterTest` covers Explore/channel navigation, live artist profile data, Flow, smart-track-list, show episode loading/back navigation, and show/episode search results. UI rows with missing IDs or missing stream URLs are disabled rather than presented as working actions. The release app has no shipped sample catalogue. Synthetic feed records exist only in the debug screenshot fixture, are not real account data, and are guarded by the fixture-isolation checks so they cannot enter a release APK. CI has source tests and a Settings/App updates navigation guard, but it does not automate every touch/scroll on those pages.
