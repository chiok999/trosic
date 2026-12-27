package app.trosic.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.trosic.R

/**
 * The source HTML's SVG symbol paths, generated as small Android vector drawables in `res/drawable`.
 * The screen never substitutes Material's icon geometry or another icon pack.
 */
@Composable
internal fun TrosicIcon(
    name: String,
    // Modifier first after the required argument, which is the convention ModifierParameter
    // checks for. Every caller that passes a modifier already does so by name, so the order is
    // the only thing that changes.
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color = T.c.t1,
    filled: Boolean = false,
    contentDescription: String? = null,
) {
    val resource = trosicIconResource(name, filled)
    Icon(
        painter = painterResource(resource),
        contentDescription = contentDescription,
        modifier = modifier.then(Modifier.size(size)),
        tint = tint,
    )
}

private fun trosicIconResource(name: String, filled: Boolean): Int {
    val key = name.lowercase().replace('-', '_')
    if (filled && key in setOf("play", "pause", "prev", "next", "heart")) {
        return when (key) {
            "play" -> R.drawable.ic_trosic_play_fill
            "pause" -> R.drawable.ic_trosic_pause_fill
            "prev" -> R.drawable.ic_trosic_prev_fill
            "next" -> R.drawable.ic_trosic_next_fill
            else -> R.drawable.ic_trosic_heart_fill
        }
    }
    return when (key) {
        "play" -> R.drawable.ic_trosic_play
        "pause" -> R.drawable.ic_trosic_pause
        "prev" -> R.drawable.ic_trosic_prev
        "next" -> R.drawable.ic_trosic_next
        "shuffle" -> R.drawable.ic_trosic_shuffle
        "repeat" -> R.drawable.ic_trosic_repeat
        "repeat_one" -> R.drawable.ic_trosic_repeat_one
        // The lyrics toggle draws a microphone, and which microphone is a deliberate choice: the
        // vertical outlined one that shipped in 1.8.2 read as a voice-search glyph rather than as
        // a mic, so 1.8.3 uses the tilted handheld mic the user supplied. The older glyph was
        // three bare lines, which is nearly the queue glyph beside it; that is why this is mapped
        // rather than repointing the name - the caller keeps asking for what it means.
        //
        // "mic" keeps the old vertical glyph so the name still resolves for anything else that
        // wants a generic microphone.
        "heart" -> R.drawable.ic_trosic_heart
        "search" -> R.drawable.ic_trosic_search
        "home" -> R.drawable.ic_trosic_home
        "compass", "explore" -> R.drawable.ic_trosic_compass
        "lib", "library" -> R.drawable.ic_trosic_lib
        "list" -> R.drawable.ic_trosic_list
        "sun" -> R.drawable.ic_trosic_sun
        "moon" -> R.drawable.ic_trosic_moon
        "music" -> R.drawable.ic_trosic_music
        "volume_up" -> R.drawable.ic_trosic_volume_up
        "volume_off" -> R.drawable.ic_trosic_volume_off
        "folder" -> R.drawable.ic_trosic_folder
        "sort" -> R.drawable.ic_trosic_sort
        "bell" -> R.drawable.ic_trosic_bell
        "plus" -> R.drawable.ic_trosic_plus
        "x", "close" -> R.drawable.ic_trosic_x
        "down" -> R.drawable.ic_trosic_down
        "right" -> R.drawable.ic_trosic_right
        "more" -> R.drawable.ic_trosic_more
        "share" -> R.drawable.ic_trosic_share
        "dl", "download" -> R.drawable.ic_trosic_dl
        "back" -> R.drawable.ic_trosic_back
        "cast" -> R.drawable.ic_trosic_cast
        "lyrics" -> R.drawable.ic_trosic_mic_hand
        "clock" -> R.drawable.ic_trosic_clock
        "check" -> R.drawable.ic_trosic_check
        "queue" -> R.drawable.ic_trosic_queue
        "arrow_up" -> R.drawable.ic_trosic_arrow_up
        // "arrow_down", not "down": "down" is a caret for expanding something, and a reorder
        // row that drew a caret would read as "show more" rather than "move this down".
        "arrow_down" -> R.drawable.ic_trosic_arrow_down
        "smile" -> R.drawable.ic_trosic_smile
        "bolt" -> R.drawable.ic_trosic_bolt
        "umbrella" -> R.drawable.ic_trosic_umbrella
        "drop" -> R.drawable.ic_trosic_drop
        "spark" -> R.drawable.ic_trosic_spark
        "heart_pulse" -> R.drawable.ic_trosic_heart_pulse
        "target" -> R.drawable.ic_trosic_target
        "disc" -> R.drawable.ic_trosic_disc
        "chart" -> R.drawable.ic_trosic_chart
        "layers" -> R.drawable.ic_trosic_layers
        "mic" -> R.drawable.ic_trosic_mic
        "ticket" -> R.drawable.ic_trosic_ticket
        "radio" -> R.drawable.ic_trosic_radio
        "help" -> R.drawable.ic_trosic_help
        "user" -> R.drawable.ic_trosic_user
        "key" -> R.drawable.ic_trosic_key
        else -> R.drawable.ic_trosic_help
    }
}
private val black = SolidColor(Color.Black)

