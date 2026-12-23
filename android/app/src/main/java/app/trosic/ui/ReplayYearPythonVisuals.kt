@file:Suppress("UseKtx")

package app.trosic.ui

import android.graphics.Canvas as NativeCanvas
import android.graphics.Color as NativeColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path as NativePath
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Native Compose translation of the user's render.py + more_cards.py prototype.
 * The fixed 9:16 shell is the BitChord layout frame; the Python 720x1280 scene
 * coordinates are normalized to that frame, so layout remains density-agnostic.
 * Sample values and cover URLs always come from ReplayYearStory, never fixtures.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ReplayYearPythonCard(
    story: ReplayYearStory,
    slide: ReplayYearSlide,
    accent: androidx.compose.ui.graphics.Color,
    confetti: List<androidx.compose.ui.graphics.Color>,
    enterPortal: Boolean,
) {
    val clock = LocalSlideClock.current
    clock.beat(slide.revealAtMs, Haptic.Slam)
    val portalMask = if (enterPortal && !clock.reduceMotion) {
        Modifier.drawWithContent {
            val content = this
            val p = pyWindow(clock.elapsed() / 1_000f, 0f, .6f)
            if (p >= 1f) {
                content.drawContent()
            } else {
                val radius = 800f * (size.width / DESIGN_W) * p
                val center = Offset(size.width / 2f, size.height * (630f / DESIGN_H))
                val path = Path().apply { addOval(Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius)) }
                clipPath(path) { content.drawContent() }
            }
        }
    } else {
        Modifier
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().then(portalMask)) {
        Canvas(Modifier.fillMaxSize()) {
            val c = drawContext.canvas.nativeCanvas
            val checkpoint = c.save()
            c.scale(size.width / DESIGN_W, size.height / DESIGN_H)
            drawReplayPrototype(c, story, slide, clock.elapsed() / 1_000f)
            c.restoreToCount(checkpoint)
        }
        val songs = story.summary.topSongs
        val artists = story.summary.topArtists
        val albums = story.summary.topAlbums
        when (slide) {
            ReplayYearSlide.OPENER -> {
                val sourceCovers = (songs.mapNotNull { it.artworkUrl } + albums.mapNotNull { it.artworkUrl }).distinct()
                repeat(if (sourceCovers.isEmpty()) 0 else 46) { index ->
                    val url = sourceCovers[index % sourceCovers.size]
                    val seed = index + 11
                    val angle = seeded(seed, 0f, TAU)
                    val radius = seeded(seed + 1, 330f, 670f)
                    val z0 = seeded(seed + 2, 0f, 3_200f)
                    PrototypeArt(
                        url, "", 360f, 650f, 190f, maxWidth, maxHeight, clock,
                        round = false, radius = 14.dp,
                        transform = { t ->
                            val travel = 420f * t + 2600f / 2.2f * (1f - exp(-t * 2.2f))
                            val z = ((z0 - travel) % 3_200f + 3_200f) % 3_200f - 500f
                            val k = 800f / (800f + z)
                            val visible = (k in 0.01f..2.6f)
                            PrototypeTransform(
                                dx = cos(angle) * radius * k,
                                dy = 650f + sin(angle) * radius * 1.5f * k - 650f,
                                scale = if (visible) k else 0f,
                                alpha = if (visible) ((2_700f - z) / 900f).coerceIn(0f, 1f) * ((z + 420f) / 200f).coerceIn(0f, 1f) * .85f else 0f,
                                rotationY = (t * 42f + index * 21f) % 360f,
                            )
                        },
                    )
                }
            }
            ReplayYearSlide.BUSIEST_DAY -> story.busiestDaySong?.let { item ->
                PrototypeArt(item.artworkUrl, item.name, 130f, 1_150f, 86f, maxWidth, maxHeight, clock, round = false, radius = 14.dp,
                    transform = { t -> PrototypeTransform(dy = if (t > 2.3f) 0f else 160f, scale = if (t > 2.3f) 1f else .75f, alpha = if (t > 2.3f) 1f else .6f) })
            }
            ReplayYearSlide.TOP_ARTIST -> artists.firstOrNull()?.let { item ->
                PrototypeArt(item.artworkUrl, item.name, 360f, 620f, 375f, maxWidth, maxHeight, clock, round = true,
                    transform = { t -> val p = pySpring(t - 3.4f, 1.8f, .46f); PrototypeTransform(scale = .2f + .8f * p * (1f + .035f * pyBeat(t, 3.4f)), alpha = pyWindow(t, 3.4f, .12f)) })
            }
            ReplayYearSlide.TOP_ARTISTS -> {
                listOf(2, 1, 0).forEachIndexed { stage, artistIndex ->
                    val item = artists.getOrNull(artistIndex) ?: return@forEachIndexed
                    val x = listOf(578f, 142f, 360f)[stage]
                    val height = listOf(150f, 215f, 300f)[stage]
                    val side = if (stage == 2) 190f else 160f
                    val revealAt = listOf(.55f, 1f, 1.6f)[stage]
                    val baseY = 930f - height - side / 2f - 62f
                    PrototypeArt(item.artworkUrl, item.name, x, baseY, side, maxWidth, maxHeight, clock, round = true,
                        transform = { t ->
                            val p = pySpring(t - revealAt, 2f, .42f)
                            val rise = pySpring(t - revealAt + .25f, 1.6f, .6f)
                            PrototypeTransform(dy = height * (1f - rise) + (1f - p) * 520f, scale = p, alpha = pyWindow(t, revealAt, .12f))
                        })
                }
                artists.drop(3).take(2).forEachIndexed { index, item ->
                    PrototypeArt(item.artworkUrl, item.name, 178f, 1_025f + index * 112f, 74f, maxWidth, maxHeight, clock, round = true,
                        transform = { t -> val p = pySpring(t - 4f - index * .18f, 1.8f, .65f); PrototypeTransform(dx = (1f - p) * 720f, alpha = p) })
                }
            }
            ReplayYearSlide.SONG_OF_YEAR -> songs.firstOrNull()?.let { item ->
                PrototypeArt(item.artworkUrl, item.name, 360f, 600f, 419f, maxWidth, maxHeight, clock, round = false, radius = 10.dp,
                    transform = { t -> val p = pySpring(t - 3f, 1.7f, .5f); PrototypeTransform(dx = -95f * pySpring(t - 3.35f, 1.3f, .72f), scale = 1f + .025f * pyBeat(t, 3f), rotationY = if (t < 3f) 0f else (1f - p) * 88f, alpha = if (t < 3f) 0f else pyWindow(t, 3f, .12f)) })
            }
            ReplayYearSlide.TOP_SONGS -> songs.drop(1).take(4).forEachIndexed { index, item ->
                PrototypeArt(item.artworkUrl, item.name, 136f, 386f + index * 215f, 150f, maxWidth, maxHeight, clock, round = false, radius = 18.dp,
                    transform = { t -> val p = pySpring(t - .55f - index * .35f, 1.5f, .62f); PrototypeTransform(dx = -66f * pySpring(t - .85f - index * .35f, 1.3f, .7f), rotationY = (1f - p) * 90f, alpha = p) })
            }
            ReplayYearSlide.TOP_ALBUMS -> albums.take(5).forEachIndexed { index, item ->
                PrototypeArt(item.artworkUrl, item.name, 360f, 530f, 278f, maxWidth, maxHeight, clock, round = false, radius = 10.dp,
                    transform = { t ->
                        val spin = -3f * TAU * (1f - pyOut3(pyWindow(t, .1f, 1.85f)))
                        val angle = index / 5f * TAU + spin
                        val p = pySpring(t - .1f, 1.4f, .7f)
                        val x = 360f + sin(angle) * 255f * p
                        val y = 530f - 16f * (1f - cos(angle))
                        val focus = if (index == 0) 1f + .21f * pySpring(t - 1.6f, 1.8f, .45f) else 1f
                        PrototypeTransform(dx = x - 360f, dy = y - 530f, scale = (.78f + .22f * cos(angle).coerceAtLeast(0f)) * focus, rotationY = -sin(angle) * 52f, alpha = .45f + .55f * cos(angle).coerceAtLeast(0f))
                    })
            }
            ReplayYearSlide.MONTHS -> story.monthTops.forEachIndexed { index, month ->
                val item = month.item
                PrototypeArt(item.artworkUrl, item.name, 360f, 630f, 278f, maxWidth, maxHeight, clock, round = false, radius = 10.dp,
                    transform = { t ->
                        val raw = pyWindow(t, .9f, 4.4f) * story.monthTops.lastIndex.coerceAtLeast(0)
                        val whole = floor(raw)
                        val fraction = raw - whole
                        val cur = whole + pyInOut3(fraction) * .7f + fraction * .3f
                        val d = index - cur
                        val side = d.coerceIn(-1f, 1f)
                        val intro = pySpring(t - .25f, 1.4f, .65f)
                        val x = 360f + d * 302f + (1f - intro) * 900f
                        val scale = if (abs(d) > 2.4f) 0f else (1f - abs(d) * .08f).coerceAtLeast(.7f)
                        PrototypeTransform(dx = x - 360f, scale = scale, rotationY = side * 57f, alpha = if (abs(d) < 3.4f) 1f else 0f)
                    })
            }
            ReplayYearSlide.DISCOVERY -> (songs.mapNotNull { it.artworkUrl } + albums.mapNotNull { it.artworkUrl }).distinct().take(12).forEachIndexed { index, url ->
                val angle = index * 2.399f
                val z0 = index * 170f
                PrototypeArt(url, "", 360f, 690f, 130f, maxWidth, maxHeight, clock, round = false, radius = 12.dp,
                    transform = { t ->
                        val travel = 160f * t + 2_800f / 1.5f * (1f - exp(-max(0f, t) * 1.5f)) + 500f * pyOut3(pyWindow(t, 1.35f, .6f))
                        val z = ((z0 - travel * .55f) % 2_040f + 2_040f) % 2_040f - 300f
                        val k = 700f / (700f + z)
                        PrototypeTransform(dx = cos(angle) * 390f * k, dy = sin(angle) * 640f * k, scale = if (k in .01f..2.2f) k else 0f,
                            rotationY = (t * 70f + index * 17f) % 360f, alpha = if (k in .01f..2.2f) ((1_700f - z) / 700f).coerceIn(0f, 1f) * ((z + 280f) / 200f).coerceIn(0f, 1f) * .9f else 0f)
                    })
            }
            ReplayYearSlide.SUMMARY -> {
                val top = artists.firstOrNull() ?: songs.firstOrNull()
                val t = clock.elapsed() / 1_000f
                val p = pySpring(t - .1f, 1.2f, .6f)
                val settle = 1f - pyInOut3(pyWindow(t, 3.6f, 1.2f))
                val tilt = (1f - p) * 2.6f + sin(t * 1.7f) * .16f * settle
                val posterScale = pyLerp(.85f, 1f, p)
                // 600x976 reference poster fits the BitChord 9:16 content safe-area;
                // keep its art in poster-local 640x1040 coordinates and move it as one layer.
                Box(
                    Modifier.offset(x = maxWidth * (60f / DESIGN_W), y = maxHeight * (194f / DESIGN_H))
                        .size(maxWidth * (600f / DESIGN_W), maxHeight * (976f / DESIGN_H))
                        .clipToBounds()
                        .graphicsLayer {
                            rotationZ = tilt * 180f / PI.toFloat()
                            scaleX = posterScale
                            scaleY = posterScale
                        },
                ) {
                    top?.let { PosterArt(it.artworkUrl, it.name, 130f, 145f, 200f, clock, .55f, round = true) }
                    songs.take(5).forEachIndexed { index, item ->
                        PosterArt(item.artworkUrl, item.name, 92f + index * 114f, 732f, 104f, clock, 1.9f + index * .08f)
                    }
                }
            }
            else -> Unit
        }
    }
}

