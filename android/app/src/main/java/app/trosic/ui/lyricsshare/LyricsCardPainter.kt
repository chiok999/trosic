package app.trosic.ui.lyricsshare

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import app.trosic.R
import app.trosic.ui.amll.model.PaletteColors
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The picked lines as one picture, drawn to a bitmap you can send.
 *
 * Drawn with `Bitmap` + `android.graphics.Canvas`, never screenshotted from
 * the lyrics screen: a screenshot carries the scrubber, whichever lines
 * happened to be on screen and that phone's status bar, so two people sharing
 * the same verse would send two different pictures. A card laid out here is
 * the verse, the sleeve and Trosic's mark — and it is only as tall as that
 * verse needs (the card) or exactly the story frame (9:16), both keeping it
 * inside 1080x1920 at full size. Keeping it there is the picker's job, by
 * refusing more words at the pick rather than shrinking them here.
 *
 * The look is Trosic's own lyrics screen, flattened to a still: the palette
 * gradient the background is built from, Outfit for the words (the face the
 * player sets its lines in), Manrope for the song credit (the face its
 * header uses), and the white soundwave glyph + wordmark in the header —
 * the monochrome mark tinted white, so it reads on any palette without the
 * blue launcher squircle fighting the album's colours.
 *
 * Adapted from BitChord's lyrics card (GPLv3, like Trosic): the ladder, the
 * wrap, the two layouts and the placement math are theirs; the backdrop,
 * type, brand and geometry constants are Trosic's.
 */
internal suspend fun lyricsCardPainter(
    context: Context,
    request: LyricsShareRequest,
    story: Boolean = false,
    /** The Trosic mark at the top right; without it the passage moves up into its room. */
    showLogo: Boolean = true,
    /** Card width in pixels; every measurement scales from the 1080 design width. */
    cardWidthPx: Int = 1080,
): LyricsCardPainter = withContext(Dispatchers.Default) {
    val scale = cardWidthPx / 1080f
    val type = CardFonts(context)
    val cover = request.artworkUrl?.let { loadCover(context, it) }
    val glyph = loadGlyph(context)
    val layout = if (story) {
        layoutStory(request, type, cover, glyph, showLogo, scale)
    } else {
        layoutCard(request, type, cover, glyph, showLogo, scale)
    }
    LyricsCardPainter(layout, request.lines)
}

/** A row of the passage, and where it sits on the card. */
internal class PlacedRow(val row: Row, val x: Float, val baseline: Float)

internal class CardLayout(
    val width: Int,
    val height: Int,
    val base: Bitmap,
    val rows: List<PlacedRow>,
)

/** Places [plan]'s rows from [top] down, starting at [x], right-aligning RTL lines. */
private fun place(plan: Plan, x: Float): List<PlacedRow> {
    var y = plan.top
    return plan.rows.map { row ->
        val baseline = y + row.gapBefore - row.paint.ascent() +
            if (row.isGap) row.paint.textSize * GAP_MARKER_OFFSET else 0f
        y += row.gapBefore + row.height
        val rowW = row.paint.measureText(row.text)
        val rowX = if (row.rtl) x + plan.width - rowW else x
        PlacedRow(row, rowX, baseline)
    }
}

