// Lyric providers.
//
// Each provider answers with [LyricsHit]s that carry the *provider's* metadata, so the
// ranking code can throw away a sheet that belongs to another recording of the same song.
// Endpoints, parameters and limits follow Sonora's providers
// (https://github.com/sonorahq/sonora, GPL-3.0-or-later); see NOTICE.

import 'dart:async';
import 'dart:convert';
import 'dart:io' show zlib;

import 'package:http/http.dart' as http;
import 'package:logging/logging.dart';

import '../api/deezer.dart';
import '../api/definitions.dart';
import 'krc.dart';
import 'lrc.dart';
import 'models.dart';
import 'text.dart';
import 'ttml.dart';

const String kLyricsUserAgent = 'trosic (https://github.com/chiok999/trosic)';

/// Desktop Chrome UA, needed by the Musixmatch endpoints when they are added.
const Duration _timeout = Duration(seconds: 9);

abstract class LyricsProvider {
  /// Also the key in the provider priority list.
  String get name;

  /// Ranking bonus: sources that serve the app's own catalogue are trusted more.
  int get trust;

  Future<List<LyricsHit>> search(LyricsQuery query);
}

// ---------------------------------------------------------------------------
// LRCLIB — https://lrclib.net/docs
// ---------------------------------------------------------------------------

class LrclibProvider implements LyricsProvider {
  @override
  String get name => 'LRCLIB';

  @override
  int get trust => 0;

  @override
  Future<List<LyricsHit>> search(LyricsQuery query) async {
    final Uri uri = Uri.https('lrclib.net', '/api/search', <String, String>{
      'track_name': query.title,
      'artist_name': query.artist,
      if (query.album != null && query.album!.trim().isNotEmpty)
        'album_name': query.album!,
      if (query.duration != null && query.duration!.inSeconds > 0)
        'duration': '${query.duration!.inSeconds}',
    });

    final http.Response response = await http
        .get(uri, headers: <String, String>{'User-Agent': kLyricsUserAgent})
        .timeout(_timeout);
    if (response.statusCode != 200) return const [];

    final dynamic decoded = jsonDecode(response.body);
    if (decoded is! List) return const [];

    final hits = <LyricsHit>[];
    for (final dynamic item in decoded) {
      if (item is! Map) continue;
      final Map<String, dynamic> entry = item.cast<String, dynamic>();
      final String? synced = entry['syncedLyrics'] as String?;
      final String? plain = entry['plainLyrics'] as String?;
      final double? seconds = (entry['duration'] as num?)?.toDouble();

      final List<LyricsLine> lines = synced != null && synced.trim().isNotEmpty
          ? parseLrc(synced)
          : const [];

      hits.add(LyricsHit(
        source: name,
        trust: trust,
        title: (entry['trackName'] as String?) ?? query.title,
        artist: (entry['artistName'] as String?) ?? query.artist,
        album: entry['albumName'] as String?,
        duration:
            seconds == null ? null : Duration(milliseconds: (seconds * 1000).round()),
        lines: lines,
        plain: plain ?? '',
        instrumental: entry['instrumental'] == true,
      ));
    }
    return hits;
  }
}

// ---------------------------------------------------------------------------
// NetEase Cloud Music
// ---------------------------------------------------------------------------

class NeteaseProvider implements LyricsProvider {
  @override
  String get name => 'NetEase';

  @override
  int get trust => 0;

  static const int _candidates = 3;

  static const Map<String, String> _headers = <String, String>{
    'User-Agent': kLyricsUserAgent,
    'Referer': 'https://music.163.com',
  };