private data class PrototypeTransform(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val rotationY: Float = 0f,
    val rotationZ: Float = 0f,
)

@Composable
private fun PosterArt(
    url: String?,
    label: String,
    x: Float,
    y: Float,
    side: Float,
    clock: SlideClock,
    start: Float,
    round: Boolean = false,
) {
    if (url.isNullOrBlank()) return
    BoxWithConstraints {
        val width = maxWidth * (side / 640f)
        val height = maxHeight * (side / 1_040f)
        val effect = Modifier.graphicsLayer {
            val p = pySpring(clock.elapsed() / 1_000f - start, 1.9f, .65f)
            scaleX = p
            scaleY = p
            alpha = p.coerceIn(0f, 1f)
        }
        ReplayArt(
            url = url,
            fallback = label,
            modifier = Modifier.offset(
                x = maxWidth * (x / 640f) - width / 2,
                y = maxHeight * (y / 1_040f) - height / 2,
            ).size(width, height),
            round = round,
            radius = 14.dp,
            effect = effect,
        )
    }
}

@Composable
private fun PrototypeArt(
    url: String?,
    label: String,
    x: Float,
    y: Float,
    side: Float,
    frameWidth: Dp,
    frameHeight: Dp,
    clock: SlideClock,
    round: Boolean,
    radius: Dp = 8.dp,
    transform: (Float) -> PrototypeTransform = { PrototypeTransform() },
) {
    if (url.isNullOrBlank()) return
    val width = frameWidth * (side / DESIGN_W)
    val height = frameHeight * (side / DESIGN_H)
    val effect = Modifier.graphicsLayer {
        val t = clock.elapsed() / 1_000f
        val pose = transform(t)
        val unitX = frameWidth.value / DESIGN_W * density
        val unitY = frameHeight.value / DESIGN_H * density
        translationX = pose.dx * unitX
        translationY = pose.dy * unitY
        scaleX = pose.scale
        scaleY = pose.scale
        rotationY = pose.rotationY
        rotationZ = pose.rotationZ
        cameraDistance = 24f * density
        alpha = pose.alpha.coerceIn(0f, 1f)
    }
    ReplayArt(
        url = url,
        fallback = label,
        modifier = Modifier.offset(x = frameWidth * (x / DESIGN_W) - width / 2, y = frameHeight * (y / DESIGN_H) - height / 2).size(width, height),
        round = round,
        radius = radius,
        effect = effect,
    )
}

private fun drawReplayPrototype(c: NativeCanvas, story: ReplayYearStory, slide: ReplayYearSlide, t: Float) {
    val colors = cardPalette(slide)
    drawFluidBackdrop(c, colors, t, slide.revealAtMs / 1_000f)
    when (slide) {
        ReplayYearSlide.OPENER -> drawOpener(c, story, t)
        ReplayYearSlide.MINUTES -> drawMinutes(c, story, t)
        ReplayYearSlide.BUSIEST_DAY -> drawBusiest(c, story, t)
        ReplayYearSlide.LISTENING_HOURS -> drawClock(c, story, t)
        ReplayYearSlide.TOP_GENRE -> drawGenres(c, story, t)
        ReplayYearSlide.TOP_ARTIST -> drawArtist(c, story, t)
        ReplayYearSlide.SONG_OF_YEAR -> drawSong(c, story, t)
        ReplayYearSlide.TOP_ARTISTS -> drawTopArtists(c, story, t)
        ReplayYearSlide.TOP_SONGS -> drawTopSongs(c, story, t)
        ReplayYearSlide.TOP_ALBUMS -> drawAlbums(c, story, t)
        ReplayYearSlide.MONTHS -> drawMonths(c, story, t)
        ReplayYearSlide.DISCOVERY -> drawDiscovery(c, story, t)
        ReplayYearSlide.SUMMARY -> drawSummary(c, story, t)
    }
}

private fun cardPalette(slide: ReplayYearSlide): LongArray = when (slide) {
    ReplayYearSlide.OPENER -> longArrayOf(0x1B0B3A, 0xE5245F, 0x5A2BD8, 0xFF8A3D)
    ReplayYearSlide.MINUTES -> longArrayOf(0x03142E, 0x0067A5, 0x00B8A9, 0x3C1E8F)
    ReplayYearSlide.BUSIEST_DAY -> longArrayOf(0x06122E, 0x1D4ED8, 0x6D28D9, 0x0E7490)
    ReplayYearSlide.LISTENING_HOURS -> longArrayOf(0x05061C, 0x2A1470, 0x6D2BD9, 0x0B4F8A)
    ReplayYearSlide.TOP_GENRE -> longArrayOf(0x1F0A33, 0xB5179E, 0x3A0CA3, 0xF77F00)
    ReplayYearSlide.TOP_ARTIST -> longArrayOf(0x2A0630, 0xFF2D6F, 0x6B1FA8, 0x12063A)
    ReplayYearSlide.SONG_OF_YEAR, ReplayYearSlide.TOP_SONGS -> longArrayOf(0x04222B, 0x00B3A4, 0x1E4FD8, 0x5A1486)
    ReplayYearSlide.TOP_ARTISTS -> longArrayOf(0x14063A, 0xE11D74, 0x4C1D95, 0x0EA5E9)
    ReplayYearSlide.TOP_ALBUMS -> longArrayOf(0x2B0B06, 0xD9480F, 0x9D174D, 0x312E81)
    ReplayYearSlide.MONTHS -> longArrayOf(0x1A0A05, 0xC2461B, 0x7A1E5C, 0xE39B22)
    ReplayYearSlide.DISCOVERY -> longArrayOf(0x02030F, 0x1E1B8F, 0x0891B2, 0x6B21A8)
    ReplayYearSlide.SUMMARY -> longArrayOf(0x12062E, 0xDB2777, 0x6D28D9, 0x0E7490)
}

