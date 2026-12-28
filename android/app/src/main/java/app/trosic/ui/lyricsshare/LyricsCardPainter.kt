package app.trosic.ui.lyricsshare

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import app.trosic.R
import app.trosic.ui.amll.model.LyricWord
import app.trosic.ui.amll.model.PaletteColors
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.toBitmap
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
 * header uses), and the soundwave glyph + wordmark whose ink the palette
 * chooses — dark on a bright palette, white on a darkened one — so the mark
 * reads on any backdrop without the blue launcher squircle fighting the
 * album's colours.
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
    // The sleeve is decoration, never a reason the sheet hangs: a slow or
    // broken artwork fetch gives up after the deadline and the card draws
    // its palette thumb instead. Errors degrade the same way, logged.
    val cover = request.artworkUrl?.let { url ->
        try {
            withTimeoutOrNull(COVER_LOAD_TIMEOUT_MS) { loadCover(context, url) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: OutOfMemoryError) {
            Log.w(TAG, "cover load ran out of memory", error)
            null
        } catch (error: Throwable) {
            Log.w(TAG, "cover load failed", error)
            null
        }
    }
    val glyph = cachedGlyphMark(context)
    val ink = cardInkFor(request.palette)
    val spec = lookSpec(request.look)
    val layout = if (story) {
        layoutStory(request, type, cover, glyph, ink, showLogo, scale, spec)
    } else {
        layoutCard(request, type, cover, glyph, ink, showLogo, scale, spec)
    }
    LyricsCardPainter(
        layout, request.lines, ink, type.manrope500,
        cover = cover, palette = request.palette,
        title = request.title, artist = request.artist, showLogo = showLogo,
        titleTypeface = type.outfit700,
    )
}

private const val TAG = "LyricsCardPainter"

/** How long the sleeve may take before the card draws without it. */
private const val COVER_LOAD_TIMEOUT_MS = 1_500L

/** A row of the passage, and where it sits on the card. */
internal class PlacedRow(val row: Row, val x: Float, val baseline: Float)

internal class CardLayout(
    val width: Int,
    val height: Int,
    val base: Bitmap,
    val rows: List<PlacedRow>,
    /** The backdrop alone, kept so a recycled base can still be redrawn under the rows. */
    val backdrop: Paint,
    /** The region the rows must stay inside — the frame's usable middle, or the card's body. */
    val contentRect: RectF? = null,
    /** True when [base] carries no backdrop: the painter paints one per frame so it can drift. */
    val backdropsAnimated: Boolean = false,
    /** The record's seat for Vinyl story frames, drawn per frame so it can turn. */
    val record: RecordGeometry? = null,
    /** How this layout is dressed. */
    val look: ShareLook = ShareLook.POSTER,
)

/** Places [plan]'s rows from [top] down, starting at [x], right-aligning RTL lines. */
private fun place(plan: Plan, x: Float): List<PlacedRow> {
    var y = plan.top
    return plan.rows.map { row ->
        val baseline = y + row.gapBefore - row.paint.ascent() +
            if (row.isGap) row.paint.textSize * GAP_MARKER_OFFSET else 0f
        y += row.gapBefore + row.height
        val rowW = row.paint.measureText(row.text)
        val rowX = when {
            row.rtl -> x + plan.width - rowW
            plan.centered -> x + (plan.width - rowW) / 2f
            else -> x
        }
        PlacedRow(row, rowX, baseline)
    }
}

private fun layoutCard(
    request: LyricsShareRequest,
    type: CardFonts,
    cover: Bitmap?,
    glyph: GlyphMark?,
    ink: CardInk,
    showLogo: Boolean,
    s: Float,
    spec: LookSpec,
): CardLayout {
    // No room is reserved for the words to sit in: they get their own height,
    // and the card is built down from that number. A chorus comes out a strip
    // barely taller than its own text instead of a 9:16 sheet with a paragraph
    // floating in the middle of it, and the size comes down only as far as the
    // ladder goes — past that the frame gives rather than the type does.
    // Vinyl's record sits between the header and the words, and the words
    // pay for its height: the room is what is left of the frame ceiling.
    val recordD = if (spec.vinyl) min(CARD_CONTENT_W * 0.62f, 620f) * s else 0f
    val headBase = if (showLogo) (HEADER_BOTTOM + GAP_ABOVE_BODY) * s else FOOTER_PAD * s
    val headTop = headBase + recordD + if (spec.vinyl) 44f * s else 0f
    val frameRoom = MAX_CARD_H * s - FOOTER_THUMB * s - FOOTER_PAD * s - GAP_BELOW_BODY * s - headTop
    val ladder = FIT_LADDER.map { it * spec.cardScale }.toFloatArray()
    val plan = fittestPlan(type, request.lines, frameRoom, CARD_CONTENT_W * s, ladder, s, headTop, ink, spec.centered)
    val bodyBottom = headTop + plan.content
    val cardH = bodyBottom + GAP_BELOW_BODY * s + FOOTER_THUMB * s + FOOTER_PAD * s

    val bitmap = createBitmap((CARD_W * s).roundToInt(), cardH.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val backdrop = backdropPaintFor(spec, request.palette, ink, bitmap.width.toFloat(), bitmap.height.toFloat(), 0f)
    when {
        spec.blurArt -> drawBlurredArt(canvas, cover, request.palette, ink, bitmap.width.toFloat(), bitmap.height.toFloat())
        // Animated backdrops are painted by the painter per frame; the base
        // stays transparent where they go.
        spec.animatedBackdrop -> Unit
        else -> canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), backdrop)
    }

    // ── Header ──────────────────────────────────────────────────────────────
    // The mark alone, at the top right: the soundwave glyph (no blue
    // squircle behind it) beside the wordmark, both in the ink the palette
    // earned. The glyph's own drawn width is part of the measurement — the
    // wordmark ends where the glyph begins, never underneath it.
    if (showLogo) {
        val wordmark = textPaint(type.outfit800, 40f * s, ink.brand, tracking = 0.01f).apply {
            textAlign = Paint.Align.RIGHT
            if (ink.main == Color.WHITE) setShadowLayer(10f * s, 0f, 2f * s, 0x66000000)
        }
        val rightX = CARD_W * s - CARD_MARGIN * s
        val wordmarkW = wordmark.measureText(BRAND)
        val glyphH = GLYPH_HEADER_H * s
        val glyphLeft = rightX - wordmarkW - LOGO_GAP * s - glyphWidth(glyph, glyphH)
        drawGlyph(canvas, glyph, glyphLeft, HEADER_BASELINE * s, glyphH, ink.brand)
        canvas.drawText(BRAND, rightX, HEADER_BASELINE * s, wordmark)
    }

    // ── Footer ──────────────────────────────────────────────────────────────
    // Which song this is, in the player header's own faces: bold title over a
    // dimmer artist, beside the sleeve.
    val thumbY = cardH - FOOTER_PAD * s - FOOTER_THUMB * s
    if (!spec.flat) {
        drawThumb(canvas, request.palette, cover, ink, CARD_MARGIN * s, thumbY, FOOTER_THUMB * s)
    }
    val textX = if (spec.flat) CARD_MARGIN * s else (CARD_MARGIN + FOOTER_THUMB) * s + 34f * s
    val room = CARD_W * s - CARD_MARGIN * s - textX
    val title = textPaint(type.manrope700, 46f * s, ink.main)
    canvas.drawText(ellipsised(request.title, title, room), textX, thumbY + 70f * s, title)
    val artist = textPaint(type.manrope500, 40f * s, ink.dim)
    canvas.drawText(ellipsised(request.artist, artist, room), textX, thumbY + 126f * s, artist)

    // ── The record (Vinyl cards only; story frames turn theirs per frame) ──
    if (spec.vinyl) {
        drawRecord(
            canvas, cover, request.palette, ink,
            RecordGeometry(bitmap.width / 2f, headBase + recordD / 2f, recordD),
            angleDeg = 0f,
        )
    }

    // ── The passage ─────────────────────────────────────────────────────────
    return CardLayout(
        bitmap.width, bitmap.height, bitmap, place(plan, CARD_MARGIN * s), backdrop,
        contentRect = RectF(CARD_MARGIN * s, headTop, bitmap.width - CARD_MARGIN * s, bodyBottom),
        backdropsAnimated = spec.animatedBackdrop,
        look = request.look,
    )
}

