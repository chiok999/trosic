package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.trosic.ui.amll.model.BackgroundRendererMode
import app.trosic.ui.amll.model.LyricSettings
import app.trosic.ui.amll.model.PaletteColors
import java.util.Locale

/** AMLL-style segmented appearance sheet, with real Trosic palette and persisted settings. */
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
    LaunchedEffect(sheetState) { sheetState.show() }
    var selectedTab by remember { mutableIntStateOf(0) }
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
            Modifier.fillMaxWidth().heightIn(max = 600.dp).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(Color(0xFF222228)).padding(4.dp),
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
private fun BackgroundTab(settings: LyricSettings, palette: PaletteColors, update: (LyricSettings) -> Unit) {
    SheetSectionLabel("AMLL SHADER RENDERER")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BackgroundRendererMode.entries.forEach { mode ->
            val selected = settings.rendererMode == mode
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(Radius.control))
                    .background(if (selected) Color(0xFF31313D) else Color(0xFF1A1A20))
                    .border(1.dp, if (selected) Color(0x55FFFFFF) else Color(0x223B3B44), RoundedCornerShape(Radius.control))
                    .clickable { update(settings.copy(rendererMode = mode)) }.padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(mode.label, color = Color.White, style = TrosicType.lyricsModeLabel)
            }
        }
    }
    Text(settings.rendererMode.subtitle, color = Color(0xFF96969F), style = TrosicType.settingSub)
    HorizontalDivider(color = Color(0x223B3B44))
    SheetSectionLabel("ALBUM-ART PALETTE")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        palette.toIntList().forEachIndexed { index, color ->
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(Radius.palette)).background(Color(0xFF1A1A20))
                    .border(1.dp, Color(0x223B3B44), RoundedCornerShape(Radius.palette)).padding(horizontal = Spacing.step5, vertical = Spacing.step7),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(10.dp).background(Color(color), CircleShape).border(.5.dp, Color(0x44FFFFFF), CircleShape))
                Spacer(Modifier.width(4.dp))
                Text("C${index + 1}", color = Color.White.copy(alpha = .78f), style = TrosicType.fullTime)
            }
        }
    }
    HorizontalDivider(color = Color(0x223B3B44))
    ToggleSetting("Use Track Artwork Palette", "Drive the animated shaders from this cover", settings.useCustomPalette) {
        update(settings.copy(useCustomPalette = it))
    }
    SliderSetting("Flow Speed", "${String.format(Locale.US, "%.2f", settings.flowSpeed)}x", settings.flowSpeed, .2f..2.5f) {
        update(settings.copy(flowSpeed = it))
    }
    ToggleSetting("Screen-Space Dithering", "Interleaved gradient noise removes banding", settings.enableDithering) {
        update(settings.copy(enableDithering = it))
    }
    if (settings.rendererMode == BackgroundRendererMode.ISOLATION) {
        ToggleSetting("Light Wave Modulation", "Subtle OkLab lightness wave ripple", settings.enableLightWave) {
            update(settings.copy(enableLightWave = it))
        }
    }
    if (settings.rendererMode == BackgroundRendererMode.TITANIUM) {
        SliderSetting("Sand Grain", "${(settings.titaniumGrain * 100).toInt()}%", settings.titaniumGrain, 0f..1f) {
            update(settings.copy(titaniumGrain = it))
        }
        SliderSetting("Sparkle Glint", "${(settings.titaniumSparkle * 100).toInt()}%", settings.titaniumSparkle, 0f..1f) {
            update(settings.copy(titaniumSparkle = it))
        }
        SliderSetting("Sheen", "${(settings.titaniumSheen * 100).toInt()}%", settings.titaniumSheen, 0f..1f) {
            update(settings.copy(titaniumSheen = it))
        }
        SliderSetting("Metalness", "${(settings.titaniumMetalness * 100).toInt()}%", settings.titaniumMetalness, 0f..1f) {
            update(settings.copy(titaniumMetalness = it))
        }
    }
}

@Composable
private fun LyricsTab(settings: LyricSettings, update: (LyricSettings) -> Unit) {
    SheetSectionLabel("LYRIC DISPLAY")
    ToggleSetting("Show Translation", "Display the translated lyric line", settings.showTranslation) {
        update(settings.copy(showTranslation = it))
    }
    ToggleSetting("Show Romanization", "Display phonetic reading below translation", settings.showRomanization) {
        update(settings.copy(showRomanization = it))
    }
    ToggleSetting("Hide Passed Lines", "Fade completed lines during playback", settings.hidePassedLines) {
        update(settings.copy(hidePassedLines = it))
    }
    ToggleSetting("Postposition Background Vocals", "Place backing vocals below the main line", settings.alwaysPostpositionBg) {
        update(settings.copy(alwaysPostpositionBg = it))
    }
}

@Composable
private fun TypographyTab(settings: LyricSettings, update: (LyricSettings) -> Unit) {
    SliderSetting("Lyric Font Size", "${settings.fontSizeSp.toInt()}sp", settings.fontSizeSp, 22f..40f) {
        update(settings.copy(fontSizeSp = it))
    }
    SliderSetting("Word Fade Width", "${String.format(Locale.US, "%.2f", settings.wordFadeWidth)} em", settings.wordFadeWidth, .1f..1.4f) {
        update(settings.copy(wordFadeWidth = it))
    }
    SliderSetting("Vertical Align Position", "${(settings.alignPosition * 100).toInt()}%", settings.alignPosition, .20f..0.55f) {
        update(settings.copy(alignPosition = it))
    }
    HorizontalDivider(color = Color(0x223B3B44))
    ToggleSetting("Depth-of-Field Blur", "Gradually blur lines away from the focal line", settings.enableBlur) {
        update(settings.copy(enableBlur = it))
    }
    ToggleSetting("Inactive Line Scale", "Scale resting lines to 97%", settings.enableScale) {
        update(settings.copy(enableScale = it))
    }
    ToggleSetting("Spring Scroll Physics", "Damped spring follows the playback position", settings.enableSpring) {
        update(settings.copy(enableSpring = it))
    }
}

@Composable
private fun SheetSectionLabel(text: String) {
    Text(text, color = Color(0xFF96969F), style = TrosicType.fullLabel.copy(letterSpacing = .8.sp))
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
private fun SliderSetting(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val sliderState = rememberSliderState(value = value, trackRange = range)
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
