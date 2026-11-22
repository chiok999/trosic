// Live smoke check for the lyric providers.
//
// The unit tests in lyrics_test.dart use synthetic sheets, so a provider that has the wrong
// field names would still pass them and simply return nothing on a phone. This file talks
// to the real endpoints and writes a summary the CI job annotates.
//
// It only runs when LIVE is defined (`flutter test --dart-define=LIVE=true`), so the normal
// build never depends on third-party APIs being up.

import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/models.dart';
import 'package:trosic/lyrics/musixmatch.dart';
import 'package:trosic/lyrics/providers.dart';
import 'package:trosic/lyrics/rank.dart';

const bool _live = bool.fromEnvironment('LIVE');

class _Track {
  const _Track(this.title, this.artist, this.album, this.seconds);

  final String title;
  final String artist;
  final String album;
  final int seconds;
}

/// A Western hit, a Japanese hit (where Apple/NetEase/KuGou differ most) and an old
/// catalogue staple.
const List<_Track> _tracks = <_Track>[
  _Track('Blinding Lights', 'The Weeknd', 'After Hours', 200),
  _Track('夜に駆ける', 'YOASOBI', 'THE BOOK', 261),
  _Track('Bohemian Rhapsody', 'Queen', 'A Night At The Opera', 355),
];

void main() {
  test('providers answer for known tracks', () async {
    if (!_live) {
      // ignore: avoid_print
      print('LIVE not defined - skipping the live provider check.');
      return;
    }

    final List<LyricsProvider> providers = <LyricsProvider>[
      BinimumProvider(),
      // Tokenised and throttled: it answers slowly or not at all, which is exactly why it
      // is worth watching here.
      MusixmatchProvider(),
      LrclibProvider(),
      NeteaseProvider(),
      KugouProvider(),
    ];

    final StringBuffer summary = StringBuffer();

    for (final _Track track in _tracks) {
      final LyricsQuery query = LyricsQuery(
        title: track.title,
        artist: track.artist,
        album: track.album,
        duration: Duration(seconds: track.seconds),
      );

      final List<LyricsHit> hits = <LyricsHit>[];
      for (final LyricsProvider provider in providers) {
        try {
          final List<LyricsHit> found = await provider
              .search(query)
              .timeout(const Duration(seconds: 15));
          hits.addAll(found);
          final String shape = found
              .map((hit) => hit.synced
                  ? '${hit.wordSynced ? 'word' : 'synced'}${hit.lines.length}L'
                  : 'plain${hit.plain.length}c')
              .join('+');
          summary.writeln('RESULT ${provider.name} | ${track.title} | '
              '${found.length} hits | ${shape.isEmpty ? '-' : shape}');
        } catch (error) {
          summary.writeln('RESULT ${provider.name} | ${track.title} | error: $error');
        }
      }

      final List<LyricsHit> ranked = rank(hits, query: query);
      summary.writeln('WINNER ${track.title} | '
          '${ranked.isEmpty ? 'none' : '${ranked.first.source} '
              '(${ranked.first.synced ? '${ranked.first.lines.length} lines' : 'plain'})'}'
          ' | ${ranked.length} candidates');
    }

    // Musixmatch is the one provider whose answer needs a second look: its metadata and its
    // sheet come from different macro calls, so a sheet that belongs to another song has to
    // be spotted by eye the first time.
    if (Platform.environment['LIVE_MUSIXMATCH'] != 'false') {
      for (final _Track track in _tracks) {
        final List<LyricsHit> found = await MusixmatchProvider().search(
          LyricsQuery(
            title: track.title,
            artist: track.artist,
            album: track.album,
            duration: Duration(seconds: track.seconds),
          ),
        );
        for (final LyricsHit hit in found) {
          summary.writeln('MXM ${track.title} -> "${hit.title}" / "${hit.artist}"'
              ' | len ${hit.duration?.inSeconds}s | ${hit.lines.length} lines'
              ' | first: ${hit.lines.take(2).map((l) => l.text).join(' // ')}');
        }
      }
    }

    final String path =
        Platform.environment['LIVE_SUMMARY'] ?? '/tmp/live_lyrics_summary.txt';
    try {
      await File(path).writeAsString(summary.toString());
    } catch (error) {
      // ignore: avoid_print
      print('cannot write the summary to $path: $error');
    }
    // ignore: avoid_print
    print(summary.toString());
  }, timeout: const Timeout(Duration(minutes: 4)));
}