private fun drawFluidBackdrop(c: NativeCanvas, colors: LongArray, t: Float, reveal: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, DESIGN_W, DESIGN_H, intArrayOf(colors[0].argb(), colors[1].argb(), colors[2].argb(), colors[3].argb()), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, paint)
    val centers = arrayOf(Offset2(110f + 70f * sin(t * .22f), 250f + 45f * cos(t * .18f)), Offset2(590f + 55f * cos(t * .16f), 900f + 70f * sin(t * .2f)), Offset2(410f + 55f * sin(t * .11f), 520f + 90f * cos(t * .13f)))
    val glows = intArrayOf(colors[1].argb(0.68f), colors[2].argb(0.48f), colors[3].argb(0.3f))
    centers.forEachIndexed { i, point ->
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(point.x, point.y, 530f, intArrayOf(glows[i], colors[(i + 2) % colors.size].argb(0.12f), NativeColor.TRANSPARENT), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, glow)
    }
    val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    shade.shader = LinearGradient(0f, 0f, 0f, DESIGN_H, intArrayOf(NativeColor.argb(56, 0, 0, 0), NativeColor.TRANSPARENT, NativeColor.argb(104, 0, 0, 0)), floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, shade)
    val random = Random(colors[0].toInt())
    val stars = Paint(Paint.ANTI_ALIAS_FLAG)
    repeat(70) { i ->
        val x = random.nextFloat() * DESIGN_W
        val y = random.nextFloat() * DESIGN_H
        val radius = .8f + random.nextFloat() * 2.2f
        val alpha = (.2f + .45f * random.nextFloat()) * (.65f + .35f * sin(t * 2.6f + i))
        stars.color = NativeColor.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), 255, 255, 255)
        c.drawCircle((x + t * (8f + i % 9)) % DESIGN_W, y, radius, stars)
    }
}

private fun drawOpener(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    setupLine(c, t, "This was your", "year in sound.")
    val haze = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(360f, 650f, 460f, intArrayOf(NativeColor.argb(95, 255, 173, 90), NativeColor.argb(25, 139, 55, 229), NativeColor.TRANSPARENT), null, Shader.TileMode.CLAMP) }
    c.drawCircle(360f, 650f, 460f, haze)
    val year = story.year.toString()
    val p = pySpring(t - 1.2f, 1.9f, .5f)
    val size = 252f
    val yearPaint = typePaint(size, 0xFFFFFFFF.toInt(), Typeface.BOLD)
    yearPaint.setShadowLayer(24f, 0f, 6f, NativeColor.argb(150, 0, 0, 0))
    val bounds = RectF()
    yearPaint.getTextBounds(year, 0, year.length, android.graphics.Rect().also { })
    c.save()
    c.translate(360f, 650f)
    val scale = (3.4f + (1f - 3.4f) * p)
    c.scale(scale, scale)
    pyShake(c, t, 1.2f, 16f)
    centered(c, year, 0f, 84f, yearPaint)
    c.restore()
    drawShockwave(c, t, 1.2f, 360f, 650f, 0xFFFFB25C.toInt())
    drawConfetti(c, t, 1.2f, 360f, 650f, intArrayOf(0xFFFF4E8A.toInt(), 0xFFFFB25C.toInt(), 0xFF8E6BFF.toInt(), -1), 84, 4)
    glyphsUp(c, "Let's play it back.", 360f, 1_040f, 40f, t, 1.7f, centered = true, weight = Typeface.NORMAL, stagger = .02f)
}

private fun drawMinutes(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    val land = reveal + 1.9f
    setupLine(c, t, "You spent", "a lot of time here.")
    val random = Random(5)
    val pull = pyInOut3(pyWindow(t, reveal - .2f, land - reveal + .2f))
    repeat(420) { i ->
        val a0 = random.nextFloat() * TAU
        val rr = random.nextFloat()
        val phase = random.nextFloat() * TAU
        val z = random.nextFloat()
        val sx = random.nextFloat() * DESIGN_W
        val sy = random.nextFloat() * DESIGN_H
        val angle = a0 + t * (.25f + .35f * z)
        val wave = sin(angle * 8f - t * 6f) * 26f * pyBeat(t, reveal)
        val radius = 270f + (rr - .5f).pow(3) * 480f + wave + 90f * sin(pyWindow(t, land, .6f) * PI.toFloat()) * (.4f + z)
        val x = pyLerp(sx + sin(t * .7f + phase) * 30f, 360f + cos(angle) * radius, pull)
        val y = pyLerp(sy + cos(t * .6f + phase) * 30f, 650f + sin(angle) * radius, pull)
        val color = listOf(0xFF7CF7E4.toInt(), 0xFF6FB6FF.toInt(), -1, 0xFFA98BFF.toInt())[i % 4]
        c.drawCircle(x, y, 1.2f + 3.2f * z * z, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; alpha = (255 * (.25f + .7f * z)).toInt() })
    }
    val minutes = story.summary.minutesListened
    val count = (minutes * pyOut3(pyWindow(t, reveal - .2f, land - reveal + .2f))).toLong().coerceAtLeast(0)
    val digits = String.format(java.util.Locale.ROOT, "%,d", count)
    val size = 170f
    val p = typePaint(size, -1, Typeface.BOLD)
    p.textAlign = Paint.Align.CENTER
    p.setShadowLayer(8f, 0f, 4f, NativeColor.argb(80, 0, 0, 0))
    if (t > reveal) {
        val scale = 1f + .1f * sin(pyWindow(t, land, .4f) * PI.toFloat())
        c.save(); c.scale(scale, scale, 360f, 640f)
        c.drawText(digits, 360f, 700f, p)
        c.restore()
    }
    glyphsUp(c, "minutes", 360f, 800f, 72f, t, reveal + .25f, color = 0xFF7CF7E4.toInt(), centered = true)
    val days = minutes / 1_440.0
    val detail = if (days >= 1) "That's ${"%.1f".format(java.util.Locale.ROOT, days)} days of music." else "That's ${minutes / 60} hours of music."
    glyphsUp(c, detail, 360f, 1_090f, 35f, t, land + .4f, centered = true, weight = Typeface.NORMAL, stagger = .018f)
    drawShockwave(c, t, land, 360f, 650f, 0xFF7CF7E4.toInt())
    drawConfetti(c, t, land, 360f, 640f, intArrayOf(0xFF7CF7E4.toInt(), 0xFF6FB6FF.toInt(), -1), 90, 5)
}

private fun drawBusiest(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "One day went", "harder than the rest.")
    val busy = story.busiestDay ?: return
    val yaw = pyLerp(1.05f, .62f, pyOut3(pyWindow(t, 0f, 3f))) + .05f * sin(t * .6f)
    val tilt = .56f
    val cell = 19.5f
    val ca = cos(yaw); val sa = sin(yaw)
    val zoom = pyLerp(.82f, 1f, pyOut3(pyWindow(t, 0f, 2f)))
    fun project(x: Float, y: Float, z: Float): Offset2 {
        val xx = x * ca - y * sa
        val yy = x * sa + y * ca
        return Offset2(360f + xx * zoom, 750f + (yy * tilt - z) * zoom)
    }
    data class DayCell(val month: Int, val day: Int, val minutes: Long, val height: Float, val depth: Float)
    val maxMinutes = story.dayMinutes.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val cells = (1..12).flatMap { month ->
        val yearMonth = java.time.YearMonth.of(busy.year, month)
        (1..yearMonth.lengthOfMonth()).map { day ->
            val minutes = story.dayMinutes[java.time.LocalDate.of(busy.year, month, day)] ?: 0L
            val x = (day - 15) * cell
            val y = (month - 1 - 5.5f) * cell * 1.5f
            DayCell(month - 1, day - 1, minutes, (minutes.toFloat() / maxMinutes).pow(2.2f), x * sa + y * ca)
        }
    }.sortedBy { it.depth }
    val hit = pySpring(t - reveal, 1.8f, .42f)
    cells.forEach { d ->
        val x = (d.day - 15) * cell
        val y = (d.month - 5.5f) * cell * 1.5f
        val isBusy = d.month == busy.monthValue - 1 && d.day == busy.dayOfMonth - 1
        val grow = pySpring(t - .2f - d.month * .06f - d.day * .008f, 1.7f, .55f)
        val dist = hypot((d.day - busy.dayOfMonth).toFloat(), (d.month - (busy.monthValue - 1)) * 1.5f)
        val ring = if (t > reveal) kotlin.math.exp(-((dist - (t - reveal) * 22f).let { it * it }) / 6f) else 0f
        val h = if (isBusy) 80f * grow + 230f * hit + 8f * pyBeat(t, reveal) else (8f + 100f * d.height) * grow + 45f * ring
        val w = cell * .38f; val dp = cell * .55f
        val quad = listOf(project(x - w, y - dp, h), project(x + w, y - dp, h), project(x + w, y + dp, h), project(x - w, y + dp, h))
        val base = listOf(project(x - w, y - dp, 0f), project(x + w, y - dp, 0f), project(x + w, y + dp, 0f), project(x - w, y + dp, 0f))
        val color = if (isBusy && t > reveal) 0xFFFFD166.toInt() else listOf(0xFF4F7DFF.toInt(), 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt())[(d.height * 7).toInt().coerceIn(0, 2)]
        polygon(c, listOf(quad[3], quad[2], base[2], base[3]), color, .62f)
        polygon(c, listOf(quad[1], quad[2], base[2], base[1]), color, .78f)
        polygon(c, quad, color, 1f)
        if (isBusy && t > reveal) {
            val cx = (quad[0].x + quad[2].x) / 2f; val cy = (quad[0].y + quad[2].y) / 2f
            glow(c, cx, cy, 54f, 0xFFFFD166.toInt(), .7f)
        }
    }
    val dateLabel = busy.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.getDefault()))
    if (t > reveal) {
        val p = typePaint(100f, 0xFFFFD166.toInt(), Typeface.BOLD).apply { textAlign = Paint.Align.CENTER; alpha = (255 * pyWindow(t, reveal, .1f)).toInt() }
        c.save(); c.translate(360f, 370f); val scale = pyLerp(2.4f, 1f, pySpring(t - reveal, 2.2f, .5f)); c.scale(scale, scale); c.drawText(dateLabel, 0f, 20f, p); c.restore()
        glassPanel(c, RectF(60f, 1_090f + (1f - pySpring(t - reveal - .7f, 1.8f, .65f)) * 180f, 660f, 1_210f), .32f)
        val song = story.busiestDaySong
        text(c, "${story.busiestDayMinutes} minutes", 196f, 1_150f, 38f, -1, centered = false)
        text(c, song?.let { "${it.name} on repeat" } ?: "Your biggest listening day", 196f, 1_192f, 25f, 0xFFD2DCEB.toInt(), weight = Typeface.NORMAL)
    }
    drawShockwave(c, t, reveal, 360f, 600f, 0xFFFFD166.toInt())
    drawConfetti(c, t, reveal, 360f, 600f, intArrayOf(0xFFFFD166.toInt(), 0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt(), -1), 80, 12)
}

