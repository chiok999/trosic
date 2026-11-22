// Shared tokens and the line widget for the full-screen lyrics view.
//
// The screen and the live preview in Settings must not drift apart, so the numbers live
// here once and both build the same `LyricsLineView`. Everything that is *not* in here is
// either theme colour or computed from the screen size.

import 'dart:ui' show ImageFilter;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../lyrics/karaoke.dart';
import '../lyrics/models.dart';

/// Design tokens for the lyrics view.
class LyricsTokens {
  const LyricsTokens._();

  /// Horizontal breathing room, both sides.
  static const double padding = 24;

  /// The active line is this much bigger than the others.
  static const double activeScale = 1.4;

  /// Vertical space between two lines.
  static const double lineSpacing = 10;

  /// Extra space above and below the active line, so it owns its own band.
  static const double activeSpacing = 14;

  /// Size, opacity and colour changes.
  static const Duration lineMotion = Duration(milliseconds: 350);

  /// Auto-scroll to the next line. Ease-out, never bouncy.
  static const Duration scrollMotion = Duration(milliseconds: 420);
  static const Curve scrollCurve = Curves.easeOutCubic;

  /// Where the active line sits in the lyric area.
  static const double scrollAnchor = 0.38;

  /// Upcoming words in the active line.
  static const double upcomingWordOpacity = 0.5;

  /// Dark scrim over the artwork. Enough for 4.5:1 against white text on a bright sleeve.
  static const double scrimOpacity = 0.62;

  /// Gradient mask at the top and bottom of the lyric area, as fractions of its height.
  static const double fadeTop = 0.05;
  static const double fadeBottom = 0.88;

  /// How long a song change takes to cross-fade its colours.
  static const Duration backgroundCrossFade = Duration(milliseconds: 700);

  /// Minimum touch target, per the platform guidelines.
  static const double minTouch = 48;
}

/// Wraps the lyric area in soft top/bottom fades. No bars, no dividers: the lines dissolve
/// before they reach the header and the player.
Widget lyricsFadeMask({required Widget child}) {
  return ShaderMask(
    shaderCallback: (Rect bounds) => const LinearGradient(
      begin: Alignment.topCenter,
      end: Alignment.bottomCenter,
      colors: <Color>[
        Colors.transparent,
        Colors.white,
        Colors.white,
        Colors.transparent,
      ],
      stops: <double>[0.0, LyricsTokens.fadeTop, LyricsTokens.fadeBottom, 1.0],
    ).createShader(bounds),
    blendMode: BlendMode.dstIn,
    child: child,
  );
}

/// One lyric line, styled per the reference: bigger and white when active, dimmed and
/// optionally blurred by distance, word-by-word fill while it is being sung.
///
/// [clock] is the karaoke position. It is only listened to while the line is active, so an
/// idle sheet costs nothing per frame.
class LyricsLineView extends StatelessWidget {
  const LyricsLineView({
    super.key,
    required this.text,
    required this.fontSize,
    this.words = const <LyricsWord>[],
    this.background = '',
    this.active = false,
    this.distance = 0,
    this.align = 'start',
    this.blurInactive = true,
    this.clock,
    this.lineStart,
    this.lineEnd,
    this.onTap,
  });

  final String text;
  final List<LyricsWord> words;
  final String background;
  final bool active;
  final int distance;
  final double fontSize;
  final String align;
  final bool blurInactive;
  final ValueListenable<Duration>? clock;
  final Duration? lineStart;
  final Duration? lineEnd;
  final VoidCallback? onTap;

  TextAlign get _align =>
      align == 'center' ? TextAlign.center : TextAlign.start;

  @override
  Widget build(BuildContext context) {
    final double opacity = lineOpacity(distance);
    final double blur = lineBlurSigma(distance, enabled: blurInactive);
    final TextStyle base = TextStyle(
      fontSize: fontSize,
      height: 1.22,
      letterSpacing: -0.2,
      fontWeight: active ? FontWeight.w800 : FontWeight.w600,
    );

    Widget content = TweenAnimationBuilder<double>(
      tween: Tween<double>(begin: active ? 1 : 0, end: active ? 1 : 0),
      duration: LyricsTokens.lineMotion,
      curve: Curves.easeOutCubic,
      builder: (BuildContext context, double activeness, Widget? _) {
        final double size = fontSize +
            (fontSize * (LyricsTokens.activeScale - 1)) * activeness;
        final double ink = opacity + (1 - opacity) * activeness;
        final Color pending =
            Colors.white.withValues(alpha: LyricsTokens.upcomingWordOpacity * ink);
        final Color lit = Colors.white.withValues(alpha: ink);
        final TextStyle style = base.copyWith(
          fontSize: size,
          color: lit,
          shadows: activeness <= 0
              ? null
              : <Shadow>[
                  Shadow(
                    color: Colors.white.withValues(alpha: 0.28 * activeness),
                    blurRadius: 22,
                  ),
                ],
        );

        final Widget line = _words(style, pending, lit);
        if (background.trim().isEmpty) return line;

        return Column(
          crossAxisAlignment: align == 'center'
              ? CrossAxisAlignment.center
              : CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Padding(
              padding: const EdgeInsets.only(bottom: 4),
              child: Text(
                background,
                textAlign: _align,
                softWrap: true,
                style: TextStyle(
                  fontSize: size * 0.6,
                  height: 1.2,
                  fontStyle: FontStyle.italic,
                  color: Colors.white.withValues(alpha: ink * 0.6),
                ),
              ),
            ),
            line,
          ],
        );
      },
    );

    if (blur > 0) {
      // Static blur, not animated: a 350 ms animation per layer is exactly the "recompute a
      // blur every frame" cost this screen cannot afford. The distance step changes when
      // the active line moves, and that is the only moment a layer is rebuilt.
      content = ImageFiltered(
        imageFilter: ImageFilter.blur(sigmaX: blur, sigmaY: blur),
        child: content,
      );
    }

    return Semantics(
      button: onTap != null,
      label: text,
      excludeSemantics: true,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(12),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: LyricsTokens.minTouch),
          child: Padding(
          padding: EdgeInsets.symmetric(
              vertical: LyricsTokens.lineSpacing +
                  (active ? LyricsTokens.activeSpacing : 0),
            ),
            child: content,
          ),
        ),
      ),
    );
  }

  /// The line itself: a plain `Text`, or a per-token `Text.rich` while it is being sung.
  Widget _words(TextStyle style, Color pending, Color lit) {
    final ValueListenable<Duration>? position = clock;
    if (!active || words.isEmpty || position == null) {
      return Text(text, textAlign: _align, softWrap: true, style: style);
    }

    return ValueListenableBuilder<Duration>(
      valueListenable: position,
      builder: (BuildContext context, Duration at, Widget? _) {
        final List<KaraokeToken> tokens = karaokeTokens(
          text: text,
          words: words,
          lineStart: lineStart,
          lineEnd: lineEnd,
          position: at,
        );
        return Text.rich(
          TextSpan(
            children: <TextSpan>[
              for (final KaraokeToken token in tokens)
                TextSpan(
                  text: token.text,
                  style: style.copyWith(
                    color: Color.lerp(pending, lit, token.lit),
                  ),
                ),
            ],
          ),
          textAlign: _align,
          softWrap: true,
        );
      },
    );
  }
}
