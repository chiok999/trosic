// Unit tests for the lyrics pipeline. These are cheap and they guard the parsers and the
// ranking rules, which are the parts that cannot be checked by looking at the screen.

import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/cache.dart';
import 'package:trosic/lyrics/krc.dart';
import 'package:trosic/lyrics/lrc.dart';
import 'package:trosic/lyrics/models.dart';
import 'package:trosic/lyrics/rank.dart';
import 'package:trosic/lyrics/text.dart';
import 'package:trosic/lyrics/ttml.dart';

LyricsLine line(int startSeconds, int endSeconds, String text) => LyricsLine(
      start: Duration(seconds: startSeconds),
      end: Duration(seconds: endSeconds),
      text: text,
    );

/// A synced sheet that spans [seconds], so the truncation rule can be exercised.
List<LyricsLine> sheet(int seconds) {
  final List<LyricsLine> lines = <LyricsLine>[];
  for (int at = 0; at < seconds - 5; at += 20) {
    lines.add(line(at, at + 20, 'line at $at'));
  }
  lines.add(line(seconds - 5, seconds, 'last line'));
  return lines;
}

void main() {
  group('LRC', () {
    test('reads timestamps, closes lines and keeps the order', () {
      final lines = parseLrc('''
[ti:Test]
[00:10.00]First
[00:12.50]Second
[00:15.00][00:20.00]Chorus
''');
      expect(lines.length, 4);
      expect(lines[0].text, 'First');
      expect(lines[0].start, const Duration(seconds: 10));
      expect(lines[0].end, const Duration(milliseconds: 12500));
      expect(lines[1].start, const Duration(milliseconds: 12500));
      expect(lines[3].start, const Duration(seconds: 20));
      expect(lines[3].text, 'Chorus');
    });

    test('applies the offset tag to lines and words', () {
      final lines = parseLrc('''
[offset:500]
[00:10.00]<00:10.00>Hel<00:10.50>lo
''');
      expect(lines.single.start, const Duration(milliseconds: 10500));
      expect(lines.single.text, 'Hello');
      expect(lines.single.words.length, 2);
      expect(lines.single.words.first.start, const Duration(milliseconds: 10500));
      expect(lines.single.words.last.start, const Duration(milliseconds: 11000));
    });

    test('drops section labels and credit lines', () {
      final lines = parseLrc('''
[00:01.00]Lyrics: Somebody
[00:02.00][Chorus]
[00:03.00]Real line
''');
      expect(lines.length, 1);
      expect(lines.single.text, 'Real line');
    });

    test('ignores sheets with nothing timed', () {
      expect(parseLrc('just some text'), isEmpty);
    });
  });

  group('word-timed formats', () {
    test('KRC', () {
      final lines = parseKrc('''
[ti:Test]
[id:\$00000000]
[1000,2000]<0,500,0>Hello <500,500,0>world
''');
      expect(lines.length, 1);
      expect(lines.single.text, 'Hello world');
      expect(lines.single.start, const Duration(seconds: 1));
      expect(lines.single.end, const Duration(seconds: 3));
      expect(lines.single.words.length, 2);
      expect(lines.single.words.first.start, const Duration(seconds: 1));
      expect(lines.single.words.last.start, const Duration(milliseconds: 1500));
    });

    test('YRC', () {
      final lines = parseYrc('[1000,2000](0,500,0)Hello (500,500,0)world');
      expect(lines.single.text, 'Hello world');
      expect(lines.single.words.length, 2);
      expect(lines.single.wordTimed, isTrue);
    });
  });

  group('text', () {
    test('fold keeps letters and digits only', () {
      expect(fold('Hello, World! 2'), 'helloworld2');
      expect(fold('夜に駆ける'), '夜に駆ける');
    });

    test('alike tolerates suffixes but not different songs', () {
      expect(alike('Song', 'Song (Remastered 2011)'), isTrue);
      expect(alike('Song', 'Song - Live'), isTrue);
      // The rule is containment-based, like Sonora's: a longer title that still
      // contains the shorter one and is less than twice its length counts as alike.
      expect(alike('Song', 'Song II'), isTrue);
      expect(alike('Song', 'Completely other'), isFalse);
    });

    test('artistsAlike matches any single name', () {
      expect(artistsAlike('A, B', 'B'), isTrue);
      expect(artistsAlike('A & B', 'B feat. C'), isTrue);
      expect(artistsAlike('A', 'Z'), isFalse);
    });
  });

  group('ranking', () {
    final query = LyricsQuery(
      title: 'Song',
      artist: 'Artist',
      duration: const Duration(seconds: 200),
    );

    LyricsHit hit(String source, {List<LyricsLine>? lines, String plain = '', int duration = 200, String title = 'Song'}) =>
        LyricsHit(
          source: source,
          trust: 0,
          title: title,
          artist: 'Artist',
          duration: Duration(seconds: duration),
          lines: lines,
          plain: plain,
        );

    test('synced beats plain', () {
      final ranked = rank(
        <LyricsHit>[
          hit('Plain', plain: 'a\nb\nc'),
          hit('Synced', lines: sheet(200)),
        ],
        query: query,
      );
      expect(ranked.first.source, 'Synced');
    });

    test('a sheet for another recording is dropped', () {
      final ranked = rank(
        <LyricsHit>[
          hit('Wrong', lines: sheet(200), duration: 300),
          hit('Other', lines: sheet(200), title: 'Different song'),
          hit('Right', lines: sheet(200)),
        ],
        query: query,
      );
      expect(ranked.length, 1);
      expect(ranked.single.source, 'Right');
    });

    test('a truncated sheet loses to a full plain one', () {
      final ranked = rank(
        <LyricsHit>[
          hit('Truncated', lines: sheet(50)),
          hit('Plain', plain: 'a\nb\nc'),
        ],
        query: query,
      );
      expect(ranked.first.source, 'Plain');
    });

    test('identical sheets collapse to one', () {
      final ranked = rank(
        <LyricsHit>[
          hit('One', lines: sheet(200)),
          hit('Two', lines: sheet(200)),
        ],
        query: query,
      );
      expect(ranked.length, 1);
    });

    test('word-timed sheets grade higher and win', () {
      final worded = <LyricsLine>[
        LyricsLine(
          start: Duration.zero,
          end: const Duration(seconds: 200),
          text: 'line',
          words: <LyricsWord>[
            LyricsWord(start: Duration.zero, text: 'li'),
            LyricsWord(start: const Duration(milliseconds: 300), text: 'ne'),
          ],
        ),
      ];
      final LyricsHit wordedHit = hit('Worded', lines: worded);
      expect(grade(wordedHit, query, preferWordSynced: true), 3);
      expect(grade(wordedHit, query, preferWordSynced: false), 2);
      expect(
        rank(<LyricsHit>[hit('Synced', lines: sheet(200)), wordedHit],
                query: query, preferWordSynced: true)
            .first
            .source,
        'Worded',
      );
    });

    test('provider order breaks ties between equal sheets', () {
      final ranked = rank(
        <LyricsHit>[
          hit('B', lines: sheet(200)),
          hit('A', lines: sheet(180)),
        ],
        query: query,
        priority: <String>['B', 'A'],
      );
      expect(ranked.first.source, 'B');
    });

    test('instrumental hits never outrank a real sheet', () {
      final instrumental = LyricsHit(
        source: 'Instrumental',
        trust: 0,
        title: 'Song',
        artist: 'Artist',
        duration: const Duration(seconds: 200),
        instrumental: true,
      );
      final ranked = rank(
        <LyricsHit>[instrumental, hit('Synced', lines: sheet(200))],
        query: query,
      );
      expect(ranked.first.source, 'Synced');
    });

    test('shouted placeholder sheets are rejected', () {
      final shout = <LyricsLine>[
        line(0, 1, 'AHHHHHHH!!!'),
        line(1, 2, 'OHHHHHHHH!!!'),
        line(2, 3, 'AHHHHHHH!!!'),
      ];
      final ranked = rank(
        <LyricsHit>[
          hit('Shout', lines: shout),
          hit('Plain', plain: 'a\nb\nc'),
        ],
        query: query,
      );
      expect(ranked.map((h) => h.source), <String>['Plain']);
    });
  });

  group('TTML (Apple Music)', () {
    const String sample = '''<?xml version="1.0" encoding="UTF-8"?>
<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xml:lang="en">
  <head><metadata>
    <ttm:agent xml:id="v1" type="person"/>
    <ttm:agent xml:id="v2" type="person"/>
    <ttm:songwriter>Writer One</ttm:songwriter>
    <ttm:songwriter>Writer Two</ttm:songwriter>
  </metadata></head>
  <body><div>
    <p begin="00:12.000" end="00:15.000" ttm:agent="v1"><span begin="00:12.000" end="00:12.400">Hel</span><span begin="00:12.400" end="00:12.900">lo</span><span ttm:role="x-bg"><span begin="00:13.000" end="00:13.400">(ooh)</span></span></p>
    <p begin="00:15.000" end="00:17.000" ttm:agent="v2">Backing</p>
  </div></body>
</tt>''';

    test('reads syllable timing and keeps background vocals out of the text', () {
      final sheet = parseTtml(sample);
      expect(sheet, isNotNull);
      expect(sheet!.timed, isTrue);
      expect(sheet.lines.length, 2);
      expect(sheet.lines.first.text, 'Hello');
      expect(sheet.lines.first.words.length, 2);
      expect(sheet.lines.first.words.last.start,
          const Duration(milliseconds: 12400));
      expect(sheet.lines.first.start, const Duration(seconds: 12));
      expect(sheet.lines.first.end, const Duration(seconds: 15));
      expect(sheet.writers, <String>['Writer One', 'Writer Two']);
      // The background span is out of the sung text but not lost: the screen draws it as a
      // lane of its own.
      expect(sheet.lines.first.hasBackground, isTrue);
      expect(sheet.lines.first.background, '(ooh)');
      expect(sheet.lines.last.background, '');
    });

    test('background lanes survive the cache round trip', () {
      final LyricsLine line = LyricsLine(
        start: const Duration(seconds: 1),
        text: 'sung',
        background: 'ooh ooh',
      );
      expect(LyricsLine.fromJson(line.toJson()).background, 'ooh ooh');
      expect(LyricsLine.fromJson(line.toJson()).text, 'sung');
    });

    test('a sheet without timings is plain text', () {
      final sheet = parseTtml(
        '<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p>Just words</p></div></body></tt>',
      );
      expect(sheet!.timed, isFalse);
      expect(sheet.plain, 'Just words');
    });

    test('malformed documents are refused', () {
      expect(parseTtml('<not xml'), isNull);
    });
  });

  group('source trust', () {
    final query = LyricsQuery(
      title: 'Song',
      artist: 'Artist',
      duration: const Duration(seconds: 200),
    );

    test('the Apple sheet outranks a synced sheet from a free source', () {
      final apple = LyricsHit(
        source: 'Apple Music',
        trust: 180,
        title: 'Song',
        artist: 'Artist',
        duration: const Duration(seconds: 200),
        lines: sheet(200),
      );
      final lrclib = LyricsHit(
        source: 'LRCLIB',
        trust: 0,
        title: 'Song',
        artist: 'Artist',
        duration: const Duration(seconds: 200),
        lines: sheet(180),
      );
      expect(rank(<LyricsHit>[lrclib, apple], query: query).first.source,
          'Apple Music');
    });
  });


  group('cache', () {
    test('a sheet round-trips through the cache', () async {
      final Directory directory = await Directory.systemTemp.createTemp('lyrics');
      addTearDown(() => directory.delete(recursive: true));

      final cache = LyricsCache(file: File('${directory.path}/c.json'));
      await cache.write(
        '1:lyrics',
        LyricsHit(
          source: 'Apple Music',
          trust: 180,
          title: 'Song',
          artist: 'Artist',
          duration: const Duration(seconds: 200),
          lines: sheet(200),
          writers: <String>['Writer'],
        ),
      );

      final CachedLyrics? read = await cache.read('1:lyrics');
      expect(read, isNotNull);
      expect(read!.isMiss, isFalse);
      expect(read.hit!.source, 'Apple Music');
      expect(read.hit!.lines.length, sheet(200).length);
      expect(read.hit!.writers, <String>['Writer']);
    });

    test('a miss is remembered and ages out', () async {
      final Directory directory = await Directory.systemTemp.createTemp('lyrics');
      addTearDown(() => directory.delete(recursive: true));

      DateTime now = DateTime(2026, 11, 22, 12);
      final cache = LyricsCache(
        file: File('${directory.path}/c.json'),
        clock: () => now,
        missLifetime: const Duration(hours: 6),
      );

      await cache.write('2:lyrics', null);
      final CachedLyrics? fresh = await cache.read('2:lyrics');
      expect(fresh, isNotNull);
      expect(fresh!.isMiss, isTrue);

      now = now.add(const Duration(hours: 7));
      expect(await cache.read('2:lyrics'), isNull);
    });
  });

}
