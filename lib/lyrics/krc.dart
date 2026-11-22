// Word-timed Asian sheet formats:
//
//   KuGou KRC   [start,duration]<offset,duration,0>word<...>word
//   NetEase YRC [start,duration](offset,duration,0)word(...)word
//
// Both are one line per lyric line and both carry word timing. Ported from Sonora's
// `music/src/kugou/mod.rs` and `music/src/netease/mod.rs` (GPL-3.0-or-later).

import 'models.dart';
import 'text.dart';

List<LyricsLine> parseKrc(String source, {Duration? trackLength}) =>
    _parseTimedWords(source, '<', '>', trackLength: trackLength);

List<LyricsLine> parseYrc(String source, {Duration? trackLength}) =>
    _parseTimedWords(source, '(', ')', trackLength: trackLength);

List<LyricsLine> _parseTimedWords(
  String source,
  String open,
  String close, {
  Duration? trackLength,
}) {
  final lines = <LyricsLine>[];

  for (final raw in source.split('\n')) {
    final line = raw.trim();
    if (!line.startsWith('[')) continue;
    final headerEnd = line.indexOf(']');
    if (headerEnd < 0) continue;

    final header = line.substring(1, headerEnd).split(',');
    if (header.isEmpty) continue;
    final startMs = int.tryParse(header[0].trim());
    if (startMs == null) continue; // metadata lines: [ti:…], [id:…]
    final spanMs = header.length > 1 ? int.tryParse(header[1].trim()) : null;

    final body = line.substring(headerEnd + 1);
    final words = <LyricsWord>[];
    final buffer = StringBuffer();
    var cursor = 0;

    while (cursor < body.length) {
      final openAt = body.indexOf(open, cursor);
      if (openAt < 0) {
        buffer.write(body.substring(cursor));
        break;
      }
      buffer.write(body.substring(cursor, openAt));

      final closeAt = body.indexOf(close, openAt + 1);
      if (closeAt < 0) {
        buffer.write(body.substring(openAt));
        break;
      }

      final fields = body.substring(openAt + 1, closeAt).split(',');
      final at = fields.isEmpty ? null : int.tryParse(fields[0].trim());
      final length = fields.length > 1 ? int.tryParse(fields[1].trim()) : null;

      final nextOpen = body.indexOf(open, closeAt + 1);
      final wordText =
          body.substring(closeAt + 1, nextOpen < 0 ? body.length : nextOpen);
      buffer.write(wordText);

      if (at != null && wordText.trim().isNotEmpty) {
        words.add(LyricsWord(
          start: Duration(milliseconds: startMs + at),
          end: (length != null && length > 0)
              ? Duration(milliseconds: startMs + at + length)
              : null,
          text: wordText,
        ));
      }

      cursor = nextOpen < 0 ? body.length : nextOpen;
    }

    final text = buffer.toString().trim();
    if (text.isEmpty) continue;

    lines.add(LyricsLine(
      start: Duration(milliseconds: startMs),
      end: spanMs != null && spanMs > 0
          ? Duration(milliseconds: startMs + spanMs)
          : null,
      text: text,
      words: words,
    ));
  }

  return normalizeLines(lines, trackLength: trackLength);
}