private fun layoutCard(
    request: LyricsShareRequest,
    type: CardFonts,
    cover: Bitmap?,
    glyph: Bitmap?,
    showLogo: Boolean,
    s: Float,
): CardLayout {
    // No room is reserved for the words to sit in: they get their own height,
    // and the card is built down from that number. A chorus comes out a strip
    // barely taller than its own text instead of a 9:16 sheet with a paragraph
    // floating in the middle of it, and the size comes down only as far as the
    // ladder goes — past that the frame gives rather than the type does.
    val headTop = if (showLogo) (HEADER_BOTTOM + GAP_ABOVE_BODY) * s else FOOTER_PAD * s
    val frameRoom = MAX_CARD_H * s - FOOTER_THUMB * s - FOOTER_PAD * s - GAP_BELOW_BODY * s - headTop
    val plan = fittestPlan(type, request.lines, frameRoom, CARD_CONTENT_W * s, FIT_LADDER, s, headTop)
    val bodyBottom = headTop + plan.content
    val cardH = bodyBottom + GAP_BELOW_BODY * s + FOOTER_THUMB * s + FOOTER_PAD * s

    val bitmap = createBitmap((CARD_W * s).roundToInt(), cardH.roundToInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), backdropPaint(request.palette, bitmap.width.toFloat(), bitmap.height.toFloat()))

    // ── Header ──────────────────────────────────────────────────────────────
    // The mark alone, at the top right: the white soundwave glyph (no blue
    // squircle behind it) beside the wordmark, both in very light white so
    // neither is at the mercy of the gradient underneath.
    if (showLogo) {
        val wordmark = textPaint(type.outfit800, 40f * s, BRAND_WHITE, tracking = 0.01f).apply {
            textAlign = Paint.Align.RIGHT
            setShadowLayer(10f * s, 0f, 2f * s, 0x66000000)
        }
        canvas.drawText(BRAND, CARD_W * s - CARD_MARGIN * s, HEADER_BASELINE * s, wordmark)
        drawGlyph(canvas, glyph, CARD_W * s - CARD_MARGIN * s - wordmark.measureText(BRAND) - LOGO_GAP * s, HEADER_BASELINE * s, 54f * s)
    }

    // ── Footer ──────────────────────────────────────────────────────────────
    // Which song this is, in the player header's own faces: bold title over a
    // dimmer artist, beside the sleeve.
    val thumbY = cardH - FOOTER_PAD * s - FOOTER_THUMB * s
    drawThumb(canvas, request.palette, cover, CARD_MARGIN * s, thumbY, FOOTER_THUMB * s)
    val textX = (CARD_MARGIN + FOOTER_THUMB) * s + 34f * s
    val room = CARD_W * s - CARD_MARGIN * s - textX
    val title = textPaint(type.manrope700, 50f * s, Color.WHITE)
    canvas.drawText(ellipsised(request.title, title, room), textX, thumbY + 74f * s, title)
    val artist = textPaint(type.manrope500, 42f * s, 0x99FFFFFF.toInt())
    canvas.drawText(ellipsised(request.artist, artist, room), textX, thumbY + 132f * s, artist)

    // ── The passage ─────────────────────────────────────────────────────────
    return CardLayout(bitmap.width, bitmap.height, bitmap, place(plan, CARD_MARGIN * s))
}

/**
 * The story: the whole 9:16 frame is the palette gradient, and the passage
 * sits in a small frosted card in the middle of it with the song under the
 * words — so a story app's own furniture at the top and bottom never lands on
 * the words. The panel is a dark veil rather than a light one: that is the
 * material Trosic's own glass uses, and it keeps white Outfit legible on the
 * brightest palettes.
 */
