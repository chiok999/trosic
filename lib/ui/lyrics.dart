import 'dart:async';
import 'dart:ui' show FontFeature;

import 'package:audio_service/audio_service.dart';
import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:get_it/get_it.dart';
import 'package:logging/logging.dart';

import '../api/definitions.dart';
import '../lyrics/cover_palette.dart';
import '../lyrics/karaoke.dart';
import '../lyrics/models.dart';
import '../lyrics/selection.dart';
import '../lyrics/service.dart';
import '../service/audio_service.dart';
import '../settings.dart';
import '../translations.i18n.dart';
import 'error.dart';
import 'lyrics_share.dart';
import 'lyrics_style.dart';

/// The full-screen lyrics view.
///
/// The artwork is never shown: it is sampled for one colour, which picks one of nine fixed
/// gradients. On that, the sheet does the work — the active line is scaled, white and
/// glowing, its neighbours dim and slightly blurred, syllables brighten as they are sung —
/// and the player floats at the bottom without a box around it.
///
/// Long-pressing lyric lines selects up to four of them for a share card; the selection is
/// temporary and is cleared on every exit from that flow.
class LyricsScreen extends StatefulWidget {
  final Lyrics? lyrics;
  final String trackId;

  const LyricsScreen({this.lyrics, required this.trackId, super.key});

  @override
  _LyricsScreenState createState() => _LyricsScreenState();
}

