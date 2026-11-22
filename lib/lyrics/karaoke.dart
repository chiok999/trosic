// Karaoke maths for the lyrics screen.
//
// The screen itself stays deliberately dumb: it asks this file "how much of each word has
// been sung at time t" and shades the text accordingly. Keeping the arithmetic here means
// the parts that are easy to get subtly wrong — word endings, words a provider timed
// without an end stamp, syllable text that does not spell the line out, the sync offset —
// are covered by unit tests instead of by staring at a phone.

import 'models.dart';

/// One drawn piece of a line, with the share of it that has already been sung.
class KaraokeToken {
  const KaraokeToken({required this.text, required this.lit});

  /// The word/syllable as it should be drawn, whitespace normalised. Leading and trailing
  /// spaces are kept: they are what separates one token from the next.
  final String text;

  /// 0 = not started, 1 = finished. Anything in between is mid-word.
  final double lit;

  bool get pending => lit <= 0;
  bool get sung => lit >= 1;

  @override
  String toString() => 'KaraokeToken("$text", ${lit.toStringAsFixed(2)})';

  @override
  bool operator ==(Object other) =>
      other is KaraokeToken && other.text == text && other.lit == lit;

  @override
  int get hashCode => Object.hash(text, lit);
}

/// Cubic ease-out on 0..1, kept here so this file stays a pure maths file.
double _easeOut(double t) {
  final double x = t.clamp(0.0, 1.0).toDouble();
  final double inv = 1 - x;
  return 1 - inv * inv * inv;
}

/// How long a word that the provider gave no end stamp for is assumed to last.
const Duration fallbackWordLength = Duration(milliseconds: 400);

/// A timed word needs at least this much of its window before it counts as sung, so a
/// zero-length stamp still lights up instead of flickering past.
Duration _finishOf(Duration start, Duration? end) {
  if (end == null || end <= start) return start + fallbackWordLength;
  return end;
}

/// Share of the span [start]..[end] that lies in the past at [position].
double litFraction(Duration start, Duration? end, Duration position) {
  if (position <= start) return 0;
  final Duration finish = _finishOf(start, end);
  if (position >= finish) return 1;
  final int window = finish.inMilliseconds - start.inMilliseconds;
  if (window <= 0) return 1;
  return ((position - start).inMilliseconds / window).clamp(0.0, 1.0).toDouble();
}

String _normalise(String value) => value.replaceAll(RegExp(r'\s+'), ' ');

/// Splits one line into the tokens the screen should draw at [position].
///
/// [words] is used when the provider supplied timing (KuGou KRC, NetEase YRC, enhanced
/// LRC, Apple TTML). Without it the whole line is a single token, which is what a
/// line-synced sheet should do: the line lights up when it starts.
/// [fade] is how long a word takes to go from "upcoming" to "sung". Zero means the fill
/// follows the word's own duration continuously; anything else flips it over that window
/// with an ease-out, which is what the design asks for (180 ms).
List<KaraokeToken> karaokeTokens({
  required String text,
  List<LyricsWord> words = const <LyricsWord>[],
  Duration? lineStart,
  Duration? lineEnd,
  required Duration position,
  Duration fade = Duration.zero,
}) {
  final String line = _normalise(text).trim();
  final List<KaraokeToken> plain = <KaraokeToken>[
    KaraokeToken(
      text: line,
      lit: litFraction(lineStart ?? Duration.zero, lineEnd, position),
    ),
  ];
  if (words.isEmpty) return plain;

  final List<KaraokeToken> tokens = <KaraokeToken>[];
  for (var i = 0; i < words.length; i++) {
    final LyricsWord word = words[i];
    // Some providers emit an end stamp equal to the start when they have no end at all
    // (Apple's TTML parser fills it in that way), so "no usable end" means "runs until the
    // next word starts" — not "lasts zero milliseconds".
    Duration? end = word.end;
    if (end == null || end <= word.start) {
      end = i + 1 < words.length ? words[i + 1].start : lineEnd;
    }
    final double continuous = litFraction(word.start, end, position);
    tokens.add(KaraokeToken(
      text: _normalise(word.text),
      lit: fade <= Duration.zero
          ? continuous
          : (position <= word.start
              ? 0
              : _easeOut(
                  (position - word.start).inMilliseconds / fade.inMilliseconds)),
    ));
  }

  // Some sheets time a syllable or two and leave the rest of the line untimed. Drawing
  // only the timed words would swallow the rest of the line, so fall back to lighting the
  // whole line at once.
  final String joined = tokens.map((KaraokeToken token) => token.text).join().trim();
  if (joined.isEmpty || joined.length * 5 < line.length * 3) return plain;
  return tokens;
}

