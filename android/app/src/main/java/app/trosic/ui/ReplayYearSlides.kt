package app.trosic.ui

// Port the card choreography from the supplied assests-for-trosic/replays/ReplayYearSlides.kt,
// using Trosic data and design tokens while retaining its per-card animation timings and beats.
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Trosic's 13 Replay cards, animated from the supplied upgraded Replay reference sources. */
@Composable
internal fun ReplayYearSlideContent(
    story: ReplayYearStory,
    slide: ReplayYearSlide,
    accent: Color,
    confetti: List<Color>,
    enterPortal: Boolean = false,
) {
    val clock = LocalSlideClock.current
    val portal = if (enterPortal && !clock.reduceMotion) {
        Modifier.drawWithContent {
            val progress = window(clock.elapsed(), 0L, slide.timeline.exitMs)
            if (progress >= 1f) {
                drawContent()
            } else {
                val radius = size.width * 1.12f * progress
                val center = Offset(size.width / 2f, size.height * (630f / 1_280f))
                val mask = androidx.compose.ui.graphics.Path().apply {
                    addOval(androidx.compose.ui.geometry.Rect(
                        center.x - radius, center.y - radius, center.x + radius, center.y + radius,
                    ))
                }
                val content = this
                clipPath(mask) { content.drawContent() }
            }
        }
    } else Modifier

    Column(
        Modifier.fillMaxSize().clipToBounds().then(portal)
            .padding(horizontal = 22.dp)
            .padding(top = CHROME_HEIGHT + 6.dp, bottom = STORY_BOTTOM_RESERVE),
    ) {
        when (slide) {
            ReplayYearSlide.OPENER -> Opener(story, accent, confetti)
            ReplayYearSlide.MINUTES -> Minutes(story, accent, confetti)
            ReplayYearSlide.BUSIEST_DAY -> BusiestDay(story, accent)
            ReplayYearSlide.LISTENING_HOURS -> ListeningHours(story, accent)
            ReplayYearSlide.TOP_GENRE -> Genres(story, accent)
            ReplayYearSlide.TOP_ARTIST -> ArtistReveal(story, accent, confetti)
            ReplayYearSlide.TOP_ARTISTS -> TopArtists(story, accent)
            ReplayYearSlide.SONG_OF_YEAR -> SongReveal(story, accent, confetti)
            ReplayYearSlide.TOP_SONGS -> RankList("YOUR TOP SONGS", story.summary.topSongs.drop(1).take(4), accent, firstRank = 2)
            ReplayYearSlide.TOP_ALBUMS -> RankList("YOUR TOP ALBUMS", story.summary.topAlbums.take(5), accent)
            ReplayYearSlide.MONTHS -> Months(story, accent)
            ReplayYearSlide.DISCOVERY -> Discovery(story, accent)
            ReplayYearSlide.SUMMARY -> Summary(story, accent)
        }
    }
}

private val Setup = TrosicType.replaySetup.copy(color = Color.White)
private val Detail = TrosicType.replayDetail.copy(color = Color.White)
private fun huge(size: androidx.compose.ui.unit.TextUnit) = TextStyle(
    fontSize = size, lineHeight = size * 0.95f, fontWeight = FontWeight.Black, letterSpacing = (-2).sp, color = Color.White,
)

@Composable
private fun SetupLine(text: String, start: Long = 120) {
    KineticText(listOf(HeadlineRun(text, bold = true)), start = start, style = Setup)
}

