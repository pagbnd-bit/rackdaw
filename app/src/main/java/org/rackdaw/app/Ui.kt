package org.rackdaw.app

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val On = Color(0xFFFFA000)
private val Head = Color(0xFF666666)
private val Off = Color(0xFF333333)
private val Gap = Arrangement.spacedBy(2.dp)

private fun play(on: Boolean) { Song.playing = on; NativeEngine.playing(on) }

@Composable
private fun Choice(text: String, on: Boolean, click: () -> Unit) {
    Box(Modifier.height(28.dp).background(if (on) Pink else Color.Transparent, RoundedCornerShape(6.dp))
        .clickable(onClick = click).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
        NeonText(text, if (on) Color.Black else Color.White, 12)
    }
}

@Composable
fun playhead(): Int {
    var current by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { current = NativeEngine.position() } }
    return current
}

@Composable
fun RackScreen() {
    var view by remember { mutableIntStateOf(0) }
    var slot by remember { mutableIntStateOf(0) }
    var sound by remember { mutableStateOf(false) }
    var direction by remember { mutableIntStateOf(1) }
    Song.focus = slot
    val appContext = LocalContext.current
    LaunchedEffect(Unit) { while (true) { delay(15_000); Project.autosave(appContext) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        // Screens in swipe order: each synth's sound then its notes; drums have one.
        fun flip(by: Int) {
            direction = by
            val pages = Song.machines.indices.flatMap { k ->
                val m = Song.machines[k]
                when { m == null -> emptyList(); m.type == AUDIO -> listOf(k to true); else -> listOf(k to true, k to false) }
            }
            if (pages.isEmpty()) return
            val now = pages.indexOf(slot to sound).coerceAtLeast(0)
            val next = pages[Math.floorMod(now + by, pages.size)]
            slot = next.first; sound = next.second
        }
        val context = LocalContext.current
        var dragging by remember { mutableStateOf(false) }
        if (!(Song.collapsed && view == 1 && !sound)) Row(verticalAlignment = Alignment.CenterVertically) {
            Transport(if (Song.playing) 1 else 0) { play(!Song.playing) }
            Transport(if (Song.recording) 3 else 2) { Song.recording = !Song.recording }
            PadButton(if (Song.songMode) "SONG" else "PTRN", false, Cyan) {
                play(false); Song.songMode = !Song.songMode; NativeEngine.songMode(Song.songMode)
            }
            Spacer(Modifier.width(8.dp))
            listOf("RACK", "EDIT", "SEQ", "MIX", "MSTR").forEachIndexed { i, n -> PadButton(n, i == view, Pink) { view = i } }
            if (view == 0) {
                NeonText(" ${Song.tempo.toInt()} BPM", Color.White, 11)
                Slider(Song.tempo, {
                    if (!dragging) { History.mark(); dragging = true }
                    Song.tempo = it; NativeEngine.tempo(it)
                }, Modifier.weight(1f), valueRange = 60f..200f, onValueChangeFinished = { dragging = false })
                FileMenu()
            } else Spacer(Modifier.weight(1f))
            // A forgotten solo silences everything else, so show it and let one tap clear it.
            if (view != 0 && Song.machines.any { it != null && it.params[13] > .5f }) PadButton("SOLO ✕", true, Color.Yellow) {
                History.mark()
                Song.machines.forEachIndexed { i, m -> if (m != null) { m.params[13] = 0f; NativeEngine.param(i, 13, 0f) } }
            }
            PadButton("CLICK", Song.metronome, Cyan) { Song.metronome = !Song.metronome; NativeEngine.clicks(Song.metronome, Song.countIn) }
            PadButton("1234", Song.countIn, Cyan) { Song.countIn = !Song.countIn; NativeEngine.clicks(Song.metronome, Song.countIn) }
            PadButton("↶", History.canUndo, Cyan) { History.undo(context) }
            PadButton("↷", History.canRedo, Cyan) { History.redo(context) }
        }
        when (view) {
            0 -> Machines {
                slot = it; view = 1
                sound = true
            }
            1 -> AnimatedContent(slot to sound, Modifier.fillMaxSize(), {
                slideInVertically { it * direction } togetherWith slideOutVertically { -it * direction }
            }, label = "page") { (page, showSound) ->
                val m = Song.machines[page]
                if (m == null) Text("Pick a machine in the Rack.")
                else Column { key(page, m) { Editor(page, m, showSound, { v -> sound = v }, ::flip) } }
            }
            2 -> Timeline()
            3 -> Mixer()
            else -> MasterScreen()
        }
    }
}

@Composable
private fun Editor(k: Int, m: Machine, sound: Boolean, show: (Boolean) -> Unit, flip: (Int) -> Unit) {
    val context = LocalContext.current
    var fx by remember { mutableStateOf(false) }
    if (m.type == AUDIO) { AudioModule(k, m); return }
    var drawing by remember { mutableStateOf(false) }
    if (drawing) AutomationEditor(k, m) { drawing = false }
    var expanded by remember { mutableStateOf(false) }
    if (expanded) PlayScreen(k, m) { expanded = false }
    var bar by remember { mutableIntStateOf(0) }
    val length = m.lengths[m.pattern]
    fun select(p: Int) { m.pattern = p.coerceIn(0, 63); bar = 0; NativeEngine.select(k, m.pattern) }
    fun resize(n: Int) {
        if (n !in 1..8 || n == length) return
        // Blocks already on the timeline would have the old length, so take them off.
        History.mark()
        var removed = false
        for (b in 0 until 64) if (m.song[b] >= 0 && m.song[b] / 8 == m.pattern) {
            m.song[b] = -1; NativeEngine.arrange(k, b, -1); removed = true
        }
        m.lengths[m.pattern] = n
        NativeEngine.length(k, m.pattern, n)
        bar = bar.coerceAtMost(n - 1)
        if (removed) toast(context, "Length changed. Place this pattern in the song again.")
    }
    val span = 8 * 16 * 6  // cells in one pattern
    fun automation(song: Boolean) = m.auto.keys.filter {
        val at = it % POINTS
        if (song) at >= SONG_AT else at in m.pattern * 128 until (m.pattern + 1) * 128
    }
    fun erase(keys: List<Int>) {
        for (key in keys) { m.auto.remove(key); NativeEngine.automate(k, key, Float.NaN) }
    }
    fun copy() {
        val base = m.pattern * span
        Song.clip = Clip(m.type, length, m.cells.filterKeys { it in base until base + span }.mapKeys { it.key - base },
            m.auto.filterKeys { it % POINTS in m.pattern * 128 until (m.pattern + 1) * 128 }
                .mapKeys { it.key - m.pattern * 128 })
        toast(context, "Pattern ${m.pattern + 1} copied")
    }
    fun paste() {
        val clip = Song.clip ?: return
        if (clip.type != m.type) return toast(context, "Copied from a different kind of machine")
        History.mark()
        resize(clip.length)
        val base = m.pattern * span
        for (i in m.cells.keys.filter { it in base until base + span }) { m.cells.remove(i); NativeEngine.cell(k, i, 0) }
        erase(automation(false))
        for ((i, v) in clip.auto) {
            val key = i + m.pattern * 128
            m.auto[key] = v; NativeEngine.automate(k, key, v)
        }
        for ((i, v) in clip.cells) { m.cells[base + i] = v; NativeEngine.cell(k, base + i, v) }
    }
    // A thin handle hides or shows the two header bars.
    if (!sound) Box(Modifier.fillMaxWidth().height(16.dp).clickable { Song.collapsed = !Song.collapsed },
        contentAlignment = Alignment.Center) {
        NeonText(if (Song.collapsed) "▼ show bars" else "▲ hide bars", Color.Gray, 10)
    }
    if (!sound && !Song.collapsed) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        NeonText("${k + 1}. ${m.name}  ", accents(m.type).first)
        if (m.type == DRUMS) Choice("FX", fx) { fx = !fx }
        Choice("SOUND", false) { fx = false; show(true) }
        Ideas(k, m) { resize(it) }
        Choice("AUTO", false) { drawing = true }
        Choice("<", false) { select(m.pattern - 1) }
        Text("Pattern ${m.pattern + 1}")
        Choice(">", false) { select(m.pattern + 1) }
        if (automation(Song.songMode).isNotEmpty())
            Choice(if (Song.songMode) "Clear song automation" else "Clear pattern automation", false) {
                History.mark(); erase(automation(Song.songMode))
            }
        Choice("Copy", false) { copy() }
        if (Song.clip != null) Choice("Paste", false) { paste() }
        Choice("-", false) { resize(length - 1) }
        Text(if (length == 1) "1 bar long" else "$length bars long")
        Choice("+", false) { resize(length + 1) }
        if (length > 1 && m.type == DRUMS) {
            Text("  Edit bar")
            for (b in 0 until length) Choice("${b + 1}", bar == b) { bar = b }
        }
    }
    Row(Modifier.fillMaxSize()) {
        if (sound) Rail(flip)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (sound) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonText("${k + 1}. ${m.name.uppercase()}", accents(m.type).first, 20)
                    Spacer(Modifier.weight(1f))
                    PresetPicker(k, m, accents(m.type).first)
                    PadButton("FX", fx, accents(m.type).first) { fx = !fx }
                                        if (m.type != DRUMS) PadButton("KEYS ⤢", false, accents(m.type).first) { expanded = true }
                    PadButton("NOTES", false, accents(m.type).first) { show(false) }
                }
            }
            if (fx) Effects(k, m)
            else if (sound && m.type == DRUMS) DrumSound(k, m)
            else if (sound) Sound(k, m)
            else if (m.type != DRUMS) PianoRoll(k, m)
            else Steps(k, m, bar.coerceAtMost(length - 1))
        }
        Rail(flip)
    }
}