  @override
  Future<List<LyricsHit>> search(LyricsQuery query) async {
    final Uri searchUri = Uri.https('music.163.com', '/api/search/get', {
      's': '${query.title} ${query.artist}',
      'type': '1',
      'limit': '5',
    });
    final http.Response search =
        await http.get(searchUri, headers: _headers).timeout(_timeout);
    if (search.statusCode != 200) return const [];

    final dynamic decoded = jsonDecode(search.body);
    if (decoded is! Map) return const [];
    final dynamic result = decoded['result'];
    if (result is! Map) return const [];
    final dynamic songs = result['songs'];
    if (songs is! List) return const [];

    // Keep the songs whose length is closest to the track we are playing.
    final candidates = songs.whereType<Map>().map((e) => e.cast<String, dynamic>()).toList()
      ..sort((a, b) {
        final int left = _distance(a, query);
        final int right = _distance(b, query);
        return left.compareTo(right);
      });
    final shortlist = candidates.take(_candidates).toList();

    final List<List<LyricsHit>> answers = await Future.wait(shortlist.map(
      (song) => _sheet(song).catchError((Object error) {
        Logger.root.fine('lyrics: netease did not hand over ${song['id']}: $error');
        return const <LyricsHit>[];
      }),
    ));

    return answers.expand((e) => e).toList();
  }

  int _distance(Map<String, dynamic> song, LyricsQuery query) {
    final int millis = (song['duration'] as num?)?.toInt() ?? 0;
    final int wanted = query.duration?.inMilliseconds ?? 0;
    if (millis == 0 || wanted == 0) return 1 << 30;
    return (millis - wanted).abs();
  }

  Future<List<LyricsHit>> _sheet(Map<String, dynamic> song) async {
    final dynamic id = song['id'];
    if (id == null) return const [];

    final Uri uri = Uri.https('music.163.com', '/api/song/lyric/v1', {
      'id': '$id',
      'cp': 'false',
      'lv': '0',
      'tv': '0',
      'rv': '0',
      'kv': '0',
      'yv': '0',
      'ytv': '0',
      'yrv': '0',
    });
    final http.Response response =
        await http.get(uri, headers: _headers).timeout(_timeout);
    if (response.statusCode != 200) return const [];

    final dynamic decoded = jsonDecode(response.body);
    if (decoded is! Map) return const [];

    final String? yrc = _verse(decoded['yrc']);
    final String? lrc = _verse(decoded['lrc']);
    List<LyricsLine> lines = yrc != null ? parseYrc(yrc) : const [];
    if (lines.isEmpty && lrc != null) lines = parseLrc(lrc);

    final bool quiet = decoded['pureMusic'] == true ||
        (lines.isNotEmpty && looksInstrumental(lines));
    if (!quiet && lines.isEmpty && lrc == null) return const [];

    final String title = (song['name'] as String?) ?? '';
    final String artist = (song['artists'] as List?)
            ?.whereType<Map>()
            .map((e) => e['name'])
            .whereType<String>()
            .join(', ') ??
        '';
    final String? album = song['album'] is Map
        ? (song['album'] as Map)['name'] as String?
        : null;
    final int millis = (song['duration'] as num?)?.toInt() ?? 0;

    return <LyricsHit>[
      LyricsHit(
        source: name,
        trust: trust,
        title: title,
        artist: artist,
        album: album,
        duration: millis > 0 ? Duration(milliseconds: millis) : null,
        lines: quiet ? const [] : lines,
        plain: '',
        instrumental: quiet,
        writers: _writers(yrc ?? lrc ?? ''),
      ),
    ];
  }

  String? _verse(dynamic verse) {
    if (verse is! Map) return null;
    final dynamic lyric = verse['lyric'];
    if (lyric is! String || lyric.trim().isEmpty) return null;
    return lyric;
  }

