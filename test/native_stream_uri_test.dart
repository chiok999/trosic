// Parity tests for the Dart side of the streaming URI.
//
// The Kotlin side (`:core:stream`, DeezerStreamUriTest) has the same cases. If one of these
// fails, the two ends disagree about the wire format - which on a device looks like "the track
// never plays" with no useful error, so it is worth pinning here where it costs nothing.

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/playback/native_stream_uri.dart';

void main() {
  const DeezerStreamFields uri = DeezerStreamFields(
    quality: 3,
    trackId: '3135556',
    streamTrackId: '916424',
    trackToken: 'a+b/c==',
    mediaVersion: '5',
    md5Origin: '4d5d3f0d0b1a2c3d4e5f60718293a4b5',
  );

  test('every field survives the round trip', () {
    expect(DeezerStreamFields.parse(uri.toUriString()), uri);
  });

  test('a plus sign is a plus sign, not a space', () {
    expect(DeezerStreamFields.parse(uri.toUriString())!.trackToken, 'a+b/c==');
  });

  test('separators inside values are escaped', () {
    const DeezerStreamFields nasty = DeezerStreamFields(
      quality: 1,
      trackId: '1',
      streamTrackId: '2',
      trackToken: 'a&b=c%20d#e?f',
      mediaVersion: '5',
      md5Origin: 'abc',
    );
    expect(nasty.toUriString().contains('b=c'), isFalse);
    expect(DeezerStreamFields.parse(nasty.toUriString())!.trackToken, 'a&b=c%20d#e?f');
  });

  test('the Kotlin encoder and this one agree byte for byte', () {
    // Same input as the Kotlin test fixture: percent signs are escaped, never passed through.
    expect(uri.toUriString(),
        'trosic-stream://track?q=3&id=3135556&streamTrackId=916424'
        '&trackToken=a%2Bb%2Fc%3D%3D&mv=5'
        '&md5origin=4d5d3f0d0b1a2c3d4e5f60718293a4b5');
  });

  test('other schemes are not ours and parse to null', () {
    expect(DeezerStreamFields.parse('https://cdns-preview.dzcdn.net/stream/x.mp3'), isNull);
    expect(DeezerStreamFields.parse('file:///storage/emulated/0/offline/3135556'), isNull);
    expect(DeezerStreamFields.parse('http://localhost:36958/?id=3135556'), isNull);
  });

  test('our scheme is recognised before it is parsed', () {
    expect(DeezerStreamFields.isDeezerStream(uri.toUriString()), isTrue);
    expect(DeezerStreamFields.isDeezerStream('https://media.deezer.com/v1/get_url'), isFalse);
  });

  test('a missing token is an error, not a silent non-play', () {
    expect(
      () => DeezerStreamFields.parse(
          'trosic-stream://track?q=3&id=1&streamTrackId=1&mv=5&md5origin=abc'),
      throwsFormatException,
    );
  });

  test('a quality outside the Deezer range is rejected', () {
    expect(
      () => DeezerStreamFields.parse(
          'trosic-stream://track?q=0&id=1&streamTrackId=1&trackToken=t&mv=5&md5origin=abc'),
      throwsFormatException,
    );
  });

  test('quality 8 - ask - survives, because it is the default setting', () {
    // getQualityInt returns 8 for AudioQuality.ASK; the old localhost URL sent it too.
    final DeezerStreamFields ask = DeezerStreamFields(
      quality: 8,
      trackId: uri.trackId,
      streamTrackId: uri.streamTrackId,
      trackToken: uri.trackToken,
      mediaVersion: uri.mediaVersion,
      md5Origin: uri.md5Origin,
    );
    expect(ask.isValid, isTrue);
    expect(DeezerStreamFields.parse(ask.toUriString())!.quality, 8);
  });

  test('a truncated percent escape is an error', () {
    expect(
      () => DeezerStreamFields.parse(
          'trosic-stream://track?q=1&id=1&streamTrackId=1&trackToken=a%2&mv=5&md5origin=abc'),
      throwsFormatException,
    );
  });

  test('every quality the app can send is accepted', () {
    for (final int quality in <int>[1, 3, 8, 9]) {
      final DeezerStreamFields fields = DeezerStreamFields(
        quality: quality,
        trackId: uri.trackId,
        streamTrackId: uri.streamTrackId,
        trackToken: uri.trackToken,
        mediaVersion: uri.mediaVersion,
        md5Origin: uri.md5Origin,
      );
      expect(DeezerStreamFields.parse(fields.toUriString())!.quality, quality);
    }
  });
}
