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
    /**
     * Whether the last word's end is a provider stamp rather than a value the
     * adapter filled in — the next word's start, the line's end, or the next
     * line's stamp. Meaningful only when there is more than one word.
     */
    val lastWordEndIsMeasured: Boolean = false,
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
    LINEAR("Linear", "Four-stop gradient on a swaying axis"),
    HALO("Halo", "Radial glow around a drifting core"),
    PRISM("Prism", "Soft conic colour sweep"),
    AURORA("Aurora", "Northern-light curtains over a deep sky"),
    SILK("Silk", "Folded satin ribbons with a gentle sheen"),
    LIQUID("Liquid", "Marbled, domain-warped colour flow"),
    ORBS("Orbs", "Soft bokeh discs drifting upward"),
    NEBULA("Nebula", "Deep-space clouds with faint stars"),
    TIDES("Tides", "Layered soft-edged wave bands"),
}

data class PaletteColors(val c0: Int, val c1: Int, val c2: Int, val c3: Int) {
    fun toIntList(): List<Int> = listOf(c0, c1, c2, c3)

    fun withCorner(index: Int, argb: Int): PaletteColors = when (index) {
        0 -> copy(c0 = argb)
        1 -> copy(c1 = argb)
        2 -> copy(c2 = argb)
        else -> copy(c3 = argb)
    }
}

enum class PaletteCategory(val label: String) {
    ESSENTIALS("Essentials"), TROSIC("Trosic"), NIGHT("Night"), SUNSET("Sunset"),
    OCEAN("Ocean"), FOREST("Forest"), NEON("Neon"), AURORA("Aurora"), JEWEL("Jewel"),
    EARTH("Earth"), SKY("Sky"), GENRE("Genres"), DEV("Dev Themes"), PASTEL("Pastel"),
    LIGHT("Light"), MONO("Mono"), CUSTOM("My Gradients"),
}

data class PalettePreset(
    val id: String,
    val name: String,
    val colors: PaletteColors,
    val category: PaletteCategory = PaletteCategory.ESSENTIALS,
)

data class LyricSettings(
    val rendererMode: BackgroundRendererMode = BackgroundRendererMode.ISOLATION,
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
    val paletteBrightness: Float = 1.0f,
    val paletteSaturation: Float = 1.0f,
    val customPalettes: List<PalettePreset> = emptyList(),
)
