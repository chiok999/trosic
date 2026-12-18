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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.trosic.SealedStreamCache
import app.trosic.TrosicApp
import app.trosic.core.deezer.CreditRow
import app.trosic.core.deezer.CreditSection
import app.trosic.core.deezer.FamilyProfile
import app.trosic.core.deezer.Reorder
import app.trosic.core.deezer.SettingsFile
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.deezer.Track
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface DesignSheet {
    data class Section(val key: String, val title: String) : DesignSheet
    data class TrackActions(val track: Track) : DesignSheet
    /** A queued entry. The screen resolves its current index when an action is chosen. */
    data class QueueActions(val item: MediaItem) : DesignSheet
    data object SleepTimer : DesignSheet
    /**
     * Who made a track. The rows are fetched when the sheet opens, because credits live only on
     * `song.getData`, which no listing carries.
     */
    data class Credits(val track: Track) : DesignSheet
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
                .zIndex(61f),
        )
    }
    // A sheet is a bottom-anchored overlay, and its size must be a function of the window it is
    // actually drawn in. `screenWidthDp` / `screenHeightDp` describe the device, so in split-screen
    // or on a tablet they sized the sheet for a panel it was not in - and the height ignored the
    // status bar, so 86% of the window could reach under the clock. Both come from the container
    // size now, which is the window's own size in pixels.
    val density = LocalDensity.current
    val container = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { container.width.toDp() }
    val windowHeight = with(density) { container.height.toDp() }
    val landscape = windowWidth > windowHeight
    val fraction = if (landscape) .94f else .86f
    val safeArea = WindowInsets.safeDrawing.asPaddingValues()
    // coerceAtLeast, because a Dp subtraction of two insets from a small window can go negative
    // and heightIn(max = negative) is an exception at runtime, not a layout.
    val maxHeight = ((windowHeight * fraction) -
        safeArea.calculateTopPadding() - safeArea.calculateBottomPadding()).coerceAtLeast(0.dp)
    AnimatedVisibility(
        visible = visible,
        // Sheets follow the same content measure as the screens behind them, so a tablet does not
        // get a phone-width sheet floating in the middle of a wide display.
        modifier = Modifier.align(Alignment.BottomCenter)
            .widthIn(max = designContentWidth(windowWidth))
            .fillMaxWidth()
            .zIndex(62f),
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
                .clip(RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero))
                .background(T.c.s1)
                .drawBehind { drawLine(sheetBorder, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                // The sheet was anchored to the window bottom with no IME inset, so a sheet opened
                // from search - keyboard still up - sat entirely behind the keyboard. The openers
                // now hide the keyboard first, and this keeps the sheet above it for any path that
                // cannot: a sheet is always better over the IME than under it.
                .imePadding(),
        ) {
            SheetHandle(onDismiss = onDismiss)
            if (title != null) SheetTitleRow(title, onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    // Spend the actual system navigation inset inside the scroll range. Unlike
                    // outer sheet padding, this keeps the final row reachable above both gesture
                    // and three-button navigation even when the viewport is height-constrained.
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = Spacing.xl)
                    .padding(bottom = Spacing.step6),
            ) {
                body()
            }
        }
    }
}

/**
 * A non-consuming pointer node makes this full-screen destination the hit-test target over
 * underlying siblings, without stealing events from its own controls or scroll container.
 */
