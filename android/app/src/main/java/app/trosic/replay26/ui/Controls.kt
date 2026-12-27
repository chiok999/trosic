package app.trosic.replay26.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.trosic.replay26.player.PlayerClock
import app.trosic.replay26.scenes.Timeline
import kotlin.math.cos
import kotlin.math.sin

private val Paper = Color(0xFFFFFDF7)
private val Ink = Color(0xFF0E0D14)

/** Wide 48 dp target; TalkBack custom actions expose every scene without tiny hit areas. */
@Composable
fun SceneProgress(clock: PlayerClock, modifier: Modifier = Modifier) {
    val selected = clock.sceneIndex
    val actions = Timeline.SCENES.mapIndexed { index, scene ->
        CustomAccessibilityAction("Jump to scene ${index + 1}: ${scene.title}") {
            clock.jumpTo(index)
            true
        }
    }
    Box(
        modifier.fillMaxWidth().height(48.dp)
            .pointerInput(clock) {
                detectTapGestures { point ->
                    val index = (point.x / size.width * Timeline.SCENES.size).toInt()
                        .coerceIn(Timeline.SCENES.indices)
                    clock.jumpTo(index)
                }
            }
            .semantics {
                role = Role.Button
                contentDescription = "Replay progress, scene ${selected + 1} of ${Timeline.SCENES.size}: ${Timeline.SCENES[selected].title}"
                stateDescription = "${(clock.progressOf(selected) * 100).toInt()} percent"
                onClick(label = "Jump to current scene") { clock.jumpTo(selected); true }
                customActions = actions
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val count = Timeline.SCENES.size
            val gap = 3.dp.toPx()
            val width = (size.width - gap * (count - 1)) / count
            val bar = 3.dp.toPx()
            val radius = CornerRadius(bar / 2)
            val y = (size.height - bar) / 2
            Timeline.SCENES.indices.forEach { index ->
                val x = index * (width + gap)
                drawRoundRect(Color.White.copy(alpha = .28f), Offset(x, y), Size(width, bar), radius)
                drawRoundRect(Color.White, Offset(x, y), Size(width * clock.progressOf(index), bar), radius)
            }
        }
    }
}

@Composable
fun GearButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Settings" },
    ) {
        val radius = 7.dp.toPx()
        val stroke = 2.5.dp.toPx()
        drawCircle(Paper, radius, style = Stroke(stroke))
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(Paper, center + dir * radius, center + dir * (radius + 3.5.dp.toPx()), stroke)
        }
    }
}

@Composable
fun PillButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Paper)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, Modifier.weight(1f), style = TextStyle(color = Paper, fontSize = 17.sp))
        BasicText(
            if (checked) "On" else "Off",
            style = TextStyle(color = if (checked) Color(0xFFFFE14D) else Color(0xFFB9B7C4), fontSize = 17.sp,
                fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
fun SettingsPanel(settings: Settings, onClose: () -> Unit) {
    Box(
        // A plain gesture, not clickable(): that would merge the whole panel into one button for TalkBack.
        Modifier.fillMaxSize().background(Color(0xB3000000)).pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(32.dp)
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Ink)
                .pointerInput(Unit) { detectTapGestures {} }   // taps inside must not close the panel
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText("Settings", style = TextStyle(color = Paper, fontSize = 22.sp, fontWeight = FontWeight.Bold))
            Toggle("Reduce motion", settings.reduceMotion) { settings.reduceMotion = it }
            Toggle("Haptics", settings.haptics) { settings.haptics = it }
            Toggle("Sound", settings.sound) { settings.sound = it }
            PillButton("Done", onClose, Modifier.align(Alignment.End))
        }
    }
}