private fun layoutStory(
    request: LyricsShareRequest,
    type: CardFonts,
    cover: Bitmap?,
    glyph: Bitmap?,
    showLogo: Boolean,
    s: Float,
): CardLayout {
    val height = MAX_CARD_H * s
    val width = CARD_W * s
    val bitmap = createBitmap(width.roundToInt(), height.roundToInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, width, height, backdropPaint(request.palette, width, height))

    val left = (width - STORY_PANEL_W * s) / 2f
    val contentW = (STORY_PANEL_W - STORY_PAD * 2) * s
    val bandH = (STORY_BAND_PAD * 2 + STORY_THUMB) * s
    val lyricRoom = STORY_PANEL_MAX_H * s - STORY_PAD * 2 * s - bandH
    val plan = fittestPlan(type, request.lines, lyricRoom, contentW, STORY_LADDER, s, 0f)
    val panelH = STORY_PAD * s + plan.content + STORY_PAD * s + bandH
    val top = (height - panelH) / 2f
    val panel = RectF(left, top, left + STORY_PANEL_W * s, top + panelH)

    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    fill.color = 0x80000000.toInt()
    canvas.drawRoundRect(panel, STORY_RADIUS * s, STORY_RADIUS * s, fill)
    fill.color = 0x14FFFFFF
    canvas.drawRoundRect(panel, STORY_RADIUS * s, STORY_RADIUS * s, fill)
    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * s
        color = 0x33FFFFFF
    }
    val bandTop = panel.bottom - bandH
    canvas.withClip(Path().apply { addRoundRect(panel, STORY_RADIUS * s, STORY_RADIUS * s, Path.Direction.CW) }) {
        fill.color = 0x1AFFFFFF
        drawRect(panel.left, bandTop, panel.right, panel.bottom, fill)
    }
    canvas.drawRoundRect(panel, STORY_RADIUS * s, STORY_RADIUS * s, rim)

    // The song, and under it the brand in place of a caption.
    val x = left + STORY_PAD * s
    val thumbY = bandTop + STORY_BAND_PAD * s
    drawThumb(canvas, request.palette, cover, x, thumbY, STORY_THUMB * s)
    val textX = x + STORY_THUMB * s + 28f * s
    val room = left + STORY_PANEL_W * s - STORY_PAD * s - textX
    val title = textPaint(type.manrope700, 36f * s, Color.WHITE)
    val artist = textPaint(type.manrope500, 36f * s, 0xE6FFFFFF.toInt())
    val creditLines = if (showLogo) 3 else 2
    val lineH = 44f * s
    var baseline = thumbY + (STORY_THUMB * s - lineH * creditLines) / 2f + lineH - 10f * s
    canvas.drawText(ellipsised(request.title, title, room), textX, baseline, title)
    baseline += lineH
    canvas.drawText(ellipsised(request.artist, artist, room), textX, baseline, artist)
    if (showLogo) {
        baseline += lineH
        val brand = textPaint(type.manrope700, 30f * s, 0x99FFFFFF.toInt())
        var brandX = textX
        drawGlyph(canvas, glyph, brandX, baseline, 30f * s)
        brandX += 30f * s + 10f * s
        canvas.drawText(BRAND, brandX, baseline, brand)
    }
    // Rows are planned from y=0; shift them into the panel.
    plan.top = top + STORY_PAD * s
    return CardLayout(bitmap.width, bitmap.height, bitmap, place(plan, x))
}

/** [text] cut with an ellipsis to fit [width] under [paint], as a plain String for drawText. */
private fun ellipsised(text: String, paint: Paint, width: Float): String {
    val textPaint = TextPaint(paint)
    return TextUtils.ellipsize(text, textPaint, width, TextUtils.TruncateAt.END).toString()
}

/** The white soundwave glyph, tinted [BRAND_WHITE] so it reads on any backdrop. */
private fun drawGlyph(canvas: Canvas, glyph: Bitmap?, leftX: Float, baseline: Float, boxH: Float) {
    if (glyph == null) return
    // The launcher monochrome asset carries the glyph in the middle ~55% of
    // its canvas; the box is sized so the visible mark lands near cap height.
    val boxW = boxH * glyph.width / glyph.height.coerceAtLeast(1)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(BRAND_WHITE, PorterDuff.Mode.SRC_IN)
    }
    canvas.drawBitmap(
        glyph, null,
        RectF(leftX, baseline - boxH, leftX + boxW, baseline),
        paint,
    )
}