internal fun Modifier.fullScreenInputFence(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

@Composable
internal fun TrosicSettingsPage(
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(T.c.bg)
            // A no-op pointer node keeps empty-space hits on this full-screen page instead of
            // letting Compose fall through to an underlying sibling. It must not consume events:
            // doing so cancels nested scrolling and every control's click gesture.
            .fullScreenInputFence()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Spacing.xs, end = Spacing.lg, top = Spacing.sm, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                androidx.compose.material3.Icon(IconBack, contentDescription = "Back", tint = T.c.t1)
            }
            Text("Settings", style = TrosicType.pageTitle, color = T.c.t1)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.xxl),
        ) {
            content()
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
    /**
     * The player's real repeat mode, so the Autoplay switch reports what the transport's repeat
     * button has done. Keeping a second copy of this in `PreviewSettings` let the two disagree:
     * tap repeat on the player, and the Settings switch kept showing the stored value.
     */
    repeatMode: Int? = null,
    familyProfiles: List<FamilyProfile> = emptyList(),
    activeProfileId: String? = null,
    onSelectProfile: (String) -> Unit = {},
    version: String,
    onPreview: (PreviewSettings) -> Unit,
    onWifiQuality: (Int) -> Unit,
    onMobileQuality: (Int) -> Unit,
    onTheme: (SettingsTheme) -> Unit,
    /** Current metadata cache size tier in MB (50 Low / 200 Normal). */
    cacheSizeMb: Long,
    /** Called when the user picks a different cache size tier. */
    onCacheSizeMb: (Long) -> Unit,
    onClearCache: () -> Unit,
    /** Current cache-size refresh key; incremented externally to recompute the displayed size. */
    cacheSizeRefreshKey: Int = 0,
    onSignOut: () -> Unit,
    onOpenUpdates: () -> Unit,
    onToast: (String) -> Unit,
) {
    var selectedTheme by remember(theme) { mutableStateOf(theme) }
    val context = LocalContext.current
    var cacheSize by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(cacheSizeRefreshKey) {
        cacheSize = withContext(Dispatchers.IO) {
            val bytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            "%.0f MB".format(bytes / (1024f * 1024f))
        }
    }
    // The stream vault's own figures. Opened here only to read them, which is safe: the vault
    // creates its directory and sweeps on first open, and returns null rather than throwing when
    // the KeyStore refuses - the same reason DeezerDataSource treats it as optional.
    var vaultUsed by remember { mutableStateOf<Long?>(null) }
    var vaultLimit by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(cacheSizeRefreshKey) {
        val vault = withContext(Dispatchers.IO) {
            runCatching { SealedStreamCache.get(context, cacheSizeMb * 1024L * 1024L) }.getOrNull()
        }
        vaultUsed = vault?.let { withContext(Dispatchers.IO) { runCatching { it.used() }.getOrNull() } }
        vaultLimit = vault?.let { withContext(Dispatchers.IO) { runCatching { it.limit() }.getOrNull() } }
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

    // Every switch here is read by something. The prototype's version of this group shipped
    // "Crossfade" and "Normalise volume" with the subtitle "…for the audio mock" - settings that
    // literally said they were for a mock - plus a "Gapless" switch media3 already guarantees.
    // Those three are gone rather than left looking broken. Autoplay and Normalise are wired to
    // the player; Explicit already filtered content in nine places and moves to its own group.
    SettingsGroup("Playback") {
        SettingToggle("Autoplay", "Keep playing after the queue ends", preview.autoplay) { onPreview(preview.copy(autoplay = it)) }
        SettingToggle("Normalise volume", "Even out loudness between tracks", preview.normalize) { onPreview(preview.copy(normalize = it)) }
    }

    SettingsGroup("Content") {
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
                "Saved on this device. HiFi uses up to 4× more data; Deezer may serve a lower " +
                    "format if your plan does not include it.",
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.padding(top = Spacing.step10),
            )
        }
    }

    SettingsGroup("Appearance") {
        val appearanceDark = when (theme) {
            SettingsTheme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            SettingsTheme.DARK -> true
            SettingsTheme.LIGHT -> false
        }
        val selectedAccentId = accentPalette(
            if (appearanceDark) preview.darkAccentId else preview.lightAccentId,
            appearanceDark,
        ).id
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
        SettingsColumnRow(title = "Accent colour", value = if (appearanceDark) "Dark" else "Light") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                accentChoices(appearanceDark).forEach { palette ->
                    val selected = palette.id == selectedAccentId
                    Box(
                        Modifier.size(44.dp)
                            .clip(CircleShape)
                            .background(palette.brand)
                            .then(if (selected) Modifier.border(2.dp, T.c.t1, CircleShape) else Modifier)
                            .semantics {
                                contentDescription = "${palette.label} accent"
                                this.selected = selected
                            }
                            .clickable(role = Role.RadioButton) {
                                onPreview(
                                    if (appearanceDark) preview.copy(darkAccentId = palette.id)
                                    else preview.copy(lightAccentId = palette.id),
                                )
                                onToast("${palette.label} accent")
                            },
                    )
                }
            }
        }
        SettingToggle("Reduce motion", "Disable interface animations", preview.reduceMotion) { onPreview(preview.copy(reduceMotion = it)) }
        SettingToggle("Haptic feedback", "Vibrate on tap when supported by your device", preview.haptics, divider = false) { onPreview(preview.copy(haptics = it)) }
    }

    SettingsGroup("Cache") {
        val cacheSizeLabel = when (cacheSizeMb) {
            SettingsFile.CACHE_SIZE_LOW_MB -> "Low (50 MB)"
            SettingsFile.CACHE_SIZE_NORMAL_MB -> "Normal (200 MB)"
            else -> "${cacheSizeMb} MB"
        }
        TrosicSegmentedControl(
            options = listOf("Low (50 MB)", "Normal (200 MB)"),
            selected = cacheSizeLabel,
            modifier = Modifier.fillMaxWidth(),
            onSelected = { label ->
                val mb = when (label) {
                    "Low (50 MB)" -> SettingsFile.CACHE_SIZE_LOW_MB
                    else -> SettingsFile.CACHE_SIZE_NORMAL_MB
                }
                onCacheSizeMb(mb)
                onToast("Cache limit set to $label")
            },
        )
        // The vault's real numbers, instead of a tier name standing in for them. "keeps" is
        // what the cache is for: a track that played once plays again without a download.
        vaultUsed?.let { used ->
            val limit = vaultLimit
            Text(
                if (limit != null && limit > 0) {
                    "Kept tracks: %.0f of %.0f MB".format(
                        used / (1024f * 1024f),
                        limit / (1024f * 1024f),
                    )
                } else {
                    "Kept tracks: %.0f MB".format(used / (1024f * 1024f))
                },
                style = TrosicType.settingSub,
                color = T.c.t2,
                modifier = Modifier.padding(top = Spacing.step10),
            )
        }
        cacheSize?.let { size ->
            Text(
                "Metadata cache: $size",
                style = TrosicType.settingSub,
                color = T.c.t3,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
        Text(
            "Cached home, library and favourites load instantly on launch. " +
            "Older than 3 days is refreshed in the background. " +
            "Under 1 GB free storage switches to Low automatically. " +
            "A cache limit change applies from the next launch, so a track being played is never " +
            "evicted mid-write.",
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.padding(top = Spacing.step6),
        )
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
            modifier = Modifier.padding(top = Spacing.step6),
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
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        // Share only the URI, not the full log text as EXTRA_TEXT: the text would
                        // be visible to any app the user picks, and the crash log can contain
                        // internal URLs and stack traces. The URI is protected by a temporary
                        // read permission granted to the chosen target.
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

    // The prototype had a "Data saver" switch and a 1-10 GB "Cache limit" slider here, neither of
    // which was read by anything: the slider never reached Coil's disk cache or the stream vault,
    // and no code path lowered bandwidth. A control that cannot keep its promise is removed, not
    // relabelled. "Clear cache" is real and stays.
    SettingsGroup("Data & storage") {
        ActionSettingRow("dl", "Clear cache", trailing = cacheSize ?: "…", onClick = onClearCache)
    }

    SettingsGroup("Privacy", bottomPadding = 24.dp) {
        SettingToggle("Save listening history", "Used to build your Recently played mix", preview.saveHistory) { onPreview(preview.copy(saveHistory = it)) }
        ActionSettingRow("x", "Sign out", danger = true, onClick = onSignOut)
    }

    // Kept outside the five design-spec groups so the existing signed-update workflow remains reachable.
    Spacer(Modifier.height(Spacing.step10))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.control)).clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onOpenUpdates,
        ).padding(vertical = Spacing.step10, horizontal = Spacing.base),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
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
    Column(Modifier.fillMaxWidth().padding(top = Spacing.step14, bottom = bottomPadding)) {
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
            // The whole row is the control, not just the 26 dp switch. Before this, tapping the
            // label did nothing - which reads as a broken setting, not a small target.
            Modifier.fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChecked)
                .padding(vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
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
                    modifier = Modifier.padding(top = Spacing.base),
                )
            }
            // Display only: the row above owns the gesture.
            TrosicToggle(checked)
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
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.step14)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = TrosicType.settingTitle, color = T.c.t1, modifier = Modifier.weight(1f), maxLines = 1)
            value?.let { Text(it, style = TrosicType.settingSub, color = T.c.t3, maxLines = 1) }
        }
        Spacer(Modifier.height(Spacing.step10))
        content()
        Spacer(Modifier.height(bottomPadding - Spacing.step14))
        DesignDivider()
    }
}

