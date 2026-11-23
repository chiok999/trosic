// Tests for the P1 native playback path that do not need a device: the wire codec and the
// media3 engine's behaviour against a fake channel.
//
// The maps fed in here are exactly what `PlaybackMessages.kt` builds, so a field renamed on
// either side fails the build's tests instead of failing silently on a phone.

import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/playback/media3_engine.dart';
import 'package:trosic/playback/native_channel.dart';
import 'package:trosic/playback/native_messages.dart';
import 'package:trosic/playback/playback.dart';

/// Records what would have gone over the method channel and lets a test push events back.
class FakeChannel implements PlaybackChannel {
  final List<MapEntry<String, Map<String, Object?>?>> calls = [];
  final StreamController<Map<Object?, Object?>> _events =
      StreamController<Map<Object?, Object?>>.broadcast();

  int attachCount = 0;

  @override
  Future<void> attach() async => attachCount++;

  @override
  Future<dynamic> invoke(String method, [Map<String, Object?>? args]) async {
    calls.append(MapEntry(method, args));
    return null;
  }

  @override
  Stream<Map<Object?, Object?>> get events => _events.stream;

  @override
  Future<void> dispose() async {
    await _events.close();
  }

  void emit(Map<Object?, Object?> event) => _events.add(event);

  Map<String, Object?>? argsOf(String method) =>
      calls.lastWhere((call) => call.key == method, orElse: () => MapEntry(method, null)).value;
}

TrackRef track(String id) => TrackRef(
      id: id,
      title: 'Title $id',
      artist: 'Artist',
      album: 'Album',
      duration: const Duration(minutes: 3),
      artUri: Uri.parse('https://cdn/$id.jpg'),
      extras: {'thumb': 'https://cdn/$id-t.jpg', 'lyrics': '{"lines":[]}'},
    );

Map<Object?, Object?> stateEvent({
  String phase = 'ready',
  bool playing = true,
  int positionMs = 1000,
  int bufferedMs = 5000,
  int? durationMs = 180000,
  String repeat = 'off',
  bool shuffle = false,
}) =>
    {
      'type': 'state',
      'phase': phase,
      'playing': playing,
      'positionMs': positionMs,
      'bufferedMs': bufferedMs,
      'durationMs': durationMs,
      'repeat': repeat,
      'shuffle': shuffle,
    };

Map<Object?, Object?> trackMap(String id) => trackToNative(track(id), uri: 'http://localhost:36958/?id=$id');