/** The sleeve, centre-cropped into a rounded square; the palette when there's no cover. */
private fun drawThumb(canvas: Canvas, palette: PaletteColors?, cover: Bitmap?, x: Float, y: Float, size: Float) {
    val radius = size * 0.125f
    val rect = RectF(x, y, x + size, y + size)
    canvas.withClip(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }) {
        if (cover != null && cover.width > 0 && cover.height > 0) {
            val scale = max(size / cover.width, size / cover.height)
            val w = cover.width * scale
            val h = cover.height * scale
            val dst = RectF(x + (size - w) / 2f, y + (size - h) / 2f, x + (size + w) / 2f, y + (size + h) / 2f)
            drawBitmap(cover, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val paint = backdropPaint(palette, size, size)
            withTranslation(x, y) {
                drawRect(0f, 0f, size, size, paint)
            }
        }
    }
}

/** The palette as a diagonal gradient, darkened so white type always reads on it. */
private fun backdropPaint(palette: PaletteColors?, w: Float, h: Float): Paint {
    val stops = if (palette != null) {
        intArrayOf(
            darkened(palette.c0),
            darkened(palette.c1),
            darkened(palette.c2),
            darkened(palette.c3),
        )
    } else {
        intArrayOf(0xFF17141F.toInt(), 0xFF241E33.toInt())
    }
    return Paint().apply {
        shader = LinearGradient(0f, 0f, w, h, stops, null, Shader.TileMode.CLAMP)
    }
}

private fun darkened(argb: Int, factor: Float = 0.82f): Int = Color.argb(
    255,
    (Color.red(argb) * factor).roundToInt(),
    (Color.green(argb) * factor).roundToInt(),
    (Color.blue(argb) * factor).roundToInt(),
)

/**
 * Draws the card at a moment of the song. With no position this is the still
 * card — every line lit — which is what the image share sends. At a position
 * the card is mid-song: lines already sung fall back, the line being sung
 * lights word by word as the playhead crosses it, lines not yet reached wait
 * dim at full-page opacity, and a gap marker breathes while its stretch of
 * music plays. Preview, image and video all draw through here, so they can
 * never disagree about the layout — only about the moment.
 */
