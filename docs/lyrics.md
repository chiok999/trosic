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

The screen is karaoke-shaped, after Sonora's lyrics view:

* **Word wipe.** When the winning sheet carries word/syllable timing — Apple TTML, KuGou
  KRC, NetEase YRC, enhanced LRC — the line being sung is drawn word by word: sung words in
  the accent colour, the word currently being sung interpolating from dim to accent, the
  rest dim. Line-timed sheets light the whole line at once. The arithmetic lives in
  `lib/lyrics/karaoke.dart` and is unit-tested (`test/karaoke_test.dart`) rather than tuned
  by eye on a phone: word endings, words a provider timed without an end stamp, sheets that
  time only part of a line, and the intro before the first line all have cases there.
* **Frame-rate clock.** `playbackState.position` only changes a few times a second, so a
  wipe driven straight off it steps visibly. `SmoothPosition` projects the position forward
  from the last report and re-anchors on every new one, so the highlight moves at frame rate
  without drifting from the audio.
* **Auto-scroll.** The sheet follows the song with the numbers the screen has always used:
  alignment `0.43`, 300 ms, `easeOutCubic`, 72 px lines, 680 px max width, 21–30 px text.
  A trailing spacer lets the last line reach the reading position. If the user scrolls, the
  sheet stops chasing the song, shows a *Back to the song* chip, and only resumes by itself
  after four seconds of quiet.
* **The bed.** The track's own sleeve, blurred past recognition (`ImageFilter.blur`, sigma
  42, in a `RepaintBoundary`), darkened twice and washed with the accent colour, sits behind
  everything; the app bar floats over it. White type on that bed is what Sonora looks like,
  and it is legible over any artwork — hence lyrics are drawn from *brightness*, not colour:
  sung white, upcoming at 38%, the word being sung interpolating between the two, with the
  accent kept for the active line's glow.
* **Two panes on wide screens.** Landscape phones and tablets get the arrangement from
  Sonora's desktop view — sleeve, title and artist on the left, the sheet scrolling on the
  right. Portrait keeps one column, which is what a phone wants.
* **Background vocals.** Apple's `ttm:role="x-bg"` spans are kept out of the sung line but
  no longer thrown away: they ride on `LyricsLine.background`, survive the cache round trip
  (`bg`), and are drawn as a smaller italic lane above the line, the way Sonora stacks them.
* **Instrumental breaks.** A gap of eight seconds or more between sung lines (twelve when
  the provider gives no line ends) is drawn as three notes, so a long solo reads as a break
  rather than as lyrics that failed to load. See `instrumentalBreaks` in
  `lib/lyrics/karaoke.dart`.
* **Depth.** The active line is fully opaque and bold with a faint accent glow; neighbours
  fade with distance (`lineOpacity`), and the top and bottom edges dissolve under a gradient
  mask instead of being cut off.
* **Timing nudge.** Sync offset (±0.5 s, persisted as `settings.lyricsOffset`) shifts both
  the highlight and tap-to-seek, for sheets timed to a different master than the audio.
* **Caption.** The provider and the timing quality (`Apple Music · word-synced`) sit under
  the sheet, so a line-only song is visibly line-only rather than looking broken.

`LyricsService.preferWordSynced` now defaults to **on**: a word-timed sheet is never worse
than a line-timed one, and the screen can actually use the timing.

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
