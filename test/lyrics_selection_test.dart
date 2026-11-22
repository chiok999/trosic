import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/selection.dart';

void main() {
  late LyricsSelection selection;
  late int notifications;

  setUp(() {
    selection = LyricsSelection();
    notifications = 0;
    selection.addListener(() => notifications++);
  });

  tearDown(() => selection.dispose());

  test('long-pressing lines adds them in the order they were touched', () {
    expect(selection.toggle(3, 'third'), isTrue);
    expect(selection.toggle(1, 'first'), isTrue);

    expect(selection.lines.map((SelectedLine l) => l.index), <int>[3, 1]);
    expect(selection.plainText, 'third\nfirst');
    expect(notifications, 2);
  });

  test('toggling the same line again removes it', () {
    selection.toggle(2, 'two');
    expect(selection.toggle(2, 'two'), isFalse);
    expect(selection.isEmpty, isTrue);
  });

  test('four lines is the limit', () {
    for (var i = 0; i < LyricsSelection.maxLines; i++) {
      expect(selection.toggle(i, 'line $i'), isTrue);
    }
    expect(selection.isFull, isTrue);

    // The fifth does not fit, and nothing changes.
    final int before = notifications;
    expect(selection.toggle(9, 'line 9'), isFalse);
    expect(selection.lines.length, 4);
    expect(notifications, before);
  });

  test('removing a line frees a slot', () {
    for (var i = 0; i < 4; i++) {
      selection.toggle(i, 'line $i');
    }
    selection.removeAt(1);
    expect(selection.lines.map((SelectedLine l) => l.index), <int>[0, 2, 3]);
    expect(selection.toggle(7, 'seven'), isTrue);
    expect(selection.lines.length, 4);
  });

  test('removing out of range does nothing', () {
    selection.toggle(0, 'zero');
    selection.removeAt(5);
    selection.removeAt(-1);
    expect(selection.lines.length, 1);
  });

  group('every way out of the flow clears the selection', () {
    setUp(() {
      selection.toggle(0, 'zero');
      selection.toggle(1, 'one');
      notifications = 0;
    });

    test('the share sheet closed', () {
      selection.clearForClosedSheet();
      expect(selection.isEmpty, isTrue);
      expect(notifications, 1);
    });

    test('a copy or an export succeeded', () {
      selection.clearForShared();
      expect(selection.isEmpty, isTrue);
    });

    test('the song changed', () {
      selection.clearForSongChange();
      expect(selection.isEmpty, isTrue);
    });

    test('a normal tap seeked', () {
      selection.clearForSeek();
      expect(selection.isEmpty, isTrue);
    });

    test('clearing an empty selection does not notify', () {
      selection.clearForClosedSheet();
      final int after = notifications;
      selection.clearForSeek();
      expect(notifications, after);
    });
  });

  test('contains reports the selected indexes', () {
    selection.toggle(4, 'four');
    expect(selection.contains(4), isTrue);
    expect(selection.contains(5), isFalse);
  });
}
