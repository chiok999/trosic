// Lyrics appearance: the controls for the full-screen view, above a live preview.
//
// The preview is the real widget from `lyrics_style.dart`, driven by a looping fake
// position, so what is on this screen is what the sheet actually does — size, word fill,
// blur and alignment all come from the same code.

import 'dart:async';

import 'package:flutter/material.dart';

import '../lyrics/karaoke.dart';
import '../lyrics/models.dart';
import '../settings.dart';
import '../translations.i18n.dart';
import 'lyrics_style.dart';

class LyricsAppearanceScreen extends StatefulWidget {
  const LyricsAppearanceScreen({super.key});

  @override
  State<LyricsAppearanceScreen> createState() => _LyricsAppearanceScreenState();
}

class _LyricsAppearanceScreenState extends State<LyricsAppearanceScreen>
    with SingleTickerProviderStateMixin {
  /// Neutral placeholder lines: a preview is not a song, and it must never be mistaken for
  /// one.
  static const List<String> _preview = <String>[
    'The active line sits here',
    'The line before it, dimmed',
    'A line further away, faded',
    'Another line, almost gone',
  ];

  static const Duration _perLine = Duration(milliseconds: 2200);

  late final AnimationController _controller = AnimationController(
    vsync: this,
    duration: _perLine * _preview.length,
  )..repeat();

  final ValueNotifier<Duration> _clock = ValueNotifier<Duration>(Duration.zero);

  @override
  void initState() {
    super.initState();
    _controller.addListener(() {
      _clock.value = _perLine * (_controller.value * _preview.length);
    });
  }

  @override
  void dispose() {
    _controller.dispose();
    _clock.dispose();
    super.dispose();
  }

  List<Duration> get _starts => <Duration>[
        for (var i = 0; i < _preview.length; i++) _perLine * i,
      ];

  /// The active line in the preview, with its syllables timed across the line's slot.
  LyricsLine get _activeLine {
    final List<String> syllables = _preview.first.split(' ');
    final int step = _perLine.inMilliseconds ~/ (syllables.length + 1);
    return LyricsLine(
      start: Duration.zero,
      end: _perLine,
      text: _preview.first,
      words: <LyricsWord>[
        for (var i = 0; i < syllables.length; i++)
          LyricsWord(
            start: Duration(milliseconds: step * i),
            end: Duration(milliseconds: step * (i + 1)),
            text: i == syllables.length - 1 ? syllables[i] : '${syllables[i]} ',
          ),
      ],
    );
  }

  Future<void> _save() => settings.save();

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('Lyrics appearance'.i18n),
        backgroundColor: Colors.transparent,
        elevation: 0,
      ),
      body: ListView(
        padding: EdgeInsets.zero,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
            child: _previewCard(context),
          ),
          SwitchListTile(
            title: Text('Blur inactive lines'.i18n),
            subtitle: Text(
              'Lines away from the one being sung lose focus as well as brightness'
                  .i18n,
            ),
            value: settings.lyricsBlurInactive,
            onChanged: (bool value) async {
              setState(() => settings.lyricsBlurInactive = value);
              await _save();
            },
          ),
          ListTile(
            title: Text('Text size'.i18n),
            subtitle: Slider(
              value: settings.lyricsTextScale.clamp(0.8, 1.3).toDouble(),
              min: 0.8,
              max: 1.3,
              divisions: 10,
              label: '${(settings.lyricsTextScale * 100).round()}%',
              onChanged: (double value) {
                setState(() => settings.lyricsTextScale = value);
                unawaited(_save());
              },
            ),
            trailing: Text('${(settings.lyricsTextScale * 100).round()}%'),
          ),
          ListTile(
            title: Text('Alignment'.i18n),
            subtitle: Padding(
              padding: const EdgeInsets.only(top: 8),
              child: Align(
                alignment: Alignment.centerLeft,
                child: SegmentedButton<String>(
                  segments: <ButtonSegment<String>>[
                    ButtonSegment<String>(
                      value: 'start',
                      label: Text('Left'.i18n),
                      icon: const Icon(Icons.format_align_left),
                    ),
                    ButtonSegment<String>(
                      value: 'center',
                      label: Text('Center'.i18n),
                      icon: const Icon(Icons.format_align_center),
                    ),
                  ],
                  selected: <String>{settings.lyricsAlign},
                  onSelectionChanged: (Set<String> value) {
                    setState(() => settings.lyricsAlign = value.first);
                    unawaited(_save());
                  },
                ),
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Text(
              'The active line is always larger and brighter than the rest; the words of '
              'the line being sung fill in one syllable at a time when the sheet has word '
              'timing.'
                  .i18n,
              style: Theme.of(context).textTheme.bodySmall,
            ),
          ),
        ],
      ),
    );
  }

  Widget _previewCard(BuildContext context) {
    final double base = (MediaQuery.sizeOf(context).width * 0.052)
        .clamp(17.0, 24.0)
        .toDouble() *
        settings.lyricsTextScale.clamp(0.8, 1.3).toDouble();
    final LyricsLine active = _activeLine;

    return ClipRRect(
      borderRadius: BorderRadius.circular(18),
      child: Container(
        height: 300,
        decoration: const BoxDecoration(
          gradient: LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: <Color>[Color(0xFF3A0F28), Color(0xFF140A16)],
          ),
        ),
        child: Padding(
          padding: const EdgeInsets.symmetric(
            horizontal: LyricsTokens.padding,
            vertical: 12,
          ),
          child: lyricsFadeMask(
            child: AnimatedBuilder(
              animation: _clock,
              builder: (BuildContext context, Widget? _) {
                final int activeIndex =
                    activeLineIndex(_starts, _clock.value);
                return ListView(
                  physics: const NeverScrollableScrollPhysics(),
                  children: <Widget>[
                    for (var i = 0; i < _preview.length; i++)
                      LyricsLineView(
                        text: _preview[i],
                        words: i == 0 ? active.words : const <LyricsWord>[],
                        active: i == activeIndex,
                        distance: activeIndex < 0
                            ? -1
                            : (i - activeIndex).abs(),
                        fontSize: base,
                        align: settings.lyricsAlign,
                        blurInactive: settings.lyricsBlurInactive,
                        clock: _clock,
                        lineStart: i == 0 ? Duration.zero : null,
                        lineEnd: i == 0 ? _perLine : null,
                      ),
                  ],
                );
              },
            ),
          ),
        ),
      ),
    );
  }
}
