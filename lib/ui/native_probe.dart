// Debug-only UI for the native playback probe: lib/playback/native_probe.dart holds the logic,
// this holds the dialog. Reachable from Settings only in debug builds.

import 'package:audio_service/audio_service.dart';
import 'package:flutter/material.dart';
import 'package:get_it/get_it.dart';

import '../playback/native_probe.dart';
import '../playback/native_stream_uri.dart';
import '../service/audio_service.dart';

/// Plays the track that is in the queue right now through the media3 engine and shows what
/// happened. Expect several seconds of real audio: it pauses the normal player first.
Future<void> showNativePlaybackProbe(BuildContext context) async {
  final AudioPlayerHandler handler = GetIt.I<AudioPlayerHandler>();
  final MediaItem? item = handler.mediaItem.value;
  if (item == null) {
    ScaffoldMessenger.of(context)
        .showSnackBar(const SnackBar(content: Text('Play a track first.')));
    return;
  }

  final int quality = await handler.getStreamQuality();
  final DeezerStreamFields? fields = streamFieldsFor(item, quality);
  if (fields == null) {
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('No playback details for this item (a podcast?).')),
    );
    return;
  }

  if (!context.mounted) return;
  await showDialog<void>(
    context: context,
    builder: (BuildContext context) => _ProbeDialog(
      fields: fields,
      pauseCurrent: handler.pause,
    ),
  );
}

class _ProbeDialog extends StatefulWidget {
  const _ProbeDialog({required this.fields, required this.pauseCurrent});

  final DeezerStreamFields fields;
  final Future<void> Function() pauseCurrent;

  @override
  State<_ProbeDialog> createState() => _ProbeDialogState();
}

class _ProbeDialogState extends State<_ProbeDialog> {
  NativeProbeResult? _result;
  bool _running = true;

  @override
  void initState() {
    super.initState();
    _run();
  }

  Future<void> _run() async {
    final NativeProbeResult result = await runNativePlaybackProbe(
      fields: widget.fields,
      pauseCurrent: widget.pauseCurrent,
    );
    if (!mounted) return;
    setState(() {
      _result = result;
      _running = false;
    });
  }

  @override
  Widget build(BuildContext context) {
    final NativeProbeResult? result = _result;
    return AlertDialog(
      title: const Text('Native playback probe'),
      content: SizedBox(
        width: 520,
        height: 380,
        child: _running
            ? const Center(child: CircularProgressIndicator())
            : Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    result!.verified
                        ? 'Audio reached the decoder.'
                        : 'FAILED: ${result.failure ?? 'unknown'}',
                    style: TextStyle(
                      color: result.verified
                          ? Theme.of(context).colorScheme.primary
                          : Theme.of(context).colorScheme.error,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Expanded(
                    child: SingleChildScrollView(
                      child: SelectableText(
                        result.lines.join('\n'),
                        style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
                      ),
                    ),
                  ),
                ],
              ),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: _running ? null : () => Navigator.of(context).pop(),
          child: const Text('Close'),
        ),
      ],
    );
  }
}