/**
 * The story: the whole 9:16 frame, dressed by the look. There is no panel
 * any more — the md's verdict on the old story was that 60 px words in a
 * 760 px frosted card made the words the footnote, so now the words fill
 * the frame (Poster), sit centred on the artwork (Glow), gather under the
 * record (Vinyl) or stand alone on flat colour (Minimal), with the song's
 * credit kept small at the frame's foot, below where a story app's own
 * furniture lands. Rows are planned into the region above that credit and
 * centred in it, so the words own the frame's middle whichever look wears
 * the edges.
 */
private fun layoutStory(
    request: LyricsShareRequest,
    type: CardFonts,
    cover: Bitmap?,
    glyph: GlyphMark?,
    ink: CardInk,
    showLogo: Boolean,
    s: Float,
    spec: LookSpec,
): CardLayout {
    val height = MAX_CARD_H * s
    val width = CARD_W * s
    val bitmap = createBitmap(width.roundToInt(), height.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val backdrop = backdropPaintFor(spec, request.palette, ink, width, height, 0f)
    when {
        spec.blurArt -> drawBlurredArt(canvas, cover, request.palette, ink, width, height)
        // Animated backdrops are painted by the painter per frame.
        spec.animatedBackdrop -> Unit
        else -> canvas.drawRect(0f, 0f, width, height, backdrop)
    }

    val margin = spec.margin * s
    val contentW = width - margin * 2f

    // The credit at the frame's foot: drawn first because its height is
    // what ends the words' region. The helpers return the block they took.
    val bandBottom = height - STORY_BAND_PAD * s
    val bandBlockH = if (spec.blurArt) {
        drawCreditCentred(canvas, type, cover, glyph, ink, request, s, showLogo, width / 2f, bandBottom, contentW)
    } else {
        drawCreditBottomLeft(
            canvas, type, cover, glyph, ink, request, s, showLogo,
            leftX = margin, bottomY = bandBottom,
            thumbSize = if (spec.flat) 0f else STORY_THUMB * s,
            maxTextW = contentW,
        )
    }
    val regionBottom = bandBottom - bandBlockH - STORY_BAND_PAD * s

    // Vinyl's region starts under the record; every other look's starts at
    // the frame's safe top. Either way the block is centred in what remains.
    val record = if (spec.vinyl) {
        val diameter = min(width * 0.64f, height * 0.36f)
        RecordGeometry(width / 2f, STORY_TOP_INSET * s + diameter / 2f, diameter)
    } else {
        null
    }
    val regionTop = if (record != null) record.cy + record.diameter / 2f + 44f * s else STORY_TOP_INSET * s
    val room = (regionBottom - regionTop).coerceAtLeast(1f)
    val plan = fittestPlan(type, request.lines, room, contentW, spec.storyLadder, s, 0f, ink, spec.centered)
    plan.top = regionTop + ((room - plan.content) / 2f).coerceAtLeast(0f)
    return CardLayout(
        bitmap.width, bitmap.height, bitmap, place(plan, margin), backdrop,
        contentRect = RectF(margin, regionTop, width - margin, regionBottom),
        backdropsAnimated = spec.animatedBackdrop,
        record = record,
        look = request.look,
    )
}

/**
 * The song's credit at the frame's foot, set from the left: the sleeve
 * (unless [thumbSize] is 0 — Minimal's type-only foot) beside the title,
 * the artist and, when the mark shows, glyph and wordmark under them.
 * Returns the block height taken, so the caller can end the words' region
 * exactly above it.
 */
private fun drawCreditBottomLeft(
    canvas: Canvas,
    type: CardFonts,
    cover: Bitmap?,
    glyph: GlyphMark?,
    ink: CardInk,
    request: LyricsShareRequest,
    s: Float,
    showLogo: Boolean,
    leftX: Float,
    bottomY: Float,
    thumbSize: Float,
    maxTextW: Float,
): Float {
    val lineH = 44f * s
    val creditLines = if (showLogo) 3 else 2
    val blockH = max(thumbSize, lineH * creditLines)
    val topY = bottomY - blockH
    if (thumbSize > 0f) {
        drawThumb(canvas, request.palette, cover, ink, leftX, topY + (blockH - thumbSize) / 2f, thumbSize)
    }
    val textX = if (thumbSize > 0f) leftX + thumbSize + 28f * s else leftX
    val room = (maxTextW - (textX - leftX)).coerceAtLeast(1f)
    val title = textPaint(type.manrope700, 36f * s, ink.main)
    val artist = textPaint(type.manrope500, 36f * s, ink.artist)
    var baseline = topY + (blockH - lineH * creditLines) / 2f + lineH - 10f * s
    canvas.drawText(ellipsised(request.title, title, room), textX, baseline, title)
    baseline += lineH
    canvas.drawText(ellipsised(request.artist, artist, room), textX, baseline, artist)
    if (showLogo) {
        baseline += lineH
        val brand = textPaint(type.manrope700, 30f * s, ink.dim)
        val glyphH = GLYPH_STORY_H * s
        val glyphW = drawGlyph(canvas, glyph, textX, baseline, glyphH, ink.brand)
        canvas.drawText(BRAND, textX + glyphW + 10f * s, baseline, brand)
    }
    return blockH
}

/**
 * Glow's credit: sleeve, title, artist and mark stacked and centred on the
 * artwork's own foot. Drawn over the veil, so the ink that chose the veil
 * is the ink that reads here. Returns the block height taken.
 */
private fun drawCreditCentred(
    canvas: Canvas,
    type: CardFonts,
    cover: Bitmap?,
    glyph: GlyphMark?,
    ink: CardInk,
    request: LyricsShareRequest,
    s: Float,
    showLogo: Boolean,
    centreX: Float,
    bottomY: Float,
    maxTextW: Float,
): Float {
    val thumbSize = 112f * s
    val lineH = 44f * s
    val creditLines = if (showLogo) 3 else 2
    val blockH = thumbSize + 20f * s + lineH * creditLines
    val topY = bottomY - blockH
    drawThumb(canvas, request.palette, cover, ink, centreX - thumbSize / 2f, topY, thumbSize)
    var baseline = topY + thumbSize + 20f * s + lineH - 10f * s
    val title = textPaint(type.manrope700, 36f * s, ink.main)
    val titleText = ellipsised(request.title, title, maxTextW)
    canvas.drawText(titleText, centreX - title.measureText(titleText) / 2f, baseline, title)
    baseline += lineH
    val artist = textPaint(type.manrope500, 36f * s, ink.artist)
    val artistText = ellipsised(request.artist, artist, maxTextW)
    canvas.drawText(artistText, centreX - artist.measureText(artistText) / 2f, baseline, artist)
    if (showLogo) {
        baseline += lineH
        val brand = textPaint(type.manrope700, 30f * s, ink.dim)
        val glyphH = GLYPH_STORY_H * s
        val glyphW = glyphWidth(glyph, glyphH)
        val total = glyphW + 10f * s + brand.measureText(BRAND)
        val startX = centreX - total / 2f
        drawGlyph(canvas, glyph, startX, baseline, glyphH, ink.brand)
        canvas.drawText(BRAND, startX + glyphW + 10f * s, baseline, brand)
    }
    return blockH
}

/** [text] cut with an ellipsis to fit [width] under [paint], as a plain String for drawText. */
private fun ellipsised(text: String, paint: Paint, width: Float): String {
    val textPaint = TextPaint(paint)
    return TextUtils.ellipsize(text, textPaint, width, TextUtils.TruncateAt.END).toString()
}

/**
 * The soundwave glyph with its transparent padding cropped away: the
 * launcher asset carries the mark in its middle, and drawing the whole
 * canvas at a nominal box both shrinks the visible mark and — worse — makes
 * every caller guess its width from the canvas instead of the mark, which
 * is how the glyph used to land on top of the wordmark's first letter.
 */
private class GlyphMark(val bitmap: Bitmap, val bounds: Rect) {
    /** Drawn width at visible height [h], from the cropped mark's own aspect. */
    fun drawnWidth(h: Float): Float =
        h * bounds.width().coerceAtLeast(1) / bounds.height().coerceAtLeast(1)
}

private fun glyphMark(bitmap: Bitmap?): GlyphMark? {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0 || bitmap.isRecycled) return null
    // One bulk read, then a stepped scan of the array: the per-pixel call
    // into native code would cost more than the crop saves.
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    var minX = bitmap.width
    var minY = bitmap.height
    var maxX = -1
    var maxY = -1
    val step = 2
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            if (Color.alpha(pixels[y * bitmap.width + x]) > 0) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            x += step
        }
        y += step
    }
    val bounds = if (maxX >= 0) {
        Rect(minX, minY, maxX + step, maxY + step)
    } else {
        Rect(0, 0, bitmap.width, bitmap.height)
    }
    return GlyphMark(bitmap, bounds)
}

