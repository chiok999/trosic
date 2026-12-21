package app.trosic.ui

import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import app.trosic.core.deezer.SettingsTheme
import app.trosic.core.lyrics.LyricsHit
import app.trosic.core.lyrics.LyricsLine
import app.trosic.core.lyrics.LyricsLookup
import app.trosic.core.lyrics.LyricsPreferences
import app.trosic.core.lyrics.LyricsProvider
import app.trosic.core.lyrics.LyricsQuery
import app.trosic.core.lyrics.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AmllLyricsScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dedicatedLyricsScreenShowsTrackAndNoLyricsState() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Night Drive", subtitle = "The Comets")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = PreviewSettings(),
                    onPreview = {},
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("Night Drive").fetchSemanticsNode()
        compose.onNodeWithText("No lyrics found").fetchSemanticsNode()
    }

    @Test
    fun extendedGradientStyleAndPaletteCanBeSelected() {
        val preview = mutableStateOf(PreviewSettings())
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Gradient track", subtitle = "Trosic")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = preview.value,
                    onPreview = { preview.value = it },
                    onBack = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Lyrics & Background Settings").performClick()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithTag("gradient-style-list").performScrollToNode(hasText("Linear"))
        compose.onNodeWithText("Linear").performClick()
        compose.runOnIdle {
            assertEquals(app.trosic.ui.amll.model.BackgroundRendererMode.LINEAR, preview.value.lyricsVisual.rendererMode)
        }
        compose.onNodeWithTag("palette-category-list").performScrollToNode(hasText("Trosic"))
        compose.onNodeWithContentDescription("Palette category Trosic").performClick()
        compose.onNodeWithTag("palette-preset-list").performScrollToNode(hasText("Trosic Midnight"))
        compose.onNodeWithText("Trosic Midnight").performClick()
        compose.runOnIdle { assertEquals("trosic_midnight", preview.value.lyricsVisual.selectedPalettePresetId) }
    }

    @Test
    fun settingsControlChangesBackdropSelection() {
        val preview = mutableStateOf(PreviewSettings())
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(nowPlaying = NowPlaying(title = "Real track", subtitle = "Real artist")),
                    actions = null,
                    lookup = null,
                    preferences = LyricsPreferences(),
                    preview = preview.value,
                    onPreview = { preview.value = it },
                    onBack = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Lyrics & Background Settings").performClick()
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithText("Mesh").performClick()
        compose.runOnIdle {
            assertEquals(app.trosic.ui.amll.model.BackgroundRendererMode.MESH, preview.value.lyricsVisual.rendererMode)
        }
    }

    @Test
    fun settingsButtonStaysAboveLiveLyricsAndOpensAppearanceSheet() {
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                AmllLyricsScreen(
                    snapshot = PlayerSnapshot(
                        nowPlaying = NowPlaying(trackId = "yellow", title = "Yellow", subtitle = "Coldplay"),
                        positionMs = 45_000L,
                        durationMs = 180_000L,
                    ),
                    actions = null,
                    lookup = lyricsLookup(),
                    preferences = LyricsPreferences(),
                    preview = PreviewSettings(),
                    onPreview = {},
                    onBack = {},
                )
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("LIVE LINE UNDER HEADER").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Lyrics & Background Settings").performClick()
        compose.onNodeWithText("PALETTE COLLECTION").fetchSemanticsNode()
    }

    @Test
    fun topHandleClosesLyricsOnTapAndDownwardDrag() {
        val closed = mutableStateOf(false)
        compose.setContent {
            TrosicTheme(theme = SettingsTheme.DARK) {
                if (closed.value) {
                    Text("Lyrics closed")
                } else {
                    AmllLyricsScreen(
                        snapshot = PlayerSnapshot(
                            nowPlaying = NowPlaying(trackId = "yellow", title = "Yellow", subtitle = "Coldplay"),
                            positionMs = 45_000L,
                            durationMs = 180_000L,
                        ),
                        actions = null,
                        lookup = lyricsLookup(),
                        preferences = LyricsPreferences(),
                        preview = PreviewSettings(),
                        onPreview = {},
                        onBack = { closed.value = true },
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Close full-page lyrics").performClick()
        compose.onNodeWithText("Lyrics closed").fetchSemanticsNode()

        compose.runOnIdle { closed.value = false }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close full-page lyrics").performTouchInput {
            swipe(
                start = Offset(width / 2f, height / 2f),
                end = Offset(width / 2f, height.toFloat() + 128f),
            )
        }
        compose.onNodeWithText("Lyrics closed").fetchSemanticsNode()
    }
}

private fun lyricsLookup() = LyricsLookup(
    providers = listOf(
        object : LyricsProvider {
            override val name = "lrc.red"
            override val trust = 100

            override suspend fun search(query: LyricsQuery): List<LyricsHit> {
                val lines = (0 until 8).map { index ->
                    val start = index * 22_500L
                    val end = (index + 1) * 22_500L
                    val text = if (index == 2) "LIVE LINE UNDER HEADER" else "Earlier lyric line $index"
                    LyricsLine(
                        startMs = start,
                        text = text,
                        endMs = end,
                        words = listOf(LyricsWord(startMs = start, endMs = end, text = text)),
                    )
                }
                return listOf(
                    LyricsHit(
                        source = name,
                        trust = trust,
                        title = query.title,
                        artist = query.artist,
                        durationMs = query.durationMs,
                        lines = lines,
                    ),
                )
            }
        },
    ),
)