/// Index of the line being sung at [position]: the last line that has already started.
///
/// `-1` means the intro, before the first line — the screen shows the sheet dimmed with
/// nothing highlighted. [starts] must be sorted, which every parser guarantees.
int activeLineIndex(List<Duration> starts, Duration position) {
  var found = -1;
  for (var i = 0; i < starts.length; i++) {
    if (starts[i] > position) break;
    found = i;
  }
  return found;
}

/// Opacity for a line [distance] lines away from the one being sung.
///
/// Fixed steps, not a curve: 1.00, 0.38, 0.24, then 0.14 for everything further away. The
/// steps are what make the active line read as "the one you are on" — a smooth falloff
/// looks like a gradient rather than like focus.
double lineOpacity(int distance) {
  if (distance < 0) return 0.24; // intro: the sheet is readable but clearly idle
  switch (distance) {
    case 0:
      return 1;
    case 1:
      return 0.38;
    case 2:
      return 0.24;
    default:
      return 0.14;
  }
}

/// Gaussian blur (sigma, in logical pixels) for a line [distance] away: 0, 0.3, 0.8, 1.4.
///
/// Only the three nearest lines are ever blurred. Beyond that they sit at 14% opacity,
/// where a blur is invisible and every blurred line would be its own GPU layer — the one
/// cost this screen cannot pay while scrolling.
double lineBlurSigma(int distance, {bool enabled = true}) {
  if (!enabled || distance < 0) return 0;
  switch (distance) {
    case 0:
      return 0;
    case 1:
      return 0.3;
    case 2:
      return 0.8;
    case 3:
      return 1.4;
    default:
      return 0;
  }
}

/// A pause this long or longer gets the three dots. Fixed by the design: five seconds.
const double kGapDotsMinSeconds = 5.0;

/// Line indexes followed by a long instrumental break.
///
/// The sheet draws three dots where the vocal drops out and does not come back for a
/// while, instead of leaving a hole that reads like missing lyrics. A line whose end the
/// provider did not stamp (LRCLIB and friends only stamp starts) is measured from its
/// start, which is the only information there is.
Set<int> instrumentalBreaks(
  List<Duration> starts,
  List<Duration?> ends, {
  Duration minGap = const Duration(milliseconds: 5000),
}) {
  final Set<int> breaks = <int>{};
  for (var i = 0; i + 1 < starts.length; i++) {
    final Duration? end = i < ends.length ? ends[i] : null;
    final Duration gap = starts[i + 1] - (end ?? starts[i]);
    if (gap >= minGap) breaks.add(i);
  }
  return breaks;
}

/// Playback position interpolated between the player's reports.
///
/// `playbackState.position` only changes a few times a second, so a word wipe driven by
/// it would advance in visible steps. This projects the position forward from the last
/// report and re-anchors on every new one, so the highlight moves at frame rate and never
/// drifts away from the audio.
class SmoothPosition {
  SmoothPosition({ DateTime Function()? now }) : _now = now ?? DateTime.now;

  final DateTime Function() _now;
  Duration _anchor = Duration.zero;
  DateTime? _anchorAt;
  bool _playing = false;

  bool get playing => _playing;

  /// The last position the player actually reported.
  Duration get anchor => _anchor;

  /// Takes a fresh report from the player. The reported value is authoritative: it is the
  /// only thing that stops unbounded drift between the audio clock and the wall clock.
  void update(Duration reported, { required bool playing }) {
    _anchor = reported;
    _anchorAt = _now();
    _playing = playing;
  }

  Duration get position {
    final DateTime? at = _anchorAt;
    if (!_playing || at == null) return _anchor;
    final Duration drift = _now().difference(at);
    if (drift.isNegative) return _anchor;
    return _anchor + drift;
  }

  void reset() {
    _anchor = Duration.zero;
    _anchorAt = null;
    _playing = false;
  }
}