private fun drawClock(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "Your listening", "has a rhythm.")
    val cx = 360f; val cy = 650f; val inner = 122f; val outer = 262f
    val maxCount = (story.hourPlays.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
    fun point(hour: Float, radius: Float): Offset2 {
        val angle = hour / 24f * TAU - PI.toFloat() / 2f
        return Offset2(cx + cos(angle) * radius, cy + sin(angle) * radius)
    }
    val path = NativePath()
    for (k in 0 until 144) {
        val hour = k / 6f
        val i = floor(hour).toInt() % 24
        val f0 = hour - floor(hour)
        val f = f0 * f0 * (3f - 2f * f0)
        val a = story.hourPlays.getOrElse(i) { 0 }.toFloat() / maxCount
        val b = story.hourPlays.getOrElse((i + 1) % 24) { 0 }.toFloat() / maxCount
        val value = pyLerp(a, b, f)
        val grow = pySpring(t - .25f - k / 144f * .7f, 1.7f, .48f)
        val wobble = sin(k * .35f + t * 5f) * (3f + 14f * pyBeat(t, reveal))
        val p = point(hour, inner + ((outer - inner) * value + wobble) * grow)
        if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    path.close()
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x883FD6FF.toInt(); style = Paint.Style.STROKE; strokeWidth = 28f; maskFilter = android.graphics.BlurMaskFilter(26f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(cx, cy, outer, intArrayOf(0xFF3D1E9E.toInt(), 0xFFB56BFF.toInt(), 0xFFFF7AC6.toInt()), floatArrayOf(.35f, .72f, 1f), Shader.TileMode.CLAMP); alpha = 220 })
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f })
    for (hour in 0 until 24) {
        val p = point(hour.toFloat(), 290f)
        c.drawCircle(p.x, p.y, if (hour % 6 == 0) 4f else 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt() })
    }
    listOf(0 to "12a", 6 to "6a", 12 to "12p", 18 to "6p").forEach { (hour, label) ->
        val p = point(hour.toFloat(), 320f)
        text(c, label, p.x, p.y + 8f, 24f, 0x99FFFFFF.toInt(), centered = true, weight = Typeface.NORMAL)
    }
    val peak = story.peakHour ?: 0
    val angle = pyLerp(0f, 47f, pyInOut3(pyWindow(t, .3f, reveal - .3f)))
    for (k in 0 until 22) {
        val p = point(angle - k * .22f * (1f - pyWindow(t, reveal - .15f, .3f)), 290f)
        c.drawCircle(p.x, p.y, 13f - k * .5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE08A.toInt(); alpha = ((1f - k / 22f) * pyWindow(t, .3f, .2f) * 255f).toInt() })
    }
    c.drawCircle(cx, cy, 104f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0826.toInt() })
    if (t > reveal) {
        val p = pySpring(t - reveal, 2.2f, .45f)
        c.save(); c.translate(cx, cy); val s = pyLerp(2.6f, 1f, p) * (1f + .04f * pyBeat(t, reveal)); c.scale(s, s)
        text(c, formatReplayHour(peak), 0f, 20f, 62f, -1, centered = true)
        c.restore()
    }
    val personality = story.listeningPersonality ?: "Night Owl"
    glyphsUp(c, personality, 360f, 1_100f, 94f, t, reveal + .55f, color = 0xFFD7B8FF.toInt(), centered = true, stagger = .045f)
    glyphsUp(c, "Your peak listening hour", 360f, 1_160f, 32f, t, reveal + 1f, centered = true, weight = Typeface.NORMAL)
    drawShockwave(c, t, reveal, cx, cy, 0xFFFFE08A.toInt())
    val peakPoint = point(peak.toFloat(), 290f)
    glow(c, peakPoint.x, peakPoint.y, 30f, 0xFFFFE08A.toInt(), pyBeat(t, reveal))
}

