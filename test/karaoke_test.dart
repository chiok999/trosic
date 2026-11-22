// Unit tests for the karaoke layer behind the lyrics screen: the word wipe, the line
// lookup and the smooth clock. These are the parts of the screen that cannot be checked by
// looking at it once — an off-by-one word ending or a clock that drifts only shows up three
// minutes into a song.

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/karaoke.dart';
import 'package:trosic/lyrics/models.dart';
import 'package:trosic/lyrics/providers.dart';
import 'package:trosic/lyrics/service.dart';

Duration ms(int value) => Duration(milliseconds: value);

LyricsWord word(int start, int? end, String text) =>
    LyricsWord(start: ms(start), end: end == null ? null : ms(end), text: text);

void main() {
  group('litFraction', () {
    test('nothing is lit before a word starts', () {
      expect(litFraction(ms(1000), ms(2000), ms(999)), 0);
      expect(litFraction(ms(1000), ms(2000), ms(1000)), 0);
    });

    test('a word half way through is half lit', () {
      expect(litFraction(ms(1000), ms(2000), ms(1500)), closeTo(0.5, 1e-9));
    });

    test('a word that has finished stays lit', () {
      expect(litFraction(ms(1000), ms(2000), ms(2000)), 1);
      expect(litFraction(ms(1000), ms(2000), ms(90000)), 1);
    });

    test('a word with no end stamp uses the fallback length', () {
      final Duration start = ms(1000);
      expect(litFraction(start, null, start + (fallbackWordLength ~/ 2)),
          closeTo(0.5, 1e-9));
      expect(litFraction(start, null, start + fallbackWordLength), 1);
    });

    test('an end stamp at or before the start counts as missing', () {
      expect(litFraction(ms(1000), ms(1000), ms(1000)), 0);
      expect(litFraction(ms(1000), ms(1000), ms(1001)), closeTo(0.0025, 1e-9));
      expect(litFraction(ms(1000), ms(1000), ms(1400)), 1);
    });
  });

  group('karaokeTokens', () {
    final List<LyricsWord> words = <LyricsWord>[
      word(1000, 1400, 'Hello '),
      word(1400, 1800, 'world'),
    ];

    test('words light up one at a time', () {
      final List<KaraokeToken> at1600 =
          karaokeTokens(text: 'Hello world', words: words, position: ms(1600));
      expect(at1600.map((KaraokeToken t) => t.text).join(), 'Hello world');
      expect(at1600[0].lit, 1);
      expect(at1600[1].lit, closeTo(0.5, 1e-9));
    });

    test('the word being sung is part way lit', () {
      final List<KaraokeToken> tokens =
          karaokeTokens(text: 'Hello world', words: words, position: ms(1200));
      expect(tokens[0].lit, closeTo(0.5, 1e-9));
      expect(tokens[1].lit, 0);
      expect(tokens.first.sung, isFalse);
    });

    test('a word without an end stamp borrows the next word start', () {
      final List<KaraokeToken> tokens = karaokeTokens(
        text: 'Hello world',
        words: <LyricsWord>[word(1000, null, 'Hello '), word(2000, null, 'world')],
        position: ms(1500),
      );
      expect(tokens[0].lit, closeTo(0.5, 1e-9));
    });

    test('a word whose end stamp equals its start borrows the next word start', () {
      final List<KaraokeToken> tokens = karaokeTokens(
        text: 'Hello world',
        words: <LyricsWord>[word(1000, 1000, 'Hello '), word(2000, 2000, 'world')],
        position: ms(1500),
      );
      expect(tokens[0].lit, closeTo(0.5, 1e-9));
    });

    test('every word sung is fully lit', () {
      final List<KaraokeToken> tokens =
          karaokeTokens(text: 'Hello world', words: words, position: ms(5000));
      expect(tokens.every((KaraokeToken t) => t.sung), isTrue);
    });

    test('a sheet that only times part of the line falls back to the whole line', () {
      final List<KaraokeToken> tokens = karaokeTokens(
        text: 'This line is only partly timed, honestly',
        words: <LyricsWord>[word(1000, 1200, 'This ')],
        position: ms(1100),
      );
      expect(tokens, hasLength(1));
      expect(tokens.single.text, 'This line is only partly timed, honestly');
      expect(tokens.single.lit, greaterThan(0));
    });

    test('whitespace inside provider words is normalised', () {
      final List<KaraokeToken> tokens = karaokeTokens(
        text: 'Hello world',
        words: <LyricsWord>[word(1000, 1400, 'Hello\n   '), word(1400, 1800, 'world')],
        position: ms(900),
      );
      expect(tokens[0].text, 'Hello ');
      expect(tokens.map((KaraokeToken t) => t.text).join(), 'Hello world');
    });

    test('a line without word timing lights up as a whole', () {
      final List<KaraokeToken> before = karaokeTokens(
        text: 'plain line',
        lineStart: ms(1000),
        position: ms(900),
      );
      expect(before.single.text, 'plain line');
      expect(before.single.lit, 0);

      final List<KaraokeToken> after = karaokeTokens(
        text: 'plain line',
        lineStart: ms(1000),
        lineEnd: ms(3000),
        position: ms(1200),
      );
      expect(after.single.lit, closeTo(0.1, 1e-9));
    });
  });

  group('instrumentalBreaks', () {
    test('tightly packed lines have no break', () {
      expect(
        instrumentalBreaks(
          <Duration>[ms(1000), ms(4000), ms(7000)],
          <Duration?>[ms(3500), ms(6500), ms(9000)],
        ),
        isEmpty,
      );
    });

    test('a long gap between sung lines is a break', () {
      expect(
        instrumentalBreaks(
          <Duration>[ms(1000), ms(20000)],
          <Duration?>[ms(3000), ms(24000)],
        ),
        <int>{0},
      );
    });

    test('a line with no end needs a much bigger gap to count', () {
      final List<Duration> starts = <Duration>[ms(1000), ms(11000)];
      // 10 s apart, but the end is unknown: not a break.
      expect(instrumentalBreaks(starts, <Duration?>[null, null]), isEmpty);
      // 14 s apart: a break even without an end stamp.
      expect(
        instrumentalBreaks(<Duration>[ms(1000), ms(15000)], <Duration?>[null, null]),
        <int>{0},
      );
    });

    test('a missing ends list is handled', () {
      expect(
        instrumentalBreaks(<Duration>[ms(1000), ms(20000)], const <Duration?>[]),
        <int>{0},
      );
    });
  });

  group('activeLineIndex', () {
    final List<Duration> starts = <Duration>[ms(5000), ms(9000), ms(14000)];

    test('the intro highlights nothing', () {
      expect(activeLineIndex(starts, ms(0)), -1);
      expect(activeLineIndex(starts, ms(4999)), -1);
    });

    test('a line becomes active on its exact start', () {
      expect(activeLineIndex(starts, ms(5000)), 0);
      expect(activeLineIndex(starts, ms(8999)), 0);
      expect(activeLineIndex(starts, ms(9000)), 1);
    });

    test('the last line stays active to the end of the song', () {
      expect(activeLineIndex(starts, ms(600000)), 2);
    });

    test('an empty sheet has no active line', () {
      expect(activeLineIndex(const <Duration>[], ms(1000)), -1);
    });
  });

  group('lineOpacity', () {
    test('the active line is fully opaque', () {
      expect(lineOpacity(0), 1);
    });

    test('lines fade with distance and never vanish', () {
      final List<double> steps = <double>[
        for (var d = 1; d <= 8; d++) lineOpacity(d),
      ];
      for (var i = 1; i < steps.length; i++) {
        expect(steps[i], lessThanOrEqualTo(steps[i - 1]));
      }
      expect(steps.first, 0.40);
      expect(steps.last, greaterThanOrEqualTo(0.08));
    });

    test('during the intro the sheet is dimmed but readable', () {
      expect(lineOpacity(-1), greaterThan(0.08));
      expect(lineOpacity(-1), lessThan(0.40));
    });
  });

  group('lineBlurSigma', () {
    test('the active line is never blurred', () {
      expect(lineBlurSigma(0, enabled: true), 0);
      expect(lineBlurSigma(0, enabled: false), 0);
    });

    test('neighbours blur harder with distance', () {
      final double near = lineBlurSigma(1, enabled: true);
      final double mid = lineBlurSigma(2, enabled: true);
      final double far = lineBlurSigma(3, enabled: true);
      expect(near, greaterThan(0));
      expect(mid, greaterThan(near));
      expect(far, greaterThan(mid));
    });

    test('nothing beyond three lines pays for a blur layer', () {
      expect(lineBlurSigma(4, enabled: true), 0);
      expect(lineBlurSigma(12, enabled: true), 0);
    });

    test('the toggle turns every blur off', () {
      for (var d = 0; d <= 6; d++) {
        expect(lineBlurSigma(d, enabled: false), 0);
      }
    });
  });

  group('SmoothPosition', () {
    test('a paused player reports exactly what it was given', () {
      final SmoothPosition smooth = SmoothPosition();
      smooth.update(ms(42000), playing: false);
      expect(smooth.position, ms(42000));
    });

    test('a playing player advances between reports', () {
      DateTime now = DateTime(2026, 1, 1, 12);
      final SmoothPosition smooth = SmoothPosition(now: () => now);

      smooth.update(ms(10000), playing: true);
      expect(smooth.position, ms(10000));

      now = now.add(ms(500));
      expect(smooth.position, ms(10500));
    });

    test('every report re-anchors, which is what kills drift', () {
      DateTime now = DateTime(2026, 1, 1, 12);
      final SmoothPosition smooth = SmoothPosition(now: () => now);

      smooth.update(ms(10000), playing: true);
      now = now.add(ms(500));
      expect(smooth.position, ms(10500));

      // The player is the authority: it says 10.6 s, so that is where we are.
      smooth.update(ms(10600), playing: true);
      expect(smooth.position, ms(10600));

      now = now.add(ms(400));
      expect(smooth.position, ms(11000));
    });

    test('pausing freezes the projection', () {
      DateTime now = DateTime(2026, 1, 1, 12);
      final SmoothPosition smooth = SmoothPosition(now: () => now);

      smooth.update(ms(10000), playing: true);
      now = now.add(ms(200));
      smooth.update(ms(10200), playing: false);
      now = now.add(const Duration(seconds: 30));
      expect(smooth.position, ms(10200));
    });
  });

  group('toApp', () {
    final LyricsService service = LyricsService(providers: const <LyricsProvider>[]);

    test('word timing survives the conversion to the app model', () {
      final LyricsHit hit = LyricsHit(
        source: 'Apple Music',
        trust: 180,
        title: 'Song',
        artist: 'Artist',
        lines: <LyricsLine>[
          LyricsLine(
            start: ms(1000),
            end: ms(2000),
            text: 'Hello world',
            words: <LyricsWord>[word(1000, 1400, 'Hello '), word(1400, 2000, 'world')],
          ),
        ],
      );

      final app = service.toApp(hit);
      expect(app.source, 'Apple Music');
      expect(app.isWordSynced, isTrue);
      expect(app.syncedLyrics, hasLength(1));
      expect(app.syncedLyrics!.single.words, hasLength(2));
      expect(app.syncedLyrics!.single.words!.last.text, 'world');
      expect(app.syncedLyrics!.single.duration, ms(1000));
    });

    test('a line-timed sheet converts without words and is not word synced', () {
      final LyricsHit hit = LyricsHit(
        source: 'LRCLIB',
        trust: 0,
        title: 'Song',
        artist: 'Artist',
        lines: <LyricsLine>[
          LyricsLine(start: ms(1000), end: ms(2000), text: 'Hello'),
          LyricsLine(start: ms(2000), end: ms(3000), text: 'World'),
        ],
      );

      final app = service.toApp(hit);
      expect(app.isWordSynced, isFalse);
      expect(app.syncedLyrics!.every((lyric) => lyric.words == null), isTrue);
    });

    test('plain sheets keep the source and drop the timing', () {
      final LyricsHit hit = LyricsHit(
        source: 'NetEase',
        trust: 0,
        title: 'Song',
        artist: 'Artist',
        plain: 'one\ntwo',
      );

      final app = service.toApp(hit);
      expect(app.source, 'NetEase');
      expect(app.isWordSynced, isFalse);
      expect(app.unsyncedLyrics, 'one\ntwo');
    });
  });
}