/** The drawn width of [glyph] at visible height [h]; 0 when there is no glyph. */
private fun glyphWidth(glyph: GlyphMark?, h: Float): Float = glyph?.drawnWidth(h) ?: 0f

/**
 * The soundwave glyph, tinted [tint] so it reads on any backdrop, drawn at
 * visible height [boxH] from [leftX]. Returns the drawn width so callers can
 * place what follows it from the mark itself.
 */
private fun drawGlyph(canvas: Canvas, glyph: GlyphMark?, leftX: Float, baseline: Float, boxH: Float, tint: Int): Float {
    if (glyph == null) return 0f
    val w = glyph.drawnWidth(boxH)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
    }
    canvas.drawBitmap(
        glyph.bitmap, glyph.bounds,
        RectF(leftX, baseline - boxH, leftX + w, baseline),
        paint,
    )
    return w
}

/** The sleeve, centre-cropped into a rounded square; the palette and a note when there's no cover. */
private fun drawThumb(canvas: Canvas, palette: PaletteColors?, cover: Bitmap?, ink: CardInk, x: Float, y: Float, size: Float) {
    val radius = size * 0.125f
    val rect = RectF(x, y, x + size, y + size)
    canvas.withClip(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }) {
        if (cover != null && !cover.isRecycled && cover.width > 0 && cover.height > 0) {
            val scale = max(size / cover.width, size / cover.height)
            val w = cover.width * scale
            val h = cover.height * scale
            val dst = RectF(x + (size - w) / 2f, y + (size - h) / 2f, x + (size + w) / 2f, y + (size + h) / 2f)
            drawBitmap(cover, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val paint = backdropPaint(palette, size, size, ink)
            withTranslation(x, y) {
                drawRect(0f, 0f, size, size, paint)
            }
            // No sleeve: a plain note says "music" where an empty gradient
            // square would only say "missing".
            val note = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink.thumbNote
                textAlign = Paint.Align.CENTER
                textSize = size * 0.52f
            }
            val fm = note.fontMetrics
            drawText("♪", x + size / 2f, y + size / 2f - (fm.ascent + fm.descent) / 2f, note)
        }
    }
}

/**
 * How many characters have been sung by [trackMs]: whole words behind the playhead
 * plus the fraction of the word under it, counted against the trimmed text length.
 *
 * Real word timings — more than one word — sweep word by word. Anything else falls
 * back to the window itself as the clock, characters in proportion to time, finishing
 * one [SHARE_TAIL_MS] before the window ends so the full line stands lit before it
 * dims. A single word is not word timing: the adapter stamps a line-synced line as
 * one word stretching to the next line's stamp, and sweeping by that stretch would
 * leave the last line before a long break barely lit when the clip moves on.
 */
internal fun litCharCount(
    words: List<LyricWord>,
    fullText: String,
    textLength: Int,
    trackMs: Long,
    start: Long,
    end: Long,
): Float {
    if (words.size > 1) {
        var chars = -fullText.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0).toFloat()
        // Provider timings are not always in order; only a non-decreasing
        // count can be drawn, or the sweep would run backwards mid-line.
        var best = chars
        for (word in words) {
            if (word.endTime <= word.startTime) continue
            val len = word.word.length
            when {
                trackMs >= word.endTime -> chars += len
                trackMs > word.startTime -> {
                    val span = (word.endTime - word.startTime).coerceAtLeast(1L)
                    chars += len * ((trackMs - word.startTime).toFloat() / span)
                }

                else -> Unit
            }
            if (chars > best) best = chars
        }
        return best.coerceIn(0f, textLength.toFloat())
    }
    val span = (end - start - SHARE_TAIL_MS).coerceAtLeast(1L)
    val frac = ((trackMs - start).toFloat() / span).coerceIn(0f, 1f)
    return frac * textLength
}

// ── Motion ────────────────────────────────────────────────────────────────
//
// The video's movement, as pure functions of track time: the painter samples
// these per frame, and the unit tests pin them without a Canvas. The drift
// walks the backdrop stops through the palette; the entrance, grow, scroll
// and end card follow the song's own windows.

/** One full there-and-back drift through the palette, in ms on each leg. */
internal const val DRIFT_LEG_MS = 12_000L

/** The clip's opening breath: rows alive within this of the first window. */
internal const val ENTRANCE_MS = 300L

/** The end card crossfades in over the clip's last stretch. */
internal const val END_CARD_MS = 700L

/** After a line change, the block takes this long to settle on its new centre. */
internal const val SCROLL_BLEND_MS = 300L

/** One full turn of the record, in ms — a touch slower than a real 33⅓. */
internal const val VINYL_TURN_MS = 2_500L

/** The pre-roll a segment opens with before its first line (mirrors the plan's). */
internal const val MOTION_PRE_ROLL_MS = 250L

/** How far the active line swells by the time it is fully sung: 1.00 → 1.04. */
internal const val GROW_MAX = 1.04f

/** [first] walked toward [second] by [fraction] (0..1), per sRGB channel. */
internal fun lerpArgb(first: Int, second: Int, fraction: Float): Int {
    val f = fraction.coerceIn(0f, 1f)
    fun channel(a: Int, b: Int): Int = (a + (b - a) * f).roundToInt().coerceIn(0, 255)
    return 0xFF000000.toInt() or
        (channel(redOf(first), redOf(second)) shl 16) or
        (channel(greenOf(first), greenOf(second)) shl 8) or
        channel(blueOf(first), blueOf(second))
}

/**
 * [stops] walked one step through the palette: every stop lerped toward the
 * next by [phase] (0..1), so the gradient itself seems to keep travelling.
 * Phase 0 is the palette untouched; the walk is continuous, so a triangle
 * phase (see [driftPhase]) runs it there and back without a seam.
 */
internal fun driftStops(stops: IntArray, phase: Float): IntArray {
    if (stops.isEmpty()) return stops
    val f = phase.coerceIn(0f, 1f)
    return IntArray(stops.size) { i -> lerpArgb(stops[i], stops[(i + 1) % stops.size], f) }
}

/** The palette read as one loop of colour: [phase] 0 is [stops]' first colour, 1 comes back to it. */
internal fun paletteColourAt(stops: IntArray, phase: Float): Int {
    if (stops.isEmpty()) return 0xFF17141F.toInt()
    if (stops.size == 1) return stops[0]
    val pos = phase.coerceIn(0f, 1f) * stops.size
    val from = pos.toInt() % stops.size
    val frac = pos - pos.toInt()
    return lerpArgb(stops[from], stops[(from + 1) % stops.size], frac)
}

/** Where in the there-and-back drift [trackMs] sits: 0 at the clip's head, 1 a leg later, 0 again after two. */
internal fun driftPhase(trackMs: Long, clipStartMs: Long): Float {
    val elapsed = (trackMs - clipStartMs).coerceAtLeast(0L)
    val leg = elapsed / DRIFT_LEG_MS
    val within = ((elapsed % DRIFT_LEG_MS).toFloat() / DRIFT_LEG_MS).coerceIn(0f, 1f)
    return if (leg % 2L == 0L) within else 1f - within
}

/** [trackMs] through the window [startMs]..[endMs], 0 before it, 1 after it. */
internal fun windowProgress(trackMs: Long, startMs: Long, endMs: Long): Float {
    val span = (endMs - startMs).coerceAtLeast(1L)
    return ((trackMs - startMs).toFloat() / span).coerceIn(0f, 1f)
}

/** The active line's swell: untouched at its first word, [GROW_MAX] once sung through. */
internal fun growScale(progress: Float): Float = 1f + (GROW_MAX - 1f) * progress.coerceIn(0f, 1f)

/** The opening breath: 0 at the clip's first frame (its pre-roll included), 1 once [ENTRANCE_MS] has played. */
internal fun entranceFactor(trackMs: Long, clipStartMs: Long): Float =
    ((trackMs - clipStartMs).toFloat() / ENTRANCE_MS).coerceIn(0f, 1f)

/** The end card's claim on the frame: 0 until the clip's last [END_CARD_MS], 1 at the final frame. */
internal fun endCardFactor(trackMs: Long, clipEndMs: Long): Float =
    (((trackMs - (clipEndMs - END_CARD_MS)).toFloat()) / END_CARD_MS).coerceIn(0f, 1f)

