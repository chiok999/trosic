// Cover colour → one fixed preset.
//
// The lyrics screen never shows the artwork: it samples it and picks a single preset, the
// way Spotify's lyrics view does. Nine preset gradients (eight hues plus slate) mean the
// background can never look like a blurred sleeve, can never show an edge, and always has
// enough contrast under the same scrim.
//
// The arithmetic is top-level and pure so it can be tested without a device: the filtering
// rules and the hue snapping are where this goes wrong quietly.

import 'dart:async';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/painting.dart';
import 'package:logging/logging.dart';

/// The lyrics screen's accent. Deliberately not the app's theme primary: the rest of the
/// app keeps its own colour, this screen is its own thing.
const Color kLyricsAccent = Color(0xFFF9683A);

/// One fixed background. [hue] is null for slate, which is the fallback and never wins a
/// snap.
class LyricsPreset {
  const LyricsPreset({
    required this.key,
    required this.name,
    required this.hue,
    required this.top,
    required this.bottom,
  });

  final String key;
  final String name;
  final double? hue;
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

/// The fallback: gray, black-and-white, unreadable or missing art.
const LyricsPreset kSlate = LyricsPreset(
  key: 'slate',
  name: 'Slate',
  hue: null,
  top: Color(0xFF2A2D33),
  bottom: Color(0xFF17191C),
);

const List<LyricsPreset> kLyricsPresets = <LyricsPreset>[
  LyricsPreset(
    key: 'crimson',
    name: 'Crimson',
    hue: 350,
    top: Color(0xFF5A1420),
    bottom: Color(0xFF320B12),
  ),
  LyricsPreset(
    key: 'ember',
    name: 'Ember',
    hue: 18,
    top: Color(0xFF6A2E14),
    bottom: Color(0xFF3A190B),
  ),
  LyricsPreset(
    key: 'gold',
    name: 'Gold',
    hue: 42,
    top: Color(0xFF5A4616),
    bottom: Color(0xFF32270C),
  ),
  LyricsPreset(
    key: 'forest',
    name: 'Forest',
    hue: 153,
    top: Color(0xFF14402C),
    bottom: Color(0xFF0B2318),
  ),
  LyricsPreset(
    key: 'teal',
    name: 'Teal',
    hue: 185,
    top: Color(0xFF0F4A4F),
    bottom: Color(0xFF08292C),
  ),
  LyricsPreset(
    key: 'ocean',
    name: 'Ocean',
    hue: 218,
    top: Color(0xFF14305F),
    bottom: Color(0xFF0B1A34),
  ),
  LyricsPreset(
    key: 'violet',
    name: 'Violet',
    hue: 264,
    top: Color(0xFF3B1F66),
    bottom: Color(0xFF201138),
  ),
  LyricsPreset(
    key: 'rose',
    name: 'Rose',
    hue: 320,
    top: Color(0xFF5E1A47),
    bottom: Color(0xFF340E27),
  ),
  kSlate,
];

LyricsPreset presetNamed(String key) =>
    kLyricsPresets.firstWhere((LyricsPreset p) => p.key == key, orElse: () => kSlate);

/// Shortest way round the colour wheel, 0-180.
double hueDistance(double a, double b) {
  final double diff = (a - b).abs() % 360;
  return diff > 180 ? 360 - diff : diff;
}

/// The preset whose hue is nearest [hue], measured the short way round. Never slate: slate
/// is what we fall back to when there is no usable hue at all.
LyricsPreset snapHue(double hue) {
  LyricsPreset best = kLyricsPresets.first;
  double bestDistance = double.infinity;
  for (final LyricsPreset preset in kLyricsPresets) {
    final double? at = preset.hue;
    if (at == null) continue;
    final double distance = hueDistance(hue, at);
    if (distance < bestDistance) {
      bestDistance = distance;
      best = preset;
    }
  }
  return best;
}

/// Hue/saturation/value, the same space the reference uses.
class Hsv {
  const Hsv(this.h, this.s, this.v);