val IconPlay: ImageVector by lazy {
    vector("Play") {
        path(fill = black) {
            moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
        }
    }
}

val IconPause: ImageVector by lazy {
    vector("Pause") {
        path(fill = black) {
            moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
            moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
        }
    }
}

val IconNext: ImageVector by lazy {
    vector("Next") {
        path(fill = black) {
            moveTo(6f, 6f); lineTo(14f, 12f); lineTo(6f, 18f); close()
            moveTo(16f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(16f, 18f); close()
        }
    }
}

val IconChevronDown: ImageVector by lazy {
    vector("ChevronDown") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
        }
    }
}

val IconPrevious: ImageVector by lazy {
    vector("Previous") {
        path(fill = black) {
            moveTo(18f, 6f); lineTo(10f, 12f); lineTo(18f, 18f); close()
            moveTo(6f, 6f); lineTo(8f, 6f); lineTo(8f, 18f); lineTo(6f, 18f); close()
        }
    }
}

/** Two arrows in a loop; the "one" variant adds a `1` below. */
val IconRepeat: ImageVector by lazy {
    vector("Repeat") {
        path(fill = black) {
            moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 10f); lineTo(21f, 6.5f)
            lineTo(17f, 3f); lineTo(17f, 5f); lineTo(5f, 5f); lineTo(5f, 11f)
            lineTo(7f, 11f); close()
            moveTo(17f, 17f); lineTo(7f, 17f); lineTo(7f, 14f); lineTo(3f, 17.5f)
            lineTo(7f, 21f); lineTo(7f, 19f); lineTo(19f, 19f); lineTo(19f, 13f)
            lineTo(17f, 13f); close()
        }
    }
}

val IconRepeatOne: ImageVector by lazy {
    vector("RepeatOne") {
        path(fill = black) {
            moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 10f); lineTo(21f, 6.5f)
            lineTo(17f, 3f); lineTo(17f, 5f); lineTo(5f, 5f); lineTo(5f, 11f)
            lineTo(7f, 11f); close()
            moveTo(17f, 17f); lineTo(7f, 17f); lineTo(7f, 14f); lineTo(3f, 17.5f)
            lineTo(7f, 21f); lineTo(7f, 19f); lineTo(19f, 19f); lineTo(19f, 13f)
            lineTo(17f, 13f); close()
            moveTo(11.5f, 9.5f); lineTo(13f, 9.5f); lineTo(13f, 15f)
            lineTo(11.5f, 15f); lineTo(11.5f, 11f); lineTo(10f, 11.5f)
            lineTo(10f, 10.2f); close()
        }
    }
}

