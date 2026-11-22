// The lookup pipeline: cache → fan-out to every enabled provider → rank → best sheet.
//
// Follows Sonora's `state/src/lyrics.rs` + `logic/src/lyrics.rs` (GPL-3.0-or-later):
//   * providers are asked concurrently and a provider that fails is just an empty answer;
//   * hits for another recording are dropped before ranking;
//   * the winner is cached so the next open of the screen is instant;
//   * a lookup that finds nothing is cached too, or a track without lyrics would re-ask
//     every provider on every open;
//   * the whole fan-out is bounded, so one slow source cannot hold the screen hostage.

import 'dart:async';

import 'package:audio_service/audio_service.dart';
import 'package:get_it/get_it.dart';
import 'package:logging/logging.dart';

import '../api/definitions.dart';
import '../service/audio_service.dart';
import 'cache.dart';
import 'models.dart';
import 'musixmatch.dart';
import 'providers.dart';
import 'rank.dart';

/// Global instance, in the same style as `deezerAPI`.
final LyricsService lyricsService = LyricsService();

class LyricsService {
  LyricsService({List<LyricsProvider>? providers, LyricsCache? cache})
      : providers = providers ??
            <LyricsProvider>[
              DeezerProvider(),
              // Apple's sheets carry syllable timing and win most ties on quality.
              BinimumProvider(),
              // Richsync: syllable timing too, but unofficial endpoints that throttle.
              MusixmatchProvider(),
              LrclibProvider(),
              NeteaseProvider(),
              KugouProvider(),
            ],
        cache = cache ?? LyricsCache() {
    // Default tie-break order: the same order the providers are listed in.
    priority = this.providers.map((provider) => provider.name).toList();

    // Musixmatch is implemented and unit-tested but **off by default**: as of this build,
    // its anonymous desktop token is no longer honoured for search, and every query comes
    // back as the same canned match ("NOKIA" / "Drake") which the ranker then throws away.
    // Correct, but not worth a request per lookup. Flip it back on in the provider settings
    // if the token flow starts working again; the live check keeps reporting on it.
    disabled.add('Musixmatch');
  }

  /// How long the whole fan-out may take before the ranking runs with what has arrived.
  static const Duration budget = Duration(milliseconds: 4500);

  final List<LyricsProvider> providers;
  final LyricsCache cache;

  /// Provider order used to break ties between equally good sheets.
  List<String> priority = <String>[];

  /// Providers the user switched off.
  final Set<String> disabled = <String>{};

  /// Word-timed sheets win ties when this is on, because the screen can highlight them
  /// syllable by syllable. On by default: Apple Music's TTML sheets win most tracks anyway,
  /// and a word-timed sheet is never worse than a line-timed one.
  bool preferWordSynced = true;

  Future<Lyrics> lookup(String trackId, {Lyrics? hint}) async {
    final LyricsQuery query = queryFor(trackId);
    final String key = '$trackId:lyrics';

    final CachedLyrics? cached = await cache.read(key);
    if (cached != null) {
      final LyricsHit? hit = cached.hit;
      if (hit != null) return toApp(hit);
      // Known miss: do not hammer five providers again for a track they had nothing for.
      if (hint != null && hint.isLoaded()) return hint;
      return Lyrics.error('No lyrics found for this track');
    }

    final List<LyricsProvider> asked = providers
        .where((provider) => !disabled.contains(provider.name))
        // Without a title there is nothing to search for; only the catalogue provider
        // can still answer, and it answers by id.
        .where((provider) => query.title.trim().isNotEmpty || provider is DeezerProvider)
        .toList();

    final List<List<LyricsHit>> answers = await Future.wait(asked.map(
      (provider) => provider.search(query).timeout(
            budget,
            onTimeout: () {
              Logger.root.fine('lyrics: ${provider.name} timed out');
              return const <LyricsHit>[];
            },
          ).catchError((Object error) {
        Logger.root.fine('lyrics: ${provider.name} failed: $error');
        return const <LyricsHit>[];
      }),
    ));

    final List<LyricsHit> hits = answers.expand((answer) => answer).toList();
    final List<LyricsHit> ranked = rank(
      hits,
      query: query,
      priority: priority,
      preferWordSynced: preferWordSynced,
    );

    if (ranked.isEmpty) {
      await cache.write(key, null);
      if (hint != null && hint.isLoaded()) return hint;
      return Lyrics.error('No lyrics found for this track');
    }

    final LyricsHit winner = ranked.first;
    Logger.root.fine(
      'lyrics: ${winner.source} won for "$trackId" (${ranked.length} candidates)',
    );

    await cache.write(key, winner);
    return toApp(winner);
  }

  /// Title/artist/album/duration for the track that is currently playing.
  LyricsQuery queryFor(String trackId) {
    String title = '';
    String artist = '';
    String? album;
    Duration? duration;

    try {
      final MediaItem? item = GetIt.I<AudioPlayerHandler>().mediaItem.value;
      if (item != null && (item.id == trackId || trackId.isEmpty)) {
        title = item.title;
        artist = item.artist ?? '';
        album = item.album;
        duration = item.duration;
      }
    } catch (error) {
      Logger.root.fine('lyrics: no player state for $trackId: $error');
    }

    return LyricsQuery(
      title: title,
      artist: artist,
      album: album,
      duration: duration,
      trackId: trackId,
    );
  }

  /// Converts the winning hit into the app's own lyrics model, which is what every screen
  /// and the notification already understand.
  Lyrics toApp(LyricsHit hit) {
    final String? writers = hit.writers.isEmpty ? null : hit.writers.join(', ');

    if (hit.synced) {
      return Lyrics(
        writers: writers,
        source: hit.source,
        instrumental: hit.instrumental,
        syncedLyrics: hit.lines
            .map((line) => SynchronizedLyric(
                  offset: line.start,
                  duration: line.end == null ? null : line.end! - line.start,
                  text: line.text,
                  // The timing is the whole point of the karaoke view: carry it through
                  // instead of throwing it away at the model boundary.
                  words: line.words.isEmpty ? null : line.words,
                  background: line.background,
                ))
            .toList(),
      );
    }

    return Lyrics(
      writers: writers,
      source: hit.source,
      instrumental: hit.instrumental,
      unsyncedLyrics: hit.plain,
    );
  }
}
