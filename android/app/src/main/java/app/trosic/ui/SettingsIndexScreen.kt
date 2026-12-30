package app.trosic.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.trosic.BuildConfig
import app.trosic.SealedStreamCache
import app.trosic.core.deezer.FamilyProfile
import app.trosic.core.deezer.METADATA_CACHE_FILE_NAME
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.MusicMode
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.lyrics.LyricsPreferences
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.LinearProgressIndicator
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.trosic.downloads.DownloadHub
import app.trosic.downloads.DownloadRegistry
import app.trosic.downloads.DownloadState
import app.trosic.downloads.DownloadedTrack

internal enum class SettingsIndexGroup {
    ACCOUNT,
    PLAYBACK_AND_CONTENT,
    PERSONALIZATION,
    LIBRARY,
    APP_INFO,
    UPDATES,
}

internal enum class SettingsDestination(
    val title: String,
    val group: SettingsIndexGroup,
    val icon: SettingsIndexIcon,
    private val searchTerms: List<String>,
) {
    ACCOUNT(
        "Account", SettingsIndexGroup.ACCOUNT, SettingsIndexIcon.ACCOUNT,
        listOf("signed in", "signed out", "avatar", "deezer plan", "free", "premium", "hifi", "arl", "invalid", "expired", "sign out", "music mode", "online", "local music", "local music mode", "hybrid", "source selection", "deezer catalog", "device music", "downloads"),
    ),
    PLAYBACK(
        "Playback", SettingsIndexGroup.PLAYBACK_AND_CONTENT, SettingsIndexIcon.PLAYBACK,
        listOf("autoplay", "normalize volume", "haptic feedback", "sleep timer"),
    ),
    CONTENT(
        "Content", SettingsIndexGroup.PLAYBACK_AND_CONTENT, SettingsIndexIcon.CONTENT,
        listOf("allow explicit content", "explicit", "tracks marked e"),
    ),
    STREAMING_QUALITY(
        "Streaming quality", SettingsIndexGroup.PLAYBACK_AND_CONTENT, SettingsIndexIcon.STREAMING,
        listOf("wi-fi", "wifi", "mobile data", "auto", "balanced", "high", "hifi", "data use"),
    ),
    APPEARANCE(
        "Appearance", SettingsIndexGroup.PERSONALIZATION, SettingsIndexIcon.APPEARANCE,
        listOf("theme", "system", "dark", "light", "accent colour", "accent color", "reduce motion", "app icons"),
    ),
    LYRICS(
        "Lyrics settings", SettingsIndexGroup.PERSONALIZATION, SettingsIndexIcon.LYRICS,
        listOf("lyrics providers", "lyrics in player", "full page lyrics", "lyrics switch", "synced lyrics", "lyrics background", "gradient style", "palette", "custom gradients", "artwork colours", "artwork colors"),
    ),
    DOWNLOADS(
        "Downloads", SettingsIndexGroup.LIBRARY, SettingsIndexIcon.DOWNLOADS,
        listOf("download for offline", "offline tracks", "saved tracks", "remove download", "encrypted audio"),
    ),
    LOCAL_MUSIC(
        "Local music", SettingsIndexGroup.LIBRARY, SettingsIndexIcon.LOCAL_MUSIC,
        listOf("local music folder", "all audio folders", "filter non-music audio", "rescan library"),
    ),
    STORAGE(
        "Storage", SettingsIndexGroup.LIBRARY, SettingsIndexIcon.STORAGE,
        listOf("song cache limit", "kept tracks", "metadata cache", "clear song cache", "clear image cache", "album artwork"),
    ),
    REPLAYS(
        "Replays", SettingsIndexGroup.LIBRARY, SettingsIndexIcon.REPLAYS,
        listOf("save listening history", "this week", "this month", "this year", "all time", "minutes listened", "plays", "songs", "artists", "top songs", "top artists", "top albums", "top genres", "reset replay data"),
    ),
    IMPORT(
        "Import", SettingsIndexGroup.LIBRARY, SettingsIndexIcon.IMPORT,
        listOf("playlists", "spotify", "youtube music", "bring playlists"),
    ),
    LANGUAGE(
        "Language", SettingsIndexGroup.APP_INFO, SettingsIndexIcon.LANGUAGE,
        listOf("language"),
    ),
    ABOUT(
        "About", SettingsIndexGroup.APP_INFO, SettingsIndexIcon.ABOUT,
        listOf("version", "deezer client", "sonora", "refreezer", "freezer", "djdoubled", "gpl-3.0", "open-source licenses", "github", "report a bug"),
    ),
    APP_UPDATES(
        "App updates", SettingsIndexGroup.UPDATES, SettingsIndexIcon.UPDATES,
        listOf("installed version", "latest release", "release notes", "check again", "update"),
    );

    internal fun matchesSearch(query: String): Boolean {
        val term = normalizeSettingsSearch(query)
        if (term.isEmpty()) return true
        return normalizeSettingsSearch(title).contains(term) ||
            searchTerms.any { normalizeSettingsSearch(it).contains(term) }
    }
}

internal enum class SettingsIndexIcon {
    ACCOUNT,
    PLAYBACK,
    CONTENT,
    STREAMING,
    APPEARANCE,
    LYRICS,
    DOWNLOADS,
    LOCAL_MUSIC,
    STORAGE,
    REPLAYS,
    IMPORT,
    LANGUAGE,
    ABOUT,
    UPDATES,
}

internal enum class SettingsSubpage(val title: String, val message: String) {
    APP_ICONS("App icons", "Choose a new home-screen icon."),
    LYRICS_PROVIDERS("Lyrics providers", "Choose and order the services Trosic can ask."),
}

private fun normalizeSettingsSearch(value: String): String =
    value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

internal fun settingsDestinationsMatching(query: String): List<SettingsDestination> =
    SettingsDestination.entries.filter { it.matchesSearch(query) }

