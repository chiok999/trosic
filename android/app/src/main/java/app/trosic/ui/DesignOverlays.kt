package app.trosic.ui

import android.content.Intent
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.media3.common.MediaItem
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.trosic.TrosicApp
import app.trosic.core.deezer.FamilyProfile
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.deezer.Track
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface DesignSheet {
    data object Settings : DesignSheet
    data class Section(val key: String, val title: String) : DesignSheet
    data class TrackActions(val track: Track) : DesignSheet
    /** A queued entry. The screen resolves its current index when an action is chosen. */
    data class QueueActions(val item: MediaItem) : DesignSheet
    data object SleepTimer : DesignSheet
}

/** Shared bottom-sheet host, with explicit height, insets, scrim and spring curve from the spec. */
@Composable
internal fun BoxScope.TrosicBottomSheet(
    visible: Boolean,
    title: String?,
    onDismiss: () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val motion = designMotionDuration(340)
    val sheetBorder = T.c.line2
    val scrimAlpha by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = tween(designMotionDuration(220)),
        label = "sheetScrim",
    )
    if (scrimAlpha > 0f) {
        Box(
            Modifier
                .fillMaxSize()
                .background(T.c.scrim.copy(alpha = T.c.scrim.alpha * scrimAlpha))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .zIndex(49f),
        )
    }
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * .86f)
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 430.dp).zIndex(50f),
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = tween(motion, easing = CubicBezierEasing(.22f, .9f, .24f, 1f)),
        ) + fadeIn(animationSpec = tween(designMotionDuration(180))),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = tween(motion, easing = CubicBezierEasing(.22f, .9f, .24f, 1f)),
        ) + fadeOut(animationSpec = tween(designMotionDuration(120))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(T.c.s1)
                .drawBehind { drawLine(sheetBorder, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 14.dp),
        ) {
            SheetHandle()
            if (title != null) SheetTitleRow(title, onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 6.dp),
            ) {
                body()
            }
        }
    }
}

