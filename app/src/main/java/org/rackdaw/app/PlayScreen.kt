package org.rackdaw.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

val NoteNames = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private val Scales = listOf(
    "Chromatic" to (0..11).toList(), "Major" to listOf(0, 2, 4, 5, 7, 9, 11), "Minor" to listOf(0, 2, 3, 5, 7, 8, 10),
    "Dorian" to listOf(0, 2, 3, 5, 7, 9, 10), "Phrygian" to listOf(0, 1, 3, 5, 7, 8, 10),
    "Lydian" to listOf(0, 2, 4, 6, 7, 9, 11), "Mixolydian" to listOf(0, 2, 4, 5, 7, 9, 10),
    "Locrian" to listOf(0, 1, 3, 5, 6, 8, 10), "Harmonic minor" to listOf(0, 2, 3, 5, 7, 8, 11),
    "Major pentatonic" to listOf(0, 2, 4, 7, 9), "Minor pentatonic" to listOf(0, 3, 5, 7, 10),
    "Blues" to listOf(0, 3, 5, 6, 7, 10), "Custom" to emptyList())

private class Chord(val root: Int, val type: String, val steps: List<Int>) {
    val name get() = NoteNames[root] + type
}

private val Types = listOf("" to listOf(0, 4, 7), "m" to listOf(0, 3, 7), "dim" to listOf(0, 3, 6),
    "aug" to listOf(0, 4, 8), "maj7" to listOf(0, 4, 7, 11), "7" to listOf(0, 4, 7, 10), "m7" to listOf(0, 3, 7, 10),
    "m7b5" to listOf(0, 3, 6, 10), "sus2" to listOf(0, 2, 7), "sus4" to listOf(0, 5, 7), "5" to listOf(0, 7))

// Every chord whose notes all belong to the key, starting from the key note.
private fun chordsIn(key: Int, scale: List<Int>): List<Chord> {
    val notes = scale.map { (it + key) % 12 }
    return notes.flatMap { root ->
        Types.filter { (_, steps) -> steps.all { (root + it) % 12 in notes } }.map { Chord(root, it.first, it.second) }
    }
}