private fun drawGenres(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "Your ears had", "a type.")
    val genres = story.summary.topGenres.take(5)
    val positions = listOf(Triple(360f, 570f, 190f), Triple(535f, 850f, 148f), Triple(205f, 880f, 132f), Triple(137f, 385f, 92f), Triple(360f, 1_080f, 106f))
    val palette = intArrayOf(0xFFFF4D8D.toInt(), 0xFFFF9F1C.toInt(), 0xFF3A86FF.toInt(), 0xFF9B5DE5.toInt(), 0xFF00BBA7.toInt())
    val total = genres.sumOf { it.plays }.coerceAtLeast(1)
    val order = genres.indices.reversed()
    order.forEach { i ->
        val item = genres[i]
        val (tx, ty, radius0) = positions[i]
        val start = if (i == 0) reveal else reveal - .9f + (genres.size - 1 - i) * .22f
        val u = t - start
        if (u <= 0f) return@forEach
        val p = pySpring(u, 1.35f, .5f)
        val angle = i * 2.4f
        val x = tx + (1f - p) * cos(angle) * 700f + sin(t * 1.3f + i) * 7f
        val y = ty + (1f - p) * sin(angle) * 900f + cos(t * 1.1f + i * 2) * 9f
        val squash = 1f + .09f * exp(-u * 3f) * sin(u * 18f)
        val percent = item.plays * 100f / total
        val radius = radius0 * (if (i == 0) 1f else (0.65f + .35f * percent / max(1f, genres.firstOrNull()?.plays?.times(100f / total) ?: 1f)))
        c.save(); c.translate(x, y); c.scale(squash, 2f - squash)
        c.drawCircle(0f, 24f, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; maskFilter = android.graphics.BlurMaskFilter(30f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
        val base = palette[i % palette.size]
        val light = shade(base, 1.45f)
        c.drawCircle(0f, 0f, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(-radius * .35f, -radius * .45f, radius * 1.7f, intArrayOf(light, base, shade(base, .35f)), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP) })
        c.drawOval(RectF(-radius * .55f, -radius * .86f, radius * .18f, -radius * .48f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; maskFilter = android.graphics.BlurMaskFilter(radius * .07f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
        c.drawCircle(0f, 0f, radius - 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4DFFFFFF; style = Paint.Style.STROKE; strokeWidth = 2f })
        fitText(c, item.name, 0f, 0f, radius * .42f, radius * 1.5f, -1, centered = true)
        text(c, "${percent.toInt()}%", 0f, radius * .38f, radius * .25f, 0xDFFFFFFF.toInt(), centered = true, weight = Typeface.BOLD)
        if (i == 0) text(c, "#1", 0f, -radius * .34f, 32f, 0xE6FFFFFF.toInt(), centered = true)
        c.restore()
    }
    val marquee = genres.firstOrNull()?.name?.uppercase() ?: "YOUR SOUND"
    val faint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF; textSize = 120f; typeface = Typeface.create("sans-serif-black", Typeface.BOLD); style = Paint.Style.STROKE; strokeWidth = 2f }
    repeat(4) { row -> c.drawText("$marquee  $marquee", -80f - t * 90f % 400f, 420f + row * 160f, faint) }
    drawShockwave(c, t, reveal, 360f, 570f, 0xFFFF9CC2.toInt())
    drawConfetti(c, t, reveal, 360f, 570f, palette, 72, 14)
}

private fun drawArtist(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 3.4f
    setupLine(c, t, "One artist", "owned your year.")
    val runners = story.summary.topArtists.drop(1).take(4).reversed()
    runners.forEachIndexed { index, item ->
        val u = t - (.55f + index * .62f)
        if (u <= 0f || u >= .9f) return@forEachIndexed
        val z = pyLerp(2_600f, 0f, pyOut3(pyWindow(u, 0f, .38f))) - 850f * pyWindow(u, .55f, .35f).let { it * it }
        val p = pySpring(u, 1.5f, .5f)
        val x = 360f - 700f * pyWindow(u, .55f, .35f).let { it * it }
        val scale = 260f / (260f + z)
        val alpha = pyWindow(u, 0f, .12f) * (1f - pyWindow(u, .68f, .2f))
        text(c, "#${runners.size - index + 1}   ${item.name}", x, 920f + (1f - p) * 380f, 43f, NativeColor.argb((255 * alpha).toInt(), 255, 255, 255), centered = true)
    }
    val charge = pyWindow(t, 2.9f, .5f)
    if (charge in .001f..0.999f) {
        val random = Random(2)
        repeat(90) {
            val a = random.nextFloat() * TAU
            val d = 180f + random.nextFloat() * 500f
            val p = (charge * 1.5f - random.nextFloat() * .5f).coerceIn(0f, 1f)
            val d1 = d * (1f - p * p)
            val d2 = d * (1f - max(0f, p - .09f).let { it * it })
            line(c, 360f + cos(a) * d1, 620f + sin(a) * d1, 360f + cos(a) * d2, 620f + sin(a) * d2, 0x99FFFFFF.toInt(), 3f)
        }
        glow(c, 360f, 620f, 90f * charge, -1, charge)
    }
    if (t > reveal) {
        val p = pySpring(t - reveal, 1.8f, .46f)
        val beat = pyBeat(t, reveal)
        c.save(); c.translate(360f, 620f); pyShake(c, t, reveal, 22f)
        c.rotate(t * 14f)
        repeat(16) { i ->
            val a = i / 16f * TAU
            val path = NativePath().apply { moveTo(0f, 0f); lineTo(cos(a - .07f) * 900f, sin(a - .07f) * 900f); lineTo(cos(a + .07f) * 900f, sin(a + .07f) * 900f); close() }
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NativeColor.argb((255 * (.045f + .05f * beat) * pyWindow(t, reveal, .4f)).toInt(), 255, 255, 255) })
        }
        c.restore()
        repeat(88) { i ->
            val a = i / 88f * TAU - PI.toFloat() / 2f
            val v = abs(sin(i * 1.7f + t * 7f) * sin(i * .41f - t * 3f))
            val length = (12f + 78f * v * (.35f + beat)) * min(p, 1f)
            val r0 = 225f * p
            line(c, 360f + cos(a) * r0, 620f + sin(a) * r0, 360f + cos(a) * (r0 + length), 620f + sin(a) * (r0 + length), if (i % 2 == 0) -1 else 0xFFFF9CC2.toInt(), 6f)
        }
        glyphsUp(c, story.summary.topArtists.firstOrNull()?.name ?: "Your top artist", 360f, 1_055f, 106f, t, reveal + .35f, centered = true, stagger = .05f)
        glyphsUp(c, "${story.summary.topArtists.firstOrNull()?.plays ?: 0} plays this year", 360f, 1_125f, 36f, t, reveal + .9f, color = 0xFFFFB3CE.toInt(), centered = true, weight = Typeface.NORMAL)
        drawShockwave(c, t, reveal, 360f, 620f, 0xFFFF9CC2.toInt())
        drawConfetti(c, t, reveal + .05f, 360f, 620f, intArrayOf(0xFFFF2D6F.toInt(), 0xFFFFC0D6.toInt(), 0xFF9B6BFF.toInt(), -1), 100, 7)
    }
}

private fun drawSong(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 3f
    setupLine(c, t, "And the song you", "couldn't let go of?")
    val beat = pyBeat(t, reveal)
    val cy = 600f
    if (t < reveal) {
        val u = pyWindow(t, .5f, reveal - .5f)
        val angle = 5f * PI.toFloat() * u.pow(2.6f)
        c.save(); c.translate(360f, cy + sin(t * 3f) * 10f); c.rotate(angle * 180f / PI.toFloat()); c.scale(.45f + .55f * pyOut3(pyWindow(t, .2f, .8f)), 1f)
        val rr = RectF(-215f, -215f, 215f, 215f)
        c.drawRoundRect(rr, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDD0C1420.toInt() })
        c.drawRoundRect(rr, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; style = Paint.Style.STROKE; strokeWidth = 3f })
        text(c, "?", 0f, 72f, 220f, -1, centered = true)
        c.restore()
    } else {
        val u = t - reveal
        val p = pySpring(u, 1.7f, .5f)
        val slide = pySpring(u - .35f, 1.3f, .72f)
        drawVinyl(c, 510f + 150f * slide, cy, 208f * (1f + .02f * beat), u * 200f)
        val x = 360f - 95f * slide
        c.save(); c.translate(x, cy); c.rotate((1f - p) * 88f); val size = 430f * (1f + .025f * beat); c.drawRoundRect(RectF(-size/2, -size/2, size/2, size/2), 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF244054.toInt() }); c.restore()
        glyphsUp(c, story.summary.topSongs.firstOrNull()?.name ?: "Song of the year", 360f, 1_055f, 94f, t, reveal + .3f, centered = true, stagger = .045f)
        glyphsUp(c, story.summary.topSongs.firstOrNull()?.detail ?: "", 360f, 1_115f, 44f, t, reveal + .7f, color = 0xFF7CF7E4.toInt(), centered = true, weight = Typeface.NORMAL)
        glyphsUp(c, "Played ${story.summary.topSongs.firstOrNull()?.plays ?: 0} times", 360f, 1_175f, 32f, t, reveal + 1.1f, centered = true, weight = Typeface.NORMAL)
    }
    repeat(48) { i ->
        val v = abs(sin(i * .9f + t * 8f) * sin(i * .23f - t * 4.3f))
        val h = (6f + 84f * v * (.3f + beat)) * pyWindow(t, reveal, .4f)
        val x = 58f + i * 12.7f
        c.drawRoundRect(RectF(x, 900f - h / 2f, x + 7f, 900f + h / 2f), 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE67CF7E4.toInt() })
    }
    drawShockwave(c, t, reveal, 360f, cy, 0xFF7CF7E4.toInt())
    drawConfetti(c, t, reveal + .03f, 360f, cy, intArrayOf(0xFF2BF0D8.toInt(), 0xFF5B8CFF.toInt(), 0xFFD36BFF.toInt(), -1), 100, 8)
}

