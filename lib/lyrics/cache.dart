// Lyrics cache: 16 most recent tracks in memory, everything else in a JSON file in the
// app support directory. Mirrors Sonora's memory + SQLite ladder (GPL-3.0-or-later),
// with the LRU cap doing the job of the `lyrics` table's growth limit.

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:logging/logging.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import 'models.dart';

class LyricsCache {
  static const int capacity = 400;
  static const int memoryWindow = 16;

  final Map<String, Map<String, dynamic>> _entries = {};
  final List<String> _memory = [];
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

  /// Cached sheet for a track, or null when nothing usable is stored.
  Future<LyricsHit?> get(String key) async {
    await _load();
    final entry = _entries[key];
    if (entry == null) return null;
    _memory
      ..remove(key)
      ..add(key);
    while (_memory.length > memoryWindow) {
      _memory.removeAt(0);
    }
    try {
      return LyricsHit.fromJson(entry);
    } catch (e) {
      _entries.remove(key);
      return null;
    }
  }

  Future<void> put(String key, LyricsHit hit) async {
    await _load();
    _entries[key] = hit.toJson();
    _memory
      ..remove(key)
      ..add(key);
    while (_entries.length > capacity) {
      final oldest = _entries.keys.first;
      _entries.remove(oldest);
    }
    _dirty = true;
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
