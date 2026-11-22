import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/palette.dart';

void main() {
  group('presets', () {
    test('there are six, and they are all different', () {
      expect(kLyricsPresets.length, 6);
      expect(
        kLyricsPresets.map((LyricsPreset p) => p.key).toSet().length,
        6,
      );
    });

    test('each is dark at the top and darker at the bottom', () {
      for (final LyricsPreset preset in kLyricsPresets) {
        final double top = preset.top.computeLuminance();
        final double bottom = preset.bottom.computeLuminance();
        expect(bottom, lessThan(top), reason: preset.key);
        // Never so bright that white text stops reading at 4.5:1.
        expect(top, lessThan(0.10), reason: preset.key);
      }
    });

    test('an unknown key falls back to the last preset', () {
      expect(presetNamed('crimson').key, 'crimson');
      expect(presetNamed('nope'), kLyricsPresets.last);
    });
  });

  group('LyricsPalette', () {
    test('consecutive songs get consecutive colours', () {
      final LyricsPalette palette = LyricsPalette();
      final List<String> keys = <String>[
        for (var i = 0; i < kLyricsPresets.length; i++)
          palette.forSong('song-$i').key,
      ];
      expect(keys, kLyricsPresets.map((LyricsPreset p) => p.key).toList());
    });

    test('the same song keeps its colour', () {
      final LyricsPalette palette = LyricsPalette();
      final LyricsPreset first = palette.forSong('a');
      palette.forSong('b');
      palette.forSong('c');
      expect(palette.forSong('a'), first);
      expect(palette.peek('a'), first);
    });

    test('a new song never repeats the previous colour', () {
      final LyricsPalette palette = LyricsPalette();
      LyricsPreset previous = palette.forSong('track-0');
      for (var i = 1; i < 24; i++) {
        final LyricsPreset next = palette.forSong('track-$i');
        expect(next, isNot(previous), reason: 'track-$i');
        previous = next;
      }
    });

    test('the rotation wraps after six songs, not before', () {
      final LyricsPalette palette = LyricsPalette();
      final LyricsPreset first = palette.forSong('one');
      for (var i = 0; i < kLyricsPresets.length - 1; i++) {
        palette.forSong('filler-$i');
      }
      expect(palette.forSong('seven'), first);
    });

    test('peek does not advance anything', () {
      final LyricsPalette palette = LyricsPalette();
      expect(palette.peek('unknown'), isNull);
      expect(palette.forSong('known').key, kLyricsPresets.first.key);
      expect(palette.peek('known'), isNotNull);
    });
  });
}
