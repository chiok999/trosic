package app.trosic.ui.lyricsshare

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.trosic.R
import app.trosic.ui.T
import app.trosic.ui.TrosicType
import app.trosic.ui.amll.model.LyricGroup
import app.trosic.ui.amll.model.PaletteColors

/**
 * The pick mode: which lines are chosen, and what can be done with them.
 *
 * One value rather than a scatter of state, because the panel, the bar and
 * the sheet read them together and none of them can be right on its own.
 * Adapted from BitChord's picker (GPLv3); the budget rule itself lives in
 * [LyricsShareModels] as pure, tested functions.
 */
internal class LyricsPickerState(
    val picking: Boolean,
    /** Which groups are chosen, as indices into the panel's own list. */
    val picks: Set<Int>,
    /** Set when a tap would have pushed the selection past what one card holds. */
    val overBudget: Boolean,
    /** How many lines are chosen, against [SHARE_MAX_LINES] — the pick bar's readout. */
    val pickedCount: Int,
    /** How full the row budget already is, 0..1 — the pick bar's meter. */
    val budgetFraction: Float,
    /** Long-press on a line: start picking, or fold that line into the pick. */
    val pick: (Int) -> Unit,
    /** Tap while picking: add or drop that line. */
    val toggle: (Int) -> Unit,
    val cancel: () -> Unit,
    /** Hands the chosen lines over as a card request. */
    val share: () -> Unit,
    /** Header share button: enter picking with nothing preselected. */
    val beginPicking: () -> Unit,
)

/**
 * The pick mode's state machine: the groups, what may be added to them, and
 * the request the chosen ones make. Adding is subject to [SHARE_ROW_BUDGET]
 * across everything already chosen — the card draws every line it is handed,
 * so the pick is the only place a limit can sit without dropping words
 * afterwards.
 */
