// The Dart side of the playback seam.
//
// Everything the UI is allowed to know about playback lives in this file. As of P0 nothing
// uses it yet: `AudioPlayerHandler` (just_audio + audio_service) implements it, so today
// this is a description of the current behaviour rather than a change to it. During P1–P5
// a second implementation backed by media3 arrives and the UI is pointed at this interface
// instead of at the handler; after P5 the handler is deleted and this file is all that is
// left of the old engine.
//
// Rules, so the seam stays worth having:
//
//  * No plugin types. Nothing here imports audio_service or just_audio, and no member
//    mentions ExoPlayer, MediaItem, AudioSource, DataSource or a URI scheme.
//  * Value types are immutable and compare by value. They are the only things crossing the
//    boundary, so a new Konduit/Kotlin engine can build them without touching the UI.
//  * The queue is described by `TrackRef`, not by whatever the current engine calls a track.
//    The audio_service adapter lives in media_item_adapter.dart, which is the one file
//    allowed to import the plugin during the migration.

import 'dart:async';

/// Repeat behaviour, independent of any player's own enum.
enum RepeatMode { off, all, one }

/// Where playback is in its lifecycle.
enum PlaybackPhase {
  /// Nothing loaded.
  idle,

  /// Loading a track (network, decryption, codec init).
  loading,

  /// Loaded, but starved: waiting for data.
  buffering,

  /// Loaded and able to play or playing.
  ready,

  /// Reached the end of the current item.
  completed,

  /// The engine failed to load or play the current item. `PlayerSnapshot.error` carries
  /// the message.
  error,
}

/// One item the queue can play.
///
/// Deliberately carries `extras` opaquely: Trosic hangs decoded lyric documents, artist
/// JSON, the album id and the fallback id off the track, and the UI reads them from the
/// now-playing item. Dropping them here would break the lyrics screen, so they travel
/// unchanged and this type stays ignorant of what is in them.
class TrackRef {
  const TrackRef({
    required this.id,
    this.title,
    this.artist,
    this.album,
    this.duration,
    this.artUri,
    this.extras = const {},
  });

  final String id;
  final String? title;
  final String? artist;
  final String? album;
  final Duration? duration;
  final Uri? artUri;
  final Map<String, Object?> extras;

  @override
  bool operator ==(Object other) =>
      other is TrackRef &&
      other.id == id &&
      other.title == title &&
      other.artist == artist &&
      other.album == album &&
      other.duration == duration &&
      other.artUri == artUri &&
      _mapEquals(other.extras, extras);

  @override
  int get hashCode => Object.hash(
      id, title, artist, album, duration, artUri, Object.hashAllUnordered(extras.entries.map((e) => '${e.key}=${e.value}')));

  @override
  String toString() => 'TrackRef($id, ${title ?? '?'} — ${artist ?? '?'})';
}

/// What is playing right now, for the mini player, the lyrics screen and the notification.
class NowPlaying {
  const NowPlaying({
    required this.id,
    this.title,
    this.artist,
    this.album,
    this.duration,
    this.artUri,
    this.extras = const {},
  });

  final String id;
  final String? title;
  final String? artist;
  final String? album;
  final Duration? duration;
  final Uri? artUri;
  final Map<String, Object?> extras;

  /// The album art the UI should show, or null when the track has none.
  Uri? get art => artUri;

  @override
  bool operator ==(Object other) =>
      other is NowPlaying &&
      other.id == id &&
      other.title == title &&
      other.artist == artist &&
      other.album == album &&
      other.duration == duration &&
      other.artUri == artUri &&
      _mapEquals(other.extras, extras);

  @override
  int get hashCode => Object.hash(
      id, title, artist, album, duration, artUri, Object.hashAllUnordered(extras.entries.map((e) => '${e.key}=${e.value}')));

  @override
  String toString() => 'NowPlaying($id, ${title ?? '?'})';
}

/// A point-in-time view of the player. Emitted on every state change, not on a timer;
/// the position inside it is the position when the event was produced, so consumers that
/// draw a moving progress bar still need their own ticker.
class PlayerSnapshot {
  const PlayerSnapshot({
    required this.phase,
    required this.playing,
    this.position = Duration.zero,
    this.duration,
    this.buffered = Duration.zero,
    this.speed = 1.0,
    this.repeat = RepeatMode.off,
    this.shuffle = false,
    this.error,
  });

  static const PlayerSnapshot idle = PlayerSnapshot(
    phase: PlaybackPhase.idle,
    playing: false,
  );

  final PlaybackPhase phase;
  final bool playing;
  final Duration position;
  final Duration? duration;

  /// How much is available past [position] (i.e. the total buffered position, not a delta).
  final Duration buffered;
  final double speed;
  final RepeatMode repeat;
  final bool shuffle;

  /// Set when the engine hit an error it recovered from but the UI should hear about.
  final String? error;