@Composable
internal fun TrosicSettingsDestinationPage(
    destination: SettingsDestination,
    onBack: () -> Unit,
    preview: PreviewSettings,
    wifiQuality: Int,
    mobileQuality: Int,
    accountName: String?,
    signedIn: Boolean,
    familyEnabled: Boolean,
    familyProfiles: List<FamilyProfile>,
    activeProfileId: String?,
    familyProfilesLoading: Boolean,
    familyProfilesError: String?,
    theme: SettingsTheme,
    musicMode: MusicMode = MusicMode.DEFAULT,
    autoplayEnabled: Boolean,
    playbackAvailable: Boolean,
    onTheme: (SettingsTheme) -> Unit,
    onSleepTimer: (Int) -> Unit,
    onOpenSubpage: (SettingsSubpage) -> Unit,
    onPreview: (PreviewSettings) -> Unit,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
    onMusicMode: (MusicMode) -> Unit = {},
    onSelectFamilyProfile: (String) -> Unit,
    onSignOut: () -> Unit,
    replayHistory: List<ReplayListen> = emptyList(),
    onResetReplayData: () -> Unit = {},
    cacheSizeMb: Long = SettingsFile.CACHE_SIZE_NORMAL_MB,
    onCacheSizeMb: (Long) -> Unit = {},
    onPlayOffline: (SealedStreamCache.PinnedTrack) -> Unit = {},
    downloadQuality: Int = SettingsFile.QUALITY_FLAC,
    onDownloadQuality: (Int) -> Unit = {},
    onPlayDownloaded: (DownloadedTrack) -> Unit = {},
) {
    when (destination) {
        SettingsDestination.REPLAYS -> TrosicReplaySettingsPage(
            onBack = onBack,
            history = replayHistory,
            onReset = onResetReplayData,
        )
        SettingsDestination.APP_UPDATES -> AppUpdatesScreen(onBack = onBack)
        else -> TrosicSettingsPage(title = destination.title, onBack = onBack, translucentBackground = true, backgroundContent = { SettingsBackdrop() }) {
            when (destination) {
                SettingsDestination.PLAYBACK -> PlaybackSettingsContent(
                    preview = preview,
                    autoplayEnabled = autoplayEnabled,
                    playbackAvailable = playbackAvailable,
                    onPreview = onPreview,
                    onSleepTimer = onSleepTimer,
                )
                SettingsDestination.APPEARANCE -> AppearanceSettingsContent(
                    theme = theme,
                    preview = preview,
                    onTheme = onTheme,
                    onPreview = onPreview,
                    onOpenSubpage = onOpenSubpage,
                )
                SettingsDestination.LYRICS -> LyricsSettingsContent(
                    preview = preview,
                    onPreview = onPreview,
                    onOpenSubpage = onOpenSubpage,
                )
                SettingsDestination.ACCOUNT -> AccountSettingsContent(
                    accountName = accountName,
                    signedIn = signedIn,
                    musicMode = musicMode,
                    onMusicMode = onMusicMode,
                    familyEnabled = familyEnabled,
                    familyProfiles = familyProfiles,
                    activeProfileId = activeProfileId,
                    familyProfilesLoading = familyProfilesLoading,
                    familyProfilesError = familyProfilesError,
                    onSelectFamilyProfile = onSelectFamilyProfile,
                    onSignOut = onSignOut,
                )
                SettingsDestination.CONTENT -> ContentSettingsContent(
                    preview = preview,
                    onPreview = onPreview,
                )
                SettingsDestination.STREAMING_QUALITY -> StreamingQualitySettingsContent(
                    wifiQuality = wifiQuality,
                    mobileQuality = mobileQuality,
                    onWifiQuality = onWifiQuality,
                    onMobileQuality = onMobileQuality,
                )
                SettingsDestination.DOWNLOADS -> DownloadsSettingsContent(
                    cacheSizeMb = cacheSizeMb,
                    onPlayOffline = onPlayOffline,
                    downloadQuality = downloadQuality,
                    onDownloadQuality = onDownloadQuality,
                    onPlayDownloaded = onPlayDownloaded,
                )
                SettingsDestination.LOCAL_MUSIC -> LocalMusicSettingsContent()
                SettingsDestination.STORAGE -> StorageSettingsContent(
                    cacheSizeMb = cacheSizeMb,
                    onCacheSizeMb = onCacheSizeMb,
                )
                SettingsDestination.IMPORT -> ImportSettingsContent()
                SettingsDestination.LANGUAGE -> LanguageSettingsContent()
                SettingsDestination.ABOUT -> AboutSettingsContent()
            }
        }
    }
}

@Composable
internal fun TrosicSettingsSubpagePage(
    subpage: SettingsSubpage,
    onBack: () -> Unit,
    preview: PreviewSettings = PreviewSettings(),
    onPreview: (PreviewSettings) -> Unit = {},
) {
    TrosicSettingsPage(title = subpage.title, onBack = onBack, translucentBackground = true, backgroundContent = { SettingsBackdrop() }) {
        when (subpage) {
            SettingsSubpage.APP_ICONS -> AppIconPickerContent()
            SettingsSubpage.LYRICS_PROVIDERS -> LyricsProvidersContent(preview, onPreview)
        }
    }
}

