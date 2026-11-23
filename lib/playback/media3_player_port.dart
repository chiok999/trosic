// `PlayerPort` backed by the native media3 session (`:app` + PlaybackBridge), replacing
// just_audio's `AudioPlayer` as the thing that actually produces audio.
//
// The handler is untouched by this class: it speaks the same 31 members. Everything that could
// not be delegated is a documented translation, not an accident:
//
//  * **Queue**: media3 takes a snapshot, so `setAudioSource`/`playlistChanged` push the whole
//    queue with the current index and re-seek to the current position.
//  * **Shuffle**: media3 keeps its permutation internal, so the order reported here is the
//    queue order (identity). Next/previous still shuffle - media3 does that - but the queue
//    sheet lists queue order while shuffled.
//  * **Errors**: `ProcessingState` has no error value, so player errors go out on
//    `playbackEventStream`, exactly where the handler already listens for them.
//  * **Equalizer**: `MediaController` does not expose the Android audio session id, so it is
//    asked of the service as a custom command (`PlaybackService.SessionCallback`) and emitted
//    on `androidAudioSessionIdStream` when it changes - which is what the equalizer plugin
//    attaches to. It is null until the player has produced output, because `AudioTrack`
//    allocates the id then.
//
// Still imports audio_service (`MediaItem`) and just_audio (value types + `AudioSource`): the
// handler hands over its playlist, and those types are the playlist's language. Both imports go
// when the handler's queue stops being a `ConcatenatingAudioSource` of `MediaItem`s.

import 'dart:async';

import 'package:audio_service/audio_service.dart';
import 'package:just_audio/just_audio.dart' hide AudioPlayer;

import 'media3_engine.dart';
import 'native_channel.dart';
import 'playback.dart';
import 'player_port.dart';

/// Key under which `setQueue` carries the resolved URI for a track.
const String kPortUriKey = 'media3Uri';

class Media3PlayerPort implements PlayerPort {
  Media3PlayerPort({PlaybackChannel? channel})
      : _engine = Media3PlaybackEngine(
          channel: channel ?? MethodChannelPlayback(),
          resolveUri: (TrackRef track) async => track.extras?[kPortUriKey] as String?,
        ) {
    _stateSub = _engine.state.listen(_onSnapshot);
    _queueSub = _engine.queueStream.listen(_onQueue);
  }

  final Media3PlaybackEngine _engine;

  late final StreamSubscription<PlayerSnapshot> _stateSub;
  late final StreamSubscription<QueueSnapshot> _queueSub;

  final StreamController<PlaybackEvent> _events =
      StreamController<PlaybackEvent>.broadcast();
  final StreamController<ProcessingState> _processingEvents =
      StreamController<ProcessingState>.broadcast();
  final StreamController<int?> _indexEvents = StreamController<int?>.broadcast();
  final StreamController<SequenceState?> _sequenceEvents =
      StreamController<SequenceState?>.broadcast();
  final StreamController<bool> _shuffleEvents = StreamController<bool>.broadcast();
  final StreamController<LoopMode> _loopEvents = StreamController<LoopMode>.broadcast();
  final StreamController<int?> _sessionEvents = StreamController<int?>.broadcast();

  /// The Android audio session id the equalizer is attached to, or null while unknown.
  int? _audioSessionId;
  bool _askingForSession = false;

  /// The playlist children in queue order, kept for `SequenceState`.
  List<IndexedAudioSource> _sources = <IndexedAudioSource>[];
  AudioSource? _source;

  PlayerSnapshot _snapshot = PlayerSnapshot.idle;
  ProcessingState _processing = ProcessingState.idle;
  int? _currentIndex;
  bool _shuffleEnabled = false;
  LoopMode _loopMode = LoopMode.off;

  // ------------------------------------------------------------------ streams

  @override
  Stream<SequenceState?> get sequenceStateStream => _sequenceEvents.stream;

  @override
  Stream<PlaybackEvent> get playbackEventStream => _events.stream;