@Composable
internal fun TrosicSettingsContent(
    preview: PreviewSettings,
    theme: SettingsTheme,
    wifiQuality: Int,
    mobileQuality: Int,
    signedIn: Boolean,
    familyProfiles: List<FamilyProfile> = emptyList(),
    activeProfileId: String? = null,
    onSelectProfile: (String) -> Unit = {},
    version: String,
    onPreview: (PreviewSettings) -> Unit,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
    onTheme: (SettingsTheme) -> Unit,
    onClearCache: () -> Unit,
    onSignOut: () -> Unit,
    onOpenUpdates: () -> Unit,
    onToast: (String) -> Unit,
) {
    var selectedTheme by remember(theme) { mutableStateOf(theme) }
    val context = LocalContext.current
    var cacheSize by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        cacheSize = withContext(Dispatchers.IO) {
            val bytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            "%.0f MB".format(bytes / (1024f * 1024f))
        }
    }

    if (familyProfiles.isNotEmpty()) {
        SettingsGroup("Family profiles") {
            familyProfiles.forEach { profile ->
                ActionSettingRow(
                    icon = "user",
                    label = profile.name,
                    trailing = if (profile.id == activeProfileId) "Current" else null,
                    onClick = { onSelectProfile(profile.id) },
                )
            }
        }
    }

    SettingsGroup("Playback · preview controls") {
        SettingToggle("Autoplay", "Continue with a fresh Flow mix at queue end", preview.autoplay) { onPreview(preview.copy(autoplay = it)) }
        SettingToggle("Crossfade", "Transition preference for the audio mock", preview.crossfade) { onPreview(preview.copy(crossfade = it)) }
        SettingToggle("Gapless playback", "Keep consecutive tracks in one queue", preview.gapless) { onPreview(preview.copy(gapless = it)) }
        SettingToggle("Normalise volume", "Volume preference for the audio mock", preview.normalize) { onPreview(preview.copy(normalize = it)) }
        SettingToggle("Allow explicit content", "Turn off to hide tracks marked [E]", preview.explicit) { onPreview(preview.copy(explicit = it)) }
    }

    // Two real settings, not one preview choice: Wi-Fi and mobile data have different quality
    // defaults for a reason. Writing one value to both used to turn "Balanced" into 128 kbps on
    // Wi-Fi as well, and the control always showed the prototype's "Auto" instead of what was
    // actually stored in settings.json.
    SettingsGroup("Streaming quality") {
        SettingsColumnRow(title = "Wi-Fi") {
            TrosicSegmentedControl(
                options = QUALITY_LABELS,
                selected = qualityLabel(wifiQuality),
                modifier = Modifier.fillMaxWidth(),
                onSelected = { onWifiQuality(qualityValue(it)) },
            )
        }
        SettingsColumnRow(title = "Mobile data", bottomPadding = 16.dp) {
            TrosicSegmentedControl(
                options = QUALITY_LABELS,
                selected = qualityLabel(mobileQuality),
                modifier = Modifier.fillMaxWidth(),
                onSelected = { onMobileQuality(qualityValue(it)) },
            )
            Text(
                "Saved to settings.json. HiFi uses up to 4× more data; Deezer may serve a lower " +
                    "format if your plan does not include it.",
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }

    SettingsGroup("Appearance") {
        SettingsColumnRow(title = "Theme") {
            TrosicSegmentedControl(
                options = listOf("System", "Dark", "Light"),
                selected = selectedTheme.designLabel,
                modifier = Modifier.fillMaxWidth(),
                onSelected = { label ->
                    selectedTheme = label.toSettingsTheme()
                    onTheme(selectedTheme)
                    onToast("$label theme")
                },
            )
        }
        SettingToggle("Reduce motion", "Disable interface animations", preview.reduceMotion) { onPreview(preview.copy(reduceMotion = it)) }
        SettingToggle("Haptic feedback", "Vibrate on tap when supported by your device", preview.haptics, divider = false) { onPreview(preview.copy(haptics = it)) }
    }

    // NOTICE requires the upstream attribution to be visible in the app itself; it used to
    // live in a settings screen that no longer ships, which left the obligation unmet.
    SettingsGroup("About", bottomPadding = 16.dp) {
        Text(
            "Trosic $version — a Deezer client for your own account.",
            style = TrosicType.settingSub,
            color = T.c.t2,
        )
        Text(
            "Based on ReFreezer and Freezer by DJDoubleD. Licensed GPL-3.0-or-later; " +
                "see LICENSE and NOTICE.",
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.padding(top = 6.dp),
        )
    }

    val crashLog = File(context.filesDir, TrosicApp.CRASH_LOG)
    if (crashLog.isFile && crashLog.length() > 0) {
        SettingsGroup("Diagnostics") {
            ActionSettingRow(
                icon = "share",
                label = "Send crash log",
                trailing = "${crashLog.length() / 1024} KB",
            ) {
                runCatching {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        crashLog,
                    )
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        // Also send the text itself: apps that ignore EXTRA_STREAM still get the
                        // report, and this was the row that reported "length=37; index=38" before
                        // the FileProvider root was changed from the file to its directory.
                        putExtra(Intent.EXTRA_TEXT, runCatching { crashLog.readText() }.getOrDefault(""))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(share, "Send crash log")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    )
                }.onFailure { onToast(it.message ?: "Cannot share crash log") }
            }
        }
    }

    SettingsGroup("Data & storage") {
        SettingToggle("Data saver", "Save preference for lower-bandwidth playback", preview.dataSaver) { onPreview(preview.copy(dataSaver = it)) }
        SettingsColumnRow(title = "Cache limit", value = "${preview.cacheLimit.toFixedOne()} GB", bottomPadding = 16.dp) {
            CacheLimitSlider(value = preview.cacheLimit, onValue = { onPreview(preview.copy(cacheLimit = it)) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("1 GB", style = TrosicType.settingSub, color = T.c.t3)
                Text("10 GB", style = TrosicType.settingSub, color = T.c.t3)
            }
        }
        ActionSettingRow("dl", "Clear cache", trailing = cacheSize ?: "…", onClick = onClearCache)
    }

    SettingsGroup("Notifications") {
        SettingToggle("New music from artists", "Weekly digest preference", preview.notifyNewMusic) { onPreview(preview.copy(notifyNewMusic = it)) }
        SettingToggle("Playlist updates", "Updates for playlists you follow", preview.notifyPlaylistUpdates, divider = false) { onPreview(preview.copy(notifyPlaylistUpdates = it)) }
    }

    SettingsGroup("Privacy", bottomPadding = 24.dp) {
        SettingToggle("Save listening history", "Used to build your Recently played mix", preview.saveHistory) { onPreview(preview.copy(saveHistory = it)) }
        SettingToggle("Personalised recommendations", "Use your likes to shape Flow", preview.personalised, divider = false) { onPreview(preview.copy(personalised = it)) }
        ActionSettingRow("x", "Sign out", danger = true, onClick = onSignOut)
    }

    // Kept outside the five design-spec groups so the existing signed-update workflow remains reachable.
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onOpenUpdates,
        ).padding(vertical = 10.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrosicIcon("download", size = 20.dp, tint = T.c.t2)
        Column(Modifier.weight(1f)) {
            Text("App updates", style = TrosicType.settingTitle, color = T.c.t1, maxLines = 1)
            Text("Check for updates and review release notes", style = TrosicType.settingSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("v$version", style = TrosicType.settingSub, color = T.c.t3, maxLines = 1)
        TrosicIcon("right", size = 16.dp, tint = T.c.t3)
    }
}


private val QUALITY_LABELS = listOf("Auto", "Balanced", "High", "HiFi")

private fun qualityLabel(value: Int): String = when (value) {
    SettingsFile.QUALITY_ASK -> "Auto"
    SettingsFile.QUALITY_MP3_128 -> "Balanced"
    SettingsFile.QUALITY_MP3_320 -> "High"
    SettingsFile.QUALITY_FLAC -> "HiFi"
    else -> "High"
}

private fun qualityValue(label: String): Int = when (label) {
    "Auto" -> SettingsFile.QUALITY_ASK
    "Balanced" -> SettingsFile.QUALITY_MP3_128
    "HiFi" -> SettingsFile.QUALITY_FLAC
    else -> SettingsFile.QUALITY_MP3_320
}

@Composable
private fun SettingsGroup(title: String, bottomPadding: androidx.compose.ui.unit.Dp = 4.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = bottomPadding)) {
        DesignSectionLabel(title)
        content()
    }
}