@Composable
private fun Steps(k: Int, m: Machine, bar: Int) {
    val context = LocalContext.current
    var channel by remember { mutableIntStateOf(0) }
    var menu by remember { mutableIntStateOf(-1) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { play(false); Song.importSample(context, k, channel, uri) }
    }
    val pos = playhead()
    val playing = when {
        pos < 0 -> -1
        Song.songMode -> m.song[pos / 16]
        else -> m.pattern * 8 + pos / 16 % m.lengths[m.pattern]
    }
    val current = if (playing == m.pattern * 8 + bar) pos % 16 else -1
    val names = listOf("Kick", "Snare", "Hat", "Clap", "Open hat", "Tom", "Rim", "Cowbell")
    Column(Modifier.fillMaxSize(), verticalArrangement = Gap) {
        for (row in 0..7) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Gap) {
                Box(Modifier.width(72.dp)) {
                    Text(channelName(m, row),
                        Modifier.fillMaxWidth().clickable { menu = row })
                    DropdownMenu(menu == row, { menu = -1 }) {
                        DropdownMenuItem({ Text("Load WAV") }, {
                            menu = -1; channel = row; pick.launch(arrayOf("audio/*"))
                        })
                        DropdownMenuItem({ Text("Use built-in ${KitSounds[row]}") }, {
                            menu = -1; play(false); History.mark(); m.samples[row] = ""; Song.loadSample(context, k, row, "")
                        })
                    }
                }
                for (i in 0 until 16) {
                    val at = ((m.pattern * 8 + bar) * 16 + i) * 6
                    val mask = m.cells[at] ?: 0
                    val lit = mask and (1 shl row) != 0
                    val color = if (lit) On else if (i == current) Head else if (i % 4 == 0) Color(0xFF454545) else Off
                    Box(Modifier.weight(1f).fillMaxHeight().background(color).clickable {
                        History.mark()
                        val v = mask xor (1 shl row)
                        if (v == 0) m.cells.remove(at) else m.cells[at] = v
                        NativeEngine.cell(k, at, v)
                    })
                }
            }
        }
    }
}

