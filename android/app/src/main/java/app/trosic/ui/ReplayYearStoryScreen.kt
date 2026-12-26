package app.trosic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/** The annual recap is now the 72-second 3D Replay26 film, populated from Trosic's own history. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ReplayYearStoryScreen(
    story: ReplayYearStory,
    onClose: () -> Unit,
    onShare: (ReplayYearStory, ReplayYearSlide, (Boolean) -> Unit) -> Unit,
    onPlayRecord: (ReplayListen?) -> Unit,
    onPauseRecord: () -> Unit = {},
    onResumeRecord: () -> Unit = {},
    hapticsEnabled: Boolean = true,
) {
    val film = androidx.compose.runtime.remember(story) { replay26Data(story) }
    DisposableEffect(onPauseRecord) {
        onPauseRecord()
        onDispose { onPauseRecord() }
    }
    Replay26PlayerScreen(data = film, hapticsEnabled = hapticsEnabled, onClose = onClose)
}