private fun drawTopArtists(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "Your top artists", "take the stage.")
    for (i in 0..2) {
        val x = listOf(80f, 360f, 640f)[i]
        val sweep = sin(t * (.9f + i * .2f) + i * 2f) * .28f
        val path = NativePath().apply { moveTo(x, 260f); lineTo(x + sin(sweep - .09f) * 800f, 260f + cos(sweep - .09f) * 800f); lineTo(x + sin(sweep + .09f) * 800f, 260f + cos(sweep + .09f) * 800f); close() }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x, 260f, x, 960f, intArrayOf(0x38FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP) }
        c.drawPath(path, glow)
    }
    val artists = story.summary.topArtists.take(5)
    val xs = floatArrayOf(360f, 142f, 578f)
    val heights = floatArrayOf(300f, 215f, 150f)
    val revealTimes = floatArrayOf(1.6f, 1f, .55f)
    val colors = intArrayOf(0xFFFFC93C.toInt(), 0xFFC7D2E0.toInt(), 0xFFCD7F4B.toInt())
    for (i in 0..2) {
        val x = xs[i]; val rise = pySpring(t - revealTimes[i] + .25f, 1.6f, .6f); val base = 930f; val top = base - heights[i] * rise
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, top, 0f, base, intArrayOf(colors[i], NativeColor.argb(31, NativeColor.red(colors[i]), NativeColor.green(colors[i]), NativeColor.blue(colors[i]))), null, Shader.TileMode.CLAMP) }
        if (rise > 0f) {
            c.drawRoundRect(RectF(x - 100f, top, x + 100f, base), 14f, 14f, shade)
            c.drawRect(x - 100f, top, x + 100f, top + 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() })
            text(c, "${i + 1}", x, top + 100f, 96f, 0xE6FFFFFF.toInt(), centered = true)
        }
        artists.getOrNull(i)?.let { item ->
            val pop = pySpring(t - revealTimes[i], 2f, .42f)
            val nameAlpha = pyWindow(t - revealTimes[i], .15f, .25f)
            text(c, item.name, x, top - 24f, 28f, NativeColor.argb((255 * nameAlpha).toInt(), 255, 255, 255), centered = true)
            if (i == 2 && t > 1.95f) drawCrown(c, x, 450f - (1f - pySpring(t - 1.95f, 2.2f, .4f)) * 120f)
            if (i == 2) glow(c, x, top - 165f, 120f, colors[i], .5f + .5f * pyBeat(t, reveal))
            @Suppress("UNUSED_VARIABLE") val keepPop = pop
        }
    }
    drawShockwave(c, t, reveal, 360f, 520f, 0xFFFFC93C.toInt())
    drawConfetti(c, t, reveal + .1f, 360f, 480f, intArrayOf(0xFFFFC93C.toInt(), 0xFFFF5C9A.toInt(), 0xFF7DD3FC.toInt(), -1), 100, 15)
    artists.drop(3).take(2).forEachIndexed { n, item ->
        val p = pySpring(t - reveal - .55f - n * .18f, 1.8f, .65f)
        if (p > 0f) {
            val y = 975f + n * 112f + (1f - p) * 150f
            glassPanel(c, RectF(52f + (1f - p) * 420f, y, 668f, y + 96f), 48f)
            text(c, "${n + 4}", 92f, y + 62f, 40f, 0xCCFFFFFF.toInt())
            text(c, item.name, 220f, y + 60f, 31f)
        }
    }
}

private fun drawTopSongs(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "And right behind", "your number one.")
    val rows = story.summary.topSongs.drop(1).take(4)
    rows.forEachIndexed { index, item ->
        val start = .55f + index * .35f
        val u = t - start
        val p = pySpring(u, 1.5f, .62f)
        val deck = pySpring(t - .15f - index * .04f, 1.6f, .7f)
        val cy = pyLerp(1_500f - 320f * deck + index * 10f, 386f + index * 215f, p)
        val left = 40f
        val rect = RectF(left, cy - 96f, 680f, cy + 96f)
        glassPanel(c, rect, 30f)
        val plays = item.plays.toFloat(); val maxPlays = rows.firstOrNull()?.plays?.coerceAtLeast(1)?.toFloat() ?: 1f
        text(c, item.name, 208f + (1f - p) * 40f, cy - 28f, 35f)
        text(c, item.detail, 208f, cy + 10f, 25f, 0xFF6EE7B7.toInt(), Typeface.NORMAL)
        c.drawRoundRect(RectF(208f, cy + 36f, 478f, cy + 46f), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF })
        c.drawRoundRect(RectF(208f, cy + 36f, 208f + 270f * plays / maxPlays * pyOut3(pyWindow(u, .35f, 1f)), cy + 46f), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6EE7B7.toInt() })
        text(c, "${item.plays} plays", 208f, cy + 76f, 23f, 0xB3FFFFFF.toInt(), Typeface.NORMAL)
        text(c, "${index + 2}", 620f, cy - 28f, 58f, 0x66FFFFFF.toInt(), centered = true)
        repeat(5) { j ->
            val h = 8f + 36f * abs(sin(t * 9f + j * 1.7f + index)) * (.35f + pyBeat(t, reveal))
            c.drawRoundRect(RectF(560f + j * 16f, cy + 70f - h, 568f + j * 16f, cy + 70f), 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE66EE7B7.toInt() })
        }
        drawVinyl(c, left + 78f + 66f * pySpring(u - .3f, 1.3f, .7f), cy, 70f, t * 160f + index * 40f)
    }
    drawShockwave(c, t, reveal, 360f, 700f, 0xFF6EE7B7.toInt())
    drawConfetti(c, t, reveal + .1f, 360f, 700f, intArrayOf(0xFF6EE7B7.toInt(), 0xFF60A5FA.toInt(), 0xFFC084FC.toInt(), -1), 60, 16)
}

private fun drawAlbums(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "Albums you lived", "inside of.")
    val cy = 530f
    repeat(3) { k -> c.drawOval(RectF(60f + k * 40f, cy + 150f + k * 8f, 660f - k * 40f, cy + 250f - k * 8f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFB067; style = Paint.Style.STROKE; strokeWidth = 3f }) }
    val spin = -3f * TAU * (1f - pyOut3(pyWindow(t, .1f, reveal + .25f)))
    val wobb = if (t > reveal + .3f) (1f - pySpring(t - reveal - .3f, 1.6f, .35f)) * .1f else 0f
    val items = story.summary.topAlbums.take(5)
    items.forEachIndexed { index, item ->
        val a = index / max(1f, items.size.toFloat()) * TAU + spin + wobb
        val front = cos(a)
        val x = 360f + sin(a) * 255f * pySpring(t - .1f, 1.4f, .7f)
        val z = (1f - front) * 330f
        val size = 278f + if (index == 0) 57f * pySpring(t - reveal, 1.8f, .45f) else 0f
        val rect = RectF(x - size / 2, cy - size / 2 - 16f * (1f - front), x + size / 2, cy + size / 2 - 16f * (1f - front))
        c.drawRoundRect(rect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NativeColor.argb((180 - (z / 5f).toInt()).coerceIn(40, 180), 14, 19, 40) })
        c.drawRoundRect(rect, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; style = Paint.Style.STROKE; strokeWidth = 3f })
        if (index == 0 && t > reveal) glow(c, x, cy, 190f, 0xFFFF8A4C.toInt(), .7f + .3f * pyBeat(t, reveal))
        fitText(c, item.name, x, cy + size * .35f, 34f, size * .8f, -1, centered = true)
    }
    val top = items.firstOrNull()
    if (top != null && t > reveal + .25f) {
        glyphsUp(c, top.name, 360f, 822f, 74f, t, reveal + .25f, centered = true)
        text(c, "${top.detail} · ${top.plays} plays", 360f, 866f, 28f, 0xFFFFC59B.toInt(), centered = true, weight = Typeface.NORMAL)
    }
    items.drop(1).take(4).forEachIndexed { index, item ->
        val p = pySpring(t - reveal - .45f - (index + 1) * .14f, 1.8f, .66f)
        if (p > 0f) {
            val x = 44f + (index % 2) * 322f; val y = 912f + (index / 2) * 160f + (1f - p) * 220f
            glassPanel(c, RectF(x, y, x + 310f, y + 142f), 24f)
            fitText(c, item.name, x + 130f, y + 84f, 27f, 168f)
            text(c, "${index + 2} · ${item.plays} plays", x + 130f, y + 114f, 20f, 0xB3FFC59B.toInt(), Typeface.NORMAL)
        }
    }
    drawShockwave(c, t, reveal, 360f, cy, 0xFFFFB067.toInt())
    drawConfetti(c, t, reveal + .05f, 360f, cy, intArrayOf(0xFFFFB067.toInt(), 0xFFFF5C9A.toInt(), 0xFFFFE08A.toInt(), -1), 75, 17)
}

private fun drawMonths(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    setupLine(c, t, "Twelve months,", "twelve obsessions.")
    val tops = story.monthTops
    if (tops.isEmpty()) return
    val raw = pyWindow(t, .9f, 4.4f) * tops.lastIndex.coerceAtLeast(0)
    val whole = floor(raw)
    val fraction = raw - whole
    val cur = whole + pyInOut3(fraction) * .7f + fraction * .3f
    val intro = pySpring(t - .25f, 1.4f, .65f)
    tops.indices.sortedByDescending { abs(it - cur) }.forEach { i ->
        val d = i - cur
        if (abs(d) > 3.4f) return@forEach
        val side = d.coerceIn(-1f, 1f)
        val x = 360f + d * 302f + (1f - intro) * 900f
        val y = 630f
        val cardSide = 278f
        val rect = RectF(x - cardSide / 2f, y - cardSide / 2f, x + cardSide / 2f, y + cardSide / 2f)
        c.drawRoundRect(rect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NativeColor.argb((255f * (.9f - abs(d) * .18f).coerceIn(.25f, .9f)).toInt(), 16, 26, 34) })
        c.drawRoundRect(rect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; style = Paint.Style.STROKE; strokeWidth = 3f })
        c.save(); c.rotate(-side * 7f, x, y)
        val monthName = java.time.Month.of(tops[i].month).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()).uppercase()
        text(c, monthName, x, y - 150f, 50f, 0xFFFFD08A.toInt(), centered = true)
        fitText(c, tops[i].item.name, x, y + 155f, 36f, 260f, -1, centered = true)
        c.restore()
    }
    val selected = cur.roundToInt().coerceIn(tops.indices)
    text(c, tops[selected].item.name, 360f, 1_115f, 48f, -1, centered = true)
    for (m in tops.indices) {
        val x = 82f + m * (538f / max(1, tops.lastIndex))
        val on = (1f - abs(cur - m)).coerceIn(0f, 1f)
        c.drawRoundRect(RectF(x - 5f, 1_170f - 8f - 22f * on, x + 5f, 1_170f + 8f + 22f * on), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (m > cur) 0x80FFFFFF.toInt() else 0xFFFFD08A.toInt() })
    }
}

