import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show FontFeature, ImageFilter;

import 'package:audio_service/audio_service.dart';
import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:get_it/get_it.dart';
import 'package:logging/logging.dart';
import 'package:palette_generator/palette_generator.dart';

import '../api/definitions.dart';
import '../lyrics/karaoke.dart';
import '../lyrics/models.dart';
import '../lyrics/service.dart';
import '../service/audio_service.dart';
import '../settings.dart';
import '../translations.i18n.dart';
import 'error.dart';
import 'lyrics_style.dart';

/// The full-screen lyrics view.
///
/// Header with the artwork and the track, the sheet in the middle, a floating player at the
/// bottom, all on a slow mesh gradient pulled from the artwork. The sheet is the part that
/// matters: the active line is 1.4x, white and glowing, its neighbours dim (and blurred, if
/// the user wants that), and each syllable brightens as it is sung.
class LyricsScreen extends StatefulWidget {
  final Lyrics? lyrics;
  final String trackId;

  const LyricsScreen({this.lyrics, required this.trackId, super.key});

  @override
  _LyricsScreenState createState() => _LyricsScreenState();
}

class _LyricsScreenState extends State<LyricsScreen>
    with TickerProviderStateMixin {
  /// The default mood when a track has no artwork to pull colours from: deep crimson into
  /// violet, never a bright hotspot behind the sheet.
  static const List<Color> _defaultMood = <Color>[
    Color(0xFF7A1030),
    Color(0xFF3A1358),
    Color(0xFF140A16),
  ];

  /// How long the sheet stays put after the user scrolls before it snaps back.
  static const Duration _followGrace = Duration(seconds: 4);

  Lyrics? lyrics;
  bool _loading = true;
  bool _error = false;
  int _currentIndex = -1;

  bool _followPaused = false;
  Timer? _resumeTimer;

  Duration _offset = Duration.zero;
  List<Duration> _starts = const <Duration>[];
  List<Duration?> _ends = const <Duration?>[];
  Set<int> _breaks = const <int>{};

  String? _art;
  String? _coverArt;
  String? _title;
  String? _artist;
  List<Color> _mood = _defaultMood;

  final SmoothPosition _smooth = SmoothPosition();
  final ValueNotifier<Duration> _clock = ValueNotifier<Duration>(Duration.zero);
  Ticker? _ticker;

  /// Drives nothing but the mesh gradient: slow enough that it reads as ambience, not as
  /// motion.
  late final AnimationController _mesh = AnimationController(
    vsync: this,
    duration: const Duration(seconds: 26),
  );

  final ScrollController _controller = ScrollController();
  final List<GlobalKey> _lineKeys = [];
  StreamSubscription? _mediaItemSub;
  StreamSubscription? _playbackSub;

  @override
  void initState() {
    super.initState();
    _offset = Duration(milliseconds: settings.lyricsOffset);
    _readTrack();
    _ticker = createTicker(_onFrame);
    _mesh.repeat();
    _load();

    if (settings.lyricsVisualizer) {
      GetIt.I<AudioPlayerHandler>().startVisualizer();
    }

    _playbackSub =
        GetIt.I<AudioPlayerHandler>().playbackState.listen((state) {
      if (!mounted) return;
      _smooth.update(state.position, playing: state.playing);
      if (state.playing) {
        if (_ticker?.isActive == false) _ticker?.start();
      } else {
        _ticker?.stop();
        _onFrame(Duration.zero);
      }
    });

    _mediaItemSub = GetIt.I<AudioPlayerHandler>().mediaItem.listen((event) {
      if (!mounted || event == null) return;
      if (event.id != widget.trackId) {
        Navigator.of(context).pop();
      } else {
        setState(_readTrack);
      }
    });
  }

  /// Cover, title and artist for the header and the bed, plus the colours they imply.
  void _readTrack() {
    final MediaItem? item = GetIt.I<AudioPlayerHandler>().mediaItem.value;
    final String full = item?.artUri?.toString() ?? '';
    final String thumb = item?.extras?['thumb']?.toString() ?? '';
    final String? art = thumb.isNotEmpty ? thumb : (full.isNotEmpty ? full : null);

    _art = art;
    _coverArt = full.isNotEmpty ? full : art;
    _title = item?.title;
    _artist = item?.artist;
    if (art != null) unawaited(_readMood(art));
  }

  /// Pulls two or three colours out of the artwork. Failure is fine: the default mood is
  /// already a good-looking dark gradient.
  Future<void> _readMood(String art) async {
    try {
      final PaletteGenerator palette = await PaletteGenerator.fromImageProvider(
        CachedNetworkImageProvider(art),
        size: const Size(80, 80),
      );
      final List<Color> colors = <Color?>[
        palette.dominantColor?.color,
        palette.vibrantColor?.color ?? palette.mutedColor?.color,
        palette.darkMutedColor?.color ?? palette.darkVibrantColor?.color,
      ].whereType<Color>().toList();
      if (mounted && colors.length >= 2) setState(() => _mood = colors);
    } catch (error) {
      Logger.root.fine('lyrics: no palette for $art: $error');
    }
  }

  Future<void> _load() async {
    try {
      final loadedLyrics =
          await lyricsService.lookup(widget.trackId, hint: widget.lyrics);
      if (mounted) _updateLyricsState(loadedLyrics);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = true;
        _loading = false;
      });
    }
  }

  void _updateLyricsState(Lyrics loadedLyrics) {
    if (loadedLyrics.errorMessage != null) {
      Logger.root.warning(
        'Error loading lyrics for track id ${widget.trackId}: ${loadedLyrics.errorMessage}',
      );
    }

    final List<SynchronizedLyric> lines =
        loadedLyrics.syncedLyrics ?? const <SynchronizedLyric>[];
    _lineKeys
      ..clear()
      ..addAll(List.generate(lines.length, (_) => GlobalKey()));
    _starts = <Duration>[
      for (final SynchronizedLyric lyric in lines) lyric.offset ?? Duration.zero,
    ];
    _ends = <Duration?>[
      for (final SynchronizedLyric lyric in lines) lyric.duration,
    ];
    _breaks = instrumentalBreaks(_starts, _ends);

    setState(() {
      lyrics = loadedLyrics;
      _loading = false;
      _error = false;
      _currentIndex = -1;
    });

    final state = GetIt.I<AudioPlayerHandler>().playbackState.value;
    _smooth.update(state.position, playing: state.playing);
    _onFrame(Duration.zero);
    if (state.playing && _ticker?.isActive == false) _ticker?.start();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && !_followPaused) _scrollToCurrent(animate: false);
    });
  }

  /// One frame: advance the karaoke clock and move to the next line when it starts.
  void _onFrame(Duration _) {
    if (!mounted) return;
    if (_starts.isEmpty) return;

    final Duration position = _smooth.position - _offset;
    _clock.value = position;

    final int index = activeLineIndex(_starts, position);
    if (index == _currentIndex) return;

    setState(() => _currentIndex = index);
    if (!_followPaused) _scrollToCurrent();
  }

  void _scrollToCurrent({bool animate = true}) {
    if (_currentIndex < 0 || _currentIndex >= _lineKeys.length) return;
    final BuildContext? lineContext = _lineKeys[_currentIndex].currentContext;
    if (lineContext == null) return;
    unawaited(Scrollable.ensureVisible(
      lineContext,
      alignment: LyricsTokens.scrollAnchor,
      duration: animate ? LyricsTokens.scrollMotion : Duration.zero,
      curve: LyricsTokens.scrollCurve,
    ));
  }

  void _resumeFollow() {
    _resumeTimer?.cancel();
    if (!mounted) return;
    setState(() => _followPaused = false);
    _onFrame(Duration.zero);
    _scrollToCurrent();
  }

  bool _onScrollNotification(ScrollNotification notification) {
    if (notification is ScrollStartNotification &&
        notification.dragDetails != null) {
      _resumeTimer?.cancel();
      if (!_followPaused) setState(() => _followPaused = true);
    } else if (notification is ScrollEndNotification && _followPaused) {
      _resumeTimer?.cancel();
      _resumeTimer = Timer(_followGrace, _resumeFollow);
    }
    return false;
  }

  void _setOffset(int milliseconds) {
    setState(() {
      settings.lyricsOffset = milliseconds;
      _offset = Duration(milliseconds: milliseconds);
    });
    unawaited(settings.save());
    _onFrame(Duration.zero);
    if (!_followPaused) _scrollToCurrent();
  }

  void _toggleVisualizer() {
    final bool on = !settings.lyricsVisualizer;
    setState(() => settings.lyricsVisualizer = on);
    unawaited(settings.save());
    if (on) {
      GetIt.I<AudioPlayerHandler>().startVisualizer();
    } else {
      GetIt.I<AudioPlayerHandler>().stopVisualizer();
    }
  }

  String _offsetLabel(int milliseconds) {
    final String sign = milliseconds < 0 ? '-' : '+';
    return '$sign${(milliseconds.abs() / 1000).toStringAsFixed(2)}s';
  }

  /// Provider and timing quality, small and quiet at the bottom of the sheet — where the
  /// reference puts the clutter, out of the header.
  String? _sourceCaption() {
    final Lyrics? current = lyrics;
    if (current == null || current.errorMessage != null) return null;
    final List<String> parts = <String>[];
    if ((current.source ?? '').isNotEmpty) parts.add(current.source!);
    if (current.syncedLyrics?.isNotEmpty == true) {
      parts.add((current.isWordSynced ? 'word-synced' : 'line-synced').i18n);
    }
    if (current.instrumental) parts.add('instrumental'.i18n);
    if (_offset != Duration.zero) parts.add(_offsetLabel(_offset.inMilliseconds));
    return parts.isEmpty ? null : parts.join(' · ');
  }

  @override
  void dispose() {
    _resumeTimer?.cancel();
    _ticker?.stop();
    _ticker?.dispose();
    _mesh.dispose();
    _clock.dispose();
    _mediaItemSub?.cancel();
    _playbackSub?.cancel();
    _controller.dispose();
    if (settings.lyricsVisualizer) {
      GetIt.I<AudioPlayerHandler>().stopVisualizer();
    }
    SystemChrome.setSystemUIOverlayStyle(SystemUiOverlayStyle(
      systemNavigationBarColor: settings.themeData.scaffoldBackgroundColor,
    ));
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF0A0609),
      body: Stack(
        children: <Widget>[
          Positioned.fill(child: _bed(context)),
          SafeArea(
            child: Column(
              children: <Widget>[
                _header(context),
                Expanded(child: _sheetArea(context)),
                if (settings.lyricsVisualizer) _visualizer(context),
                _player(context),
              ],
            ),
          ),
        ],
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Background
  // ---------------------------------------------------------------------------

  /// Blurred artwork under a slow mesh gradient. Both cross-fade on a song change; neither
  /// is recomputed per frame — the artwork is blurred once inside a RepaintBoundary and the
  /// mesh only moves its gradient centres.
  Widget _bed(BuildContext context) {
    final String? art = _art;

    return Stack(
      fit: StackFit.expand,
      children: <Widget>[
        AnimatedSwitcher(
          duration: LyricsTokens.backgroundCrossFade,
          child: RepaintBoundary(
            key: ValueKey<String?>(art),
            child: art == null
                ? const ColoredBox(color: Color(0xFF0A0609))
                : ImageFiltered(
                    imageFilter: ImageFilter.blur(
                      sigmaX: 40,
                      sigmaY: 40,
                      tileMode: TileMode.clamp,
                    ),
                    child: Image(
                      image: CachedNetworkImageProvider(art),
                      fit: BoxFit.cover,
                      errorBuilder: (BuildContext context, Object error,
                              StackTrace? stack) =>
                          const ColoredBox(color: Color(0xFF0A0609)),
                    ),
                  ),
          ),
        ),
        AnimatedSwitcher(
          duration: LyricsTokens.backgroundCrossFade,
          child: _MeshGradient(
            key: ValueKey<String>(widget.trackId),
            colors: _mood,
            animation: _mesh,
          ),
        ),
        // Flat scrim: guarantees contrast on any sleeve, bright or black.
        DecoratedBox(
          decoration: BoxDecoration(
            color: Colors.black.withValues(alpha: LyricsTokens.scrimOpacity),
          ),
        ),
        // A little more darkness at the very top and bottom, where chrome sits.
        const DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: <Color>[
                Color(0xCC000000),
                Color(0x22000000),
                Color(0x33000000),
                Color(0xE6000000),
              ],
              stops: <double>[0.0, 0.22, 0.72, 1.0],
            ),
          ),
        ),
      ],
    );
  }

  // ---------------------------------------------------------------------------
  // Header
  // ---------------------------------------------------------------------------

  Widget _header(BuildContext context) {
    const Color ink = Colors.white;
    final String? art = _coverArt;

    return Padding(
      padding: const EdgeInsets.fromLTRB(6, 2, 6, 2),
      child: Row(
        children: <Widget>[
          IconButton(
            icon: const Icon(Icons.keyboard_arrow_down, size: 28),
            color: ink,
            tooltip: 'Close'.i18n,
            onPressed: () => Navigator.of(context).maybePop(),
          ),
          if (art != null)
            ClipRRect(
              borderRadius: BorderRadius.circular(10),
              child: SizedBox(
                width: 44,
                height: 44,
                child: Image(
                  image: CachedNetworkImageProvider(art),
                  fit: BoxFit.cover,
                  errorBuilder:
                      (BuildContext context, Object error, StackTrace? stack) =>
                          const ColoredBox(color: Color(0xFF2A2230)),
                ),
              ),
            ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                Text(
                  _title ?? '',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: ink,
                    fontSize: 17,
                    fontWeight: FontWeight.w600,
                    height: 1.2,
                  ),
                ),
                if ((_artist ?? '').isNotEmpty)
                  Text(
                    _artist!,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: ink.withValues(alpha: 0.6),
                      fontSize: 13,
                      height: 1.3,
                    ),
                  ),
              ],
            ),
          ),
          // Timing nudge. The reference's translate slot: translation is not ported yet, so
          // this holds the control that exists and does something.
          _syncMenu(context),
          IconButton(
            icon: const Icon(Icons.graphic_eq, size: 24),
            color: settings.lyricsVisualizer
                ? Theme.of(context).colorScheme.primary
                : ink,
            tooltip: 'Visualizer'.i18n,
            onPressed: _toggleVisualizer,
          ),
        ],
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Sheet
  // ---------------------------------------------------------------------------

  Widget _sheetArea(BuildContext context) {
    final double base = _fontSize(context);
    final List<SynchronizedLyric> lines =
        lyrics?.syncedLyrics ?? const <SynchronizedLyric>[];
    final String? caption = _sourceCaption();

    return Stack(
      children: <Widget>[
        Positioned.fill(
          child: lyricsFadeMask(
            child: NotificationListener<ScrollNotification>(
              onNotification: _onScrollNotification,
              child: ListView(
                controller: _controller,
                // Every line is built: auto-scroll needs each key to have a live context.
                cacheExtent: double.infinity,
                padding: const EdgeInsets.symmetric(
                  horizontal: LyricsTokens.padding,
                  vertical: 8,
                ),
                children: <Widget>[
                  if (_error) const ErrorScreen(),
                  if (_loading)
                    const Padding(
                      padding: EdgeInsets.all(16),
                      child: Center(child: CircularProgressIndicator()),
                    ),
                  if (lines.isNotEmpty)
                    for (var i = 0; i < lines.length; i++) ...<Widget>[
                      _line(context, i, lines[i], base),
                      if (_breaks.contains(i)) _dots(i),
                    ],
                  if (!_loading && !_error && lines.isEmpty)
                    _plain(context, base),
                  if (lines.isNotEmpty)
                    SizedBox(height: MediaQuery.sizeOf(context).height * 0.3),
                ],
              ),
            ),
          ),
        ),
        if (_followPaused && _currentIndex >= 0)
          Positioned(
            top: 4,
            left: 0,
            right: 0,
            child: Center(
              child: ActionChip(
                avatar: const Icon(Icons.sync, size: 16),
                label: Text('Back to the song'.i18n),
                visualDensity: VisualDensity.compact,
                onPressed: _resumeFollow,
              ),
            ),
          ),
        if (caption != null)
          Positioned(
            left: 0,
            right: 0,
            bottom: 2,
            child: IgnorePointer(
              child: Center(
                child: Text(
                  caption,
                  style: TextStyle(
                    fontSize: 11,
                    color: Colors.white.withValues(alpha: 0.35),
                    letterSpacing: 0.3,
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }

  /// Base size for the sheet, before the active line's 1.4x. Respects the user's text size
  /// setting and the system scale, with a ceiling so a long line cannot push itself off
  /// screen.
  double _fontSize(BuildContext context) {
    final double width = MediaQuery.sizeOf(context).width;
    final double system =
        MediaQuery.textScalerOf(context).scale(1.0).clamp(1.0, 1.3).toDouble();
    final double base = (width * 0.052).clamp(17.0, 24.0).toDouble();
    return base * system * settings.lyricsTextScale.clamp(0.8, 1.3).toDouble();
  }

  Widget _line(
    BuildContext context,
    int index,
    SynchronizedLyric lyric,
    double base,
  ) {
    final bool active = index == _currentIndex;
    final int distance = _currentIndex < 0 ? -1 : (index - _currentIndex).abs();
    final Duration? start = lyric.offset;
    final Duration? end = (start != null && lyric.duration != null)
        ? start + lyric.duration!
        : null;

    return Align(
      alignment: AlignmentDirectional.centerStart,
      child: ConstrainedBox(
        // A generous measure, but not a full-width one: long lines wrap at a readable
        // length on tablets and in landscape.
        constraints: const BoxConstraints(maxWidth: 760),
        child: KeyedSubtree(
          key: _lineKeys[index],
          child: LyricsLineView(
            text: lyric.text ?? '',
            words: lyric.words ?? const <LyricsWord>[],
            background: lyric.background,
            active: active,
            distance: distance,
            fontSize: base,
            align: settings.lyricsAlign,
            blurInactive: settings.lyricsBlurInactive,
            clock: _clock,
            lineStart: start,
            lineEnd: end,
            onTap: start == null
                ? null
                : () {
                    unawaited(HapticFeedback.selectionClick());
                    unawaited(GetIt.I<AudioPlayerHandler>().seek(start + _offset));
                  },
          ),
        ),
      ),
    );
  }

  /// Unsynced sheet, or the "nothing here" message.
  Widget _plain(BuildContext context, double base) {
    final String? plain = lyrics?.unsyncedLyrics;
    if (plain == null || plain.trim().isEmpty) {
      return Padding(
        padding: const EdgeInsets.only(top: 48),
        child: Text(
          'No lyrics for this track'.i18n,
          textAlign: TextAlign.start,
          style: TextStyle(
            fontSize: base,
            height: 1.4,
            fontWeight: FontWeight.w600,
            color: Colors.white.withValues(alpha: 0.7),
          ),
        ),
      );
    }

    return SelectableText(
      plain,
      textAlign: settings.lyricsAlign == 'center'
          ? TextAlign.center
          : TextAlign.start,
      style: TextStyle(
        fontSize: base,
        height: 1.6,
        fontWeight: FontWeight.w600,
        color: Colors.white.withValues(alpha: 0.92),
      ),
    );
  }

  /// Three dots for an instrumental break, gently breathing.
  Widget _dots(int afterIndex) {
    final int distance =
        _currentIndex < 0 ? -1 : (afterIndex - _currentIndex).abs();
    return _BreathingDots(opacity: lineOpacity(distance));
  }

  Widget _visualizer(BuildContext context) {
    return SizedBox(
      height: 44,
      child: StreamBuilder(
        stream: GetIt.I<AudioPlayerHandler>().visualizerStream,
        builder: (BuildContext context, AsyncSnapshot snapshot) {
          final List<double> data = snapshot.data ?? <double>[];
          if (data.isEmpty) return const SizedBox.shrink();
          final double width =
              (MediaQuery.sizeOf(context).width / data.length) - 0.25;
          return Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: List.generate(
              data.length,
              (i) => AnimatedContainer(
                duration: const Duration(milliseconds: 130),
                color: Theme.of(context)
                    .colorScheme
                    .primary
                    .withValues(alpha: 0.55),
                height: (data[i] * 44).clamp(1.0, 44.0).toDouble(),
                width: width,
              ),
            ),
          );
        },
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Floating player
  // ---------------------------------------------------------------------------

  Widget _player(BuildContext context) {
    final AudioPlayerHandler handler = GetIt.I<AudioPlayerHandler>();
    final Color accent = Theme.of(context).colorScheme.primary;

    return StreamBuilder<PlaybackState>(
      stream: handler.playbackState,
      initialData: handler.playbackState.value,
      builder: (BuildContext context, AsyncSnapshot<PlaybackState> snapshot) {
        final PlaybackState? state = snapshot.data;
        final Duration position = state?.position ?? Duration.zero;
        final Duration total = handler.mediaItem.value?.duration ?? Duration.zero;
        final bool playing = state?.playing ?? false;
        final double fraction = total.inMilliseconds <= 0
            ? 0
            : (position.inMilliseconds / total.inMilliseconds)
                .clamp(0.0, 1.0)
                .toDouble();

        return Padding(
          padding: const EdgeInsets.fromLTRB(
            LyricsTokens.padding,
            4,
            LyricsTokens.padding,
            10,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              _progress(context, fraction, total, accent),
              const SizedBox(height: 2),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  _time(position),
                  _time(total),
                ],
              ),
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: <Widget>[
                  IconButton(
                    iconSize: 30,
                    color: accent,
                    tooltip: 'Previous'.i18n,
                    icon: const Icon(Icons.skip_previous_rounded),
                    onPressed: () => unawaited(handler.skipToPrevious()),
                  ),
                  const SizedBox(width: 18),
                  IconButton(
                    iconSize: 48,
                    color: accent,
                    tooltip: playing ? 'Pause'.i18n : 'Play'.i18n,
                    icon: Icon(
                      playing ? Icons.pause_rounded : Icons.play_arrow_rounded,
                    ),
                    onPressed: () => unawaited(playing ? handler.pause() : handler.play()),
                  ),
                  const SizedBox(width: 18),
                  IconButton(
                    iconSize: 30,
                    color: accent,
                    tooltip: 'Next'.i18n,
                    icon: const Icon(Icons.skip_next_rounded),
                    onPressed: () => unawaited(handler.skipToNext()),
                  ),
                ],
              ),
            ],
          ),
        );
      },
    );
  }

  /// Thin progress bar, tap anywhere on it to seek.
  Widget _progress(
    BuildContext context,
    double fraction,
    Duration total,
    Color accent,
  ) {
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        void seekTo(double dx) {
          if (total.inMilliseconds <= 0 || constraints.maxWidth <= 0) return;
          final double ratio =
              (dx / constraints.maxWidth).clamp(0.0, 1.0).toDouble();
          unawaited(GetIt.I<AudioPlayerHandler>().seek(Duration(
            milliseconds: (total.inMilliseconds * ratio).round(),
          )));
        }

        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapDown: (TapDownDetails details) =>
              seekTo(details.localPosition.dx),
          onHorizontalDragUpdate: (DragUpdateDetails details) =>
              seekTo(details.localPosition.dx),
          child: SizedBox(
            height: 24,
            child: Center(
              child: ClipRRect(
                borderRadius: BorderRadius.circular(2),
                child: LinearProgressIndicator(
                  value: fraction,
                  minHeight: 2.5,
                  backgroundColor: Colors.white.withValues(alpha: 0.25),
                  valueColor: AlwaysStoppedAnimation<Color>(accent),
                ),
              ),
            ),
          ),
        );
      },
    );
  }

  Widget _time(Duration value) => Text(
        _format(value),
        style: TextStyle(
          fontSize: 11,
          color: Colors.white.withValues(alpha: 0.6),
          fontFeatures: const <FontFeature>[FontFeature.tabularFigures()],
        ),
      );

  static String _format(Duration value) {
    final int minutes = value.inMinutes;
    final String seconds = (value.inSeconds % 60).toString().padLeft(2, '0');
    return '$minutes:$seconds';
  }

  // ---------------------------------------------------------------------------
  // Timing menu
  // ---------------------------------------------------------------------------

  Widget _syncMenu(BuildContext context) {
    return PopupMenuButton<int>(
      icon: const Icon(Icons.sync, size: 24),
      color: const Color(0xFF1B1520),
      tooltip: 'Lyric timing'.i18n,
      initialValue: settings.lyricsOffset,
      onSelected: _setOffset,
      itemBuilder: (BuildContext context) => <PopupMenuEntry<int>>[
        const PopupMenuItem<int>(
          enabled: false,
          height: 36,
          child: Text(
            'Lyrics timing',
            style: TextStyle(fontSize: 12, color: Colors.white70),
          ),
        ),
        for (final int ms in const <int>[-500, -250, 0, 250, 500])
          CheckedPopupMenuItem<int>(
            value: ms,
            checked: settings.lyricsOffset == ms,
            child: Text(
              ms == 0 ? 'Reset timing'.i18n : _offsetLabel(ms),
              style: const TextStyle(color: Colors.white),
            ),
          ),
      ],
    );
  }
}

/// Three dim dots for an instrumental break, breathing on a long slow cycle.
class _BreathingDots extends StatefulWidget {
  const _BreathingDots({required this.opacity});

  final double opacity;

  @override
  _BreathingDotsState createState() => _BreathingDotsState();
}

class _BreathingDotsState extends State<_BreathingDots>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 2600),
  )..repeat(reverse: true);

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: AnimatedBuilder(
        animation: _controller,
        builder: (BuildContext context, Widget? _) {
          return Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: <Widget>[
              for (var i = 0; i < 3; i++) ...<Widget>[
                if (i > 0) const SizedBox(width: 8),
                Opacity(
                  opacity: widget.opacity,
                  child: Container(
                    width: 6,
                    height: 6,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      color: Colors.white.withValues(
                        // Each dot lags the one before it by a third of the cycle.
                        alpha: 0.35 +
                            0.35 *
                                math.sin(
                                  (_controller.value * 2 * math.pi) -
                                      i * 0.9,
                                ).abs(),
                      ),
                    ),
                  ),
                ),
              ],
            ],
          );
        },
      ),
    );
  }
}