val IconShuffle: ImageVector by lazy {
    vector("Shuffle") {
        path(fill = black) {
            moveTo(3f, 6f); lineTo(6f, 6f); lineTo(10.5f, 12f); lineTo(6f, 18f); lineTo(3f, 18f)
            lineTo(3f, 20f); lineTo(7f, 20f); lineTo(12f, 13.5f); lineTo(17f, 20f); lineTo(18f, 20f)
            lineTo(18f, 22.5f); lineTo(22f, 19f); lineTo(18f, 15.5f); lineTo(18f, 18f)
            lineTo(17f, 18f); lineTo(13.5f, 13.5f); lineTo(17f, 9f); lineTo(18f, 9f)
            lineTo(18f, 11.5f); lineTo(22f, 8f); lineTo(18f, 4.5f); lineTo(18f, 7f)
            lineTo(16f, 7f); lineTo(7f, 4f); lineTo(3f, 4f); close()
        }
    }
}

val IconClose: ImageVector by lazy {
    vector("Close") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }
}

val IconHeart: ImageVector by lazy {
    vector("Heart") {
        path(fill = black) {
            moveTo(12f, 21.35f)
            lineTo(10.55f, 20.03f)
            curveTo(5.4f, 15.36f, 2f, 12.28f, 2f, 8.5f)
            curveTo(2f, 5.42f, 4.42f, 3f, 7.5f, 3f)
            curveTo(9.24f, 3f, 10.91f, 3.81f, 12f, 5.09f)
            curveTo(13.09f, 3.81f, 14.76f, 3f, 16.5f, 3f)
            curveTo(19.58f, 3f, 22f, 5.42f, 22f, 8.5f)
            curveTo(22f, 12.28f, 18.6f, 15.36f, 13.45f, 20.04f)
            lineTo(12f, 21.35f)
            close()
        }
    }
}

val IconSearch: ImageVector by lazy {
    vector("Search") {
        path(stroke = black, strokeLineWidth = 2f) {
            // The lens, as two half arcs, and then the handle.
            moveTo(17f, 10.5f)
            arcTo(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 10.5f)
            arcTo(6.5f, 6.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17f, 10.5f)
            close()
            moveTo(15.5f, 15.5f)
            lineTo(20.5f, 20.5f)
        }
    }
}

val IconBack: ImageVector by lazy {
    vector("Back") {
        path(fill = black) {
            moveTo(20f, 11f); lineTo(7.8f, 11f); lineTo(13.4f, 5.4f); lineTo(12f, 4f)
            lineTo(4f, 12f); lineTo(12f, 20f); lineTo(13.4f, 18.6f); lineTo(7.8f, 13f)
            lineTo(20f, 13f); close()
        }
    }
}

val IconRefresh: ImageVector by lazy {
    vector("Refresh") {
        path(fill = black) {
            moveTo(17.65f, 6.35f); lineTo(16.2f, 7.8f)
            lineTo(17.9f, 9.5f); lineTo(20f, 9.5f); lineTo(20f, 4f); close()
            moveTo(12f, 4f); lineTo(12f, 6f); lineTo(8.7f, 6f); lineTo(6.6f, 8.1f)
            lineTo(6f, 12f); lineTo(8f, 12f); lineTo(8.4f, 9.2f); lineTo(9.9f, 8f)
            lineTo(12f, 8f); lineTo(12f, 10f); lineTo(16f, 6f); close()
            moveTo(6.35f, 17.65f); lineTo(7.8f, 16.2f); lineTo(6.1f, 14.5f)
            lineTo(4f, 14.5f); lineTo(4f, 20f); close()
            moveTo(12f, 20f); lineTo(12f, 18f); lineTo(15.3f, 18f); lineTo(17.4f, 15.9f)
            lineTo(18f, 12f); lineTo(16f, 12f); lineTo(15.6f, 14.8f); lineTo(14.1f, 16f)
            lineTo(12f, 16f); lineTo(12f, 14f); lineTo(8f, 18f); close()
        }
    }
}

/** Three adjustable sliders: a compact, legible Settings control without another icon pack. */
val IconSettings: ImageVector by lazy {
    vector("Settings") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(4f, 6f); lineTo(20f, 6f)
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(4f, 18f); lineTo(20f, 18f)
        }
        path(fill = black) {
            moveTo(8f, 3f); lineTo(11f, 3f); lineTo(11f, 9f); lineTo(8f, 9f); close()
            moveTo(14f, 9f); lineTo(17f, 9f); lineTo(17f, 15f); lineTo(14f, 15f); close()
            moveTo(6f, 15f); lineTo(9f, 15f); lineTo(9f, 21f); lineTo(6f, 21f); close()
        }
    }
}

