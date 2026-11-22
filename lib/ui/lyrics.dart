import 'dart:async';
import 'dart:ui' show ImageFilter;

import 'package:audio_service/audio_service.dart';
import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:get_it/get_it.dart';
import 'package:logging/logging.dart';

import '../api/definitions.dart';
import '../lyrics/karaoke.dart';
import '../lyrics/service.dart';
import '../service/audio_service.dart';
import '../settings.dart';
import '../translations.i18n.dart';
import '../ui/cached_image.dart';
import '../ui/error.dart';

/// The lyrics screen.
///
/// Karaoke-shaped, on a bed of the track's own artwork — the album sleeve, blurred past
/// recognition, darkened, and washed with the theme's accent. The line being sung is white
/// and bold, its neighbours fade with distance, and when the provider handed over word
/// timing (Apple Music TTML, KuGou KRC, NetEase YRC, enhanced LRC) each syllable brightens
/// as it is sung. Long instrumental breaks get three notes instead of an empty hole.
///
/// Wide screens get the two-pane arrangement: sleeve and title on the left, the sheet
/// scrolling on the right.
class LyricsScreen extends StatefulWidget {
  final Lyrics? lyrics;
  final String trackId;

  const LyricsScreen({this.lyrics, required this.trackId, super.key});

  @override
  _LyricsScreenState createState() => _LyricsScreenState();
}

