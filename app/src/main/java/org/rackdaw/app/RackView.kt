package org.rackdaw.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

// Draws res/drawable*/<name> if that file exists, otherwise the code version. See ASSETS.md.
@Composable
fun Art(name: String, modifier: Modifier, drawn: @Composable (Modifier) -> Unit) {
    val context = LocalContext.current
    val id = remember(name) { context.resources.getIdentifier(name, "drawable", context.packageName) }
    if (id == 0) drawn(modifier)
    else Image(painterResource(id), null, modifier, contentScale = ContentScale.FillBounds)
}

@Composable
private fun Metal(modifier: Modifier) = Art("panel_metal", modifier) { m ->
    Canvas(m) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF4A4E5C), Color(0xFF2A2D38), Color(0xFF1A1C24))))
        var y = 2f
        var n = 0
        while (y < size.height) {  // brushed lines
            drawLine(Color.White.copy(alpha = .02f + (n * 7 % 5) * .008f), Offset(0f, y), Offset(size.width, y), 1f)
            y += 3f; n++
        }
        drawLine(Color.White.copy(alpha = .35f), Offset(0f, 1f), Offset(size.width, 1f), 2f)
        drawLine(Color.Black, Offset(0f, size.height - 1), Offset(size.width, size.height - 1), 3f)
    }
}

@Composable
private fun Screw() = Art("screw", Modifier.size(12.dp)) { m ->
    Canvas(m) {
        drawCircle(Brush.radialGradient(listOf(Color(0xFFE8EAF0), Color(0xFF555a66))))
        val r = size.width * .3f
        drawLine(Color(0xFF15161B), center + Offset(-r, r), center + Offset(r, -r), size.width * .16f)
    }
}

@Composable
fun Ear() = Box(Modifier.width(28.dp).fillMaxHeight()) {
    Art("rack_ear", Modifier.matchParentSize()) { m ->
        Canvas(m) { drawRect(Brush.horizontalGradient(listOf(Color(0xFF22242C), Color(0xFF6B7080), Color(0xFF2B2E38)))) }
    }
    Column(Modifier.matchParentSize().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Screw(); Screw()
    }
}

@Composable
private fun Led(color: Color, lit: Boolean) = Art(if (lit) "led_on" else "led_off", Modifier.size(14.dp)) { m ->
    Canvas(m) {
        if (lit) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .8f), Color.Transparent)))
        drawCircle(if (lit) color else Color(0xFF14161C), size.width * .28f)
        drawCircle(Color.White.copy(alpha = if (lit) .9f else .2f), size.width * .08f, center - Offset(2f, 2f))
    }
}

@Composable
private fun Plate(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(72.dp)) {
        Ear()
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Metal(Modifier.matchParentSize())
            Row(Modifier.matchParentSize().padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp),
                Alignment.CenterVertically, content)
        }
        Ear()
    }
}

@Composable
fun Toggle(k: Int, m: Machine, i: Int, label: String, color: Color) {
    val on = m.params[i] > .5f
    Box(Modifier.size(40.dp).background(if (on) color else Color(0xFF12131A), RoundedCornerShape(6.dp))
        .border(1.dp, color, RoundedCornerShape(6.dp)).clickable {
            History.mark()
            m.params[i] = if (on) 0f else 1f
            NativeEngine.param(k, i, m.params[i])
        }, contentAlignment = Alignment.Center) { NeonText(label, if (on) Color.Black else color, 14) }
}

@Composable
fun Machines(edit: (Int) -> Unit) {
    val context = LocalContext.current
    var removing by remember { mutableIntStateOf(-1) }
    val pos = playhead()
    fun add(k: Int, type: Int) { History.mark(); Song.put(context, k, Machine(type)) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShareMenu()
            NeonText("  ${Song.name}", Color.White, 12)
        }
        Song.machines.forEachIndexed { k, m ->
            Plate {
                NeonText("%02d".format(k + 1), Color(0xFFB0B4C4), 12)
                if (m == null) {
                    NeonText("EMPTY", Color(0xFF777C8C), 14)
                    Spacer(Modifier.weight(1f))
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton({ menu = true }) { Text("+ Add", color = Color.White) }
                        DropdownMenu(menu, { menu = false }) {
                            for ((label, type) in listOf("SubSynth" to SYNTH, "WaveSynth" to WAVE, "Drums" to DRUMS, "PCMSynth" to PCM,
                                "BassLine" to BASS, "StringSynth" to STRINGS, "Audio track" to AUDIO))
                                DropdownMenuItem({ Text(label) }, { menu = false; add(k, type) })
                        }
                    }
                } else {
                    val color = accents(m.type).first
                    // Lit while this machine has something on the current step.
                    val playing = when {
                        pos < 0 -> -1
                        Song.songMode -> m.song[pos / 16]
                        else -> m.pattern * 8 + pos / 16 % m.lengths[m.pattern]
                    }
                    val hit = playing >= 0 && (0 until 6).any { ((playing * 16 + pos % 16) * 6 + it) in m.cells }
                    Led(color, hit && m.params[12] < .5f)
                    Box(Modifier.width(150.dp).background(Color(0xFF07060F), RoundedCornerShape(4.dp)).padding(8.dp)) {
                        NeonText(m.name.uppercase(), color, 16)
                    }
                    Spacer(Modifier.weight(1f))
                    Toggle(k, m, 12, "M", Color(0xFFFF5A5A))
                    Toggle(k, m, 13, "S", Color(0xFFFFE04D))
                    Button({ edit(k) }) { Text("Edit") }
                    TextButton({
                        if (removing == k) { History.mark(); Song.put(context, k, null); removing = -1 } else removing = k
                    }) { Text(if (removing == k) "Confirm" else "Remove", color = Color.White) }
                }
            }
        }
    }
}
