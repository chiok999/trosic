// The wire format between Dart and the media3 engine, and the only Dart file that parses it.
//
// Keeping the codec here (rather than inside the channel or the engine) means the shapes can
// be tested without a device and without a binding: `test/native_playback_test.dart` feeds
// these functions the exact maps `PlaybackMessages.kt` builds.
//
// Field names match the ones the app already uses to persist a track, so nothing new is
// invented on either side.

import 'playback.dart';

/// Keys, in one place, mirroring `PlaybackMessages.kt`.
class NativeKeys {
  static const type = 'type';
  static const id = 'id';
  static const uri = 'uri';
  static const title = 'title';
  static const artist = 'artist';
  static const album = 'album';
  static const durationMs = 'durationMs';
  static const artUri = 'artUri';
  static const extras = 'extras';
  static const items = 'items';
  static const item = 'item';
  static const index = 'index';
  static const phase = 'phase';
  static const playing = 'playing';
  static const positionMs = 'positionMs';
  static const bufferedMs = 'bufferedMs';
  static const repeat = 'repeat';
  static const shuffle = 'shuffle';

  static const typeState = 'state';
  static const typeNowPlaying = 'nowPlaying';
  static const typeQueue = 'queue';
}

/// What the engine sends to Kotlin for one queue entry.
Map<String, Object?> trackToNative(TrackRef track, {String? uri}) => {
      NativeKeys.id: track.id,
      NativeKeys.uri: uri,
      NativeKeys.title: track.title,
      NativeKeys.artist: track.artist,
      NativeKeys.album: track.album,
      NativeKeys.durationMs: track.duration?.inMilliseconds,
      NativeKeys.artUri: track.artUri?.toString(),
      NativeKeys.extras: track.extras.map((key, value) => MapEntry(key, value?.toString())),
    };

TrackRef? trackRefFromNative(Object? value) {
  if (value is! Map) return null;
  final id = value[NativeKeys.id];
  if (id is! String || id.isEmpty) return null;
  return TrackRef(
    id: id,
    title: _string(value[NativeKeys.title]),
    artist: _string(value[NativeKeys.artist]),
    album: _string(value[NativeKeys.album]),
    duration: _duration(value[NativeKeys.durationMs]),
    artUri: _uri(value[NativeKeys.artUri]),
    extras: _extras(value[NativeKeys.extras]),
  );
}

NowPlaying? nowPlayingFromNative(Object? value) {
  final ref = trackRefFromNative(value);
  if (ref == null) return null;
  return NowPlaying(
    id: ref.id,
    title: ref.title,
    artist: ref.artist,
    album: ref.album,
    duration: ref.duration,
    artUri: ref.artUri,
    extras: ref.extras,
  );
}

/// Decodes a `type: "state"` event.
PlayerSnapshot playerSnapshotFromNative(Map<Object?, Object?> event) => PlayerSnapshot(
      phase: _phase(event[NativeKeys.phase]),
      playing: event[NativeKeys.playing] == true,
      position: _duration(event[NativeKeys.positionMs]) ?? Duration.zero,
      duration: _duration(event[NativeKeys.durationMs]),
      buffered: _duration(event[NativeKeys.bufferedMs]) ?? Duration.zero,
      repeat: repeatFromNative(event[NativeKeys.repeat]),
      shuffle: event[NativeKeys.shuffle] == true,
    );

/// Decodes a `type: "queue"` event (the Kotlin side sends ids plus the current index; the
/// full track payload is repeated per item so the UI never has to join two lists).
QueueSnapshot queueSnapshotFromNative(Map<Object?, Object?> event) {
  final rawItems = event[NativeKeys.items];
  final tracks = <TrackRef>[];
  if (rawItems is List) {
    for (final raw in rawItems) {
      final track = trackRefFromNative(raw);
      if (track != null) tracks.add(track);
    }
  }
  final rawIndex = event[NativeKeys.index];
  final index = rawIndex is int && rawIndex >= 0 && rawIndex < tracks.length ? rawIndex : null;
  return QueueSnapshot(tracks: tracks, index: index);
}

String? eventType(Object? event) {
  if (event is! Map) return null;
  final type = event[NativeKeys.type];
  return type is String ? type : null;
}

// ------------------------------------------------------------------ helpers

String? _string(Object? value) => value is String && value.isNotEmpty ? value : null;

Uri? _uri(Object? value) {
  final text = _string(value);
  if (text == null) return null;
  return Uri.tryParse(text);
}

Duration? _duration(Object? value) {
  if (value is int) return Duration(milliseconds: value);
  if (value is double) return Duration(milliseconds: value.round());
  if (value is String) return _duration(int.tryParse(value));
  return null;
}

Map<String, Object?> _extras(Object? value) {
  if (value is! Map) return const {};
  return {
    for (final entry in value.entries)
      if (entry.key is String && entry.value != null) entry.key as String: entry.value,
  };
}

PlaybackPhase _phase(Object? value) => switch (value) {
      'loading' => PlaybackPhase.loading,
      'buffering' => PlaybackPhase.buffering,
      'ready' => PlaybackPhase.ready,
      'completed' => PlaybackPhase.completed,
      'error' => PlaybackPhase.error,
      _ => PlaybackPhase.idle,
    };

RepeatMode repeatFromNative(Object? value) => switch (value) {
      'all' => RepeatMode.all,
      'one' => RepeatMode.one,
      _ => RepeatMode.off,
    };

String repeatToNative(RepeatMode mode) => switch (mode) {
      RepeatMode.all => 'all',
      RepeatMode.one => 'one',
      RepeatMode.off => 'off',
    };