@Composable
internal fun DownloadsSettingsContent(
    cacheSizeMb: Long = SettingsFile.CACHE_SIZE_NORMAL_MB,
    onPlayOffline: (SealedStreamCache.PinnedTrack) -> Unit = {},
    downloadQuality: Int = SettingsFile.QUALITY_FLAC,
    onDownloadQuality: (Int) -> Unit = {},
    onPlayDownloaded: (DownloadedTrack) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<SealedStreamCache.PinnedTrack>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(context, cacheSizeMb, refresh) {
        tracks = withContext(Dispatchers.IO) {
            runCatching {
                SealedStreamCache.get(context, cacheSizeMb * 1024L * 1024L).pinnedTracks()
            }.getOrDefault(emptyList())
        }
        loaded = true
    }
    val activeDownloads by DownloadHub.active.collectAsStateWithLifecycle()
    val downloadedTracks by DownloadRegistry.entries.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text("Download quality", style = TrosicType.settingTitle, color = T.c.t1)
                Text(
                    "Plain audio files saved to Music/Trosic, tagged and playable in any player. Deezer serves what your account allows; a lower quality may come back.",
                    style = TrosicType.settingSub,
                    color = T.c.t2,
                )
                DownloadQualityRow(
                    title = "FLAC",
                    description = "Lossless \u00b7 the largest files",
                    selected = downloadQuality == SettingsFile.QUALITY_FLAC,
                ) { onDownloadQuality(SettingsFile.QUALITY_FLAC) }
                DownloadQualityRow(
                    title = "MP3 320 kbps",
                    description = "High quality \u00b7 far smaller files",
                    selected = downloadQuality == SettingsFile.QUALITY_MP3_320,
                ) { onDownloadQuality(SettingsFile.QUALITY_MP3_320) }
                DownloadQualityRow(
                    title = "MP3 128 kbps",
                    description = "Standard quality \u00b7 the smallest files",
                    selected = downloadQuality == SettingsFile.QUALITY_MP3_128,
                ) { onDownloadQuality(SettingsFile.QUALITY_MP3_128) }
            }
        }
        if (activeDownloads.isNotEmpty()) {
            SettingsCard {
                SettingsCardHeading(
                    "Downloading \u00b7 ${activeDownloads.size}",
                    "Each file lands in Music/Trosic when its download finishes.",
                )
            }
            activeDownloads.forEach { item ->
                val pct = item.progress
                SettingsCard {
                    SettingsCardHeading(
                        item.title?.takeIf { it.isNotBlank() } ?: "Track",
                        listOfNotNull(
                            item.artist?.takeIf { it.isNotBlank() },
                            when {
                                item.state == DownloadState.FAILED -> item.error
                                pct != null -> "${(pct * 100).toInt()}% \u00b7 ${formatStorageBytes(item.downloadedBytes)}"
                                item.state == DownloadState.QUEUED -> "Queued"
                                else -> formatStorageBytes(item.downloadedBytes)
                            },
                        ).joinToString(" \u00b7 "),
                    )
                    if (item.state == DownloadState.DOWNLOADING) {
                        Box(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                        ) {
                            val pct = item.progress
                            if (pct != null) {
                                LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                        SettingsCardDivider()
                        SettingsActionRow(
                            title = "Cancel download",
                            description = "",
                            onClick = { DownloadHub.cancel(item.trackId) },
                            danger = true,
                        )
                    } else if (item.state == DownloadState.FAILED) {
                        SettingsCardDivider()
                        SettingsActionRow(
                            title = "Retry download",
                            description = "Try this download again.",
                            onClick = { DownloadHub.retry(item.trackId) },
                        )
                        SettingsCardDivider()
                        SettingsActionRow(
                            title = "Remove",
                            description = "",
                            onClick = { DownloadHub.cancel(item.trackId) },
                            danger = true,
                        )
                    } else {
                        SettingsCardDivider()
                        SettingsActionRow(
                            title = "Cancel download",
                            description = "",
                            onClick = { DownloadHub.cancel(item.trackId) },
                            danger = true,
                        )
                    }
                }
            }
        }
        SettingsCard {
            SettingsCardHeading(
                "Downloaded files \u00b7 ${downloadedTracks.size}",
                "Plain audio files in Music/Trosic that any player can open.",
            )
        }
        if (downloadedTracks.isEmpty()) {
            SettingsCard {
                SettingsCardHeading(
                    "No downloads yet",
                    "Open a track\u2019s options and choose Download.",
                )
            }
        }
        downloadedTracks.forEach { entry ->
            SettingsCard {
                SettingsCardHeading(
                    entry.title?.takeIf { it.isNotBlank() } ?: "Track",
                    listOfNotNull(
                        entry.artist?.takeIf { it.isNotBlank() },
                        entry.format?.let { downloadFormatLabel(it) },
                        formatStorageBytes(entry.sizeBytes),
                    ).joinToString(" \u00b7 "),
                )
                SettingsCardDivider()
                SettingsActionRow(
                    title = "Play",
                    description = "Play this downloaded file.",
                    onClick = { onPlayDownloaded(entry) },
                )
                SettingsCardDivider()
                SettingsActionRow(
                    title = "Delete download",
                    description = "Remove the file from Music/Trosic.",
                    onClick = { DownloadHub.deleteDownloaded(entry.trackId) },
                    danger = true,
                )
            }
        }
        SettingsCard {
            SettingsCardHeading(
                if (!loaded) "Loading offline tracks…" else "Offline tracks · ${tracks.size}",
                "Saved inside Trosic as encrypted, app-private audio. These tracks are playable offline in Trosic; they are not exported audio files.",
            )
        }
        if (tracks.isEmpty() && loaded) {
            SettingsCard {
                SettingsCardHeading("No offline tracks yet", "Open a track’s options and choose Download for offline.")
            }
        }
        tracks.forEach { track ->
            SettingsCard {
                SettingsCardHeading(
                    track.title,
                    listOf(track.artist, formatStorageBytes(track.fileSize)).filter(String::isNotBlank).joinToString(" · "),
                )
                SettingsCardDivider()
                SettingsActionRow(
                    title = "Play offline",
                    description = "Play this saved track without a network connection.",
                    onClick = { onPlayOffline(track) },
                )
                SettingsCardDivider()
                SettingsActionRow(
                    title = "Remove download",
                    description = "",
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                SealedStreamCache.get(context, cacheSizeMb * 1024L * 1024L).removePinned(track.id)
                            }
                            refresh++
                        }
                    },
                    danger = true,
                )
            }
        }
    }
}

@Composable
internal fun LocalMusicSettingsContent() {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SettingsCard {
            SettingsCardHeading(
                "Local music is not wired up yet",
                "These entries describe planned library options. This page does not scan or play device audio.",
            )
        }
        SettingsCard {
            SettingsPlannedRow("All audio folders", "Include audio from all available folders.")
            SettingsCardDivider()
            SettingsPlannedRow("Choose folders", "Select which device folders the library should scan.")
            SettingsCardDivider()
            SettingsPlannedRow("Filter non-music audio", "Exclude non-music audio from the library.")
            SettingsCardDivider()
            SettingsPlannedRow("Rescan library", "Find newly added or changed audio files.")
        }
    }
}

private data class PhaseFourStorageUsage(
    val cachedAudioEntries: Int,
    val cachedAudioBytes: Long,
    val metadataBytes: Long,
)

private fun phaseFourStorageUsage(context: android.content.Context): PhaseFourStorageUsage {
    val entries = File(context.filesDir, "stream-vault").listFiles().orEmpty()
        .filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".part") && !it.name.endsWith(".tmp") }
    val metadata = File(context.cacheDir, METADATA_CACHE_FILE_NAME)
    return PhaseFourStorageUsage(
        cachedAudioEntries = entries.size,
        cachedAudioBytes = entries.sumOf(File::length),
        metadataBytes = metadata.takeIf(File::isFile)?.length() ?: 0L,
    )
}