/// A very slow mesh: three radial washes drifting against each other. The centres stay in
/// the upper two thirds, so nothing bright ever sits behind the sheet or the controls.
class _MeshGradient extends AnimatedWidget {
  const _MeshGradient({
    super.key,
    required this.colors,
    required Animation<double> animation,
  }) : super(listenable: animation);

  final List<Color> colors;

  @override
  Widget build(BuildContext context) {
    final double t = (listenable as Animation<double>).value;
    final double angle = t * 2 * math.pi;

    Color at(int index) =>
        colors[index % colors.length];

    return RepaintBoundary(
      child: Stack(
        fit: StackFit.expand,
        children: <Widget>[
          DecoratedBox(
            decoration: BoxDecoration(
              gradient: RadialGradient(
                center: Alignment(
                  math.sin(angle) * 0.55,
                  -0.75 + math.cos(angle) * 0.2,
                ),
                radius: 1.2,
                colors: <Color>[
                  at(0).withValues(alpha: 0.55),
                  Colors.transparent,
                ],
              ),
            ),
          ),
          DecoratedBox(
            decoration: BoxDecoration(
              gradient: RadialGradient(
                center: Alignment(
                  math.cos(angle) * 0.7,
                  -0.35 + math.sin(angle * 0.7) * 0.15,
                ),
                radius: 1.0,
                colors: <Color>[
                  at(1).withValues(alpha: 0.42),
                  Colors.transparent,
                ],
              ),
            ),
          ),
          DecoratedBox(
            decoration: BoxDecoration(
              gradient: RadialGradient(
                center: Alignment(
                  math.sin(angle * 0.5 + 2) * 0.8,
                  -0.1 + math.cos(angle * 0.5) * 0.1,
                ),
                radius: 0.9,
                colors: <Color>[
                  at(2).withValues(alpha: 0.30),
                  Colors.transparent,
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