  final double h;
  final double s;
  final double v;
}

Hsv rgbToHsv(int r, int g, int b) {
  final double red = r / 255;
  final double green = g / 255;
  final double blue = b / 255;
  final double high = math.max(red, math.max(green, blue));
  final double low = math.min(red, math.min(green, blue));
  final double delta = high - low;
  final double saturation = high == 0 ? 0 : delta / high;

  double hue = 0;
  if (delta != 0) {
    if (high == red) {
      hue = ((green - blue) / delta + (green < blue ? 6 : 0)) * 60;
    } else if (high == green) {
      hue = ((blue - red) / delta + 2) * 60;
    } else {
      hue = ((red - green) / delta + 4) * 60;
    }
  }
  return Hsv(hue, saturation, high);
}

/// Picks a preset from raw RGBA pixels.
///
/// Near-black (V < 0.16), near-white (S < 0.16 and V > 0.88) and grays (S < 0.20) are all
/// ignored; of what is left, the most saturated — weighted slightly towards brightness —
/// wins, and its hue is snapped. Nothing usable means slate.
LyricsPreset presetFromRgba(Uint8List rgba) {
  double bestScore = 0;
  double? bestHue;

  for (var i = 0; i + 3 < rgba.length; i += 4) {
    if (rgba[i + 3] < 200) continue;
    final Hsv hsv = rgbToHsv(rgba[i], rgba[i + 1], rgba[i + 2]);
    if (hsv.v < 0.16 || hsv.s < 0.20) continue;
    if (hsv.s < 0.16 && hsv.v > 0.88) continue;
    final double score = hsv.s * (0.65 + 0.35 * hsv.v);
    if (score > bestScore) {
      bestScore = score;
      bestHue = hsv.h;
    }
  }

  if (bestHue == null) return kSlate;
  return snapHue(bestHue);
}

/// Cover → preset, with a per-cover cache and a cheap downsample (48x48, as the reference
/// does). The extraction never blocks the screen: it resolves later and the background
/// cross-fades when it does.
class CoverPaletteService {
  CoverPaletteService({this.size = 48});

  final int size;

  /// Keyed by cover URL: two tracks with the same sleeve cost one extraction.
  final Map<String, LyricsPreset> _cache = <String, LyricsPreset>{};
  final Map<String, Future<LyricsPreset>> _inFlight =
      <String, Future<LyricsPreset>>{};

  LyricsPreset? cached(String? url) => url == null ? null : _cache[url];

  Future<LyricsPreset> forCover(String? url) {
    if (url == null || url.isEmpty) return Future<LyricsPreset>.value(kSlate);
    final LyricsPreset? hit = _cache[url];
    if (hit != null) return Future<LyricsPreset>.value(hit);
    return _inFlight[url] ??= _extract(url).then((LyricsPreset preset) {
      _cache[url] = preset;
      _inFlight.remove(url);
      return preset;
    });
  }

  Future<LyricsPreset> _extract(String url) async {
    try {
      final ui.Image? image = await _load(NetworkImage(url));
      if (image == null) return kSlate;
      final Uint8List? pixels = await _sample(image);
      image.dispose();
      if (pixels == null) return kSlate;
      final LyricsPreset preset = presetFromRgba(pixels);
      Logger.root.fine('lyrics: ${preset.name} from $url');
      return preset;
    } catch (error) {
      Logger.root.fine('lyrics: could not read $url: $error');
      return kSlate;
    }
  }

  Future<ui.Image?> _load(ImageProvider provider) {
    final Completer<ui.Image?> completer = Completer<ui.Image?>();
    final ImageStream stream = provider.resolve(ImageConfiguration.empty);
    late final ImageStreamListener listener;
    listener = ImageStreamListener(
      (ImageInfo info, bool _) {
        if (!completer.isCompleted) completer.complete(info.image);
        stream.removeListener(listener);
      },
      onError: (Object error, StackTrace? stack) {
        if (!completer.isCompleted) completer.complete(null);
        stream.removeListener(listener);
      },
    );
    stream.addListener(listener);
    return completer.future.timeout(
      const Duration(seconds: 8),
      onTimeout: () => null,
    );
  }

  /// Draws the cover down to [size]² and reads it back. Scaling first keeps this at a few
  /// thousand pixels regardless of how large the artwork is.
  Future<Uint8List?> _sample(ui.Image image) async {
    final ui.PictureRecorder recorder = ui.PictureRecorder();
    final ui.Canvas canvas = ui.Canvas(recorder);
    canvas.drawImageRect(
      image,
      Rect.fromLTWH(0, 0, image.width.toDouble(), image.height.toDouble()),
      Rect.fromLTWH(0, 0, size.toDouble(), size.toDouble()),
      Paint()..filterQuality = FilterQuality.medium,
    );
    final ui.Image small = await recorder
        .endRecording()
        .toImage(size, size);
    final ByteData? data =
        await small.toByteData(format: ui.ImageByteFormat.rawRgba);
    small.dispose();
    return data?.buffer.asUint8List();
  }
}

/// One instance for the app, the same way the lyrics service is a single instance.
final CoverPaletteService coverPaletteService = CoverPaletteService();
