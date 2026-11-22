// Musixmatch — richsync sheets, ported from Sonora's `music/src/musixmatch/mod.rs`
// (GPL-3.0-or-later; see NOTICE).
//
// Three things make this provider different from the others:
//
//  * it is anonymous but *tokenised*: a desktop token is fetched once, and the lyrics
//    endpoints are useless without it;
//  * it throttles hard, so requests are spaced by `spacing` and a 401/402/403/429 puts the
//    whole provider to sleep for `cooldown` instead of hammering it;
//  * its richsync is the only format here that times *syllables inside words*, which is
//    what the karaoke screen likes best.
//
// Everything is bounded and failure is just an empty answer, like every other provider.

import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:logging/logging.dart';

import 'lrc.dart';
import 'models.dart';
import 'providers.dart';
import 'text.dart';

/// The desktop app's id: the web tokens it hands out are the ones Sonora uses.
const String _appId = 'web-desktop-app-v1.0';

/// A desktop Chrome UA. The desktop endpoints refuse the app's own UA.
const String _agent =
    'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
    '(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

final Uri _tokensUri = Uri.https('apic-desktop.musixmatch.com', '/ws/1.1/token.get');
final Uri _subtitlesUri =
    Uri.https('apic-desktop.musixmatch.com', '/ws/1.1/macro.subtitles.get');

const Duration _timeout = Duration(seconds: 9);

/// One second and a half between calls, the same spacing Sonora uses.
const Duration spacing = Duration(milliseconds: 1500);

/// After a throttle, leave the provider alone for ten minutes.
const Duration cooldown = Duration(seconds: 600);

/// Musixmatch's ranking bonus. Lower than Apple and Deezer: the sheets are good, but the
/// endpoints are unofficial and can stop answering at any time.
const int musixmatchTrust = 35;

class MusixmatchProvider implements LyricsProvider {
  MusixmatchProvider({DateTime Function()? clock}) : _clock = clock ?? DateTime.now;

  final DateTime Function() _clock;

  String? _token;
  DateTime? _lastRequest;
  DateTime? _blockedUntil;

  @override
  String get name => 'Musixmatch';

  @override
  int get trust => musixmatchTrust;

  @override
  Future<List<LyricsHit>> search(LyricsQuery query) async {
    try {
      final Map<String, dynamic>? calls = await _lookup(query);
      if (calls == null) return const <LyricsHit>[];
      final LyricsHit? result = _hit(calls);
      return result == null ? const <LyricsHit>[] : <LyricsHit>[result];
    } catch (error) {
      Logger.root.fine('lyrics: musixmatch failed: $error');
      return const <LyricsHit>[];
    }
  }

  // -------------------------------------------------------------------------
  // Throttling gate
  // -------------------------------------------------------------------------

  /// Waits out the spacing, or gives up when the provider is in cooldown.
  Future<bool> _ready() async {
    final DateTime now = _clock();
    final DateTime? blocked = _blockedUntil;
    if (blocked != null && now.isBefore(blocked)) return false;
    _blockedUntil = null;

    final DateTime? last = _lastRequest;
    if (last != null) {
      final Duration since = now.difference(last);
      if (since < spacing) {
        await Future<void>.delayed(spacing - since);
      }
    }
    _lastRequest = _clock();
    return true;
  }

  void _block() => _blockedUntil = _clock().add(cooldown);

  // -------------------------------------------------------------------------
  // Requests
  // -------------------------------------------------------------------------

  Future<Map<String, dynamic>?> _ask(Uri base, Map<String, String> params) async {
    final Uri uri = base.replace(queryParameters: params);
    final http.Response response = await http.get(uri, headers: const <String, String>{
      'User-Agent': _agent,
      // The desktop app always sends this cookie, even without a guid.
      'Cookie': 'x-mxm-token-guid=',
    }).timeout(_timeout);

    if (response.statusCode != 200) {
      Logger.root.fine('lyrics: musixmatch answered ${response.statusCode}');
      return null;
    }
    final dynamic decoded = jsonDecode(response.body);
    if (decoded is! Map) return null;
    final dynamic message = decoded['message'];
    if (message is! Map) return null;
    final dynamic header = message['header'];
    final dynamic body = message['body'];
    return <String, dynamic>{
      'status': header is Map ? header['status_code'] : null,
      'hint': header is Map ? header['hint'] : null,
      'body': body,
    };
  }

