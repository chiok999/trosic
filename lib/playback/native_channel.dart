// The DartClient side of the native playback channels.
//
// One method channel for commands, one event channel for state, both speaking the maps in
// `native_messages.dart`. This is deliberately hand-written rather than generated with
// Pigeon: codegen cannot run in every environment that has to build this app (including the
// one this was written in), and committing generated code that nobody can regenerate on
// demand is a trap. The surface is small and stable, so the boilerplate is cheaper than the
// generator.

import 'package:flutter/services.dart';

/// What `Media3PlaybackEngine` needs from the platform, as an interface so tests can supply
/// a fake instead of a real device.
abstract class PlaybackChannel {
  /// Binds the media3 session. Idempotent; the first command call may race it.
  Future<void> attach();

  Future<dynamic> invoke(String method, [Map<String, Object?>? args]);

  /// Decoded event maps (`type: state | nowPlaying | queue`).
  Stream<Map<Object?, Object?>> get events;

  /// Drops the binding. Playback itself keeps going in the service.
  Future<void> dispose();
}

/// The real thing: `PlaybackBridge.kt` on the other end.
class MethodChannelPlayback implements PlaybackChannel {
  static const MethodChannel methods = MethodChannel('app.trosic/playback');
  static const EventChannel eventChannel = EventChannel('app.trosic/playback_events');

  Stream<Map<Object?, Object?>>? _events;

  @override
  Future<void> attach() => methods.invokeMethod<void>('attach');

  @override
  Future<dynamic> invoke(String method, [Map<String, Object?>? args]) =>
      methods.invokeMethod<dynamic>(method, args);

  @override
  Stream<Map<Object?, Object?>> get events => _events ??= eventChannel
      .receiveBroadcastStream()
      .where((event) => event is Map)
      .cast<Map<Object?, Object?>>()
      .asBroadcastStream();

  @override
  Future<void> dispose() async {
    // The service keeps playing; only the client goes away.
    _events = null;
  }
}