// Five octaves, C2 to C7. Tap adds or removes; drag a note to move it, its right end to stretch it,
// or up and down in velocity mode.
@Composable
private fun PianoRoll(k: Int, m: Machine) {
    val context = LocalContext.current
    var length by remember { mutableIntStateOf(1) }
    var velocity by remember { mutableIntStateOf(100) }
    val pos = playhead()
    val playing = when {
        pos < 0 -> -1
        Song.songMode -> m.song[pos / 16]
        else -> m.pattern * 8 + pos / 16 % m.lengths[m.pattern]
    }
    val current = if (playing >= 0 && playing / 8 == m.pattern) playing % 8 * 16 + pos % 16 else -1
    val steps = m.lengths[m.pattern] * 16
    var tool by remember { mutableIntStateOf(0) }  // 0 draw, 1 velocity, 2 select
    val editVelocity = tool == 1
    var selected by remember(m.pattern) { mutableStateOf(emptySet<Int>()) }
    var pasting by remember { mutableStateOf(false) }
    var box by remember { mutableStateOf<Rect?>(null) }
    val across = rememberScrollState()
    val scope = rememberCoroutineScope()
    fun hear(note: Int, loud: Int) {
        scope.launch {
            NativeEngine.note(k, note, true, loud)
            try { delay(180) } finally { NativeEngine.note(k, note, false, 0) }
        }
    }
    val stepPx = with(LocalDensity.current) { Song.zoomX.dp.toPx() }
    LaunchedEffect(current) {
        val x = (current * stepPx).toInt()
        if (current >= 0 && (x < across.value || x > across.value + across.viewportSize - stepPx)) across.scrollTo(x)
    }
    fun choose(t: Int) { tool = t; pasting = false; box = null; if (t != 2) selected = emptySet() }
    fun copy() {
        val notes = selected.mapNotNull { key -> m.cells[key]?.let { key / 6 to it } }
        if (notes.isEmpty()) return toast(context, "Drag a box around some notes first")
        val left = notes.minOf { it.first }
        val top = notes.maxOf { it.second and 127 }
        Song.noteClip = notes.map { Triple(it.first - left, top - (it.second and 127), it.second) }
        toast(context, "${notes.size} notes copied")
    }
    fun delete() {
        if (selected.isEmpty()) return
        History.mark()
        for (key in selected) { m.cells.remove(key); NativeEngine.cell(k, key, 0) }
        selected = emptySet()
    }
    fun pasteAt(step: Int, note: Int) {
        History.mark()
        val added = HashSet<Int>()
        for ((right, down, v) in Song.noteClip) {
            val at = step + right
            val pitch = note - down
            if (at >= steps || pitch !in 36..96) continue
            val here = m.pattern * 128 + at
            val free = (0 until 6).map { here * 6 + it }.firstOrNull { it !in m.cells } ?: continue
            val cell = noteCell(pitch, v shr 8 and 255, v shr 16 and 127, v shr 24)
            m.cells[free] = cell
            NativeEngine.cell(k, free, cell)
            added.add(free)
        }
        if (added.size < Song.noteClip.size) toast(context, "Some notes did not fit")
        selected = added
        pasting = false
    }
    var editing by remember { mutableStateOf(false) }
    fun restyle(newLength: Int?, newVelocity: Int?) {
        if (tool != 2 || selected.isEmpty()) return
        if (!editing) { History.mark(); editing = true }
        for (key in selected) {
            val v = m.cells[key] ?: continue
            val cell = noteCell(v and 127, newLength ?: (v shr 8 and 255), newVelocity ?: (v shr 16 and 127), v shr 24)
            m.cells[key] = cell
            NativeEngine.cell(k, key, cell)
        }
    }
    val color = accents(m.type).first
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        PadButton("DRAW", tool == 0, color) { choose(0) }
        PadButton("VEL", tool == 1, color) { choose(1) }
        PadButton("SELECT", tool == 2, color) { choose(2) }
        if (tool == 2) {
            PadButton("COPY", false, color) { copy() }
            PadButton("PASTE", pasting, color) {
                if (Song.noteClip.isEmpty()) toast(context, "Nothing copied yet") else pasting = !pasting
            }
            PadButton("DELETE", false, color) { delete() }
            PadButton("SNAP", false, color) {  // pull selected notes back onto the grid
                History.mark()
                for (key in selected) {
                    val v = m.cells[key] ?: continue
                    m.cells[key] = v and 0xFFFFFF; NativeEngine.cell(k, key, v and 0xFFFFFF)
                }
            }
        }
        PadButton("FREE", Song.free, color) { Song.free = !Song.free }
        PadButton("QUANT", Song.quantize, color) { Song.quantize = !Song.quantize }
        PadButton("GHOST", Song.ghost, color) { Song.ghost = !Song.ghost }
        var shapes by remember { mutableStateOf(false) }
        Box {
            PadButton(ChordShapes[Song.chord].first, Song.chord > 0, color) { shapes = true }
            DropdownMenu(shapes, { shapes = false }) {
                ChordShapes.forEachIndexed { i, (name, _) ->
                    DropdownMenuItem({ Text(name) }, { Song.chord = i; shapes = false; choose(0) })
                }
            }
        }
        val lengths = listOf(1, 2, 4, 8, 16)
        Dial("LEN", "$length", lengths.indexOf(length) / 4f, color, Modifier.width(64.dp),
            { length = lengths[(it * 4).roundToInt()]; restyle(length, null) }, { editing = false }, true)
        Dial("VEL", "$velocity", velocity / 127f, color, Modifier.width(64.dp),
            { velocity = (it * 127).roundToInt().coerceIn(1, 127); restyle(null, velocity) }, { editing = false }, true)
        Dial("WIDE", "${Song.zoomX}", (Song.zoomX - 16) / 80f, color, Modifier.width(64.dp),
            { Song.zoomX = 16 + (it * 80).roundToInt() }, {}, true)
        Dial("TALL", "${Song.zoomY}", (Song.zoomY - 14) / 32f, color, Modifier.width(64.dp),
            { Song.zoomY = 14 + (it * 32).roundToInt() }, {}, true)
    }
    val rowPx = with(LocalDensity.current) { Song.zoomY.dp.toPx() }
    val scroll = rememberScrollState()
    // Open on the middle note of this pattern, or a comfortable octave if it is empty.
    LaunchedEffect(m, m.pattern) {
        val pitches = m.cells.entries.filter { it.key / 6 / 128 == m.pattern }.map { it.value and 127 }.sorted()
        val middle = pitches.getOrNull(pitches.size / 2) ?: if (m.type == BASS) 41 else 57
        val view = snapshotFlow { scroll.viewportSize }.first { it > 0 }
        scroll.scrollTo(((96.5f - middle) * rowPx - view / 2).toInt().coerceAtLeast(0))
    }
    val measure = rememberTextMeasurer()
    val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    Row {
        Spacer(Modifier.width(44.dp))
        Box(Modifier.weight(1f).horizontalScroll(across)) {
            Canvas(Modifier.width(Song.zoomX.dp * steps).height(22.dp)) {
                val w = Song.zoomX.dp.toPx()
                drawRect(Color(0xFF2C2F3A))
                for (s in 0 until steps step 4) drawText(measure, "${s / 16 + 1}.${s % 16 / 4 + 1}",
                    Offset(s * w + 4, 2f), TextStyle(color = Color.White, fontSize = 10.sp))
            }
        }
    }
    Row(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Canvas(Modifier.width(44.dp).height(Song.zoomY.dp * 61)) {
            for (row in 0..60) {
                val note = 96 - row
                drawText(measure, "${names[note % 12]}${note / 12 - 1}", Offset(4f, row * rowPx),
                    TextStyle(color = Color.White, fontSize = minOf(12, Song.zoomY / 2 + 2).sp))
            }
        }
        Box(Modifier.weight(1f).horizontalScroll(across)) {
        Canvas(Modifier.width(Song.zoomX.dp * steps).height(Song.zoomY.dp * 61)
            .pointerInput(k, m.pattern, steps, tool, Song.zoomX, Song.zoomY) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val w = Song.zoomX.dp.toPx()
                val step = (down.position.x / w).toInt().coerceIn(0, steps - 1)
                val note = 96 - (down.position.y / rowPx).toInt().coerceIn(0, 60)
                val base = m.pattern * 128
                val here = base + step
                if (tool == 2) {
                    down.consume()
                    val grabbed = !pasting && selected.any { key ->
                        val v = m.cells[key] ?: return@any false
                        key / 6 / 128 == m.pattern && (v and 127) == note && here >= key / 6 && here < key / 6 + (v shr 8 and 255)
                    }
                    if (grabbed) {
                        var keys = selected.filter { it in m.cells }
                        val from = keys.map { it / 6 - base to m.cells.getValue(it) }
                        val minStep = from.minOf { it.first }
                        val maxStep = from.maxOf { it.first }
                        val low = from.minOf { it.second and 127 }
                        val high = from.maxOf { it.second and 127 }
                        var last = 0 to 0
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            val moved = c.position - down.position
                            val right = (moved.x / w).roundToInt().coerceIn(-minStep, maxOf(-minStep, steps - 1 - maxStep))
                            val up = (-moved.y / rowPx).roundToInt().coerceIn(minOf(0, 36 - low), maxOf(0, 96 - high))
                            val fits = from.groupBy { it.first + right }.all { (at, list) ->
                                (0 until 6).count { n -> val key = (base + at) * 6 + n; key !in m.cells || key in keys } >= list.size
                            }
                            if (right to up != last && fits) {
                                if (last == 0 to 0) History.mark()
                                last = right to up
                                for (key in keys) { m.cells.remove(key); NativeEngine.cell(k, key, 0) }
                                keys = from.map { (step, v) ->
                                    val key = (0 until 6).map { (base + step + right) * 6 + it }.first { it !in m.cells }
                                    val cell = noteCell((v and 127) + up, v shr 8 and 255, v shr 16 and 127, v shr 24)
                                    m.cells[key] = cell
                                    NativeEngine.cell(k, key, cell)
                                    key
                                }
                                selected = keys.toSet()
                            }
                            if (!c.pressed) break
                        }
                        return@awaitEachGesture
                    }
                    var end = down.position
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        end = c.position
                        c.consume()
                        if ((end - down.position).getDistance() > viewConfiguration.touchSlop && !pasting)
                            box = Rect(minOf(down.position.x, end.x), minOf(down.position.y, end.y),
                                maxOf(down.position.x, end.x), maxOf(down.position.y, end.y))
                        if (!c.pressed) break
                    }
                    val area = box
                    box = null
                    if (pasting) pasteAt(step, note)
                    else {
                        // A box selects what it touches; a tap selects the note under the finger.
                        val target = area ?: Rect(down.position, 1f)
                        selected = m.cells.entries.filter { (i, v) ->
                            val from = i / 6 - base
                            val row = 96 - (v and 127)
                            i / 6 / 128 == m.pattern && target.overlaps(
                                Rect(from * w, row * rowPx, (from + (v shr 8 and 255)) * w, (row + 1) * rowPx))
                        }.map { it.key }.toSet()
                    }
                    return@awaitEachGesture
                }
                // A note of this pitch that covers the touched step, even one starting in an earlier bar.
                val hit = m.cells.entries.firstOrNull { (i, v) ->
                    val start = i / 6
                    start / 128 == m.pattern && (v and 127) == note && here >= start && here < start + (v shr 8 and 255)
                }?.key
                fun freeAt(at: Int) = (0 until 6).map { at * 6 + it }.firstOrNull { it !in m.cells }
                fun put(index: Int, v: Int) {
                    if (v == 0) m.cells.remove(index) else m.cells[index] = v
                    NativeEngine.cell(k, index, v)
                }
                if (hit == null) {
                    // Not consumed, so a swipe here scrolls; only a clean tap adds a note.
                    if (waitForUpOrCancellation() == null) return@awaitEachGesture
                    History.mark()
                    for (above in ChordShapes[Song.chord].second) {
                        val pitch = note + above
                        if (pitch > 96) continue
                        val free = freeAt(here)
                        if (free == null) { toast(context, "Up to 6 notes can start on one step"); break }
                        put(free, noteCell(pitch, length, velocity))
                        hear(pitch, velocity)
                    }
                    return@awaitEachGesture
                }
                down.consume()  // the touch is on a note, so the roll must not scroll
                val original = m.cells[hit] ?: return@awaitEachGesture
                val start = hit / 6
                val oldNote = original and 127
                val oldLength = original shr 8 and 255
                val oldVelocity = original shr 16 and 127
                val endX = (start - base + oldLength) * w
                val handle = minOf(20.dp.toPx(), oldLength * w / 3)
                val resizing = !editVelocity && down.position.x > endX - handle
                var key: Int = hit
                var dragged = false
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val moved = change.position - down.position
                    val released = !change.pressed
                    change.consume()
                    if (!dragged && moved.getDistance() > viewConfiguration.touchSlop) {
                        dragged = true
                        History.mark()
                    }
                    if (dragged) {
                        val steps = (moved.x / w).roundToInt()
                        val end = base + m.lengths[m.pattern] * 16
                        var target = start
                        var v = original
                        if (editVelocity) {
                            val loud = (oldVelocity - moved.y / 1.5.dp.toPx()).roundToInt().coerceIn(1, 127)
                            v = noteCell(oldNote, oldLength, loud, original shr 24)
                        } else if (resizing) {
                            val most = maxOf(1, end - start)
                            v = noteCell(oldNote, (oldLength + steps).coerceIn(1, most), oldVelocity, original shr 24)
                        } else {
                            target = (start + steps).coerceIn(base, maxOf(base, end - 1))
                            val pitch = (oldNote - (moved.y / rowPx).roundToInt()).coerceIn(36, 96)
                            var offset = original shr 24
                            if (Song.free) {  // move in eighths of a step
                                val at = (((start + offset / 100f + moved.x / w) * 8).roundToInt() / 8f)
                                    .coerceIn(base.toFloat(), maxOf(base, end - 1) + .875f)
                                target = at.toInt()
                                offset = ((at - target) * 100).toInt()
                            }
                            v = noteCell(pitch, oldLength, oldVelocity, offset)
                        }
                        val next = if (target == key / 6) key else freeAt(target)
                        if (next != null && (next != key || m.cells[key] != v)) {
                            if ((v and 127) != (m.cells[key]?.and(127))) hear(v and 127, v shr 16 and 127)
                            if (next != key) put(key, 0)
                            put(next, v)
                            key = next
                        }
                    }
                    if (released) {
                        if (!dragged) { History.mark(); put(key, 0) }  // a tap removes the note
                        break
                    }
                }
            }
        }) {
            val w = Song.zoomX.dp.toPx()
            for (row in 0..60) {
                val note = 96 - row
                val black = note % 12 in listOf(1, 3, 6, 8, 10)
                drawRect(if (black) Color(0xFF262626) else Off, Offset(0f, row * rowPx), Size(size.width, rowPx - 1))
            }
            for (s in 0 until steps) drawRect(
                if (s % 16 == 0) Color.White else if (s % 4 == 0) Head else Color(0xFF111111),
                Offset(s * w, 0f), Size(2f, size.height))
            if (current >= 0) drawRect(Color(0x33FFFFFF), Offset(current * w, 0f), Size(w, size.height))
            box?.let {
                drawRect(Color.White.copy(alpha = .15f), it.topLeft, it.size)
                drawRect(Color.White, it.topLeft, it.size, style = Stroke(1.dp.toPx()))
            }
            if (Song.ghost) {
                // Other synths, as they line up with this pattern in the song; otherwise their selected pattern.
                val start = m.song.indexOf(m.pattern * 8)
                for (other in Song.machines) {
                    if (other == null || other === m || other.type == DRUMS || other.type == AUDIO) continue
                    val tint = accents(other.type).first.copy(alpha = .25f)
                    for (b in 0 until steps / 16) {
                        val v = if (start >= 0) other.song.getOrElse(start + b) { -1 }
                            else other.pattern * 8 + b % other.lengths[other.pattern]
                        if (v < 0) continue
                        for ((i, cell) in other.cells) {
                            if (i / 96 != v) continue  // 96 cells per bar
                            val at = b * 16 + i / 6 % 16
                            val row = 96 - (cell and 127)
                            if (row in 0..60) drawRect(tint, Offset(at * w + 2, row * rowPx + 1),
                                Size(minOf(cell shr 8 and 255, steps - at) * w - 3, rowPx - 3))
                        }
                    }
                }
            }
            val first = m.pattern * 128
            for ((i, v) in m.cells) {
                val start = i / 6
                if (start / 128 != m.pattern) continue
                val from = maxOf(start - first, 0)
                val to = minOf(start - first + (v shr 8 and 255), steps)
                val row = 96 - (v and 127)
                if (to <= from || row !in 0..60) continue
                drawRect(On.copy(alpha = .4f + .6f * (v shr 16 and 127) / 127f),
                    Offset((from + (v shr 24) / 100f) * w + 2, row * rowPx + 1), Size((to - from) * w - 3, rowPx - 3))
                if (i in selected) drawRect(Color.White, Offset((from + (v shr 24) / 100f) * w + 2, row * rowPx + 1),
                    Size((to - from) * w - 3, rowPx - 3), style = Stroke(2.dp.toPx()))
                if (editVelocity) drawText(measure, "${v shr 16 and 127}", Offset(from * w + 6, row * rowPx),
                    TextStyle(color = Color.White, fontSize = 12.sp))
                else drawRect(Color.White, Offset(to * w - 8, row * rowPx + 3), Size(3f, rowPx - 7))
            }
        }
    }
    }
}