  /// A token, or null when Musixmatch refuses to hand one out.
  Future<String?> _validToken({bool renew = false}) async {
    if (!renew) {
      final String? kept = _token;
      if (kept != null) return kept;
    }
    _token = null;

    final Map<String, dynamic>? answer = await _ask(
      _tokensUri,
      <String, String>{'format': 'json', 'app_id': _appId},
    );
    if (answer == null) return null;

    switch (answer['status']) {
      case 200:
        final dynamic body = answer['body'];
        final dynamic token = body is Map ? body['user_token'] : null;
        if (token is! String || token.isEmpty || token.contains('UpgradeOnly')) {
          Logger.root.fine('lyrics: musixmatch handed out no usable token');
          return null;
        }
        _token = token;
        return token;
      case 401:
      case 402:
      case 403:
      case 429:
        _block();
        return null;
      default:
        return null;
    }
  }

  /// `message.body.macro_calls` from the subtitles macro, or null when there is nothing
  /// for this track.
  Future<Map<String, dynamic>?> _lookup(LyricsQuery query) async {
    for (final bool renew in <bool>[false, true]) {
      if (!await _ready()) return null;
      final String? token = await _validToken(renew: renew);
      if (token == null) return null;

      final Map<String, dynamic> params = <String, dynamic>{
        'format': 'json',
        'namespace': 'lyrics_richsynched',
        'subtitle_format': 'mxm',
        'optional_calls': 'track.richsync',
        'app_id': _appId,
        'usertoken': token,
        'q_track': query.title,
        'q_artist': query.artist,
      };
      if ((query.album ?? '').trim().isNotEmpty) params['q_album'] = query.album!;
      if ((query.duration?.inSeconds ?? 0) > 0) {
        params['q_duration'] = '${query.duration!.inSeconds}';
      }

      final Map<String, dynamic>? answer = await _ask(
        _subtitlesUri,
        params.map((key, value) => MapEntry<String, String>(key, '$value')),
      );
      if (answer == null) return null;

      switch (answer['status']) {
        case 200:
          final dynamic body = answer['body'];
          final dynamic calls = body is Map ? body['macro_calls'] : null;
          return calls is Map ? calls.cast<String, dynamic>() : null;
        case 401:
          if (answer['hint'] == 'renew') continue;
          _block();
          return null;
        case 402:
        case 403:
        case 429:
          _block();
          return null;
        case 404:
          return null;
        default:
          return null;
      }
    }
    return null;
  }

  // -------------------------------------------------------------------------
  // Response → LyricsHit
  // -------------------------------------------------------------------------

  LyricsHit? _hit(Map<String, dynamic> calls) {
    final Map<String, dynamic>? matched = _answered(calls['matcher.track.get']);
    final dynamic track = matched?['track'];
    if (track is! Map) return null;
    final Map<String, dynamic> meta = track.cast<String, dynamic>();

    final bool quiet = (meta['instrumental'] as num?)?.toInt() == 1;
    List<LyricsLine> lines = const <LyricsLine>[];
    if (!quiet) {
      lines = _richsync(calls) ?? _subtitles(calls) ?? const <LyricsLine>[];
      if (lines.isEmpty) return null;
    }

    final int length = (meta['track_length'] as num?)?.toInt() ?? 0;
    final String album = (meta['album_name'] as String?) ?? '';

    return LyricsHit(
      source: name,
      trust: trust,
      title: (meta['track_name'] as String?) ?? '',
      artist: (meta['artist_name'] as String?) ?? '',
      album: album.isEmpty ? null : album,
      duration: length > 0 ? Duration(seconds: length) : null,
      lines: quiet ? const <LyricsLine>[] : normalizeLines(lines),
      instrumental: quiet,
    );
  }

  /// Unwraps `{"message": {"header": {status_code}, "body": {...}}}` — every macro call has
  /// its own header, and a call that failed still arrives with a body of nulls.
  Map<String, dynamic>? _answered(dynamic wrapped, {String? property}) {
    if (wrapped is! Map) return null;
    final dynamic message = wrapped['message'];
    if (message is! Map) return null;
    final dynamic header = message['header'];
    final int? status = header is Map ? (header['status_code'] as num?)?.toInt() : null;
    if (status != 200) return null;
    dynamic body = message['body'];
    if (body is! Map) return null;
    if (property != null) body = body[property];
    return body is Map ? body.cast<String, dynamic>() : null;
  }

  /// Richsync: syllable timing inside words. This is the good one.
  List<LyricsLine>? _richsync(Map<String, dynamic> calls) {
    final Map<String, dynamic>? richsync =
        _answered(calls['track.richsync.get'], property: 'richsync');
    final dynamic raw = richsync?['richsync_body'];
    if (raw is! String || raw.isEmpty) return null;
    return parseRichsync(raw);
  }

