// Share Lyrics: the sheet, and the card it exports.
//
// The card is its own design, laid out at 360 x 640 logical pixels and captured at pixel
// ratio 3 — exactly the 1080 x 1920 PNG that goes out. Everything below is expressed in
// *canvas* pixels and divided by [kCardPixelRatio] on the way into the widget tree, so the
// numbers in this file are the numbers in the design.

import 'dart:io';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';

import '../lyrics/palette.dart';
import '../lyrics/selection.dart';
import '../translations.i18n.dart';

const double kCardWidth = 360;
const double kCardHeight = 640;
const double kCardPixelRatio = 3;

/// Canonical pixel of the 1080 x 1920 export.
double _px(double canvas) => canvas / kCardPixelRatio;

/// The exported card.
class LyricsExportCard extends StatelessWidget {
  const LyricsExportCard({
    super.key,
    required this.lines,
    required this.title,
    required this.artist,
    required this.preset,
    this.coverUrl,
  });

  final List<String> lines;
  final String title;
  final String artist;
  final LyricsPreset preset;
  final String? coverUrl;

  // Canvas geometry.
  static const double _pad = 96;
  static const double _cover = 132;
  static const double _headerTop = 132;
  static const double _ruleTop = 372;
  static const double _blockTop = 452;
  static const double _blockBottom = 1640;
  static const double _footerRule = 1728;
  static const double _maxSize = 128;
  static const double _minSize = 56;
  static const double _step = 4;

  /// The largest size at which [text] still fits the block, wrapping as it must.
  static double _fitSize(String text, TextDirection direction) {
    final double width = kCardWidth - _px(_pad) * 2;
    final double height = _px(_blockBottom - _blockTop);
    for (double size = _maxSize; size >= _minSize; size -= _step) {
      final TextPainter painter = TextPainter(
        text: TextSpan(text: text, style: _style(size)),
        textDirection: direction,
      )..layout(maxWidth: width);
      if (painter.height <= height) return size;
    }
    return _minSize;
  }

  static TextStyle _style(double size) => TextStyle(
        fontSize: _px(size),
        height: 1.22,
        fontWeight: FontWeight.w800,
        letterSpacing: -_px(size) * 0.02,
        color: Colors.white,
      );

  /// First strong character decides the paragraph direction, so RTL lyrics are not
  /// left-aligned with their punctuation in the wrong place.
  static TextDirection _directionOf(String text) {
    for (final int rune in text.runes) {
      if (rune >= 0x0590 && rune <= 0x08FF) return TextDirection.rtl;
      if ((rune >= 0x41 && rune <= 0x5A) || (rune >= 0x61 && rune <= 0x7A)) {
        return TextDirection.ltr;
      }
    }
    return TextDirection.ltr;
  }