@Composable
fun Knob(k: Int, m: Machine, i: Int, modifier: Modifier, name: String = Controls[i].name) {
    val c = Controls[i]
    var dragging by remember { mutableStateOf(false) }
    fun record() {
        val pos = NativeEngine.position()
        if (!Song.recording || pos < 0) return
        val at = if (Song.songMode) SONG_AT + pos
            else (m.pattern * 8 + pos / 16 % m.lengths[m.pattern]) * 16 + pos % 16
        if (i >= 27) return  // drum channel knobs are not automated
        val key = i * POINTS + at
        m.auto[key] = m.params[i]
        NativeEngine.automate(k, key, m.params[i])
    }
    if (dragging && Song.recording && Song.playing) {
        val step = playhead()
        LaunchedEffect(step) { record() }  // keeps writing while the knob is held still
    }
    val v = m.params[i]
    // Frequencies and times turn on a logarithmic scale.
    val log = i in listOf(0, 2, 3, 5, 8)
    val position = if (log) ln(v / c.min) / ln(c.max / c.min) else (v - c.min) / (c.max - c.min)
    Dial(name, if (i == 0 || i == 7) "${v.toInt()}" else "%.2f".format(v), position.coerceIn(0f, 1f),
        if (i < 6) accents(m.type).first else accents(m.type).second, modifier, { p ->
            if (!dragging) { History.mark(); dragging = true }
            var x = if (log) c.min * (c.max / c.min).pow(p) else c.min + p * (c.max - c.min)
            if (i == 7) x = x.roundToInt().toFloat()
            m.params[i] = x.coerceIn(c.min, c.max)
            NativeEngine.param(k, i, m.params[i])
            record()
        }, {
            if (i == 22) { m.params[i] = 0f; NativeEngine.param(k, i, 0f); record() }  // bend springs back
            dragging = false
        })
}

