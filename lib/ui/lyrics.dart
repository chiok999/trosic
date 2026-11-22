import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:get_it/get_it.dart';
import 'package:logging/logging.dart';

import '../api/definitions.dart';
import '../lyrics/service.dart';
import '../service/audio_service.dart';
import '../settings.dart';
import '../translations.i18n.dart';
import '../ui/elements.dart';
import '../ui/error.dart';

class LyricsScreen extends StatefulWidget {
  final Lyrics? lyrics;
  final String trackId;

  const LyricsScreen({this.lyrics, required this.trackId, super.key});

  @override
  _LyricsScreenState createState() => _LyricsScreenState();
}

class _LyricsScreenState extends State<LyricsScreen> {
  String appBarTitle = 'Lyrics'.i18n;
  Lyrics? lyrics;
  bool _loading = true;
  bool _error = false;
  int _currentIndex = -1;
  int _prevIndex = -2;
  Timer? _timer;
  final ScrollController _controller = ScrollController();
  final List<GlobalKey> _lineKeys = [];
  StreamSubscription? _mediaItemSub;

  @override
  void initState() {
    super.initState();
    _load();

    // Enable visualizer.
    if (settings.lyricsVisualizer) {
      GetIt.I<AudioPlayerHandler>().startVisualizer();
    }

    // Track change = exit lyrics.
    _mediaItemSub = GetIt.I<AudioPlayerHandler>().mediaItem.listen((event) {
      if (mounted && event != null && event.id != widget.trackId) {
        Navigator.of(context).pop();
      }
    });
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
      _timer?.cancel();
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

    _timer?.cancel();
    _lineKeys
      ..clear()
      ..addAll(List.generate(loadedLyrics.syncedLyrics?.length ?? 0, (_) => GlobalKey()));

    setState(() {
      appBarTitle = screenTitle;
      lyrics = loadedLyrics;
      _loading = false;
      _error = false;
      _currentIndex = -1;
      _prevIndex = -2;
    });

    if (loadedLyrics.isSynced()) _startSyncTimer();
  }

  void _startSyncTimer() {
    _timer?.cancel();
    _timer = Timer.periodic(const Duration(milliseconds: 350), (_) {
      if (!mounted || lyrics?.syncedLyrics?.isNotEmpty != true) return;

      final position = GetIt.I<AudioPlayerHandler>()
          .playbackState.value.position;
      final nextIndex = lyrics!.syncedLyrics!.lastIndexWhere(
        (lyric) => (lyric.offset ?? Duration.zero) <= position,
      );
      if (nextIndex == _currentIndex) return;

      setState(() => _currentIndex = nextIndex);
      if (nextIndex < 0 || nextIndex == _prevIndex) return;
      _prevIndex = nextIndex;

      final lineContext = _lineKeys[nextIndex].currentContext;
      if (lineContext == null) return;
      unawaited(Scrollable.ensureVisible(
        lineContext,
        alignment: 0.43,
        duration: const Duration(milliseconds: 300),
        curve: Curves.easeOutCubic,
      ));
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    _mediaItemSub?.cancel();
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
    final screenWidth = MediaQuery.sizeOf(context).width;
    final lyricFontSize = (screenWidth * 0.065).clamp(21.0, 30.0).toDouble();

    return Scaffold(
      appBar: TrosicAppBar(appBarTitle),
      body: Stack(
        children: [
          if (settings.lyricsVisualizer)
            Align(
              alignment: Alignment.bottomCenter,
              child: StreamBuilder(
                stream: GetIt.I<AudioPlayerHandler>().visualizerStream,
                builder: (BuildContext context, AsyncSnapshot snapshot) {
                  final List<double> data = snapshot.data ?? [];
                  if (data.isEmpty) return const SizedBox.shrink();
                  final width = (MediaQuery.sizeOf(context).width / data.length) - 0.25;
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
              ),
            ),
          Padding(
            padding: EdgeInsets.only(bottom: settings.lyricsVisualizer ? 100 : 0),
            child: ListView(
              controller: _controller,
              // Build every line, not just the visible window: auto-scroll relies on each
              // line's GlobalKey having a live context, which only exists once mounted.
              cacheExtent: double.infinity,
              padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 12),
              children: [
                if (_error) const ErrorScreen(),
                if (_loading)
                  const Padding(
                    padding: EdgeInsets.all(8.0),
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [CircularProgressIndicator()],
                    ),
                  ),
                if (lyrics != null && lyrics!.syncedLyrics?.isNotEmpty == true)
                  ...List.generate(lyrics!.syncedLyrics!.length, (i) {
                    final isCurrent = _currentIndex == i;
                    final lyric = lyrics!.syncedLyrics![i];
                    return Center(
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 680),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(vertical: 4),
                          child: Material(
                            color: isCurrent
                                ? Theme.of(context).colorScheme.primary.withValues(alpha: 0.14)
                                : Colors.transparent,
                            borderRadius: BorderRadius.circular(14),
                            child: InkWell(
                              key: _lineKeys[i],
                              borderRadius: BorderRadius.circular(14),
                              onTap: lyric.offset == null
                                  ? null
                                  : () => GetIt.I<AudioPlayerHandler>().seek(lyric.offset!),
                              child: ConstrainedBox(
                                constraints: const BoxConstraints(minHeight: 72),
                                child: Padding(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 14,
                                    vertical: 14,
                                  ),
                                  child: Center(
                                    child: Text(
                                      lyric.text ?? '',
                                      textAlign: TextAlign.center,
                                      softWrap: true,
                                      style: TextStyle(
                                        fontSize: lyricFontSize,
                                        height: 1.22,
                                        fontWeight: isCurrent ? FontWeight.w700 : FontWeight.w500,
                                        color: isCurrent
                                            ? Theme.of(context).colorScheme.primary
                                            : Theme.of(context).colorScheme.onSurface.withValues(alpha: 0.78),
                                      ),
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    );
                  }),
                if (lyrics != null &&
                    (lyrics!.syncedLyrics?.isEmpty ?? true) &&
                    lyrics!.unsyncedLyrics != null)
                  Center(
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 680),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 12),
                        child: SelectableText(
                          lyrics!.unsyncedLyrics!,
                          textAlign: TextAlign.center,
                          style: TextStyle(fontSize: lyricFontSize, height: 1.55),
                        ),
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
