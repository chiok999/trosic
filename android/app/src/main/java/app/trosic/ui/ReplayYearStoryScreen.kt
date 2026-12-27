package app.trosic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.trosic.replay26.data.ReplayText

/** The annual recap is now the 72-second 3D Replay26 film, populated from Trosic's own history. */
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
