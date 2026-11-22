// The six backgrounds the lyrics screen rotates through.
//
// Not derived from the artwork and not random: six fixed gradients, handed out one per song
// in a fixed order. The colour therefore always changes when the track changes, always comes
// back the way it was if you return to a song in the same session, and never ends up as a
// muddy mid-brown because a sleeve happened to be beige.

import 'package:flutter/painting.dart';

/// The lyrics screen's accent. Deliberately not the app's theme primary: the rest of the
/// app keeps its own colour, this screen is its own thing.
const Color kLyricsAccent = Color(0xFFF9683A);

class LyricsPreset {
  const LyricsPreset({
    required this.key,
    required this.name,
    required this.top,
    required this.bottom,
  });

  final String key;
  final String name;
  final Color top;
  final Color bottom;

  LinearGradient get gradient => LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: <Color>[top, bottom],
      );

  @override
  String toString() => 'LyricsPreset($key)';
}

/// Six, in rotation order. Each is a dark vertical gradient: bright enough to read as a
/// colour, dark enough that 14% white lyrics still sit on it.
const List<LyricsPreset> kLyricsPresets = <LyricsPreset>[
  LyricsPreset(
    key: 'crimson',
    name: 'Crimson',
    top: Color(0xFF5A1420),
    bottom: Color(0xFF320B12),
  ),
  LyricsPreset(
    key: 'violet',
    name: 'Violet',
    top: Color(0xFF3B1F66),
    bottom: Color(0xFF201138),
  ),
  LyricsPreset(
    key: 'ocean',
    name: 'Ocean',
    top: Color(0xFF14305F),
    bottom: Color(0xFF0B1A34),
  ),
  LyricsPreset(
    key: 'forest',
    name: 'Forest',
    top: Color(0xFF14402C),
    bottom: Color(0xFF0B2318),
  ),
  LyricsPreset(
    key: 'ember',
    name: 'Ember',
    top: Color(0xFF552512),
    bottom: Color(0xFF2E150A),
  ),
  LyricsPreset(
    key: 'slate',
    name: 'Slate',
    top: Color(0xFF2A2D33),
    bottom: Color(0xFF17191C),
  ),
];

LyricsPreset presetNamed(String key) =>
    kLyricsPresets.firstWhere((LyricsPreset p) => p.key == key,
        orElse: () => kLyricsPresets.last);

/// Hands out the presets: one per song, in order, remembered per song for the session.
class LyricsPalette {
  LyricsPalette({this.order = kLyricsPresets});

  final List<LyricsPreset> order;

  int _next = 0;
  final Map<String, LyricsPreset> _bySong = <String, LyricsPreset>{};

  /// The preset for [songId]. The first time a song is seen it takes the next colour in the
  /// rotation; after that it always gets the same one back, so opening the screen twice
  /// does not recolour the song under the user.
  LyricsPreset forSong(String songId) {
    final LyricsPreset? known = _bySong[songId];
    if (known != null) return known;

    // Strict rotation: consecutive songs are never the same colour, and after six the
    // cycle starts again.
    final LyricsPreset next = order[_next % order.length];
    _next++;
    _bySong[songId] = next;
    return next;
  }

  /// What the song currently resolves to without advancing anything, if it is known.
  LyricsPreset? peek(String songId) => _bySong[songId];
}

/// One palette for the app: songs keep their colour while the app is running.
final LyricsPalette lyricsPalette = LyricsPalette();