@Composable
private fun Effects(k: Int, m: Machine) {
    val names = listOf("None", "Delay", "Reverb", "Drive", "Filter", "Compressor", "Chorus")
    val knobs = listOf("" to "", "Time" to "Feedback", "Decay" to "Mix", "Amount" to "Level",
        "Cutoff" to "Resonance", "Squeeze" to "Gain", "Speed" to "Depth")
    Column(Modifier.verticalScroll(rememberScrollState())) {
        for (i in listOf(14, 17)) {
            val type = m.params[i].toInt()
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Text(Controls[i].name)
                names.forEachIndexed { t, n ->
                    Choice(n, type == t) {
                        History.mark()
                        m.params[i] = t.toFloat()
                        NativeEngine.param(k, i, m.params[i])
                    }
                }
            }
            if (type > 0) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Knob(k, m, i + 1, Modifier.weight(1f), knobs[type].first)
                Knob(k, m, i + 2, Modifier.weight(1f), knobs[type].second)
            }
        }
    }
}

@Composable
private fun SoundPicker(k: Int, m: Machine) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { play(false); Song.importBank(context, k, uri) }
    }
    val name = m.samples[0]
    val presets = remember(name) {
        if (name.endsWith(".sf2")) runCatching { Song.soundFont(context, name).presets }.getOrDefault(emptyList())
        else emptyList()
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ pick.launch(arrayOf("*/*")) }) { Text("Load SoundFont or WAV") }
        if (presets.isNotEmpty()) Box {
            val index = m.samples[1].toIntOrNull() ?: 0
            OutlinedButton({ open = true }) { Text("Preset: ${presets.getOrElse(index) { "?" }}") }
            DropdownMenu(open, { open = false }) {
                presets.forEachIndexed { i, preset ->
                    DropdownMenuItem({ Text(preset) }, {
                        open = false; History.mark(); m.samples[1] = "$i"; Song.loadBank(context, k, m)
                    })
                }
            }
        } else Text(if (name.isEmpty()) "No sound loaded" else "WAV loaded")
    }
}

@Composable
fun PresetPicker(k: Int, m: Machine, color: Color) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { UserPresets.load(context) }
    Box {
        OutlinedButton({ open = true }) { NeonText("PRESETS", color, 12) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Save current sound…") }, { open = false; naming = true })
            for (saved in UserPresets.all.filter { it.type == m.type })
                DropdownMenuItem({ Text("★ ${saved.preset.name}") }, { open = false; UserPresets.apply(k, m, saved.preset) },
                    trailingIcon = { TextButton({ UserPresets.delete(context, saved) }) { Text("Delete") } })
            val builtIn = if (m.type == DRUMS) listOf(Preset("Reset knobs", emptyMap())) else presetsFor(m.type)
            for (preset in builtIn) DropdownMenuItem({ Text(preset.name) }, { open = false; UserPresets.apply(k, m, preset) })
        }
    }
    if (naming) AlertDialog(
        onDismissRequest = { naming = false },
        title = { Text("Preset name") },
        text = { OutlinedTextField(name, { name = it.take(30) }, singleLine = true) },
        confirmButton = {
            TextButton({
                if (name.isNotBlank()) { UserPresets.save(context, m, name.trim()); naming = false; toast(context, "Preset saved") }
            }) { Text("Save") }
        },
        dismissButton = { TextButton({ naming = false }) { Text("Cancel") } })
}

