// `PlayerPort` on top of just_audio. Every member is a one-line delegation: this file exists
// so the handler stops depending on `AudioPlayer`, not to change behaviour.
//
// It is deleted when the media3 port is trusted (P3.5), along with the plugin itself.

import 'package:just_audio/just_audio.dart';

import 'player_port.dart';

class JustAudioPlayerPort implements PlayerPort {
  JustAudioPlayerPort(this._player);

  final AudioPlayer _player;

  /// Escape hatch for the few places a caller legitimately needs the plugin object (today:
  /// nothing; kept so a bisect can drop back to the real player without re-plumbing).
  AudioPlayer get player => _player;

  // ------------------------------------------------------------------ streams

  @override
  Stream<SequenceState?> get sequenceStateStream => _player.sequenceStateStream;

  @override
  Stream<PlaybackEvent> get playbackEventStream => _player.playbackEventStream;

  @override
  Stream<int?> get currentIndexStream => _player.currentIndexStream;

  @override
  Stream<ProcessingState> get processingStateStream => _player.processingStateStream;

  @override
  Stream<List<int>?> get shuffleIndicesStream => _player.shuffleIndicesStream;

  @override
  Stream<bool> get shuffleModeEnabledStream => _player.shuffleModeEnabledStream;

  @override
  Stream<LoopMode> get loopModeStream => _player.loopModeStream;

  @override
  Stream<int?> get androidAudioSessionIdStream => _player.androidAudioSessionIdStream;

  // ------------------------------------------------------------------ state

  @override
  PlaybackEvent get playbackEvent => _player.playbackEvent;

  @override
  bool get playing => _player.playing;

  @override
  Duration get position => _player.position;

  @override
  Duration get bufferedPosition => _player.bufferedPosition;

  @override
  double get speed => _player.speed;

  @override
  ProcessingState get processingState => _player.processingState;

  @override
  int? get currentIndex => _player.currentIndex;

  @override
  LoopMode get loopMode => _player.loopMode;

  @override
  bool get shuffleModeEnabled => _player.shuffleModeEnabled;

  @override
  List<int>? get shuffleIndices => _player.shuffleIndices;

  @override
  List<int>? get effectiveIndices => _player.effectiveIndices;

  // ------------------------------------------------------------------ commands

  @override
  Future<void> play() => _player.play();

  @override
  Future<void> pause() => _player.pause();

  @override
  Future<void> stop() => _player.stop();

  @override
  Future<void> seek(Duration position, {int? index}) =>
      _player.seek(position, index: index);

  @override
  Future<void> seekToNext() => _player.seekToNext();

  @override
  Future<void> seekToPrevious() => _player.seekToPrevious();

  @override
  Future<void> setLoopMode(LoopMode mode) => _player.setLoopMode(mode);

  @override
  Future<void> setShuffleModeEnabled(bool enabled) =>
      _player.setShuffleModeEnabled(enabled);

  @override
  Future<void> shuffle() => _player.shuffle();

  @override
  Future<void> setAudioSource(AudioSource source) =>
      _player.setAudioSource(source).then((_) {});

  /// No-op on purpose: `ConcatenatingAudioSource` is bound to the player, so in-place edits
  /// already took effect. See the member's doc in `player_port.dart`.
  @override
  Future<void> playlistChanged() async {}

  @override
  Future<void> dispose() => _player.dispose();
}