internal class LyricsCardPainter(
    private val layout: CardLayout,
    private val lines: List<LyricsShareLine>,
) {
    val width: Int get() = layout.width
    val height: Int get() = layout.height

    /** The frosted base (backdrop, panel, sleeve, credit) with no words on it — the video's base frame. */
    val baseBitmap: Bitmap get() = layout.base

    private val basePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** The card at [positionMs] (track time; null for the still card), into [into] when given. */
    fun render(positionMs: Long?, into: Bitmap? = null): Bitmap {
        val bitmap = into ?: createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)
        drawOn(canvas, positionMs)
        return bitmap
    }

    /** Draws the card onto [canvas] at the card's own pixel size. */
    fun drawOn(canvas: Canvas, positionMs: Long?) {
        canvas.drawBitmap(layout.base, 0f, 0f, basePaint)
        if (positionMs == null) {
            for (placed in layout.rows) {
                canvas.drawText(placed.row.text, placed.x, placed.baseline, placed.row.paint)
            }
            return
        }
        for (placed in layout.rows) {
            drawRowAt(canvas, placed, positionMs)
        }
    }

    /** One row at one moment: sung, singing (with its sweep), waiting, or a breathing gap marker. */
    private fun drawRowAt(canvas: Canvas, placed: PlacedRow, trackMs: Long) {
        val row = placed.row
        val line = lines.getOrNull(row.line)
        if (line == null) {
            canvas.drawText(row.text, placed.x, placed.baseline, row.paint)
            return
        }
        val start = line.startMs ?: 0L
        val end = line.endMs ?: start
        val factor = when {
            trackMs < start -> BEFORE_FACTOR
            trackMs >= end -> AFTER_FACTOR
            line.isGap -> gapPulse(trackMs, start)
            else -> 1f
        }
        if (line.isGap || row.isSub || factor != 1f) {
            drawRow(canvas, placed, factor)
            return
        }
        // The singing line: everything dim first, then the sung stretch lit
        // word by word over it — the player's own two-pass sweep, flattened.
        drawRow(canvas, placed, BEFORE_FACTOR)
        drawSungPart(canvas, placed, line, trackMs, start, end)
    }

    /** The row at one brightness, on a copy — rows share paints, and the sweep must not leak into the still. */
    private fun drawRow(canvas: Canvas, placed: PlacedRow, factor: Float) {
        val paint = Paint(placed.row.paint)
        paint.alpha = (placed.row.paint.alpha * factor).roundToInt()
        canvas.drawText(placed.row.text, placed.x, placed.baseline, paint)
    }

    /**
     * The lit stretch of the singing row: whole words already sung, plus the
     * word under the playhead lit to its sung fraction, revealed with a clip
     * so the fractional letter lands mid-glyph instead of popping whole.
     * RTL rows reveal from the right edge — reading direction, not draw order.
     */
    private fun drawSungPart(
        canvas: Canvas,
        placed: PlacedRow,
        line: LyricsShareLine,
        trackMs: Long,
        start: Long,
        end: Long,
    ) {
        val row = placed.row
        val litInRow = litChars(line, trackMs, start, end) - row.start
        if (litInRow <= 0f) return
        val whole = litInRow.toInt().coerceIn(0, row.text.length)
        val frac = (litInRow - whole).coerceIn(0f, 1f)
        val paint = row.paint
        val prefixW = if (whole > 0) paint.measureText(row.text, 0, whole) else 0f
        val clipW = if (frac > 0f && whole < row.text.length) {
            val nextW = paint.measureText(row.text, 0, whole + 1)
            prefixW + frac * (nextW - prefixW)
        } else {
            prefixW
        }
        if (clipW <= 0f) return
        val pad = paint.textSize * 0.35f
        val top = placed.baseline + paint.ascent() - pad
        val bottom = placed.baseline + paint.descent() + pad
        val rowW = paint.measureText(row.text)
        canvas.withSave {
            if (row.rtl) {
                clipRect(placed.x + rowW - clipW, top, placed.x + rowW, bottom)
            } else {
                clipRect(placed.x, top, placed.x + clipW, bottom)
            }
            drawText(row.text, placed.x, placed.baseline, paint)
        }
    }

    /**
     * How many characters of [line] have been sung by [trackMs]: whole words
     * behind the playhead plus the fraction of the word under it, counted in
     * the trimmed text the rows were wrapped from. Without word timings the
     * window itself is the clock — characters in proportion to time.
     */
    private fun litChars(line: LyricsShareLine, trackMs: Long, start: Long, end: Long): Float {
        val timing = line.timing
        if (timing != null && timing.words.isNotEmpty()) {
            var chars = -timing.fullText.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0).toFloat()
            for (word in timing.words) {
                val len = word.word.length
                when {
                    trackMs >= word.endTime -> chars += len
                    trackMs > word.startTime -> {
                        val span = (word.endTime - word.startTime).coerceAtLeast(1L)
                        chars += len * ((trackMs - word.startTime).toFloat() / span)
                        break
                    }

                    else -> break
                }
            }
            return chars.coerceIn(0f, line.text.length.toFloat())
        }
        val span = (end - start).coerceAtLeast(1L)
        val frac = ((trackMs - start).toFloat() / span).coerceIn(0f, 1f)
        return frac * line.text.length
    }

    /** The gap marker's breathing while its stretch plays: a slow swell in and out, never a blink. */
    private fun gapPulse(trackMs: Long, start: Long): Float {
        val phase = (((trackMs - start) % GAP_PULSE_PERIOD_MS) + GAP_PULSE_PERIOD_MS) % GAP_PULSE_PERIOD_MS
        val wave = 0.5f - 0.5f * kotlin.math.cos(phase.toFloat() / GAP_PULSE_PERIOD_MS * 2f * Math.PI.toFloat())
        return 0.72f + 0.28f * wave
    }

    private companion object {
        /** Lines not yet sung wait at a little over half light. */
        const val BEFORE_FACTOR = 0.55f

        /** Lines already sung fall back, but stay readable — the verse is the point. */
        const val AFTER_FACTOR = 0.38f

        const val GAP_PULSE_PERIOD_MS = 1_800L
    }
}