  /// NetEase embeds credits as `{"c":[{"tx":"作词: …"}]}` lines inside the sheet.
  List<String> _writers(String sheet) {
    final writers = <String>[];
    for (final line in sheet.split('\n')) {
      if (!line.startsWith('{')) continue;
      try {
        final dynamic credit = jsonDecode(line);
        if (credit is! Map) continue;
        final String text = ((credit['c'] as List?) ?? const [])
            .whereType<Map>()
            .map((e) => e['tx'])
            .whereType<String>()
            .join();
        final int colon = text.indexOf(':') >= 0 ? text.indexOf(':') : text.indexOf('：');
        if (colon < 0) continue;
        final String label = text.substring(0, colon);
        if (!label.contains('作词') && !label.contains('作詞') && !label.contains('作曲')) {
          continue;
        }
        for (final name in text.substring(colon + 1).split('/')) {
          final trimmed = name.trim();
          if (trimmed.isNotEmpty && !writers.contains(trimmed)) writers.add(trimmed);
        }
      } catch (_) {
        continue;
      }
    }
    return writers;
  }
}

// ---------------------------------------------------------------------------
// KuGou — word-timed KRC sheets
// ---------------------------------------------------------------------------

class KugouProvider implements LyricsProvider {
  @override
  String get name => 'KuGou';

  @override
  int get trust => 0;

  static const int _songs = 4;
  static const int _sheets = 2;
  static const List<int> _cipher = <int>[
    0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47, //
    0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69,
  ];

  static const Map<String, String> _headers = <String, String>{
    'User-Agent': kLyricsUserAgent,
  };

  @override
  Future<List<LyricsHit>> search(LyricsQuery query) async {
    final Uri searchUri = Uri.https('mobiles.kugou.com', '/api/v3/search/song', {
      'format': 'json',
      'keyword': '${query.artist} ${query.title}',
      'page': '1',
      'pagesize': '20',
      'showtype': '1',
    });
    final http.Response search =
        await http.get(searchUri, headers: _headers).timeout(_timeout);
    if (search.statusCode != 200) return const [];

    final dynamic decoded = jsonDecode(search.body);
    if (decoded is! Map) return const [];
    final dynamic data = decoded['data'];
    final dynamic info = data is Map ? data['info'] : null;
    if (info is! List) return const [];

    final songs = info.whereType<Map>().map((e) => e.cast<String, dynamic>()).toList()
      ..sort((a, b) {
        final int left = (a['duration'] as num?)?.toInt() ?? 0;
        final int right = (b['duration'] as num?)?.toInt() ?? 0;
        final int wanted = query.duration?.inSeconds ?? 0;
        if (wanted == 0) return left.compareTo(right);
        return (left - wanted).abs().compareTo((right - wanted).abs());
      });
    final shortlist = songs.take(_songs).toList();

    final List<List<LyricsHit>> answers = await Future.wait(
      shortlist.map((song) => _hits(song, query.title).catchError((Object error) {
            Logger.root.fine('lyrics: kugou did not hand over ${song['hash']}: $error');
            return const <LyricsHit>[];
          })),
    );

    return answers.expand((e) => e).toList();
  }

  Future<List<LyricsHit>> _hits(Map<String, dynamic> song, String wantedTitle) async {
    final String? hash = song['hash'] as String?;
    if (hash == null || hash.isEmpty) return const [];

    final int seconds = (song['duration'] as num?)?.toInt() ?? 0;
    final Uri candidateUri = Uri.https('lyrics.kugou.com', '/search', {
      'ver': '1',
      'man': 'yes',
      'client': 'mobi',
      'hash': hash,
      'duration': '${seconds * 1000}',
    });
    final http.Response candidateResponse =
        await http.get(candidateUri, headers: _headers).timeout(_timeout);
    if (candidateResponse.statusCode != 200) return const [];

    final dynamic decodedCandidates = jsonDecode(candidateResponse.body);
    if (decodedCandidates is! Map) return const [];
    final dynamic candidates = decodedCandidates['candidates'];
    if (candidates is! List) return const [];

    final sheets = candidates.whereType<Map>().map((e) => e.cast<String, dynamic>()).toList()
      ..sort((a, b) {
        // krctype 2 is the word-timed sheet: try those first.
        final int left = (a['krctype'] as num?)?.toInt() == 2 ? 0 : 1;
        final int right = (b['krctype'] as num?)?.toInt() == 2 ? 0 : 1;
        return left.compareTo(right);
      });

    final hits = <LyricsHit>[];
    for (final candidate in sheets.take(_sheets)) {
      try {
        final String? krc = await _download(candidate);
        if (krc == null) continue;
        final hit = _hit(song, krc, wantedTitle);
        if (hit != null) hits.add(hit);
      } catch (error) {
        Logger.root.fine('lyrics: kugou sheet failed: $error');
      }
    }
    return hits;
  }

