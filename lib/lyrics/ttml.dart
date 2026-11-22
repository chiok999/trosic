// Apple Music TTML sheets: syllable timing, background-vocal lanes, songwriters.
//
// Ported from Sonora's `music/src/lyrics/ttml.rs` (GPL-3.0-or-later). A line is a `<p>`,
// the sung text is a run of timed `<span>`s, `ttm:role="x-bg"` spans are the background
// vocals (kept out of the line text), and `ttm:agent` tells the lead singer from a second
// voice.

import 'package:xml/xml.dart';

import 'models.dart';
import 'text.dart';

class TtmlSheet {
  const TtmlSheet({
    required this.lines,
    required this.timed,
    required this.writers,
  });

  final List<LyricsLine> lines;

  /// False when the sheet carries no timing at all: it can only be shown as plain text.
  final bool timed;

  final List<String> writers;

  bool get isEmpty => lines.isEmpty;

  String get plain => lines.map((line) => line.text).join('\n');
}

const String _backgroundRole = 'x-bg';
const List<String> _asideRoles = <String>['x-translation', 'x-roman'];

/// Returns null when the document is not parseable TTML.
TtmlSheet? parseTtml(String xml) {
  final XmlDocument document;
  try {
    document = XmlDocument.parse(xml);
  } catch (_) {
    return null;
  }

  final singers = _singers(document);
  final String? lead = _lead(document, singers);

  final lines = <LyricsLine>[];
  for (final paragraph in _paragraphs(document)) {
    final LyricsLine? parsed = _line(paragraph, lead, singers);
    if (parsed != null) lines.add(parsed);
  }
  if (lines.isEmpty) return const TtmlSheet(lines: <LyricsLine>[], timed: false, writers: <String>[]);

  final bool timed =
      lines.any((line) => line.end != null || line.wordTimed);
  final List<LyricsLine> normalized =
      timed ? normalizeLines(lines) : lines;

  return TtmlSheet(
    lines: normalized,
    timed: timed,
    writers: _writers(document),
  );
}

Iterable<XmlElement> _paragraphs(XmlDocument document) =>
    document.descendants.whereType<XmlElement>().where((e) => e.name.local == 'p');

/// agent id → is a person (only those can be the lead singer).
Map<String, bool> _singers(XmlDocument document) {
  final singers = <String, bool>{};
  for (final agent in document.descendants
      .whereType<XmlElement>()
      .where((e) => e.name.local == 'agent')) {
    final String? id = _attr(agent, 'id');
    if (id == null) continue;
    singers[id] = _attr(agent, 'type') == 'person';
  }
  return singers;
}

String? _lead(XmlDocument document, Map<String, bool> singers) {
  for (final paragraph in _paragraphs(document)) {
    final String? agent = _attr(paragraph, 'agent');
    if (agent != null && (singers[agent] ?? false)) return agent;
  }
  return null;
}

List<String> _writers(XmlDocument document) => document.descendants
    .whereType<XmlElement>()
    .where((e) => e.name.local == 'songwriter')
    .map((e) => _innerText(e).trim())
    .where((name) => name.isNotEmpty)
    .toList();

LyricsLine? _line(
  XmlElement paragraph,
  String? lead,
  Map<String, bool> singers,
) {
  final List<LyricsWord> words = _sungWords(paragraph);
  final String background = _backgroundText(paragraph);
  final String text = words.isEmpty ? _spoken(paragraph) : _joined(words);

  if (text.isEmpty) return null;

  final Duration? begin = _stamp(_attr(paragraph, 'begin'));
  final Duration start = begin ??
      (words.isNotEmpty ? words.first.start : Duration.zero);
  final Duration? declaredEnd = _stamp(_attr(paragraph, 'end'));
  final Duration? lastEnd = words.isEmpty ? null : words.last.end;
  Duration? end = declaredEnd ?? lastEnd;
  if (end != null && end < start) end = start;

  return LyricsLine(
    start: start,
    end: end,
    text: text,
    words: words,
    background: background,
  );
}

