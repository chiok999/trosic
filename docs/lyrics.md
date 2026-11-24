> **Historical document.** This describes the Dart-era lyrics screen (`lib/ui/lyrics.dart`),
> which no longer exists. The live Compose player uses `core/lyrics` (`LyricsLookup`,
> `LyricsCache`, `Rank`) and `ui/Lyrics.kt`; see `README.md` and the Sonora playbook notes in
> `docs/native-playback-migration.md` for the current pipeline.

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

Full-screen, on **one of six preset gradients**. The artwork is never drawn and it does not
pick the colour: six fixed gradients are handed out one per song, in rotation
(`lib/lyrics/palette.dart`), so the colour always changes with the track, never turns into a
muddy mid-brown because a sleeve was beige, and never recolours a song you come back to.

* **Header** — one row: down chevron, 44 px rounded thumbnail, title (w600 white) over artist
  (w500, 55% white), both ellipsised; on the right, the timing menu and **Share**. There is no
  provider label here: the source sits at 32% white at the bottom of the sheet. No translate
  button either — the app has no translation data to translate, so the icon would be a lie.
* **Sheet** — each line is laid out at **70%** of the width and the active one is *scaled* by
  **1.4** from its leading edge: 0.70 x 1.40 = 0.98 of the viewport, so the active line can
  never run off the screen and its wrapping never reflows. Active lines are white, w800, with
  a soft white glow and 28 dp of breathing room above and below. Neighbours: 38% and 24%, then
  14% for everything else (`lineOpacity`), with a 0.3 / 0.8 / 1.4 σ blur (`lineBlurSigma`) —
  only three lines are ever blurred, because a blur layer per line is the one cost this screen
  cannot pay while scrolling. The active line fills word by word: sung white, upcoming 44%, a
  180 ms ease-out per word. Backing vocals sit 4 dp above the line at 13 sp italic, 62%.
* **No instrumental dots.** There is no filler between lines: the sheet is the lyric sheet.
* **Masks and motion** — the sheet dissolves at the top (10%) and bottom (84%), the active line
  is scrolled to **38%** of the viewport in 420 ms, size/opacity/margins animate together over
  320/280 ms on `Cubic(0.22, 1, 0.36, 1)`. A manual scroll pauses following, shows a *Back to
  the song* chip 14 dp under the header, and resumes four seconds after the last touch.
* **Player** — floating, no box: 3 dp track at 25% white with an accent fill and a 12 dp thumb
  on a 44 dp target (tap or drag to seek), elapsed and total at 11 sp tabular 60% white, and
  previous / play-pause (largest) / next in `kLyricsAccent` (`#F9683A`). Previous and next
  skip songs, as they do everywhere else in the app.

Everything numeric lives in `lib/ui/lyrics_style.dart` (`LyricsTokens`), with the
`LyricsLineView` widget beside it.

> **Why `FractionallySizedBox` and not `SizedBox`.** A `ListView` hands its children a *tight*
> width, so a `SizedBox(width: 70%)` inside one is clamped straight back to 100%. That is what
> made 1.4.0 wrap the active line at full width and then draw it at 1.4x, off the screen.

### Six colours, one per song (`lib/lyrics/palette.dart`)

| Preset | Top | Bottom |
|---|---|---|
| crimson | `#5A1420` | `#320B12` |
| violet | `#3B1F66` | `#201138` |
| ocean | `#14305F` | `#0B1A34` |
| forest | `#14402C` | `#0B2318` |
| ember | `#552512` | `#2E150A` |
| slate | `#2A2D33` | `#17191C` |

`LyricsPalette.forSong(trackId)` gives each song the next colour in the rotation and remembers
it for the session, so consecutive songs never repeat and returning to a song keeps its
colour. All six are dark enough for white type at 14% opacity to read on them.

### Share Lyrics

Long-pressing a line for 450 ms selects it — faint white highlight, a *Selected* caption, one
haptic tick — up to four lines, after which the fifth says *Select up to 4 lines.* The share
button opens a sheet with the selected lines, a live preview of the card, **Copy** and
**Export**.

The card is 1080 x 1920, laid out at 360 x 640 and captured at 3x. It is built like a poster,
not a screenshot of the sheet:

* the preset gradient, plus one 10% white light from the top left and one 10% accent light
  low from the bottom right;
* a header: 132 px sleeve (rounded 24) with the title at 44 px w700 over the artist at 34 px
  70% white;
* a 96 x 8 px accent rule, then the lyrics in w800, auto-fitted from **128 px down to 56 px**
  until they fit the 1188 x 1160 block, so one line fills the card and four still fit;
* a hairline rule above the footer: the `trosic` wordmark left, `LYRICS` right.

The paragraph direction follows the lyrics (first strong character), so RTL sheets are
right-aligned. Export writes a PNG to the temporary directory and hands it to the system
share sheet.

The selection is never remembered: it is cleared when the sheet closes, after a successful
copy or export, on a song change, and when a tap seeks — four explicit entry points
(`clearForClosedSheet`, `clearForShared`, `clearForSongChange`, `clearForSeek`) so a missing
clear is visible in review.

Unsynced sheets render as static selectable text at 88% with no highlight, no scale and no
auto-scroll; a sheet with nothing in it, or a provider error, says so in place.

**There is no Lyrics Appearance screen.** Blur, text size and alignment are fixed by the
design, so the screen and its three settings (`lyricsBlurInactive`, `lyricsTextScale`,
`lyricsAlign`) are gone. The word-by-word fill is part of the sheet, and the timing nudge in
the header is still there because it fixes something the design cannot: a sheet timed to a
different master recording.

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
