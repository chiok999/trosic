package app.trosic.ui

import androidx.compose.runtime.Composable

/** The annual recap is now the 72-second 3D Replay26 film, populated from Trosic's own history. */
@Composable
internal fun ReplayYearStoryScreen(
    story: ReplayYearStory,
    onClose: () -> Unit,
    hapticsEnabled: Boolean = true,
) {
    val film = androidx.compose.runtime.remember(story) { replay26Data(story) }
    Replay26PlayerScreen(data = film, hapticsEnabled = hapticsEnabled, onClose = onClose)
}