// A panel just wide enough for its knobs.
@Composable
private fun KnobPanel(title: String, color: Color, k: Int, m: Machine, knobs: List<Pair<Int, String>>,
                      minWidth: Int = 0, graph: (Float) -> Float, extra: @Composable () -> Unit = {}) {
    Panel(title, color, Modifier.width(maxOf(knobs.size * 52 + 8, minWidth).dp)) {
        Screen(color, graph)
        Row { for ((i, name) in knobs) Knob(k, m, i, Modifier.width(52.dp), name) }
        extra()
    }
}

// Tap one of several options stored in a knob value.
@Composable
private fun Chips(k: Int, m: Machine, i: Int, names: List<String>, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        names.forEachIndexed { n, name ->
            Box(Modifier.clickable {
                History.mark(); m.params[i] = n.toFloat(); NativeEngine.param(k, i, m.params[i])
            }.padding(horizontal = 3.dp, vertical = 4.dp)) {
                NeonText(name, if (m.params[i].toInt() == n) color else Color.Gray, 10)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sound(k: Int, m: Machine) {
    var octave by remember { mutableIntStateOf(3) }
    val p = m.params
    val (main, other) = accents(m.type)
    fun saw(t: Float) = 2f * (t - floor(t)) - 1f
    // Filter response from 20 Hz to 20 kHz.
    fun response(x: Float, type: Int): Float {
        val r = 20f * 1000f.pow(x) / p[0]
        val q = 2f - 1.85f * p[1]
        val top = when (type) { 1 -> r * r; 2 -> r; 3 -> abs(1f - r * r); else -> 1f }
        return .5f + .2f * log10(maxOf(.001f, top / sqrt((1f - r * r).pow(2) + (q * r).pow(2))))
    }
    fun envelope(x: Float): Float {
        val total = p[2] + p[3] + p[5] + .5f
        val t = x * total
        return when {
            t < p[2] -> t / p[2]
            t < p[2] + p[3] -> 1f - (1f - p[4]) * (t - p[2]) / p[3]
            t < total - p[5] -> p[4]
            else -> p[4] * (total - t) / p[5]
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (m.type == PCM) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) { SoundPicker(k, m); EditPcm(k, m) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (m.type == STRINGS) {
                    KnobPanel("STRING", main, k, m, listOf(0 to "BRIGHT", 1 to "PICK", 3 to "RING", 5 to "DAMP"),
                        graph = { x -> .5f + .45f * exp(-x * 3f / (.3f + p[3])) * sin(x * 60f) })
                } else if (m.type == BASS) {
                    Panel("WAVE", other, Modifier.width(112.dp)) {
                        Screen(other) { x ->
                            val t = x * 3 % 1f
                            if (p[26] > .5f) { if (t < .5f) .9f else .1f } else .1f + .8f * t
                        }
                        Chips(k, m, 26, listOf("SAW", "SQUARE"), other)
                    }
                    KnobPanel("FILTER", main, k, m, listOf(0 to "CUTOFF", 1 to "RES", 24 to "ENV MOD"),
                        graph = { x -> response(x, 0) })
                    KnobPanel("ENVELOPE", main, k, m, listOf(3 to "DECAY", 25 to "ACCENT"),
                        graph = { x -> exp(-x * 2f / p[3]) })
                } else {
                    if (m.type == WAVE) KnobPanel("WAVETABLE", other, k, m, listOf(51 to "WAVE A", 52 to "WAVE B", 6 to "MIX B", 7 to "SEMI B"),
                        graph = { x ->
                            fun shape(t: Float, pos: Float): Float {
                                val f = t - floor(t); val q = pos * 3
                                val sine = sin(f * 6.2831853f); val tri = 4 * abs(f - .5f) - 1
                                val ramp = 2 * f - 1; val square = if (f < .5f) -1f else 1f
                                return if (q < 1) sine + q * (tri - sine) else if (q < 2) tri + (q - 1) * (ramp - tri)
                                    else ramp + (q - 2) * (square - ramp)
                            }
                            .5f + .4f * (shape(x * 2, p[51]) + p[6] * shape(x * 2 * 2f.pow(p[7] / 12f), p[52])) / (1f + p[6])
                        })
                    if (m.type == WAVE) KnobPanel("FILTER ENV", main, k, m,
                        listOf(55 to "ATK", 56 to "DEC", 57 to "SUS", 58 to "REL", 59 to "AMT"), graph = { x ->
                            val total = p[55] + p[56] + p[58] + .5f
                            val t = x * total
                            if (t < p[55]) t / p[55] else if (t < p[55] + p[56]) 1f - (1f - p[57]) * (t - p[55]) / p[56]
                            else if (t < total - p[58]) p[57] else p[57] * (total - t) / p[58]
                        })
                    if (m.type == WAVE) WaveExtras(k, m, other)
                    if (m.type == WAVE) KnobPanel("MOD", other, k, m, listOf(53 to "LFO>WAVE", 54 to "SUB", 20 to "FM", 21 to "UNISON"),
                        graph = { x -> .5f + .4f * p[53] * sin(x * p[8] * 6.2831853f) })
                    else if (m.type == SYNTH) KnobPanel("OSC", other, k, m, listOf(6 to "MIX", 7 to "SEMI", 20 to "FM", 21 to "UNISON"),
                        graph = { x ->
                            val detune = 2f.pow(p[7] / 12f)
                            val wobble = .3f * p[20] * sin(x * 2 * detune * 6.2831853f)
                            .5f + .45f * (saw(x * 2 + wobble) + p[6] * saw(x * 2 * detune)) / (1f + p[6])
                        })
                    else KnobPanel("MOD", other, k, m, listOf(20 to "FM", 7 to "FM SEMI", 21 to "UNISON"),
                        graph = { x -> .5f + .45f * p[20] * sin(x * 25f) })
                    KnobPanel("FILTER", main, k, m, listOf(0 to "CUTOFF", 1 to "RES"), minWidth = 132,
                        graph = { x -> response(x, p[23].toInt()) }) { Chips(k, m, 23, listOf("LP", "HP", "BP", "NOTCH"), main) }
                    KnobPanel("ENVELOPE", main, k, m, listOf(2 to "ATK", 3 to "DEC", 4 to "SUS", 5 to "REL"),
                        graph = { x -> envelope(x) })
                    KnobPanel("LFO", other, k, m, listOf(8 to "RATE", 9 to "DEPTH"),
                        graph = { x -> .5f + .45f * p[9] * sin(x * p[8] * 6.2831853f) })
                }
            }
            if (m.type == BASS) NeonText("Slide: overlap the next note. Accent: Hard velocity.", other, 10)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row {
                    Box(Modifier.clickable { if (octave > 1) octave-- }.padding(8.dp)) { NeonText("<", main, 16) }
                    Box(Modifier.padding(vertical = 8.dp)) { NeonText("C$octave", Color.White, 12) }
                    Box(Modifier.clickable { if (octave < 6) octave++ }.padding(8.dp)) { NeonText(">", main, 16) }
                }
                Knob(k, m, 22, Modifier.width(60.dp), "BEND")
            }
            Keyboard(k, 12 * (octave + 1), main, Modifier.weight(1f).height(76.dp))
        }
    }
}

@Composable
private fun MasterScreen() {
    var dragging by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((title, knobs) in listOf("EQ" to listOf(0, 1, 2), "DYNAMICS" to listOf(3, 4), "OUTPUT" to listOf(5))) {
            Panel(title, Color(0xFFB58CFF), Modifier.weight(knobs.size.toFloat())) {
                Row {
                    for (i in knobs) {
                        val c = MasterControls[i]
                        val v = Song.master[i]
                        Dial(c.name.uppercase(), "%.1f".format(v), (v - c.min) / (c.max - c.min), Color(0xFFB58CFF),
                            Modifier.weight(1f), { x ->
                                if (!dragging) { History.mark(); dragging = true }
                                Song.master[i] = c.min + x * (c.max - c.min)
                                NativeEngine.master(i, Song.master[i])
                            }, { dragging = false })
                    }
                }
            }
        }
    }
}

