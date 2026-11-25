# Quarantined legacy code

> **Status as of v1.8.2:** unchanged and still quarantined. Nothing here is reachable from the
> app, and nothing in the current tree calls into it. The download stack has *not* been revived —
> recently played tracks are served from `SealedStreamCache` instead.

These files are outside every Gradle source set, so they are **not compiled or shipped**. They
are kept only as a readable record of the pre-Compose UI and the unreachable download stack
removed by the audit (P2). Do not copy them back into `app/src/main`; the download stack in
particular has known concurrency and tagging bugs and must be replaced by the sealed stream
cache (`SealedStreamCache.kt`), not revived.

- `ui/` — the old `Screens.kt`, `Player.kt` and `SettingsScreen.kt`. `formatClock` was moved to
  the live `DesignComponents.kt` before the move.
- `download/` — `DownloadService`, `Download` and `DownloadsDatabase`, which had no reachable
  entry point and whose manifest service/process and storage permissions were removed.
- `models/` — the legacy Java lyric models used only by the download tagger.
- `playback/` — the old download message constants.