/// The text of every `x-bg` span under [parent], joined. It is the same content `_spoken`
/// deliberately skips; the screen draws it as a lane of its own.
String _backgroundText(XmlElement parent) {
  final buffer = StringBuffer();
  void walk(XmlNode node) {
    if (node is! XmlElement) return;
    if (_attr(node, 'role') == _backgroundRole) {
      final String text = _innerText(node).trim();
      if (text.isNotEmpty) {
        if (buffer.isNotEmpty) buffer.write(' ');
        buffer.write(text);
      }
      return;
    }
    for (final child in node.children) {
      walk(child);
    }
  }

  walk(parent);
  return buffer.toString();
}

/// Every timed word under [parent], skipping background vocals and translations.
List<LyricsWord> _sungWords(XmlElement parent) {
  final words = <LyricsWord>[];
  for (final child in parent.children) {
    if (child is XmlElement) {
      final String? role = _attr(child, 'role');
      if (role != null && (role == _backgroundRole || _asideRoles.contains(role))) {
        continue;
      }
      if (_attr(child, 'begin') != null) {
        // A timed span is one word; its own text is read in full by `_word`.
        final LyricsWord? word = _word(child);
        if (word != null) words.add(word);
        continue;
      }
      words.addAll(_sungWords(child));
    } else if (child is XmlText && words.isNotEmpty) {
      // Loose text right after a word belongs to that word ("Hel" + "lo").
      final previous = words.removeLast();
      words.add(LyricsWord(
        start: previous.start,
        end: previous.end,
        text: previous.text + child.value,
      ));
    }
  }
  return words;
}

LyricsWord? _word(XmlElement span) {
  final Duration? start = _stamp(_attr(span, 'begin'));
  if (start == null) return null;
  final Duration end = _stamp(_attr(span, 'end')) ?? start;
  final String text = _innerText(span);
  if (text.trim().isEmpty) return null;
  return LyricsWord(start: start, end: end < start ? start : end, text: text);
}

String _spoken(XmlElement paragraph) {
  final buffer = StringBuffer();
  void walk(XmlNode node) {
    if (node is XmlText) {
      buffer.write(node.value);
    } else if (node is XmlElement) {
      final String? role = _attr(node, 'role');
      if (role != null && (role == _backgroundRole || _asideRoles.contains(role))) {
        return;
      }
      for (final child in node.children) {
        walk(child);
      }
    }
  }

  for (final child in paragraph.children) {
    walk(child);
  }
  return buffer.toString().split(RegExp(r'\s+')).where((w) => w.isNotEmpty).join(' ');
}

String _joined(List<LyricsWord> words) =>
    words.map((word) => word.text).join().trim();

String _innerText(XmlNode node) {
  final buffer = StringBuffer();
  void walk(XmlNode current) {
    if (current is XmlText) {
      buffer.write(current.value);
    } else if (current is XmlElement) {
      for (final child in current.children) {
        walk(child);
      }
    }
  }

  for (final child in node.children) {
    walk(child);
  }
  return buffer.toString();
}

/// Attribute by local name, ignoring the namespace prefix (`ttm:role`, `role`, …).
String? _attr(XmlElement element, String local) {
  for (final attribute in element.attributes) {
    if (attribute.name.local == local) return attribute.value;
  }
  return null;
}

/// `00:12.500`, `1:02:03.250`, `12.5s` → a Duration.
Duration? _stamp(String? raw) {
  if (raw == null) return null;
  var text = raw.trim();
  if (text.endsWith('s')) text = text.substring(0, text.length - 1).trim();
  if (text.isEmpty) return null;

  var seconds = 0.0;
  for (final part in text.split(':')) {
    final double? value = double.tryParse(part.trim());
    if (value == null) return null;
    seconds = seconds * 60 + value;
  }
  if (!seconds.isFinite || seconds < 0) return null;
  return Duration(microseconds: (seconds * 1000000).round());
}