private fun formatStorageBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
internal fun StorageSettingsContent(
    cacheSizeMb: Long,
    onCacheSizeMb: (Long) -> Unit,
) {
    val context = LocalContext.current
    var usage by remember { mutableStateOf<PhaseFourStorageUsage?>(null) }
    LaunchedEffect(context) {
        usage = withContext(Dispatchers.IO) { phaseFourStorageUsage(context) }
    }
    val sliderState = rememberSliderState(
        value = cacheSizeMb.toFloat().coerceIn(50f, 512f),
        trackRange = 50f..512f,
    )
    LaunchedEffect(cacheSizeMb) {
        sliderState.value = cacheSizeMb.toFloat().coerceIn(50f, 512f)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text("Song cache limit", style = TrosicType.settingTitle, color = T.c.t1)
                Text("${sliderState.value.roundToInt()} MB", style = TrosicType.settingSub, color = T.c.t2)
                Slider(
                    state = sliderState,
                    onValueChange = { sliderState.value = it },
                    onValueChangeFinished = { onCacheSizeMb(sliderState.value.roundToInt().toLong()) },
                )
                Text(
                    "Sets the automatic encrypted playback-cache limit. The running playback service may keep its current limit until it restarts.",
                    style = TrosicType.settingSub,
                    color = T.c.t3,
                )
            }
        }
        SettingsCard {
            SettingsCardHeading(
                "Audio cache and offline saves",
                usage?.let { "${it.cachedAudioEntries} entries · ${formatStorageBytes(it.cachedAudioBytes)}. Saved tracks stay encrypted inside Trosic." }
                    ?: "Reading cache size…",
            )
            SettingsCardDivider()
            SettingsCardHeading(
                "Metadata cache",
                usage?.let { formatStorageBytes(it.metadataBytes) } ?: "Reading cache size…",
            )
        }
        SettingsCard {
            SettingsPlannedRow("Clear song cache", "Cache clearing is not wired up to this page yet.")
            SettingsCardDivider()
            SettingsPlannedRow("Clear image cache", "Image-cache clearing is not wired up yet.")
        }
    }
}

@Composable
private fun SettingsPlannedRow(title: String, description: String) {
    SettingsCardHeading(title, "Not wired up yet · $description")
}

@Composable
internal fun ImportSettingsContent() {
    SettingsCard {
        Text(
            "Playlist imports from Spotify, YouTube Music, and other sources are coming soon.",
            style = TrosicType.settingSub,
            color = T.c.t2,
            modifier = Modifier.fillMaxWidth().padding(Spacing.md),
        )
    }
}

@Composable
internal fun LanguageSettingsContent() {
    SettingsCard {
        Text(
            "Language options are coming soon.",
            style = TrosicType.settingSub,
            color = T.c.t2,
            modifier = Modifier.fillMaxWidth().padding(Spacing.md),
        )
    }
}

@Composable
internal fun AboutSettingsContent() {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text("A Deezer client for your own account", style = TrosicType.settingTitle, color = T.c.t1)
                Text("Version ${BuildConfig.VERSION_NAME}", style = TrosicType.settingSub, color = T.c.t2)
            }
        }
        SettingsCard {
            SettingsCardHeading("Credits", "Sonora; ReFreezer and Freezer by DJDoubleD.")
        }
        SettingsCard {
            SettingsCardHeading("Open-source licenses", "GPL-3.0")
            SettingsActionRow(
                title = "View GPL-3.0 license",
                description = "",
                onClick = { openAboutLink(context, ABOUT_LICENSE_URL) },
            )
        }
        SettingsCard {
            SettingsActionRow(
                title = "GitHub",
                description = "github.com/chiok999/trosic",
                onClick = { openAboutLink(context, ABOUT_GITHUB_URL) },
            )
            SettingsCardDivider()
            SettingsActionRow(
                title = "Report a bug",
                description = "Open a new issue on GitHub.",
                onClick = { openAboutLink(context, ABOUT_BUG_URL) },
            )
        }
    }
}

private fun openAboutLink(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.fold(
        onSuccess = {},
        onFailure = {
            android.util.Log.w("Trosic", "Could not open the requested link", it)
            Unit
        },
    )
}

private const val ABOUT_GITHUB_URL = "https://github.com/chiok999/trosic"
private const val ABOUT_LICENSE_URL = "https://github.com/chiok999/trosic/blob/main/LICENSE"
private const val ABOUT_BUG_URL = "https://github.com/chiok999/trosic/issues/new"