/** The record's rotation at [trackMs]: one turn per [VINYL_TURN_MS], starting at the clip's head. */
internal fun vinylAngleDeg(trackMs: Long, clipStartMs: Long): Float {
    val elapsed = (trackMs - clipStartMs).coerceAtLeast(0L)
    return ((elapsed % VINYL_TURN_MS).toFloat() / VINYL_TURN_MS) * 360f
}

/**
 * The sung line in charge at [trackMs] among the parallel [starts]/[ends]:
 * the window containing it, else the last window already sung, else the
 * first — the block rests centred on the first line before the singing
 * starts rather than nowhere. -1 when there are no windows at all.
 */
internal fun activeWindowIndex(starts: LongArray, ends: LongArray, trackMs: Long): Int {
    if (starts.isEmpty()) return -1
    var passed = 0
    for (i in starts.indices) {
        if (trackMs >= ends[i]) {
            passed = i
        } else if (trackMs >= starts[i]) {
            return i
        } else {
            return passed
        }
    }
    return passed
}

/**
 * How far the whole block shifts so the active line sits centred in its
 * region: the offset that puts line `active`'s centre on the region's
 * centre, clamped so the block's first and last rows never leave the
 * region, and blended over [SCROLL_BLEND_MS] after each line change so the
 * move is a settle, not a jump. All geometry in the painter's own pixels;
 * [centres] are the sung lines' centre heights. Pure, so the movement can
 * be pinned in unit tests.
 */
internal fun scrollOffset(
    trackMs: Long,
    starts: LongArray,
    ends: LongArray,
    centres: FloatArray,
    firstTop: Float,
    lastBottom: Float,
    regionTop: Float,
    regionBottom: Float,
): Float {
    val active = activeWindowIndex(starts, ends, trackMs)
    if (active < 0 || centres.isEmpty()) return 0f
    fun target(index: Int): Float {
        val centre = centres[index.coerceIn(centres.indices)]
        val wanted = (regionTop + regionBottom) / 2f - centre
        // A block taller than its region cannot scroll: pin its top, which
        // is where the reader starts reading either way.
        if (lastBottom - firstTop >= regionBottom - regionTop) return regionTop - firstTop
        return wanted.coerceIn(regionTop - firstTop, regionBottom - lastBottom)
    }
    val into = target(active)
    if (active == 0) return into
    val sinceChange = trackMs - starts[active]
    if (sinceChange >= SCROLL_BLEND_MS) return into
    val from = target(active - 1)
    val raw = (sinceChange.toFloat() / SCROLL_BLEND_MS).coerceIn(0f, 1f)
    val smooth = raw * raw * (3f - 2f * raw)
    return from + (into - from) * smooth
}

/**
 * The ink a card's words are drawn in, and the panel veils around them.
 *
 * Contrast is earned, not assumed: a bright stop under white type was the
 * v1.10.111 card's quiet failure — darkening every stop by a flat 0.82× left
 * a paper-white preset at roughly 1.7:1. So the palette chooses the
 * direction by its worse stop: dark ink is taken only when its worst stop
 * beats the contrast white ink is guaranteed once its stops are pressed to
 * their luminance ceiling, and every stop is then moved in linear light to
 * the ink's side of the readability line — pressed down under white,
 * lifted under dark — whatever the preset.
 */
internal class CardInk(
    val main: Int,
    val dim: Int,
    val artist: Int,
    val sub: Int,
    /** Already-sung lines: [main]'s hue at a softer alpha (drawn in the secondary face). */
    val passed: Int,
    val marker: Int,
    val brand: Int,
    val thumbNote: Int,
    val panelFill: Int,
    val panelSheen: Int,
    val panelRim: Int,
    val panelBand: Int,
    /** True when words are dark on a light backdrop (stops lifted, never pressed down). */
    val lightBackdrop: Boolean,
)

internal fun cardInkFor(palette: PaletteColors?): CardInk {
    val stops = if (palette != null) {
        intArrayOf(palette.c0, palette.c1, palette.c2, palette.c3)
    } else {
        intArrayOf(0xFF17141F.toInt(), 0xFF241E33.toInt())
    }
    // The ink is chosen by the worse stop, never by the lightest one: dark
    // ink is taken only when its worst stop beats white ink's worst stop
    // with white's stops already pressed to their luminance ceiling — the
    // contrast white is guaranteed. One bright corner among dark ones can
    // therefore never flip the card to dark ink and hide the words over the
    // dark corners; and a palette light enough everywhere keeps its dark
    // ink without its stops being pushed around.
    val darkInk = worstDarkInkContrast(stops) > worstWhiteInkContrast(stops)
    return if (darkInk) {
        // Light backdrop: dark ink. Its stops are lifted to the dark-ink
        // luminance floor in adjustedStops, so the pair clears its contrast
        // at every point of the gradient, interior included.
        CardInk(
            main = DARK_INK_COLOR,
            dim = 0xB317141F.toInt(),
            artist = 0xCC17141F.toInt(),
            sub = 0x9917141F.toInt(),
            passed = 0xC017141F.toInt(),
            marker = 0x6617141F.toInt(),
            brand = 0xE617141F.toInt(),
            thumbNote = 0xB317141F.toInt(),
            panelFill = 0x59FFFFFF,
            panelSheen = 0x14FFFFFF,
            panelRim = 0x33000000,
            panelBand = 0x1A000000,
            lightBackdrop = true,
        )
    } else {
        CardInk(
            main = 0xFFFFFFFF.toInt(),
            dim = 0x99FFFFFF.toInt(),
            artist = 0xE6FFFFFF.toInt(),
            sub = SUB_COLOR,
            passed = 0xC0FFFFFF.toInt(),
            marker = 0x66FFFFFF.toInt(),
            brand = BRAND_WHITE,
            thumbNote = 0xCCFFFFFF.toInt(),
            panelFill = 0x80000000.toInt(),
            panelSheen = 0x14FFFFFF,
            panelRim = 0x33FFFFFF,
            panelBand = 0x1AFFFFFF,
            lightBackdrop = false,
        )
    }
}

/**
 * [stops] moved to the ink's side of the readability line: pressed down
 * under white ink until white clears 4.5:1 against them, lifted under dark
 * ink until dark clears its luminance floor. Kept apart from the paint so
 * the contrast every palette ends up with can be unit-tested directly.
 */
internal fun adjustedStops(stops: IntArray, ink: CardInk): IntArray = IntArray(stops.size) { i ->
    if (ink.lightBackdrop) {
        lightenToLuminance(stops[i], DARK_INK_MIN_LUMINANCE)
    } else {
        darkenToLuminance(stops[i], WHITE_INK_MAX_LUMINANCE)
    }
}

/**
 * The palette as a diagonal gradient, every stop moved by [adjustedStops].
 * Dithered, because a two-stop gradient at this size bands visibly on OLED
 * panels without it.
 */
private fun paletteStops(palette: PaletteColors?): IntArray =
    if (palette != null) {
        intArrayOf(palette.c0, palette.c1, palette.c2, palette.c3)
    } else {
        intArrayOf(0xFF17141F.toInt(), 0xFF241E33.toInt())
    }

/**
 * The palette gradient at a drift [phase]: every adjusted stop walked
 * toward the next, so a video's backdrop travels through its own palette
 * instead of sitting still. Phase 0 is the still card's gradient.
 */
private fun backdropPaint(palette: PaletteColors?, w: Float, h: Float, ink: CardInk, phase: Float = 0f): Paint {
    val adjusted = adjustedStops(paletteStops(palette), ink)
    val shown = if (phase == 0f) adjusted else driftStops(adjusted, phase)
    return Paint(Paint.DITHER_FLAG).apply {
        shader = LinearGradient(0f, 0f, w, h, shown, null, Shader.TileMode.CLAMP)
    }
}

/** The flat backdrop: one adjusted palette colour, walked through the palette with [phase]. */
private fun flatBackdropPaint(palette: PaletteColors?, ink: CardInk, phase: Float = 0f): Paint {
    val adjusted = adjustedStops(paletteStops(palette), ink)
    return Paint(Paint.DITHER_FLAG).apply { color = paletteColourAt(adjusted, phase) }
}

/** The backdrop a [spec] paints at drift [phase]: flat colour or travelling gradient. */
private fun backdropPaintFor(spec: LookSpec, palette: PaletteColors?, ink: CardInk, w: Float, h: Float, phase: Float): Paint =
    if (spec.flat) flatBackdropPaint(palette, ink, phase) else backdropPaint(palette, w, h, ink, phase)

