// Fixed design tokens and the line widget for the lyrics screen.
//
// Everything on this screen is fixed by the design: no blur toggle, no text-size slider, no
// alignment choice. The numbers therefore live here once, named, instead of being sprinkled
// through the widget tree.

import 'dart:ui' show ImageFilter;

import 'package:flutter/foundation.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';

import '../lyrics/karaoke.dart';
import '../lyrics/models.dart';

/// The fixed numbers of the lyrics design.
class LyricsTokens {
  const LyricsTokens._();

  // Layout
  static const double padH = 24;
  static const double headerHeight = 44;
  static const double coverRadius = 10;
  static const double minTouch = 44;

  // Typography
  static const double baseFontSize = 22;
  static const double lineHeight = 1.30;

  /// -0.025em of 22px.
  static const double letterSpacing = -0.55;
  static const double activeScale = 1.4;
  static const double activeMargin = 28;

  /// Each line is laid out at this share of the width and then scaled up when active, so
  /// wrapping never reflows and the right edge can never clip: 0.70 x 1.40 = 0.98.
  ///
  /// The reference's 0.709 x 1.409 leaves half a pixel of slack at the right edge, which
  /// rounding eats on a 411 dp phone; 0.98 leaves 7 dp and looks the same.
  static const double lineWidthFactor = 0.70;

  static const double backingFontSize = 13;
  static const double backingGap = 4;
  static const double upcomingWordOpacity = 0.44;

  // Motion
  static const Duration scaleMotion = Duration(milliseconds: 320);
  static const Duration opacityMotion = Duration(milliseconds: 280);
  static const Duration wordFade = Duration(milliseconds: 180);
  static const Curve curve = Cubic(0.22, 1, 0.36, 1);
  static const Duration scrollMotion = Duration(milliseconds: 420);
  static const Duration backgroundCrossFade = Duration(milliseconds: 700);
  static const Duration sheetMotion = Duration(milliseconds: 260);

  /// The active line sits here in the lyric viewport.
  static const double scrollAnchor = 0.38;

  /// No touching the sheet for this long and auto-scroll comes back.
  static const Duration pauseTimeout = Duration(seconds: 4);

  /// Fade mask over the lyric viewport.
  static const double fadeTop = 0.10;
  static const double fadeBottom = 0.84;

  /// Long-press to select a line.
  static const Duration longPress = Duration(milliseconds: 450);

  /// Lines in the pool never show the artwork: this is the only place it appears.
  static const double thumbSize = 44;
}

/// Durations collapse when the platform asks for reduced motion.
Duration motionOf(BuildContext context, Duration duration) =>
    MediaQuery.disableAnimationsOf(context) ? Duration.zero : duration;

/// Soft top and bottom masks over the lyric viewport: transparent, opaque at 10%, opaque
/// until 84%, transparent again. No bars, no dividers.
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

/// One lyric line.
///
/// The text is laid out at 70% of whatever width it is given and the active line is
/// *scaled* to 1.4 from the leading edge, which is what keeps its wrapping identical to the
/// inactive state.
class LyricsLineView extends StatelessWidget {
  const LyricsLineView({
    super.key,
    required this.text,
    required this.active,
    required this.distance,
    this.words = const <LyricsWord>[],
    this.backing = '',
    this.selected = false,
    this.clock,
    this.lineStart,
    this.lineEnd,
    this.onTap,
    this.onLongPress,
  });

  final String text;
  final bool active;
  final int distance;
  final List<LyricsWord> words;
  final String backing;
  final bool selected;
  final ValueListenable<Duration>? clock;
  final Duration? lineStart;
  final Duration? lineEnd;
  final VoidCallback? onTap;
  final VoidCallback? onLongPress;