class _LyricsScreenState extends State<LyricsScreen>
    with TickerProviderStateMixin {
  Lyrics? lyrics;
  bool _loading = true;
  bool _error = false;
  int _currentIndex = -1;

  bool _followPaused = false;
  Timer? _resumeTimer;

  Duration _offset = Duration.zero;
  List<Duration> _starts = const <Duration>[];
  List<Duration?> _ends = const <Duration?>[];
  Set<int> _gapDots = const <int>{};

  String? _art;
  String? _title;
  String? _artist;

  LyricsPreset _preset = kSlate;
  final Map<String, LyricsPreset> _presetBySong = <String, LyricsPreset>{};
  int _presetRequest = 0;

  final LyricsSelection _selection = LyricsSelection();
  final SmoothPosition _smooth = SmoothPosition();
  final ValueNotifier<Duration> _clock = ValueNotifier<Duration>(Duration.zero);
  Ticker? _ticker;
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
    _selection.addListener(_onSelectionChanged);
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
        // (c) the song changed: whatever was selected belongs to the old one.
        _selection.clearForSongChange();
        Navigator.of(context).pop();
      } else {
        setState(_readTrack);
      }
    });
  }

  void _onSelectionChanged() {
    if (mounted) setState(() {});
  }

  /// Cover, title and artist come from the playing media item: no request, no delay.
  void _readTrack() {
    final MediaItem? item = GetIt.I<AudioPlayerHandler>().mediaItem.value;
    final String full = item?.artUri?.toString() ?? '';
    final String thumb = item?.extras?['thumb']?.toString() ?? '';
    _art = full.isNotEmpty ? full : (thumb.isNotEmpty ? thumb : null);
    _title = item?.title;
    _artist = item?.artist;

    final LyricsPreset? cached =
        _presetBySong[widget.trackId] ?? coverPaletteService.cached(_art);
    if (cached != null) {
      _preset = cached;
      return;
    }
    // Slate while the extraction runs: the screen never waits for a colour, and it never
    // shows the artwork as a stand-in.
    _preset = kSlate;
    final int request = ++_presetRequest;
    unawaited(coverPaletteService.forCover(_art).then((LyricsPreset preset) {
      // A stale extraction (the user skipped on) must not repaint the screen.
      if (!mounted || request != _presetRequest) return;
      _presetBySong[widget.trackId] = preset;
      setState(() => _preset = preset);
    }));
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
    _gapDots = instrumentalBreaks(_starts, _ends);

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
      duration: animate
          ? motionOf(context, LyricsTokens.scrollMotion)
          : Duration.zero,
      curve: LyricsTokens.curve,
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
      // The four seconds run from the last touch, not from the start of the gesture.
      _resumeTimer?.cancel();
      _resumeTimer = Timer(LyricsTokens.pauseTimeout, _resumeFollow);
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

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(
        content: Text(message),
        duration: const Duration(seconds: 2),
      ));
  }

  void _onLineTap(SynchronizedLyric lyric) {
    final Duration? start = lyric.offset;
    if (start == null) return;
    // (d) a tap seeks: it also ends the selection.
    _selection.clearForSeek();
    unawaited(HapticFeedback.selectionClick());
    unawaited(GetIt.I<AudioPlayerHandler>().seek(start + _offset));
  }

  void _onLineLongPress(int index) {
    if (!_selection.contains(index) && _selection.isFull) {
      _toast('Select up to 4 lines.');
      return;
    }
    unawaited(HapticFeedback.lightImpact());
    _selection.toggle(index, lyrics?.syncedLyrics?[index].text ?? '');
  }

  Future<void> _openShare() async {
    unawaited(HapticFeedback.selectionClick());
    final ShareOutcome? outcome = await showLyricsShareSheet(
      context,
      selection: _selection,
      preset: _preset,
      title: _title ?? '',
      artist: _artist ?? '',
      onToast: _toast,
      coverUrl: _art,
    );
    if (!mounted) return;
    // (a) the sheet closed, however it closed.
    _selection.clearForClosedSheet();
    if (outcome != null) {
      // (b) it was copied or exported.
      _selection.clearForShared();
    }
  }

  String _offsetLabel(int milliseconds) {
    final String sign = milliseconds < 0 ? '-' : '+';
    return '$sign${(milliseconds.abs() / 1000).toStringAsFixed(2)}s';
  }

  /// Provider and timing quality, small and quiet under the sheet.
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
    _clock.dispose();
    _selection.removeListener(_onSelectionChanged);
    _selection.dispose();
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
      // The preset owns the background; this is only what shows for a frame before it.
      backgroundColor: kSlate.top,
      body: Stack(
        children: <Widget>[
          Positioned.fill(child: _background(context)),
          SafeArea(
            // max(14, status inset) at the top, max(22, nav inset) at the bottom.
            minimum: const EdgeInsets.only(top: 14, bottom: 22),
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
  // Background: one flat preset, one scrim, one vignette. No artwork, no edges.
  // ---------------------------------------------------------------------------

  Widget _background(BuildContext context) {
    return AnimatedSwitcher(
      duration: motionOf(context, LyricsTokens.backgroundCrossFade),
      switchInCurve: Curves.easeInOut,
      switchOutCurve: Curves.easeInOut,
      child: SizedBox.expand(
        key: ValueKey<String>(_preset.key),
        child: DecoratedBox(
          decoration: BoxDecoration(gradient: _preset.gradient),
          child: const DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topCenter,
                end: Alignment.bottomCenter,
                colors: <Color>[
                  Color(0x47000000),
                  Color(0x73000000),
                  Color(0xAD000000),
                ],
                stops: <double>[0.0, 0.5, 1.0],
              ),
            ),
            child: DecoratedBox(
              decoration: BoxDecoration(
                gradient: RadialGradient(
                  radius: 1.0,
                  colors: <Color>[Colors.transparent, Color(0x6B000000)],
                  stops: <double>[0.45, 1.0],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Header
  // ---------------------------------------------------------------------------

  Widget _header(BuildContext context) {
    final String? art = _art;

    return Padding(
      padding: const EdgeInsets.fromLTRB(4, 0, 4, 4),
      child: Row(
          children: <Widget>[
            IconButton(
              icon: const Icon(Icons.keyboard_arrow_down, size: 26),
              color: Colors.white,
              padding: EdgeInsets.zero,
              constraints:
                  const BoxConstraints.tightFor(width: 44, height: 44),
              tooltip: 'Close'.i18n,
              onPressed: () => Navigator.of(context).maybePop(),
            ),
            if (art != null) ...<Widget>[
              ClipRRect(
                borderRadius:
                    BorderRadius.circular(LyricsTokens.coverRadius),
                child: SizedBox(
                  width: LyricsTokens.thumbSize,
                  height: LyricsTokens.thumbSize,
                  child: Image(
                    image: CachedNetworkImageProvider(art),
                    fit: BoxFit.cover,
                    errorBuilder: (BuildContext context, Object error,
                            StackTrace? stack) =>
                        ColoredBox(color: _preset.top),
                  ),
                ),
              ),
              const SizedBox(width: 12),
            ],
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisAlignment: MainAxisAlignment.center,
                children: <Widget>[
                  Text(
                    _title ?? '',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      color: Colors.white,
                      fontSize: 15,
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
                        color: Colors.white.withValues(alpha: 0.55),
                        fontSize: 13,
                        fontWeight: FontWeight.w500,
                        height: 1.3,
                      ),
                    ),
                ],
              ),
            ),
            // Timing nudge: the one feature the demo does not show that must survive.
            _syncMenu(context),
            IconButton(
              icon: const Icon(Icons.ios_share, size: 22),
              color: Colors.white,
              padding: EdgeInsets.zero,
              constraints:
                  const BoxConstraints.tightFor(width: 44, height: 44),
              tooltip: 'Share lyrics'.i18n,
              onPressed: _openShare,
            ),
        ],
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Sheet
  // ---------------------------------------------------------------------------

  Widget _sheetArea(BuildContext context) {
    final double width = MediaQuery.sizeOf(context).width;
    final double available = width - LyricsTokens.padH * 2;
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
                  horizontal: LyricsTokens.padH,
                  vertical: 4,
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
                      _line(context, i, lines[i], available),
                      if (_gapDots.contains(i)) const LyricsGapDots(),
                    ],
                  if (!_loading && !_error && lines.isEmpty)
                    _plain(context),
                  if (lines.isNotEmpty)
                    SizedBox(height: MediaQuery.sizeOf(context).height * 0.32),
                ],
              ),
            ),
          ),
        ),
        if (_followPaused && _currentIndex >= 0)
          Positioned(
            // 14 dp below the header.
            top: 14,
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
            bottom: 0,
            child: IgnorePointer(
              child: Center(
                child: Text(
                  caption,
                  style: TextStyle(
                    fontSize: 11,
                    color: Colors.white.withValues(alpha: 0.32),
                    letterSpacing: 0.3,
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }

  Widget _line(
    BuildContext context,
    int index,
    SynchronizedLyric lyric,
    double available,
  ) {
    final Duration? start = lyric.offset;
    final Duration? end = (start != null && lyric.duration != null)
        ? start + lyric.duration!
        : null;

    return KeyedSubtree(
      key: _lineKeys[index],
      child: LyricsLineView(
        text: lyric.text ?? '',
        availableWidth: available,
        active: index == _currentIndex,
        distance: _currentIndex < 0 ? -1 : (index - _currentIndex).abs(),
        words: lyric.words ?? const <LyricsWord>[],
        backing: lyric.background,
        selected: _selection.contains(index),
        clock: _clock,
        lineStart: start,
        lineEnd: end,
        onTap: () => _onLineTap(lyric),
        onLongPress: () => _onLineLongPress(index),
      ),
    );
  }

  /// Unsynced lyrics — or the "nothing here" message. Static, no highlight, no scrolling.
  Widget _plain(BuildContext context) {
    final String? plain = lyrics?.unsyncedLyrics;
    if (plain == null || plain.trim().isEmpty) {
      return Padding(
        padding: const EdgeInsets.only(top: 40),
        child: Text(
          'No lyrics for this track'.i18n,
          style: TextStyle(
            fontSize: 20,
            height: 1.4,
            fontWeight: FontWeight.w700,
            color: Colors.white.withValues(alpha: 0.7),
          ),
        ),
      );
    }

    return SelectableText(
      plain,
      textAlign: TextAlign.start,
      style: TextStyle(
        fontSize: LyricsTokens.baseFontSize,
        height: 1.55,
        fontWeight: FontWeight.w600,
        color: Colors.white.withValues(alpha: 0.88),
      ),
    );
  }

  Widget _visualizer(BuildContext context) {
    return SizedBox(
      height: 40,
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
                color: kLyricsAccent.withValues(alpha: 0.5),
                height: (data[i] * 40).clamp(1.0, 40.0).toDouble(),
                width: width,
              ),
            ),
          );
        },
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Player: floating, no box
  // ---------------------------------------------------------------------------

  Widget _player(BuildContext context) {
    final AudioPlayerHandler handler = GetIt.I<AudioPlayerHandler>();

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
            LyricsTokens.padH,
            4,
            LyricsTokens.padH,
            0,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              _scrubber(context, fraction, total),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 2),
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: <Widget>[
                    _time(position),
                    _time(total),
                  ],
                ),
              ),
              const SizedBox(height: 4),
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: <Widget>[
                  SizedBox(
                    width: 48,
                    height: 48,
                    child: IconButton(
                      iconSize: 26,
                      color: kLyricsAccent,
                      tooltip: 'Previous'.i18n,
                      icon: const Icon(Icons.skip_previous_rounded),
                      // Skips songs, per the app's own behaviour: restarts the current
                      // track if it has played for more than a few seconds, otherwise goes
                      // back one.
                      onPressed: () => unawaited(handler.skipToPrevious()),
                    ),
                  ),
                  const SizedBox(width: 12),
                  SizedBox(
                    width: 60,
                    height: 60,
                    child: IconButton(
                      iconSize: 40,
                      color: kLyricsAccent,
                      tooltip: playing ? 'Pause'.i18n : 'Play'.i18n,
                      icon: Icon(
                        playing ? Icons.pause_rounded : Icons.play_arrow_rounded,
                      ),
                      onPressed: () =>
                          unawaited(playing ? handler.pause() : handler.play()),
                    ),
                  ),
                  const SizedBox(width: 12),
                  SizedBox(
                    width: 48,
                    height: 48,
                    child: IconButton(
                      iconSize: 26,
                      color: kLyricsAccent,
                      tooltip: 'Next'.i18n,
                      icon: const Icon(Icons.skip_next_rounded),
                      onPressed: () => unawaited(handler.skipToNext()),
                    ),
                  ),
                ],
              ),
            ],
          ),
        );
      },
    );
  }

  /// 3 dp track, accent fill, 12 dp thumb, 44 dp touch target, tap and drag to seek.
  Widget _scrubber(BuildContext context, double fraction, Duration total) {
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final double width = constraints.maxWidth;

        void seekTo(double dx) {
          if (total.inMilliseconds <= 0 || width <= 0) return;
          final double ratio = (dx / width).clamp(0.0, 1.0).toDouble();
          unawaited(GetIt.I<AudioPlayerHandler>().seek(Duration(
            milliseconds: (total.inMilliseconds * ratio).round(),
          )));
        }

        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapDown: (TapDownDetails d) => seekTo(d.localPosition.dx),
          onHorizontalDragUpdate: (DragUpdateDetails d) =>
              seekTo(d.localPosition.dx),
          child: SizedBox(
            height: LyricsTokens.minTouch,
            child: Stack(
              children: <Widget>[
                Positioned(
                  left: 0,
                  right: 0,
                  top: 20.5,
                  child: Container(
                    height: 3,
                    decoration: BoxDecoration(
                      color: Colors.white.withValues(alpha: 0.25),
                      borderRadius: BorderRadius.circular(2),
                    ),
                  ),
                ),
                Positioned(
                  left: 0,
                  top: 20.5,
                  width: width * fraction,
                  child: Container(
                    height: 3,
                    decoration: BoxDecoration(
                      color: kLyricsAccent,
                      borderRadius: BorderRadius.circular(2),
                    ),
                  ),
                ),
                Positioned(
                  left: (width * fraction - 6).clamp(0.0, width - 12).toDouble(),
                  top: 16,
                  child: Container(
                    width: 12,
                    height: 12,
                    decoration: const BoxDecoration(
                      shape: BoxShape.circle,
                      color: kLyricsAccent,
                    ),
                  ),
                ),
              ],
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
  // Timing menu (kept: the demo does not show it, but it is a working feature)
  // ---------------------------------------------------------------------------

  Widget _syncMenu(BuildContext context) {
    return PopupMenuButton<int>(
      icon: const Icon(Icons.sync, size: 22),
      color: const Color(0xFF1B1D22),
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
