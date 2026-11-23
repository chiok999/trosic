// A debug-only smoke test for the native streaming path.
//
// Every phase from P1 to P2 shipped code that CI could compile but no device could hear:
// `:core:crypto` proved the cipher, `:core:stream` proved the byte arithmetic against a fake
// source, and nothing proved that a real CDN answers a mid-chunk range the way the tests
// assume. This drives the media3 session with a real `trosic-stream://` URI and reports what
// actually happened, so the cutover in P3 has evidence behind it instead of a hope.
//
// It is not part of playback: nothing calls it, it is reachable only from a `kDebugMode` tile
// in Settings, and it is deleted with the rest of the debug scaffolding in P6.

import 'dart:async';
import 'dart:convert';

import 'package:audio_service/audio_service.dart';
import 'package:flutter/services.dart';

import 'media3_engine.dart';
import 'native_channel.dart';
import 'native_stream_uri.dart';
import 'playback.dart';

/// What the probe observed, as timestamped lines plus the one bit that matters.
class NativeProbeResult {
  const NativeProbeResult({
    required this.lines,
    required this.verified,
    this.failure,
  });

  final List<String> lines;

  /// True when the player's position advanced while playing, i.e. decrypted bytes reached the
  /// decoder. It says nothing about what the bytes *sounded* like - only a human can.
  final bool verified;

  final String? failure;
}

/// The six values for [item], mirroring what `AudioPlayerHandler._getTrackUrl` does today for
/// the localhost URL: use the fallback track's details and id when Deezer supplied a fallback.
///
/// Returns null when the item has no playback details or an unusable id, which is the same
/// condition that makes the old path return null and skip the track.
DeezerStreamFields? streamFieldsFor(MediaItem item, int quality) {
  // `extras` is copied out rather than indexed as `item.extras?['key']`: a null-aware index
  // inside a conditional (`c ? m?['a'] : m?['b']`) is parsed as `? [list literal]` and does
  // not compile. Cost me a CI round trip to find.
  final Map<String, Object?> extras =
      Map<String, Object?>.from(item.extras ?? const <String, Object?>{});
  final Object? fallbackId = extras['fallbackId'];
  final String streamTrackId = fallbackId?.toString() ?? item.id;
  final Object? raw = fallbackId != null
      ? extras['playbackDetailsFallback']
      : extras['playbackDetails'];
  if (raw is! String) return null;

  final Object? decoded = jsonDecode(raw);
  if (decoded is! List || decoded.length < 3) return null;
  final List<Object?> details = decoded;

  final DeezerStreamFields fields = DeezerStreamFields(
    quality: quality,
    trackId: item.id,
    streamTrackId: streamTrackId,
    trackToken: details[2]?.toString() ?? '',
    mediaVersion: details[1]?.toString() ?? '',
    md5Origin: details[0]?.toString() ?? '',
  );
  return fields.isValid ? fields : null;
}

const MethodChannel _nativeChannel = MethodChannel('app.trosic/native');