// Three keyboards with two rows of chord buttons between them.
@Composable
fun PlayScreen(k: Int, m: Machine, close: () -> Unit) {
    var octave by remember { mutableIntStateOf(if (m.type == BASS) 2 else 3) }
    var lock by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var strum by remember { mutableStateOf(false) }  // omnichord: pads hold only the chord's notes
    var sevenths by remember { mutableStateOf(false) }
    var loud by remember { mutableFloatStateOf(.75f) }  // chord volume
    var picked by remember { mutableStateOf<List<Int>>(emptyList()) }  // last chord, for the strum pads
    var latched by remember { mutableStateOf<String?>(null) }
    var latchedNotes by remember { mutableStateOf(emptyList<Int>()) }
    val accent = accents(m.type).first
    val key = Song.playKey
    val (scaleName, fixed) = Scales[Song.playScale]
    val scale = if (scaleName == "Custom") Song.customNotes.map { (it - key + 12) % 12 }.sorted() else fixed
    // Chromatic and five or six note scales take their chords from the matching major or minor.
    val harmony = when (scaleName) {
        "Chromatic", "Major pentatonic" -> Scales[1].second
        "Minor pentatonic", "Blues" -> Scales[2].second
        else -> scale
    }
    val all = chordsIn(key, harmony)
    fun default(row: Int, i: Int): Chord? {
        val roots = all.map { it.root }.distinct()
        val root = roots.getOrNull(i) ?: return null
        val wanted = if (row == 0) listOf("", "m", "dim", "aug", "sus4", "5") else listOf("maj7", "7", "m7", "m7b5", "sus2", "sus4", "5")
        return wanted.firstNotNullOfOrNull { t -> all.firstOrNull { it.root == root && it.type == t } }
    }
    fun stop() {
        latchedNotes.forEach { Live.release(k, it) }
        latchedNotes = emptyList()
        latched = null
    }
    DisposableEffect(Unit) { onDispose { latchedNotes.forEach { Live.release(k, it) } } }
    fun notesOf(c: Chord) = c.steps.map { 48 + c.root + it }
    fun sound(c: Chord) {
        picked = c.steps.map { c.root + it }
        notesOf(c).forEach { Live.press(k, it, (loud * 127).toInt().coerceIn(1, 127)) }
    }

    @Composable
    fun ChordRow(row: Int) {
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0 until 7) {
                val slotId = "$key:${Song.playScale}:$row:$i"
                val chosen = Song.chordChoice[slotId]
                val chord = all.firstOrNull { it.name == chosen } ?: default(row, i)
                var held by remember { mutableStateOf(false) }
                var menu by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f).fillMaxHeight()
                    .background(if (held || latched == slotId) accent else Color(0xFF241C52), RoundedCornerShape(6.dp))
                    .border(1.dp, if (edit) Color.White else accent, RoundedCornerShape(6.dp))
                    .pointerInput(k, chord?.name, edit, lock) {
                        awaitEachGesture {
                            awaitFirstDown().consume()
                            if (edit) { if (waitForUpOrCancellation() != null) menu = true; return@awaitEachGesture }
                            val c = chord ?: return@awaitEachGesture
                            if (lock) {
                                val same = latched == slotId
                                stop()
                                if (!same) { latched = slotId; latchedNotes = notesOf(c); sound(c) }
                                waitForUpOrCancellation()
                            } else {
                                held = true
                                sound(c)
                                try {
                                    // Stay held even if the finger wanders off the button.
                                    do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } }
                                    while (e.changes.any { it.pressed })
                                } finally { held = false; notesOf(c).forEach { Live.release(k, it) } }
                            }
                        }
                    }, contentAlignment = Alignment.Center) {
                    NeonText(chord?.name ?: "–", if (held || latched == slotId) Color.Black else Color.White, 13)
                    DropdownMenu(menu, { menu = false }) {
                        for (c in all) DropdownMenuItem({ Text(c.name) }, { Song.chordChoice[slotId] = c.name; menu = false })
                    }
                }
            }
        }
    }

    @Composable
    fun KeyRow(shift: Int, modifier: Modifier) {
        val low = 12 * (octave + 1 + shift)
        if (strum) {
            // Two octaves of the chord per row; slide across to strum.
            val tones = picked.ifEmpty { default(0, 0)?.let { c -> c.steps.map { c.root + it } }.orEmpty() }
            val notes = (low..low + 24).filter { n -> tones.any { (n - it + 1200) % 12 == 0 } }
            ScalePads(k, notes, (tones.firstOrNull() ?: 0) % 12, accent, modifier)
        } else if (scaleName == "Chromatic") Keyboard(k, low, accent, modifier, low + 19)
        else ScalePads(k, (low..low + 19).filter { (it - key + 1200) % 12 in scale }, key, accent, modifier)
    }

    FullScreen({ stop(); close() }) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    var keyMenu by remember { mutableStateOf(false) }
                    var scaleMenu by remember { mutableStateOf(false) }
                    Box {
                        PadButton("KEY ${NoteNames[key]}", false, accent) { keyMenu = true }
                        DropdownMenu(keyMenu, { keyMenu = false }) {
                            NoteNames.forEachIndexed { i, n -> DropdownMenuItem({ Text(n) }, { stop(); Song.playKey = i; keyMenu = false }) }
                        }
                    }
                    Box {
                        OutlinedButton({ scaleMenu = true }) { Text(scaleName) }
                        DropdownMenu(scaleMenu, { scaleMenu = false }) {
                            Scales.forEachIndexed { i, s -> DropdownMenuItem({ Text(s.first) }, { stop(); Song.playScale = i; scaleMenu = false }) }
                        }
                    }
                    PadButton("STRUM", strum, accent) { strum = !strum }
                    PadButton("LOCK", lock, accent) { stop(); lock = !lock }
                    PadButton("7THS", sevenths, accent) { stop(); sevenths = !sevenths }
                    Dial("VOL", "${(loud * 100).toInt()}", loud, accent, Modifier.width(56.dp), { loud = it }, {}, true)
                    Transport(if (Song.playing) 1 else 0) { Song.playing = !Song.playing; NativeEngine.playing(Song.playing) }
                    Transport(if (Song.recording) 3 else 2) { Song.recording = !Song.recording }
                    PadButton("PICK", edit, accent) { stop(); edit = !edit }
                    PadButton("OCT −", false, accent) { if (octave > 1) octave-- }
                    NeonText("C$octave", Color.White, 12)
                    PadButton("OCT +", false, accent) { if (octave < 5) octave++ }
                    PadButton("CLOSE", false, Color.Red) { stop(); close() }
                }
                if (scaleName == "Custom") Row(Modifier.horizontalScroll(rememberScrollState())) {
                    NoteNames.forEachIndexed { i, n ->
                        FilterChip(i in Song.customNotes, {
                            stop()
                            if (i !in Song.customNotes) Song.customNotes.add(i)
                            else if (Song.customNotes.size > 1) Song.customNotes.remove(i)
                        }, { Text(n) })
                    }
                }
                KeyRow(1, Modifier.fillMaxWidth().weight(1f))
                ChordRow(if (sevenths) 1 else 0)
                KeyRow(0, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}