@Composable
internal fun rememberLyricsPicker(
    groups: List<LyricGroup>,
    title: String,
    artist: String,
    artworkUrl: String?,
    palette: PaletteColors?,
    onCard: (LyricsShareRequest) -> Unit,
    /** The playing item's URI, read at share time for the video's soundtrack; null when unresolved. */
    streamUriProvider: () -> String? = { null },
    /**
     * Identity of the song the lines belong to. The selection resets when
     * this changes (another track), and only then — a provider refresh that
     * rebuilds the same song's lines must not wipe lines already chosen.
     */
    trackKey: String = "",
    /** The playing item's identity, read when picking starts and again at share time. */
    currentMediaId: () -> String? = { null },
): LyricsPickerState {
    val view = LocalView.current
    val context = LocalContext.current
    val cardFullMessage = stringResource(R.string.lyrics_share_pick_limit)

    fun feelSelect() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    var picking by remember { mutableStateOf(false) }
    var picks by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var overBudget by remember { mutableStateOf(false) }
    // Which item the picks were made against, so the video's soundtrack can
    // only come from that item — never from whatever started playing since.
    var picksForMediaId by remember { mutableStateOf<String?>(null) }

    // A new song resets the selection; the same song re-fetched does not.
    LaunchedEffect(trackKey) {
        picking = false
        picks = emptySet()
        overBudget = false
        picksForMediaId = null
    }
    // Indices that fell off the end of a refreshed line list are dropped;
    // everything still pointing at a real line survives the refresh.
    LaunchedEffect(groups) {
        picks = picks.filterTo(mutableSetOf()) { it in groups.indices }
    }

    val usedRows = shareUsedRows(groups, picks)

    val toggle: (Int) -> Unit = { index ->
        when {
            index in picks -> {
                picks = picks - index
                overBudget = false
            }

            fitsOnCard(usedRows, picks.size, groups.getOrNull(index)) -> {
                picks = picks + index
                overBudget = false
            }

            // A line that will not fit says so and is simply not added. Nothing
            // already picked is dropped; the bar's own readout said so first.
            else -> {
                overBudget = true
                Toast.makeText(context, cardFullMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }
    // The only way in, so it has to open the mode *and* — once the mode is
    // open — behave exactly as a tap does. Otherwise the same press on the
    // same line means one thing before and another after. Entering pick mode
    // keeps whatever was already chosen (a closed share sheet returns to the
    // same selection); only Cancel clears it.
    val pick: (Int) -> Unit = { index ->
        if (picking) {
            toggle(index)
        } else {
            feelSelect()
            picking = true
            if (picksForMediaId == null) {
                picksForMediaId = runCatching { currentMediaId() }.getOrNull()
            }
            toggle(index)
        }
    }
    val cancel: () -> Unit = {
        picking = false
        picks = emptySet()
        overBudget = false
        picksForMediaId = null
    }
    // Header share button: the same mode a long-press opens, keeping any
    // selection already made — the header names no line, so there is nothing
    // to fold in, and nothing to throw away either.
    val beginPicking: () -> Unit = {
        if (!picking) {
            feelSelect()
            picking = true
            if (picksForMediaId == null) {
                picksForMediaId = runCatching { currentMediaId() }.getOrNull()
            }
        }
    }
    val share: () -> Unit = {
        val picked = buildShareLines(groups, picks)
        // An empty pick draws nothing worth sending, so it is simply left
        // alone rather than putting an empty card on screen to be dismissed.
        if (picked.isNotEmpty()) {
            // The soundtrack must belong to the item the lines were picked
            // from: if playback has moved on since, export silent instead of
            // scoring this verse with somebody else's song.
            val streamUri = if (runCatching { currentMediaId() }.getOrNull() == picksForMediaId) {
                runCatching { streamUriProvider() }.getOrNull()
            } else {
                null
            }
            onCard(
                LyricsShareRequest(
                    title = title,
                    artist = artist,
                    artworkUrl = artworkUrl,
                    palette = palette,
                    lines = picked,
                    streamUri = streamUri,
                ),
            )
        }
        // Opening the sheet leaves pick mode but keeps the selection: closing
        // the sheet returns to the same verse, still chosen, ready to adjust.
        picking = false
        overBudget = false
    }

    return LyricsPickerState(
        picking = picking,
        picks = picks,
        overBudget = overBudget,
        pickedCount = picks.size,
        budgetFraction = (usedRows.toFloat() / SHARE_ROW_BUDGET).coerceIn(0f, 1f),
        pick = pick,
        toggle = toggle,
        cancel = cancel,
        share = share,
        beginPicking = beginPicking,
    )
}

/**
 * The floating bar while lines are being picked: Cancel, how full the card
 * already is, and Share.
 *
 * A pill over the words, centred where no other floating control sits, in the
 * player's own dark glass. The middle column shows the count against the
 * line cap over a thin meter of the row budget — said before a tap is
 * refused, so the limit lands as a number the reader watched fill, not as
 * a surprise. Neither number needs decoding: the count is the cap that
 * refuses, the meter is the budget that refuses.
 */
@Composable
internal fun LyricsPickBar(
    shareEnabled: Boolean,
    onCancel: () -> Unit,
    onShare: () -> Unit,
    pickedCount: Int,
    budgetFraction: Float,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xE6171720))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PickBarButton(
            label = stringResource(R.string.lyrics_share_cancel),
            accent = false,
            enabled = true,
            modifier = Modifier.weight(1f),
            onClick = onCancel,
        )
        Column(
            modifier = Modifier.weight(1.2f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = pluralStringResource(
                    R.plurals.lyrics_share_pick_count,
                    pickedCount,
                    pickedCount,
                    SHARE_MAX_LINES,
                ),
                color = Color.White.copy(alpha = 0.68f),
                style = TrosicType.settingSub,
                maxLines = 1,
            )
            LinearProgressIndicator(
                progress = { budgetFraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                color = T.c.brandFill,
                trackColor = Color.White.copy(alpha = 0.14f),
            )
        }
        PickBarButton(
            label = stringResource(R.string.lyrics_share_share),
            accent = true,
            enabled = shareEnabled,
            modifier = Modifier.weight(1f),
            onClick = onShare,
        )
    }
}

@Composable
private fun PickBarButton(
    label: String,
    accent: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = if (accent) {
        T.c.brandFill.copy(alpha = if (enabled) 1f else 0.35f)
    } else {
        Color.White.copy(alpha = 0.10f)
    }
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.55f),
            fontWeight = FontWeight.Bold,
        )
    }
}
