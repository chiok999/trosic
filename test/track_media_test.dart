// Regression tests for the round trip Track → MediaItem → Track.
//
// The lyrics button used to read `track.lyrics?.id` out of this conversion, so a track
// whose lyrics object was missing (stored as the string "null" in the media item extras)
// either threw while the player was being built or left the button disabled.

import 'package:audio_service/audio_service.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:trosic/api/definitions.dart';

void main() {
  group('Track.fromMediaItem', () {
    test('survives the "null" lyrics an old queue entry carries', () {
      final item = MediaItem(
        id: '3135556',
        title: 'Harder, Better, Faster, Stronger',
        artist: 'Daft Punk',
        extras: <String, dynamic>{'lyrics': 'null'},
      );

      final Track track = Track.fromMediaItem(item);

      expect(track.id, '3135556');
      expect(track.lyrics, isNotNull);
      expect(track.lyrics!.id, isNull);
      expect(track.lyrics!.isLoaded(), isFalse);
    });

    test('survives a media item with no extras at all', () {
      final Track track = Track.fromMediaItem(
        MediaItem(id: '42', title: 'Song'),
      );

      expect(track.id, '42');
      expect(track.lyrics!.isLoaded(), isFalse);
    });

    test('reads real lyrics back', () {
      final item = MediaItem(
        id: '7',
        title: 'Song',
        extras: <String, dynamic>{
          'lyrics': '{"id":"1","writers":"Someone",'
              // Durations travel as microseconds (see definitions.g.dart), and
              // isSynced() wants more than one line.
              '"syncedLyrics":[{"offset":1000000,"duration":500000,"text":"line"},'
              '{"offset":2000000,"duration":500000,"text":"next"}]}',
        },
      );

      final Track track = Track.fromMediaItem(item);

      expect(track.lyrics!.id, '1');
      expect(track.lyrics!.writers, 'Someone');
      expect(track.lyrics!.isSynced(), isTrue);
      expect(track.lyrics!.syncedLyrics!.length, 2);
      expect(track.lyrics!.syncedLyrics!.first.offset, const Duration(seconds: 1));
      expect(track.lyrics!.syncedLyrics!.last.text, 'next');
    });

    test('a corrupt extras payload does not throw', () {
      final Track track = Track.fromMediaItem(
        MediaItem(id: '8', title: 'Song', extras: <String, dynamic>{'lyrics': '{oops'}),
      );

      expect(track.lyrics, isNotNull);
      expect(track.lyrics!.isLoaded(), isFalse);
    });
  });
}
