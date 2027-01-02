package org.rackdaw.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val Sources = listOf("Off", "LFO", "Filter env", "Velocity", "Key", "Amp env")
private val Targets = listOf("Wave A", "Wave B", "Cutoff", "Pitch", "Level", "FM")

// WaveSynth's table loader and its four modulation routes (knobs 60..71: source, target, amount).
@Composable
fun WaveExtras(k: Int, m: Machine, color: Color) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Song.importSample(context, k, 0, uri)
            .also { Song.loadBank(context, k, m) }
    }
    fun set(i: Int, v: Float) { History.mark(); m.params[i] = v; NativeEngine.param(k, i, v) }

    @Composable
    fun Choice(i: Int, names: List<String>) {
        var open by remember { mutableStateOf(false) }
        Box {
            PadButton(names[m.params[i].toInt().coerceIn(0, names.size - 1)], false, color) { open = true }
            DropdownMenu(open, { open = false }) {
                names.forEachIndexed { n, name -> DropdownMenuItem({ Text(name) }, { open = false; set(i, n.toFloat()) }) }
            }
        }
    }
    Panel("TABLE", color, Modifier.width(120.dp)) {
        NeonText(if (m.samples[0].isEmpty()) "Built-in" else "Imported", Color.White, 11)
        PadButton("LOAD WAV", false, color) { pick.launch(arrayOf("audio/*")) }
        if (m.samples[0].isNotEmpty()) PadButton("BUILT-IN", false, color) {
            History.mark(); m.samples[0] = ""; Song.loadBank(context, k, m)
        }
    }
    Panel("MOD MATRIX", color, Modifier.width(260.dp)) {
        for (route in 0 until 4) Row(verticalAlignment = Alignment.CenterVertically) {
            val base = 60 + route * 3
            Box(Modifier.width(96.dp)) { Choice(base, Sources) }
            Box(Modifier.width(80.dp)) { Choice(base + 1, Targets) }
            Knob(k, m, base + 2, Modifier.width(52.dp), "AMT")
        }
    }
}
