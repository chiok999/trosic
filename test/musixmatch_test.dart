// Unit tests for the Musixmatch parsers. The provider itself needs a token and a network,
// so what is pinned down here is the part that runs on every response: richsync (syllable
// timing inside words) and the two shapes its line-timed fallback comes in.

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/models.dart';
import 'package:trosic/lyrics/musixmatch.dart';

void main() {
  group('parseRichsync', () {
    const String payload = '['
        '{"ts":1.5,"te":4.0,"x":"Hello cruel world",'
        '"l":[{"c":"Hel","o":0},{"c":"lo","o":0.4},{"c":" ","o":0.8},'
        '{"c":"cruel","o":1.0},{"c":" ","o":1.5},{"c":"world","o":1.7}]},'
        '{"ts":4.0,"te":6.0,"x":"Second line","l":[{"c":"Second","o":0},'
        '{"c":" line","o":0.5}]}'
        ']';

    test('reads lines with syllable timing', () {
      final List<LyricsLine>? lines = parseRichsync(payload);
      expect(lines, isNotNull);
      expect(lines!.length, 2);
      expect(lines.first.text, 'Hello cruel world');
      expect(lines.first.start, const Duration(milliseconds: 1500));
      expect(lines.first.end, const Duration(seconds: 4));
      expect(lines.first.wordTimed, isTrue);
      expect(lines.last.text, 'Second line');
    });

    test('syllables of one word are timed individually', () {
      final List<LyricsLine> lines = parseRichsync(payload)!;
      final List<LyricsWord> words = lines.first.words;

      // "Hel" then "lo" — two tokens, and the second one starts 400 ms later. The space
      // that follows belongs to "lo", so the word carries its own separator.
      expect(words.first.text, 'Hel');
      expect(words[1].text, 'lo ');
      expect(words[1].start, const Duration(milliseconds: 1900));
      expect(words[1].end, const Duration(milliseconds: 2500));
    });

    test('a whitespace token belongs to the word before it', () {
      final List<LyricsLine> lines = parseRichsync(payload)!;
      final List<String> spelling =
          lines.first.words.map((LyricsWord word) => word.text).toList();
      // The spaces stay attached to the syllable before them, so the line still spells
      // itself out when the tokens are drawn back to back.
      expect(spelling.join().trim(), 'Hello cruel world');
      expect(spelling[1], 'lo ');
    });

    test('a line without tokens keeps its plain text', () {
      final List<LyricsLine>? lines = parseRichsync(
        '[{"ts":2.0,"te":3.0,"x":"Just text"}]',
      );
      expect(lines, hasLength(1));
      expect(lines!.single.text, 'Just text');
      expect(lines.single.wordTimed, isFalse);
    });

    test('rubbish is refused instead of throwing', () {
      expect(parseRichsync('not json at all'), isNull);
      expect(parseRichsync('[]'), isNull);
      expect(parseRichsync('{"ts":1}'), isNull);
    });
  });

  group('parseSubtitle', () {
    test('reads the cue JSON shape', () {
      final List<LyricsLine>? lines = parseSubtitle(
        '[{"text":"One","time":{"total":12.5}},{"text":"Two","time":{"total":15.0}}]',
      );
      expect(lines, hasLength(2));
      expect(lines!.first.text, 'One');
      expect(lines.first.start, const Duration(milliseconds: 12500));
      expect(lines.first.wordTimed, isFalse);
    });

    test('falls back to plain LRC', () {
      final List<LyricsLine>? lines = parseSubtitle('[00:12.50] One\n[00:15.00] Two');
      expect(lines, hasLength(2));
      expect(lines!.last.text, 'Two');
      expect(lines.last.start, const Duration(milliseconds: 15000));
    });

    test('empty text is nothing', () {
      expect(parseSubtitle('   '), isNull);
    });
  });
}
