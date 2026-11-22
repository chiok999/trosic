import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/ui/lyrics_style.dart';

Widget harness(Widget child, {TextDirection direction = TextDirection.ltr}) {
  return MaterialApp(
    home: Directionality(
      textDirection: direction,
      child: Scaffold(body: Center(child: child)),
    ),
  );
}

void main() {
  group('tokens', () {
    test('the design numbers are where the design put them', () {
      expect(LyricsTokens.padH, 24);
      expect(LyricsTokens.headerHeight, 44);
      expect(LyricsTokens.baseFontSize, 22);
      expect(LyricsTokens.lineHeight, 1.30);
      expect(LyricsTokens.activeScale, closeTo(1.409, 1e-9));
      expect(LyricsTokens.activeMargin, 28);
      expect(LyricsTokens.scrollAnchor, 0.38);
      expect(LyricsTokens.pauseTimeout, const Duration(seconds: 4));
      expect(LyricsTokens.minTouch, 44);
      expect(LyricsTokens.upcomingWordOpacity, closeTo(0.44, 1e-9));
      expect(LyricsTokens.curve, const Cubic(0.22, 1, 0.36, 1));
    });

    test('a line at full scale exactly fills the width it was laid out for', () {
      // This is the point of the 70.9% factor: wrapping never changes when the line
      // becomes active, and the right edge never clips.
      expect(
        LyricsTokens.lineWidthFactor * LyricsTokens.activeScale,
        lessThanOrEqualTo(1.0),
      );
      expect(
        LyricsTokens.lineWidthFactor * LyricsTokens.activeScale,
        greaterThan(0.99),
      );
    });
  });

  group('LyricsLineView', () {
    testWidgets('lays the text out at 70.9% of the viewport', (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'a line of lyrics',
          availableWidth: 300,
          active: false,
          distance: 3,
        ),
      ));

      final Iterable<double?> widths = tester
          .widgetList<SizedBox>(find.byType(SizedBox))
          .map((SizedBox box) => box.width);
      expect(widths, contains(closeTo(300 * 0.709, 0.01)));
    });

    testWidgets('the active line is scaled up from the leading edge',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'active line',
          availableWidth: 300,
          active: true,
          distance: 0,
        ),
      ));

      final Transform transform = tester.widget<Transform>(
        find.byType(Transform).first,
      );
      expect(transform.transform.getMaxScaleOnAxis(), closeTo(1.409, 0.01));
      expect(transform.alignment, Alignment.centerLeft);
    });

    testWidgets('in RTL the line grows from the right', (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'שורה',
          availableWidth: 300,
          active: true,
          distance: 0,
        ),
        direction: TextDirection.rtl,
      ));

      final Transform transform = tester.widget<Transform>(
        find.byType(Transform).first,
      );
      expect(transform.alignment, Alignment.centerRight);
    });

    testWidgets('a selected line shows the label and the highlight',
        (WidgetTester tester) async {
      await tester.pumpWidget(harness(
        const LyricsLineView(
          text: 'picked',
          availableWidth: 300,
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
          availableWidth: 300,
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

      Widget build() => harness(
            LyricsLineView(
              text: 'tap me',
              availableWidth: 300,
              active: false,
              distance: 0,
              onTap: () => taps++,
              onLongPress: () => presses++,
            ),
          );

      await tester.pumpWidget(build());
      await tester.tap(find.text('tap me'));
      await tester.pumpAndSettle();
      expect(taps, 1);
      expect(presses, 0);

      await tester.longPress(find.text('tap me'));
      await tester.pumpAndSettle();
      expect(presses, 1);
    });
  });

  group('LyricsGapDots', () {
    testWidgets('draws three dots and keeps breathing', (WidgetTester tester) async {
      await tester.pumpWidget(harness(const LyricsGapDots()));
      final Finder dots = find.descendant(
        of: find.byType(LyricsGapDots),
        matching: find.byType(Transform),
      );
      expect(dots, findsNWidgets(3));

      // Let it run for two full cycles: a repeating controller must not throw.
      await tester.pump(const Duration(milliseconds: 800));
      await tester.pump(const Duration(milliseconds: 800));
      expect(dots, findsNWidgets(3));

      // Dispose it so no ticker is left running.
      await tester.pumpWidget(harness(const SizedBox.shrink()));
    });

    testWidgets('the dots sit still when animations are off',
        (WidgetTester tester) async {
      await tester.pumpWidget(MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(disableAnimations: true),
          child: const Scaffold(body: Center(child: LyricsGapDots())),
        ),
      ));
      await tester.pump(const Duration(milliseconds: 400));
      expect(
        find.descendant(
          of: find.byType(LyricsGapDots),
          matching: find.byType(Transform),
        ),
        findsNWidgets(3),
      );
      await tester.pumpWidget(const SizedBox.shrink());
    });
  });
}
