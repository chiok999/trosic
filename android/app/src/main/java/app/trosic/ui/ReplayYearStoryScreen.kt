package app.trosic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.trosic.replay26.data.ReplayText

/** Recap '26: the annual recap as a 72-second 3D film, populated from Trosic's own history. */
@Composable
internal fun ReplayYearStoryScreen(
    story: ReplayYearStory,
    onClose: () -> Unit,
    hapticsEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val text = remember(context) { ReplayText.from(context) }
    val film = remember(story, text) { replay26Data(story, text) }
    Replay26PlayerScreen(data = film, hapticsEnabled = hapticsEnabled, onClose = onClose)
}