// ── Fitting ────────────────────────────────────────────────────────────────

internal class Row(
    val text: String,
    val paint: Paint,
    val height: Float,
    val gapBefore: Float,
    /** Drawn centred rather than off the left edge — the gap marker. */
    val centered: Boolean = false,
    val isGap: Boolean = false,
    /** Which of the request's lines this row belongs to. */
    val line: Int = -1,
    /** Where the row starts in its line's text (or in its sub-line's, for [isSub]). */
    val start: Int = 0,
    /** The background vocal under the line, rather than the line itself. */
    val isSub: Boolean = false,
    /** Right-to-left text. */
    val rtl: Boolean = false,
)

/** The rows at one size, with everything needed to place them. */
private class Plan(val rows: List<Row>, val ascent: Float, val width: Float, var top: Float) {
    /** Distance from the top of the first line to the bottom of the last. */
    val content: Float
        get() = ascent + rows.fold(0f) { total, row -> total + row.gapBefore + row.height }
}

/**
 * The largest size on [ladder] whose rows still fit in [room], or the bottom
 * rung when none of them do. The bottom rung is a floor: under it the type
 * stops being worth sharing, so the frame grows instead of the type
 * shrinking — the picker's character budget keeps this unreachable in practice.
 */
private fun fittestPlan(
    type: CardFonts,
    lines: List<LyricsShareLine>,
    room: Float,
    width: Float,
    ladder: FloatArray,
    s: Float,
    top: Float,
): Plan {
    for (size in ladder) {
        val plan = planAt(type, lines, size * s, width, s, top)
        if (plan.content <= room) return plan
    }
    return planAt(type, lines, ladder.last() * s, width, s, top)
}

/**
 * The rows at one [size]. The words are set in Outfit — the face the lyrics
 * player sets its lines in — at a tight tracking carried over as a ratio;
 * the background vocal hangs underneath smaller and dimmer, the way the
 * player draws it.
 */
private fun planAt(
    type: CardFonts,
    lines: List<LyricsShareLine>,
    size: Float,
    width: Float,
    s: Float,
    top: Float,
): Plan {
    val primary = textPaint(type.outfit700, size, Color.WHITE, tracking = TRACKING)
    val subSize = (size * SUB_RATIO).coerceAtLeast(SUB_FLOOR * s)
    val secondary = textPaint(type.manrope500, subSize, SUB_COLOR, tracking = SUB_TRACKING)

    fun paintFor(base: Paint, text: String, rtl: Boolean): Paint =
        if ((rtl || text.hasComplexScript()) && base.letterSpacing != 0f) {
            Paint(base).apply { letterSpacing = 0f }
        } else {
            base
        }

    val cardIsRtl = lines.any { !it.isGap && isRtl(it.text) }
    val rows = mutableListOf<Row>()
    lines.forEachIndexed { index, line ->
        if (line.isGap) {
            // The skipped lines, as "(...)" — the conventional editorial mark
            // for an omission. Sits on the right edge when the passage is RTL.
            val marker = textPaint(type.manrope500, size * 0.65f, 0x66FFFFFF.toInt())
            val markerHeight = marker.descent() - marker.ascent()
            val gapRtl = lines.getOrNull(index - 1)?.text?.let(::isRtl)
                ?: lines.getOrNull(index + 1)?.text?.let(::isRtl)
                ?: cardIsRtl
            rows += Row("(...)", marker, markerHeight, 0f, isGap = true, line = index, rtl = gapRtl)
            return@forEachIndexed
        }
        var firstOfLine = true
        fun add(text: String, paint: Paint, height: Float, start: Int, isSub: Boolean, rtl: Boolean) {
            // One verse line is one paragraph: its first row carries the space
            // above it and its wraps sit tight underneath.
            val gap = when {
                rows.isEmpty() -> 0f
                firstOfLine && index > 0 -> size * 0.5f
                else -> 0f
            }
            rows += Row(text, paint, height, gap, line = index, start = start, isSub = isSub, rtl = rtl)
            firstOfLine = false
        }
        // Each row remembers where it starts in its line, so timed drawing can
        // find a word's place inside the line it wrapped from.
        val lineRtl = isRtl(line.text)
        fun rows(source: String, paint: Paint, height: Float, isSub: Boolean) {
            val rtl = isRtl(source)
            val effectivePaint = paintFor(paint, source, rtl)
            var cursor = 0
            wrap(source, effectivePaint, width).forEach { piece ->
                val at = source.indexOf(piece, cursor).takeIf { it >= 0 } ?: cursor
                cursor = at + piece.length
                add(piece, effectivePaint, height, at, isSub, rtl)
            }
        }
        val lead = if (lineRtl || line.text.hasComplexScript()) size * 1.30f else size * LEAD
        rows(line.text, primary, lead, isSub = false)
        val sub = line.subText
        if (!sub.isNullOrBlank() && sub != line.text) {
            val subLead = if (isRtl(sub) || sub.hasComplexScript()) subSize * 1.30f else subSize * SUB_LEAD
            rows(sub, secondary, subLead, isSub = true)
        }
    }
    return Plan(rows, -primary.ascent(), width, top)
}

