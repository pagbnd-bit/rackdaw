package org.rackdaw.app

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID

// Writes an edited sample as a new file, so Undo can go back to the old one.
private fun saveWave(context: Context, data: FloatArray, rate: Int): String? = runCatching {
    val name = "sample-${UUID.randomUUID()}.wav"
    File(context.filesDir, name).writeBytes(wavBytes(data, rate))
    name
}.onFailure { toast(context, "Could not save the sample") }.getOrNull()

@Composable
fun DrumSound(k: Int, m: Machine) {
    val context = LocalContext.current
    var channel by remember { mutableIntStateOf(0) }
    var menu by remember { mutableIntStateOf(-1) }
    var library by remember { mutableIntStateOf(-1) }
    var editing by remember { mutableStateOf<Pair<FloatArray, Int>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Song.importSample(context, k, channel, uri)
    }
    val names = listOf("KICK", "SNARE", "HAT", "CLAP", "OPEN", "TOM", "RIM", "BELL")
    val color = accents(m.type).first
    Row(Modifier.horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (c in 0 until 8) Panel(names[c], color, Modifier.width(84.dp)) {
            Box {
                PadButton("PLAY", false, color) {
                    Live.press(k, c)  // audition
                }
                TextButton({ menu = c }, Modifier.padding(top = 40.dp)) { Text("Change") }
                DropdownMenu(library == c, { library = -1 }) {
                    KitSounds.forEachIndexed { id, name ->
                        DropdownMenuItem({ Text(name) }, {
                            library = -1
                            History.mark()
                            m.samples[c] = if (id == c) "" else "kit:$id"
                            Song.loadSample(context, k, c, m.samples[c])
                            Live.press(k, c)
                        })
                    }
                }
                DropdownMenu(menu == c, { menu = -1 }) {
                    DropdownMenuItem({ Text("Generated sounds…") }, { menu = -1; library = c })
                    DropdownMenuItem({ Text("Record") }, { menu = -1; channel = c; editing = FloatArray(2) to 48000 })
                    DropdownMenuItem({ Text("Load WAV") }, { menu = -1; channel = c; pick.launch(arrayOf("audio/*")) })
                    if (m.samples[c].startsWith("sample-")) {
                        DropdownMenuItem({ Text("Edit WAV") }, {
                            menu = -1; channel = c
                            editing = runCatching { readWav(File(context.filesDir, m.samples[c]).readBytes()) }.getOrNull()
                        })
                    }
                    if (m.samples[c].isNotEmpty()) {
                        DropdownMenuItem({ Text("Use built-in") }, {
                            menu = -1; History.mark(); m.samples[c] = ""; Song.loadSample(context, k, c, "")
                        })
                    }
                }
            }
            Text(channelName(m, c), maxLines = 1)
            Knob(k, m, 27 + c, Modifier.fillMaxWidth(), "VOL")
            Knob(k, m, 35 + c, Modifier.fillMaxWidth(), "TUNE")
            Knob(k, m, 43 + c, Modifier.fillMaxWidth(), "DECAY")
        }
    }
    editing?.let { (data, rate) ->
        WaveEditor(data, rate, { result, newRate ->
            saveWave(context, result, newRate)?.let {
                History.mark(); m.samples[channel] = it; Song.loadSample(context, k, channel, it)
            }
            editing = null
        }, { editing = null })
    }
}

// PCMSynth: edits its WAV, or a copy of the SoundFont sample nearest middle C.
@Composable
fun EditPcm(k: Int, m: Machine) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<Pair<FloatArray, Int>?>(null) }
    val name = m.samples[0]
    OutlinedButton({ editing = FloatArray(2) to 48000 }) { Text("Record") }
    if (name.isNotEmpty()) OutlinedButton({
        editing = runCatching {
            if (name.endsWith(".wav")) readWav(File(context.filesDir, name).readBytes())
            else {
                val bank = Song.soundFont(context, name).load(m.samples[1].toIntOrNull() ?: 0)
                val z = bank.zones
                val at = (0 until z.size / 13).map { it * 13 }.minByOrNull { Math.abs(z[it + 4] - 60) }!!
                // Playback at note 60 should keep the pitch it had in the SoundFont.
                val ratio = Math.pow(2.0, (60 - z[at + 4]) / 12.0 + z[at + 5] / 1200.0)
                bank.data.copyOfRange(z[at + 7].toInt(), z[at + 8].toInt()) to
                    (z[at + 11] * ratio).toInt().coerceIn(4000, 192000)
            }
        }.onFailure { toast(context, "That sample could not be opened") }.getOrNull()
    }) { Text(if (name.endsWith(".sf2")) "Edit a sample" else "Edit WAV") }
    editing?.let { (data, rate) ->
        WaveEditor(data, rate, { result, newRate ->
            saveWave(context, result, newRate)?.let {
                History.mark(); m.samples[0] = it; m.samples[1] = "0"; Song.loadBank(context, k, m)
            }
            editing = null
        }, { editing = null })
    }
}