@Composable
private fun PlaybackSettingsContent(
    preview: PreviewSettings,
    autoplayEnabled: Boolean,
    playbackAvailable: Boolean,
    onPreview: (PreviewSettings) -> Unit,
    onSleepTimer: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            if (playbackAvailable) {
                SettingsSwitchRow(
                    title = "Autoplay",
                    description = "Repeat the queue when it reaches the end.",
                    checked = autoplayEnabled,
                    onCheckedChange = { onPreview(preview.copy(autoplay = it)) },
                )
                SettingsCardDivider()
                SettingsSwitchRow(
                    title = "Normalize volume",
                    description = "Apply Deezer track gain to reduce loudness differences.",
                    checked = preview.normalize,
                    onCheckedChange = { onPreview(preview.copy(normalize = it)) },
                )
            } else {
                SettingsCardHeading(
                    title = "Player controls unavailable",
                    description = "Connect to the playback service to change autoplay and volume normalization.",
                )
            }
        }

        SettingsCard {
            SettingsSwitchRow(
                title = "Haptic feedback",
                description = "Use touch feedback for supported playback controls.",
                checked = preview.haptics,
                onCheckedChange = { onPreview(preview.copy(haptics = it)) },
            )
        }

        if (playbackAvailable) {
            SettingsCard {
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.md)) {
                    Text("Sleep timer", style = TrosicType.settingTitle, color = T.c.t1)
                    Text(
                        "Pause playback after the selected interval.",
                        style = TrosicType.settingSub,
                        color = T.c.t3,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
                listOf(0, 15, 30, 45, 60).forEachIndexed { index, minutes ->
                    if (index > 0) SettingsCardDivider()
                    SettingsActionRow(
                        title = if (minutes == 0) "Off" else "$minutes minutes",
                        description = if (minutes == 0) "Cancel the active sleep timer." else "",
                        onClick = { onSleepTimer(minutes) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettingsContent(
    theme: SettingsTheme,
    preview: PreviewSettings,
    onTheme: (SettingsTheme) -> Unit,
    onPreview: (PreviewSettings) -> Unit,
    onOpenSubpage: (SettingsSubpage) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Text("Theme", style = TrosicType.settingTitle, color = T.c.t1)
                TrosicSegmentedControl(
                    options = listOf("System", "Light", "Dark"),
                    selected = when (theme) {
                        SettingsTheme.SYSTEM -> "System"
                        SettingsTheme.LIGHT -> "Light"
                        SettingsTheme.DARK -> "Dark"
                    },
                    onSelected = { value ->
                        onTheme(
                            when (value) {
                                "System" -> SettingsTheme.SYSTEM
                                "Light" -> SettingsTheme.LIGHT
                                else -> SettingsTheme.DARK
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        SettingsAccentCard(
            title = "Light theme accent",
            dark = false,
            selectedId = preview.lightAccentId,
            onSelected = { onPreview(preview.copy(lightAccentId = it)) },
        )
        SettingsAccentCard(
            title = "Dark theme accent",
            dark = true,
            selectedId = preview.darkAccentId,
            onSelected = { onPreview(preview.copy(darkAccentId = it)) },
        )

        SettingsCard {
            SettingsSwitchRow(
                title = "Reduce motion",
                description = "Use reduced animation throughout the app.",
                checked = preview.reduceMotion,
                onCheckedChange = { onPreview(preview.copy(reduceMotion = it)) },
            )
        }

        SettingsCard {
            SettingsActionRow(
                title = "App icons",
                description = "Choose from ten new 3D Trosic icons.",
                onClick = { onOpenSubpage(SettingsSubpage.APP_ICONS) },
            )
        }
    }
}

@Composable
private fun SettingsAccentCard(
    title: String,
    dark: Boolean,
    selectedId: String,
    onSelected: (String) -> Unit,
) {
    SettingsCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(
                title,
                style = TrosicType.settingTitle,
                color = T.c.t1,
                modifier = Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.md),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                accentChoices(dark).forEach { accent ->
                    val selected = accent.id == selectedId
                    val shape = RoundedCornerShape(Radius.control)
                    Column(
                        modifier = Modifier
                            .widthIn(min = 58.dp)
                            .selectable(selected = selected, role = Role.RadioButton) {
                                onSelected(accent.id)
                            }
                            .semantics { contentDescription = "$title ${accent.label}" }
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) T.c.brand else T.c.line,
                                shape = shape,
                            )
                            .clip(shape)
                            .background(if (selected) T.c.brandWash else T.c.s1)
                            .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Box(
                            Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(accent.brand)
                                .border(1.dp, T.c.line, CircleShape),
                        )
                        Text(accent.label, style = TrosicType.settingSub, color = T.c.t2, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(Spacing.xs))
        }
    }
}

@Composable
private fun LyricsSettingsContent(
    preview: PreviewSettings,
    onPreview: (PreviewSettings) -> Unit,
    onOpenSubpage: (SettingsSubpage) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            SettingsSwitchRow(
                title = "Enable lyrics",
                description = "Look up and show lyrics in the player. This contacts the selected lyric services while a track is playing.",
                checked = preview.lyricsEnabled,
                onCheckedChange = { onPreview(preview.copy(lyricsEnabled = it)) },
            )
        }
        SettingsCard {
            SettingsSwitchRow(
                title = "Fetch lyrics online",
                description = "Allow lyric providers to search for new sheets. When off, lyrics already cached for a track remain available.",
                checked = preview.lyricsOnlineLookupEnabled,
                onCheckedChange = { onPreview(preview.copy(lyricsOnlineLookupEnabled = it)) },
            )
        }
        SettingsCard {
            SettingsSwitchRow(
                title = "Prefer word-by-word lyrics",
                description = "When on, a word-timed sheet wins even from a provider lower in your order. When off, the first provider in your order that has synced lyrics is used.",
                checked = preview.lyricsPreferWordSynced,
                onCheckedChange = { onPreview(preview.copy(lyricsPreferWordSynced = it)) },
            )
        }
        SettingsCard {
            SettingsActionRow(
                title = "Lyrics providers",
                description = preview.lyricsEnabledSources.sortedBy { preview.lyricsSourceOrder.indexOf(it) }
                    .joinToString(", ").ifEmpty { "No providers enabled" },
                onClick = { onOpenSubpage(SettingsSubpage.LYRICS_PROVIDERS) },
            )
        }
        SettingsCard {
            SettingsCardHeading(
                title = "Full-page lyrics appearance",
                description = "Open full-page lyrics from the player and tap the handle to choose an animated gradient, browse palettes, or create your own. The artwork-flip lyrics face remains available too.",
            )
        }
    }
}

private val lyricsProviderDescriptions = mapOf(
    "lrc.red" to "Apple Music · word-timed TTML",
    "Apple Music" to "Apple Music · Binimum catalogue",
    "BetterLyrics" to "Apple Music · word-timed lyrics",
    "LyricsPlus" to "Aggregated lyrics · timing varies by result",
    "Deezer" to "Deezer catalogue lyrics",
    "LRCLIB" to "Community LRC and plain lyrics",
    "NetEase" to "NetEase Cloud Music lyrics",
    "KuGou" to "KuGou line-synced lyrics",
    "Unison" to "Community-contributed lyrics",
)

@Composable
private fun LyricsProvidersContent(
    preview: PreviewSettings,
    onPreview: (PreviewSettings) -> Unit,
) {
    val order = preview.lyricsSourceOrder.filter { it in LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            SettingsCardHeading(
                title = "Provider priority",
                description = "Drag a source to change its priority. Word-timed matches rank ahead of line-synced matches, as in Sonora.",
            )
            order.forEachIndexed { index, source ->
                if (index > 0) SettingsCardDivider()
                LyricsProviderSettingRow(
                    source = source,
                    index = index,
                    enabled = source in preview.lyricsEnabledSources,
                    onEnabled = { checked ->
                        val next = if (checked) preview.lyricsEnabledSources + source
                            else preview.lyricsEnabledSources - source
                        onPreview(preview.copy(lyricsEnabledSources = next))
                    },
                    onMove = { direction ->
                        val target = (index + direction).coerceIn(0, order.lastIndex)
                        if (target != index) {
                            val reordered = order.toMutableList().apply {
                                add(target, removeAt(index))
                            }
                            onPreview(preview.copy(lyricsSourceOrder = reordered))
                        }
                    },
                )
            }
        }
        SettingsCard {
            SettingsActionRow(
                title = "Restore default order and sources",
                description = "Enable all supported sources and restore the Apple-first priority.",
                onClick = {
                    onPreview(
                        preview.copy(
                            lyricsEnabledSources = LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER.toSet(),
                            lyricsSourceOrder = LyricsPreferences.DEFAULT_LYRICS_SOURCE_ORDER,
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun LyricsProviderSettingRow(
    source: String,
    index: Int,
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    var dragRemainder by remember(source) { mutableFloatStateOf(0f) }
    val currentMove by rememberUpdatedState(onMove)
    val dragThreshold = with(LocalDensity.current) { 38.dp.toPx() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(source) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { dragRemainder = 0f },
                    onDragEnd = { dragRemainder = 0f },
                    onDragCancel = { dragRemainder = 0f },
                    onDrag = { change, amount ->
                        change.consume()
                        dragRemainder += amount.y
                        if (dragRemainder > dragThreshold) {
                            currentMove(1)
                            dragRemainder -= dragThreshold
                        } else if (dragRemainder < -dragThreshold) {
                            currentMove(-1)
                            dragRemainder += dragThreshold
                        }
                    },
                )
            }
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text("${index + 1}. ${sourceLabel(source)}", style = TrosicType.settingTitle, color = T.c.t1)
            Text(lyricsProviderDescriptions[source].orEmpty(), style = TrosicType.settingSub, color = T.c.t3)
        }
        Text("↕", style = TrosicType.settingSub, color = T.c.t3)
        Box(
            Modifier
                .semantics { contentDescription = "Enable ${sourceLabel(source)} lyrics" }
                .toggleable(value = enabled, role = Role.Switch, onValueChange = onEnabled),
        ) {
            TrosicToggle(checked = enabled)
        }
    }
}

private fun sourceLabel(source: String): String = when (source) {
    "lrc.red" -> "lrc.red"
    "Apple Music" -> "Apple Music via Binimum"
    "Deezer" -> "Deezer"
    "LRCLIB" -> "LRCLIB"
    "NetEase" -> "NetEase"
    "KuGou" -> "KuGou"
    else -> source
}

internal fun streamingQualityLabel(value: Int): String = when (value) {
    SettingsFile.QUALITY_ASK -> "Auto"
    SettingsFile.QUALITY_MP3_128 -> "Balanced"
    SettingsFile.QUALITY_FLAC -> "HiFi"
    else -> "High"
}

internal fun streamingQualityValue(label: String): Int = when (label) {
    "Auto" -> SettingsFile.QUALITY_ASK
    "Balanced" -> SettingsFile.QUALITY_MP3_128
    "HiFi" -> SettingsFile.QUALITY_FLAC
    "High" -> SettingsFile.QUALITY_MP3_320
    else -> throw IllegalArgumentException("Unknown streaming quality option: $label")
}

private val STREAMING_QUALITY_OPTIONS = listOf("Auto", "Balanced", "High", "HiFi")

@Composable
private fun ContentSettingsContent(
    preview: PreviewSettings,
    onPreview: (PreviewSettings) -> Unit,
) {
    SettingsCard {
        SettingsSwitchRow(
            title = "Allow explicit content",
            description = "Hide tracks marked [E] from lists, search, and playback when off.",
            checked = preview.explicit,
            onCheckedChange = { onPreview(preview.copy(explicit = it)) },
        )
    }
}

@Composable
private fun MusicModeSelector(
    mode: MusicMode,
    onMode: (MusicMode) -> Unit,
) {
    var pendingMode by remember { mutableStateOf<MusicMode?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                SettingsCardHeading(
                    title = "Music mode",
                    description = "Your Deezer account stays signed in when you switch. Lyrics networking is controlled separately.",
                )
                TrosicSegmentedControl(
                    options = listOf("Online", "Local Music", "Hybrid"),
                    selected = when (mode) {
                        MusicMode.ONLINE -> "Online"
                        MusicMode.LOCAL_MUSIC -> "Local Music"
                        MusicMode.HYBRID -> "Hybrid"
                    },
                    onSelected = { selected ->
                        val requested = when (selected) {
                            "Online" -> MusicMode.ONLINE
                            "Local Music" -> MusicMode.LOCAL_MUSIC
                            else -> MusicMode.HYBRID
                        }
                        if (requested != mode) pendingMode = requested
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        SettingsCard {
            SettingsCardHeading(
                title = when (mode) {
                    MusicMode.ONLINE -> "Deezer online catalog"
                    MusicMode.LOCAL_MUSIC -> "Device music and pinned downloads"
                    MusicMode.HYBRID -> "Deezer and local music"
                },
                description = when (mode) {
                    MusicMode.ONLINE -> "Browse, search and stream Deezer."
                    MusicMode.LOCAL_MUSIC -> "Deezer browse and stream requests are suppressed. Lyrics networking remains controlled separately."
                    MusicMode.HYBRID -> "Use the Deezer catalog, device music and pinned downloads together."
                },
            )
        }
    }

    pendingMode?.let { requested ->
        val requestedName = when (requested) {
            MusicMode.ONLINE -> "Online"
            MusicMode.LOCAL_MUSIC -> "Local Music"
            MusicMode.HYBRID -> "Hybrid"
        }
        AlertDialog(
            onDismissRequest = { pendingMode = null },
            title = { Text("Switch to $requestedName?") },
            text = {
                Text(
                    when (requested) {
                        MusicMode.ONLINE -> "Deezer pages and content will be shown again. Your account stays signed in."
                        MusicMode.LOCAL_MUSIC -> "You will see local/offline Home, Explore, Library, and Favorites. Deezer stays signed in but its pages are hidden."
                        MusicMode.HYBRID -> "Deezer and device music will both be available. Your account stays signed in."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingMode = null
                    onMode(requested)
                }) { Text("Switch") }
            },
            dismissButton = {
                TextButton(onClick = { pendingMode = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun StreamingQualitySettingsContent(
    wifiQuality: Int,
    mobileQuality: Int,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            SettingsQualitySelector(
                title = "Wi-Fi",
                selected = streamingQualityLabel(wifiQuality),
                onSelected = { onWifiQuality(streamingQualityValue(it)) },
            )
        }
        SettingsCard {
            SettingsQualitySelector(
                title = "Mobile data",
                selected = streamingQualityLabel(mobileQuality),
                onSelected = { onMobileQuality(streamingQualityValue(it)) },
            )
        }
        Text(
            "Saved on this device. HiFi uses more data and may require a Deezer plan that includes it.",
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.padding(horizontal = Spacing.xs),
        )
    }
}

@Composable
private fun SettingsQualitySelector(
    title: String,
    selected: String,
    onSelected: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(title, style = TrosicType.settingTitle, color = T.c.t1)
        TrosicSegmentedControl(
            options = STREAMING_QUALITY_OPTIONS,
            selected = selected,
            onSelected = onSelected,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AccountSettingsContent(
    accountName: String?,
    signedIn: Boolean,
    musicMode: MusicMode,
    onMusicMode: (MusicMode) -> Unit,
    familyEnabled: Boolean,
    familyProfiles: List<FamilyProfile>,
    activeProfileId: String?,
    familyProfilesLoading: Boolean,
    familyProfilesError: String?,
    onSelectFamilyProfile: (String) -> Unit,
    onSignOut: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        SettingsCard {
            SettingsCardHeading(
                title = "Deezer account",
                description = accountName?.takeIf(String::isNotBlank) ?: "Account name unavailable",
            )
        }

        MusicModeSelector(mode = musicMode, onMode = onMusicMode)

        if (familyEnabled) {
            SettingsCard {
                Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.md)) {
                    Text("Family profiles", style = TrosicType.settingTitle, color = T.c.t1)
                    when {
                        familyProfilesLoading -> Text(
                            "Loading profiles…",
                            style = TrosicType.settingSub,
                            color = T.c.t3,
                            modifier = Modifier.padding(top = Spacing.xs),
                        )
                        familyProfilesError != null -> Text(
                            familyProfilesError,
                            style = TrosicType.settingSub,
                            color = T.c.danger,
                            modifier = Modifier.padding(top = Spacing.xs),
                        )
                        familyProfiles.isEmpty() -> Text(
                            "No switchable profiles were returned by Deezer.",
                            style = TrosicType.settingSub,
                            color = T.c.t3,
                            modifier = Modifier.padding(top = Spacing.xs),
                        )
                    }
                }
                if (!familyProfilesLoading && familyProfilesError == null) {
                    familyProfiles.forEachIndexed { index, profile ->
                        SettingsFamilyProfileRow(
                            profile = profile,
                            selected = profile.id == activeProfileId,
                            onClick = if (profile.id == activeProfileId) null else {
                                { onSelectFamilyProfile(profile.id) }
                            },
                        )
                        if (index != familyProfiles.lastIndex) SettingsCardDivider()
                    }
                }
            }
        }

        if (signedIn) {
            SettingsCard {
                SettingsActionRow(
                    title = "Sign out",
                    description = "Remove this Deezer account from this device.",
                    onClick = onSignOut,
                    danger = true,
                )
            }
        }
    }
}

@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Radius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(T.c.glassFill)
            .border(1.dp, T.c.glassHairline, shape),
        content = content,
    )
}

@Composable
private fun SettingsCardHeading(title: String, description: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(title, style = TrosicType.settingTitle, color = T.c.t1)
        Text(description, style = TrosicType.settingSub, color = T.c.t3)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = TrosicType.settingTitle, color = T.c.t1)
            Text(description, style = TrosicType.settingSub, color = T.c.t3)
        }
        TrosicToggle(checked)
    }
}

@Composable
private fun SettingsChoiceRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = TrosicType.settingTitle, color = T.c.t1)
            Text(description, style = TrosicType.settingSub, color = T.c.t3)
        }
        if (selected) Text("Selected", style = TrosicType.settingSub, color = T.c.brand)
    }
}

@Composable
private fun SettingsFamilyProfileRow(
    profile: FamilyProfile,
    selected: Boolean,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(role = Role.Button, onClick = onClick),
            )
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(profile.name, style = TrosicType.settingTitle, color = T.c.t1, modifier = Modifier.weight(1f))
        if (selected) Text("Current", style = TrosicType.settingSub, color = T.c.t3)
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    description: String,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = TrosicType.settingTitle, color = if (danger) T.c.danger else T.c.t1)
            if (description.isNotBlank()) {
                Text(description, style = TrosicType.settingSub, color = T.c.t3)
            }
        }
        TrosicIcon("right", size = 16.dp, tint = T.c.t3, contentDescription = null)
    }
}