  @override
  Stream<int?> get currentIndexStream => _indexEvents.stream;

  @override
  Stream<ProcessingState> get processingStateStream => _processingEvents.stream;

  @override
  Stream<List<int>?> get shuffleIndicesStream =>
      _sequenceEvents.stream.map((SequenceState? s) => s?.shuffleIndices);

  @override
  Stream<bool> get shuffleModeEnabledStream => _shuffleEvents.stream;

  @override
  Stream<LoopMode> get loopModeStream => _loopEvents.stream;

  /// The audio session id, asked of the service whenever playback state or the current item
  /// changes. `AudioTrack` allocates it on first output, so the first few asks answer "not
  /// yet" and the value arrives with the first `ready`.
  @override
  Stream<int?> get androidAudioSessionIdStream => _sessionEvents.stream;

  // ------------------------------------------------------------------ state

  @override
  PlaybackEvent get playbackEvent => PlaybackEvent(
        processingState: _processing,
        updateTime: DateTime.now(),
        updatePosition: _snapshot.position,
        bufferedPosition: _snapshot.buffered,
        duration: _snapshot.duration,
        currentIndex: _currentIndex,
      );

  @override
  bool get playing => _snapshot.playing;

  @override
  Duration get position => _snapshot.position;

  @override
  Duration get bufferedPosition => _snapshot.buffered;

  @override
  double get speed => _snapshot.speed;

  @override
  ProcessingState get processingState => _processing;

  @override
  int? get currentIndex => _currentIndex;

  @override
  LoopMode get loopMode => _loopMode;

  @override
  bool get shuffleModeEnabled => _shuffleEnabled;

  /// Identity while shuffled, null otherwise - see the class doc.
  @override
  List<int>? get shuffleIndices =>
      _shuffleEnabled ? List<int>.generate(_sources.length, (int i) => i) : null;

  @override
  List<int>? get effectiveIndices => shuffleIndices;

  // ------------------------------------------------------------------ commands

  @override
  Future<void> play() => _engine.play();

  @override
  Future<void> pause() => _engine.pause();

  @override
  Future<void> stop() => _engine.stop();

  @override
  Future<void> seek(Duration position, {int? index}) async {
    if (index != null && index != _currentIndex) {
      await _engine.skipToIndex(index);
    }
    await _engine.seek(position);
  }

  @override
  Future<void> seekToNext() => _engine.skipToNext();

  @override
  Future<void> seekToPrevious() => _engine.skipToPrevious();

  @override
  Future<void> setLoopMode(LoopMode mode) async {
    _loopMode = mode;
    _loopEvents.add(mode);
    await _engine.setRepeat(switch (mode) {
      LoopMode.off => RepeatMode.off,
      LoopMode.all => RepeatMode.all,
      LoopMode.one => RepeatMode.one,
    });
    _emitSequence();
  }

  @override
  Future<void> setShuffleModeEnabled(bool enabled) async {
    _shuffleEnabled = enabled;
    _shuffleEvents.add(enabled);
    await _engine.setShuffle(enabled);
    _emitSequence();
  }

  @override
  Future<void> shuffle() async {
    // media3 generates a new order when shuffle is re-enabled.
    if (!_shuffleEnabled) return;
    await _engine.setShuffle(false);
    await _engine.setShuffle(true);
    _emitSequence();
  }

  @override
  Future<void> setAudioSource(AudioSource source) async {
    _source = source;
    await _pushQueue(initialIndex: 0);
  }

  @override
  Future<void> playlistChanged() async {
    if (_source == null) return;
    final int index = _currentIndex ?? 0;
    final Duration at = _snapshot.position;
    await _pushQueue(initialIndex: index);
    if (at > Duration.zero) await _engine.seek(at);
  }

  @override
  Future<void> dispose() async {
    await _stateSub.cancel();
    await _queueSub.cancel();
    for (final StreamController<dynamic> controller in <StreamController<dynamic>>[
      _events,
      _processingEvents,
      _indexEvents,
      _sequenceEvents,
      _shuffleEvents,
      _loopEvents,
      _sessionEvents,
    ]) {
      await controller.close();
    }
    await _engine.dispose();
  }

