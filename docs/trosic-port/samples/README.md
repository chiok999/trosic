# Deezer response samples

> **Status as of v1.8.2:** still current. The four Explore endpoints and the genre-artists route
> below are exactly what `DeezerApi.fetchExplore` and `DeezerApi.genreArtists` request today
> (`core/deezer/DeezerApi.kt`), and all ten fixtures are still on disk. Re-capture only if a
> request's parameters change.

Captured 2026-11-24 UTC with `functions.fetch_page` from the public Deezer JSON API. The JSON fixtures are trimmed subsets of the returned bodies: values and field names are genuine; large descriptions, unneeded siblings and signed preview URLs were removed. They are evidence for model shape, not stable catalogue snapshots. All fixture files passed `python3 -m json.tool` before model work.

| Fixture | Captured URL | What it verifies |
| --- | --- | --- |
| [chart-tracks.json](chart-tracks.json) | `https://api.deezer.com/chart/0/tracks?limit=6` | Track ID/title/link, numeric `duration`, boolean `explicit_lyrics`, position, nested artist and album IDs/titles, and `picture_medium`/`picture_xl` + `cover_medium`/`cover_xl` image keys. Five of the six returned items are included; position 4 is omitted from the trimmed sample. |
| [chart-albums.json](chart-albums.json) | `https://api.deezer.com/chart/0/albums?limit=5` | Album IDs/titles/links, position, explicit flag, cover sizes and nested artist images. All five returned entries are included. |
| [chart-artists.json](chart-artists.json) | `https://api.deezer.com/chart/0/artists?limit=6` | Artist IDs/names/links, position and picture sizes. All six returned entries are included. |
| [chart-podcasts.json](chart-podcasts.json) | `https://api.deezer.com/chart/0/podcasts?limit=4` | Show ID/title/link, `available`, numeric `fans`, picture sizes. All four returned entries are included; long descriptions are omitted. |
| [genres.json](genres.json) | `https://api.deezer.com/genre?limit=20` | First 20 genre entries from the returned response, with IDs/names and `picture_medium`/`picture_xl`. The special `All` row has an empty image hash and is not rendered as an openable genre. |
| [genre-132.json](genre-132.json) | `https://api.deezer.com/genre/132` | Full small genre object (`Pop`) and image URLs. |
| [genre-132-artists.json](genre-132-artists.json) | `https://api.deezer.com/genre/132/artists?limit=3` | Three real artist entries from the Pop genre; verifies artist IDs, names and picture sizes. |
| [artist-246791.json](artist-246791.json) | `https://api.deezer.com/artist/246791` | Public artist detail, including `nb_fan` and `nb_album`. |
| [album-1125768002.json](album-1125768002.json) | `https://api.deezer.com/album/1125768002` | Public album detail, including `nb_tracks`, numeric `duration`, release date, artist and cover fields. Nested arrays are omitted. |
| [editorial-releases-empty.json](editorial-releases-empty.json) | `https://api.deezer.com/editorial/0/releases?limit=1` | Genuine empty response (`data: []`, `total: 0`); not a usable New Releases feed. |

The live track response includes a signed `preview` URL, but that URL failed with HTTP 500 when fetched. It was omitted because the signature expires and its playable length was not verified; previews are not used for app playback. Public `duration` is numeric (209 on a track; 2626 on an album) and consistent with seconds, but no independent unit check was available, so the new chart UI does not format that field as a duration. `/infos` returned `open: true`, `country: US` and `has_podcasts: true` during reconnaissance, but no fixture was retained and no region label is inferred from it.

`/chart/0/tracks?limit=1&country=MW` returned the same first track ID as the unqualified chart route. That does not establish country-specific semantics; the UI labels the feed neutrally and does not claim it is Malawi-specific or global. `/editorial/0/releases` was empty. No 429 response was observed, so live rate-limit behavior remains unverified. The native app does not make browser CORS requests.

## App consumption

The current Explore client requests `/chart/0/tracks?limit=6`, `/chart/0/albums?limit=5`, `/chart/0/podcasts?limit=4`, and `/genre?limit=20`; each has a matching fixture above. When a user opens a returned genre, it requests `/genre/{id}/artists?limit=3`; the fixture verifies that response shape for genre 132 (Pop). The saved `chart-artists.json`, artist/album detail, `/infos`, and empty editorial fixtures are reconnaissance evidence, not endpoints currently requested by this Explore screen. Chart track playback is resolved through the app's existing authenticated `song.getListData` gateway method, not through a public preview; authenticated request bodies were not live-captured.

Authenticated `gw-light.php` and lyrics GraphQL calls were not captured live because no account session was supplied. Their existing app data and request paths remain unchanged; the samples here are for the new unauthenticated public Explore additions only.