  Future<String?> _download(Map<String, dynamic> candidate) async {
    final Uri uri = Uri.https('lyrics.kugou.com', '/download', {
      'ver': '1',
      'client': 'pc',
      'id': '${candidate['id']}',
      'accesskey': '${candidate['accesskey']}',
      'fmt': 'krc',
      'charset': 'utf8',
    });
    final http.Response response =
        await http.get(uri, headers: _headers).timeout(_timeout);
    if (response.statusCode != 200) return null;

    final dynamic decoded = jsonDecode(response.body);
    if (decoded is! Map) return null;
    final dynamic content = decoded['content'];
    if (content is! String || content.isEmpty) return null;

    // base64 → 4-byte header → XOR with the fixed key → zlib inflate → KRC text.
    final List<int> packed = base64Decode(content);
    if (packed.length <= 4) return null;
    final List<int> masked = packed.sublist(4);
    final List<int> plain = List<int>.generate(
      masked.length,
      (i) => masked[i] ^ _cipher[i % _cipher.length],
    );
    return utf8.decode(zlib.decode(plain));
  }

  LyricsHit? _hit(Map<String, dynamic> song, String krc, String wantedTitle) {
    List<LyricsLine> lines = parseKrc(krc);
    final bool quiet = lines.isNotEmpty && looksInstrumental(lines);
    lines = normalizeLines(lines);
    if (lines.isEmpty && !quiet) return null;

    final String title = (song['songname'] as String?) ?? wantedTitle;
    final String singer = (song['singername'] as String?) ?? '';
    final int seconds = (song['duration'] as num?)?.toInt() ?? 0;
    final String? album = song['album_name'] as String?;

    return LyricsHit(
      source: name,
      trust: trust,
      title: title,
      artist: singer,
      album: album == null || album.isEmpty ? null : album,
      duration: seconds > 0 ? Duration(seconds: seconds) : null,
      lines: quiet ? const [] : lines,
      plain: '',
      instrumental: quiet,
    );
  }
}

// ---------------------------------------------------------------------------
// Deezer — the app's own catalogue, the most trusted source we have
// ---------------------------------------------------------------------------

class DeezerProvider implements LyricsProvider {
  @override
  String get name => 'Deezer';

  @override
  int get trust => 100;

  @override
  Future<List<LyricsHit>> search(LyricsQuery query) async {
    final String? trackId = query.trackId;
    if (trackId == null || trackId.isEmpty) return const [];

    try {
      final Lyrics sheet = await deezerAPI.lyrics(trackId);
      if (!sheet.isLoaded()) return const [];

      final lines = <LyricsLine>[];
      for (final line in sheet.syncedLyrics ?? const <SynchronizedLyric>[]) {
        final Duration? offset = line.offset;
        final String text = (line.text ?? '').trim();
        if (offset == null || text.isEmpty) continue;
        lines.add(LyricsLine(
          start: offset,
          end: line.duration == null ? null : offset + line.duration!,
          text: text,
        ));
      }

      return <LyricsHit>[
        LyricsHit(
          source: name,
          trust: trust,
          title: query.title,
          artist: query.artist,
          album: query.album,
          duration: query.duration,
          lines: normalizeLines(lines, trackLength: query.duration),
          plain: sheet.unsyncedLyrics ?? '',
          writers: (sheet.writers ?? '').trim().isEmpty
              ? const []
              : <String>[sheet.writers!.trim()],
        ),
      ];
    } catch (error) {
      Logger.root.fine('lyrics: deezer did not hand over $trackId: $error');
      return const [];
    }
  }
}

