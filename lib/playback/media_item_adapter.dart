// The one place allowed to know both the playback seam and audio_service.
//
// During P0–P4 the engine is still just_audio/audio_service, so the seam's value types have
// to be built from `MediaItem`/`PlaybackState` and pushed back as `MediaItem`s. Keeping the
// conversion here means `playback.dart` stays plugin-free, and P5 deletes this file along
// with the rest of the audio_service code without touching the interface or the UI.

import 'package:audio_service/audio_service.dart';

import 'playback.dart';

// ---------------------------------------------------------------- engine -> seam

// MediaItem carries a missing title or album as either null or '', depending on which
// constructor made it, so the seam folds both to null. That keeps TrackRef canonical: one
// built from a MediaItem and one built by hand with no title compare equal, which queue
// diffing in P1 depends on.
String? _absentWhenEmpty(String? value) =>
    (value == null || value.isEmpty) ? null : value;

extension MediaItemToSeam on MediaItem {
  TrackRef toTrackRef() => TrackRef(
        id: id,
        title: _absentWhenEmpty(title),
        artist: artist,
        album: _absentWhenEmpty(album),
        duration: duration,
        artUri: artUri,
        extras: Map<String, Object?>.from(extras ?? const {}),
      );

  NowPlaying toNowPlaying() => NowPlaying(
        id: id,
        title: _absentWhenEmpty(title),
        artist: artist,
        album: _absentWhenEmpty(album),
        duration: duration,
        artUri: artUri,
        extras: Map<String, Object?>.from(extras ?? const {}),
      );
}

// ---------------------------------------------------------------- seam -> engine

extension TrackRefToMediaItem on TrackRef {
  MediaItem toMediaItem() => MediaItem(
        id: id,
        title: title ?? '',
        artist: artist,
        album: album ?? '',
        duration: duration,
        artUri: artUri,
        // The UI reads lyric and artist documents back out of here, so it has to survive
        // the round trip unchanged.
        extras: Map<String, Object?>.from(extras),
      );
}

extension NowPlayingToMediaItem on NowPlaying {
  MediaItem toMediaItem() => MediaItem(
        id: id,
        title: title ?? '',
        artist: artist,
        album: album ?? '',
        duration: duration,
        artUri: artUri,
        extras: Map<String, Object?>.from(extras),
      );
}

// ---------------------------------------------------------------- enums

extension AudioServiceRepeatToSeam on AudioServiceRepeatMode {
  RepeatMode toRepeatMode() => switch (this) {
        AudioServiceRepeatMode.all => RepeatMode.all,
        AudioServiceRepeatMode.one => RepeatMode.one,
        _ => RepeatMode.off,
      };
}

extension SeamRepeatToAudioService on RepeatMode {
  AudioServiceRepeatMode toAudioServiceRepeatMode() => switch (this) {
        RepeatMode.all => AudioServiceRepeatMode.all,
        RepeatMode.one => AudioServiceRepeatMode.one,
        RepeatMode.off => AudioServiceRepeatMode.none,
      };
}

extension AudioProcessingToPhase on AudioProcessingState {
  PlaybackPhase toPlaybackPhase() => switch (this) {
        AudioProcessingState.idle => PlaybackPhase.idle,
        AudioProcessingState.loading => PlaybackPhase.loading,
        AudioProcessingState.buffering => PlaybackPhase.buffering,
        AudioProcessingState.ready => PlaybackPhase.ready,
        AudioProcessingState.completed => PlaybackPhase.completed,
        AudioProcessingState.error => PlaybackPhase.error,
      };
}

/// `PlaybackState.duration` does not exist — the length belongs to the item — so it is
/// passed in by the caller, which has the now-playing item at hand.
PlayerSnapshot playbackStateToSnapshot(PlaybackState state, {Duration? duration}) =>
    PlayerSnapshot(
      phase: state.processingState.toPlaybackPhase(),
      playing: state.playing,
      position: state.updatePosition,
      duration: duration,
      buffered: state.bufferedPosition,
      speed: state.speed,
      repeat: state.repeatMode.toRepeatMode(),
      shuffle: state.shuffleMode == AudioServiceShuffleMode.all,
    );

/// Built from the pieces rather than from the handler's `QueueState`, so this file never
/// has to import the service it is serving.
QueueSnapshot queueSnapshotFrom({
  required List<MediaItem> queue,
  int? index,
  required AudioServiceRepeatMode repeat,
  required AudioServiceShuffleMode shuffle,
}) =>
    QueueSnapshot(
      tracks: queue.map((item) => item.toTrackRef()).toList(growable: false),
      index: index,
      repeat: repeat.toRepeatMode(),
      shuffle: shuffle == AudioServiceShuffleMode.all,
    );
