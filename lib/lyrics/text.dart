// Text helpers shared by matching, ranking and the parsers.
//
// Ported from Sonora's `music/src/lyrics/{mod,sheet}.rs` (GPL-3.0-or-later).

import 'models.dart';

/// Everything that is not a letter or a digit. CJK and accented Latin are kept, so a
/// Japanese title still compares equal to itself when the spelling differs by spacing.
final RegExp _notWord = RegExp(r'[^0-9A-Za-z\u00c0-\uffff]+');

final RegExp _bracketed = RegExp(r'[\(\[]\s*[^\)\]]*[\)\]]');
final RegExp _creditLabel = RegExp(
  r'(lyrics?|written by|writer|composer|music|produced|作词|作詞|作曲|編曲|编曲|'
  r'歌|演唱|制作|製作)\s*[:：]',
  caseSensitive: false,
);
// Only bracketed labels count: `[Chorus]`, `(Verse 2)`. A lyric line that happens to read
// "Chorus" is a lyric line.
final RegExp _sectionLabel = RegExp(
  r'^\s*[\[\(]\s*(chorus|verse|pre[\s-]?chorus|bridge|intro|outro|hook|refrain|'
  r'instrumental|interlude|solo|repeat|chorus\s*\d+|verse\s*\d+)[\s\]\):\d]*$',
  caseSensitive: false,
);

/// Lowercase alphanumerics only — the comparison key for titles, artists and whole sheets.
String fold(String value) => value.toLowerCase().replaceAll(_notWord, '');

/// Title without parenthesised/bracketed qualifiers and without a ` - ` suffix.
String baseTitle(String value) {
  var title = value.replaceAll(_bracketed, ' ');
  final dash = title.indexOf(' - ');
  if (dash > 0) title = title.substring(0, dash);
  return title;
}

/// `alike` from Sonora: equal after folding, or one is contained in the other and makes
/// up at least half of it (so "Song" matches "Song (Remastered)" but not "Song II").
bool alike(String a, String b) {
  final left = fold(baseTitle(a));
  final right = fold(baseTitle(b));
  if (left.isEmpty || right.isEmpty) return false;
  if (left == right) return true;
  final shorter = left.length <= right.length ? left : right;
  final longer = left.length <= right.length ? right : left;
  return shorter.length * 2 >= longer.length && longer.contains(shorter);
}

/// Artist names split on the separators the providers actually use.
List<String> artistNames(String value) => value
    .split(RegExp(r'[,&;、/]|feat\.?|ft\.?', caseSensitive: false))
    .map((name) => name.trim())
    .where((name) => name.isNotEmpty)
    .toList();

/// Whole-string match, or any single artist name matching any other.
bool artistsAlike(String wanted, String found) {
  final left = fold(wanted);
  final right = fold(found);
  if (left.isEmpty || right.isEmpty) return false;
  if (left == right) return true;
  if (left.contains(right) || right.contains(left)) return true;
  final wantedNames = artistNames(wanted).map(fold).where((n) => n.isNotEmpty).toSet();
  for (final name in artistNames(found).map(fold)) {
    if (name.isEmpty) continue;
    if (wantedNames.contains(name) ||
        wantedNames.any((w) => w.contains(name) || name.contains(w))) {
      return true;
    }
  }
  return false;
}

bool isSectionLabel(String text) => _sectionLabel.hasMatch(text.trim());

/// Drops `[Chorus]`-style labels and leading credit lines ("Lyrics: …", "作词 : …").
List<LyricsLine> stripLabels(List<LyricsLine> lines) => lines
    .where((line) =>
        line.text.trim().isNotEmpty &&
        !isSectionLabel(line.text) &&
        !_creditLabel.hasMatch(line.text))
    .toList();

/// `sheet::instrumental` — a sheet of shouted "AHHH!!" lines is a placeholder, not a song.
bool looksInstrumental(List<LyricsLine> lines) {
  if (lines.length < 3) return false;
  var shouts = 0;
  for (final line in lines) {
    final letters = line.text.replaceAll(RegExp(r'[^A-Za-z]'), '');
    if (letters.length >= 4 && letters == letters.toUpperCase()) shouts++;
  }
  return shouts * 6 >= lines.length;
}

/// Sorts by start time, closes every line with the next one's start, and removes
/// duplicates that several timestamps can produce.
List<LyricsLine> normalizeLines(List<LyricsLine> lines, {Duration? trackLength}) {
  final cleaned = stripLabels(lines)
    ..sort((a, b) => a.start.compareTo(b.start));

  final result = <LyricsLine>[];
  for (var i = 0; i < cleaned.length; i++) {
    final line = cleaned[i];
    final declared = line.end;
    Duration end;
    if (declared != null && declared > line.start) {
      end = declared;
    } else if (i + 1 < cleaned.length) {
      end = cleaned[i + 1].start;
    } else {
      end = line.start + const Duration(seconds: 6);
    }
    if (trackLength != null && end > trackLength) end = trackLength;
    if (end <= line.start) end = line.start + const Duration(seconds: 2);
    final text = line.text.trim();
    if (result.isNotEmpty &&
        result.last.start == line.start &&
        result.last.text == text) {
      continue;
    }
    result.add(LyricsLine(
      start: line.start,
      end: end,
      text: text,
      words: line.words,
      // A normalisation pass must not quietly drop the background lane.
      background: line.background,
    ));
  }
  return result;
}