@Composable
internal fun TrosicSleepTimerContent(onMinutes: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.lg)) {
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
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.lg)) {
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
            .clip(RoundedCornerShape(Radius.control))
            .background(if (pressed) T.c.s2 else Color.Transparent)
            .clickable(source, indication = null, onClick = onClick)
            .padding(horizontal = Spacing.base, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.step14),
    ) {
        TrosicIcon(icon, size = 20.dp, tint = tint)
        Text(label, style = if (danger) TrosicType.action.copy(color = T.c.danger) else TrosicType.action, color = tint, modifier = Modifier.weight(1f), maxLines = 1)
        trailing?.let { Text(it, style = TrosicType.settingSub, color = T.c.t3, maxLines = 1) }
    }
}

@Composable
internal fun TrosicTrackActionsContent(
    track: Track,
    liked: Boolean,
    onAction: (TrackAction) -> Unit,
    /**
     * The page's [Reorder] verdict for the playlist this track is being shown from, or null when
     * the sheet is not being opened from a playlist. Moves are offered only where the verdict is
     * movable; a playlist Deezer orders itself says so instead of hiding the control and leaving
     * the listener to guess why.
     */
    reorder: Reorder? = null,
    /** Whether this row is at the top or the bottom, where one of the two moves is a no-op. */
    atFirst: Boolean = false,
    atLast: Boolean = false,
) {
    val title = track.title.orEmpty()
    val artist = track.artistString.orEmpty()
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.step6, bottom = Spacing.step14),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        TrosicArtTile(title, 46.dp, corner = Radius.small)
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = T.c.t1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, style = TrosicType.rowSub, color = T.c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
    }
    TrackActionRow("heart", if (liked) "Remove from Favourites" else "Add to Favourites") { onAction(TrackAction.ToggleFavourite) }
    TrackActionRow("plus", "Add to queue") { onAction(TrackAction.AddToQueue) }
    TrackActionRow("share", "Share") { onAction(TrackAction.Share) }
    TrackActionRow("user", "Go to artist") { onAction(TrackAction.GoToArtist) }
    // "list", not "info": trosicIconResource has no info glyph, and its fallback is the help
    // question mark - which would have drawn a "?" beside the row with nothing to explain.
    TrackActionRow("list", "View credits") { onAction(TrackAction.ViewCredits) }
    // Moves appear only where the provider keeps a new order: a control on a read-only or
    // unowned playlist would be one that cannot work.
    if (reorder?.movable == true) {
        if (!atFirst) TrackActionRow("arrow_up", "Move up") { onAction(TrackAction.MoveUp) }
        if (!atLast) TrackActionRow("arrow_down", "Move down") { onAction(TrackAction.MoveDown) }
    } else {
        // Ruled order is the case where a listener would reasonably expect to move a row and
        // find nothing, so say why. A silent gap reads as a missing feature rather than a rule.
        reorder?.refusal?.let { why ->
            Text(why, style = TrosicType.rowSub, color = T.c.t3, modifier = Modifier.padding(top = Spacing.step10))
        }
    }
}