  @override
  Widget build(BuildContext context) {
    final bool rtl = Directionality.of(context) == TextDirection.rtl;
    final double opacity = lineOpacity(distance);
    final double blur = lineBlurSigma(distance);

    Widget content = TweenAnimationBuilder<double>(
      tween: Tween<double>(end: active ? 1 : 0),
      duration: motionOf(context, LyricsTokens.scaleMotion),
      curve: LyricsTokens.curve,
      builder: (BuildContext context, double grown, Widget? _) {
        return TweenAnimationBuilder<double>(
          tween: Tween<double>(end: opacity),
          duration: motionOf(context, LyricsTokens.opacityMotion),
          curve: LyricsTokens.curve,
          builder: (BuildContext context, double ink, Widget? _) {
            final double scale =
                1 + (LyricsTokens.activeScale - 1) * grown;

            return Padding(
              padding: EdgeInsets.symmetric(
                vertical: LyricsTokens.activeMargin * grown,
              ),
              // FractionallySizedBox, not SizedBox: a ListView hands its children a
              // *tight* width, and a SizedBox inside tight constraints is clamped back to
              // full width — which is exactly what made the active line wrap at 100% and
              // then overflow the screen at 1.4x.
              child: FractionallySizedBox(
                widthFactor: LyricsTokens.lineWidthFactor,
                alignment:
                    rtl ? Alignment.centerRight : Alignment.centerLeft,
                child: Transform(
                  // Scale from the leading edge, so the line grows towards the trailing
                  // edge instead of drifting off the leading one.
                  alignment:
                      rtl ? Alignment.centerRight : Alignment.centerLeft,
                  transform: Matrix4.identity()..scale(scale),
                  child: _body(context, ink, rtl),
                ),
              ),
            );
          },
        );
      },
    );

    if (blur > 0) {
      // Static blur. Animating it would mean rebuilding a blur layer every frame for every
      // visible line, which is exactly the cost this screen cannot pay while scrolling.
      content = ImageFiltered(
        imageFilter: ImageFilter.blur(sigmaX: blur, sigmaY: blur),
        child: content,
      );
    }

    return RawGestureDetector(
      behavior: HitTestBehavior.opaque,
      gestures: <Type, GestureRecognizerFactory>{
        TapGestureRecognizer:
            GestureRecognizerFactoryWithHandlers<TapGestureRecognizer>(
          () => TapGestureRecognizer(),
          (TapGestureRecognizer instance) => instance.onTap = onTap,
        ),
        LongPressGestureRecognizer:
            GestureRecognizerFactoryWithHandlers<LongPressGestureRecognizer>(
          // 450 ms, and any drag before then hands the gesture to the scroll view, so
          // scrolling never selects and selecting never scrolls. The public long-press
          // recogniser takes no slop argument in this Flutter version; its arbitration
          // against the list's drag recogniser is what cancels the press.
          () => LongPressGestureRecognizer(duration: LyricsTokens.longPress),
          (LongPressGestureRecognizer instance) =>
              instance.onLongPress = onLongPress,
        ),
      },
      child: Semantics(
        button: onTap != null,
        selected: selected,
        label: text,
        excludeSemantics: true,
        child: content,
      ),
    );
  }

  Widget _body(BuildContext context, double ink, bool rtl) {
    final Color lit = Colors.white.withValues(alpha: ink);
    final Color upcoming = Colors.white.withValues(
      alpha: LyricsTokens.upcomingWordOpacity * ink,
    );
    final TextStyle style = TextStyle(
      fontSize: LyricsTokens.baseFontSize,
      height: LyricsTokens.lineHeight,
      letterSpacing: LyricsTokens.letterSpacing,
      fontWeight: FontWeight.w800,
      color: lit,
      shadows: active
          ? <Shadow>[
              Shadow(
                color: Colors.white.withValues(alpha: 0.42),
                blurRadius: 22,
              ),
            ]
          : null,
    );

    Widget body = _words(style, upcoming, lit);

    if (backing.trim().isNotEmpty) {
      body = Column(
        crossAxisAlignment:
            rtl ? CrossAxisAlignment.end : CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text(
            backing,
            textAlign: TextAlign.start,
            softWrap: true,
            style: TextStyle(
              fontSize: LyricsTokens.backingFontSize,
              fontStyle: FontStyle.italic,
              fontWeight: FontWeight.w600,
              height: 1.25,
              color: Colors.white.withValues(alpha: 0.62 * ink),
            ),
          ),
          const SizedBox(height: LyricsTokens.backingGap),
          body,
        ],
      );
    }

    if (!selected) return body;

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.06),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Column(
        crossAxisAlignment:
            rtl ? CrossAxisAlignment.end : CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text(
            'Selected',
            style: TextStyle(
              fontSize: 11,
              height: 1.2,
              letterSpacing: 0.4,
              fontWeight: FontWeight.w600,
              color: Colors.white.withValues(alpha: 0.6 * ink),
            ),
          ),
          const SizedBox(height: 2),
          body,
        ],
      ),
    );
  }

  /// The line itself: plain text, or per-token while it is being sung.
  Widget _words(TextStyle style, Color upcoming, Color lit) {
    final ValueListenable<Duration>? position = clock;
    if (!active || words.isEmpty || position == null) {
      return Text(text, textAlign: TextAlign.start, softWrap: true, style: style);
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
          fade: LyricsTokens.wordFade,
        );
        return Text.rich(
          TextSpan(
            children: <TextSpan>[
              for (final KaraokeToken token in tokens)
                TextSpan(
                  text: token.text,
                  style: style.copyWith(
                    color: Color.lerp(upcoming, lit, token.lit),
                  ),
                ),
            ],
          ),
          textAlign: TextAlign.start,
          softWrap: true,
        );
      },
    );
  }
}
