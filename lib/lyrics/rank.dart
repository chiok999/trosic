// Matching, grading, scoring and de-duplication of lyric sheets.
//
// Ported from Sonora's `music/src/lyrics/mod.rs` (GPL-3.0-or-later). The point of the
// whole exercise is that several sources answer for the same song in parallel and the app
// has to pick one deterministically: wrong-song sheets are dropped, a synced sheet beats
// a plain one, a sheet that stops after 60 % of the track is demoted, and identical
// sheets from different sources collapse into the best-ranked copy.

import 'models.dart';
import 'text.dart';

/// A hit is only considered when title, artist and (if both known) duration agree.
bool matched(LyricsQuery query, LyricsHit hit) {
  if (!alike(query.title, hit.title)) return false;
  if (!artistsAlike(query.artist, hit.artist)) return false;

  final wanted = query.duration;
  final found = hit.duration;
  if (wanted != null && found != null) {
    if (wanted.inSeconds > 0 &&
        (wanted.inSeconds - found.inSeconds).abs() > 10) {
      return false;
    }
  }
  return true;
}

/// 3 word-timed, 2 synced, 1 plain, 0 truncated. `-1` means unusable.
int grade(LyricsHit hit, LyricsQuery query, {required bool preferWordSynced}) {
  if (hit.instrumental) return 2;

  if (hit.synced) {
    if (preferWordSynced && hit.wordSynced) return 3;
    final wanted = query.duration;
    if (wanted != null && wanted.inMilliseconds > 0) {
      final span = hit.lastEnd.inMilliseconds;
      if (span < wanted.inMilliseconds * 0.6) return 0;
    }
    return 2;
  }

  return hit.plain.trim().isEmpty ? -1 : 1;
}

bool usable(LyricsHit hit, LyricsQuery query, {required bool preferWordSynced}) {
  if (!matched(query, hit)) return false;
  if (grade(hit, query, preferWordSynced: preferWordSynced) < 0) return false;
  if (hit.synced && looksInstrumental(hit.lines)) return false;
  return true;
}

int score(LyricsHit hit, LyricsQuery query, {required bool preferWordSynced}) {
  var total = hit.trust;

  final wanted = query.duration;
  final found = hit.duration;
  if (wanted != null && found != null) {
    final drift = (wanted.inSeconds - found.inSeconds).abs();
    if (drift <= 3) {
      total += 100 - 10 * drift;
    } else if (drift > 10) {
      total -= 50;
    }
  }

  if (alike(query.title, hit.title)) total += 40;
  if (artistsAlike(query.artist, hit.artist)) total += 30;
  final album = query.album;
  if (album != null && hit.album != null && fold(album) == fold(hit.album!)) {
    total += 15;
  }

  if (hit.wordSynced) {
    total += 400;
  } else if (hit.synced) {
    total += 200;
  }

  if (grade(hit, query, preferWordSynced: preferWordSynced) == 0) total -= 500;
  return total;
}

/// Two sheets with the same kind and the same text are the same sheet.
String fingerprint(LyricsHit hit) {
  final kind = hit.synced ? 'synced:${hit.wordSynced}:' : 'plain:';
  final buffer = StringBuffer(kind);
  if (hit.synced) {
    for (final line in hit.lines) {
      buffer.write(fold(line.text));
    }
  } else {
    buffer.write(fold(hit.plain));
  }
  return buffer.toString();
}

/// Filters, de-duplicates, and sorts best-first. [priority] is the user's provider order;
/// providers that are absent from it are ranked after the listed ones.
List<LyricsHit> rank(
  List<LyricsHit> candidates, {
  required LyricsQuery query,
  List<String>? priority,
  bool preferWordSynced = false,
}) {
  final order = priority ?? const <String>[];

  int positionOf(LyricsHit hit) {
    final index = order.indexOf(hit.source);
    return index < 0 ? order.length : index;
  }

  int compare(LyricsHit a, LyricsHit b) {
    final byGrade = grade(b, query, preferWordSynced: preferWordSynced)
        .compareTo(grade(a, query, preferWordSynced: preferWordSynced));
    if (byGrade != 0) return byGrade;
    final byPriority = positionOf(a).compareTo(positionOf(b));
    if (byPriority != 0) return byPriority;
    final byScore = score(b, query, preferWordSynced: preferWordSynced)
        .compareTo(score(a, query, preferWordSynced: preferWordSynced));
    if (byScore != 0) return byScore;
    final bySource = a.source.compareTo(b.source);
    if (bySource != 0) return bySource;
    return a.title.compareTo(b.title);
  }

  final hits = candidates
      .where((hit) => usable(hit, query, preferWordSynced: preferWordSynced))
      .toList()
    ..sort(compare);

  final seen = <String>{};
  final result = <LyricsHit>[];
  for (final hit in hits) {
    if (seen.add(fingerprint(hit))) result.add(hit);
  }
  return result;
}