@Composable
private fun SettingsCardDivider() {
    Spacer(
        Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = Spacing.md)
            .height(1.dp)
            .background(T.c.line),
    )
}

@Composable
internal fun TrosicSettingsIndexScreen(onOpen: (SettingsDestination) -> Unit) {
    val searchState = rememberTextFieldState()
    val query = searchState.text.toString()
    val visible = settingsDestinationsMatching(query).toSet()

    Column(Modifier.fillMaxWidth()) {
        SettingsSearchField(
            state = searchState,
            modifier = Modifier.padding(bottom = Spacing.lg),
        )

        val groupOrder = listOf(
            SettingsIndexGroup.ACCOUNT,
            SettingsIndexGroup.PLAYBACK_AND_CONTENT,
            SettingsIndexGroup.PERSONALIZATION,
            SettingsIndexGroup.LIBRARY,
            SettingsIndexGroup.APP_INFO,
            SettingsIndexGroup.UPDATES,
        )
        var displayedGroup = false
        groupOrder.forEach { group ->
            val rows = SettingsDestination.entries.filter { it.group == group && it in visible }
            if (rows.isNotEmpty()) {
                if (displayedGroup) Spacer(Modifier.height(Spacing.lg))
                SettingsIndexCard(rows = rows, onOpen = onOpen)
                displayedGroup = true
            }
        }

        if (visible.isEmpty()) {
            Text(
                "No settings found",
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xxl),
            )
        }
    }
}

