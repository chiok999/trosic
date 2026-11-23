// The port between `AudioPlayerHandler` (app logic: queue building, history, scrobbling,
// lyrics hooks) and whatever actually produces audio.
//
// Why this exists: the handler was written directly against just_audio's `AudioPlayer`, and
// 57 call sites later that coupling is the only thing standing between the app and the media3
// engine in `:app`. Extracting the port was a pure refactor - the just_audio implementation
// delegated member for member, so behaviour did not change - and it let the engine be swapped
// without touching the handler. That swap has now happened (P3.5): `Media3PlayerPort` is the
// only implementation, and this file is the seam that made it a one-line change.
//
// The types are still just_audio's (`PlaybackEvent`, `SequenceState`, `ProcessingState`,
// `LoopMode`). That is deliberate: they are plain data objects the handler already reasons
// about, and rewriting the handler's state machine at the same time as swapping the engine
// would make one PR that cannot be bisected. When the media3 port lands these imports shrink
// to nothing and this file becomes engine-free.
//
// Members are exactly what the handler uses - no more. `visualizerFftStream` is absent because
// the visualizer is currently a no-op in the handler (see `startVisualizer`).

import 'package:just_audio/just_audio.dart';

abstract class PlayerPort {
  // ------------------------------------------------------------------ streams

  /// Emitted whenever the queue's sequence, order or current index changes.
  Stream<SequenceState?> get sequenceStateStream;

  /// The all-in-one event stream: position, buffering, completion, errors.
  Stream<PlaybackEvent> get playbackEventStream;

  Stream<int?> get currentIndexStream;
  Stream<ProcessingState> get processingStateStream;
  Stream<List<int>?> get shuffleIndicesStream;
  Stream<bool> get shuffleModeEnabledStream;
  Stream<LoopMode> get loopModeStream;

  /// The Android audio session, which the equalizer attaches to. Null where the engine has
  /// none, and the handler already treats null as "leave the equalizer alone".
  Stream<int?> get androidAudioSessionIdStream;

  // ------------------------------------------------------------------ state

  PlaybackEvent get playbackEvent;
  bool get playing;
  Duration get position;
  Duration get bufferedPosition;
  double get speed;
  ProcessingState get processingState;
  int? get currentIndex;
  LoopMode get loopMode;
  bool get shuffleModeEnabled;

  /// The shuffled order, or null when no order has been generated yet.
  List<int>? get shuffleIndices;

  /// Index of each queue position in the currently effective (possibly shuffled) order.
  List<int>? get effectiveIndices;

  // ------------------------------------------------------------------ commands

  Future<void> play();
  Future<void> pause();
  Future<void> stop();
  Future<void> seek(Duration position, {int? index});
  Future<void> seekToNext();
  Future<void> seekToPrevious();
  Future<void> setLoopMode(LoopMode mode);
  Future<void> setShuffleModeEnabled(bool enabled);

  /// Generates a new shuffle order.
  Future<void> shuffle();

  /// Replaces the whole queue. The source is the handler's playlist, whose children carry the
  /// `MediaItem` for each track as their `tag`; a native port reads them from there.
  Future<void> setAudioSource(AudioSource source);

  /// The handler mutates its playlist in place (add, insert, remove, move) and expects the
  /// player to follow. just_audio does that implicitly: a `ConcatenatingAudioSource` stays
  /// bound to the player and edits apply live. media3 has no such live component - the queue is
  /// a snapshot - so a native port has to be told, and re-set the queue preserving the current
  /// index and position.
  ///
  /// Called after every in-place edit. The just_audio implementation does nothing.
  Future<void> playlistChanged();

  Future<void> dispose();
}