@Composable
private fun ColumnScope.Opener(story: ReplayYearStory, accent: Color, confetti: List<Color>) {
    val clock = LocalSlideClock.current
    val reveal = ReplayYearSlide.OPENER.timeline.revealMs
    SetupLine("YOUR YEAR IN MUSIC")
    Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().weight(1f).clipToBounds(), contentAlignment = Alignment.Center) {
        CoverWall(story, Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().background(
                Brush.radialGradient(0f to Color.Black.copy(alpha = .68f), .7f to Color.Black.copy(alpha = .3f), 1f to Color.Transparent),
            ),
        )
        Burst(reveal, confetti, Modifier.matchParentSize())
        Row(Modifier.shake(clock, reveal)) {
            story.year.toString().forEachIndexed { index, digit ->
                Text(digit.toString(), style = huge(112.sp), color = Color.White,
                    modifier = Modifier.slam(clock, 380L + index * 190L, from = 3.2f))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("The songs and moments that made your year.", style = Detail.copy(fontWeight = FontWeight.Medium),
        color = Color.White.copy(alpha = .8f), modifier = Modifier.enter(clock, reveal + 300))
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun CoverWall(story: ReplayYearStory, modifier: Modifier) {
    val clock = LocalSlideClock.current
    val rows = remember(story) {
        val art = (story.summary.topSongs.mapNotNull { it.artworkUrl } + story.summary.topAlbums.mapNotNull { it.artworkUrl })
            .distinct().take(WALL_ROWS * WALL_COVERS_PER_ROW)
        if (art.isEmpty()) emptyList() else List(WALL_ROWS) { row ->
            art.filterIndexed { index, _ -> index % WALL_ROWS == row }
                .ifEmpty { art.drop(row % art.size) + art.take(row % art.size) }
        }
    }
    if (rows.isEmpty()) return
    Box(
        modifier.layout { measurable, constraints ->
            val bleed = WALL_BLEED.roundToPx()
            val width = constraints.maxWidth + bleed * 2
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
        }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        .2f to Color.Black,
                        .8f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        Column(
            Modifier.matchParentSize().graphicsLayer {
                rotationZ = -9f
                if (clock.reduceMotion) {
                    alpha = .6f
                } else {
                    val p = easeOutCubic(window(clock.elapsed(), 60, 1_500))
                    scaleX = 1.18f - .18f * p
                    scaleY = 1.18f - .18f * p
                    alpha = .6f * easeOutCubic((p * 1.8f).coerceAtMost(1f))
                }
            },
            verticalArrangement = Arrangement.spacedBy(WALL_GAP, Alignment.CenterVertically),
        ) {
            rows.forEachIndexed { row, art ->
                clock.beat(60L + row * 120L + 360L, Haptic.Tick)
                val shown = remember(art) { List((art.size + WALL_WRAP_COVERS).coerceAtMost(art.size * 2)) { art[it % art.size] } }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(WALL_GAP),
                    modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
                        val step = (WALL_COVER + WALL_GAP).toPx()
                        val run = art.size * step
                        val elapsed = clock.elapsed()
                        val drift = if (clock.reduceMotion) 0f else (elapsed * WALL_SPEED_DP * density / 1_000f) % run
                        val sweep = if (clock.reduceMotion) 0f else
                            (1f - easeOutCubic(window(elapsed, 60L + row * 120L, 1_100))) * 340.dp.toPx()
                        translationX = if (row % 2 == 0) sweep - drift - step else drift - run - sweep
                    },
                ) {
                    shown.forEach { url ->
                        ReplayArt(url, "", Modifier.size(WALL_COVER), round = false)
                    }
                }
            }
        }
    }
}

private val WALL_COVER = 96.dp
private val WALL_GAP = 10.dp
private val WALL_BLEED = 90.dp
private const val WALL_ROWS = 3
private const val WALL_COVERS_PER_ROW = 4
private const val WALL_WRAP_COVERS = 4
private const val WALL_SPEED_DP = 16f

@Composable
private fun ColumnScope.Minutes(story: ReplayYearStory, accent: Color, confetti: List<Color>) {
    val clock = LocalSlideClock.current
    val reveal = ReplayYearSlide.MINUTES.timeline.revealMs
    val land = reveal + 1_900L
    clock.beat(land, Haptic.Slam)
    SetupLine("TIME WELL SPENT")
    Spacer(Modifier.weight(.7f))
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        val digits = story.summary.minutesListened.toString().length
        val widthSp = with(LocalDensity.current) { maxWidth.toSp().value }
        val fittedSize = (widthSp / ((digits + (digits - 1).coerceAtLeast(0) / 3f) * .62f)).sp
        val numberSize = minOf(if (digits > 6) 84f else 104f, fittedSize.value).coerceAtLeast(42f).sp
        OrbitRings(reveal, accent, Modifier.matchParentSize().aspectRatio(1f))
        Burst(land, confetti, Modifier.matchParentSize())
        Column(Modifier.shake(clock, land)) {
            CountUp(
                story.summary.minutesListened, reveal, 1_900,
                style = huge(numberSize),
                modifier = Modifier.enter(clock, reveal, duration = 320, fromY = 0.dp, fromScale = .6f)
                    .graphicsLayer {
                        val p = window(clock.elapsed(), land, 360)
                        val scale = 1f + .14f * sin(p * PI.toFloat())
                        scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f)
                    },
                format = { it.toString().reversed().chunked(3).joinToString(",").reversed() },
            )
            Text("MINUTES LISTENED", style = huge(40.sp), color = accent,
                modifier = Modifier.enter(clock, reveal + 250))
        }
    }
    Spacer(Modifier.weight(1f))
    KineticText(
        listOf(
            HeadlineRun("${story.summary.plays} plays · ", false),
            HeadlineRun("${story.summary.songs} songs", true),
            HeadlineRun(" · ${story.summary.artists} artists", false),
        ), start = land + 450, style = TrosicType.fullTitle.copy(color = Color.White),
    )
}