@Composable
private fun SettingToggle(
    title: String,
    description: String,
    checked: Boolean,
    divider: Boolean = true,
    onChecked: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = TrosicType.settingTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${if (checked) "On" else "Off"} · $description",
                    style = TrosicType.settingSub,
                    color = T.c.t3,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            TrosicToggle(checked, onChecked)
        }
        if (divider) DesignDivider()
    }
}

@Composable
private fun SettingsColumnRow(
    title: String,
    value: String? = null,
    bottomPadding: androidx.compose.ui.unit.Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = TrosicType.settingTitle, color = T.c.t1, modifier = Modifier.weight(1f), maxLines = 1)
            value?.let { Text(it, style = TrosicType.settingSub, color = T.c.t3, maxLines = 1) }
        }
        Spacer(Modifier.height(10.dp))
        content()
        Spacer(Modifier.height(bottomPadding - 14.dp))
        DesignDivider()
    }
}

@Composable
internal fun TrosicSleepTimerContent(onMinutes: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        listOf(0, 15, 30, 45, 60).forEach { minutes ->
            ActionSettingRow(
                "clock",
                if (minutes == 0) "Off" else "$minutes minutes",
                onClick = { onMinutes(minutes) },
            )
        }
    }
}

@Composable
internal fun TrosicQueueActionsContent(
    onPlayNext: () -> Unit,
    onMoveEarlier: () -> Unit,
    onMoveLater: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        ActionSettingRow("play", "Play now", onClick = onPlayNext)
        ActionSettingRow("arrow-up", "Move earlier", onClick = onMoveEarlier)
        ActionSettingRow("next", "Move later", onClick = onMoveLater)
        ActionSettingRow("x", "Remove from queue", danger = true, onClick = onRemove)
    }
}

