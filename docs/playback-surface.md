# The Dart playback surface (P0 inventory)

Verified by reading the repo at `dd42806`, not from memory. This is the list of what the
Flutter UI actually calls today, captured before any native work, so that "the app still
works" can be checked mechanically after each phase instead of by eye.

Regenerate the raw data with:

```
# members the UI touches
grep -rn "AudioPlayerHandler>()\." lib --include=*.dart | grep -v languages
```

## Counts

| | |
| --- | --- |
| Public members on `AudioPlayerHandler` (declared or inherited) | 141 (the class is large; most are private state that the regex in the audit script mis-reads as members) |
| **Distinct members actually used by consumers** | **41** |
| Consumer files | 16 |
| Files importing `package:audio_service` | 8 (4 UI + lyrics service + models + adapter + handler) |
| Files importing `package:just_audio` | 2 (`service/audio_service.dart`, `ui/player_screen.dart`) |

## Consumers and what each takes

| File | Members used |
| --- | --- |
| `lib/ui/player_screen.dart` | `changeRepeat`, `clearQueue`, `currentIndex`, `getLoopMode`, `mediaItem`, `moveQueueItem`, `playbackState`, `queue`, `queueSource`, `queueState`, `queueStateStream`, `removeQueueItem`, `seek`, `skipToNext`, `skipToQueueItem`, `toggleShuffle` |
| `lib/ui/player_bar.dart` | `mediaItem`, `pause`, `play`, `playbackState`, `queueStateStream`, `skipToNext`, `skipToPrevious` |
| `lib/ui/lyrics.dart` | `mediaItem`, `pause`, `play`, `playbackState`, `seek`, `skipToNext`, `skipToPrevious`, `startVisualizer`, `stopVisualizer`, `visualizerStream` |
| `lib/ui/menu.dart` | `addQueueItem`, `insertQueueItem`, `pause`, `playMix` |
| `lib/ui/details_screens.dart` | `playFromAlbum`, `playFromPlaylist`, `playFromTopTracks`, `playFromTrackList`, `playShowEpisode` |
| `lib/ui/search.dart` | `playFromSmartTrackList`, `playFromTrackList`, `playShowEpisode` |
| `lib/ui/android_auto.dart` | `playFromAlbum`, `playFromPlaylist`, `playFromSmartTrackList`, `playFromTrackList` |
| `lib/ui/home_screen.dart` | `playFromSmartTrackList` |
| `lib/ui/library.dart` | `playFromTrackList` |
| `lib/ui/settings_screen.dart` | `authorizeLastFM`, `customAction`, `disableLastFM`, `stop` |
| `lib/ui/tiles.dart` | `mediaItem` |
| `lib/main.dart` | `authorizeLastFM`, `dispose`, `loadQueueFromFile`, `playFromPlaylist`, `playFromSmartTrackList`, `removeSavedQueueFile`, `updateQueue`, `waitForPlayerInitialization` |
| `lib/settings.dart` | `customAction`, `mediaItem`, `updateQueueQuality` |
| `lib/lyrics/service.dart` | `mediaItem` |

`start()` shows up in two greps but both are commented out (`lib/main.dart:149`,
`lib/ui/login_screen.dart:31`) — it is not part of the surface.

## The 41 members, grouped by what a native engine has to provide

**Inherited from audio_service (`BaseAudioHandler`) — every one of these must be replaced by
something in the native engine, and they are the reason the UI cannot stay plugin-free:**

`mediaItem`, `playbackState`, `queue`, `customAction`

**Transport / state (engine-shaped):**

`play`, `pause`, `stop`, `seek`, `skipToNext`, `skipToPrevious`, `skipToQueueItem`,
`getLoopMode`, `changeRepeat`, `toggleShuffle`, `playbackState`, `mediaItem`

**Queue (engine-shaped):**

`queueState`, `queueStateStream`, `queue`, `currentIndex`, `queueSource`,
`addQueueItem`, `insertQueueItem`, `removeQueueItem`, `moveQueueItem`, `clearQueue`,
`updateQueue`

**Start-from-a-collection (app-shaped: needs cache/API/settings, which stay Dart until P3):**

`playFromAlbum`, `playFromPlaylist`, `playFromTrackList`, `playFromSmartTrackList`,
`playFromTopTracks`, `playMix`, `playShowEpisode`

**Persistence (Dart-side JSON file today, not the engine):**

`loadQueueFromFile`, `removeSavedQueueFile`, `waitForPlayerInitialization`, `dispose`

**Account / quality (Dart-side, unrelated to the player):**

`authorizeLastFM`, `disableLastFM`, `updateQueueQuality`

**Visualiser:**

`startVisualizer`, `stopVisualizer`, `visualizerStream` — note `startVisualizer()`'s body is
entirely commented out upstream (it needed an experimental just_audio branch), so the
visualiser emits nothing today. "Parity" for this member means *nothing*, not a working FFT.

## Consequences for the phases

1. Only about **20 of the 41** are engine-shaped. The rest (`playFrom*`, LastFM, quality,
   queue persistence) are app logic that stays in Dart (or becomes Kotlin) regardless of which
   player is running, so they must not be pushed into a player interface.
2. `queueState`/`queueSource`/`currentIndex`/`getLoopMode` are handler-specific duplicates of
   what `playbackState` and the queue already say. Any interface must offer exactly one way to
   read each fact, or the native engine will drift from the Dart one.
3. Four members are audio_service's own types (`MediaItem`, `PlaybackState`, `AudioQueueState`).
   Migrating the UI off them is therefore not cosmetic: it is the only way the Flutter UI can
   talk to a Kotlin engine at all.
