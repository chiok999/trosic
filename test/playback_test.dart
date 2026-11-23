// The playback seam (P0) is a pure-Dart contract plus adapters. The parts worth testing are
// the ones that silently lose data when they are wrong: the extras round trip (the lyrics
// screen reads a JSON document back out of them), the repeat/shuffle enums, and the mapping
// from audio_service's state objects. A mistake in any of those shows up as "no lyrics" or
// "shuffle does nothing" three screens away, so they are pinned here.

import 'package:audio_service/audio_service.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/playback/media_item_adapter.dart';
import 'package:trosic/playback/playback.dart';

MediaItem item({
  String id = '3135556',
  Map<String, Object?>? extras,
}) =>
    MediaItem(
      id: id,
      title: 'Blinding Lights',
      artist: 'The Weeknd',
      album: 'After Hours',
      duration: const Duration(minutes: 3, seconds: 20),
      artUri: Uri.parse('https://cdn/cover.jpg'),
      extras: extras ??
          {
            'lyrics': '{"lines":[]}',
            'artists': '[{"id":1}]',
            'albumId': '42',
            'thumb': 'https://cdn/t.jpg',
          },
    );

void main() {
  group('TrackRef', () {
    test('survives a MediaItem round trip with its extras intact', () {
      final original = item();
      final back = original.toTrackRef().toMediaItem();

      expect(back.id, original.id);
      expect(back.title, original.title);
      expect(back.artist, original.artist);
      expect(back.album, original.album);
      expect(back.duration, original.duration);
      expect(back.artUri, original.artUri);
      expect(back.extras, original.extras);
    });

    test('compares by value, including extras', () {
      const a = TrackRef(id: '1', title: 'A', extras: {'lyrics': '{}'});
      const b = TrackRef(id: '1', title: 'A', extras: {'lyrics': '{}'});
      const c = TrackRef(id: '1', title: 'A', extras: {'lyrics': '{"lines":[]}'});

      expect(a, b);
      expect(a.hashCode, b.hashCode);
      expect(a, isNot(c));
    });

    test('a track with nothing but an id still converts both ways', () {
      const bare = TrackRef(id: '9');
      final media = bare.toMediaItem();
      expect(media.id, '9');
      expect(media.title, '');
      expect(media.extras, isEmpty);
      expect(media.toTrackRef(), bare);
    });
  });

  group('NowPlaying', () {
    test('exposes the album art and the lyric document', () {
      final now = item().toNowPlaying();
      expect(now.art, Uri.parse('https://cdn/cover.jpg'));
      expect(now.extras['lyrics'], '{"lines":[]}');
      expect(now.title, 'Blinding Lights');
    });
  });

  group('audio_service mapping', () {
    test('every processing state maps to a phase', () {
      expect(AudioProcessingState.idle.toPlaybackPhase(), PlaybackPhase.idle);
      expect(AudioProcessingState.loading.toPlaybackPhase(), PlaybackPhase.loading);
      expect(AudioProcessingState.buffering.toPlaybackPhase(), PlaybackPhase.buffering);
      expect(AudioProcessingState.ready.toPlaybackPhase(), PlaybackPhase.ready);
      expect(AudioProcessingState.completed.toPlaybackPhase(), PlaybackPhase.completed);
      expect(AudioProcessingState.error.toPlaybackPhase(), PlaybackPhase.error);
    });

    test('repeat and shuffle map both ways', () {
      expect(AudioServiceRepeatMode.none.toRepeatMode(), RepeatMode.off);
      expect(AudioServiceRepeatMode.all.toRepeatMode(), RepeatMode.all);
      expect(AudioServiceRepeatMode.one.toRepeatMode(), RepeatMode.one);
      expect(RepeatMode.off.toAudioServiceRepeatMode(), AudioServiceRepeatMode.none);
      expect(RepeatMode.one.toAudioServiceRepeatMode(), AudioServiceRepeatMode.one);
    });

    test('a PlaybackState becomes a snapshot with the item duration attached', () {
      final snapshot = playbackStateToSnapshot(
        PlaybackState(
          processingState: AudioProcessingState.ready,
          playing: true,
          updatePosition: const Duration(seconds: 30),
          bufferedPosition: const Duration(seconds: 45),
          speed: 1.0,
          repeatMode: AudioServiceRepeatMode.all,
          shuffleMode: AudioServiceShuffleMode.all,
        ),
        duration: const Duration(minutes: 3),
      );

      expect(snapshot.playing, isTrue);
      expect(snapshot.phase, PlaybackPhase.ready);
      expect(snapshot.position, const Duration(seconds: 30));
      expect(snapshot.buffered, const Duration(seconds: 45));
      expect(snapshot.duration, const Duration(minutes: 3));
      expect(snapshot.repeat, RepeatMode.all);
      expect(snapshot.shuffle, isTrue);
    });

    test('an engine error keeps its phase distinguishable from idle', () {
      final snapshot = playbackStateToSnapshot(
        PlaybackState(processingState: AudioProcessingState.error),
      );
      expect(snapshot.phase, PlaybackPhase.error);
      expect(snapshot.phase, isNot(PlaybackPhase.idle));
    });

    test('shuffle none is not reported as enabled', () {
      final snapshot = playbackStateToSnapshot(
        PlaybackState(shuffleMode: AudioServiceShuffleMode.none),
      );
      expect(snapshot.shuffle, isFalse);
      expect(snapshot.repeat, RepeatMode.off);
    });
  });

  group('QueueSnapshot', () {
    test('carries the queue in order and points at the current item', () {
      final snapshot = queueSnapshotFrom(
        queue: [item(id: 'a'), item(id: 'b'), item(id: 'c')],
        index: 1,
        repeat: AudioServiceRepeatMode.one,
        shuffle: AudioServiceShuffleMode.all,
      );

      expect(snapshot.length, 3);
      expect(snapshot.tracks.map((t) => t.id), ['a', 'b', 'c']);
      expect(snapshot.current?.id, 'b');
      expect(snapshot.repeat, RepeatMode.one);
      expect(snapshot.shuffle, isTrue);
    });

    test('an empty queue has no current item and does not throw', () {
      final snapshot = queueSnapshotFrom(
        queue: const [],
        index: null,
        repeat: AudioServiceRepeatMode.none,
        shuffle: AudioServiceShuffleMode.none,
      );

      expect(snapshot.isEmpty, isTrue);
      expect(snapshot.current, isNull);
      expect(snapshot.index, isNull);
    });

    test('an out-of-range index degrades to no current item', () {
      const snapshot = QueueSnapshot(tracks: [TrackRef(id: 'a')], index: 7);
      expect(snapshot.current, isNull);
    });
  });
}