// ── Text ───────────────────────────────────────────────────────────────────

/**
 * Greedy wrap at [width], breaking wherever the line has to.
 *
 * Not a plain word-wrap: Japanese, Chinese and Korean lyrics carry no spaces
 * at all, and a wrapper that only split on spaces would hand the whole verse
 * to `drawText` and let it run off the card. `breakText` finds the character
 * that fits, and only then is the break walked back to a space.
 */
private fun wrap(text: String, paint: Paint, width: Float): List<String> {
    val source = text.trim()
    if (source.isEmpty()) return listOf("")

    val out = mutableListOf<String>()
    var rest = source
    while (rest.isNotEmpty()) {
        val fit = paint.breakText(rest, true, width, null)
        if (fit <= 0) {
            out += rest
            break
        }
        val space = rest.lastIndexOf(' ', fit - 1)
        val take = if (space > 0 && fit < rest.length) space else fit
        if (take <= 0) {
            out += rest
            break
        }
        out += rest.substring(0, take).trimEnd()
        rest = rest.substring(take).trimStart()
    }
    return out.filter { it.isNotEmpty() }.ifEmpty { listOf("") }
}

internal fun isRtl(text: String): Boolean {
    var rtlCount = 0
    var ltrCount = 0
    for (ch in text) {
        val code = ch.code
        if (code in 0xFB1D..0xFB4F || code in 0x0600..0x06FF || code in 0x0750..0x077F ||
            code in 0x08A0..0x08FF || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF
        ) {
            rtlCount++
            continue
        }
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> rtlCount++
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltrCount++
        }
    }
    return if (rtlCount != 0 || ltrCount != 0) {
        rtlCount > ltrCount
    } else {
        !java.text.Bidi(text, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
    }
}

/** Whether a character belongs to a complex or joined Indic / Southeast Asian / Middle Eastern script. */
private fun Char.isComplexScript(): Boolean =
    this in '֐'..'᯿' || this in '\u1CD0'..'\u1CFF' || this in '\uA8E0'..'\uA8FF' || this in '\u200C'..'\u200D' ||
        this.code in 0x0600..0x06FF || this.code in 0x0750..0x077F ||
        this.code in 0x08A0..0x08FF || this.code in 0xFB50..0xFDFF ||
        this.code in 0xFE70..0xFEFF

