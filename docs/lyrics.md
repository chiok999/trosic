# Lyrics

Trosic used to show whatever Deezer's own lyrics endpoint returned for a track. It now runs
a proper lyrics pipeline, ported from [Sonora](https://github.com/sonorahq/sonora) (GPL-3.0,
same licence as this project — see `NOTICE`): several sources are asked in parallel, the
sheets are matched against the track, ranked, de-duplicated, and the winner is cached.

## Entry point

The player's lyrics button used to be enabled only when *Deezer* advertised a lyrics object
for the track (`track.lyrics?.id != '0'`), which it does for a minority of tracks — so the
button looked dead exactly where the other sources had something. It is now enabled
whenever a track is playing; the screen reports "no lyrics found" itself.

Related: `Track.fromMediaItem` decoded `extras['lyrics']` without checking it, and queue
entries written for tracks without Deezer lyrics carry the literal string `"null"`. Decoding
that threw while the player was building. `LyricsFull.fromMediaItemExtras` now treats a
missing, null or corrupt payload as "no lyrics".

## The screen (`lib/ui/lyrics.dart`)

Full-screen, on a bed of the track's own artwork, laid out like the reference:

* **Header** — close chevron, 44 px rounded artwork, title/artist (single line each), then
  the timing menu and a visualizer toggle. The provider name is *not* here: it sits small and
  quiet under the sheet.
* **Bed** — the artwork blurred once (sigma 40) inside a `RepaintBoundary`, under a slow
  mesh of two or three `PaletteGenerator` colours drifting on a 26 s cycle, then a flat 62%
  scrim and a vertical falloff. Both artwork and mesh cross-fade in 700 ms on a song change.
  No artwork → a deep crimson/violet gradient, the same default mood.
* **Sheet** — the active line is 1.4x, white, w800, with a soft white glow; neighbours sit
  at 40% and 25% opacity, then 15% and 8% (`lineOpacity`). With *Blur inactive lines* on,
  the three nearest lines are blurred at sigma 1.4 / 2.2 / 3.0 (`lineBlurSigma`) — beyond
  that the blur is skipped entirely, because at 8% opacity it is invisible and every blurred
  line is its own GPU layer. The active line fills word by word (sung white, upcoming 50%).
  Top and bottom edges dissolve under a gradient mask.
* **Instrumental breaks** — three dim dots breathing on a 2.6 s cycle.
* **Player** — thin progress bar (accent over 25% white, tap or drag to seek), elapsed and
  total times, previous / play-pause / next. No box, no divider: it floats on the bed.
* **Motion** — auto-scroll keeps the active line at 38% of the area, 420 ms `easeOutCubic`;
  size, colour and opacity animate over 350 ms. A manual scroll pauses following, shows a
  *Back to the song* chip, and resumes after four seconds.

Layout numbers, colours and durations live in `lib/ui/lyrics_style.dart` (`LyricsTokens`)
together with the `LyricsLineView` widget, so the sheet and the live preview in **Settings →
Lyrics appearance** cannot drift apart. The blur is deliberately *not* animated: a 350 ms
blur transition on six layers is exactly the per-frame recomputation this screen cannot
afford, and the change is only visible at the moment the active line moves.

Long lines wrap at a 760 px measure; unsynced sheets render as selectable text; a sheet
with nothing in it says so; system font scale is honoured and capped at 1.3x so a line can
never grow off screen.

## Flow

```
open the lyrics screen
        │
        ▼
LyricsService.lookup(trackId)          lib/lyrics/service.dart
        │  file + memory cache hit? ──► show it
        ▼
every enabled provider is searched in parallel (lib/lyrics/providers.dart)
        │   Deezer (100) · Apple Music (180) · Musixmatch (35) · LRCLIB · NetEase · KuGou
        ▼
rank(hits)                             lib/lyrics/rank.dart
        │   wrong song → dropped · synced > plain · truncated → demoted
        ▼
winner → LyricsCache → converted to the app's own `Lyrics` model → screen
```

## Providers

| Provider | Endpoint | Word timing | Notes |
|---|---|---|---|
| `Deezer` | the app's existing `lyrics()` call | no | trust 100, the catalogue we actually play |
| `Apple Music` | `lyrics-api.binimum.org` → TTML sheet | **syllables** | trust **180**, the highest: Apple's own sheets, retried without the album when the catalogue has no album match |
| `Musixmatch` | `apic-desktop.musixmatch.com/ws/1.1/macro.subtitles.get` | **richsync** (syllables) | trust 35. Anonymous but tokenised: one token from `token.get` (rejecting `UpgradeOnly`), requests spaced 1500 ms, and a 401/402/403/429 sleeps the provider for 600 s instead of retrying. **Off by default** — see below |
| `LRCLIB` | `GET lrclib.net/api/search` | enhanced LRC only | free, no key, best coverage for Western tracks |
| `NetEase` | `music.163.com/api/search/get` + `/api/song/lyric/v1` | YRC | keeps the 3 songs closest in length |
| `KuGou` | `mobiles.kugou.com` search → `lyrics.kugou.com` | KRC | base64 → 4-byte header → XOR → zlib; keeps 4 songs, 2 sheets |