@Composable
private fun SettingsSearchField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(Radius.control))
            .background(T.c.glassFill)
            .border(1.dp, T.c.glassHairline, RoundedCornerShape(Radius.control))
            .padding(horizontal = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        TrosicIcon("search", size = 20.dp, tint = T.c.t3)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) {
                Text("Search settings", style = TrosicType.settingTitle, color = T.c.t3)
            }
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TrosicType.settingTitle.copy(color = T.c.t1),
                cursorBrush = SolidColor(T.c.brand),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Search settings" },
            )
        }
        if (state.text.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { state.edit { replace(0, length, "") } },
                contentAlignment = Alignment.Center,
            ) {
                TrosicIcon("x", size = 16.dp, tint = T.c.t2, contentDescription = "Clear search")
            }
        }
    }
}

@Composable
private fun SettingsIndexCard(
    rows: List<SettingsDestination>,
    onOpen: (SettingsDestination) -> Unit,
) {
    val shape = RoundedCornerShape(Radius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(T.c.glassFill)
            .border(1.dp, T.c.glassHairline, shape),
    ) {
        rows.forEachIndexed { index, destination ->
            SettingsIndexRow(destination = destination, onClick = { onOpen(destination) })
            if (index != rows.lastIndex) {
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 56.dp, end = Spacing.md)
                        .height(1.dp)
                        .background(T.c.line),
                )
            }
        }
    }
}

