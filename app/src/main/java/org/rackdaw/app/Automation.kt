package org.rackdaw.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput

// Draw a knob's movement: one point per 16th. Song mode edits the timeline, 8 bars at a time.
@Composable
fun AutomationEditor(k: Int, m: Machine, close: () -> Unit) {
    val knobs = if (m.type == DRUMS || m.type == AUDIO) listOf(10, 11, 15, 16, 18, 19) else (0..11) + listOf(15, 16, 18, 19)
    var knob by remember { mutableIntStateOf(knobs.first()) }
    var menu by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    val song = Song.songMode
    val steps = if (song) 128 else m.lengths[m.pattern] * 16
    val first = knob * POINTS + if (song) SONG_AT + page * 128 else m.pattern * 128
    val c = Controls[knob]
    val color = accents(m.type).first
    fun label(i: Int) = when (i) { 15 -> "Effect 1 A"; 16 -> "Effect 1 B"; 18 -> "Effect 2 A"; 19 -> "Effect 2 B"; else -> Controls[i].name }
    fun set(step: Int, v: Float?) {
        val key = first + step
        if (v == null) m.auto.remove(key) else m.auto[key] = v
        NativeEngine.automate(k, key, v ?: Float.NaN)
    }
    FullScreen(close) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    PadButton(label(knob), false, color) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        for (i in knobs) DropdownMenuItem({ Text(label(i)) }, { knob = i; menu = false })
                    }
                }
                if (song) {
                    PadButton("<", false, color) { if (page > 0) page-- }
                    NeonText(" bars ${page * 8 + 1}-${page * 8 + 8} ", Color.White, 11)
                    PadButton(">", false, color) { if (page < 7) page++ }
                } else NeonText("  pattern ${m.pattern + 1}  ", Color.White, 11)
                PadButton("ERASE", false, color) { History.mark(); for (s in 0 until steps) set(s, null) }
                PadButton("CLOSE", false, Color.White) { close() }
            }
            Canvas(Modifier.fillMaxWidth().weight(1f).background(Color.Black).pointerInput(first, steps) {
                awaitEachGesture {
                    var change = awaitFirstDown()
                    History.mark()
                    var last = -1
                    var lastValue = 0f
                    while (true) {
                        val s = (change.position.x / size.width * steps).toInt().coerceIn(0, steps - 1)
                        val v = c.min + (1 - change.position.y / size.height).coerceIn(0f, 1f) * (c.max - c.min)
                        if (last < 0 || last == s) set(s, v)
                        else {  // fill the steps a fast stroke jumped over
                            val way = if (s > last) 1 else -1
                            var i = last
                            while (i != s) { i += way; set(i, lastValue + (v - lastValue) * (i - last) / (s - last)) }
                        }
                        last = s; lastValue = v
                        change.consume()
                        change = awaitPointerEvent().changes.firstOrNull { it.id == change.id } ?: break
                        if (!change.pressed) break
                    }
                }
            }) {
                val w = size.width / steps
                for (s in 0 until steps) {
                    if (s % 4 == 0) drawRect(if (s % 16 == 0) Color.Gray else Color(0xFF333333), Offset(s * w, 0f), Size(1f, size.height))
                    val v = m.auto[first + s] ?: continue
                    val h = (v - c.min) / (c.max - c.min) * size.height
                    drawRect(color.copy(alpha = .4f), Offset(s * w + 1, size.height - h), Size(w - 2, h))
                    drawRect(color, Offset(s * w + 1, size.height - h), Size(w - 2, 4f))
                }
            }
        }
    }
}