// ---------------------------------------------------------------------------
// Apple Music sheets via the Binimum catalogue — the most trusted online source
// ---------------------------------------------------------------------------

/// Apple's own sheets: syllable timing, background-vocal lanes and songwriters. Sonora
/// gives this source a trust of 180 (higher than anything else online), so it wins most
/// disputes about the same song.
class BinimumProvider implements LyricsProvider {
  @override
  String get name => 'Apple Music';

  @override
  int get trust => 180;

  @override
  Future<List<LyricsHit>> search(LyricsQuery query) async {
    final String? album =
        (query.album != null && query.album!.trim().isNotEmpty) ? query.album : null;

    List<Map<String, dynamic>> found = await _find(query, album);
    if (found.isEmpty && album != null) {
      // An album edition may be named differently in the catalogue; ask again without it.
      found = await _find(query, null);
    }
    // Word/syllable-timed sheets first — they are why this source is trusted.
    found.sort((a, b) {
      final int left = _worded(a) ? 0 : 1;
      final int right = _worded(b) ? 0 : 1;
      return left.compareTo(right);
    });

    Map<String, dynamic>? best;
    String? sheetUrl;
    for (final candidate in found) {
      final dynamic url = candidate['lyricsUrl'];
      if (url is! String || url.isEmpty) continue;
      best = candidate;
      sheetUrl = url;
      break;
    }
    if (best == null || sheetUrl == null) return const [];
    // Never fetch a sheet over plain http, whatever the catalogue says.
    if (!sheetUrl.startsWith('https://')) return const [];

    final http.Response response = await http
        .get(Uri.parse(sheetUrl),
            headers: <String, String>{'User-Agent': kLyricsUserAgent})
        .timeout(_timeout);
    if (response.statusCode != 200) return const [];

    final TtmlSheet? sheet = parseTtml(response.body);
    if (sheet == null || sheet.isEmpty) return const [];

    final int seconds = (best['duration'] as num?)?.toInt() ?? 0;
    final String albumName = (best['album_name'] as String?) ?? '';

    return <LyricsHit>[
      LyricsHit(
        source: name,
        trust: trust,
        title: ((best['track_name'] as String?) ?? '').isEmpty
            ? query.title
            : best['track_name'] as String,
        artist: ((best['artist_name'] as String?) ?? '').isEmpty
            ? query.artist
            : best['artist_name'] as String,
        album: albumName.isEmpty ? null : albumName,
        duration: seconds > 0 ? Duration(seconds: seconds) : null,
        lines: sheet.timed ? sheet.lines : const [],
        plain: sheet.timed ? '' : sheet.plain,
        writers: sheet.writers,
      ),
    ];
  }

  bool _worded(Map<String, dynamic> match) {
    final String timing = (match['timing_type'] as String?) ?? '';
    return timing == 'word' || timing == 'syllable';
  }

  Future<List<Map<String, dynamic>>> _find(
    LyricsQuery query,
    String? album,
  ) async {
    final Uri uri = Uri.https('lyrics-api.binimum.org', '/', <String, String>{
      'track': query.title,
      'artist': query.artist,
      if (album != null) 'album': album,
      if (query.duration != null && query.duration! > Duration.zero)
        'duration': '${query.duration!.inSeconds}',
    });

    final http.Response response = await http
        .get(uri, headers: <String, String>{'User-Agent': kLyricsUserAgent})
        .timeout(_timeout);
    // 404 simply means "nothing in the catalogue".
    if (response.statusCode == 404) return <Map<String, dynamic>>[];
    if (response.statusCode != 200) return <Map<String, dynamic>>[];

    final dynamic decoded = jsonDecode(response.body);
    if (decoded is! Map) return <Map<String, dynamic>>[];
    final dynamic results = decoded['results'];
    if (results is! List) return <Map<String, dynamic>>[];
    return results
        .whereType<Map>()
        .map((e) => e.cast<String, dynamic>())
        .toList();
  }
}