/** [argb] with its alpha scaled by [factor] — for fades that must not mutate a shared paint. */
private fun scaledAlpha(argb: Int, factor: Float): Int {
    val alpha = ((argb ushr 24) * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
    return (alpha shl 24) or (argb and 0x00FFFFFF)
}

/** One channel of an ARGB int. Bit operations, not `Color`, so the colour maths runs in plain unit tests. */
private fun redOf(argb: Int): Int = (argb shr 16) and 0xFF

private fun greenOf(argb: Int): Int = (argb shr 8) and 0xFF

private fun blueOf(argb: Int): Int = argb and 0xFF

/** The opaque ARGB int for three channels. */
private fun opaqueArgb(red: Int, green: Int, blue: Int): Int =
    (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

/** Linear-light value of one sRGB channel — the 2.4 power, not a square. */
private fun srgbToLinear(channel: Int): Float {
    val c = channel / 255f
    return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
}

/** sRGB value (0..1) of a linear-light channel — the inverse power, 1/2.4. */
private fun linearToSrgb(linear: Float): Float =
    if (linear <= 0.0031308f) linear * 12.92f else 1.055f * linear.pow(1f / 2.4f) - 0.055f

/**
 * Channel (0..255) of a linear-light value, floored so rounding can never
 * brighten a stop past the ceiling it was pressed to.
 */
private fun linearToSrgbFloor(linear: Float): Int =
    (linearToSrgb(linear).coerceIn(0f, 1f) * 255f).toInt()

/**
 * Channel (0..255) of a linear-light value, ceiled so a lifted stop never
 * falls short of the floor it was lifted to.
 */
private fun linearToSrgbCeil(linear: Float): Int =
    ceil(linearToSrgb(linear).coerceIn(0f, 1f) * 255f).toInt()

/** Relative luminance (WCAG) of [argb] — linear-light, 0 for black, 1 for white. */
internal fun relativeLuminance(argb: Int): Float =
    0.2126f * srgbToLinear(redOf(argb)) +
        0.7152f * srgbToLinear(greenOf(argb)) +
        0.0722f * srgbToLinear(blueOf(argb))

/** Contrast ratio between two colours, from their luminances — 1:1 for identical colours. */
internal fun contrastRatio(first: Int, second: Int): Float {
    val a = relativeLuminance(first)
    val b = relativeLuminance(second)
    return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}

/** [argb] scaled in linear light so its luminance is at most [maxLuminance]; untouched when already darker. */
internal fun darkenToLuminance(argb: Int, maxLuminance: Float): Int {
    val lum = relativeLuminance(argb)
    if (lum <= maxLuminance || lum <= 0f) return opaqueArgb(redOf(argb), greenOf(argb), blueOf(argb))
    val scale = maxLuminance / lum
    return opaqueArgb(
        linearToSrgbFloor(srgbToLinear(redOf(argb)) * scale),
        linearToSrgbFloor(srgbToLinear(greenOf(argb)) * scale),
        linearToSrgbFloor(srgbToLinear(blueOf(argb)) * scale),
    )
}

/**
 * [argb] blended toward white in linear light so its luminance reaches at
 * least [minLuminance]; untouched when already lighter. Blending every
 * channel the same fraction of the way to white in linear light lifts the
 * luminance by exactly the fraction the target needs.
 */
internal fun lightenToLuminance(argb: Int, minLuminance: Float): Int {
    val lum = relativeLuminance(argb)
    if (lum >= minLuminance || lum >= 1f) return opaqueArgb(redOf(argb), greenOf(argb), blueOf(argb))
    val t = (minLuminance - lum) / (1f - lum)
    fun lifted(channel: Int): Int {
        val l = srgbToLinear(channel)
        return linearToSrgbCeil((l + t * (1f - l)).coerceAtMost(1f))
    }
    return opaqueArgb(lifted(redOf(argb)), lifted(greenOf(argb)), lifted(blueOf(argb)))
}

/** The worst contrast dark ink gets against [stops] as drawn — its least readable stop. */
internal fun worstDarkInkContrast(stops: IntArray): Float =
    stops.minOf { contrastRatio(DARK_INK_COLOR, it) }

/** The worst contrast white ink gets with [stops] pressed to its luminance ceiling. */
internal fun worstWhiteInkContrast(stops: IntArray): Float =
    stops.minOf { contrastRatio(0xFFFFFFFF.toInt(), darkenToLuminance(it, WHITE_INK_MAX_LUMINANCE)) }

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
    private val ink: CardInk,
    /** The secondary face sung lines fall back into — a change of weight, not just of light. */
    private val passedTypeface: Typeface,
    /** The sleeve, kept for the record and the end card drawn over the base. */
    private val cover: Bitmap? = null,
    private val palette: PaletteColors? = null,
    private val title: String = "",
    private val artist: String = "",
    private val showLogo: Boolean = true,
    /** The headline face, for the end card's title. */
    titleTypeface: Typeface = passedTypeface,
) {
    private val spec: LookSpec = lookSpec(layout.look)
    private val endTitleTypeface: Typeface = titleTypeface

    /** The clip's first sung moment in track time, pre-roll included — the motion clock's zero. */
    private val clipStartMs: Long =
        lines.filter { !it.isGap }.mapNotNull { it.startMs }.minOrNull()?.minus(MOTION_PRE_ROLL_MS) ?: 0L

    /** The clip's last sung moment in track time — where the end card begins. */
    private val clipEndMs: Long = lines.mapNotNull { it.endMs }.maxOrNull() ?: 0L
    val width: Int get() = layout.width
    val height: Int get() = layout.height

    /** The region the rows must stay inside — the bounds the device tests assert against. */
    val contentRect: RectF? get() = layout.contentRect

    /** The placed rows, so tests can assert the words stayed inside the panel. */
    val placedRows: List<PlacedRow> get() = layout.rows

    /** The frosted base (backdrop, panel, sleeve, credit) with no words on it — the video's base frame. */
    val baseBitmap: Bitmap get() = layout.base

    private val basePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Grapheme boundaries per row text, cached: the overlay redraws every frame bucket. */
    private val boundariesCache = mutableMapOf<String, IntArray>()

    /** The card at [positionMs] (track time; null for the still card), into [into] when given. */
    fun render(positionMs: Long?, into: Bitmap? = null): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val bitmap = into ?: createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)
        drawOn(canvas, positionMs)
        return bitmap
    }

    /** Draws the card onto [canvas] at the card's own pixel size. */
    fun drawOn(canvas: Canvas, positionMs: Long?) {
        // Animated-backdrop looks carry no backdrop in the base: it is
        // painted here, per frame, so it can drift through the palette.
        // Stills get phase 0 — the same gradient the base would have baked.
        if (layout.backdropsAnimated) {
            val phase = if (positionMs == null) 0f else driftPhase(positionMs, clipStartMs)
            canvas.drawRect(
                0f, 0f, width.toFloat(), height.toFloat(),
                backdropPaintFor(spec, palette, ink, width.toFloat(), height.toFloat(), phase),
            )
        }
        // The overlay recycles its canvas bitmap when the export that owned
        // this painter ends; a recycled base must never be drawn from. The
        // backdrop alone stands in — the rows still draw over it.
        if (!layout.base.isRecycled && layout.base.width > 0 && layout.base.height > 0) {
            canvas.drawBitmap(layout.base, 0f, 0f, basePaint)
        } else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), layout.backdrop)
        }
        // The record turns over the base (Vinyl story frames); stills rest
        // at angle zero.
        layout.record?.let { rec ->
            val angle = if (positionMs == null) 0f else vinylAngleDeg(positionMs, clipStartMs)
            drawRecord(canvas, cover, palette, ink, rec, angle)
        }
        if (positionMs == null) {
            for (placed in layout.rows) {
                canvas.drawText(placed.row.text, placed.x, placed.baseline, placed.row.paint)
            }
            return
        }
        // Mid-song: the block breathes in at the head, settles so the
        // singing line sits centred, swells as each line is sung through,
        // and yields to the end card at the tail.
        val entrance = entranceFactor(positionMs, clipStartMs)
        val end = endCardFactor(positionMs, clipEndMs)
        val alphaScale = entrance * (1f - end)
        val dy = scrollGeometry?.let { scrollOffset(positionMs, it.starts, it.ends, it.centres, it.firstTop, it.lastBottom, it.regionTop, it.regionBottom) } ?: 0f
        canvas.withSave {
            if (dy != 0f) translate(0f, dy)
            for (placed in layout.rows) {
                drawRowAt(canvas, placed, positionMs, alphaScale)
            }
        }
        if (end > 0f) drawEndCard(canvas, end)
    }

    /** Everything [scrollOffset] needs, measured once from the placed rows. */
    private class ScrollGeometry(
        val starts: LongArray,
        val ends: LongArray,
        val centres: FloatArray,
        val firstTop: Float,
        val lastBottom: Float,
        val regionTop: Float,
        val regionBottom: Float,
    )

    private val scrollGeometry: ScrollGeometry? by lazy {
        val rect = layout.contentRect ?: return@lazy null
        val sung = lines.indices.filter { idx ->
            val line = lines[idx]
            !line.isGap && line.startMs != null && line.endMs != null &&
                layout.rows.any { it.row.line == idx }
        }
        if (sung.isEmpty() || layout.rows.isEmpty()) return@lazy null
        ScrollGeometry(
            starts = LongArray(sung.size) { lines[sung[it]].startMs!! },
            ends = LongArray(sung.size) { lines[sung[it]].endMs!! },
            centres = FloatArray(sung.size) { k ->
                val idx = sung[k]
                layout.rows.filter { it.row.line == idx }
                    .map { it.baseline + (it.row.paint.ascent() + it.row.paint.descent()) / 2f }
                    .average().toFloat()
            },
            firstTop = layout.rows.first().baseline + layout.rows.first().row.paint.ascent(),
            lastBottom = layout.rows.last().baseline + layout.rows.last().row.paint.descent(),
            regionTop = rect.top,
            regionBottom = rect.bottom,
        )
    }

    /**
     * The end card: as the last line finishes, the scene crossfades to the
     * sleeve, the title and the artist over a scrim — the frame a viewer
     * lands on when the clip stops. No link is drawn: sharing links are
     * deliberately not part of lyric shares.
     */
    private fun drawEndCard(canvas: Canvas, factor: Float) {
        val a = factor.coerceIn(0f, 1f)
        if (a <= 0f) return
        val s = width / 1080f
        val scrim = if (ink.lightBackdrop) 0xB3FFFFFF.toInt() else 0xB3000000.toInt()
        canvas.drawRect(
            0f, 0f, width.toFloat(), height.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scaledAlpha(scrim, a) },
        )
        val thumb = 300f * s
        val thumbX = (width - thumb) / 2f
        val thumbY = height * 0.27f
        drawThumb(canvas, palette, cover, ink, thumbX, thumbY, thumb)
        // The sleeve arrives with the fade, not ahead of it.
        canvas.drawRect(
            thumbX, thumbY, thumbX + thumb, thumbY + thumb,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scaledAlpha(scrim, 1f - a) },
        )
        val titlePaint = textPaint(endTitleTypeface, 58f * s, ink.main).apply {
            alpha = (255 * a).roundToInt()
            textAlign = Paint.Align.CENTER
        }
        val titleText = ellipsised(title, titlePaint, width - 160f * s)
        canvas.drawText(titleText, width / 2f, thumbY + thumb + 96f * s, titlePaint)
        val artistPaint = textPaint(passedTypeface, 42f * s, ink.artist).apply {
            alpha = (255 * a).roundToInt()
            textAlign = Paint.Align.CENTER
        }
        val artistText = ellipsised(artist, artistPaint, width - 160f * s)
        canvas.drawText(artistText, width / 2f, thumbY + thumb + 154f * s, artistPaint)
        if (showLogo) {
            val brandPaint = textPaint(endTitleTypeface, 34f * s, ink.brand).apply {
                alpha = (255 * a).roundToInt()
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.18f
            }
            canvas.drawText(BRAND, width / 2f, thumbY + thumb + 214f * s, brandPaint)
        }
    }

    /**
     * One row at one moment: sung, singing (with its sweep), waiting, or a
     * breathing gap marker. The singing line swells toward [GROW_MAX] as it
     * is sung through, scaled about the row's own centre so the block's
     * layout never jumps — only the glyphs breathe.
     */
    private fun drawRowAt(canvas: Canvas, placed: PlacedRow, trackMs: Long, alphaScale: Float) {
        val row = placed.row
        val line = lines.getOrNull(row.line)
        val scale = growFor(line, row, trackMs)
        if (scale == 1f) {
            drawRowAtBody(canvas, placed, trackMs, alphaScale)
            return
        }
        val cx = placed.x + row.paint.measureText(row.text) / 2f
        canvas.withSave {
            translate(cx, placed.baseline)
            scale(scale, scale)
            translate(-cx, -placed.baseline)
            drawRowAtBody(canvas, placed, trackMs, alphaScale)
        }
    }

    /** The swell for this row at [trackMs]: the singing line's, by its governing window. */
    private fun growFor(line: LyricsShareLine?, row: Row, trackMs: Long): Float {
        if (line == null || line.isGap) return 1f
        val window = governingWindow(line, row) ?: return 1f
        if (trackMs < window.first || trackMs >= window.second) return 1f
        return growScale(windowProgress(trackMs, window.first, window.second))
    }

    /** The window a row lights by: its own sub-line's when the vocal has timings, else the line's. */
    private fun governingWindow(line: LyricsShareLine, row: Row): Pair<Long, Long>? {
        if (row.isSub) {
            val sub = line.subTiming
            if (sub != null && sub.hasTiming) {
                val start = sub.startTime.coerceAtLeast(0L)
                return start to maxOf(sub.endTime, start)
            }
        }
        val start = line.startMs ?: return null
        return start to (line.endMs ?: start)
    }

    private fun drawRowAtBody(canvas: Canvas, placed: PlacedRow, trackMs: Long, alphaScale: Float) {
        val row = placed.row
        val line = lines.getOrNull(row.line)
        if (line == null) {
            canvas.drawText(row.text, placed.x, placed.baseline, row.paint)
            return
        }
        if (row.isSub && !line.isGap) {
            drawSubRowAt(canvas, placed, line, trackMs, alphaScale)
            return
        }
        val start = line.startMs ?: 0L
        val end = line.endMs ?: start
        if (!line.isGap && trackMs >= end) {
            // Already sung: the passed tint in the secondary face at full
            // strength — set apart from the waiting lines by weight, never
            // faded under readability. Gap markers keep their own rest state.
            drawPassedRow(canvas, placed, alphaScale)
            return
        }
        val factor = when {
            trackMs < start -> BEFORE_FACTOR
            trackMs >= end -> AFTER_FACTOR
            line.isGap -> gapPulse(trackMs, start)
            else -> 1f
        }
        if (line.isGap || factor != 1f) {
            drawRow(canvas, placed, factor * alphaScale)
            return
        }
        // The singing line: everything dim first, then the sung stretch lit
        // word by word over it — the player's own two-pass sweep, flattened.
        drawRow(canvas, placed, BEFORE_FACTOR * alphaScale)
        val timing = line.timing
        drawSungPart(
            canvas, placed,
            words = timing?.words.orEmpty(),
            fullText = timing?.fullText.orEmpty(),
            textLength = line.text.length,
            trackMs = trackMs, start = start, end = end, alphaScale = alphaScale,
        )
    }

    /**
     * The background vocal at one moment. Timed vocals sweep with their own
     * words, exactly as the line above does; untimed ones hang dim beneath
     * it and take the passed tint when the line is sung through — flat, as
     * they always were, because there is no clock to sweep them by.
     */
    private fun drawSubRowAt(
        canvas: Canvas,
        placed: PlacedRow,
        line: LyricsShareLine,
        trackMs: Long,
        alphaScale: Float,
    ) {
        val sub = line.subTiming
        if (sub == null || !sub.hasTiming) {
            val start = line.startMs ?: 0L
            val end = line.endMs ?: start
            if (trackMs >= end) {
                drawPassedRow(canvas, placed, alphaScale)
            } else {
                drawRow(canvas, placed, BEFORE_FACTOR * alphaScale)
            }
            return
        }
        val window = governingWindow(line, placed.row) ?: return
        when {
            trackMs >= window.second -> drawPassedRow(canvas, placed, alphaScale)
            trackMs < window.first -> drawRow(canvas, placed, BEFORE_FACTOR * alphaScale)
            else -> {
                drawRow(canvas, placed, BEFORE_FACTOR * alphaScale)
                drawSungPart(
                    canvas, placed,
                    words = sub.words,
                    fullText = sub.fullText,
                    textLength = line.subText?.length ?: placed.row.text.length,
                    trackMs = trackMs, start = window.first, end = window.second, alphaScale = alphaScale,
                )
            }
        }
    }

    /** The row at one brightness, on a copy — rows share paints, and the sweep must not leak into the still. */
    private fun drawRow(canvas: Canvas, placed: PlacedRow, factor: Float) {
        val paint = Paint(placed.row.paint)
        paint.alpha = (placed.row.paint.alpha * factor).roundToInt()
        canvas.drawText(placed.row.text, placed.x, placed.baseline, paint)
    }

    /** A sung line in the passed tint and the secondary face, at full strength. */
    private fun drawPassedRow(canvas: Canvas, placed: PlacedRow, alphaScale: Float = 1f) {
        val paint = Paint(placed.row.paint).apply {
            color = ink.passed
            typeface = passedTypeface
            alpha = (this.alpha * alphaScale).roundToInt()
        }
        // RTL rows are placed by the primary face's measure; keep the sung
        // line's right edge where the line was placed.
        val x = if (placed.row.rtl) {
            placed.x + placed.row.paint.measureText(placed.row.text) - paint.measureText(placed.row.text)
        } else {
            placed.x
        }
        canvas.drawText(placed.row.text, x, placed.baseline, paint)
    }

    /**
     * The lit stretch of the singing row: whole words already sung, plus the
     * word under the playhead lit to its sung fraction, revealed with a clip
     * so the fractional letter lands mid-glyph instead of popping whole —
     * and feathered past the clip edge in fading bands, so the fill's front
     * is a soft edge travelling through the word rather than a hard wipe.
     * RTL rows reveal from the right edge — reading direction, not draw order.
     */
    private fun drawSungPart(
        canvas: Canvas,
        placed: PlacedRow,
        words: List<LyricWord>,
        fullText: String,
        textLength: Int,
        trackMs: Long,
        start: Long,
        end: Long,
        alphaScale: Float,
    ) {
        val row = placed.row
        val litInRow = litCharCount(words, fullText, textLength, trackMs, start, end) - row.start
        if (litInRow <= 0f) return
        val paint = if (alphaScale >= 0.999f) {
            row.paint
        } else {
            Paint(row.paint).apply { alpha = (row.paint.alpha * alphaScale).roundToInt() }
        }
        // The lit boundary snaps to a whole grapheme: slicing mid-cluster
        // (between a surrogate pair, inside an emoji ZWJ sequence, under a
        // combining mark) draws tofu for a frame and measures a lie. The
        // fraction then advances across that one cluster, so the reveal
        // still lands mid-glyph without ever cutting it.
        val boundaries = graphemeBoundaries(row.text)
        val whole = litInRow.toInt().coerceIn(0, row.text.length)
        val snapped = boundaries.lastOrNull { it <= whole } ?: 0
        val next = boundaries.firstOrNull { it > snapped } ?: row.text.length
        val prefixW = if (snapped > 0) paint.measureText(row.text, 0, snapped) else 0f
        val clusterSpan = (next - snapped).coerceAtLeast(1)
        val clusterFrac = ((litInRow - snapped) / clusterSpan).coerceIn(0f, 1f)
        val clipW = if (clusterFrac > 0f && snapped < row.text.length) {
            val clusterW = paint.measureText(row.text, snapped, next)
            prefixW + clusterFrac * clusterW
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
        // The soft edge: the same lit text again in bands just past the
        // boundary, each band fainter — a travelling gradient front
        // instead of a knife edge. Three bands over half a glyph size is
        // soft at video sizes and cheap at 30 fps.
        val feather = paint.textSize * 0.45f
        if (feather > 0f && clipW < rowW) {
            val steps = 3
            for (i in 1..steps) {
                val x0 = clipW + feather * (i - 1) / steps
                val x1 = clipW + feather * i / steps
                val bandPaint = Paint(paint).apply {
                    alpha = (paint.alpha * (1f - i.toFloat() / (steps + 1))).roundToInt()
                }
                canvas.withSave {
                    if (row.rtl) {
                        clipRect(placed.x + rowW - x1, top, placed.x + rowW - x0, bottom)
                    } else {
                        clipRect(placed.x + x0, top, placed.x + x1, bottom)
                    }
                    drawText(row.text, placed.x, placed.baseline, bandPaint)
                }
            }
        }
    }

    /** Character boundaries that never split a grapheme cluster, for [text] (cached). */
    private fun graphemeBoundaries(text: String): IntArray =
        boundariesCache.getOrPut(text) {
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
            iterator.setText(text)
            val out = mutableListOf(0)
            var boundary = iterator.next()
            while (boundary != BreakIterator.DONE) {
                out += boundary
                boundary = iterator.next()
            }
            if (out.lastOrNull() != text.length) out += text.length
            out.toIntArray()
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

        /** A gap marker at rest once its stretch has played. Sung lines take the passed tint instead. */
        const val AFTER_FACTOR = 0.38f

        const val GAP_PULSE_PERIOD_MS = 1_800L
    }
}