// Puts the selected pattern at this bar, or removes it if that block is already there.
private fun toggleBlock(context: Context, k: Int, m: Machine, at: Int) {
    fun set(b: Int, v: Int) { m.song[b] = v; NativeEngine.arrange(k, b, v) }
    fun clear(b: Int) {
        val v = m.song[b]
        if (v < 0) return
        for (i in b - v % 8 until minOf(64, b - v % 8 + m.lengths[v / 8])) if (m.song[i] / 8 == v / 8) set(i, -1)
    }
    if (m.song[at] >= 0 && m.song[at] / 8 == m.pattern) { History.mark(); return clear(at) }
    val length = m.lengths[m.pattern]
    if (at + length > 64) return toast(context, "Not enough room at the end of the song")
    History.mark()
    for (b in at until at + length) clear(b)
    for (i in 0 until length) set(at + i, m.pattern * 8 + i)
}

// Lanes like a piano roll: tap to place or remove a pattern block, drag a block to move it.
// Widens the selection so that no pattern block is cut in half.
private fun wholeBlocks(): IntRange {
    var a = Song.startBar
    var b = Song.endBar
    fun continues(bar: Int) = Song.machines.any { it != null && it.song[bar] >= 0 && it.song[bar] % 8 > 0 }
    while (a > 0 && continues(a)) a--
    while (b < 63 && continues(b + 1)) b++
    return a..b
}

private fun copyBars(context: Context) {
    val range = wholeBlocks()
    Song.select(range.first, range.last)
    Song.barClip = Song.machines.flatMapIndexed { k, m ->
        if (m == null) emptyList() else range.map { Triple(k, it - range.first, m.song[it]) }
    }
    Song.barClipLength = range.last - range.first + 1
    toast(context, "${Song.barClipLength} bars copied")
}

private fun pasteBars(context: Context, at: Int) {
    val length = Song.barClipLength
    if (length == 0) return
    if (at + length > 64) return toast(context, "Not enough room at the end of the song")
    History.mark()
    fun set(k: Int, m: Machine, bar: Int, v: Int) { m.song[bar] = v; NativeEngine.arrange(k, bar, v) }
    for ((k, offset, v) in Song.barClip) Song.machines[k]?.let { set(k, it, at + offset, v) }
    // Remove the leftover tail of any block the paste cut through.
    Song.machines.forEachIndexed { k, m ->
        var bar = at + length
        while (m != null && bar < 64 && m.song[bar] >= 0 && m.song[bar] % 8 > 0 &&
            m.song[bar - 1] != m.song[bar] - 1) set(k, m, bar++, -1)
    }
    Song.select(at, at + length - 1)
}