  // ------------------------------------------------------------------ plumbing

  Future<void> _pushQueue({required int initialIndex}) async {
    final AudioSource? source = _source;
    if (source == null) return;

    final List<AudioSource> children = source is ConcatenatingAudioSource
        ? source.children
        : <AudioSource>[source];
    final List<IndexedAudioSource> indexed =
        children.whereType<IndexedAudioSource>().toList(growable: false);
    _sources = indexed;

    final List<TrackRef> tracks = <TrackRef>[];
    for (final IndexedAudioSource child in indexed) {
      // `tag` and `uri` live on the indexed source, not on the AudioSource base: that is what
      // the handler's own `source.tag as MediaItem` relies on.
      final Uri? uri = child is UriAudioSource ? child.uri : null;
      final Object? tag = child.tag;
      if (uri == null || tag is! MediaItem) continue;
      tracks.add(
        TrackRef(
          id: tag.id,
          title: tag.title,
          artist: tag.artist,
          album: tag.album,
          duration: tag.duration,
          artUri: tag.artUri,
          extras: <String, Object?>{
            ...?tag.extras,
            kPortUriKey: uri.toString(),
          },
        ),
      );
    }
    if (tracks.isEmpty) return;

    await _engine.setQueue(
      tracks,
      initialIndex: initialIndex.clamp(0, tracks.length - 1),
    );
  }

  void _onSnapshot(PlayerSnapshot snapshot) {
    _snapshot = snapshot;

    final ProcessingState processing = _mapPhase(snapshot.phase);
    if (processing != _processing) {
      _processing = processing;
      _processingEvents.add(processing);
    }
    if (snapshot.error != null) {
      _events.addError(Exception(snapshot.error));
    }
    _events.add(playbackEvent);
    // The id only exists once something has been played, so every state change is a chance to
    // find out. Cheap: one channel call, and only while the answer is still unknown or the
    // player has just started.
    if (snapshot.playing || snapshot.phase == PlaybackPhase.ready) {
      _refreshAudioSession();
    }
  }

  void _onQueue(QueueSnapshot queue) {
    if (queue.index == _currentIndex) return;
    _currentIndex = queue.index;
    _indexEvents.add(_currentIndex);
    _emitSequence();
    _refreshAudioSession();
  }

  /// Asks the service for the audio session id and emits it, but only when it changed.
  Future<void> _refreshAudioSession() async {
    if (_askingForSession || _sessionEvents.isClosed) return;
    _askingForSession = true;
    try {
      final int? id = await _engine.audioSessionId();
      if (id != null && id != _audioSessionId && !_sessionEvents.isClosed) {
        _audioSessionId = id;
        _sessionEvents.add(id);
      }
    } catch (_) {
      // The session is not bound yet; the next state change asks again.
    } finally {
      _askingForSession = false;
    }
  }

  void _emitSequence() {
    if (_sources.isEmpty) {
      _sequenceEvents.add(null);
      return;
    }
    _sequenceEvents.add(
      SequenceState(
        sequence: _sources,
        currentIndex: _currentIndex,
        shuffleIndices: shuffleIndices ?? List<int>.generate(_sources.length, (int i) => i),
        shuffleModeEnabled: _shuffleEnabled,
        loopMode: _loopMode,
      ),
    );
  }

  static ProcessingState _mapPhase(PlaybackPhase phase) => switch (phase) {
        PlaybackPhase.idle => ProcessingState.idle,
        PlaybackPhase.loading => ProcessingState.loading,
        PlaybackPhase.buffering => ProcessingState.buffering,
        PlaybackPhase.ready => ProcessingState.ready,
        PlaybackPhase.completed => ProcessingState.completed,
        // No error value exists; the error itself travels on playbackEventStream.
        PlaybackPhase.error => ProcessingState.idle,
      };
}
