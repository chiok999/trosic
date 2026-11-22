// Lyrics data model.
//
// The shape is deliberately close to the one used by Sonora
// (https://github.com/sonorahq/sonora, GPL-3.0-or-later), whose lyrics pipeline this
// package is ported from: a hit carries its *own* title/artist/album/duration, so the
// ranking code can reject a sheet that belongs to a different song.

/// A single timed word or syllable inside a line.
class LyricsWord {
  const LyricsWord({required this.start, this.end, required this.text});

  final Duration start;
  final Duration? end;
  final String text;

  Map<String, dynamic> toJson() => {
        's': start.inMilliseconds,
        if (end != null) 'e': end!.inMilliseconds,
        't': text,
      };

  static LyricsWord fromJson(Map<String, dynamic> json) => LyricsWord(
        start: Duration(milliseconds: (json['s'] as num).toInt()),
        end: json['e'] == null
            ? null
            : Duration(milliseconds: (json['e'] as num).toInt()),
        text: (json['t'] as String?) ?? '',
      );
}

/// One lyric line. [words] is only filled when the provider handed over word timing
/// (KuGou KRC, NetEase YRC, enhanced LRC, Apple TTML).
class LyricsLine {
  LyricsLine({
    required this.start,
    this.end,
    required this.text,
    List<LyricsWord>? words,
    this.background = '',
  }) : words = words ?? const [];

  final Duration start;
  Duration? end;
  final String text;
  final List<LyricsWord> words;

  /// What a second voice sings *under* this line: Apple's `ttm:role="x-bg"` spans. It is
  /// kept out of [text] so the sung line still reads cleanly, and drawn as a smaller lane
  /// above it when the screen has room for one.
  final String background;

  bool get wordTimed => words.isNotEmpty;
  bool get hasBackground => background.trim().isNotEmpty;

  LyricsLine copyWith({Duration? start, Duration? end, String? text}) => LyricsLine(
        start: start ?? this.start,
        end: end ?? this.end,
        text: text ?? this.text,
        words: words,
        background: background,
      );

  Map<String, dynamic> toJson() => {
        's': start.inMilliseconds,
        if (end != null) 'e': end!.inMilliseconds,
        't': text,
        if (words.isNotEmpty) 'w': words.map((w) => w.toJson()).toList(),
        if (hasBackground) 'bg': background,
      };

  static LyricsLine fromJson(Map<String, dynamic> json) => LyricsLine(
        start: Duration(milliseconds: (json['s'] as num).toInt()),
        end: json['e'] == null
            ? null
            : Duration(milliseconds: (json['e'] as num).toInt()),
        text: (json['t'] as String?) ?? '',
        words: (json['w'] as List?)
            ?.whereType<Map>()
            .map((e) => LyricsWord.fromJson(e.cast<String, dynamic>()))
            .toList(),
        background: (json['bg'] as String?) ?? '',
      );
}

/// What every provider is asked for.
class LyricsQuery {
  const LyricsQuery({
    required this.title,
    required this.artist,
    this.album,
    this.duration,
    this.trackId,
  });

  final String title;
  final String artist;
  final String? album;

  /// Track length when known: used both for the provider search and for ranking.
  final Duration? duration;

  /// Deezer track id, when the query comes from the app's own catalogue.
  final String? trackId;
}

/// One candidate sheet from one provider.
class LyricsHit {
  LyricsHit({
    required this.source,
    required this.trust,
    required this.title,
    required this.artist,
    this.album,
    this.duration,
    List<LyricsLine>? lines,
    this.plain = '',
    this.instrumental = false,
    List<String>? writers,
  })  : lines = lines ?? const [],
        writers = writers ?? const [];

  /// Provider name; also the key used for the per-provider preference order.
  final String source;

  /// Ranking bonus for sources the app trusts more than others.
  final int trust;

  final String title;
  final String artist;
  final String? album;
  final Duration? duration;

  final List<LyricsLine> lines;
  final String plain;
  final bool instrumental;
  final List<String> writers;

  bool get synced => lines.isNotEmpty;
  bool get wordSynced => lines.any((line) => line.wordTimed);

  Duration get lastEnd {
    Duration end = Duration.zero;
    for (final line in lines) {
      final at = line.end ?? line.start;
      if (at > end) end = at;
    }
    return end;
  }

  Map<String, dynamic> toJson() => {
        'source': source,
        'trust': trust,
        'title': title,
        'artist': artist,
        if (album != null) 'album': album,
        if (duration != null) 'duration': duration!.inMilliseconds,
        'lines': lines.map((l) => l.toJson()).toList(),
        'plain': plain,
        'instrumental': instrumental,
        'writers': writers,
      };

  static LyricsHit fromJson(Map<String, dynamic> json) => LyricsHit(
        source: (json['source'] as String?) ?? '?',
        trust: (json['trust'] as num?)?.toInt() ?? 0,
        title: (json['title'] as String?) ?? '',
        artist: (json['artist'] as String?) ?? '',
        album: json['album'] as String?,
        duration: json['duration'] == null
            ? null
            : Duration(milliseconds: (json['duration'] as num).toInt()),
        lines: (json['lines'] as List?)
            ?.whereType<Map>()
            .map((e) => LyricsLine.fromJson(e.cast<String, dynamic>()))
            .toList(),
        plain: (json['plain'] as String?) ?? '',
        instrumental: json['instrumental'] == true,
        writers: (json['writers'] as List?)?.whereType<String>().toList(),
      );
}
