import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/ui/lyrics_style.dart';

/// Puts the line in a fixed 300 dp viewport, the way the lyrics list does.
Widget harness(Widget child, {TextDirection direction = TextDirection.ltr}) {
  return MaterialApp(
    home: Directionality(
      textDirection: direction,
      child: Scaffold(
        body: Center(child: SizedBox(width: 300, child: child)),
      ),
    ),
  );
}

/// Finds a widget type inside the line only: MaterialApp puts its own transforms in the
/// tree, and `find.byType(Transform)` happily returns those too.
Finder inLine(Type type) => find.descendant(
      of: find.byType(LyricsLineView),
      matching: find.byType(type),
    );

void main() {
  group('tokens', () {
    test('the design numbers are where the design put them', () {
      expect(LyricsTokens.padH, 24);
      expect(LyricsTokens.headerHeight, 44);
      expect(LyricsTokens.baseFontSize, 22);
      expect(LyricsTokens.lineHeight, 1.30);
      expect(LyricsTokens.activeScale, 1.4);
      expect(LyricsTokens.activeMargin, 28);
      expect(LyricsTokens.scrollAnchor, 0.38);
      expect(LyricsTokens.pauseTimeout, const Duration(seconds: 4));
      expect(LyricsTokens.minTouch, 44);
      expect(LyricsTokens.upcomingWordOpacity, closeTo(0.44, 1e-9));
      expect(LyricsTokens.curve, const Cubic(0.22, 1, 0.36, 1));
    });

    test('the scaled line always fits the viewport it was laid out in', () {
      // This is the bug that shipped in 1.4.0: the line wrapped at full width and was
      // then scaled, so the active line ran off the screen. The factor has to leave real
      // slack for subpixel rounding, not half a pixel.
      final double used =
          LyricsTokens.lineWidthFactor * LyricsTokens.activeScale;
      expect(used, lessThanOrEqualTo(0.98));
      expect(used, greaterThan(0.95));
    });
  });

  group('LyricsLineView', () {
    testWidgets('the text is laid out at 70% of the viewport',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'a line of lyrics',
          active: false,
          distance: 3,
        ),
      ));

      final FractionallySizedBox box =
          tester.widget<FractionallySizedBox>(inLine(FractionallySizedBox));
      expect(box.widthFactor, closeTo(0.70, 1e-9));
      // 0.70 of 300, not 300: a ListView's tight width must not win. The text itself may
      // be narrower than the box it was given.
      expect(tester.getSize(inLine(Transform)).width, lessThanOrEqualTo(210.01));
    });

    testWidgets('the active line is scaled up from the leading edge',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(text: 'active line', active: true, distance: 0),
      ));

      final Transform transform = tester.widget<Transform>(inLine(Transform));
      expect(transform.transform.getMaxScaleOnAxis(), closeTo(1.4, 0.01));
      expect(transform.alignment, Alignment.centerLeft);
    });

    testWidgets('the active line stays inside the viewport',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'a fairly long active line that has to wrap somewhere',
          active: true,
          distance: 0,
        ),
      ));

      // Screen coordinates: compare against the viewport's own right edge, not 300.
      final Rect viewport = tester.getRect(inLine(FractionallySizedBox));
      final double paintedRight =
          viewport.left + tester.getSize(inLine(Transform)).width * 1.4;
      expect(paintedRight, lessThanOrEqualTo(viewport.right));
    });

    testWidgets('in RTL the line grows from the right',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(text: 'שורה', active: true, distance: 0),
        direction: TextDirection.rtl,
      ));

      final Transform transform = tester.widget<Transform>(inLine(Transform));
      expect(transform.alignment, Alignment.centerRight);
    });

    testWidgets('a selected line shows the label and the highlight',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'picked',
          active: false,
          distance: 1,
          selected: true,
        ),
      ));

      expect(find.text('Selected'), findsOneWidget);
      expect(
        find.byWidgetPredicate((Widget w) =>
            w is Container && w.decoration is BoxDecoration),
        findsWidgets,
      );
    });

    testWidgets('backing vocals sit above the line', (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'main',
          backing: '(ooh)',
          active: false,
          distance: 2,
        ),
      ));

      final double backingY = tester.getTopLeft(find.text('(ooh)')).dy;
      final double mainY = tester.getTopLeft(find.text('main')).dy;
      expect(backingY, lessThan(mainY));
    });

    testWidgets('tap and long-press are both reported', (WidgetTester tester) async {
      var taps = 0;
      var presses = 0;

      await tester.pumpWidget(harness(
        LyricsLineView(
          text: 'tap me',
          active: false,
          distance: 0,
          onTap: () => taps++,
          onLongPress: () => presses++,
        ),
      ));

      await tester.tap(find.text('tap me'));
      await tester.pumpAndSettle();
      expect(taps, 1);
      expect(presses, 0);

      await tester.longPress(find.text('tap me'));
      await tester.pumpAndSettle();
      expect(presses, 1);
    });
  });
}