// ── Looks ─────────────────────────────────────────────────────────────────
//
// A look is data, not a painter: the spec says how big the type runs, where
// the rows sit, what the frame wears behind them and whether the backdrop
// is allowed to move. The layouts below read the spec; adding a fifth look
// is a row in this table, never a fifth layout function.

private class LookSpec(
    /** Story/video type sizes, largest first (design px at the 1080 basis). */
    val storyLadder: FloatArray,
    /** The card ladder multiplied by this. */
    val cardScale: Float,
    /** Rows centred in their region rather than set from the left edge. */
    val centered: Boolean,
    /** The base bitmap carries no backdrop; the painter paints it per frame so it can drift. */
    val animatedBackdrop: Boolean,
    /** A flat drifting colour instead of the gradient. */
    val flat: Boolean,
    /** Blurred full-bleed artwork under a veil instead of the gradient. */
    val blurArt: Boolean,
    /** A record (the sleeve, round and turning) above the words. */
    val vinyl: Boolean,
    /** Side margin for story rows, design px. */
    val margin: Float,
)

private fun lookSpec(look: ShareLook): LookSpec = when (look) {
    ShareLook.POSTER -> LookSpec(
        storyLadder = floatArrayOf(118f, 108f, 98f, 88f, 80f, 72f, 64f, 56f, 48f, 40f, 32f, 28f, 24f),
        cardScale = 1f, centered = false, animatedBackdrop = true,
        flat = false, blurArt = false, vinyl = false, margin = 72f,
    )
    ShareLook.GLOW -> LookSpec(
        storyLadder = floatArrayOf(104f, 96f, 88f, 80f, 72f, 64f, 56f, 48f, 40f, 32f, 28f, 24f),
        cardScale = 1f, centered = true, animatedBackdrop = false,
        flat = false, blurArt = true, vinyl = false, margin = 88f,
    )
    ShareLook.VINYL -> LookSpec(
        storyLadder = floatArrayOf(84f, 76f, 68f, 60f, 52f, 44f, 38f, 32f, 28f, 24f),
        cardScale = 0.95f, centered = true, animatedBackdrop = true,
        flat = false, blurArt = false, vinyl = true, margin = 88f,
    )
    ShareLook.MINIMAL -> LookSpec(
        storyLadder = floatArrayOf(76f, 68f, 60f, 52f, 44f, 38f, 32f, 28f, 24f),
        cardScale = 0.9f, centered = false, animatedBackdrop = true,
        flat = true, blurArt = false, vinyl = false, margin = 72f,
    )
}

