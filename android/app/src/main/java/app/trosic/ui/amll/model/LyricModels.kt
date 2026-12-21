package app.trosic.ui.amll.model

/** Lyric word timings shaped for the AMLL karaoke renderer. */
data class LyricWord(
    val startTime: Long,
    val endTime: Long,
    val word: String,
    val romanWord: String? = null,
)

data class LyricLine(
    val words: List<LyricWord>,
    val translatedLyric: String = "",
    val romanLyric: String = "",
    val startTime: Long,
    val endTime: Long,
    val isBG: Boolean = false,
    val isDuet: Boolean = false,
) {
    val fullText: String get() = words.joinToString(separator = "") { it.word }
}

data class LyricGroup(
    val index: Int,
    val mainLine: LyricLine,
    val bgLine: LyricLine? = null,
) {
    val isBgFirst: Boolean
        get() {
            val bg = bgLine ?: return false
            val bgStart = bg.words.firstOrNull()?.startTime ?: bg.startTime
            val mainStart = mainLine.words.firstOrNull()?.startTime ?: mainLine.startTime
            return bgStart < mainStart
        }

    val startTime: Long
        get() = bgLine?.let { minOf(mainLine.startTime, it.startTime) } ?: mainLine.startTime

    val endTime: Long
        get() = bgLine?.let { maxOf(mainLine.endTime, it.endTime) } ?: mainLine.endTime
}

enum class BackgroundRendererMode(val label: String, val subtitle: String) {
    ISOLATION("Isolation", "OkLab 4-corner fluid warp"),
    TITANIUM("Titanium", "Metallic sand & light crest"),
    MESH("Mesh", "Organic swirling vignette"),
}

data class PaletteColors(val c0: Int, val c1: Int, val c2: Int, val c3: Int) {
    fun toIntList(): List<Int> = listOf(c0, c1, c2, c3)
}

data class LyricSettings(
    val rendererMode: BackgroundRendererMode = BackgroundRendererMode.ISOLATION,
    val useCustomPalette: Boolean = false,
    val selectedPalettePresetId: String = "album",
    val enableLightWave: Boolean = false,
    val enableDithering: Boolean = true,
    val titaniumGrain: Float = 0.70f,
    val titaniumSparkle: Float = 0.75f,
    val titaniumSheen: Float = 0.50f,
    val titaniumMetalness: Float = 0.35f,
    val flowSpeed: Float = 1.0f,
    val enableBlur: Boolean = true,
    val enableScale: Boolean = true,
    val enableSpring: Boolean = true,
    val showTranslation: Boolean = true,
    val showRomanization: Boolean = true,
    val hidePassedLines: Boolean = false,
    val alwaysPostpositionBg: Boolean = false,
    val wordFadeWidth: Float = 0.5f,
    val alignPosition: Float = 0.35f,
    val fontSizeSp: Float = 32f,
)
