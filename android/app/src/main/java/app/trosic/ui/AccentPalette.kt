package app.trosic.ui

import androidx.compose.ui.graphics.Color

/** One user-selectable accent, validated against both its page and its button ink. */
internal data class AccentPalette(
    val id: String,
    val label: String,
    val brand: Color,
    val onBrand: Color,
    val brandWash: Color,
    val selectedFilter: Color,
    val onSelectedFilter: Color,
)

private data class AccentChoice(val id: String, val label: String, val color: Color)

private val DarkAccents = listOf(
    AccentChoice("violet", "Violet", Color(0xFFA238FF)),
    AccentChoice("blue", "Blue", Color(0xFF3F6BE0)),
    AccentChoice("coral", "Coral", Color(0xFFE0483B)),
    AccentChoice("gold", "Gold", Color(0xFFF2A93B)),
    AccentChoice("green", "Green", Color(0xFF2FA05A)),
    AccentChoice("teal", "Teal", Color(0xFF1E9A94)),
    AccentChoice("sky", "Sky", Color(0xFF3F9BE0)),
)

private val LightAccents = listOf(
    AccentChoice("violet", "Violet", Color(0xFF7B2FE6)),
    AccentChoice("magenta", "Magenta", Color(0xFFA82C97)),
    AccentChoice("berry", "Berry", Color(0xFFB82B59)),
    AccentChoice("coral", "Coral", Color(0xFFC0392B)),
    AccentChoice("green", "Green", Color(0xFF1F8149)),
    AccentChoice("teal", "Teal", Color(0xFF117E7A)),
    AccentChoice("blue", "Blue", Color(0xFF2A55C8)),
)

/** The seven swatches available for the currently active appearance. */
internal fun accentChoices(dark: Boolean): List<AccentPalette> =
    (if (dark) DarkAccents else LightAccents).map { accentPalette(it.id, dark) }

/**
 * Purely derives the accent roles for one appearance. The candidate sets are chosen so that the
 * accent remains at least 3:1 against the page and white button ink remains at least 4.5:1.
 */
internal fun accentPalette(id: String, dark: Boolean): AccentPalette {
    val choices = if (dark) DarkAccents else LightAccents
    val choice = choices.firstOrNull { it.id == id } ?: choices.first()
    val page = if (dark) Color(0xFF0E0D12) else Color(0xFFF5F5F8)
    val white = Color.White
    val darkInk = Color(0xFF17151E)
    val ink = if (contrastRatio(choice.color, white) >= 4.5) white else darkInk
    val selected = blend(choice.color, white, .67f)
    val selectedInk = if (contrastRatio(selected, Color(0xFF17151E)) >= 4.5) {
        Color(0xFF17151E)
    } else {
        Color.White
    }
    require(contrastRatio(choice.color, page) >= 3.0) { "${choice.id} accent lacks page contrast" }
    require(contrastRatio(choice.color, ink) >= 4.5) { "${choice.id} accent lacks ink contrast" }
    return AccentPalette(
        id = choice.id,
        label = choice.label,
        brand = choice.color,
        onBrand = ink,
        brandWash = choice.color.copy(alpha = 0.10f),
        selectedFilter = selected,
        onSelectedFilter = selectedInk,
    )
}

private fun blend(foreground: Color, background: Color, amount: Float) = Color(
    red = foreground.red * (1f - amount) + background.red * amount,
    green = foreground.green * (1f - amount) + background.green * amount,
    blue = foreground.blue * (1f - amount) + background.blue * amount,
    alpha = 1f,
)

private fun contrastRatio(first: Color, second: Color): Double {
    fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val c = value.toDouble()
            return if (c <= .04045) c / 12.92 else Math.pow((c + .055) / 1.055, 2.4)
        }
        return .2126 * channel(color.red) + .7152 * channel(color.green) + .0722 * channel(color.blue)
    }
    val a = luminance(first)
    val b = luminance(second)
    return (maxOf(a, b) + .05) / (minOf(a, b) + .05)
}
