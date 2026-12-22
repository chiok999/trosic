package app.trosic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val ReplayPalettes = listOf(
    listOf(Color(0xFF3A167B), Color(0xFFC12772), Color(0xFF071B45)),
    listOf(Color(0xFFBA283D), Color(0xFFFF8B42), Color(0xFF36124C)),
    listOf(Color(0xFF0B6A81), Color(0xFF2359A8), Color(0xFF101534)),
    listOf(Color(0xFF0E8065), Color(0xFF17A6B7), Color(0xFF36166C)),
    listOf(Color(0xFF8026B1), Color(0xFFE34686), Color(0xFF28154C)),
    listOf(Color(0xFFB97516), Color(0xFFD7414B), Color(0xFF3B234D)),
)

@Composable
internal fun ReplayYearStoryScreen(
    story: ReplayYearStory,
    onClose: () -> Unit,
    onShare: (ReplayYearStory, ReplayYearSlide) -> Unit,
    onPlayRecord: (ReplayListen?) -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val audioRecords = remember(story) { story.records.distinctBy { it.trackId }.shuffled().toList() }
    var index by remember(story) { mutableIntStateOf(0) }
    var progress by remember(story) { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    var audioMuted by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val slide = story.slides[index.coerceIn(0, story.slides.lastIndex)]
    val palette = ReplayPalettes[index % ReplayPalettes.size]

    fun move(next: Int) {
        if (next !in story.slides.indices) return
        progress = 0f
        index = next
    }

    BackHandler(onBack = onClose)

    LaunchedEffect(index, story, audioMuted) {
        val record = if (audioMuted) null else audioRecords.getOrNull(index)
        onPlayRecord(record)
    }

    LaunchedEffect(index, held) {
        if (held) return@LaunchedEffect
        val from = progress
        val until = System.currentTimeMillis() + (7_800L * (1f - from)).toLong()
        while (progress < 1f && !held) {
            delay(24)
            progress = (1f - (until - System.currentTimeMillis()).coerceAtLeast(0L) / 7_800f).coerceIn(0f, 1f)
        }
        if (!held) {
            if (index == story.slides.lastIndex) onClose() else move(index + 1)
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.linearGradient(palette)),
    ) {
        val compact = maxHeight < 720.dp
        Box(
            Modifier.fillMaxSize()
                .pointerInput(story, index) {
                    detectTapGestures(
                        onPress = {
                            held = true
                            tryAwaitRelease()
                            held = false
                        },
                        onLongPress = {},
                        onTap = { position ->
                            if (position.x < size.width * 0.28f) move(index - 1) else move(index + 1)
                        },
                    )
                }
                .pointerInput(story, index) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onHorizontalDrag = { change, amount ->
                            dragX += amount
                            change.consume()
                        },
                        onDragEnd = {
                            if (dragX < -56.dp.toPx()) move(index + 1)
                            else if (dragX > 56.dp.toPx()) move(index - 1)
                        },
                        onDragCancel = { dragX = 0f },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.maxDimension * 0.72f
                drawCircle(
                    Brush.radialGradient(listOf(palette[1].copy(alpha = 0.62f), Color.Transparent), Offset(size.width * 0.82f, size.height * 0.18f), r),
                    r,
                    Offset(size.width * 0.82f, size.height * 0.18f),
                )
                drawCircle(
                    Brush.radialGradient(listOf(palette[0].copy(alpha = 0.48f), Color.Transparent), Offset(size.width * 0.1f, size.height * 0.86f), r),
                    r,
                    Offset(size.width * 0.1f, size.height * 0.86f),
                )
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    story.slides.forEachIndexed { segment, _ ->
                        val value = when {
                            segment < index -> 1f
                            segment > index -> 0f
                            else -> progress
                        }
                        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.26f))) {
                            Box(Modifier.fillMaxWidth(value).height(3.dp).clip(CircleShape).background(Color.White))
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = Spacing.step14, bottom = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("REPLAY ’${(story.year % 100).toString().padStart(2, '0')}", Modifier.weight(1f), style = TrosicType.settingTitle, color = Color.White)
                    StoryTool("music", if (audioMuted) "Turn story audio on" else "Mute story audio") { audioMuted = !audioMuted }
                    StoryTool("share", "Share this card") { onShare(story, slide) }
                    StoryTool("x", "Close Replay", onClose)
                }
                AnimatedContent(
                    targetState = index,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        storyTransition(targetState, initialState, reduceMotion)
                    },
                    label = "replay-year-card",
                ) { shown ->
                    val content = story.slides[shown]
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(top = if (compact) 8.dp else 24.dp, bottom = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        ReplaySlideContent(story, content, compact)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tap left to revisit", style = TrosicType.settingSub, color = Color.White.copy(alpha = 0.66f))
                    Text("${index + 1} / ${story.slides.size}", style = TrosicType.settingSub, color = Color.White.copy(alpha = 0.8f))
                    Text("Tap right to continue", style = TrosicType.settingSub, color = Color.White.copy(alpha = 0.66f))
                }
            }
        }
    }
}

