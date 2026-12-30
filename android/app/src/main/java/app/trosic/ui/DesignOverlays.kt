package app.trosic.ui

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.trosic.core.deezer.CreditRow
import app.trosic.core.deezer.CreditSection
import app.trosic.core.deezer.Reorder
import app.trosic.core.deezer.Track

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
    playerBackdrop: (@Composable BoxScope.() -> Unit)? = null,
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
        Box(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero))
                .background(if (playerBackdrop != null) PlayerGlassTokens.opaqueBase else T.c.s1),
        ) {
            playerBackdrop?.invoke(this)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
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

/**
 * The ambient wash behind translucent settings pages: the player's cover gradient, slowed to
 * a fixed brand wash. Static by design — settings are read, not watched — and it settles
 * into the page colour at the foot, so a long page ends seamless instead of on a seam.
 */
@Composable
internal fun SettingsBackdrop() {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(T.c.ambientTop, T.c.ambientMid, T.c.bg)),
        ),
    )
}

@Composable
internal fun TrosicSettingsPage(
    title: String = "Settings",
    onBack: () -> Unit,
    backgroundContent: (@Composable BoxScope.() -> Unit)? = null,
    translucentBackground: Boolean = false,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        backgroundContent?.invoke(this)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(if (translucentBackground) T.c.bg.copy(alpha = 0.42f) else T.c.bg)
                // Keep this full-screen page in the hit test without consuming control or scroll input.
                .fullScreenInputFence()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.xl)
                    .padding(top = Spacing.sm, bottom = Spacing.md),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(T.c.glassFill)
                            .border(1.dp, T.c.glassHairline, CircleShape),
                    ) {
                        androidx.compose.material3.Icon(IconBack, contentDescription = "Back", tint = T.c.t1)
                    }
                    Spacer(Modifier.weight(1f))
                    headerAction?.invoke()
                }
                Text(
                    title,
                    style = TrosicType.pageTitleHero,
                    color = T.c.t1,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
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
}

@Composable
internal fun TrosicSleepTimerContent(onMinutes: (Int) -> Unit) {
    val choices = listOf(0, 15, 30, 45, 60)
    val shape = RoundedCornerShape(Radius.hero)
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(T.c.s2)
            .border(1.dp, T.c.line2, shape)
            .padding(horizontal = Spacing.base),
    ) {
        choices.forEachIndexed { index, minutes ->
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable { onMinutes(minutes) }
                    .padding(horizontal = Spacing.step6),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrosicIcon("clock", size = 20.dp, tint = T.c.t2)
                Spacer(Modifier.width(Spacing.step14))
                Text(
                    if (minutes == 0) "Off" else "$minutes minutes",
                    style = TrosicType.rowTitle,
                    color = T.c.t1,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (index < choices.lastIndex) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.step6)
                        .height(1.dp).background(T.c.line),
                )
            }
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
    /** This track already has a plain-file download in Music/Trosic. */
    downloaded: Boolean = false,
    /** A plain-file download for this track is queued or running. */
    downloading: Boolean = false,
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
    TrackActionRow("dl", "Download for offline") { onAction(TrackAction.DownloadForOffline) }
    if (downloaded) {
        TrackActionRow("check", "Downloaded") { onAction(TrackAction.PlayDownloaded) }
    } else if (downloading) {
        TrackActionRow("dl", "Downloading…") { }
    } else {
        TrackActionRow("folder", "Download") { onAction(TrackAction.DownloadFile) }
    }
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

internal enum class TrackAction { ToggleFavourite, AddToQueue, DownloadForOffline, DownloadFile, PlayDownloaded, Share, GoToArtist, ViewCredits, MoveUp, MoveDown }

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