private fun drawDiscovery(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val reveal = 1.6f
    setupLine(c, t, "You went", "exploring.")
    fun travel(at: Float) = 160f * at + 2_800f / 1.5f * (1f - exp(-max(at, 0f) * 1.5f)) + 500f * pyOut3(pyWindow(at, 1.35f, .6f))
    val random = Random(31)
    repeat(330) {
        val angle = random.nextFloat() * TAU
        val radius = 60f + random.nextFloat() * 700f
        val startDepth = random.nextFloat() * 2_000f
        val z = ((startDepth - travel(t)) % 2_000f + 2_000f) % 2_000f + 40f
        val z2 = z + max(4f, (travel(t) - travel(t - .06f)) * 1.1f)
        val near = 260f / z
        val far = 260f / z2
        if (near > 6f) return@repeat
        val color = when (it % 3) { 0 -> -1; 1 -> 0xFF9BE8FF.toInt(); else -> 0xFFC9B6FF.toInt() }
        val alpha = ((2_000f - z) / 900f).coerceIn(0f, 1f)
        line(c, 360f + cos(angle) * radius * far, 690f + sin(angle) * radius * far,
            360f + cos(angle) * radius * near, 690f + sin(angle) * radius * near, color.withAlpha(alpha), 1f + min(4f, near * 1.4f))
    }
    val metrics = listOf(Triple("${story.summary.songs}", "different songs", 0xFF7DF9FF.toInt()), Triple("${story.summary.artists}", "artists", 0xFFC4A8FF.toInt()), Triple("${story.albums}", "albums", 0xFFFF9BD2.toInt()))
    metrics.forEachIndexed { index, (value, label, color) ->
        val count = value.toLongOrNull() ?: 0L
        val start = reveal + index * .55f
        val p = pySpring(t - start, 1.9f, .52f)
        if (t <= start || count <= 0) return@forEachIndexed
        val y = 400f + index * 270f
        c.save(); c.translate(360f, y); val scale = pyLerp(.15f, 1f, p) * (1f + .025f * pyBeat(t, reveal)); c.scale(scale, scale)
        val rect = RectF(-290f, -110f, 290f, 120f)
        glassPanel(c, rect, 46f)
        c.drawRoundRect(rect, 46f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color and 0x88000000.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f })
        val valueNow = (count * pyOut3(pyWindow(t, start, 1.2f))).toLong()
        text(c, String.format(java.util.Locale.ROOT, "%,d", valueNow), 0f, 34f, 130f, color, centered = true)
        text(c, label, 0f, 88f, 32f, -1, centered = true, weight = Typeface.NORMAL)
        c.restore()
        if (index == 0) drawShockwave(c, t, start, 360f, y, color)
    }
    drawConfetti(c, t, reveal + 1.1f, 360f, 940f, intArrayOf(0xFF7DF9FF.toInt(), 0xFFC4A8FF.toInt(), 0xFFFF9BD2.toInt(), -1), 68, 18)
}

private fun drawSummary(c: NativeCanvas, story: ReplayYearStory, t: Float) {
    val p = pySpring(t - .1f, 1.2f, .6f)
    val settle = 1f - pyInOut3(pyWindow(t, 3.6f, 1.2f))
    val tilt = (1f - p) * 2.6f + sin(t * 1.7f) * .16f * settle
    val cardScale = pyLerp(.85f, 1f, p)
    c.save()
    c.translate(360f, 682f)
    c.rotate(tilt * 180f / PI.toFloat())
    c.scale(cardScale * 600f / 640f, cardScale * 976f / 1_040f)
    c.translate(-320f, -520f)

    val poster = RectF(0f, 0f, 640f, 1_040f)
    val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 640f, 1_040f, intArrayOf(0xFF2A0E55.toInt(), 0xFF8A1253.toInt(), 0xFF0F172A.toInt()), null, Shader.TileMode.CLAMP)
    }
    c.drawRoundRect(poster, 40f, 40f, background)
    repeat(10) { k -> c.drawCircle(588f, 62f, 60f + k * 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0DFFFFFF; style = Paint.Style.STROKE; strokeWidth = 14f }) }

    glyphsUp(c, "Replay ${story.year}", 252f, 138f, 82f, t, .7f, weight = Typeface.BOLD, stagger = .025f)
    glyphsUp(c, "in sound", 252f, 214f, 70f, t, .9f, color = 0xFFFF9BD2.toInt(), weight = Typeface.BOLD, stagger = .03f)
    val artistStart = 1.15f
    val songStart = 1.3f
    text(c, "Top artists", 36f, 322f, 27f, 0xA6FFFFFF.toInt().withAlpha(pyWindow(t, artistStart, .3f)), weight = Typeface.BOLD)
    text(c, "Top songs", 338f, 322f, 27f, 0xA6FFFFFF.toInt().withAlpha(pyWindow(t, songStart, .3f)), weight = Typeface.BOLD)
    story.summary.topArtists.take(5).forEachIndexed { i, item ->
        val start = artistStart + .1f + i * .11f
        val q = pySpring(t - start, 1.9f, .65f)
        val y = 378f + i * 62f + (1f - q) * 40f
        val alpha = q.coerceIn(0f, 1f)
        text(c, "${i + 1}", 36f, y, 30f, 0xFFFF9BD2.toInt().withAlpha(alpha))
        fitText(c, item.name, 66f, y, 30f, 238f, 0xFFFFFFFF.toInt().withAlpha(alpha))
    }
    story.summary.topSongs.take(5).forEachIndexed { i, item ->
        val start = songStart + .1f + i * .11f
        val q = pySpring(t - start, 1.9f, .65f)
        val y = 378f + i * 62f + (1f - q) * 40f
        val alpha = q.coerceIn(0f, 1f)
        text(c, "${i + 1}", 338f, y, 30f, 0xFFFF9BD2.toInt().withAlpha(alpha))
        fitText(c, item.name, 368f, y, 30f, 238f, 0xFFFFFFFF.toInt().withAlpha(alpha))
    }
    val stats = pyWindow(t, 2.1f, .3f)
    c.drawRect(36f, 818f, 604f, 820f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38FFFFFF.toInt().withAlpha(stats) })
    text(c, "Minutes", 36f, 872f, 27f, 0xA6FFFFFF.toInt().withAlpha(stats), weight = Typeface.BOLD)
    val minutes = (story.summary.minutesListened * pyOut3(pyWindow(t, 2.1f, 1.2f))).toLong()
    text(c, String.format(java.util.Locale.ROOT, "%,d", minutes), 36f, 942f, 68f, -1.withAlpha(stats))
    text(c, "Top genre", 338f, 872f, 27f, 0xA6FFFFFF.toInt().withAlpha(stats), weight = Typeface.BOLD)
    fitText(c, story.summary.topGenres.firstOrNull()?.name ?: "—", 338f, 942f, 58f, 260f, -1.withAlpha(stats))
    text(c, "${story.listeningPersonality ?: "Replay"} · Trosic Replay", 320f, 1_006f, 26f, 0x99FFFFFF.toInt().withAlpha(stats), centered = true, weight = Typeface.NORMAL)

    val foil = pyWindow(t, 1f, .4f) * settle
    if (foil > 0f) {
        val shimmer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(sin(t * 1.7f) * 520f, 400f, 640f + sin(t * 1.7f) * 520f, 900f,
                intArrayOf(0x005EEAD4, 0x335EEAD4, 0x44FDE68A, 0x33F0ABFC, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN)
        }
        c.drawRect(poster, shimmer)
    }
    c.drawRoundRect(poster, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73FFFFFF; style = Paint.Style.STROKE; strokeWidth = 2.5f })
    c.restore()
    drawConfetti(c, t, 1.6f, 360f, 300f, intArrayOf(0xFFFF5CB0.toInt(), 0xFFFDE68A.toInt(), 0xFF5EEAD4.toInt(), -1), 100, 19)
}

private fun drawVinyl(c: NativeCanvas, cx: Float, cy: Float, radius: Float, angle: Float) {
    c.drawCircle(cx, cy + 16f, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt(); maskFilter = android.graphics.BlurMaskFilter(24f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
    c.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(cx - radius * .2f, cy - radius * .3f, radius, intArrayOf(0xFF303039.toInt(), 0xFF0B0B0F.toInt()), null, Shader.TileMode.CLAMP) })
    var r = radius * .45f
    while (r < radius - 6f) { c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x12FFFFFF; style = Paint.Style.STROKE; strokeWidth = 1.2f }); r += 7f }
    c.save(); c.rotate(angle, cx, cy); c.drawCircle(cx, cy, radius * .38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF20C4B4.toInt() }); c.restore()
    c.drawCircle(cx, cy, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111111.toInt() })
}