@Composable
private fun StoryTool(icon: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        TrosicIcon(icon, size = 19.dp, tint = Color.White, contentDescription = label)
    }
}

private fun storyTransition(target: Int, initial: Int, reduceMotion: Boolean): ContentTransform {
    if (reduceMotion) return fadeIn(tween(180)) togetherWith fadeOut(tween(150))
    return when (target % 3) {
        0 -> (fadeIn(tween(320)) + slideInHorizontally(tween(380)) { if (target >= initial) it else -it }) togetherWith
            (fadeOut(tween(240)) + slideOutHorizontally(tween(240)) { if (target >= initial) -it / 4 else it / 4 })
        1 -> (fadeIn(tween(320)) + slideInVertically(tween(380)) { if (target >= initial) it / 3 else -it / 3 }) togetherWith
            (fadeOut(tween(240)) + slideOutVertically(tween(240)) { if (target >= initial) -it / 5 else it / 5 })
        else -> (fadeIn(tween(320)) + slideInHorizontally(tween(380)) { if (target >= initial) it / 2 else -it / 2 }) togetherWith
            (fadeOut(tween(240)) + slideOutHorizontally(tween(240)) { if (target >= initial) -it / 3 else it / 3 })
    }
}

@Composable
private fun ReplaySlideContent(story: ReplayYearStory, slide: ReplayYearSlide, compact: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    val summary = story.summary
    val hero = if (compact) 48.sp else 58.sp
    val titleStyle = TrosicType.pageTitleHero.copy(fontSize = if (compact) 23.sp else 28.sp, lineHeight = if (compact) 29.sp else 35.sp)
    val topSong = summary.topSongs.firstOrNull()
    val topArtist = summary.topArtists.firstOrNull()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (slide) {
            ReplayYearSlide.OPENER -> {
                Text("YOUR YEAR IN TROSIC", style = TrosicType.chip, color = Color.White.copy(alpha = 0.8f))
                Text(story.year.toString(), style = titleStyle.copy(fontSize = if (compact) 74.sp else 94.sp), color = Color.White, textAlign = TextAlign.Center)
                Text("The music that made your ${story.year}", style = TrosicType.heroDescription, color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center)
                ReplayCover(topSong?.artworkUrl, topSong?.name.orEmpty(), Modifier.fillMaxWidth(0.8f).aspectRatio(1f), 32.dp)
            }
            ReplayYearSlide.MINUTES -> {
                StoryEyebrow("TIME WELL SPENT")
                Text("${summary.minutesListened}", style = TrosicType.pageTitleHero.copy(fontWeight = FontWeight.Black, fontSize = if (compact) 64.sp else 82.sp), color = Color.White)
                Text("MINUTES LISTENED", style = TrosicType.chip, color = Color.White.copy(alpha = 0.78f))
                StoryMetric("${summary.plays} plays", "${summary.songs} songs · ${summary.artists} artists")
                ReplayCover(topSong?.artworkUrl, topSong?.name.orEmpty(), Modifier.size(if (compact) 142.dp else 190.dp), 24.dp)
            }
            ReplayYearSlide.BUSIEST_DAY -> {
                StoryEyebrow("YOUR BIGGEST DAY")
                val date = story.busiestDay?.format(DateTimeFormatter.ofPattern("MMM d", locale)).orEmpty()
                Text(date, style = TrosicType.pageTitleHero.copy(fontSize = hero, fontWeight = FontWeight.Black), color = Color.White)
                Text("${story.busiestDayMinutes} minutes of music", style = titleStyle, color = Color.White.copy(alpha = 0.86f))
                ActivityGrid(story.dayMinutes, story.busiestDay, Modifier.fillMaxWidth().height(if (compact) 180.dp else 236.dp))
                StoryMetric("That day sounded like", story.busiestDaySong?.name ?: "Your listening, all day long")
            }
            ReplayYearSlide.LISTENING_HOURS -> {
                StoryEyebrow("WHEN MUSIC FINDS YOU")
                Text("You came alive around", style = titleStyle, color = Color.White, textAlign = TextAlign.Center)
                ClockDial(story.hourPlays, story.peakHour ?: 0, Modifier.fillMaxWidth(0.82f).aspectRatio(1f))
                Text(story.peakHour?.let(::formatReplayHour).orEmpty(), style = TrosicType.pageTitleHero.copy(fontSize = hero), color = Color.White)
                Text(story.listeningPersonality.orEmpty(), style = titleStyle, color = Color.White.copy(alpha = 0.88f))
            }
            ReplayYearSlide.TOP_GENRE -> {
                StoryEyebrow("YOUR SOUND THIS YEAR")
                summary.topGenres.take(5).forEachIndexed { rank, item ->
                    StoryRankRow(rank + 1, item.name, "${item.plays} plays", null, rank == 0, compact)
                }
            }
            ReplayYearSlide.TOP_ARTIST -> {
                StoryEyebrow("YOUR TOP ARTIST WAS")
                ReplayCover(topArtist?.artworkUrl, topArtist?.name.orEmpty(), Modifier.size(if (compact) 190.dp else 240.dp), 120.dp)
                Text(topArtist?.name ?: "Your top artist", style = TrosicType.pageTitleHero.copy(fontSize = hero, fontWeight = FontWeight.Black), color = Color.White, textAlign = TextAlign.Center)
                StoryMetric("${topArtist?.plays ?: 0} plays", "In ${story.year}")
            }
            ReplayYearSlide.TOP_ARTISTS -> {
                StoryEyebrow("YOUR TOP ARTISTS")
                summary.topArtists.take(5).forEachIndexed { rank, item ->
                    StoryRankRow(rank + 1, item.name, "${item.plays} plays", item.artworkUrl, rank == 0, compact)
                }
            }
            ReplayYearSlide.SONG_OF_YEAR -> {
                StoryEyebrow("YOUR SONG OF THE YEAR")
                ReplayCover(topSong?.artworkUrl, topSong?.name.orEmpty(), Modifier.fillMaxWidth(0.82f).aspectRatio(1f), 22.dp)
                Text(topSong?.name ?: "Your most-played song", style = titleStyle, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(topSong?.detail.orEmpty(), style = TrosicType.heroDescription, color = Color.White.copy(alpha = 0.78f), textAlign = TextAlign.Center)
                StoryMetric("${topSong?.plays ?: 0} plays", "Your year in one song")
            }
            ReplayYearSlide.TOP_SONGS -> {
                StoryEyebrow("THE REST OF YOUR TOP SONGS")
                summary.topSongs.drop(1).take(5).forEachIndexed { rank, item ->
                    StoryRankRow(rank + 2, item.name, item.detail.ifBlank { "${item.plays} plays" }, item.artworkUrl, rank == 0, compact)
                }
            }
            ReplayYearSlide.TOP_ALBUMS -> {
                StoryEyebrow("ALBUMS YOU LIVED IN")
                summary.topAlbums.take(5).forEachIndexed { rank, item ->
                    StoryRankRow(rank + 1, item.name, item.detail.ifBlank { "${item.plays} plays" }, item.artworkUrl, rank == 0, compact)
                }
            }
            ReplayYearSlide.MONTHS -> {
                StoryEyebrow("YOUR YEAR, MONTH BY MONTH")
                story.monthTops.forEach { item ->
                    StoryRankRow(item.month, java.time.Month.of(item.month).getDisplayName(java.time.format.TextStyle.SHORT, locale), item.item.name, item.item.artworkUrl, item.month == story.monthTops.firstOrNull()?.month, compact)
                }
            }
            ReplayYearSlide.DISCOVERY -> {
                StoryEyebrow("THIS YEAR YOU EXPLORED")
                if (summary.songs > 0) StoryDiscoveryMetric(summary.songs, "songs", 0)
                if (summary.artists > 0) StoryDiscoveryMetric(summary.artists, "artists", 1)
                if (story.albums > 0) StoryDiscoveryMetric(story.albums, "albums", 2)
            }
            ReplayYearSlide.SUMMARY -> {
                StoryEyebrow("YOUR ${story.year} REPLAY")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReplayCover(topArtist?.artworkUrl ?: topSong?.artworkUrl, topArtist?.name.orEmpty(), Modifier.size(if (compact) 84.dp else 104.dp), 0.dp, circle = true)
                    Column(Modifier.weight(1f)) {
                        Text(topArtist?.name ?: "Your year in music", style = titleStyle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("TROSIC · ${story.year}", style = TrosicType.chip, color = Color.White.copy(alpha = 0.76f))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StorySummaryList("ARTISTS", summary.topArtists.take(3).map { it.name }, Modifier.weight(1f))
                    StorySummaryList("SONGS", summary.topSongs.take(3).map { it.name }, Modifier.weight(1f))
                }
                StoryMetric("${summary.minutesListened} minutes", "${summary.plays} plays · ${summary.topGenres.firstOrNull()?.name ?: "Your soundtrack"}")
            }
        }
    }
}

@Composable
private fun StoryEyebrow(text: String) {
    Text(text, style = TrosicType.chip, color = Color.White.copy(alpha = 0.78f), textAlign = TextAlign.Center)
}

@Composable
private fun StoryMetric(title: String, detail: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = TrosicType.sectionTitle, color = Color.White, textAlign = TextAlign.Center)
        Text(detail, style = TrosicType.heroDescription, color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center)
    }
}