  bool get isPlaying => playing;

  PlayerSnapshot copyWith({
    PlaybackPhase? phase,
    bool? playing,
    Duration? position,
    Duration? duration,
    Duration? buffered,
    double? speed,
    RepeatMode? repeat,
    bool? shuffle,
    String? error,
  }) =>
      PlayerSnapshot(
        phase: phase ?? this.phase,
        playing: playing ?? this.playing,
        position: position ?? this.position,
        duration: duration ?? this.duration,
        buffered: buffered ?? this.buffered,
        speed: speed ?? this.speed,
        repeat: repeat ?? this.repeat,
        shuffle: shuffle ?? this.shuffle,
        error: error ?? this.error,
      );

  @override
  String toString() =>
      'PlayerSnapshot(${phase.name}, playing: $playing, $position/$duration)';
}

/// The queue, in play order, plus which item is current.
class QueueSnapshot {
  const QueueSnapshot({
    this.tracks = const [],
    this.index,
    this.repeat = RepeatMode.off,
    this.shuffle = false,
  });

  static const QueueSnapshot empty = QueueSnapshot();

  final List<TrackRef> tracks;

  /// Index into [tracks] of the current item, or null when the queue is empty.
  final int? index;

  final RepeatMode repeat;
  final bool shuffle;

  bool get isEmpty => tracks.isEmpty;
  int get length => tracks.length;

  TrackRef? get current =>
      (index != null && index! >= 0 && index! < tracks.length) ? tracks[index!] : null;

  QueueSnapshot copyWith({
    List<TrackRef>? tracks,
    int? index,
    RepeatMode? repeat,
    bool? shuffle,
  }) =>
      QueueSnapshot(
        tracks: tracks ?? this.tracks,
        index: index ?? this.index,
        repeat: repeat ?? this.repeat,
        shuffle: shuffle ?? this.shuffle,
      );

  @override
  String toString() => 'QueueSnapshot($length items, current: $index)';
}

/// The only playback surface the UI may talk to.
///
/// `AudioPlayerHandler` implements this from P0 onward; a media3-backed implementation
/// replaces it from P1. Nothing in here is allowed to leak the engine underneath — if a
/// member can only be implemented by an ExoPlayer-shaped player, it belongs in [custom]
/// instead.
abstract class PlaybackEngine {
  /// Player state: play/pause, phase, position, buffered, repeat and shuffle.
  Stream<PlayerSnapshot> get state;

  /// The most recent value of [state]. For widgets that read the position inside `build`
  /// rather than rebuilding on every event; engines must keep it current.
  PlayerSnapshot get snapshot;

  /// The current item, or null when nothing is loaded.
  Stream<NowPlaying?> get nowPlaying;

  /// The most recent value of [nowPlaying].
  NowPlaying? get current;

  /// The queue and its current index. Named `queueStream` rather than `queue` because
  /// audio_service's own handler already owns a `queue` notifier and a member cannot
  /// shadow it; the name is the one deviation from the plan's sketch.
  Stream<QueueSnapshot> get queueStream;

  /// The most recent value of [queueStream].
  QueueSnapshot get currentQueue;

  /// FFT magnitudes, 0–1, one value per band. Emits nothing until [startVisualizer].
  Stream<List<double>> get visualizer;

  Future<void> play();
  Future<void> pause();
  Future<void> stop();
  Future<void> seek(Duration position);
  Future<void> skipToNext();
  Future<void> skipToPrevious();
  Future<void> skipToIndex(int index);

  /// Replace the queue and jump to [initialIndex] without changing the play state more
  /// than the engine has to.
  Future<void> setQueue(List<TrackRef> tracks, {int initialIndex = 0});
  Future<void> addToQueue(List<TrackRef> tracks);

  /// Insert directly after the current item, in the order given.
  Future<void> insertNext(List<TrackRef> tracks);
  Future<void> removeAt(int index);
  Future<void> move(int from, int to);
  Future<void> clearQueue();

  Future<void> setRepeat(RepeatMode mode);
  Future<void> setShuffle(bool enabled);

  Future<void> startVisualizer();
  Future<void> stopVisualizer();

  /// Open the platform equalizer for the current audio session, if the user enabled it.
  Future<void> openEqualizer();

  /// Escape hatch for whatever the old handler exposed through `customAction`, so the UI
  /// never has to reach past this interface. Returns null when the action produced no
  /// value. Engine-specific actions must be listed here rather than added as members.
  Future<Map<String, dynamic>?> custom(String action, Map<String, dynamic> args);
}

/// Shallow equality for the opaque extras maps.
bool _mapEquals(Map<String, Object?> a, Map<String, Object?> b) {
  if (identical(a, b)) return true;
  if (a.length != b.length) return false;
  for (final entry in a.entries) {
    if (!b.containsKey(entry.key) || b[entry.key] != entry.value) return false;
  }
  return true;
}