/** Share out of a box: the header glyph that opens lyric picking. */
val IconShare: ImageVector by lazy {
    vector("Share") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(12f, 3.5f); lineTo(12f, 14f)
            moveTo(7.5f, 7.5f); lineTo(12f, 3f); lineTo(16.5f, 7.5f)
            moveTo(6f, 11f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 11f)
        }
    }
}

/**
 * Two lines of text under a bar: the material "lyrics" shape.
 *
 * Drawn rather than pulled in for the same reason as the rest of this file - and because the
 * toggle it sits on is the only place in the app that needs it.
 */
val IconLyrics: ImageVector by lazy {
    vector("Lyrics") {
        path(fill = black) {
            moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 7f); lineTo(4f, 7f); close()
            moveTo(4f, 9f); lineTo(20f, 9f); lineTo(20f, 11f); lineTo(4f, 11f); close()
            moveTo(4f, 13f); lineTo(15f, 13f); lineTo(15f, 15f); lineTo(4f, 15f); close()
            moveTo(4f, 17f); lineTo(11f, 17f); lineTo(11f, 19f); lineTo(4f, 19f); close()
        }
    }
}

/** The queue: three bars with a handle, the material "queue music" shape. */
val IconQueue: ImageVector by lazy {
    vector("Queue") {
        path(fill = black) {
            moveTo(3f, 6f); lineTo(15f, 6f); lineTo(15f, 8f); lineTo(3f, 8f); close()
            moveTo(3f, 10f); lineTo(15f, 10f); lineTo(15f, 12f); lineTo(3f, 12f); close()
            moveTo(3f, 14f); lineTo(11f, 14f); lineTo(11f, 16f); lineTo(3f, 16f); close()
            moveTo(17f, 10f); lineTo(19f, 10f); lineTo(19f, 18f); lineTo(21f, 18f)
            lineTo(21f, 20f); lineTo(17f, 20f); close()
        }
    }
}

val IconMusicNote: ImageVector by lazy {
    vector("MusicNote") {
        path(fill = black) {
            moveTo(12f, 3f); lineTo(19f, 3f); lineTo(19f, 5f); lineTo(14f, 5f)
            lineTo(14f, 15.5f); lineTo(12.5f, 17.5f); lineTo(10f, 18.5f)
            lineTo(7.5f, 17.5f); lineTo(6.5f, 15f); lineTo(7.5f, 12.5f)
            lineTo(10f, 11.5f); lineTo(12f, 12.2f); close()
        }
    }
}

val IconHome: ImageVector by lazy {
    vector("Home") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(3f, 11f); lineTo(12f, 4f); lineTo(21f, 11f)
            moveTo(5.5f, 10f); lineTo(5.5f, 20f); lineTo(10f, 20f); lineTo(10f, 14f)
            lineTo(14f, 14f); lineTo(14f, 20f); lineTo(18.5f, 20f); lineTo(18.5f, 10f)
        }
    }
}

val IconExplore: ImageVector by lazy {
    vector("Explore") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(21f, 12f)
            arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3f, 12f)
            arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 21f, 12f)
            close()
        }
        path(fill = black) {
            moveTo(15.7f, 8.3f); lineTo(13.2f, 13.2f); lineTo(8.3f, 15.7f)
            lineTo(10.8f, 10.8f); close()
        }
    }
}

val IconLibrary: ImageVector by lazy {
    vector("Library") {
        path(stroke = black, strokeLineWidth = 2f) {
            moveTo(4f, 5f); lineTo(7f, 5f); lineTo(7f, 19f); lineTo(4f, 19f); close()
            moveTo(10f, 4f); lineTo(14f, 4f); lineTo(14f, 20f); lineTo(10f, 20f); close()
            moveTo(17f, 6f); lineTo(20f, 6f); lineTo(20f, 18f); lineTo(17f, 18f); close()
        }
    }
}

private fun vector(
    name: String,
    build: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(build).build()