/**
 * The credits of one track, grouped the way the reference groups them.
 *
 * Nothing is invented: an empty list means Deezer names nobody beyond the track's own artists,
 * which is the common case, and the sheet says so rather than showing an empty section. A
 * heading is drawn only when a section actually has rows.
 */
@Composable
internal fun TrosicCreditsContent(
    rows: List<CreditRow>?,
    error: String?,
    onArtist: (String) -> Unit,
) {
    when {
        rows == null && error == null -> Text(
            "Looking up credits…",
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xxl),
            textAlign = TextAlign.Center,
        )
        error != null -> Text(
            error,
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xxl),
            textAlign = TextAlign.Center,
        )
        rows.isNullOrEmpty() -> Text(
            "Deezer lists nobody beyond the artists on this track.",
            style = TrosicType.settingSub,
            color = T.c.t3,
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xxl),
            textAlign = TextAlign.Center,
        )
        else -> {
            var previous: CreditSection? = null
            for (row in rows) {
                if (row.section != previous) {
                    Text(
                        row.section.heading.uppercase(),
                        style = TrosicType.fullLabel,
                        color = T.c.t3,
                        modifier = Modifier.padding(
                            start = Spacing.base,
                            end = Spacing.base,
                            top = if (previous == null) Spacing.base else Spacing.lg,
                            bottom = Spacing.step6,
                        ),
                    )
                }
                previous = row.section
                // A credited artist opens their page; a name with no id is not a link.
                val id = row.artistId
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.control))
                        .then(
                            if (id != null) Modifier.clickable { onArtist(id) } else Modifier,
                        )
                        .padding(horizontal = Spacing.base, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            row.name,
                            style = TrosicType.rowTitle,
                            color = if (id != null) T.c.t1 else T.c.t2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (row.roleLine.isNotBlank()) {
                            Text(
                                row.roleLine,
                                style = TrosicType.rowSub,
                                color = T.c.t3,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal enum class TrackAction { ToggleFavourite, AddToQueue, Share, GoToArtist, ViewCredits, MoveUp, MoveDown }

@Composable
private fun TrackActionRow(icon: String, label: String, onClick: () -> Unit) {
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
        TrosicIcon(icon, size = 20.dp, tint = if (icon == "heart" && label.startsWith("Remove")) T.c.brand else T.c.t2, filled = icon == "heart" && label.startsWith("Remove"))
        Text(label, style = TrosicType.action, color = T.c.t1, maxLines = 1)
    }
}

/**
 * The body of a "See all" sheet.
 *
 * Every branch is fed data the screen already holds. The prototype's version looked each key up
 * in a static catalogue, which is why a sheet could show five albums no account owned, ten
 * "favourite" artists identical for every user, and a curator name belonging to the developer.
 * There is no catalogue here: a list with nothing in it renders an honest line instead.
 */
@Composable
internal fun TrosicSectionSheetContent(
    key: String,
    /** The real genre list already loaded for Explore. */
    genres: List<app.trosic.core.deezer.DeezerPublicGenre> = emptyList(),
    /** The real category tiles already derived from `channels/explore`. */
    categories: List<DesignCategoryTile> = emptyList(),
    /** Live albums / podcasts the Explore rails are showing right now. */
    releases: List<DesignCard> = emptyList(),
    podcasts: List<DesignCard> = emptyList(),
    onSearch: (String) -> Unit,
    onOpenGenre: (String) -> Unit = onSearch,
    /** Opens a category channel by its own page target, e.g. `channels/metal`. */
    onOpenCategory: (String) -> Unit,
    /**
     * Opens the album a card stands for. This sheet holds cards the Explore rails are already
     * showing, and those rails open the real item; the sheet used to drop the id and search the
     * title instead, so the same tap meant two different things depending on where it happened.
     */
    onOpenAlbum: (String) -> Unit = onSearch,
    /**
     * Opens the podcast a card stands for. The card is passed whole rather than just its id,
     * because the fallback when a podcast has no usable link is a search by title - and the title
     * only exists here.
     */
    onOpenPodcast: (DesignCard) -> Unit = { onSearch(it.title) },
) {
    when (key) {
        // The one editorial sheet that is actually reachable today: the Explore "New releases"
        // rail's See all. It renders the albums that rail is already showing.
        // The card's own id is what makes the tap open the thing that was tapped. A card with no
        // id falls back to the text search, which is the honest answer for it - the reference
        // never invents an id either (`wire::album` drops an album that names none).
        "releases" ->
            if (releases.isEmpty()) NothingYet("Nothing came back for this row.")
            else SectionCardGrid(releases, onSearch, onOpen = onOpenAlbum)

        "podcasts" ->
            if (podcasts.isEmpty()) NothingYet("No podcasts came back.")
            else SectionCardGrid(podcasts, onSearch, small = true, onOpenCard = onOpenPodcast)

        "popular-genres" ->
            if (genres.isEmpty()) NothingYet("No genres came back.")
            else CategoryGridContent(liveGenres(genres).map { it.first }, small = false, onClick = onOpenGenre)

        "all-categories" ->
            if (categories.isEmpty()) NothingYet("No categories came back.")
            else {
                // A category is a real channel page, not a text search: each tile opens the target
                // it carries. The grid helper only passes the label back, so the tiles are drawn
                // here where the target is in scope.
                Column(Modifier.fillMaxWidth().padding(bottom = Spacing.step22), verticalArrangement = Arrangement.spacedBy(Spacing.step10)) {
                    categories.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
                            row.forEach { tile -> Box(Modifier.weight(1f)) { TrosicGenreTile(tile.genre, small = true) { onOpenCategory(tile.target) } } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

        // Unreachable: `onSectionSeeAll` redirects charts to the live Explore tab, which renders
        // `/chart/0/*` itself. Kept as an honest empty body rather than a 30-track mock chart.
        "charts" -> NothingYet("Charts are on the Explore tab.")

        else -> NothingYet("Nothing to show yet.")
    }
}

/** A sheet with nothing real to show. Never substitutes invented content. */
@Composable
private fun NothingYet(message: String) {
    Text(
        message,
        style = TrosicType.settingSub,
        color = T.c.t3,
        modifier = Modifier.padding(vertical = Spacing.step22),
    )
}

@Composable
internal fun ArtistItem(
    artist: DesignArtist,
    index: Int = 0,
    onOpenArtist: (String) -> Unit,
    onSearch: (String) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) .94f else 1f,
        animationSpec = androidx.compose.animation.core.tween(designMotionDuration(150)),
        label = "artistPress",
    )
    Column(
        // A real id opens the artist. A name is only a search query, and searching for an artist
        // lands on a results list rather than on the person - so it is the fallback, not the route.
        Modifier.width(78.dp).clickable(interactionSource = interaction, indication = null) {
            val id = artist.id
            if (id != null) onOpenArtist(id) else onSearch(artist.name)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Seeded from a live photo when Deezer sent one, otherwise from the name. No catalogue
        // lookup: the artist is whatever the account's own profile returned.
        val art = designArt(artist.name, index)
        Box(
            Modifier.size(78.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(art.color),
            contentAlignment = Alignment.Center,
        ) {
            val initials = artist.name.trim().split(Regex("\\s+")).mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("")
            // The initials are the fallback *behind* the photo, not an alternative to it: a real
            // portrait that fails to load would otherwise leave an empty coloured circle.
            DesignCoverImage(artist.photoUrl, Modifier.matchParentSize()) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                    Text(initials, style = TrosicType.artistInitials, color = art.onColor(), maxLines = 1)
                }
            }
        }
        Text(artist.name, style = TrosicType.artistName, color = T.c.t1, modifier = Modifier.padding(top = Spacing.sm), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(artist.fans, style = TrosicType.artistFans, color = T.c.t3, modifier = Modifier.padding(top = 1.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SectionCardGrid(
    cards: List<DesignCard>,
    onSearch: (String) -> Unit,
    large: Boolean = false,
    small: Boolean = false,
    explicitIndex: Int = -1,
    /** Where a card with an id goes. A card without one keeps the text search. */
    onOpen: ((String) -> Unit)? = null,
    /** Where a whole card goes, for callers that need more than its id. Takes precedence. */
    onOpenCard: ((DesignCard) -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = Spacing.step22)) {
        val width = ((maxWidth - 12.dp) / 2).coerceAtLeast(0.dp)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.step18)) {
            cards.chunked(2).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    row.forEachIndexed { index, card ->
                        val absoluteIndex = rowIndex * 2 + index
                        val target = card.id
                        TrosicCard(
                            title = card.title,
                            subtitle = card.subtitle,
                            seed = card.seed,
                            width = width,
                            large = large,
                            small = small,
                            explicit = absoluteIndex == explicitIndex,
                            onClick = {
                                when {
                                    onOpenCard != null -> onOpenCard(card)
                                    target != null && onOpen != null -> onOpen(target)
                                    else -> onSearch(card.title)
                                }
                            },
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.width(width))
                }
            }
        }
    }
}

@Composable
private fun CategoryGridContent(genres: List<DesignGenre>, small: Boolean, onClick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.step22), verticalArrangement = Arrangement.spacedBy(Spacing.step10)) {
        genres.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.step10)) {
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

