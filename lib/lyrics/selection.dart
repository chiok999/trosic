// Selection for the Share Lyrics card.
//
// The selection is deliberately *temporary*: it exists only while the share sheet is open
// and is cleared the moment it closes, or the moment it is used. Making that an explicit
// object with one named entry point per situation is the point — the screen cannot forget
// to clear it, and `selection_test.dart` can check every case.

import 'package:flutter/foundation.dart';

/// One selected line: its position in the sheet, and the text as it will be shared.
class SelectedLine {
  const SelectedLine({required this.index, required this.text});

  final int index;
  final String text;

  @override
  bool operator ==(Object other) =>
      other is SelectedLine && other.index == index && other.text == text;

  @override
  int get hashCode => Object.hash(index, text);

  @override
  String toString() => 'SelectedLine($index, "$text")';
}

class LyricsSelection extends ChangeNotifier {
  /// Four lines, fixed. The fifth gets a message instead of a slot.
  static const int maxLines = 4;

  final List<SelectedLine> _lines = <SelectedLine>[];

  List<SelectedLine> get lines => List<SelectedLine>.unmodifiable(_lines);

  bool get isEmpty => _lines.isEmpty;
  bool get isNotEmpty => _lines.isNotEmpty;
  bool get isFull => _lines.length >= maxLines;

  bool contains(int index) =>
      _lines.any((SelectedLine line) => line.index == index);

  /// Adds [index] or removes it. Returns true when it was added, false when it was removed
  /// or when the list is already full — the caller shows the "Select up to 4 lines."
  /// message on the full case.
  bool toggle(int index, String text) {
    final int existing = _lines.indexWhere((SelectedLine l) => l.index == index);
    if (existing >= 0) {
      _lines.removeAt(existing);
      notifyListeners();
      return false;
    }
    if (isFull) return false;
    _lines.add(SelectedLine(index: index, text: text));
    notifyListeners();
    return true;
  }

  void removeAt(int index) {
    if (index < 0 || index >= _lines.length) return;
    _lines.removeAt(index);
    notifyListeners();
  }

  /// Cases (a)-(d) of the design. Each has its own entry point so the screen has to name
  /// the situation it is in, and so a missing clear is visible in review.
  ///
  /// (a) the share sheet closed, however it was closed
  void clearForClosedSheet() => _clear();

  /// (b) a successful copy or export
  void clearForShared() => _clear();

  /// (c) the song changed
  void clearForSongChange() => _clear();

  /// (d) a normal tap: it seeks, so it also ends the selection
  void clearForSeek() => _clear();

  void _clear() {
    if (_lines.isEmpty) return;
    _lines.clear();
    notifyListeners();
  }

  /// What Copy puts on the clipboard, and what the card draws.
  String get plainText => _lines.map((SelectedLine l) => l.text).join('\n');
}
