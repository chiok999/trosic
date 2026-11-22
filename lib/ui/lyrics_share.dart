// Share Lyrics: the sheet, and the card it exports.
//
// The card is its own fixed design — it has nothing to do with the player screen. It is laid
// out at 360 x 640 logical pixels and captured at pixel ratio 3, which is exactly the
// 1080 x 1920 PNG the design asks for. Every number below is the canvas number divided by
// three; keeping them as expressions makes that relationship visible.

import 'dart:async';
import 'dart:io';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';

import '../lyrics/cover_palette.dart';
import '../lyrics/selection.dart';
import '../translations.i18n.dart';
import 'lyrics_style.dart';

/// Logical size of the card; x3 gives the 1080 x 1920 export.
const double kCardWidth = 360;
const double kCardHeight = 640;
const double kCardPixelRatio = 3;

/// How the sheet finished, so the screen knows what to clear.
enum ShareOutcome { copied, exported }

/// The exported card. Fixed design, no options.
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

  /// 96 px of the canvas.
  static const double _padX = 32;

  /// Text block never taller than 1120 px of the canvas.
  static const double _maxBlock = 373;

  /// 78 px start, 38 px floor, 4 px steps.
  static const double _startSize = 26;
  static const double _minSize = 12.67;
  static const double _step = 1.333;

  /// The block starts at 340 px at the earliest.
  static const double _minTop = 113;

  double _fittedSize(String text) {
    double size = _startSize;
    while (size > _minSize) {
      final TextPainter painter = TextPainter(
        text: TextSpan(
          text: text,
          style: TextStyle(fontSize: size, height: 1.24, fontWeight: FontWeight.w800),
        ),
        textDirection: TextDirection.ltr,
      )..layout(maxWidth: kCardWidth - _padX * 2);
      if (painter.height <= _maxBlock) return size;
      size -= _step;
    }
    return _minSize;
  }

  @override
  Widget build(BuildContext context) {
    final String text = lines.join('\n');
    final double size = _fittedSize(text);
    final TextPainter measure = TextPainter(
      text: TextSpan(
        text: text,
        style: TextStyle(fontSize: size, height: 1.24, fontWeight: FontWeight.w800),
      ),
      textDirection: TextDirection.ltr,
    )..layout(maxWidth: kCardWidth - _padX * 2);
    final double blockHeight = measure.height;
    final double top =
        blockHeight >= _maxBlock ? _minTop : (kCardHeight - blockHeight) / 2;
    final double textTop = top < _minTop ? _minTop : top;

    return SizedBox(
      width: kCardWidth,
      height: kCardHeight,
      child: Stack(
        children: <Widget>[
          Positioned.fill(
            child: DecoratedBox(decoration: BoxDecoration(gradient: preset.gradient)),
          ),
          // Subtle top-left glow, 7% white: the only ornament the card has.
          Positioned.fill(
            child: DecoratedBox(
              decoration: BoxDecoration(
                gradient: RadialGradient(
                  center: const Alignment(-0.55, -0.7),
                  radius: 0.85,
                  colors: <Color>[
                    Colors.white.withValues(alpha: 0.07),
                    Colors.transparent,
                  ],
                ),
              ),
            ),
          ),
          // "LYRICS" — 28 px, 3 px tracking, 72% white.
          const Positioned(
            left: _padX,
            top: 44,
            child: Text(
              'LYRICS',
              style: TextStyle(
                fontSize: 9.33,
                fontWeight: FontWeight.w800,
                letterSpacing: 1.0,
                color: Color(0xB8FFFFFF),
              ),
            ),
          ),
          Positioned(
            left: _padX,
            right: _padX,
            top: textTop,
            child: Text(
              text,
              textAlign: TextAlign.start,
              style: TextStyle(
                fontSize: size,
                height: 1.24,
                fontWeight: FontWeight.w800,
                color: Colors.white,
                letterSpacing: -0.3,
              ),
            ),
          ),
          // Footer: 64 px thumbnail, radius 14, then "Title · Artist" at 30 px.
          Positioned(
            left: _padX,
            top: 581,
            right: _padX,
            child: Row(
              children: <Widget>[
                ClipRRect(
                  borderRadius: BorderRadius.circular(4.67),
                  child: SizedBox(
                    width: 21.33,
                    height: 21.33,
                    child: (coverUrl ?? '').isEmpty
                        ? ColoredBox(color: kSlate.top)
                        : Image(
                            image: CachedNetworkImageProvider(coverUrl!),
                            fit: BoxFit.cover,
                            errorBuilder: (BuildContext context, Object error,
                                    StackTrace? stack) =>
                                ColoredBox(color: kSlate.top),
                          ),
                  ),
                ),
                const SizedBox(width: 7.33),
                Expanded(
                  child: Text(
                    '$title · $artist',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 10,
                      fontWeight: FontWeight.w600,
                      color: Color(0xD9FFFFFF),
                    ),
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

/// The bottom sheet: selected lines, a live preview of the card, Copy and Export.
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
    final double previewScale = 0.62;

    return SafeArea(
      top: false,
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
                          color: Theme.of(context)
                              .colorScheme
                              .onSurface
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
            const SizedBox(height: 6),
            if (lines.isEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 18),
                child: Text(
                  'No lines selected yet. Close this and long-press a lyric.'.i18n,
                  style: const TextStyle(fontSize: 13),
                ),
              )
            else
              Column(
                children: <Widget>[
                  for (var i = 0; i < lines.length; i++)
                    ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: Text(
                        lines[i].text,
                        maxLines: 2,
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
                  const SizedBox(height: 6),
                  // Live preview, scaled down. The RepaintBoundary inside it is what gets
                  // exported, at its own 360 x 640 layout size.
                  SizedBox(
                    height: kCardHeight * previewScale,
                    child: Align(
                      alignment: Alignment.topCenter,
                      child: Transform.scale(
                        scale: previewScale,
                        alignment: Alignment.topCenter,
                        child: RepaintBoundary(
                          key: _cardKey,
                          child: LyricsExportCard(
                            lines: lines
                                .map((SelectedLine line) => line.text)
                                .toList(),
                            title: widget.title,
                            artist: widget.artist,
                            preset: widget.preset,
                            coverUrl: widget.coverUrl,
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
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
