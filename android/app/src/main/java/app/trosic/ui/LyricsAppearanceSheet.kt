package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.trosic.ui.amll.graphics.PaletteGenerator
import app.trosic.ui.amll.model.BackgroundRendererMode
import app.trosic.ui.amll.model.CustomPalettes
import app.trosic.ui.amll.model.LyricSettings
import app.trosic.ui.amll.model.PaletteCategory
import app.trosic.ui.amll.model.PaletteColors
import app.trosic.ui.amll.model.PaletteLibrary
import java.util.Locale

/** Rebuilt appearance sheet: the gradient library and editor replace the three-style prototype. */
@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsAppearanceSheet(
    settings: LyricSettings,
    palette: PaletteColors,
    onSettingsChange: (LyricSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(1) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xF2151519),
        contentColor = Color.White,
        dragHandle = {
            Box(
                Modifier.padding(top = 12.dp, bottom = 10.dp).width(44.dp).height(4.dp)
                    .clip(RoundedCornerShape(Radius.handle)).background(Color(0x2DFFFFFF)),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 680.dp).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control))
                    .background(Color(0xFF222228)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("Lyrics", "Background", "Typography").forEachIndexed { index, label ->
                    val active = selectedTab == index
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(Radius.small))
                            .background(if (active) Color(0xFF34343E) else Color.Transparent)
                            .clickable { selectedTab = index }.padding(vertical = Spacing.step9),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = listOf("♫", "◉", "Aa")[index],
                            color = if (active) Color.White else Color(0xFF96969F),
                            style = TrosicType.lyricsModeLabel,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = if (active) Color.White else Color(0xFF96969F), style = TrosicType.lyricsModeLabel)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (selectedTab) {
                    0 -> LyricsTab(settings, onSettingsChange)
                    1 -> BackgroundTab(settings, palette, onSettingsChange)
                    else -> TypographyTab(settings, onSettingsChange)
                }
            }
        }
    }
}

