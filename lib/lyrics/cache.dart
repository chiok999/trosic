// Lyrics cache: 16 most recent tracks in memory, everything else in a JSON file in the
// app support directory. Mirrors Sonora's memory + SQLite ladder (GPL-3.0-or-later), with
// the LRU cap doing the job of the `lyrics` table's growth limit.
//
// A *miss* is cached too. Without that, a track nobody has lyrics for re-queries every
// provider every time the screen opens — five HTTP round trips per open, forever.

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:logging/logging.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import 'models.dart';

/// One cache slot: either a sheet, or "we asked and nothing was usable".
class CachedLyrics {
  const CachedLyrics({required this.stored, this.hit});

  final DateTime stored;
  final LyricsHit? hit;

  bool get isMiss => hit == null;

  bool expired({
    required Duration missLifetime,
    required Duration hitLifetime,
    DateTime? now,
  }) {
    final Duration age = (now ?? DateTime.now()).difference(stored);
    return isMiss ? age > missLifetime : age > hitLifetime;
  }
}

class LyricsCache {
  LyricsCache({
    File? file,
    DateTime Function()? clock,
    this.missLifetime = const Duration(hours: 6),
    this.hitLifetime = const Duration(days: 60),
  })  : _file = file,
        _clock = clock ?? DateTime.now;

  static const int capacity = 400;
  static const int memoryWindow = 16;

  final Duration missLifetime;
  final Duration hitLifetime;

  final Map<String, Map<String, dynamic>> _entries = {};
  final List<String> _memory = [];
  final DateTime Function() _clock;
  File? _file;
  bool _loaded = false;
  Timer? _saveTimer;
  bool _dirty = false;

  Future<File> _resolveFile() async {
    final existing = _file;
    if (existing != null) return existing;
    final Directory directory = await getApplicationSupportDirectory();
    final File file = File(p.join(directory.path, 'lyrics_cache.json'));
    _file = file;
    return file;
  }

  Future<void> _load() async {
    if (_loaded) return;
    _loaded = true;
    try {
      final File file = await _resolveFile();
      if (!await file.exists()) return;
      final dynamic decoded = jsonDecode(await file.readAsString());
      if (decoded is Map) {
        decoded.forEach((key, value) {
          if (key is String && value is Map) {
            _entries[key] = value.cast<String, dynamic>();
          }
        });
      }
    } catch (e) {
      Logger.root.warning('lyrics: cannot read the cache: $e');
    }
  }

  /// Cached answer for a track, or null when there is none (or it has aged out).
  Future<CachedLyrics?> read(String key) async {
    await _load();
    final entry = _entries[key];
    if (entry == null) return null;

    final int stored = (entry['stored'] as num?)?.toInt() ?? 0;
    final LyricsHit? hit = entry['hit'] is Map
        ? LyricsHit.fromJson((entry['hit'] as Map).cast<String, dynamic>())
        : null;

    final cached = CachedLyrics(
      stored: DateTime.fromMillisecondsSinceEpoch(stored),
      hit: hit,
    );
    if (cached.expired(
      missLifetime: missLifetime,
      hitLifetime: hitLifetime,
      now: _clock(),
    )) {
      _entries.remove(key);
      _dirty = true;
      _scheduleSave();
      return null;
    }

    _memory
      ..remove(key)
      ..add(key);
    while (_memory.length > memoryWindow) {
      _memory.removeAt(0);
    }
    return cached;
  }

  /// Stores a sheet, or a miss when [hit] is null.
  Future<void> write(String key, LyricsHit? hit) async {
    await _load();
    _entries[key] = <String, dynamic>{
      'stored': _clock().millisecondsSinceEpoch,
      'hit': hit?.toJson(),
    };
    _memory
      ..remove(key)
      ..add(key);
    while (_entries.length > capacity) {
      _entries.remove(_entries.keys.first);
    }
    _dirty = true;
    _scheduleSave();
  }

  void _scheduleSave() {
    // Sonora debounces the write by 800 ms; a phone has no business writing a file for
    // every track transition.
    _saveTimer?.cancel();
    _saveTimer = Timer(const Duration(milliseconds: 800), () {
      unawaited(save());
    });
  }

  Future<void> save() async {
    if (!_dirty) return;
    _dirty = false;
    try {
      final File file = await _resolveFile();
      await file.parent.create(recursive: true);
      await file.writeAsString(jsonEncode(_entries));
    } catch (e) {
      Logger.root.warning('lyrics: cannot write the cache: $e');
    }
  }

  Future<void> clear() async {
    _entries.clear();
    _memory.clear();
    _dirty = true;
    await save();
  }
}