@Composable
private fun ActionSettingRow(
    icon: String,
    label: String,
    trailing: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val tint = if (danger) T.c.danger else T.c.t2
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) T.c.s2 else Color.Transparent)
            .clickable(source, indication = null, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TrosicIcon(icon, size = 20.dp, tint = tint)
        Text(label, style = if (danger) TrosicType.action.copy(color = T.c.danger) else TrosicType.action, color = tint, modifier = Modifier.weight(1f), maxLines = 1)
        trailing?.let { Text(it, style = TrosicType.settingSub, color = T.c.t3, maxLines = 1) }
    }
}

@Composable
private fun CacheLimitSlider(value: Int, onValue: (Int) -> Unit) {
    val trackColor = T.c.s3
    val shadowColor = T.c.shadow
    val thumbColor = T.c.rangeThumb
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { size = it }
            .drawBehind {
                val inset = 9.dp.toPx()
                val y = this.size.height / 2f
                val endX = (this.size.width - inset).coerceAtLeast(inset)
                drawLine(trackColor, Offset(inset, y), Offset(endX, y), strokeWidth = 4.dp.toPx())
                val fraction = ((value - 1) / 9f).coerceIn(0f, 1f)
                val x = inset + (endX - inset) * fraction
                drawCircle(shadowColor.copy(alpha = shadowColor.alpha), 11.dp.toPx(), Offset(x, y + 1.dp.toPx()))
                drawCircle(thumbColor, 9.dp.toPx(), Offset(x, y))
            }
            .pointerInput(size) {
                fun setAt(x: Float) {
                    if (size.width <= 0) return
                    val inset = 9.dp.toPx()
                    val fraction = ((x - inset) / (size.width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onValue((1 + (fraction * 9).roundToInt()).coerceIn(1, 10))
                }
                detectTapGestures { setAt(it.x) }
            }
            .pointerInput(size) {
                detectHorizontalDragGestures(
                    onDragStart = { change ->
                        val inset = 9.dp.toPx()
                        val fraction = ((change.x - inset) / (size.width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        onValue((1 + (fraction * 9).roundToInt()).coerceIn(1, 10))
                    },
                ) { change, _ ->
                    val inset = 9.dp.toPx()
                    val fraction = ((change.position.x - inset) / (size.width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onValue((1 + (fraction * 9).roundToInt()).coerceIn(1, 10))
                }
            },
    )
}

@Composable
internal fun TrosicTrackActionsContent(
    track: Track,
    liked: Boolean,
    onAction: (TrackAction) -> Unit,
) {
    val title = track.title.orEmpty()
    val artist = track.artistString.orEmpty()
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrosicArtTile(title, 46.dp, corner = 8.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
    }
    TrackActionRow("heart", if (liked) "Remove from Favourites" else "Add to Favourites") { onAction(TrackAction.ToggleFavourite) }
    TrackActionRow("plus", "Add to queue") { onAction(TrackAction.AddToQueue) }
    TrackActionRow("share", "Share") { onAction(TrackAction.Share) }
    TrackActionRow("user", "Go to artist") { onAction(TrackAction.GoToArtist) }
}

internal enum class TrackAction { ToggleFavourite, AddToQueue, Share, GoToArtist }

@Composable
private fun TrackActionRow(icon: String, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) T.c.s2 else Color.Transparent)
            .clickable(source, indication = null, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TrosicIcon(icon, size = 20.dp, tint = if (icon == "heart" && label.startsWith("Remove")) T.c.brand else T.c.t2, filled = icon == "heart" && label.startsWith("Remove"))
        Text(label, style = TrosicType.action, color = T.c.t1, maxLines = 1)
    }
}

@Composable
internal fun TrosicSectionSheetContent(
    key: String,
    allowExplicit: Boolean = true,
    onOpenArtist: (String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenTrack: (DesignTrack) -> Unit,
) {
    when (key) {
        "artists" -> ArtistGrid(onOpenArtist)
        "made" -> SectionCardGrid(DESIGN_HOME_MADE.map { Triple(it.title, it.subtitle, it.seed) }, onSearch)
        "mixes" -> SectionCardGrid(DESIGN_MIXES.map { Triple(it.title, it.artist, it.seed) }, onSearch, small = true, explicitIndex = 4)
        "fresh" -> SectionCardGrid(DESIGN_FRESH_PICKS.map { Triple(it.title, it.subtitle, it.seed) }, onSearch, large = true)
        "charts" -> Column {
            DESIGN_TRACKS.forEachIndexed { index, track ->
                if (allowExplicit || !track.explicit) TrosicTrackRow(
                    title = track.title,
                    artist = track.artist,
                    duration = track.durationSeconds.asClock(),
                    explicit = track.explicit,
                    numbered = index + 1,
                    onClick = { onOpenTrack(track) },
                )
            }
        }
        "releases" -> SectionCardGrid(DESIGN_NEW_RELEASES.map { Triple(it.title, it.subtitle, it.seed) }, onSearch, explicitIndex = 1)
        "popular-genres" -> GenreGridContent(DESIGN_GENRES, onSearch)
        "all-categories" -> CategoryGridContent(DESIGN_CATEGORIES.mapIndexed { index, name -> DesignGenre(name, designArt(name, index).color, designArt(name, index).light) }, small = true, onClick = onSearch)
        "podcasts" -> SectionCardGrid(DESIGN_PODCASTS.map { Triple(it.title, it.subtitle, it.seed) }, onSearch, small = true)
        else -> Text("Nothing to show yet.", style = TrosicType.settingSub, color = T.c.t3, modifier = Modifier.padding(vertical = 22.dp))
    }
}

@Composable
private fun ArtistGrid(onOpenArtist: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(bottom = 22.dp)) {
        DESIGN_FAVOURITE_ARTISTS.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { artist ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        ArtistItem(artist, onOpenArtist)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun ArtistItem(artist: DesignArtist, onClick: (String) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) .94f else 1f,
        animationSpec = androidx.compose.animation.core.tween(designMotionDuration(150)),
        label = "artistPress",
    )
    Column(
        Modifier.width(78.dp).clickable(interactionSource = interaction, indication = null) { onClick(artist.name) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val art = designArt(artist.name, DESIGN_FAVOURITE_ARTISTS.indexOf(artist))
        Box(
            Modifier.size(78.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(art.color),
            contentAlignment = Alignment.Center,
        ) {
            val initials = artist.name.trim().split(Regex("\\s+")).mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("")
            Text(initials, style = TrosicType.artistInitials, color = art.onColor(), maxLines = 1)
        }
        Text(artist.name, style = TrosicType.artistName, color = T.c.t1, modifier = Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(artist.fans, style = TrosicType.artistFans, color = T.c.t3, modifier = Modifier.padding(top = 1.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SectionCardGrid(
    cards: List<Triple<String, String, Int>>,
    onSearch: (String) -> Unit,
    large: Boolean = false,
    small: Boolean = false,
    explicitIndex: Int = -1,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
        val width = ((maxWidth - 12.dp) / 2).coerceAtLeast(0.dp)
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            cards.chunked(2).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEachIndexed { index, (title, sub, seed) ->
                        val absoluteIndex = rowIndex * 2 + index
                        TrosicCard(
                            title = title,
                            subtitle = sub,
                            seed = seed,
                            width = width,
                            large = large,
                            small = small,
                            explicit = absoluteIndex == explicitIndex,
                            onClick = { onSearch(title) },
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.width(width))
                }
            }
        }
    }
}

@Composable
private fun GenreGridContent(genres: List<DesignGenre>, onSearch: (String) -> Unit, small: Boolean = false) {
    CategoryGridContent(genres, small, onSearch)
}

@Composable
private fun CategoryGridContent(genres: List<DesignGenre>, small: Boolean, onClick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        genres.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { genre ->
                    Box(Modifier.weight(1f)) { TrosicGenreTile(genre, small) { onClick(genre.name) } }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private val SettingsTheme.designLabel: String
    get() = when (this) {
        SettingsTheme.SYSTEM -> "System"
        SettingsTheme.DARK -> "Dark"
        SettingsTheme.LIGHT -> "Light"
    }

private fun String.toSettingsTheme(): SettingsTheme = when (this) {
    "System" -> SettingsTheme.SYSTEM
    "Light" -> SettingsTheme.LIGHT
    else -> SettingsTheme.DARK
}

private fun Int.toFixedOne(): String = "$this.0"

internal fun Int.asClock(): String {
    val minutes = this / 60
    val seconds = this % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