@Composable
private fun StoryRankRow(rank: Int, title: String, detail: String, artwork: String?, lead: Boolean, compact: Boolean) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.hero)).background(Color.White.copy(alpha = if (lead) 0.22f else 0.10f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(rank.toString().padStart(2, '0'), style = TrosicType.sectionTitle, color = Color.White.copy(alpha = if (lead) 1f else 0.65f))
        ReplayCover(artwork, title, Modifier.size(if (lead && !compact) 58.dp else 46.dp), 12.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = TrosicType.rowTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = TrosicType.rowSub, color = Color.White.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReplayCover(url: String?, fallback: String, modifier: Modifier, radius: androidx.compose.ui.unit.Dp, circle: Boolean = false) {
    val shape = if (circle) CircleShape else RoundedCornerShape(radius)
    Box(modifier.clip(shape).background(Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        TrosicIcon("music", size = 30.dp, tint = Color.White.copy(alpha = 0.55f))
        AsyncImage(model = url?.toUri(), contentDescription = fallback, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun ActivityGrid(dayMinutes: Map<LocalDate, Long>, busiest: LocalDate?, modifier: Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val year = busiest?.year ?: LocalDate.now().year
    val values = remember(dayMinutes, year) {
        val max = dayMinutes.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        (1..12).map { month ->
            val date = LocalDate.of(year, month, 1)
            val days = date.lengthOfMonth()
            (1..days).map { day ->
                val current = date.withDayOfMonth(day)
                val minutes = dayMinutes[current] ?: 0L
                current to (minutes.toFloat() / max.toFloat())
            }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.step3)) {
        values.forEachIndexed { month, days ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.step3)) {
                Text(java.time.Month.of(month + 1).getDisplayName(java.time.format.TextStyle.NARROW, locale), Modifier.width(12.dp), style = TrosicType.chip, color = Color.White.copy(alpha = 0.76f))
                days.forEach { (date, level) ->
                    val color = when {
                        date == busiest -> Color.White
                        level <= 0f -> Color.White.copy(alpha = 0.12f)
                        else -> Color.White.copy(alpha = 0.26f + level * 0.68f)
                    }
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(Radius.micro)).background(color))
                }
            }
        }
    }
}

@Composable
private fun ClockDial(hours: List<Int>, peak: Int, modifier: Modifier) {
    Canvas(modifier) {
        val max = (hours.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
        val outer = size.minDimension * 0.48f
        val inner = outer * 0.38f
        for (hour in 0 until 24) {
            val angle = hour / 24f * 2f * PI.toFloat() - PI.toFloat() / 2f
            val height = (outer - inner) * (0.12f + 0.88f * (hours.getOrElse(hour) { 0 } / max))
            val start = Offset(center.x + cos(angle) * inner, center.y + sin(angle) * inner)
            val end = Offset(center.x + cos(angle) * (inner + height), center.y + sin(angle) * (inner + height))
            drawLine(if (hour == peak) Color.White else Color.White.copy(alpha = 0.54f), start, end, if (hour == peak) 8.dp.toPx() else 5.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(Color.White.copy(alpha = 0.18f), radius = inner * 0.76f, center = center, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun StoryDiscoveryMetric(count: Int, label: String, position: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
        val fontSize = when (position) { 0 -> 56.sp; 1 -> 52.sp; else -> 48.sp }
        Text(count.toString(), style = TrosicType.pageTitleHero.copy(fontSize = fontSize), color = Color.White)
        Spacer(Modifier.width(10.dp))
        Text(label, style = TrosicType.sectionTitle, color = Color.White.copy(alpha = 0.84f), modifier = Modifier.padding(bottom = 8.dp))
    }
}

@Composable
private fun StorySummaryList(title: String, rows: List<String>, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.step5)) {
        Text(title, style = TrosicType.chip, color = Color.White.copy(alpha = 0.72f))
        rows.forEachIndexed { index, row ->
            Text("${index + 1}. $row", style = TrosicType.rowSub, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal fun formatReplayHour(hour: Int): String {
    val normalized = hour % 24
    val suffix = if (normalized < 12) "AM" else "PM"
    val shown = when (val twelve = normalized % 12) { 0 -> 12; else -> twelve }
    return "$shown $suffix"
}