private fun String.hasComplexScript(): Boolean = any { it.isComplexScript() }

// ── Loading ────────────────────────────────────────────────────────────────

private class CardFonts(context: Context) {
    val outfit700: Typeface = font(context, R.font.outfit_700)
    val outfit800: Typeface = font(context, R.font.outfit_800)
    val manrope500: Typeface = font(context, R.font.manrope_500)
    val manrope700: Typeface = font(context, R.font.manrope_700)

    private fun font(context: Context, id: Int): Typeface =
        runCatching { context.resources.getFont(id) }.getOrDefault(Typeface.DEFAULT_BOLD)
}

private fun textPaint(typeface: Typeface, size: Float, color: Int, tracking: Float = 0f): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        this.typeface = typeface
        textSize = size
        this.color = color
        letterSpacing = tracking
    }

/** The sleeve bitmap, software-decoded (a hardware bitmap cannot be drawn by a software canvas). */
private suspend fun loadCover(context: Context, url: String): Bitmap? {
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(512)
        .allowHardware(false)
        .build()
    val result = try {
        SingletonImageLoader.get(context).execute(request)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return null
    }
    val success = result as? SuccessResult ?: return null
    val bitmap = runCatching { success.image.toBitmap() }.getOrNull() ?: return null
    return if (bitmap.config == Bitmap.Config.HARDWARE) {
        runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    } else {
        bitmap
    }
}

/** The monochrome soundwave glyph (transparent background), tinted white at draw time. */
private fun loadGlyph(context: Context): Bitmap? =
    runCatching { BitmapFactory.decodeResource(context.resources, R.drawable.launcher_monochrome) }.getOrNull()

// ── Card geometry (1080-wide design basis; multiply by the scale) ─────────

private const val CARD_W = 1080f

/** 9:16 — a ceiling on the height, not the height itself. */
private const val MAX_CARD_H = 1920f

private const val CARD_MARGIN = 72f
private const val CARD_CONTENT_W = CARD_W - CARD_MARGIN * 2

private const val LOGO_GAP = 20f
private const val BRAND = "TROSIC"

/** Very light white: the mark reads the same on every palette, never at its mercy. */
private val BRAND_WHITE = 0xF2FFFFFF.toInt()

private const val HEADER_BASELINE = 132f
private const val HEADER_BOTTOM = 170f

private const val GAP_ABOVE_BODY = 20f
private const val GAP_BELOW_BODY = 20f
private const val GAP_MARKER_OFFSET = 0.18f

private const val FOOTER_THUMB = 160f
private const val FOOTER_PAD = 96f

/** Smallest the background-vocal line is allowed to get before it stops being legible. */
private const val SUB_FLOOR = 22f

/** Tracking as a fraction of the type size: the player's tight -0.7sp over its 34sp headline. */
private const val TRACKING = -0.7f / 34f
private const val SUB_TRACKING = -0.7f / 20f

/** Line advance against the type size. */
private const val LEAD = 41f / 34f
private const val SUB_LEAD = 25f / 20f

/** The background vocal against the words above it (the player's ~0.5em sub-line). */
private const val SUB_RATIO = 0.52f
private val SUB_COLOR = 0x9EFFFFFF.toInt()

/** The sizes tried, largest first. A ladder, not a search — and a floor, see [fittestPlan]. */
private val FIT_LADDER = floatArrayOf(96f, 88f, 80f, 72f, 64f, 56f, 50f, 44f, 38f, 32f)

// ── The story ──────────────────────────────────────────────────────────────

private const val STORY_PANEL_W = 760f
private const val STORY_PANEL_MAX_H = 1280f
private const val STORY_PAD = 52f
private const val STORY_RADIUS = 44f
private const val STORY_THUMB = 128f
private const val STORY_BAND_PAD = 40f

private val STORY_LADDER = floatArrayOf(60f, 56f, 52f, 48f, 44f, 40f, 36f, 32f)
