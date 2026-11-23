// The Dart twin of `:core:stream`'s `DeezerStreamUri`.
//
// A queue entry that has to be fetched and decrypted natively is identified by these six
// values, which are exactly what the Deezer API returned for the track and what
// `StreamServer` used to parse out of a localhost query string:
//
//     trosic-stream://track?q=3&id=3135556&streamTrackId=3135556&trackToken=…&mv=…&md5origin=…
//
// Encoding rules are the Kotlin ones, deliberately, rather than `Uri.encodeComponent`: only
// `A-Za-z0-9-_.~` survive unescaped and `+` stays a `+` (a token containing one must not
// decode as a space, or the CDN answers 403 for every seek). `native_stream_uri_test.dart`
// pins the round trip.

import 'dart:convert';

class DeezerStreamFields {
  const DeezerStreamFields({
    required this.quality,
    required this.trackId,
    required this.streamTrackId,
    required this.trackToken,
    required this.mediaVersion,
    required this.md5Origin,
  });

  static const String scheme = 'trosic-stream';

  /// 1 = 128 kbps MP3, 3 = 320 kbps MP3, 8 = "ask" (what the default setting sends via
  /// `settings.getQualityInt`'s default branch), 9 = FLAC.
  final int quality;

  /// The id the UI knows the track by.
  final String trackId;

  /// The id whose bytes are fetched; differs when Deezer suggests a fallback track.
  final String streamTrackId;
  final String trackToken;
  final String mediaVersion;
  final String md5Origin;

  /// 1..9, not just 1/3/9: quality 8 is `AudioQuality.ASK`, i.e. the default setting, and
  /// `StreamServer` always accepted it.
  static bool isValidQuality(int quality) => quality >= 1 && quality <= 9;

  static const List<String> _keys = <String>[
    'q',
    'id',
    'streamTrackId',
    'trackToken',
    'mv',
    'md5origin',
  ];

  bool get isValid =>
      isValidQuality(quality) &&
      trackId.isNotEmpty &&
      streamTrackId.isNotEmpty &&
      trackToken.isNotEmpty &&
      mediaVersion.isNotEmpty &&
      md5Origin.isNotEmpty;

  static bool isDeezerStream(String value) =>
      value.toLowerCase().startsWith('$scheme://');

  String toUriString() => '$scheme://track?q=$quality'
      '&id=${_encode(trackId)}'
      '&streamTrackId=${_encode(streamTrackId)}'
      '&trackToken=${_encode(trackToken)}'
      '&mv=${_encode(mediaVersion)}'
      '&md5origin=${_encode(md5Origin)}';

  Uri toUri() => Uri.parse(toUriString());

  /// Null when [value] is not ours; [ArgumentError] when it is ours but incomplete. A playback
  /// URI missing a token is a caller bug, not a track that should silently not play.
  static DeezerStreamFields? parse(String value) {
    if (!isDeezerStream(value)) return null;
    final int queryStart = value.indexOf('?');
    if (queryStart < 0) throw const FormatException('missing query');

    final Map<String, String> params = <String, String>{};
    for (final String pair in value.substring(queryStart + 1).split('&')) {
      if (pair.isEmpty) continue;
      final int eq = pair.indexOf('=');
      if (eq <= 0) throw FormatException('malformed parameter "$pair"');
      params[_decode(pair.substring(0, eq))] = _decode(pair.substring(eq + 1));
    }

    final List<String> missing = _keys
        .where((String k) => (params[k] ?? '').isEmpty)
        .toList(growable: false);
    if (missing.isNotEmpty) {
      throw FormatException('missing ${missing.join(', ')}');
    }

    final int? quality = int.tryParse(params['q']!);
    if (quality == null || !isValidQuality(quality)) {
      throw FormatException('unsupported quality "${params['q']}"');
    }

    return DeezerStreamFields(
      quality: quality,
      trackId: params['id']!,
      streamTrackId: params['streamTrackId']!,
      trackToken: params['trackToken']!,
      mediaVersion: params['mv']!,
      md5Origin: params['md5origin']!,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is DeezerStreamFields &&
      other.quality == quality &&
      other.trackId == trackId &&
      other.streamTrackId == streamTrackId &&
      other.trackToken == trackToken &&
      other.mediaVersion == mediaVersion &&
      other.md5Origin == md5Origin;

  @override
  int get hashCode => Object.hash(
        quality,
        trackId,
        streamTrackId,
        trackToken,
        mediaVersion,
        md5Origin,
      );

  @override
  String toString() => toUriString();

  // ---------------------------------------------------------------- encoding

  static const String _hex = '0123456789ABCDEF';

  static String _encode(String value) {
    final StringBuffer out = StringBuffer();
    for (final int byte in utf8.encode(value)) {
      final bool keep = (byte >= 0x61 && byte <= 0x7A) || // a-z
          (byte >= 0x41 && byte <= 0x5A) || // A-Z
          (byte >= 0x30 && byte <= 0x39) || // 0-9
          byte == 0x2D || // -
          byte == 0x5F || // _
          byte == 0x2E || // .
          byte == 0x7E; // ~
      if (keep) {
        out.writeCharCode(byte);
      } else {
        out
          ..write('%')
          ..write(_hex[(byte >> 4) & 0x0F])
          ..write(_hex[byte & 0x0F]);
      }
    }
    return out.toString();
  }

  static String _decode(String value) {
    if (!value.contains('%')) return value;
    final List<int> bytes = <int>[];
    for (int i = 0; i < value.length; i++) {
      final String char = value[i];
      if (char == '%') {
        if (i + 2 >= value.length) throw FormatException('truncated escape in "$value"');
        final int? hi = int.tryParse(value.substring(i + 1, i + 2), radix: 16);
        final int? lo = int.tryParse(value.substring(i + 2, i + 3), radix: 16);
        if (hi == null || lo == null) throw FormatException('bad escape in "$value"');
        bytes.add((hi << 4) | lo);
        i += 2;
      } else {
        bytes.add(char.codeUnitAt(0));
      }
    }
    return utf8.decode(bytes);
  }
}