private fun drawCrown(c: NativeCanvas, x: Float, y: Float) {
    val path = NativePath().apply { moveTo(x - 52f, y + 20f); lineTo(x - 62f, y - 32f); lineTo(x - 26f, y - 6f); lineTo(x, y - 46f); lineTo(x + 26f, y - 6f); lineTo(x + 62f, y - 32f); lineTo(x + 52f, y + 20f); close() }
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFC93C.toInt(); maskFilter = android.graphics.BlurMaskFilter(14f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE08A.toInt() })
}

private fun drawShockwave(c: NativeCanvas, t: Float, at: Float, cx: Float, cy: Float, color: Int) {
    repeat(3) { i ->
        val p = pyWindow(t, at + i * .09f, 1f)
        if (p > 0f && p < 1f) c.drawCircle(cx, cy, 40f + pyOut3(p) * 720f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; alpha = (255 * (1f - p) * (1f - p) * .8f).toInt(); style = Paint.Style.STROKE; strokeWidth = 26f * (1f - p) + 1f
        })
    }
    val flash = pyWindow(t, at, .35f)
    if (flash in .001f..0.999f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(cx, cy, 620f, intArrayOf(NativeColor.argb((140 * (1f - flash).pow(3)).toInt(), 255, 255, 255), NativeColor.TRANSPARENT), null, Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, DESIGN_W, DESIGN_H, p)
    }
}

private fun drawConfetti(c: NativeCanvas, t: Float, at: Float, cx: Float, cy: Float, colors: IntArray, n: Int, seed: Int) {
    val u = t - at
    if (u < 0f || u > 2.6f) return
    val random = Random(seed)
    repeat(n) { i ->
        val angle = random.nextFloat() * TAU
        val speed = .35f + random.nextFloat()
        val z = random.nextFloat()
        val spin = random.nextFloat() * TAU
        val drag = (1f - exp(-u * 3f)) / 3f
        val x = cx + cos(angle) * speed * 1_500f * drag * (.5f + z)
        val y = cy + sin(angle) * speed * 1_500f * drag * (.5f + z) - 120f * drag + 190f * u * u * (.4f + z)
        val alpha = ((2.6f - u).coerceIn(0f, 1f) * (.35f + .65f * z) * 255f).toInt()
        val side = 5f + 17f * z * z
        c.save(); c.translate(x, y); c.rotate((spin + u * (3f + 6f * z)) * 180f / PI.toFloat())
        c.scale(1f, abs(cos(u * 7f + spin)) * .9f + .1f)
        c.drawRoundRect(RectF(-side, -side * .45f, side, side * .45f), 2f, 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors[i % colors.size]; this.alpha = alpha; maskFilter = if (z > .85f) android.graphics.BlurMaskFilter(3f, android.graphics.BlurMaskFilter.Blur.NORMAL) else null })
        c.restore()
    }
}

private fun glassPanel(c: NativeCanvas, rect: RectF, radius: Float) {
    c.drawRoundRect(RectF(rect.left, rect.top + 14f, rect.right, rect.bottom + 14f), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59000000; maskFilter = android.graphics.BlurMaskFilter(18f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
    c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47FFFFFF })
    c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, intArrayOf(0x2BFFFFFF, 0x12FFFFFF, 0x1CFFFFFF), null, Shader.TileMode.CLAMP) })
    c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; style = Paint.Style.STROKE; strokeWidth = 1.5f })
}

private fun polygon(c: NativeCanvas, points: List<Offset2>, color: Int, alpha: Float) {
    val path = NativePath().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
    c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; this.alpha = (alpha * 255).toInt() })
}

private fun glow(c: NativeCanvas, x: Float, y: Float, radius: Float, color: Int, alpha: Float) {
    if (radius <= 0f || alpha <= 0f) return
    c.drawCircle(x, y, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y, radius, intArrayOf(color.withAlpha(alpha.coerceIn(0f, 1f)), color.withAlpha(0f), NativeColor.TRANSPARENT), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP) })
}

private fun line(c: NativeCanvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
    c.drawLine(x1, y1, x2, y2, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = width; strokeCap = Paint.Cap.ROUND })
}

private fun setupLine(c: NativeCanvas, t: Float, first: String, second: String) {
    glyphsUp(c, first, 48f, 190f, 44f, t, .12f, weight = Typeface.NORMAL, stagger = .018f)
    glyphsUp(c, second, 48f, 246f, 44f, t, .3f, weight = Typeface.BOLD, stagger = .018f)
}

private fun glyphsUp(c: NativeCanvas, value: String, x: Float, y: Float, size: Float, t: Float, start: Float, color: Int = -1, centered: Boolean = false, weight: Int = Typeface.BOLD, stagger: Float = .035f) {
    val p = typePaint(size, color, weight)
    var left = if (centered) x - p.measureText(value) / 2f else x
    c.save(); c.clipRect(0f, y - size * 1.05f, DESIGN_W, y + size * .28f)
    value.forEachIndexed { index, ch ->
        val now = t - start - index * stagger
        val spring = pySpring(now, 2.3f, .62f)
        if (now > 0f) c.drawText(ch.toString(), left, y + (1f - spring) * size * 1.25f, p)
        left += p.measureText(ch.toString())
    }
    c.restore()
}

private fun text(c: NativeCanvas, value: String, x: Float, y: Float, size: Float, color: Int = -1, weight: Int = Typeface.BOLD, centered: Boolean = false) {
    val p = typePaint(size, color, weight)
    c.drawText(value, if (centered) x - p.measureText(value) / 2f else x, y, p)
}

private fun fitText(c: NativeCanvas, value: String, x: Float, y: Float, size: Float, maxWidth: Float, color: Int = -1, centered: Boolean = false) {
    val p = typePaint(size, color, Typeface.BOLD)
    if (p.measureText(value) > maxWidth) p.textSize = size * maxWidth / p.measureText(value)
    c.drawText(value, if (centered) x - p.measureText(value) / 2f else x, y, p)
}

private fun centered(c: NativeCanvas, value: String, x: Float, y: Float, p: Paint) {
    c.drawText(value, x - p.measureText(value) / 2f, y, p)
}

private fun typePaint(size: Float, color: Int, weight: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
    textSize = size
    this.color = color
    typeface = Typeface.create("sans-serif", weight)
}

private fun pyShake(c: NativeCanvas, t: Float, at: Float, amplitude: Float) {
    val u = t - at
    if (u in 0f.. .5f) {
        val k = exp(-u * 9f) * amplitude
        c.translate(sin(u * 90f) * k, cos(u * 77f) * k * .7f)
    }
}

private fun pySpring(t: Float, frequency: Float = 2.4f, damping: Float = .55f): Float {
    if (t <= 0f) return 0f
    val w = 2f * PI.toFloat() * frequency
    val wd = w * kotlin.math.sqrt(1f - damping * damping)
    return 1f - exp(-damping * w * t) * (cos(wd * t) + damping * w / wd * sin(wd * t))
}

private fun pyBeat(t: Float, reveal: Float): Float {
    val after = t - reveal
    return if (after < 0f) 0f else exp(-((after % .5f) * 9f))
}

private fun pyWindow(t: Float, start: Float, duration: Float): Float = ((t - start) / duration.coerceAtLeast(.001f)).coerceIn(0f, 1f)
private fun pyOut3(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)
private fun pyInOut3(x: Float): Float = if (x < .5f) 4f * x * x * x else 1f - ((-2f * x + 2f).let { it * it * it }) / 2f
private fun pyLerp(a: Float, b: Float, p: Float): Float = a + (b - a) * p
private fun shade(color: Int, multiplier: Float): Int = NativeColor.rgb((NativeColor.red(color) * multiplier).toInt().coerceIn(0, 255), (NativeColor.green(color) * multiplier).toInt().coerceIn(0, 255), (NativeColor.blue(color) * multiplier).toInt().coerceIn(0, 255))
private fun Long.argb(alpha: Float = 1f): Int = NativeColor.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), ((this shr 16) and 0xFF).toInt(), ((this shr 8) and 0xFF).toInt(), (this and 0xFF).toInt())
private fun Int.withAlpha(alpha: Float): Int = NativeColor.argb((alpha * 255f).toInt().coerceIn(0, 255), NativeColor.red(this), NativeColor.green(this), NativeColor.blue(this))
private fun seeded(seed: Int, min: Float, max: Float): Float = Random(seed).nextFloat() * (max - min) + min
private data class Offset2(val x: Float, val y: Float)
private const val DESIGN_W = 720f
private const val DESIGN_H = 1280f
private const val TAU = 6.28318530718f