void main() {
  group('wire codec', () {
    test('a track survives the trip out and back', () {
      final original = track('3135556');
      final decoded = trackRefFromNative(trackToNative(original, uri: 'http://localhost:1'));

      expect(decoded, isNotNull);
      expect(decoded!.id, original.id);
      expect(decoded.title, original.title);
      expect(decoded.artist, original.artist);
      expect(decoded.album, original.album);
      expect(decoded.duration, original.duration);
      expect(decoded.artUri, original.artUri);
      expect(decoded.extras, original.extras);
    });

    test('extras are sent as strings, because a Bundle has no dynamic values', () {
      final sent = trackToNative(const TrackRef(id: '1', extras: {'albumId': 42}));
      expect((sent['extras'] as Map)['albumId'], '42');
    });

    test('a track without an id is rejected rather than becoming an empty item', () {
      expect(trackRefFromNative(<Object?, Object?>{'title': 'x'}), isNull);
      expect(trackRefFromNative(<Object?, Object?>{'id': ''}), isNull);
      expect(trackRefFromNative(null), isNull);
      expect(trackRefFromNative('not a map'), isNull);
    });

    test('every phase string maps, and anything unknown is idle', () {
      expect(playerSnapshotFromNative(stateEvent(phase: 'loading')).phase, PlaybackPhase.loading);
      expect(playerSnapshotFromNative(stateEvent(phase: 'buffering')).phase, PlaybackPhase.buffering);
      expect(playerSnapshotFromNative(stateEvent(phase: 'ready')).phase, PlaybackPhase.ready);
      expect(playerSnapshotFromNative(stateEvent(phase: 'completed')).phase, PlaybackPhase.completed);
      expect(playerSnapshotFromNative(stateEvent(phase: 'error')).phase, PlaybackPhase.error);
      expect(playerSnapshotFromNative(stateEvent(phase: 'nonsense')).phase, PlaybackPhase.idle);
    });

    test('a state event becomes a snapshot, with a missing duration staying null', () {
      final snapshot = playerSnapshotFromNative(stateEvent(
        positionMs: 1500,
        bufferedMs: 9000,
        durationMs: null,
        repeat: 'one',
        shuffle: true,
      ));

      expect(snapshot.playing, isTrue);
      expect(snapshot.position, const Duration(milliseconds: 1500));
      expect(snapshot.buffered, const Duration(milliseconds: 9000));
      expect(snapshot.duration, isNull);
      expect(snapshot.repeat, RepeatMode.one);
      expect(snapshot.shuffle, isTrue);
    });

    test('a queue event keeps order, current index and the item payloads', () {
      final snapshot = queueSnapshotFromNative({
        'type': 'queue',
        'items': [trackMap('a'), trackMap('b'), trackMap('c')],
        'index': 2,
      });

      expect(snapshot.tracks.map((t) => t.id), ['a', 'b', 'c']);
      expect(snapshot.current?.id, 'c');
      expect(snapshot.current?.extras['thumb'], 'https://cdn/c-t.jpg');
    });

    test('a queue index outside the list becomes no current item', () {
      expect(
        queueSnapshotFromNative({'items': [trackMap('a')], 'index': 5}).index,
        isNull,
      );
      expect(queueSnapshotFromNative({'items': <Object>[], 'index': 0}).isEmpty, isTrue);
    });

    test('the repeat mode travels in both directions', () {
      for (final mode in RepeatMode.values) {
        expect(repeatFromNative(repeatToNative(mode)), mode);
      }
    });
  });

  group('Media3PlaybackEngine', () {
    late FakeChannel channel;
    late Media3PlaybackEngine engine;

    setUp(() {
      channel = FakeChannel();
      engine = Media3PlaybackEngine(
        channel: channel,
        resolveUri: (track) async => 'http://localhost:36958/?id=${track.id}',
      );
    });

    tearDown(() async => engine.dispose());

    test('attach is idempotent', () async {
      await engine.attach();
      await engine.attach();
      expect(channel.attachCount, 1);
    });

    test('setQueue resolves every URI before sending, in order', () async {
      await engine.setQueue([track('a'), track('b')], initialIndex: 1);

      final args = channel.argsOf('setQueue')!;
      final items = (args['items'] as List).cast<Map<String, Object?>>();
      expect(items.map((item) => item['id']), ['a', 'b']);
      expect(items.map((item) => item['uri']),
          ['http://localhost:36958/?id=a', 'http://localhost:36958/?id=b']);
      expect(args['index'], 1);
    });

    test('an unplayable track still travels, with a null uri', () async {
      final engineNoUri = Media3PlaybackEngine(
        channel: channel,
        resolveUri: (track) async => null,
      );
      await engineNoUri.setQueue([track('a')]);

      final items = (channel.argsOf('setQueue')!['items'] as List).cast<Map<String, Object?>>();
      expect(items.single['uri'], isNull);
      await engineNoUri.dispose();
    });

    test('transport calls reach the channel with the right arguments', () async {
      await engine.play();
      await engine.pause();
      await engine.seek(const Duration(seconds: 42));
      await engine.skipToNext();
      await engine.skipToPrevious();
      await engine.skipToIndex(3);
      await engine.setRepeat(RepeatMode.all);
      await engine.setShuffle(true);

      expect(channel.calls.map((c) => c.key), [
        'play',
        'pause',
        'seek',
        'skipNext',
        'skipPrevious',
        'skipToIndex',
        'setRepeat',
        'setShuffle',
      ]);
      expect(channel.argsOf('seek')!['positionMs'], 42000);
      expect(channel.argsOf('skipToIndex')!['index'], 3);
      expect(channel.argsOf('setRepeat')!['mode'], 'all');
      expect(channel.argsOf('setShuffle')!['enabled'], isTrue);
    });

    test('the first command attaches the session', () async {
      await engine.play();
      expect(channel.attachCount, 1);
    });

    test('events update the streams and the synchronous getters', () async {
      await engine.attach();
      channel.emit(stateEvent(positionMs: 2000));
      channel.emit({'type': 'nowPlaying', 'item': trackMap('a')});
      channel.emit({
        'type': 'queue',
        'items': [trackMap('a'), trackMap('b')],
        'index': 1,
      });
      await Future<void>.delayed(Duration.zero);

      expect(engine.snapshot.position, const Duration(milliseconds: 2000));
      expect(engine.current?.id, 'a');
      expect(engine.currentQueue.length, 2);
      expect(engine.currentQueue.current?.id, 'b');
    });

    test('a cleared queue reports no current item', () async {
      await engine.attach();
      channel.emit({'type': 'nowPlaying', 'item': null});
      channel.emit({'type': 'queue', 'items': <Object>[], 'index': null});
      await Future<void>.delayed(Duration.zero);

      expect(engine.current, isNull);
      expect(engine.currentQueue.isEmpty, isTrue);
    });
  });
}
