import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/lyrics/cover_palette.dart';

/// RGBA bytes for a list of colours, one pixel each, fully opaque.
Uint8List pixels(List<List<int>> colours) {
  final Uint8List bytes = Uint8List(colours.length * 4);
  for (var i = 0; i < colours.length; i++) {
    bytes[i * 4] = colours[i][0];
    bytes[i * 4 + 1] = colours[i][1];
    bytes[i * 4 + 2] = colours[i][2];
    bytes[i * 4 + 3] = 255;
  }
  return bytes;
}

void main() {
  group('rgbToHsv', () {
    test('primaries', () {
      expect(rgbToHsv(255, 0, 0).h, closeTo(0, 1e-9));
      expect(rgbToHsv(0, 255, 0).h, closeTo(120, 1e-9));
      expect(rgbToHsv(0, 0, 255).h, closeTo(240, 1e-9));
    });

    test('black has no saturation and no value', () {
      final Hsv black = rgbToHsv(0, 0, 0);
      expect(black.s, 0);
      expect(black.v, 0);
    });

    test('a deep red sits near the crimson hue', () {
      final Hsv hsv = rgbToHsv(0x8B, 0x1A, 0x2A);
      expect(hueDistance(hsv.h, 350), lessThan(10));
      expect(hsv.s, greaterThan(0.8));
    });
  });

  group('hueDistance', () {
    test('goes the short way round the wheel', () {
      expect(hueDistance(350, 10), closeTo(20, 1e-9));
      expect(hueDistance(10, 350), closeTo(20, 1e-9));
      expect(hueDistance(0, 180), closeTo(180, 1e-9));
      expect(hueDistance(0, 90), closeTo(90, 1e-9));
    });
  });

  group('snapHue', () {
    test('every preset is reachable from its own hue', () {
      for (final LyricsPreset preset in kLyricsPresets) {
        if (preset.hue == null) continue;
        expect(snapHue(preset.hue!), preset);
      }
    });

    test('a hue between two presets picks the nearer one', () {
      // 10 is 8 away from ember (18) and 20 away from crimson (350).
      expect(snapHue(10).key, 'ember');
      expect(snapHue(340).key, 'crimson');
    });

    test('slate is never snapped to', () {
      for (var h = 0; h < 360; h += 7) {
        expect(snapHue(h.toDouble()).hue, isNotNull);
      }
    });
  });

  group('presetFromRgba', () {
    test('an empty or unreadable sample is slate', () {
      expect(presetFromRgba(Uint8List(0)), kSlate);
      expect(presetFromRgba(pixels(<List<int>>[]) ), kSlate);
    });

    test('near-black pixels are ignored', () {
      // Value below 0.16 is ignored even though the hue is a perfect crimson.
      expect(presetFromRgba(pixels(<List<int>>[[0x20, 0x02, 0x05]])), kSlate);
    });

    test('near-white pixels are ignored', () {
      expect(presetFromRgba(pixels(<List<int>>[[250, 248, 250]])), kSlate);
    });

    test('grays are ignored', () {
      expect(presetFromRgba(pixels(<List<int>>[[120, 120, 120]])), kSlate);
    });

    test('a translucent pixel is ignored', () {
      final Uint8List bytes = pixels(<List<int>>[[0x8B, 0x1A, 0x2A]]);
      bytes[3] = 40;
      expect(presetFromRgba(bytes), kSlate);
    });

    test('the most saturated colour wins, weighted towards brightness', () {
      // A muddy green and a vivid orange: the orange is picked.
      final LyricsPreset preset = presetFromRgba(pixels(<List<int>>[
        <int>[0x2A, 0x40, 0x2A],
        <int>[0xE8, 0x6A, 0x1E],
      ]));
      expect(preset.key, 'ember');
    });

    test('a mostly-dark sleeve still finds its colour', () {
      expect(
        presetFromRgba(pixels(<List<int>>[
          <int>[0x05, 0x05, 0x05],
          <int>[0x0A, 0x0A, 0x0C],
          <int>[0x14, 0x30, 0x5F],
        ])),
        presetNamed('ocean'),
      );
    });
  });

  group('presets', () {
    test('nine gradients, eight hues and one fallback', () {
      expect(kLyricsPresets.length, 9);
      expect(kLyricsPresets.where((LyricsPreset p) => p.hue == null).length, 1);
      expect(kLyricsPresets.last, kSlate);
    });

    test('the keys are unique and stable', () {
      final Set<String> keys =
          kLyricsPresets.map((LyricsPreset p) => p.key).toSet();
      expect(keys.length, kLyricsPresets.length);
      expect(
        keys,
        containsAll(<String>[
          'crimson',
          'ember',
          'gold',
          'forest',
          'teal',
          'ocean',
          'violet',
          'rose',
          'slate',
        ]),
      );
    });

    test('an unknown key falls back to slate', () {
      expect(presetNamed('nope'), kSlate);
      expect(presetNamed('rose').key, 'rose');
    });

    test('every gradient goes from dark to darker, top to bottom', () {
      for (final LyricsPreset preset in kLyricsPresets) {
        final double top = preset.top.computeLuminance();
        final double bottom = preset.bottom.computeLuminance();
        expect(bottom, lessThan(top), reason: preset.key);
        // Never so bright that white text stops reading at 4.5:1.
        expect(top, lessThan(0.10), reason: preset.key);
      }
    });
  });
}