/// Plays [fields]' track through the media3 session and pokes at it.
///
/// [pauseCurrent] is called first so the current (just_audio) player is not fighting the probe
/// for the audio output. [observe] bounds how long we wait for audio; a healthy stream starts
/// within a couple of seconds and a broken one never does.
Future<NativeProbeResult> runNativePlaybackProbe({
  required DeezerStreamFields fields,
  required Future<void> Function() pauseCurrent,
  PlaybackChannel? channel,
  Duration observe = const Duration(seconds: 15),
}) async {
  final List<String> lines = <String>[];
  final Stopwatch clock = Stopwatch()..start();
  void note(String message) => lines.add('${_stamp(clock)} $message');

  NativeProbeResult fail(String reason) {
    note('FAILED: $reason');
    return NativeProbeResult(lines: lines, verified: false, failure: reason);
  }

  // 1. Is the Kotlin resolver primed? Without an authorized client the URI cannot be resolved
  //    and the failure would otherwise look like a mysterious open() error from the player.
  try {
    final Map<Object?, Object?>? state = await _nativeChannel
        .invokeMapMethod<Object?, Object?>('nativeStreamingState');
    if (state != null) {
      final Object? resolverState = state['state'];
      final Object? resolverError = state['error'];
      note('resolver: state=$resolverState error=$resolverError');
      if (resolverState != 'ready') {
        return fail('native resolver is $resolverState (${resolverError ?? 'no detail'})');
      }
    }
  } on PlatformException catch (e) {
    note('resolver state unavailable: ${e.message}');
  }

  await pauseCurrent();

  final Media3PlaybackEngine engine = Media3PlaybackEngine(
    channel: channel ?? MethodChannelPlayback(),
    resolveUri: (TrackRef _) async => fields.toUriString(),
  );

  final List<StreamSubscription<PlayerSnapshot>> subscriptions =
      <StreamSubscription<PlayerSnapshot>>[];
  subscriptions.add(engine.state.listen((PlayerSnapshot snapshot) {
    note('state ${snapshot.phase.name} pos=${snapshot.position.inMilliseconds}ms '
        'playing=${snapshot.playing}${snapshot.error == null ? '' : ' error=${snapshot.error}'}');
  }));

  bool verified = false;
  try {
    note('uri: ${fields.toUriString()}');
    await engine.attach();
    note('session attached');

    await engine.setQueue(<TrackRef>[
      TrackRef(
        id: fields.trackId,
        title: 'probe',
        duration: const Duration(minutes: 3),
      ),
    ]);
    note('queue set');
    await engine.play();

    final Stopwatch wait = Stopwatch()..start();
    while (wait.elapsed < observe) {
      final PlayerSnapshot snapshot = engine.snapshot;
      if (snapshot.error != null) return fail('player error: ${snapshot.error}');
      if (snapshot.playing && snapshot.position > const Duration(seconds: 1)) {
        verified = true;
        note('audio is flowing: ${snapshot.position.inMilliseconds}ms decoded');
        break;
      }
      await Future<void>.delayed(const Duration(milliseconds: 250));
    }
    if (!verified) {
      return fail('no audio after ${observe.inSeconds}s '
          '(phase=${engine.snapshot.phase.name}, pos=${engine.snapshot.position.inMilliseconds}ms)');
    }

    // 2. Seeks. This is what :core:stream's arithmetic exists for: a seek lands mid-chunk, so
    //    the CDN range has to start on a chunk boundary and the reader has to know which chunk
    //    index it is looking at. A wrong answer here is a burst of noise, or silence.
    final Duration? duration = engine.snapshot.duration;
    for (final double fraction in <double>[0.5, 0.9]) {
      final Duration target = duration == null
          ? Duration(seconds: (fraction * 30).round())
          : Duration(milliseconds: (duration.inMilliseconds * fraction).round());
      final Duration before = engine.snapshot.position;
      await engine.seek(target);
      await Future<void>.delayed(const Duration(seconds: 3));
      final Duration after = engine.snapshot.position;
      final bool advanced = after > before;
      final bool near = (after - target).abs() < const Duration(seconds: 3);
      note('seek ${(fraction * 100).round()}% -> asked ${target.inMilliseconds}ms, '
          'at ${after.inMilliseconds}ms (advanced=$advanced, near=$near)');
      if (!advanced || !near) {
        note('seek looked wrong; listen to the report before trusting it');
      }
    }

    await engine.pause();
    note('done');
    return NativeProbeResult(lines: lines, verified: verified);
  } on PlatformException catch (e) {
    return fail('platform: ${e.code} ${e.message}');
  } catch (e) {
    return fail('$e');
  } finally {
    for (final StreamSubscription<PlayerSnapshot> subscription in subscriptions) {
      await subscription.cancel();
    }
    await engine.dispose();
  }
}

String _stamp(Stopwatch clock) {
  final int ms = clock.elapsedMilliseconds;
  return '${(ms ~/ 1000).toString().padLeft(2, '0')}.'
      '${(ms % 1000).toString().padLeft(3, '0')}';
}