@Composable
private fun ColumnScope.BusiestDay(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val date = story.busiestDay ?: return
    val reveal = ReplayYearSlide.BUSIEST_DAY.timeline.revealMs
    SetupLine("YOUR BIGGEST DAY")
    Spacer(Modifier.height(10.dp))
    Text(date.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d")), style = huge(58.sp), color = accent,
        modifier = Modifier.slam(clock, reveal, from = 2.2f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(14.dp))
    YearGrid(story, date, accent, reveal, Modifier.fillMaxWidth().weight(1f))
    Spacer(Modifier.height(14.dp))
    Text("${story.busiestDayMinutes} minutes of music", style = Detail, modifier = Modifier.enter(clock, reveal + 500))
    story.busiestDaySong?.let { song ->
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.enter(clock, reveal + 850)) {
            ReplayArt(song.artworkUrl, song.name, Modifier.size(44.dp), false, radius = 5.dp)
            Spacer(Modifier.width(12.dp))
            Text(song.name, style = Detail.copy(fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun YearGrid(story: ReplayYearStory, busiest: LocalDate, accent: Color, reveal: Long, modifier: Modifier) {
    val clock = LocalSlideClock.current
    val cells = remember(story, busiest.year) {
        val max = story.dayMinutes.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        Array(12) { month ->
            val ym = java.time.YearMonth.of(busiest.year, month + 1)
            FloatArray(31) { day ->
                if (day >= ym.lengthOfMonth()) -1f else (story.dayMinutes[LocalDate.of(busiest.year, month + 1, day + 1)] ?: 0L).toFloat() / max
            }
        }
    }
    val locale = LocalLocale.current.platformLocale
    val labels = remember(locale) { java.time.Month.entries.map { it.getDisplayName(DateTextStyle.NARROW, locale) } }
    Row(modifier) {
        Column(Modifier.padding(end = 6.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            labels.forEachIndexed { i, label ->
                Text(label, style = TrosicType.replayLabel, color = Color.White.copy(alpha = .6f),
                    modifier = Modifier.weight(1f).enter(clock, 200L + i * 70L, fromY = 0.dp, fromX = (-12).dp))
            }
        }
        Spacer(Modifier.weight(1f).fillMaxSize().drawBehind {
            val rowH = size.height / 12f
            val cell = minOf(size.width / 31f, rowH)
            val gap = cell * .18f
            val box = cell - gap
            for (month in 0 until 12) {
                val rowIn = easeOutCubic(window(clock.elapsed(), 200L + month * 70L, 420))
                for (day in 0 until 31) {
                    val v = cells[month][day]
                    if (v < 0f) continue
                    val lit = if (v > 0f) .25f + .75f * v else .08f
                    drawRoundRect(if (v > 0f) accent.copy(alpha = lit * rowIn) else Color.White.copy(alpha = lit * rowIn),
                        topLeft = Offset(day * cell, month * rowH + (rowH - box) / 2), size = Size(box, box), cornerRadius = CornerRadius(box * .28f))
                }
            }
            val month = busiest.monthValue - 1
            val day = busiest.dayOfMonth - 1
            val p = window(clock.elapsed(), reveal, 900)
            if (p > 0f) {
                val cx = day * cell + box / 2f
                val cy = month * rowH + rowH / 2f
                drawRoundRect(Color.White, topLeft = Offset(cx - box / 2, cy - box / 2), size = Size(box, box), cornerRadius = CornerRadius(box * .28f))
                val ring = if (clock.reduceMotion) 0f else easeOutCubic(p)
                if (ring in .01f.. .99f) drawCircle(Color.White.copy(alpha = 1f - ring), box * (1f + ring * 6), Offset(cx, cy), style = Stroke(2.dp.toPx()))
            }
        })
    }
}

@Composable
private fun ColumnScope.ListeningHours(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val peak = story.peakHour ?: 0
    val reveal = ReplayYearSlide.LISTENING_HOURS.timeline.revealMs
    for (hour in 0 until 24) {
        clock.beat(BAR_START + hour * BAR_STAGGER + BAR_GROW * 45 / 100, Haptic.Tick)
    }
    SetupLine("WHEN MUSIC FINDS YOU")
    Spacer(Modifier.weight(.4f))
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        val chartWidth = minOf(maxWidth, maxHeight * 1.15f)
        val chartHeight = chartWidth / 1.15f
        Box(Modifier.size(chartWidth, chartHeight), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val max = (story.hourPlays.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
            val outer = size.minDimension / 2f
            val inner = outer * .42f
            for (hour in 0 until 24) {
                val grow = easeOutBack(window(clock.elapsed(), BAR_START + hour * BAR_STAGGER, BAR_GROW))
                if (grow <= 0f) continue
                val angle = hour / 24f * 2f * PI.toFloat() - PI.toFloat() / 2f
                val length = (outer - inner) * (.12f + .88f * (story.hourPlays.getOrElse(hour) { 0 } / max)) * grow
                val isPeak = hour == peak
                val pulse = if (isPeak && !clock.reduceMotion && clock.elapsed() > reveal) 1f + .08f * sin((clock.elapsed() - reveal) / 160f) else 1f
                drawLine(if (isPeak && clock.elapsed() > reveal) accent else Color.White.copy(alpha = .55f),
                    Offset(center.x + cos(angle) * inner, center.y + sin(angle) * inner),
                    Offset(center.x + cos(angle) * (inner + length * pulse), center.y + sin(angle) * (inner + length * pulse)),
                    strokeWidth = (if (isPeak) 9.dp else 5.dp).toPx(), cap = StrokeCap.Round)
            }
        }
        Text(formatReplayHour(peak), style = huge(34.sp), modifier = Modifier.slam(clock, reveal, from = 2f))
        }
    }
    Spacer(Modifier.weight(.5f))
    Text(story.listeningPersonality.orEmpty(), style = huge(48.sp), color = accent,
        modifier = Modifier.enter(clock, reveal + 650, fromScale = .5f, fromY = 0.dp))
    Spacer(Modifier.height(8.dp))
    Text("Your peak listening hour", style = Detail, modifier = Modifier.enter(clock, reveal + 1_000))
}

@Composable
private fun ColumnScope.TopArtists(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val artists = story.summary.topArtists.take(5)
    SetupLine("YOUR TOP ARTISTS")
    Spacer(Modifier.height(12.dp))
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val podiumOrder = listOf(1, 0, 2) // left, winner, right; rank one always owns the centre crown.
        Row(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            podiumOrder.forEach { rankIndex ->
                val artist = artists.getOrNull(rankIndex) ?: return@forEach
                val reveal = when (rankIndex) { 0 -> 1_600L; 1 -> 1_000L; else -> 550L }
                val winner = rankIndex == 0
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    if (winner) ReplayCrown(clock, reveal)
                    ReplayArtistArtwork(
                        artist,
                        Modifier.size(if (winner) 82.dp else 64.dp)
                            .enter(clock, reveal, fromY = 42.dp, fromScale = .72f, haptic = Haptic.Tap),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        artist.name,
                        style = TrosicType.replayRow.copy(color = Color.White, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().enter(clock, reveal + 180L),
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.fillMaxWidth().height(when (rankIndex) { 0 -> 154.dp; 1 -> 112.dp; else -> 82.dp })
                            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                            .background(if (winner) accent.copy(alpha = .86f) else Color.White.copy(alpha = .2f))
                            .enter(clock, reveal, fromY = 72.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("#${rankIndex + 1}", style = huge(if (winner) 44.sp else 34.sp), color = Color.White)
                    }
                }
            }
        }
    }
    artists.drop(3).take(2).forEachIndexed { index, artist ->
        val start = 2_200L + index * 180L
        Row(
            Modifier.fillMaxWidth().height(58.dp)
                .enter(clock, start, fromX = 80.dp, haptic = Haptic.Tap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("#${index + 4}", style = huge(26.sp), color = accent, modifier = Modifier.width(54.dp))
            ReplayArtistArtwork(artist, Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Text(artist.name, style = TrosicType.replayRow.copy(color = Color.White), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReplayCrown(clock: SlideClock, start: Long) {
    Canvas(Modifier.size(34.dp, 25.dp).enter(clock, start, fromY = 16.dp, fromScale = .6f)) {
        val crown = androidx.compose.ui.graphics.Path().apply {
            moveTo(size.width * .08f, size.height * .82f)
            lineTo(size.width * .18f, size.height * .28f)
            lineTo(size.width * .40f, size.height * .54f)
            lineTo(size.width * .50f, size.height * .08f)
            lineTo(size.width * .62f, size.height * .54f)
            lineTo(size.width * .84f, size.height * .28f)
            lineTo(size.width * .92f, size.height * .82f)
            close()
        }
        drawPath(crown, Color(0xFFFFD166))
    }
}

@Composable
private fun ReplayArtistArtwork(artist: ReplayRankedItem, modifier: Modifier) {
    Box(
        modifier.clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF422276), Color(0xFFE05D91))))
            .semantics { contentDescription = artist.artworkDescription ?: "Monogram for artist ${artist.name}" },
        contentAlignment = Alignment.Center,
    ) {
        if (!artist.artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = artist.artworkUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(replayArtistMonogram(artist.name), style = huge(27.sp), color = Color.White, maxLines = 1)
        }
    }
}

@Composable
private fun ColumnScope.RankList(
    title: String,
    rows: List<ReplayRankedItem>,
    accent: Color,
    circular: Boolean = false,
    firstRank: Int = 1,
) {
    val clock = LocalSlideClock.current
    val reveal = 900L
    SetupLine(title)
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        if (rows.isNotEmpty()) {
            val rowHeight = maxHeight / rows.size
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                rows.forEachIndexed { index, item ->
                    val lead = index == 0
                    val targetSize = if (lead) 96.dp else 62.dp
                    val size = (rowHeight - 8.dp).coerceAtMost(targetSize).coerceAtLeast(32.dp)
                    Row(Modifier.fillMaxWidth().height(rowHeight)
                        .enter(clock, reveal + index * 170L, duration = 600, fromX = 140.dp, fromY = 0.dp, fromRotation = 3f, haptic = Haptic.Tap),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${firstRank + index}", style = huge(if (lead) 46.sp else 32.sp).copy(letterSpacing = (-1).sp),
                            color = if (lead) accent else Color.White.copy(alpha = .85f), modifier = Modifier.width(44.dp))
                        ReplayArt(
                            item.artworkUrl,
                            item.name,
                            Modifier.size(size),
                            circular,
                            radius = 7.dp,
                            effect = if (lead) Modifier.breathe(clock, reveal + 700L) else Modifier,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = (if (lead) TrosicType.fullTitle else TrosicType.replayRow).copy(color = Color.White),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.detail.ifBlank { "${item.plays} plays" }, style = TrosicType.replayMeta.copy(color = Color.White.copy(alpha = .7f)),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Genres(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val genres = story.summary.topGenres.take(5)
    val reveal = ReplayYearSlide.TOP_GENRE.timeline.revealMs
    SetupLine("YOUR SOUND THIS YEAR")
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
        if (genres.isNotEmpty()) {
            val rowHeight = maxHeight / genres.size
            val size = minOf(70f, with(LocalDensity.current) { (rowHeight * .82f).toSp().value }).sp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                genres.forEachIndexed { index, genre ->
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.fillMaxWidth().height(rowHeight).enter(
                            clock,
                            start = reveal + index * 240L,
                            duration = 620,
                            fromX = if (index % 2 == 0) (-300).dp else 300.dp,
                            fromY = 0.dp,
                            fromRotation = if (index % 2 == 0) -8f else 8f,
                            haptic = Haptic.Tap,
                        ).then(if (index == 0) Modifier.breathe(clock, reveal + 700) else Modifier),
                    ) {
                        Text("${index + 1}", style = huge(size * .42f), color = accent,
                            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp))
                        BasicText(
                            genre.name.replaceFirstChar { it.titlecase() },
                            style = huge(size).copy(lineHeight = .95.em, color = if (index == 0) accent else Color.White),
                            maxLines = 1,
                            softWrap = false,
                            autoSize = TextAutoSize.StepBased(minFontSize = size * .45f, maxFontSize = size, stepSize = 1.sp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ArtistReveal(story: ReplayYearStory, accent: Color, confetti: List<Color>) {
    val clock = LocalSlideClock.current
    val top = story.summary.topArtists.firstOrNull() ?: return
    val reveal = ReplayYearSlide.TOP_ARTIST.timeline.revealMs
    SetupLine("YOUR TOP ARTIST WAS")
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        val runners = story.summary.topArtists.drop(1).take(4).reversed()
        val step = if (runners.isEmpty()) 0L else ((reveal - 1_500L) / runners.size).coerceAtMost(420L)
        runners.forEachIndexed { index, artist ->
            val rank = runners.size - index + 1
            val start = 1_500L + index * step
            clock.beat(start + step / 2, Haptic.Tap)
            Text(
                "#$rank  ${artist.name}",
                style = huge(34.sp).copy(letterSpacing = (-1).sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color.White.copy(alpha = .9f),
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    val p = window(clock.elapsed(), start, step.coerceAtLeast(1))
                    alpha = if (p <= 0f || p >= 1f) 0f else sin(p * PI.toFloat())
                    if (!clock.reduceMotion) {
                        val scale = .7f + .5f * p
                        scaleX = scale
                        scaleY = scale
                    }
                },
            )
        }
        OrbitRings(reveal, accent, Modifier.size(280.dp))
        Burst(reveal + 380, confetti, Modifier.size(320.dp))
        ReplayArtistArtwork(
            top,
            Modifier.size(210.dp).breathe(clock, reveal + 900).slam(clock, reveal, from = 2.4f),
        )
    }
    KineticText(listOf(HeadlineRun(top.name, true)), start = reveal + 420, style = huge(46.sp).copy(letterSpacing = (-1.5).sp))
    Spacer(Modifier.height(8.dp))
    Text("${top.plays} plays in ${story.year}", style = Detail, modifier = Modifier.enter(clock, reveal + 900))
}

@Composable
private fun ColumnScope.SongReveal(story: ReplayYearStory, accent: Color, confetti: List<Color>) {
    val top = story.summary.topSongs.firstOrNull() ?: return
    SetupLine("YOUR SONG OF THE YEAR")
    SongRevealStage(
        title = top.name,
        artist = top.detail,
        playsLine = "${top.plays} plays this year",
        reveal = ReplayYearSlide.SONG_OF_YEAR.timeline.revealMs,
        accent = accent,
        confetti = confetti,
        modifier = Modifier.fillMaxWidth().weight(1f),
    ) { size, round ->
        ReplayArt(top.artworkUrl, if (round) "" else top.name, Modifier.size(size), round, radius = 10.dp)
    }
}

@Composable
private fun ColumnScope.Months(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val timeline = ReplayYearSlide.MONTHS.timeline
    val locale = LocalLocale.current.platformLocale
    SetupLine("YOUR YEAR, MONTH BY MONTH")
    Spacer(Modifier.weight(.5f))
    val card = 156.dp
    val gap = 14.dp
    BoxWithConstraints(Modifier.fillMaxWidth().height(card + 70.dp).clipToBounds()) {
        val tops = story.monthTops
        val travel = ((card + gap) * tops.size - gap - maxWidth).coerceAtLeast(0.dp)
        val passes = (travel / (card + gap)).toInt()
        for (step in 1..passes) {
            val progressAtCard = ((card + gap).value * step / travel.value).coerceIn(0f, 1f)
            val progressTime = inverseOf(::easeInOutCubic, progressAtCard)
            clock.beat(timeline.carouselStartMs + (timeline.carouselDurationMs * progressTime).toLong(), Haptic.Tick)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = Modifier
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .graphicsLayer {
                val p = if (clock.reduceMotion) 0f else easeInOutCubic(window(clock.elapsed(), timeline.carouselStartMs, timeline.carouselDurationMs))
                translationX = -travel.toPx() * p
            }) {
            tops.forEachIndexed { index, month ->
                Column(
                    Modifier.width(card)
                        .enter(clock, 500L + index * 90L, fromY = 60.dp, fromRotation = if (index % 2 == 0) -6f else 6f)
                        .graphicsLayer { rotationZ = if (index % 2 == 0) -2f else 2f },
                ) {
                    Text(java.time.Month.of(month.month).getDisplayName(DateTextStyle.SHORT, locale).uppercase(locale),
                        style = huge(26.sp).copy(letterSpacing = 0.sp), color = accent)
                    Spacer(Modifier.height(6.dp))
                    ReplayArt(month.item.artworkUrl, month.item.name, Modifier.size(card), false, radius = 8.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(month.item.name, style = TrosicType.replayRow.copy(color = Color.White),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun ColumnScope.Discovery(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val reveal = ReplayYearSlide.DISCOVERY.timeline.revealMs
    SetupLine("THIS YEAR YOU EXPLORED")
    val stats = listOf("songs" to story.summary.songs, "artists" to story.summary.artists, "albums" to story.albums)
        .filter { it.second > 0 }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        if (stats.isNotEmpty()) {
            val rowHeight = maxHeight / stats.size
            val widthSp = with(LocalDensity.current) { maxWidth.toSp().value }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                stats.forEachIndexed { index, (label, count) ->
                    val start = reveal + index * 550L
                    val availableCountWidth = widthSp * .56f
                    val fitted = (availableCountWidth / (count.toString().length * .62f)).sp
                    val rowFont = minOf(80f, with(LocalDensity.current) { (rowHeight * .72f).toSp().value }, fitted.value).coerceAtLeast(36f).sp
                    Row(verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.fillMaxWidth().height(rowHeight).enter(clock, start, fromX = (-160).dp, fromY = 0.dp)) {
                        CountUp(count.toLong(), start, 1_300, huge(rowFont), modifier = Modifier.weight(1.1f),
                            color = if (index == 0) accent else Color.White, maxLines = 1, format = { it.toString() })
                        Spacer(Modifier.width(10.dp))
                        Text(label, style = huge(minOf(26f, rowFont.value * .48f).sp).copy(letterSpacing = (-.5).sp),
                            modifier = Modifier.weight(.9f).padding(bottom = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Summary(story: ReplayYearStory, accent: Color) {
    val clock = LocalSlideClock.current
    val artist = story.summary.topArtists.firstOrNull()
    val song = story.summary.topSongs.firstOrNull()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (artist != null) {
            ReplayArtistArtwork(artist, Modifier.size(112.dp).slam(clock, 200, from = 1.8f))
        } else {
            ReplayArt(song?.artworkUrl, song?.name.orEmpty(), Modifier.size(112.dp), false,
                effect = Modifier.slam(clock, 200, from = 1.8f))
        }
        Spacer(Modifier.width(16.dp))
        Text("YOUR ${story.year} REPLAY", style = huge(44.sp).copy(letterSpacing = (-1.5).sp), modifier = Modifier.enter(clock, 450), maxLines = 2)
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth()) {
        SummaryColumn("ARTISTS", story.summary.topArtists.take(5).map { it.name }, 700, accent, Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        SummaryColumn("SONGS", story.summary.topSongs.take(5).map { it.name }, 950, accent, Modifier.weight(1f))
    }
    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth()) {
        SummaryStat("MINUTES", story.summary.minutesListened.toString(), 1_900, Modifier.weight(1f))
        if (story.summary.topGenres.firstOrNull() != null) {
            Spacer(Modifier.width(14.dp))
            SummaryStat("TOP GENRE", story.summary.topGenres.first().name, 2_100, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SummaryColumn(title: String, names: List<String>, start: Long, accent: Color, modifier: Modifier) {
    val clock = LocalSlideClock.current
    Column(modifier) {
        Text(title, style = TrosicType.replayMeta.copy(fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = .7f)), modifier = Modifier.enter(clock, start))
        Spacer(Modifier.height(6.dp))
        names.forEachIndexed { index, name ->
            Row(Modifier.padding(vertical = 2.dp).enter(clock, start + 120L + index * 110L, fromY = 18.dp)) {
                Text("${index + 1}", style = TrosicType.replayRow.copy(fontWeight = FontWeight.Black, color = accent), modifier = Modifier.width(20.dp))
                Text(name, style = TrosicType.replayRow.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String, start: Long, modifier: Modifier) {
    val clock = LocalSlideClock.current
    Column(modifier.enter(clock, start, fromScale = .7f)) {
        Text(label, style = TrosicType.replayMeta.copy(fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = .7f)))
        Text(value, style = huge(28.sp).copy(letterSpacing = (-.8).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ReplayArt(
    url: String?,
    fallback: String,
    modifier: Modifier,
    round: Boolean,
    radius: androidx.compose.ui.unit.Dp = 8.dp,
    effect: Modifier = Modifier,
    description: String? = fallback.takeIf(String::isNotBlank),
) {
    Box(
        modifier.then(effect)
            .clip(if (round) CircleShape else RoundedCornerShape(radius))
            .background(Color.White.copy(alpha = .14f))
            .semantics(mergeDescendants = true) { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        TrosicIcon("music", size = 30.dp, tint = Color.White.copy(alpha = .55f))
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private val CHROME_HEIGHT = 96.dp
private val STORY_BOTTOM_RESERVE = 72.dp

// Replay's visual cues and their haptics share these exact timelines.
private const val BAR_START = 150L
private const val BAR_STAGGER = 45L
private const val BAR_GROW = 520L

private fun inverseOf(curve: (Float) -> Float, y: Float): Float {
    var low = 0f
    var high = 1f
    repeat(24) {
        val middle = (low + high) / 2f
        if (curve(middle) < y) low = middle else high = middle
    }
    return (low + high) / 2f
}
