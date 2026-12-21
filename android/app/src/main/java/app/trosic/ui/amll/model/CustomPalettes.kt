package app.trosic.ui.amll.model

/**
 * Pure edits on the user's own gradients inside [LyricSettings].
 *
 * There is at most one unsaved draft ([PaletteLibrary.DRAFT_ID]): "Generate" and "Edit" write
 * into it, so trying ideas never clutters the saved list. Saving gives the draft a permanent id.
 */
object CustomPalettes {

    fun draftOf(settings: LyricSettings): PalettePreset? =
        settings.customPalettes.firstOrNull { it.id == PaletteLibrary.DRAFT_ID }

    /** Replaces the draft with [colors] and makes it the active gradient. */
    fun putDraft(settings: LyricSettings, name: String, colors: PaletteColors): LyricSettings {
        val draft = PalettePreset(
            id = PaletteLibrary.DRAFT_ID,
            name = name,
            colors = colors,
            category = PaletteCategory.CUSTOM,
        )
        return settings.copy(
            customPalettes = listOf(draft) + settings.customPalettes.filterNot { it.id == PaletteLibrary.DRAFT_ID },
            selectedPalettePresetId = PaletteLibrary.DRAFT_ID,
        )
    }

    /** Turns the draft into a saved gradient (newest first, oldest dropped past the cap). */
    fun saveDraft(settings: LyricSettings, nowMs: Long): LyricSettings {
        val draft = draftOf(settings) ?: return settings
        val saved = draft.copy(id = PaletteLibrary.CUSTOM_ID_PREFIX + nowMs)
        val others = settings.customPalettes.filterNot { it.id == PaletteLibrary.DRAFT_ID || it.id == saved.id }
        return settings.copy(
            customPalettes = (listOf(saved) + others).take(PaletteLibrary.MAX_CUSTOM_PALETTES),
            selectedPalettePresetId = if (settings.selectedPalettePresetId == PaletteLibrary.DRAFT_ID) {
                saved.id
            } else {
                settings.selectedPalettePresetId
            },
        )
    }

    fun updateColors(settings: LyricSettings, id: String, colors: PaletteColors): LyricSettings =
        settings.copy(
            customPalettes = settings.customPalettes.map { if (it.id == id) it.copy(colors = colors) else it },
        )

    /** Removes a gradient; if it was active, the background returns to the album art palette. */
    fun delete(settings: LyricSettings, id: String): LyricSettings =
        settings.copy(
            customPalettes = settings.customPalettes.filterNot { it.id == id },
            selectedPalettePresetId = if (settings.selectedPalettePresetId == id) {
                PaletteLibrary.ALBUM_ID
            } else {
                settings.selectedPalettePresetId
            },
        )
}