/** Where the vinyl record sits: centre and diameter, in the bitmap's own pixels. */
internal class RecordGeometry(val cx: Float, val cy: Float, val diameter: Float)

/**
 * The sleeve as a record: the cover round and centre-cropped, turning by
 * [angleDeg], with groove rings, a rim and the ink's label at its heart.
 * Without a sleeve the disc is the palette's own gradient with a note —
 * drawn, never skipped, or Vinyl would have a hole where its hero sits.
 */
private fun drawRecord(
    canvas: Canvas,
    cover: Bitmap?,
    palette: PaletteColors?,
    ink: CardInk,
    record: RecordGeometry,
    angleDeg: Float,
) {
    val radius = record.diameter / 2f
    canvas.withSave {
        translate(record.cx, record.cy)
        val discPath = Path().apply { addCircle(0f, 0f, radius, Path.Direction.CW) }
        clipPath(discPath)
        if (cover != null && !cover.isRecycled && cover.width > 0 && cover.height > 0) {
            rotate(angleDeg)
            val scale = max(record.diameter / cover.width, record.diameter / cover.height)
            val w = cover.width * scale
            val h = cover.height * scale
            drawBitmap(cover, null, RectF(-w / 2f, -h / 2f, w / 2f, h / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
            rotate(-angleDeg)
        } else {
            drawCircle(0f, 0f, radius, backdropPaint(palette, record.diameter, record.diameter, ink))
        }
        // Grooves: two faint rings seated on the disc's own radius, turning
        // with nothing — they read as sheen, not as print.
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x14FFFFFF
            strokeWidth = radius * 0.012f
        }
        drawCircle(0f, 0f, radius * 0.82f, groove)
        drawCircle(0f, 0f, radius * 0.64f, groove)
        // The label at the heart, in the ink the palette chose.
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink.brand }
        drawCircle(0f, 0f, radius * 0.16f, label)
        if (cover == null || cover.isRecycled || cover.width <= 0 || cover.height <= 0) {
            val note = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink.thumbNote
                textAlign = Paint.Align.CENTER
                textSize = radius * 0.34f
            }
            val fm = note.fontMetrics
            drawText("♪", 0f, -(fm.ascent + fm.descent) / 2f, note)
        }
    }
    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = radius * 0.02f
        color = ink.panelRim
    }
    canvas.drawCircle(record.cx, record.cy, radius, rim)
}