@Composable
private fun SettingsIndexRow(destination: SettingsDestination, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${destination.title} settings" }
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        SettingsMenuIcon(destination.icon)
        Text(
            destination.title,
            style = TrosicType.settingTitle,
            color = T.c.t1,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TrosicIcon("right", size = 16.dp, tint = T.c.t3, contentDescription = null)
    }
}

@Composable
private fun SettingsMenuIcon(icon: SettingsIndexIcon) {
    val tint = T.c.t2
    when (icon) {
        SettingsIndexIcon.ACCOUNT -> TrosicIcon("user", size = 22.dp, tint = tint)
        SettingsIndexIcon.PLAYBACK -> Box(
            Modifier.size(24.dp).border(1.5.dp, tint, CircleShape),
            contentAlignment = Alignment.Center,
        ) { TrosicIcon("play", size = 12.dp, tint = tint) }
        SettingsIndexIcon.CONTENT -> Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(Radius.micro)).border(1.5.dp, tint, RoundedCornerShape(Radius.micro)),
            contentAlignment = Alignment.Center,
        ) { Text("E", style = TrosicType.fullLabel, color = tint) }
        SettingsIndexIcon.STREAMING -> SettingsLineGlyph(icon, tint)
        SettingsIndexIcon.APPEARANCE -> SettingsLineGlyph(icon, tint)
        SettingsIndexIcon.LYRICS -> TrosicIcon("list", size = 22.dp, tint = tint)
        SettingsIndexIcon.DOWNLOADS -> Box(
            Modifier.size(24.dp).border(1.5.dp, tint, CircleShape),
            contentAlignment = Alignment.Center,
        ) { TrosicIcon("dl", size = 14.dp, tint = tint) }
        SettingsIndexIcon.LOCAL_MUSIC -> Box(Modifier.size(24.dp)) {
            TrosicIcon("home", size = 22.dp, tint = tint)
            TrosicIcon(
                "music",
                modifier = Modifier.align(Alignment.BottomEnd).background(T.c.s1, CircleShape),
                size = 10.dp,
                tint = tint,
            )
        }
        SettingsIndexIcon.STORAGE -> SettingsLineGlyph(icon, tint)
        SettingsIndexIcon.REPLAYS -> TrosicIcon("repeat", size = 22.dp, tint = tint)
        SettingsIndexIcon.IMPORT -> SettingsLineGlyph(icon, tint)
        SettingsIndexIcon.LANGUAGE -> SettingsLineGlyph(icon, tint)
        SettingsIndexIcon.ABOUT -> SettingsLineGlyph(icon, tint)
        SettingsIndexIcon.UPDATES -> TrosicIcon("dl", size = 22.dp, tint = tint)
    }
}

@Composable
private fun SettingsLineGlyph(icon: SettingsIndexIcon, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        drawSettingsGlyph(icon, color)
    }
}

private fun DrawScope.drawSettingsGlyph(icon: SettingsIndexIcon, color: Color) {
    val unit = size.minDimension / 24f
    val strokeWidth = 1.8.dp.toPx()
    fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
        drawLine(color, point(x1, y1), point(x2, y2), strokeWidth, cap = StrokeCap.Round)
    }
    fun path(points: List<Pair<Float, Float>>, close: Boolean = false) {
        val shape = Path().apply {
            moveTo(point(points.first().first, points.first().second).x, point(points.first().first, points.first().second).y)
            points.drop(1).forEach { (x, y) -> lineTo(point(x, y).x, point(x, y).y) }
            if (close) this.close()
        }
        drawPath(shape, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    when (icon) {
        SettingsIndexIcon.STREAMING -> listOf(5f to 12f, 8f to 8f, 11f to 4f, 14f to 9f, 17f to 5f, 20f to 12f).forEach { (x, height) ->
            line(x, 12f - height / 2f, x, 12f + height / 2f)
        }
        SettingsIndexIcon.APPEARANCE -> {
            path(listOf(5f to 19f, 7f to 14f, 15f to 6f, 18f to 9f, 10f to 17f, 5f to 19f))
            line(14f, 7f, 17f, 10f)
            line(4f, 20f, 9f, 19f)
        }
        SettingsIndexIcon.STORAGE -> {
            val rect = Rect(point(3f, 6f), point(21f, 18f))
            drawRoundRect(color, rect.topLeft, rect.size, androidx.compose.ui.geometry.CornerRadius(2f * unit), style = Stroke(strokeWidth))
            line(4f, 13f, 20f, 13f)
            drawCircle(color, radius = 0.8f * unit, center = point(7f, 16f))
            drawCircle(color, radius = 0.8f * unit, center = point(11f, 16f))
            drawCircle(color, radius = 0.8f * unit, center = point(15f, 16f))
        }
        SettingsIndexIcon.IMPORT -> {
            path(listOf(4f to 14f, 4f to 19f, 20f to 19f, 20f to 14f))
            line(12f, 4f, 12f, 14f)
            line(8f, 10f, 12f, 14f)
            line(16f, 10f, 12f, 14f)
        }
        SettingsIndexIcon.LANGUAGE -> {
            drawCircle(color, radius = 9f * unit, center = point(12f, 12f), style = Stroke(strokeWidth))
            drawOval(
                color,
                topLeft = point(8f, 3.5f),
                size = Size(8f * unit, 17f * unit),
                style = Stroke(strokeWidth),
            )
            line(3f, 12f, 21f, 12f)
            line(5f, 7.5f, 19f, 7.5f)
            line(5f, 16.5f, 19f, 16.5f)
        }
        SettingsIndexIcon.ABOUT -> {
            drawCircle(color, radius = 9f * unit, center = point(12f, 12f), style = Stroke(strokeWidth))
            drawCircle(color, radius = 1f * unit, center = point(12f, 7.5f))
            line(12f, 11f, 12f, 16.5f)
        }
        else -> Unit
    }
}


@Composable
private fun DownloadQualityRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.control))
            .background(if (pressed) T.c.s2 else Color.Transparent)
            .clickable(source, indication = null, onClick = onClick)
            .padding(horizontal = Spacing.base, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.step14),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.action, color = T.c.t1, maxLines = 1)
            Text(
                description,
                style = TrosicType.rowSub,
                color = T.c.t3,
                maxLines = 1,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        if (selected) {
            TrosicIcon("check", size = 18.dp, tint = T.c.brand)
        }
    }
}

private fun downloadFormatLabel(format: String): String = when {
    format.contains("FLAC", ignoreCase = true) -> "FLAC"
    format.contains("320") -> "MP3 320 kbps"
    format.contains("128") -> "MP3 128 kbps"
    else -> format
}
