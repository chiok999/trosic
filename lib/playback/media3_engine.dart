// The media3-backed PlaybackEngine.
//
// Since P3.5 this is the only engine: `AudioPlayerHandler` builds a `Media3PlayerPort` on top
// of it and there is no just_audio player left to fall back to.
//
// The engine owns no player of its own. Kotlin owns the ExoPlayer inside the media3 session —
// this class sends commands and turns the resulting events into seam value types.

import 'dart:async';

import 'package:rxdart/rxdart.dart';

import 'native_channel.dart';
import 'native_messages.dart';
import 'playback.dart';

class Media3PlaybackEngine implements PlaybackEngine {
  Media3PlaybackEngine({
    required this.channel,
    required this.resolveUri,
  });

  final PlaybackChannel channel;

  /// Where a queue entry can be read from. In P1 this is the app's existing localhost URL
  /// built by the old handler; from P2 on the Kotlin `DeezerDataSource` decrypts and this
  /// resolver goes away. A null answer means "in the queue but not playable", which the
  /// session tolerates.
  final Future<String?> Function(TrackRef track) resolveUri;

  final BehaviorSubject<PlayerSnapshot> _stateSubject =
      BehaviorSubject<PlayerSnapshot>.seeded(PlayerSnapshot.idle);
  final BehaviorSubject<NowPlaying?> _nowPlayingSubject =
      BehaviorSubject<NowPlaying?>.seeded(null);
  final BehaviorSubject<QueueSnapshot> _queueSubject =
      BehaviorSubject<QueueSnapshot>.seeded(QueueSnapshot.empty);
  final StreamController<List<double>> _visualizer =
      StreamController<List<double>>.broadcast();

  StreamSubscription<Map<Object?, Object?>>? _subscription;
  bool _attached = false;

  // ------------------------------------------------------------------ lifecycle

  /// Connects the channels and starts listening. Safe to call twice.
  Future<void> attach() async {
    if (_attached) return;
    _attached = true;
    _subscription ??= channel.events.listen(_onEvent, onError: _onChannelError);
    await channel.attach();
  }

  Future<void> dispose() async {
    await _subscription?.cancel();
    _subscription = null;
    _attached = false;
    await channel.dispose();
  }

  // ------------------------------------------------------------------ state

  @override
  Stream<PlayerSnapshot> get state => _stateSubject.stream;

  @override
  PlayerSnapshot get snapshot => _stateSubject.value;

  @override
  Stream<NowPlaying?> get nowPlaying => _nowPlayingSubject.stream;

  @override
  NowPlaying? get current => _nowPlayingSubject.value;

  @override
  Stream<QueueSnapshot> get queueStream => _queueSubject.stream;

  @override
  QueueSnapshot get currentQueue => _queueSubject.value;

  @override
  Stream<List<double>> get visualizer => _visualizer.stream;

  // ------------------------------------------------------------------ transport

  @override
  Future<void> play() async {
    await _ensureAttached();
    await channel.invoke('play');
  }

  @override
  Future<void> pause() => channel.invoke('pause');

  @override
  Future<void> stop() => channel.invoke('stop');

  @override
  Future<void> seek(Duration position) =>
      channel.invoke('seek', {'positionMs': position.inMilliseconds});

  @override
  Future<void> skipToNext() => channel.invoke('skipNext');

  @override
  Future<void> skipToPrevious() => channel.invoke('skipPrevious');

  @override
  Future<void> skipToIndex(int index) => channel.invoke('skipToIndex', {'index': index});

  /// The Android audio session the sound is going out on, or null while there is no output
  /// yet. The equalizer plugin attaches to this id, and `MediaController` does not expose it -
  /// the service answers it as a custom command (see `PlaybackService.SessionCallback`).
  Future<int?> audioSessionId() async {
    await _ensureAttached();
    final dynamic id = await channel.invoke('audioSessionId');
    return id is int ? id : null;
  }

  // ------------------------------------------------------------------ queue

  @override
  Future<void> setQueue(List<TrackRef> tracks, {int initialIndex = 0}) async {
    await _ensureAttached();
    final items = await Future.wait(
      tracks.map((track) async => trackToNative(track, uri: await resolveUri(track))),
    );
    await channel.invoke('setQueue', {'items': items, 'index': initialIndex});
  }

  @override
  Future<void> addToQueue(List<TrackRef> tracks) async {
    final items = await Future.wait(
      tracks.map((track) async => trackToNative(track, uri: await resolveUri(track))),
    );
    await channel.invoke('addToQueue', {'items': items});
  }

  @override
  Future<void> insertNext(List<TrackRef> tracks) async {
    final items = await Future.wait(
      tracks.map((track) async => trackToNative(track, uri: await resolveUri(track))),
    );
    await channel.invoke('insertNext', {'items': items});
  }

  @override
  Future<void> removeAt(int index) => channel.invoke('removeAt', {'index': index});

  @override
  Future<void> move(int from, int to) => channel.invoke('move', {'from': from, 'to': to});

  @override
  Future<void> clearQueue() => channel.invoke('clearQueue');

  // ------------------------------------------------------------------ modes

  @override
  Future<void> setRepeat(RepeatMode mode) =>
      channel.invoke('setRepeat', {'mode': repeatToNative(mode)});

  @override
  Future<void> setShuffle(bool enabled) =>
      channel.invoke('setShuffle', {'enabled': enabled});

  // ------------------------------------------------------------------ extras

  @override
  Future<void> startVisualizer() async {
    // P2: the FFT moves into Kotlin. Until then the visualiser is silent, which is what the
    // Dart engine already does today — its implementation is commented out upstream.
    await channel.invoke('startVisualizer');
  }

  @override
  Future<void> stopVisualizer() => channel.invoke('stopVisualizer');

  @override
  Future<void> openEqualizer() => channel.invoke('openEqualizer');

  @override
  Future<Map<String, dynamic>?> custom(
      String action, Map<String, dynamic> args) async {
    final result = await channel.invoke('custom:$action', args);
    return result is Map ? Map<String, dynamic>.from(result) : null;
  }

  // ------------------------------------------------------------------ events

  void _onEvent(Map<Object?, Object?> event) {
    switch (eventType(event)) {
      case NativeKeys.typeState:
        _stateSubject.add(playerSnapshotFromNative(event));
      case NativeKeys.typeNowPlaying:
        _nowPlayingSubject.add(nowPlayingFromNative(event[NativeKeys.item]));
      case NativeKeys.typeQueue:
        _queueSubject.add(queueSnapshotFromNative(event));
    }
  }

  void _onChannelError(Object error) {
    _stateSubject.add(_stateSubject.value.copyWith(
      phase: PlaybackPhase.error,
      playing: false,
      error: error.toString(),
    ));
  }

  /// The first command has to bind the session, and the flag may call play() before
  /// attach(); doing it here keeps that ordering out of every caller.
  Future<void> _ensureAttached() async {
    if (!_attached) await attach();
  }

  /// Test seam: lets a fake channel push events without a platform.
  void debugEmit(Map<Object?, Object?> event) => _onEvent(event);
}