/**
 * Glow's backdrop: the sleeve blown up full-frame and mushy — drawn tiny
 * and stretched back, which is a blur you can do on any API level — under
 * a veil in the ink's own direction, so white words keep their contrast
 * over any artwork and dark words theirs. A second shade gathers at the
 * bottom, where the credit sits.
 */
private fun drawBlurredArt(
    canvas: Canvas,
    cover: Bitmap?,
    palette: PaletteColors?,
    ink: CardInk,
    w: Float,
    h: Float,
) {
    canvas.drawRect(0f, 0f, w, h, backdropPaint(palette, w, h, ink))
    if (cover != null && !cover.isRecycled && cover.width > 0 && cover.height > 0) {
        val tinyW = 36
        val tinyH = (cover.height.toFloat() / cover.width * tinyW).roundToInt().coerceIn(9, 240)
        val tiny = runCatching { cover.scale(tinyW, tinyH, true) }.getOrNull()
        if (tiny != null) {
            try {
                val scale = max(w / tiny.width, h / tiny.height)
                val tw = tiny.width * scale
                val th = tiny.height * scale
                canvas.drawBitmap(
                    tiny, null,
                    RectF((w - tw) / 2f, (h - th) / 2f, (w + tw) / 2f, (h + th) / 2f),
                    Paint(Paint.FILTER_BITMAP_FLAG),
                )
            } finally {
                if (tiny !== cover) tiny.recycle()
            }
        }
    }
    val veilColor = if (ink.lightBackdrop) 0x99FFFFFF.toInt() else 0x99000000.toInt()
    canvas.drawRect(0f, 0f, w, h, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = veilColor })
    val shade = Paint(Paint.DITHER_FLAG).apply {
        shader = LinearGradient(
            0f, h * 0.55f, 0f, h,
            if (ink.lightBackdrop) 0x00FFFFFF else 0x00000000,
            if (ink.lightBackdrop) 0xB3FFFFFF.toInt() else 0xB3000000.toInt(),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, h * 0.55f, w, h, shade)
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
private class Plan(
    val rows: List<Row>,
    val ascent: Float,
    val width: Float,
    var top: Float,
    /** Rows centred in [width] rather than set from the left edge (Glow, Vinyl). */
    val centered: Boolean = false,
) {
    /** Distance from the top of the first line to the bottom of the last. */
    val content: Float
        get() = ascent + rows.fold(0f) { total, row -> total + row.gapBefore + row.height }
}

/**
 * The largest size on [ladder] whose rows still fit in [room].
 *
 * The ladder's bottom rung used to be a floor the frame gave way under —
 * contents past it drew straight off the card. Now the guarantee runs the
 * other way: if even the smallest rung overflows, trailing lines are set
 * aside (rows keep their original line indices, so the timed drawing is
 * untouched) until what remains fits. The picker's row budget keeps this a
 * backstop; the frame's promise — nothing ever draws outside it — is kept
 * either way.
 */
private fun fittestPlan(
    type: CardFonts,
    lines: List<LyricsShareLine>,
    room: Float,
    width: Float,
    ladder: FloatArray,
    s: Float,
    top: Float,
    ink: CardInk,
    centered: Boolean = false,
): Plan {
    var current = lines
    while (true) {
        for (size in ladder) {
            val plan = planAt(type, current, size * s, width, s, top, ink, centered)
            if (plan.content <= room) return plan
        }
        if (current.size <= 1) {
            return planAt(type, current, ladder.last() * s, width, s, top, ink, centered)
        }
        // Drop from the end: the last sung line first, then its gap marker if
        // one is left trailing. A single overlong line at the smallest rung
        // is allowed to be exactly as tall as it is — there is nothing left
        // to set aside, and the card frame itself is the final backstop.
        val trimmed = current.dropLast(1)
        current = if (trimmed.lastOrNull()?.isGap == true && trimmed.size > 1) trimmed.dropLast(1) else trimmed
    }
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
    ink: CardInk,
    centered: Boolean = false,
): Plan {
    val primary = textPaint(type.outfit700, size, ink.main, tracking = TRACKING)
    val subSize = (size * SUB_RATIO).coerceAtLeast(SUB_FLOOR * s)
    val secondary = textPaint(type.manrope500, subSize, ink.sub, tracking = SUB_TRACKING)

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
            val marker = textPaint(type.manrope500, size * 0.65f, ink.marker)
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
    return Plan(rows, -primary.ascent(), width, top, centered)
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

/**
 * Whether a character belongs to a script whose shaping breaks when a word
 * is drawn in pieces — the joined Indic and Southeast Asian families, joiner
 * controls, and astral characters (emoji, rare CJK). Hebrew and Arabic are
 * deliberately absent: they shape correctly per word, and treating them as
 * complex only cost them their tracking for the card's whole passage.
 */
private fun Char.isComplexScript(): Boolean =
    this.code in 0x0900..0x0DFF || // Indic families
        this.code in 0x0E00..0x0FFF || // Thai, Lao, Tibetan
        this.code in 0x1000..0x109F || // Myanmar
        this.code in 0x1780..0x17FF || // Khmer
        this.code in 0x1A00..0x1AAF || // Tai Tham and friends
        this.code in 0x200C..0x200D || // ZWNJ / ZWJ
        this.code in 0xD800..0xDFFF // astral surrogate halves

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
    } catch (error: OutOfMemoryError) {
        Log.w(TAG, "cover decode ran out of memory", error)
        return null
    } catch (error: Exception) {
        Log.w(TAG, "cover decode failed", error)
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

/** The cropped glyph, decoded and scanned once per process — painters are made per preview. */
@Volatile
private var cachedGlyph: GlyphMark? = null

private fun cachedGlyphMark(context: Context): GlyphMark? {
    cachedGlyph?.let { return it }
    val mark = glyphMark(loadGlyph(context))
    cachedGlyph = mark
    return mark
}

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

/** The sizes tried, largest first. A ladder, not a search — with a hard fit below it, see [fittestPlan]. */
private val FIT_LADDER = floatArrayOf(96f, 88f, 80f, 72f, 64f, 56f, 50f, 44f, 38f, 32f, 28f, 24f)

// ── The story ──────────────────────────────────────────────────────────────

private const val STORY_THUMB = 128f
private const val STORY_BAND_PAD = 40f

/** Where the story's words may start: below a story app's own top furniture. */
private const val STORY_TOP_INSET = 130f

/** Visible glyph height beside the card header wordmark (the crop makes the box honest now). */
private const val GLYPH_HEADER_H = 34f

/** Visible glyph height beside the story credit brand. */
private const val GLYPH_STORY_H = 24f

/** The luminance ceiling white type is darkened to — at least 4.5:1 against pure white. */
private const val WHITE_INK_MAX_LUMINANCE = 0.16f

/**
 * The luminance floor every stop is lifted to under dark ink. A shade past
 * 5:1 against the ink, not 4.5: a gradient midpoint can sit below both of
 * its stops' luminances, and the margin keeps the interior over 4.5:1 too.
 */
private const val DARK_INK_MIN_LUMINANCE = 0.2435f

/** The dark ink itself. */
internal val DARK_INK_COLOR = 0xFF17141F.toInt()