  @override
  Widget build(BuildContext context) {
    final String text = lines.join('\n');
    final TextDirection direction = _directionOf(text);
    final double size = _fitSize(text, direction);

    final TextPainter measure = TextPainter(
      text: TextSpan(text: text, style: _style(size)),
      textDirection: direction,
    )..layout(maxWidth: kCardWidth - _px(_pad) * 2);
    final double blockHeight = measure.height;
    final double blockY =
        _px(_blockTop) + ((_px(_blockBottom - _blockTop) - blockHeight) / 2)
            .clamp(0.0, double.infinity).toDouble();

    return SizedBox(
      width: kCardWidth,
      height: kCardHeight,
      child: Stack(
        children: <Widget>[
          Positioned.fill(
            child: DecoratedBox(decoration: BoxDecoration(gradient: preset.gradient)),
          ),
          // Two soft lights: one from the top left, one low from the bottom right. Enough
          // to keep a flat gradient from looking like a flat colour.
          Positioned.fill(
            child: DecoratedBox(
              decoration: BoxDecoration(
                gradient: RadialGradient(
                  center: const Alignment(-0.7, -0.9),
                  radius: 1.1,
                  colors: <Color>[
                    Colors.white.withValues(alpha: 0.10),
                    Colors.transparent,
                  ],
                  stops: const <double>[0.0, 0.55],
                ),
              ),
            ),
          ),
          Positioned.fill(
            child: DecoratedBox(
              decoration: BoxDecoration(
                gradient: RadialGradient(
                  center: const Alignment(0.9, 1.1),
                  radius: 0.9,
                  colors: <Color>[
                    kLyricsAccent.withValues(alpha: 0.10),
                    Colors.transparent,
                  ],
                  stops: const <double>[0.0, 0.5],
                ),
              ),
            ),
          ),
          // Header: the sleeve, then title over artist.
          Positioned(
            left: _px(_pad),
            top: _px(_headerTop),
            right: _px(_pad),
            child: Row(
              children: <Widget>[
                ClipRRect(
                  borderRadius: BorderRadius.circular(_px(24)),
                  child: SizedBox(
                    width: _px(_cover),
                    height: _px(_cover),
                    child: (coverUrl ?? '').isEmpty
                        ? ColoredBox(color: preset.top)
                        : Image(
                            image: CachedNetworkImageProvider(coverUrl!),
                            fit: BoxFit.cover,
                            errorBuilder: (BuildContext context, Object error,
                                    StackTrace? stack) =>
                                ColoredBox(color: preset.top),
                          ),
                  ),
                ),
                SizedBox(width: _px(36)),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: <Widget>[
                      Text(
                        title,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontSize: _px(44),
                          height: 1.15,
                          fontWeight: FontWeight.w700,
                          color: Colors.white,
                        ),
                      ),
                      SizedBox(height: _px(10)),
                      Text(
                        artist,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontSize: _px(34),
                          height: 1.2,
                          fontWeight: FontWeight.w500,
                          color: Colors.white.withValues(alpha: 0.70),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          // Accent rule: the one piece of colour in the type block.
          Positioned(
            left: _px(_pad),
            top: _px(_ruleTop),
            child: Container(
              width: _px(96),
              height: _px(8),
              decoration: BoxDecoration(
                color: kLyricsAccent,
                borderRadius: BorderRadius.circular(_px(4)),
              ),
            ),
          ),
          Positioned(
            left: _px(_pad),
            right: _px(_pad),
            top: blockY,
            child: Text(
              text,
              textAlign: TextAlign.start,
              textDirection: direction,
              style: _style(size),
            ),
          ),
          // Footer rule and wordmark.
          Positioned(
            left: _px(_pad),
            right: _px(_pad),
            top: _px(_footerRule),
            child: Container(
              height: 1,
              color: Colors.white.withValues(alpha: 0.14),
            ),
          ),
          Positioned(
            left: _px(_pad),
            right: _px(_pad),
            top: _px(_footerRule + 46),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                Text(
                  'trosic',
                  style: TextStyle(
                    fontSize: _px(34),
                    height: 1.2,
                    fontWeight: FontWeight.w700,
                    letterSpacing: _px(8),
                    color: Colors.white.withValues(alpha: 0.55),
                  ),
                ),
                Text(
                  'LYRICS',
                  style: TextStyle(
                    fontSize: _px(26),
                    height: 1.2,
                    fontWeight: FontWeight.w600,
                    letterSpacing: _px(9),
                    color: Colors.white.withValues(alpha: 0.38),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// How the sheet finished, so the screen knows what to clear.
enum ShareOutcome { copied, exported }

/// The bottom sheet: the selected lines, a live preview of the card, Copy and Export.
class LyricsShareSheet extends StatefulWidget {
  const LyricsShareSheet({
    super.key,
    required this.selection,
    required this.preset,
    required this.title,
    required this.artist,
    required this.onToast,
    this.coverUrl,
  });

  final LyricsSelection selection;
  final LyricsPreset preset;
  final String title;
  final String artist;
  final String? coverUrl;
  final void Function(String message) onToast;

  @override
  State<LyricsShareSheet> createState() => _LyricsShareSheetState();
}

class _LyricsShareSheetState extends State<LyricsShareSheet> {
  final GlobalKey _cardKey = GlobalKey();
  bool _busy = false;

  Future<void> _copy() async {
    if (widget.selection.isEmpty || _busy) return;
    await Clipboard.setData(ClipboardData(text: widget.selection.plainText));
    if (!mounted) return;
    widget.onToast('Lyrics copied.'.i18n);
    Navigator.of(context).pop(ShareOutcome.copied);
  }

  Future<void> _export() async {
    if (widget.selection.isEmpty || _busy) return;
    setState(() => _busy = true);
    try {
      final RenderRepaintBoundary? boundary =
          _cardKey.currentContext?.findRenderObject() as RenderRepaintBoundary?;
      if (boundary == null) throw StateError('no card');

      // 360 x 640 at 3x is the 1080 x 1920 the design asks for.
      final ui.Image image = await boundary.toImage(pixelRatio: kCardPixelRatio);
      final ByteData? data = await image.toByteData(format: ui.ImageByteFormat.png);
      image.dispose();
      if (data == null) throw StateError('no png');

      final Directory dir = await getTemporaryDirectory();
      final String name = widget.title
          .toLowerCase()
          .replaceAll(RegExp(r'[^a-z0-9]+'), '-')
          .replaceAll(RegExp(r'^-+|-+$'), '');
      final File file = File(
        '${dir.path}/${name.isEmpty ? 'lyrics' : name}-lyrics.png',
      );
      await file.writeAsBytes(data.buffer.asUint8List(), flush: true);

      await Share.shareXFiles(
        <XFile>[XFile(file.path, mimeType: 'image/png')],
        text: '${widget.title} · ${widget.artist}',
      );
      if (!mounted) return;
      widget.onToast('Lyric card exported.'.i18n);
      Navigator.of(context).pop(ShareOutcome.exported);
    } catch (error) {
      if (!mounted) return;
      setState(() => _busy = false);
      widget.onToast('Could not export the card.'.i18n);
    }
  }

  @override
  Widget build(BuildContext context) {
    final List<SelectedLine> lines = widget.selection.lines;
    final double previewScale = 0.52;
    final ThemeData theme = Theme.of(context);

    return SafeArea(
      top: false,
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(context).height * 0.88,
        ),
        child: Padding(
          padding: const EdgeInsets.fromLTRB(20, 8, 20, 16),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text(
                          'Share lyrics'.i18n,
                          style: const TextStyle(
                            fontSize: 18,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          'Long-press up to 4 lyric lines to build a card.'.i18n,
                          style: TextStyle(
                            fontSize: 12,
                            color: theme.colorScheme.onSurface
                                .withValues(alpha: 0.6),
                          ),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: 'Close'.i18n,
                    icon: const Icon(Icons.close),
                    onPressed: () => Navigator.of(context).pop(),
                  ),
                ],
              ),
              const SizedBox(height: 4),
              Flexible(
                child: SingleChildScrollView(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      for (var i = 0; i < lines.length; i++)
                        ListTile(
                          dense: true,
                          visualDensity: VisualDensity.compact,
                          contentPadding: EdgeInsets.zero,
                          title: Text(
                            lines[i].text,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(fontSize: 13),
                          ),
                          trailing: IconButton(
                            tooltip: 'Remove'.i18n,
                            icon: const Icon(Icons.close, size: 18),
                            onPressed: () {
                              setState(() => widget.selection.removeAt(i));
                            },
                          ),
                        ),
                      if (lines.isEmpty)
                        Padding(
                          padding: const EdgeInsets.symmetric(vertical: 18),
                          child: Text(
                            'No lines selected yet. Close this and long-press a lyric.'
                                .i18n,
                            style: const TextStyle(fontSize: 13),
                          ),
                        )
                      else
                        Padding(
                          padding: const EdgeInsets.only(top: 8, bottom: 4),
                          child: Center(
                            child: Container(
                              decoration: BoxDecoration(
                                borderRadius: BorderRadius.circular(10),
                                boxShadow: <BoxShadow>[
                                  BoxShadow(
                                    color: Colors.black.withValues(alpha: 0.45),
                                    blurRadius: 18,
                                    offset: const Offset(0, 6),
                                  ),
                                ],
                              ),
                              child: SizedBox(
                                width: kCardWidth * previewScale,
                                height: kCardHeight * previewScale,
                                child: FittedBox(
                                  fit: BoxFit.contain,
                                  child: RepaintBoundary(
                                    key: _cardKey,
                                    child: LyricsExportCard(
                                      lines: <String>[
                                        for (final SelectedLine line in lines)
                                          line.text,
                                      ],
                                      title: widget.title,
                                      artist: widget.artist,
                                      preset: widget.preset,
                                      coverUrl: widget.coverUrl,
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 10),
              Row(
                children: <Widget>[
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: lines.isEmpty || _busy ? null : _copy,
                      icon: const Icon(Icons.copy_rounded, size: 18),
                      label: Text('Copy'.i18n),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: FilledButton.icon(
                      style: FilledButton.styleFrom(
                        backgroundColor: kLyricsAccent,
                        foregroundColor: Colors.white,
                      ),
                      onPressed: lines.isEmpty || _busy ? null : _export,
                      icon: _busy
                          ? const SizedBox(
                              width: 16,
                              height: 16,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.file_download_outlined, size: 18),
                      label: Text('Export'.i18n),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Opens the share sheet and reports the outcome. The caller clears the selection.
Future<ShareOutcome?> showLyricsShareSheet(
  BuildContext context, {
  required LyricsSelection selection,
  required LyricsPreset preset,
  required String title,
  required String artist,
  required void Function(String message) onToast,
  String? coverUrl,
}) {
  return showModalBottomSheet<ShareOutcome>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Theme.of(context).colorScheme.surface,
    shape: const RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
    ),
    builder: (BuildContext context) => LyricsShareSheet(
      selection: selection,
      preset: preset,
      title: title,
      artist: artist,
      onToast: onToast,
      coverUrl: coverUrl,
    ),
  );
}