Every hit carries the *provider's* title/artist/album/duration, which is what makes the
matching step possible — a sheet that comes back for a different recording is thrown away
instead of being shown against the wrong song.

## Ranking rules (`lib/lyrics/rank.dart`)

1. **Matched**: title alike (folded, brackets and ` - suffix` ignored, containment allowed
   when the shorter is at least half of the longer), artist alike (whole string or any
   single name), and duration within 10 s when both sides know it.
2. **Grade**: 3 word-timed (only when word-timed sheets are preferred), 2 synced, 1 plain,
   0 truncated (a timed sheet that stops before 60 % of the track). `-1` = unusable.
3. **Order**: grade ↓, then the user's provider order, then score ↓, then source name.
   Score = trust + duration-drift bonus + title/artist/album bonuses + 200 for synced
   (+400 for word-timed) − 500 when truncated.
4. **Dedupe**: same kind + same folded text = same sheet, best-ranked copy survives.
5. **Instrumental**: a source that only says "instrumental" is kept, but never beats a
   sheet with text; sheets of shouted `AHHHH!!!` placeholder lines are rejected.

## Latency

`LyricsService.budget` (4.5 s) caps the whole fan-out: each provider future gets that long,
so a single slow or hanging source cannot keep the screen on its spinner. Providers that
miss the deadline are simply absent from the ranking.

## Cache (`lib/lyrics/cache.dart`)

`lyrics_cache.json` in the app support directory, capped at 400 tracks, with the 16 most
recent kept in memory. Writes are debounced by 800 ms so a track transition does not hit
the disk. Deleting the file simply forces a fresh lookup; nothing else depends on it.

A **miss is cached too** (6 hours): without it, a track no source has lyrics for would
re-ask every provider on every open. Sheets live for 60 days.

## Live check

`test/live_lyrics_test.dart` hits the real endpoints for three known tracks (a Western hit,
a Japanese hit and a catalogue staple) and writes a per-provider summary. It only runs when
`LIVE` is defined — `flutter test test/live_lyrics_test.dart --dart-define=LIVE=true` — and
CI runs it on every push as an informational step whose summary lands in an annotation. The
unit tests use synthetic sheets, so this is the only thing that proves a provider's field
names still match reality.

## Adding a provider

1. Implement `LyricsProvider` (`name`, `trust`, `search`) in `lib/lyrics/providers.dart`.
2. Return hits with real metadata from the source — the ranking relies on it.
3. Add it to the list in `LyricsService`'s constructor.
4. Add a parser test in `test/lyrics_test.dart` if it brings a new sheet format.

The Apple path is: search the catalogue with title/artist/album/duration → retry without the
album if nothing came back → sort so `timing_type` `word`/`syllable` come first → fetch the
first `https://` sheet → `lib/lyrics/ttml.dart` parses it (`<p>` = line, timed `<span>` =
syllable, `ttm:role="x-bg"` background vocals kept out of the line text, `ttm:songwriter` =
writers) → one hit with trust 180.

Provider order is exposed as `LyricsService.priority` and providers can be switched off via
`LyricsService.disabled`; the settings screen does not show these yet.

## Not ported yet

Sonora's Subsonic, Jellyfin, Spotify, YouTube Music and local-file providers are specific to
a desktop player that owns the files and the accounts.

Still to come: CJK romanisation, and provider settings (the service already exposes
`priority` and `disabled`, there is just no UI for them).

### Musixmatch is implemented but switched off

The provider, its token gate and both parsers are in `lib/lyrics/musixmatch.dart` and
covered by tests, but `LyricsService` starts with it in `disabled`. Reason: its anonymous
desktop token is not honoured for search any more, and every query comes back as the same
canned match — literally *"NOKIA" / "Drake"* for Blinding Lights, 夜に駆ける and Bohemian
Rhapsody alike (see the `MXM` lines in the live check annotation). The ranker throws that
away because the title does not match, so nothing wrong reaches the screen; it is simply not
worth a request per lookup. Re-enable it from the provider settings if Musixmatch starts
handing out working tokens again — the live check keeps reporting on it either way.

Porting Musixmatch brought the last big format in: `richsync` times *syllables inside*
words, which is finer than anything else here. It is parsed by `parseRichsync` in
`lib/lyrics/musixmatch.dart`, kept top-level so it can be tested without a token or a
network, and the provider falls back to its line-timed `subtitle_list` (cue JSON or LRC)
when a track has no richsync.
