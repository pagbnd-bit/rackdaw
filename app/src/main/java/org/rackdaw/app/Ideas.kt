package org.rackdaw.app

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

private fun clearPattern(k: Int, m: Machine) {
    val range = m.pattern * 768 until (m.pattern + 1) * 768  // cells in one pattern
    for (i in m.cells.keys.filter { it in range }) { m.cells.remove(i); NativeEngine.cell(k, i, 0) }
}

private fun put(k: Int, m: Machine, index: Int, value: Int) {
    m.cells[index] = value
    NativeEngine.cell(k, index, value)
}

private fun patternNotes(m: Machine) = m.cells.entries.filter { it.key / 768 == m.pattern }
    .map { Note(it.key / 6 % 128, it.value and 127, it.value shr 8 and 255) }

// BEATS fills the current drum pattern; WRITE makes a part that follows another synth. Both can be undone.
@Composable
fun Ideas(k: Int, m: Machine, resize: (Int) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<Machine?>(null) }
    val color = accents(m.type).first
    Box {
        PadButton(if (m.type == DRUMS) "BEATS" else "WRITE", open, color) { source = null; open = true }
        DropdownMenu(open, { open = false }) {
            if (m.type == DRUMS) for (beat in Beats) DropdownMenuItem({ Text(beat.name) }, {
                open = false
                History.mark()
                clearPattern(k, m)
                for (s in 0 until m.lengths[m.pattern] * 16) {
                    val mask = beat.mask(s % 16)
                    if (mask != 0) put(k, m, (m.pattern * 128 + s) * 6, mask)
                }
            })
            else {
                val from = source
                if (from == null) {
                    val others = Song.machines.indices.filter { i ->
                        val o = Song.machines[i]
                        i != k && o != null && o.type != DRUMS && o.type != AUDIO && patternNotes(o).isNotEmpty()
                    }
                    if (others.isEmpty()) DropdownMenuItem({ Text("First add notes to another synth") }, { open = false })
                    for (i in others) {
                        val o = Song.machines[i] ?: continue
                        DropdownMenuItem({ Text("Follow ${i + 1}. ${o.name}, pattern ${o.pattern + 1}") }, { source = o })
                    }
                } else for (style in BassStyles + ChordStyles) DropdownMenuItem({ Text(style) }, {
                    open = false
                    write(context, k, m, from, style, resize)
                })
            }
        }
    }
}

private fun write(context: Context, k: Int, m: Machine, from: Machine, style: String, resize: (Int) -> Unit) {
    val bars = from.lengths[from.pattern]
    val part = writePart(patternNotes(from).filter { it.step < bars * 16 }, bars, style)
    History.mark()
    resize(bars)
    clearPattern(k, m)
    for (n in part) {
        val base = (m.pattern * 128 + n.step) * 6
        val free = (0 until 6).map { base + it }.firstOrNull { it !in m.cells } ?: continue
        put(k, m, free, noteCell(n.pitch, n.length, 100))
    }
    toast(context, "Written to pattern ${m.pattern + 1}. Undo restores it.")
}
