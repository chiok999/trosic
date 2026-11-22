// LRC parsing, including the enhanced `<mm:ss.xx>` word stamps.
//
// Ported from Sonora's `music/src/lyrics/lrc.rs` (GPL-3.0-or-later), trimmed to what a
// phone needs: line timing, optional word timing, offset tag.

import 'models.dart';
import 'text.dart';

final RegExp _stampTag = RegExp(r'\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]');
final RegExp _wordTag = RegExp(r'<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>');
final RegExp _offsetTag = RegExp(r'^\s*\[offset:\s*([+-]?\d+)\s*\]', multiLine: true);

Duration _stamp(Match match) {
  final minutes = int.parse(match.group(1)!);
  final seconds = int.parse(match.group(2)!);
  final fraction = match.group(3);
  var milliseconds = 0;
  if (fraction != null && fraction.isNotEmpty) {
    if (fraction.length == 1) {
      milliseconds = int.parse(fraction) * 100;
    } else if (fraction.length == 2) {
      milliseconds = int.parse(fraction) * 10;
    } else {
      milliseconds = int.parse(fraction.substring(0, 3));
    }
  }
  return Duration(minutes: minutes, seconds: seconds, milliseconds: milliseconds);
}

/// Reads an LRC sheet. Lines without a timestamp are ignored, `[offset:±n]` shifts
/// every line, and `<mm:ss.xx>` word stamps are turned into [LyricsWord]s.
List<LyricsLine> parseLrc(String source, {Duration? trackLength}) {
  final offsetMatch = _offsetTag.firstMatch(source);
  final offset = offsetMatch == null
      ? Duration.zero
      : Duration(milliseconds: int.parse(offsetMatch.group(1)!));

  final lines = <LyricsLine>[];
  for (final raw in source.split('\n')) {
    final line = raw.trimRight();
    if (line.isEmpty) continue;

    // Only the run of timestamps at the very start belongs to this line.
    final stamps = <Duration>[];
    var cursor = 0;
    while (cursor < line.length) {
      final match = _stampTag.matchAsPrefix(line, cursor);
      if (match == null) break;
      stamps.add(_stamp(match) + offset);
      cursor = match.end;
    }
    if (stamps.isEmpty) continue;

    final body = line.substring(cursor);
    final words = <LyricsWord>[];
    final text = StringBuffer();
    final wordTags = _wordTag.allMatches(body).toList();
    if (wordTags.isEmpty) {
      text.write(body);
    } else {
      text.write(body.substring(0, wordTags.first.start));
      for (var i = 0; i < wordTags.length; i++) {
        final start = _stamp(wordTags[i]) + offset;
        final end = i + 1 < wordTags.length ? _stamp(wordTags[i + 1]) + offset : null;
        final spanEnd = i + 1 < wordTags.length ? wordTags[i + 1].start : body.length;
        final wordText = body.substring(wordTags[i].end, spanEnd);
        text.write(wordText);
        if (wordText.trim().isNotEmpty) {
          words.add(LyricsWord(start: start, end: end, text: wordText));
        }
      }
    }

    final lineText = text.toString().trim();
    if (lineText.isEmpty) continue;

    for (final start in stamps) {
      lines.add(LyricsLine(
        start: start,
        text: lineText,
        // Word stamps are absolute to the first timestamp; re-using them for a line that
        // repeats with several timestamps would place every word at the wrong offset.
        words: stamps.length == 1 ? words : const [],
      ));
    }
  }

  return normalizeLines(lines, trackLength: trackLength);
}