  /// Line-timed fallback, in either shape Musixmatch serves: its own cue JSON, or plain LRC.
  List<LyricsLine>? _subtitles(Map<String, dynamic> calls) {
    final Map<String, dynamic>? body = _answered(calls['track.subtitles.get']);
    final dynamic list = body?['subtitle_list'];
    if (list is! List || list.isEmpty) return null;
    final dynamic first = list.first;
    if (first is! Map) return null;
    final dynamic subtitle = first['subtitle'];
    final dynamic raw = subtitle is Map ? subtitle['subtitle_body'] : null;
    if (raw is! String || raw.trim().isEmpty) return null;
    return parseSubtitle(raw);
  }

}

Duration _seconds(double value) =>
    Duration(milliseconds: (value * 1000).round());

/// Richsync JSON (`[{"ts": 1.5, "te": 3.0, "x": "line", "l": [{"c": "word ", "o": 0}]}]`)
/// as lines with syllable timing. Returns null when the payload is not usable.
///
/// Top-level so it can be tested without a network: this is the parser most likely to be
/// wrong, because Musixmatch is the only provider here that times syllables *inside* words.
List<LyricsLine>? parseRichsync(String raw) {
  final dynamic decoded;
  try {
    decoded = jsonDecode(raw);
  } catch (error) {
    Logger.root.fine('lyrics: musixmatch richsync is not JSON: $error');
    return null;
  }
  if (decoded is! List) return null;

  final List<LyricsLine> lines = <LyricsLine>[];
  for (final dynamic entry in decoded) {
    if (entry is! Map) continue;
    final double start = (entry['ts'] as num?)?.toDouble() ?? 0;
    final double declaredEnd = (entry['te'] as num?)?.toDouble() ?? start;
    final Duration lineStart = _seconds(start);
    final Duration lineEnd =
        _seconds(declaredEnd > start ? declaredEnd : start);
    final String text = ((entry['x'] as String?) ?? '').trim();

    final List<LyricsWord> words = <LyricsWord>[];
    final dynamic tokens = entry['l'];
    if (tokens is List) {
      final List<Map> sung = tokens.whereType<Map>().toList();
      for (var i = 0; i < sung.length; i++) {
        final dynamic token = sung[i];
        final String body = (token['c'] as String?) ?? '';
        if (body.isEmpty) continue;
        final double offset = (token['o'] as num?)?.toDouble() ?? 0;
        final Duration opened = _seconds(start + offset);
        final Duration closed = i + 1 < sung.length
            ? _seconds(start + ((sung[i + 1]['o'] as num?)?.toDouble() ?? offset))
            : lineEnd;
        final Duration wordEnd = closed > opened ? closed : opened;

        if (body.trim().isEmpty && words.isNotEmpty) {
          // A whitespace token belongs to the word before it: richsync splits on syllables
          // and leaves the spaces between them as tokens of their own.
          final LyricsWord previous = words.removeLast();
          words.add(LyricsWord(
            start: previous.start,
            end: previous.end != null && previous.end! > wordEnd
                ? previous.end
                : wordEnd,
            text: previous.text + body,
          ));
          continue;
        }
        words.add(LyricsWord(start: opened, end: wordEnd, text: body));
      }
    }

    if (text.isEmpty && words.isEmpty) continue;
    lines.add(LyricsLine(
      start: lineStart,
      end: lineEnd,
      text: text.isEmpty ? words.map((word) => word.text).join().trim() : text,
      words: words,
    ));
  }

  return lines.isEmpty ? null : lines;
}

/// Musixmatch's own cue JSON (`[{"text": "line", "time": {"total": 12.5}}]`), with plain
/// LRC as the fallback shape.
List<LyricsLine>? parseSubtitle(String raw) {
  final String text = raw.trim();
  final dynamic decoded;
  try {
    decoded = jsonDecode(text);
  } catch (_) {
    final List<LyricsLine> lrc = parseLrc(text);
    return lrc.isEmpty ? null : lrc;
  }
  if (decoded is! List) return null;

  final List<LyricsLine> lines = <LyricsLine>[];
  for (final dynamic cue in decoded) {
    if (cue is! Map) continue;
    final dynamic time = cue['time'];
    final dynamic total = time is Map ? time['total'] : null;
    final double? at = total is num ? total.toDouble() : null;
    final String body = ((cue['text'] as String?) ?? '').trim();
    if (at == null || body.isEmpty) continue;
    lines.add(LyricsLine(start: _seconds(at), text: body));
  }
  return lines.isEmpty ? null : lines;
}