@Composable
private fun BackgroundTab(settings: LyricSettings, activePalette: PaletteColors, update: (LyricSettings) -> Unit) {
    val currentPreset = PaletteLibrary.resolve(settings.selectedPalettePresetId, settings.customPalettes)
        ?: PaletteLibrary.find(PaletteLibrary.ALBUM_ID)!!
    var selectedCategory by remember { mutableStateOf(currentPreset.category) }
    var editingCorner by remember { mutableIntStateOf(-1) }
    var cornerHex by remember { mutableStateOf("") }
    var draftName by remember { mutableStateOf("") }
    LaunchedEffect(settings.selectedPalettePresetId) { selectedCategory = currentPreset.category }

    SheetSectionLabel("GRADIENT STYLE", "${BackgroundRendererMode.entries.size} styles")
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().testTag("gradient-style-list"),
    ) {
        items(BackgroundRendererMode.entries, key = { it.name }) { mode ->
            val selected = settings.rendererMode == mode
            Column(
                Modifier.width(104.dp).clip(RoundedCornerShape(Radius.control))
                    .background(if (selected) Color(0xFF31313D) else Color(0xFF1A1A20))
                    .border(1.dp, if (selected) Color(0xFF8B78E8) else Color(0x223B3B44), RoundedCornerShape(Radius.control))
                    .clickable(role = Role.RadioButton) { update(settings.copy(rendererMode = mode)) }
                    .semantics { this.selected = selected }
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PalettePreview(
                    colors = activePalette,
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(mode.label, color = Color.White, style = TrosicType.lyricsModeLabel, maxLines = 1)
            }
        }
    }
    Text(settings.rendererMode.subtitle, color = Color(0xFF96969F), style = TrosicType.settingSub)
    HorizontalDivider(color = Color(0x223B3B44))

    SheetSectionLabel("PALETTE COLLECTION", currentPreset.name)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("palette-category-list"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        (PaletteLibrary.categories + PaletteCategory.CUSTOM).distinct().forEach { category ->
            val selected = selectedCategory == category
            Text(
                category.label,
                modifier = Modifier.clip(RoundedCornerShape(Radius.full))
                    .background(if (selected) Color(0xFF6E55D8) else Color(0xFF222228))
                    .clickable { selectedCategory = category }
                    .semantics {
                        contentDescription = "Palette category ${category.label}"
                        this.selected = selected
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                color = Color.White,
                style = TrosicType.lyricsModeLabel,
                maxLines = 1,
            )
        }
    }
    val presets = if (selectedCategory == PaletteCategory.CUSTOM) {
        settings.customPalettes
    } else {
        PaletteLibrary.inCategory(selectedCategory)
    }
    if (presets.isEmpty()) {
        Text("No saved gradients yet. Make one below.", color = Color(0xFF96969F), style = TrosicType.settingSub)
    } else {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("palette-preset-list"),
        ) {
            items(presets, key = { it.id }) { preset ->
                val selected = settings.selectedPalettePresetId == preset.id
                Column(
                    Modifier.width(112.dp).clip(RoundedCornerShape(Radius.control))
                        .background(if (selected) Color(0xFF31313D) else Color(0xFF1A1A20))
                        .border(1.dp, if (selected) Color(0xFF8B78E8) else Color(0x223B3B44), RoundedCornerShape(Radius.control))
                        .clickable(role = Role.RadioButton) {
                            update(settings.copy(selectedPalettePresetId = preset.id))
                        }
                        .semantics { this.selected = selected }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    PalettePreview(
                        colors = if (preset.id == PaletteLibrary.ALBUM_ID) activePalette else preset.colors,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(preset.name, color = Color.White, style = TrosicType.settingTitle, maxLines = 1)
                }
            }
        }
    }

    HorizontalDivider(color = Color(0x223B3B44))
    SheetSectionLabel("ACTIVE PALETTE")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        activePalette.toIntList().forEachIndexed { index, color ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(Radius.palette)).background(Color(0xFF1A1A20))
                    .padding(Spacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(Radius.palette)).background(Color(color)))
                Spacer(Modifier.height(4.dp))
                Text("C${index + 1}", color = Color.White.copy(alpha = .78f), style = TrosicType.fullTime)
            }
        }
    }
    GradientSlider("Brightness", "${(settings.paletteBrightness * 100).toInt()}%", settings.paletteBrightness, .35f..1.5f) {
        update(settings.copy(paletteBrightness = it))
    }
    GradientSlider("Saturation", "${(settings.paletteSaturation * 100).toInt()}%", settings.paletteSaturation, 0f..1.8f) {
        update(settings.copy(paletteSaturation = it))
    }
    GradientSlider("Flow speed", "${String.format(Locale.US, "%.2f", settings.flowSpeed)}×", settings.flowSpeed, .1f..3f) {
        update(settings.copy(flowSpeed = it))
    }
    ToggleSetting("Screen-space dithering", "Reduces visible colour banding", settings.enableDithering) {
        update(settings.copy(enableDithering = it))
    }
    if (settings.rendererMode == BackgroundRendererMode.ISOLATION) {
        ToggleSetting("Light wave modulation", "Subtle lightness ripple in the gradient", settings.enableLightWave) {
            update(settings.copy(enableLightWave = it))
        }
    }
    if (settings.rendererMode == BackgroundRendererMode.TITANIUM) {
        GradientSlider("Sand grain", "${(settings.titaniumGrain * 100).toInt()}%", settings.titaniumGrain, 0f..1f) {
            update(settings.copy(titaniumGrain = it))
        }
        GradientSlider("Sparkle", "${(settings.titaniumSparkle * 100).toInt()}%", settings.titaniumSparkle, 0f..1f) {
            update(settings.copy(titaniumSparkle = it))
        }
        GradientSlider("Sheen", "${(settings.titaniumSheen * 100).toInt()}%", settings.titaniumSheen, 0f..1f) {
            update(settings.copy(titaniumSheen = it))
        }
        GradientSlider("Metalness", "${(settings.titaniumMetalness * 100).toInt()}%", settings.titaniumMetalness, 0f..1f) {
            update(settings.copy(titaniumMetalness = it))
        }
    }

    HorizontalDivider(color = Color(0x223B3B44))
    SheetSectionLabel("MAKE YOUR OWN")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            modifier = Modifier.weight(1f),
            onClick = {
                val generated = PaletteGenerator.generate()
                draftName = generated.name
                update(CustomPalettes.putDraft(settings, generated.name, generated.colors))
                selectedCategory = PaletteCategory.CUSTOM
            },
        ) { Text("Surprise me") }
        Button(
            modifier = Modifier.weight(1f),
            onClick = {
                val draft = CustomPalettes.putDraft(settings, "${currentPreset.name} Edit", currentPreset.colors)
                draftName = "${currentPreset.name} Edit"
                update(draft)
                selectedCategory = PaletteCategory.CUSTOM
            },
        ) { Text("Edit palette") }
    }
    val draft = CustomPalettes.draftOf(settings)
    if (draft != null && settings.selectedPalettePresetId == PaletteLibrary.DRAFT_ID) {
        TextField(
            value = draftName.ifBlank { draft.name },
            onValueChange = { name ->
                draftName = name.take(32)
                val renamed = settings.copy(customPalettes = settings.customPalettes.map {
                    if (it.id == PaletteLibrary.DRAFT_ID) it.copy(name = draftName) else it
                })
                update(renamed)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Gradient name") },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF1A1A20),
                unfocusedContainerColor = Color(0xFF1A1A20),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            draft.colors.toIntList().forEachIndexed { index, color ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(Radius.control))
                        .background(Color(0xFF1A1A20)).clickable {
                            editingCorner = index
                            cornerHex = "%06X".format(Locale.US, color and 0x00FFFFFF)
                        }.padding(Spacing.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(Radius.palette)).background(Color(color)))
                    Text("C${index + 1}", color = Color.White, style = TrosicType.fullTime)
                    Text("Edit", color = Color(0xFFBDB0FF), style = TrosicType.fullTime)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                modifier = Modifier.weight(1f),
                enabled = draft.name.isNotBlank(),
                onClick = { update(CustomPalettes.saveDraft(settings, System.currentTimeMillis())) },
            ) { Text("Save gradient") }
            TextButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    update(CustomPalettes.delete(settings, PaletteLibrary.DRAFT_ID))
                    selectedCategory = currentPreset.category
                },
            ) { Text("Discard") }
        }
    } else if (PaletteLibrary.isCustomId(currentPreset.id)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                modifier = Modifier.weight(1f),
                onClick = { update(CustomPalettes.delete(settings, currentPreset.id)) },
            ) { Text("Delete gradient") }
        }
    }

    if (editingCorner >= 0) {
        AlertDialog(
            onDismissRequest = { editingCorner = -1 },
            containerColor = Color(0xFF222228),
            title = { Text("Edit colour ${editingCorner + 1}", color = Color.White) },
            text = {
                TextField(
                    value = cornerHex,
                    onValueChange = { value -> cornerHex = value.filter { it.digitToIntOrNull(16) != null }.take(6).uppercase(Locale.US) },
                    singleLine = true,
                    label = { Text("Hex RGB") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF1A1A20),
                        unfocusedContainerColor = Color(0xFF1A1A20),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = cornerHex.length == 6,
                    onClick = {
                        val rgb = cornerHex.toIntOrNull(16) ?: 0
                        val updatedColors = draft?.colors?.withCorner(editingCorner, 0xFF000000.toInt() or rgb)
                        if (draft != null && updatedColors != null) {
                            update(CustomPalettes.updateColors(settings, draft.id, updatedColors))
                        }
                        editingCorner = -1
                    },
                ) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { editingCorner = -1 }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PalettePreview(colors: PaletteColors, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(Radius.palette)).background(
            Brush.linearGradient(listOf(Color(colors.c0), Color(colors.c1), Color(colors.c3), Color(colors.c2))),
        ),
    )
}

@Composable
private fun LyricsTab(settings: LyricSettings, update: (LyricSettings) -> Unit) {
    SheetSectionLabel("LYRIC DISPLAY")
    ToggleSetting("Show translation", "Display the translated lyric line", settings.showTranslation) {
        update(settings.copy(showTranslation = it))
    }
    ToggleSetting("Show romanization", "Display phonetic reading below translation", settings.showRomanization) {
        update(settings.copy(showRomanization = it))
    }
    ToggleSetting("Hide passed lines", "Fade completed lines during playback", settings.hidePassedLines) {
        update(settings.copy(hidePassedLines = it))
    }
    ToggleSetting("Postposition background vocals", "Place backing vocals below the main line", settings.alwaysPostpositionBg) {
        update(settings.copy(alwaysPostpositionBg = it))
    }
}

@Composable
private fun TypographyTab(settings: LyricSettings, update: (LyricSettings) -> Unit) {
    GradientSlider("Lyric font size", "${settings.fontSizeSp.toInt()}sp", settings.fontSizeSp, 22f..40f) {
        update(settings.copy(fontSizeSp = it))
    }
    GradientSlider("Word fade width", "${String.format(Locale.US, "%.2f", settings.wordFadeWidth)} em", settings.wordFadeWidth, .1f..1.4f) {
        update(settings.copy(wordFadeWidth = it))
    }
    GradientSlider("Vertical alignment", "${(settings.alignPosition * 100).toInt()}%", settings.alignPosition, .20f..0.55f) {
        update(settings.copy(alignPosition = it))
    }
    HorizontalDivider(color = Color(0x223B3B44))
    ToggleSetting("Depth-of-field blur", "Gradually blur lines away from the focal line", settings.enableBlur) {
        update(settings.copy(enableBlur = it))
    }
    ToggleSetting("Inactive line scale", "Scale resting lines to 97%", settings.enableScale) {
        update(settings.copy(enableScale = it))
    }
    ToggleSetting("Spring scroll physics", "Damped spring follows the playback position", settings.enableSpring) {
        update(settings.copy(enableSpring = it))
    }
}

@Composable
private fun SheetSectionLabel(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Color(0xFF96969F), style = TrosicType.fullLabel.copy(letterSpacing = .8.sp))
        if (trailing != null) Text(trailing, color = Color(0xFF96969F), style = TrosicType.fullTime, maxLines = 1)
    }
}

@Composable
private fun ToggleSetting(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(Color(0xFF1A1A20))
            .padding(start = 14.dp, end = 8.dp, top = Spacing.step9, bottom = Spacing.step9),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.step3)) {
            Text(title, color = Color.White, style = TrosicType.settingTitle)
            Text(subtitle, color = Color(0xFF96969F), style = TrosicType.settingSub)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF6E55D8),
                uncheckedThumbColor = Color(0xFFB4B4BC),
                uncheckedTrackColor = Color(0xFF32323A),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun GradientSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val sliderState = androidx.compose.material3.rememberSliderState(value = value, trackRange = range)
    LaunchedEffect(value) { sliderState.value = value.coerceIn(range.start, range.endInclusive) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(Color(0xFF1A1A20))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = Color.White, style = TrosicType.settingTitle)
            Text(valueText, color = Color(0xFF96969F), style = TrosicType.lyricsModeLabel)
        }
        Slider(
            state = sliderState,
            onValueChange = {
                sliderState.value = it
                onValueChange(it)
            },
            onValueChangeFinished = { onValueChange(sliderState.value) },
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color(0x33FFFFFF),
            ),
        )
    }
}
