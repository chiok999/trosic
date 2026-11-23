// The media3 `PlayerPort` against a fake channel.
//
// The engine's codec is covered in `native_playback_test.dart`; this covers the port, and in
// particular the one thing that has no device-free alternative proof: the Android audio
// session id the equalizer attaches to. `MediaController` does not expose it, so it travels as
// a custom command, and if that plumbing is wrong the equalizer setting silently does nothing
// - which is exactly the failure mode a cutover must not ship.

import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/playback/media3_player_port.dart';
import 'package:trosic/playback/native_channel.dart';

/// A channel that records calls and answers from [responses]; everything else answers null,
/// which is what the platform does for "not yet".
class FakeChannel implements PlaybackChannel {
  final List<String> calls = [];
  final Map<String, Object?> responses = {};
  final StreamController<Map<Object?, Object?>> _events =
      StreamController<Map<Object?, Object?>>.broadcast();

  @override
  Future<void> attach() async {}

  @override
  Future<dynamic> invoke(String method, [Map<String, Object?>? args]) async {
    calls.add(method);
    return responses[method];
  }

  @override
  Stream<Map<Object?, Object?>> get events => _events.stream;

  @override
  Future<void> dispose() async => _events.close();

  void emit(Map<Object?, Object?> event) => _events.add(event);
}

Map<Object?, Object?> stateEvent({
  String phase = 'ready',
  bool playing = true,
  int positionMs = 1000,
}) =>
    {
      'type': 'state',
      'phase': phase,
      'playing': playing,
      'positionMs': positionMs,
      'bufferedMs': 5000,
      'durationMs': 180000,
      'repeat': 'off',
      'shuffle': false,
    };

Map<Object?, Object?> queueEvent({int index = 0, int count = 1}) => {
      'type': 'queue',
      'index': index,
      // A real item, because the codec drops an index that points past the end of the queue.
      'items': List<Object?>.generate(
          count, (int i) => <Object?, Object?>{'id': 'track$i', 'title': 'Track $i'}),
    };

/// Lets the port's async listeners run.
Future<void> settle() async {
  for (int i = 0; i < 5; i++) {
    await Future<void>.delayed(Duration.zero);
  }
}

void main() {
  group('audio session id', () {
    test('reaches the stream the equalizer listens on', () async {
      final channel = FakeChannel()..responses['audioSessionId'] = 4242;
      final port = Media3PlayerPort(channel: channel);
      final emitted = <int?>[];
      final subscription = port.androidAudioSessionIdStream.listen(emitted.add);

      // The engine binds the session on the first playback command; before that it is not
      // listening to the channel at all, so nothing emitted would arrive.
      await port.play();
      channel.emit(stateEvent());
      await settle();

      expect(channel.calls, contains('audioSessionId'));
      expect(emitted, <int?>[4242]);

      await subscription.cancel();
      await port.dispose();
    });

    test('is published once per id, not on every state change', () async {
      final channel = FakeChannel()..responses['audioSessionId'] = 7;
      final port = Media3PlayerPort(channel: channel);
      final emitted = <int?>[];
      final subscription = port.androidAudioSessionIdStream.listen(emitted.add);

      await port.play();
      channel.emit(stateEvent());
      await settle();
      channel.emit(stateEvent(positionMs: 2000));
      await settle();
      channel.emit(queueEvent(index: 1, count: 2));
      await settle();

      // The handler re-opens the equalizer on every value it receives, so a repeat is not
      // harmless: it would detach and reattach the effect on every position tick.
      expect(emitted, <int?>[7]);

      await subscription.cancel();
      await port.dispose();
    });

    test('stays silent while the player has produced no output', () async {
      final channel = FakeChannel(); // answers null, as the service does before first output
      final port = Media3PlayerPort(channel: channel);
      final emitted = <int?>[];
      final subscription = port.androidAudioSessionIdStream.listen(emitted.add);

      await port.play();
      channel.emit(stateEvent(phase: 'loading', playing: false));
      await settle();

      expect(emitted, isEmpty);

      await subscription.cancel();
      await port.dispose();
    });

    test('a failed ask is not fatal; the next state change asks again', () async {
      final channel = FailingChannel();
      final port = Media3PlayerPort(channel: channel);
      final emitted = <int?>[];
      final subscription = port.androidAudioSessionIdStream.listen(emitted.add);

      await port.play();
      channel.emit(stateEvent());
      await settle();
      expect(emitted, isEmpty);
      expect(channel.calls, contains('audioSessionId'), reason: 'it must have been asked');

      channel.fail = false;
      channel.responses['audioSessionId'] = 99;
      channel.emit(stateEvent());
      await settle();
      expect(emitted, <int?>[99]);

      await subscription.cancel();
      await port.dispose();
    });
  });
}

/// Answers [responses], or throws while [fail] is set - the channel does that when the session
/// is not bound yet.
class FailingChannel implements PlaybackChannel {
  bool fail = true;
  final Map<String, Object?> responses = {};
  final StreamController<Map<Object?, Object?>> _events =
      StreamController<Map<Object?, Object?>>.broadcast();

  @override
  Future<void> attach() async {}

  final List<String> calls = [];

  @override
  Future<dynamic> invoke(String method, [Map<String, Object?>? args]) async {
    calls.add(method);
    // Only the session-id ask fails: that is what the service does when it is not bound yet.
    // Failing every command would stop the port binding at all and prove nothing.
    if (fail && method == 'audioSessionId') throw StateError('not attached');
    return responses[method];
  }

  @override
  Stream<Map<Object?, Object?>> get events => _events.stream;

  @override
  Future<void> dispose() async => _events.close();

  void emit(Map<Object?, Object?> event) => _events.add(event);
}