class _LyricsScreenState extends State<LyricsScreen>
    with SingleTickerProviderStateMixin {
  /// Where the active line sits in the viewport. Everything scrolling-related in this
  /// screen is tuned around these four values and they are not to be changed casually.
  static const double _scrollAlignment = 0.43;
  static const Duration _scrollDuration = Duration(milliseconds: 300);
  static const Curve _scrollCurve = Curves.easeOutCubic;

  static const double _maxLineWidth = 680;
  static const double _minLineHeight = 72;

  /// How long the sheet stays put after the user scrolls before it snaps back.
  static const Duration _followGrace = Duration(seconds: 4);

  String appBarTitle = 'Lyrics'.i18n;
  Lyrics? lyrics;
  bool _loading = true;
  bool _error = false;
  int _currentIndex = -1;

  /// The user scrolled away: stop chasing the song until they ask for it back.
  bool _followPaused = false;
  Timer? _resumeTimer;

  Duration _offset = Duration.zero;
  List<Duration> _starts = const <Duration>[];
  List<Duration?> _ends = const <Duration?>[];
  Set<int> _breaks = const <int>{};
  /// Small sleeve URL for the bed (cheap to blur), full-size one for the cover pane.
  String? _art;
  String? _coverArt;
  String? _title;
  String? _artist;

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
    _load();

    // Enable visualizer.
    if (settings.lyricsVisualizer) {
      GetIt.I<AudioPlayerHandler>().startVisualizer();
    }

    // Keep the karaoke clock fed from the player. The position in `playbackState` only
    // changes a few times a second, so it anchors a projection that runs at frame rate.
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

    // Track change = exit lyrics.
    _mediaItemSub = GetIt.I<AudioPlayerHandler>().mediaItem.listen((event) {
      if (!mounted || event == null) return;
      if (event.id != widget.trackId) {
        Navigator.of(context).pop();
      } else {
        setState(_readTrack);
      }
    });
  }

  /// Cover, title and artist for the bed and the wide layout. They come from the playing
  /// media item, so they are already in memory — no request, no delay.
  void _readTrack() {
    final MediaItem? item = GetIt.I<AudioPlayerHandler>().mediaItem.value;
    final String full = item?.artUri?.toString() ?? '';
    final String thumb = item?.extras?['thumb']?.toString() ?? '';
    _art = thumb.isNotEmpty ? thumb : (full.isNotEmpty ? full : null);
    _coverArt = full.isNotEmpty ? full : _art;
    _title = item?.title;
    _artist = item?.artist;
  }

  Future<void> _load() async {
    try {
      // Deezer is one provider among several now: the service consults every enabled
      // source in parallel, ranks the sheets (synced beats plain, wrong recordings are
      // dropped) and caches the winner. `widget.lyrics` is only a fallback for the error
      // message when nothing at all turns up.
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
    final screenTitle = loadedLyrics.isUnsynced()
        ? 'Unsynchronized lyrics'.i18n
        : 'Lyrics'.i18n;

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
      appBarTitle = screenTitle;
      lyrics = loadedLyrics;
      _loading = false;
      _error = false;
      _currentIndex = -1;
    });

    // Light the sheet up straight away when the song is already part way through, instead
    // of waiting for the first line change.
    final state = GetIt.I<AudioPlayerHandler>().playbackState.value;
    _smooth.update(state.position, playing: state.playing);
    _onFrame(Duration.zero);
    if (state.playing && _ticker?.isActive == false) _ticker?.start();
    // The sheet is built on the next frame; only then can it be scrolled to the line that
    // is already playing.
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
      alignment: _scrollAlignment,
      duration: animate ? _scrollDuration : Duration.zero,
      curve: _scrollCurve,
    ));
  }

  /// Hand the sheet back to the song after the user has been reading elsewhere.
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
      // Reading the line the user stopped on for a moment beats yanking the sheet back
      // the instant their finger lifts.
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

  String _offsetLabel(int milliseconds) {
    final String sign = milliseconds < 0 ? '-' : '+';
    return '$sign${(milliseconds.abs() / 1000).toStringAsFixed(2)}s';
  }

  /// Provider + how fine the timing is, under the sheet. It is the honest answer to "why
  /// does this song highlight word by word and that one only line by line".
  String? _caption() {
    final Lyrics? current = lyrics;
    if (current == null || current.errorMessage != null) return null;

    final List<String> parts = <String>[];
    if ((current.source ?? '').isNotEmpty) parts.add(current.source!);
    if (current.syncedLyrics?.isNotEmpty == true) {
      parts.add((current.isWordSynced ? 'word-synced' : 'line-synced').i18n);
    }
    if (current.instrumental) parts.add('instrumental'.i18n);
    if (_offset != Duration.zero) parts.add(_offsetLabel(_offset.inMilliseconds));
    if (parts.isEmpty) return null;
    return parts.join(' · ');
  }

  @override
  void dispose() {
    _resumeTimer?.cancel();
    _ticker?.stop();
    _ticker?.dispose();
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
    final Color ink = Theme.of(context).colorScheme.onSurface;
    final String? caption = _caption();
    final bool wide = _isWide(context);

    return Scaffold(
      extendBodyBehindAppBar: true,
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        foregroundColor: ink,
        // The bed is always dark, so the status bar icons are always light.
        systemOverlayStyle: SystemUiOverlayStyle.light,
        title: Text(
          appBarTitle,
          style: const TextStyle(fontWeight: FontWeight.w900),
        ),
        actions: [_syncMenu(context)],
      ),
      body: Stack(
        children: [
          Positioned.fill(child: _bed(context)),
          Positioned.fill(
            child: Padding(
              // The app bar floats over the artwork.
              padding: EdgeInsets.only(
                top: MediaQuery.paddingOf(context).top + kToolbarHeight,
              ),
              child: wide
                  ? Row(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Expanded(flex: 5, child: _coverPane(context)),
                        Expanded(flex: 6, child: _sheet(context)),
                      ],
                    )
                  : _sheet(context),
            ),
          ),
          if (settings.lyricsVisualizer)
            Positioned(
              left: 0,
              right: 0,
              bottom: 0,
              child: _visualizer(context),
            ),
          if (_followPaused && _currentIndex >= 0)
            Positioned(
              top: MediaQuery.paddingOf(context).top + kToolbarHeight + 4,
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
              bottom: settings.lyricsVisualizer ? 104 : 10,
              child: IgnorePointer(
                child: Center(
                  child: Text(
                    caption,
                    style: Theme.of(context).textTheme.labelSmall?.copyWith(
                          color: ink.withValues(alpha: 0.45),
                          letterSpacing: 0.3,
                        ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }

  /// Two panes only when there is genuinely room for them: landscape phones and tablets.
  /// In portrait the sheet gets the whole screen, which is what a phone wants.
  bool _isWide(BuildContext context) {
    final Size size = MediaQuery.sizeOf(context);
    return size.width >= 720 && size.width > size.height * 1.05;
  }

  /// The bed: the sleeve, blurred past recognition, then darkened twice so white type is
  /// legible on a bright cover, then washed with the accent colour.
  Widget _bed(BuildContext context) {
    final Color primary = Theme.of(context).colorScheme.primary;
    final String? art = _art;

    return IgnorePointer(
      child: RepaintBoundary(
        child: ClipRect(
          child: Stack(
            fit: StackFit.expand,
            children: [
              if ((art ?? '').isNotEmpty)
                ImageFiltered(
                  imageFilter: ImageFilter.blur(
                    sigmaX: 42,
                    sigmaY: 42,
                    tileMode: TileMode.clamp,
                  ),
                  child: Image(
                    image: CachedNetworkImageProvider(art!),
                    fit: BoxFit.cover,
                    errorBuilder: (BuildContext context, Object error,
                            StackTrace? stack) =>
                        const SizedBox.expand(),
                  ),
                ),
              const DecoratedBox(
                decoration: BoxDecoration(color: Color(0x9E000000)),
              ),
              DecoratedBox(
                decoration: BoxDecoration(
                  gradient: LinearGradient(
                    begin: Alignment.topCenter,
                    end: Alignment.bottomCenter,
                    colors: <Color>[
                      Colors.black.withValues(alpha: 0.55),
                      Colors.black.withValues(alpha: 0.12),
                      Colors.black.withValues(alpha: 0.72),
                    ],
                    stops: const <double>[0.0, 0.45, 1.0],
                  ),
                ),
              ),
              DecoratedBox(
                decoration: BoxDecoration(
                  gradient: RadialGradient(
                    center: const Alignment(0, -0.3),
                    radius: 1.15,
                    colors: <Color>[
                      primary.withValues(alpha: 0.22),
                      Colors.transparent,
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  /// Sleeve, title, artist — the left half of the wide layout.
  Widget _coverPane(BuildContext context) {
    final Color ink = Theme.of(context).colorScheme.onSurface;
    final double side = (MediaQuery.sizeOf(context).height * 0.42)
        .clamp(120.0, 360.0)
        .toDouble();
    final String? art = _coverArt;

    return Padding(
      padding: const EdgeInsets.fromLTRB(28, 8, 8, 28),
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          if ((art ?? '').isNotEmpty)
            DecoratedBox(
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(18),
                boxShadow: <BoxShadow>[
                  BoxShadow(
                    color: Colors.black.withValues(alpha: 0.45),
                    blurRadius: 40,
                    offset: const Offset(0, 18),
                  ),
                ],
              ),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(18),
                child: CachedImage(
                  url: art!,
                  width: side,
                  height: side,
                  fullThumb: true,
                ),
              ),
            ),
          const SizedBox(height: 22),
          Text(
            _title ?? '',
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            textAlign: TextAlign.center,
            style: TextStyle(
              fontSize: 20,
              fontWeight: FontWeight.w800,
              color: ink,
            ),
          ),
          if ((_artist ?? '').isNotEmpty) ...[
            const SizedBox(height: 6),
            Text(
              _artist!,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              textAlign: TextAlign.center,
              style: TextStyle(
                fontSize: 14,
                color: ink.withValues(alpha: 0.65),
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _sheet(BuildContext context) {
    final double screenWidth = MediaQuery.sizeOf(context).width;
    final double lyricFontSize =
        (screenWidth * 0.065).clamp(21.0, 30.0).toDouble();
    final List<SynchronizedLyric> lines =
        lyrics?.syncedLyrics ?? const <SynchronizedLyric>[];

    return Padding(
      padding: EdgeInsets.only(bottom: settings.lyricsVisualizer ? 100 : 0),
      child: ShaderMask(
        // Lines dissolve into the app bar and the player instead of being cut off.
        shaderCallback: (Rect bounds) => const LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: <Color>[
            Colors.transparent,
            Colors.white,
            Colors.white,
            Colors.transparent,
          ],
          stops: <double>[0.0, 0.09, 0.84, 1.0],
        ).createShader(bounds),
        blendMode: BlendMode.dstIn,
        child: NotificationListener<ScrollNotification>(
          onNotification: _onScrollNotification,
          child: ListView(
            controller: _controller,
            // Build every line, not just the visible window: auto-scroll relies on each
            // line's GlobalKey having a live context, which only exists once mounted.
            cacheExtent: double.infinity,
            padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 12),
            children: <Widget>[
              if (_error) const ErrorScreen(),
              if (_loading)
                const Padding(
                  padding: EdgeInsets.all(8.0),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: <Widget>[CircularProgressIndicator()],
                  ),
                ),
              if (lines.isNotEmpty)
                for (var i = 0; i < lines.length; i++) ...[
                  _line(context, i, lines[i], lyricFontSize),
                  if (_breaks.contains(i)) _notes(context, i),
                ],
              if (lyrics != null && lyrics!.instrumental)
                _instrumental(lyricFontSize),
              if (lyrics != null &&
                  lines.isEmpty &&
                  lyrics!.unsyncedLyrics != null)
                Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: _maxLineWidth),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(
                          horizontal: 8, vertical: 12),
                      child: SelectableText(
                        lyrics!.unsyncedLyrics!,
                        textAlign: TextAlign.center,
                        style: TextStyle(fontSize: lyricFontSize, height: 1.55),
                      ),
                    ),
                  ),
                ),
              // Room under the sheet so the last line can still reach the reading position
              // instead of stopping dead at the bottom of the list.
              if (lines.isNotEmpty)
                SizedBox(height: MediaQuery.sizeOf(context).height * 0.28),
            ],
          ),
        ),
      ),
    );
  }

  Widget _line(
    BuildContext context,
    int index,
    SynchronizedLyric lyric,
    double fontSize,
  ) {
    final bool isCurrent = index == _currentIndex;
    final int distance = _currentIndex < 0 ? -1 : (index - _currentIndex).abs();
    final Color ink = Theme.of(context).colorScheme.onSurface;
    final Color primary = Theme.of(context).colorScheme.primary;
    final double opacity = lineOpacity(distance);

    final TextStyle style = TextStyle(
      fontSize: fontSize,
      height: 1.22,
      fontWeight: isCurrent ? FontWeight.w700 : FontWeight.w500,
    );
    // White type on the bed, the way Sonora and Apple Music do it: the sheet reads from
    // brightness rather than colour, so it works over any sleeve.
    final Color lit =
        isCurrent ? ink : ink.withValues(alpha: (opacity * 0.92).toDouble());
    final Color pending = ink.withValues(
        alpha: isCurrent
            ? 0.38
            : (opacity * 0.7).clamp(0.12, 1.0).toDouble());

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: _maxLineWidth),
        child: InkWell(
          key: _lineKeys[index],
          borderRadius: BorderRadius.circular(14),
          onTap: lyric.offset == null
              ? null
              : () {
                  unawaited(HapticFeedback.selectionClick());
                  // Seek to where the line *appears*, which includes the sync offset.
                  GetIt.I<AudioPlayerHandler>()
                      .seek(lyric.offset! + _offset);
                },
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: _minLineHeight),
            child: Padding(
              padding:
                  const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
              child: Center(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    // The second voice, when the provider handed one over: a small lane
                    // above the sung line, the way Sonora stacks background vocals.
                    if (lyric.background.trim().isNotEmpty)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 6),
                        child: Text(
                          lyric.background,
                          textAlign: TextAlign.center,
                          softWrap: true,
                          style: TextStyle(
                            fontSize: fontSize * 0.6,
                            height: 1.2,
                            fontStyle: FontStyle.italic,
                            color: ink.withValues(
                              alpha: isCurrent
                                  ? 0.62
                                  : (opacity * 0.6)
                                      .clamp(0.1, 1.0)
                                      .toDouble(),
                            ),
                          ),
                        ),
                      ),
                    _lineText(
                      lyric: lyric,
                      style: style,
                      lit: lit,
                      pending: pending,
                      karaoke: isCurrent && (lyric.words?.isNotEmpty ?? false),
                      glow: isCurrent ? primary : null,
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _lineText({
    required SynchronizedLyric lyric,
    required TextStyle style,
    required Color lit,
    required Color pending,
    required bool karaoke,
    Color? glow,
  }) {
    final TextStyle base = glow == null
        ? style
        : style.copyWith(shadows: <Shadow>[
            Shadow(color: glow.withValues(alpha: 0.35), blurRadius: 18),
          ]);

    if (!karaoke) {
      return Text(
        lyric.text ?? '',
        textAlign: TextAlign.center,
        softWrap: true,
        style: base.copyWith(color: lit),
      );
    }

    final Duration? lineEnd = (lyric.offset != null && lyric.duration != null)
        ? lyric.offset! + lyric.duration!
        : null;

    return ValueListenableBuilder<Duration>(
      valueListenable: _clock,
      builder: (BuildContext context, Duration position, Widget? _) {
        final List<KaraokeToken> tokens = karaokeTokens(
          text: lyric.text ?? '',
          words: lyric.words!,
          lineStart: lyric.offset,
          lineEnd: lineEnd,
          position: position,
        );
        return Text.rich(
          TextSpan(
            children: <TextSpan>[
              for (final KaraokeToken token in tokens)
                TextSpan(
                  text: token.text,
                  style: base.copyWith(
                    color: Color.lerp(pending, lit, token.lit),
                  ),
                ),
            ],
          ),
          textAlign: TextAlign.center,
          softWrap: true,
        );
      },
    );
  }

  /// Three notes where the vocal drops out, as Sonora shows them.
  Widget _notes(BuildContext context, int afterIndex) {
    final Color ink = Theme.of(context).colorScheme.onSurface;
    final int distance =
        _currentIndex < 0 ? -1 : (afterIndex - _currentIndex).abs();
    final double alpha = (lineOpacity(distance) * 0.8).clamp(0.2, 1.0).toDouble();

    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.center,
        children: <Widget>[
          for (var i = 0; i < 3; i++)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 7),
              child: Icon(
                Icons.music_note,
                size: 20,
                color: ink.withValues(alpha: alpha),
              ),
            ),
        ],
      ),
    );
  }

  Widget _instrumental(double fontSize) => Center(
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 24),
          child: Column(
            children: <Widget>[
              Icon(
                Icons.music_note,
                size: fontSize * 1.6,
                color: Theme.of(context)
                    .colorScheme
                    .onSurface
                    .withValues(alpha: 0.35),
              ),
              const SizedBox(height: 8),
              Text(
                'Instrumental'.i18n,
                style: TextStyle(
                  fontSize: fontSize * 0.6,
                  color: Theme.of(context)
                      .colorScheme
                      .onSurface
                      .withValues(alpha: 0.6),
                ),
              ),
            ],
          ),
        ),
      );

  Widget _syncMenu(BuildContext context) {
    return PopupMenuButton<int>(
      icon: const Icon(Icons.sync),
      tooltip: 'Lyric timing'.i18n,
      initialValue: settings.lyricsOffset,
      onSelected: _setOffset,
      itemBuilder: (BuildContext context) => <PopupMenuEntry<int>>[
        const PopupMenuItem<int>(
          enabled: false,
          height: 36,
          child: Text('Show lyrics later / earlier',
              style: TextStyle(fontSize: 12)),
        ),
        for (final int ms in const <int>[-500, -250, 0, 250, 500])
          CheckedPopupMenuItem<int>(
            value: ms,
            checked: settings.lyricsOffset == ms,
            child: Text(
              ms == 0 ? 'Reset timing'.i18n : _offsetLabel(ms),
            ),
          ),
      ],
    );
  }

  Widget _visualizer(BuildContext context) {
    return StreamBuilder(
      stream: GetIt.I<AudioPlayerHandler>().visualizerStream,
      builder: (BuildContext context, AsyncSnapshot snapshot) {
        final List<double> data = snapshot.data ?? [];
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
              color: Theme.of(context).primaryColor,
              height: data[i] * 100,
              width: width,
            ),
          ),
        );
      },
    );
  }
}