@Composable
private fun Timeline() {
    val context = LocalContext.current
    val pos = playhead()
    val across = rememberScrollState()
    var lane by remember { mutableIntStateOf(0) }
    val used = Song.machines.indices.filter { Song.machines[it] != null }
    if (used.isEmpty()) { Text("Add a machine in the Rack."); return }
    val picked = if (lane in used) lane else used.first()
    val m = Song.machines[picked] ?: return
    val filled = m.cells.keys.map { it / 768 }.toSet()
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Dial("SWING", "${(Song.swing * 100).roundToInt()}%", Song.swing * 2, Cyan, Modifier.width(72.dp),
            { Song.swing = it / 2; NativeEngine.swing(Song.swing) }, {}, true)
        PadButton("LOOP", Song.loop, Cyan) { Song.loop = !Song.loop; Song.region() }
        PadButton("COPY", false, Cyan) { copyBars(context) }
        PadButton("PASTE", false, Cyan) { pasteBars(context, Song.startBar) }
        PadButton("REPEAT", false, Cyan) { copyBars(context); pasteBars(context, Song.endBar + 1) }
        NeonText(" bars ${Song.startBar + 1}-${Song.endBar + 1}   ", Color.White, 11)
        NeonText("${m.name} pattern ", accents(m.type).first, 12)
        for (p in 0 until 64) PadButton(if (p in filled) "${p + 1} •" else "${p + 1}", m.pattern == p, accents(m.type).first) {
            m.pattern = p; NativeEngine.select(picked, p)
        }
    }
    val barPx = with(LocalDensity.current) { 48.dp.toPx() }
    val lanePx = with(LocalDensity.current) { 40.dp.toPx() }
    val measure = rememberTextMeasurer()
    LaunchedEffect(if (pos < 0) -1 else pos / 16) {
        val x = (pos / 16 * barPx).toInt()
        if (Song.songMode && pos >= 0 && (x < across.value || x > across.value + across.viewportSize - barPx))
            across.scrollTo(x)
    }
    Row(Modifier.verticalScroll(rememberScrollState())) {
        Column(Modifier.width(100.dp)) {
            Spacer(Modifier.height(20.dp))
            for (k in used) Box(Modifier.fillMaxWidth().height(40.dp).background(if (k == picked) Head else Off)
                .clickable { lane = k }.padding(4.dp), contentAlignment = Alignment.CenterStart) {
                Song.machines[k]?.let { NeonText("${k + 1} ${it.name}", accents(it.type).first, 11) }
            }
        }
        Box(Modifier.weight(1f).horizontalScroll(across)) {
            Canvas(Modifier.width(48.dp * 64).height(20.dp + 40.dp * used.size).pointerInput(used) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val top = 20.dp.toPx()
                    val bar = (down.position.x / barPx).toInt().coerceIn(0, 63)
                    if (down.position.y < top) {  // the ruler selects bars
                        down.consume()
                        Song.select(bar, bar)
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            val other = (c.position.x / barPx).toInt().coerceIn(0, 63)
                            Song.select(minOf(bar, other), maxOf(bar, other))
                            if (!c.pressed) break
                        }
                        return@awaitEachGesture
                    }
                    val k = used.getOrNull(((down.position.y - top) / lanePx).toInt()) ?: return@awaitEachGesture
                    val machine = Song.machines[k] ?: return@awaitEachGesture
                    fun set(b: Int, v: Int) { machine.song[b] = v; NativeEngine.arrange(k, b, v) }
                    val touched = machine.song[bar]
                    if (touched < 0) {
                        if (waitForUpOrCancellation() != null) { lane = k; toggleBlock(context, k, machine, bar) }
                        return@awaitEachGesture
                    }
                    down.consume()
                    lane = k
                    var start = bar - touched % 8
                    val pattern = touched / 8
                    var length = 0
                    while (start + length < 64 && machine.song[start + length] == pattern * 8 + length) length++
                    val origin = start
                    var dragged = false
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        val dx = c.position.x - down.position.x
                        if (!dragged && abs(dx) > viewConfiguration.touchSlop) { dragged = true; History.mark() }
                        val to = (origin + (dx / barPx).roundToInt()).coerceIn(0, 64 - length)
                        if (dragged && to != start &&
                            (to until to + length).all { machine.song[it] < 0 || it in start until start + length }) {
                            for (b in start until start + length) set(b, -1)
                            for (n in 0 until length) set(to + n, pattern * 8 + n)
                            start = to
                        }
                        if (!c.pressed) break
                    }
                    if (!dragged) { History.mark(); for (b in start until start + length) set(b, -1) }
                }
            }) {
                val top = 20.dp.toPx()
                for ((row, k) in used.withIndex()) {
                    val machine = Song.machines[k] ?: continue
                    val y = top + row * lanePx
                    drawRect(if (k == picked) Color(0xFF2B2B38) else Color(0xFF1C1C26), Offset(0f, y), Size(size.width, lanePx - 2))
                    for (b in 0 until 64) {
                        val v = machine.song[b]
                        if (v < 0) continue
                        val first = v % 8 == 0
                        drawRect(accents(machine.type).first.copy(alpha = .75f),
                            Offset(b * barPx + if (first) 2f else -1f, y + 3), Size(barPx - 1, lanePx - 8))
                        if (first) drawText(measure, "P${v / 8 + 1}", Offset(b * barPx + 8, y + 8),
                            TextStyle(color = Color.Black, fontSize = 12.sp))
                    }
                }
                for (b in 0 until 64) {
                    drawRect(if (b % 4 == 0) Head else Off, Offset(b * barPx, top), Size(1f, size.height))
                    drawText(measure, "${b + 1}", Offset(b * barPx + 3, 0f), TextStyle(color = Color.White, fontSize = 10.sp))
                }
                drawRect((if (Song.loop) Cyan else Color.White).copy(alpha = .18f), Offset(Song.startBar * barPx, 0f),
                    Size((Song.endBar - Song.startBar + 1) * barPx, size.height))
                if (Song.songMode && pos >= 0) drawRect(Color.White, Offset(pos * barPx / 16, 0f), Size(3f, size.height))
            }
        }
    }
}

// Peak level from -48 to 0 dB; red when close to the limiter.
@Composable
private fun Meter(k: Int) {
    var level by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(k) { while (true) withFrameNanos { level = NativeEngine.level(k) } }
    Canvas(Modifier.fillMaxWidth().height(8.dp).background(Color.Black)) {
        val x = ((20 * log10(maxOf(level, .0001f)) + 48) / 48).coerceIn(0f, 1f)
        drawRect(if (level > .9f) Color.Red else if (level > .5f) Color.Yellow else Color(0xFF3DFF6E),
            size = Size(x * size.width, size.height))
    }
}

@Composable
private fun Mixer() {
    Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Panel("MASTER", Color.White, Modifier.width(80.dp)) { Meter(-1) }
        Song.machines.forEachIndexed { k, m ->
            if (m != null) Panel("${k + 1} ${m.name}", accents(m.type).first, Modifier.width(104.dp)) {
                Meter(k)
                Knob(k, m, 10, Modifier.fillMaxWidth(), "LEVEL")
                Knob(k, m, 11, Modifier.fillMaxWidth(), "PAN")
                Knob(k, m, 72, Modifier.fillMaxWidth(), "REVERB")
                Knob(k, m, 73, Modifier.fillMaxWidth(), "DUCK")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Toggle(k, m, 12, "M", Color(0xFFFF5A5A))
                    Toggle(k, m, 13, "S", Color(0xFFFFE04D))
                }
            }
        }
    }
}

@Composable
private fun FileMenu() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { Project.save(context, it) }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { play(false); Project.open(context, it) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if (uri != null) scope.launch {
            toast(context, withContext(Dispatchers.IO) { Project.exportWav(context, uri) })
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Start a new song?") },
        text = { Text("Anything you have not saved with Save as will be lost.") },
        confirmButton = { TextButton({ confirm = false; play(false); Project.newSong(context) }) { Text("New song") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    Box {
        OutlinedButton({ expanded = true }) { Text("File") }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text("New song") }, { expanded = false; confirm = true })
            DropdownMenuItem({ Text("Save as") }, { expanded = false; save.launch("song.rackdaw.zip") })
            DropdownMenuItem({ Text("Open") }, { expanded = false; open.launch(arrayOf("*/*")) })
            DropdownMenuItem({ Text("Export WAV") }, { expanded = false; export.launch("song.wav") })
        }
    }
}

// Play triangle (0), stop square (1), record off (2) and on (3).
@Composable
fun Transport(icon: Int, click: () -> Unit) {
    Canvas(Modifier.size(34.dp, 30.dp).clickable(onClick = click).padding(7.dp)) {
        val d = size.minDimension
        when (icon) {
            0 -> drawPath(Path().apply { moveTo(2f, 0f); lineTo(d, d / 2); lineTo(2f, d); close() }, Color(0xFF3DFF6E))
            1 -> drawRect(Color(0xFFFF3B3B), size = Size(d, d))
            else -> {
                drawCircle(if (icon == 3) Color(0xFFFF3B3B) else Color(0xFF8A2020), d / 2)
                if (icon == 3) drawCircle(Color.White, d / 2 + 4, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

// Side rail: swipe up or down (or tap an arrow) to move between synth screens.
@Composable
private fun Rail(flip: (Int) -> Unit) {
    val go by rememberUpdatedState(flip)
    Box(Modifier.width(30.dp).fillMaxHeight().pointerInput(Unit) {
        var total = 0f
        detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = {
            if (total < -40.dp.toPx()) go(1) else if (total > 40.dp.toPx()) go(-1)
        }) { change, amount -> change.consume(); total += amount }
    }) {
        Ear()
        Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.clickable { go(-1) }.padding(8.dp)) { NeonText("▲", Color.White, 14) }
            Box(Modifier.clickable { go(1) }.padding(8.dp)) { NeonText("▼", Color.White, 14) }
        }
    }
}
