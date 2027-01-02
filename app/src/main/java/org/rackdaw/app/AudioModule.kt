package org.rackdaw.app

import android.Manifest
import android.content.pm.PackageManager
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
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

// One WAV that starts wherever this machine's block sits in the song. Takes are recorded from bar 1.
@Composable
fun AudioModule(k: Int, m: Machine) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stop = remember { AtomicBoolean(false) }
    var recording by remember { mutableStateOf(false) }
    var trim by remember { mutableFloatStateOf(.12f) }  // start of each take to cut, in seconds
    DisposableEffect(Unit) { onDispose { stop.set(true) } }
    var editing by remember { mutableStateOf<Pair<FloatArray, Int>?>(null) }

    // Puts the hit that starts the file in pattern 1, and places it at bar 1 if it is nowhere yet.
    fun use(name: String) {
        History.mark()
        m.samples[0] = name
        Song.loadSample(context, k, 0, name)
        m.cells[0] = 1; NativeEngine.cell(k, 0, 1)
        if (m.song.all { it < 0 }) { m.song[0] = 0; NativeEngine.arrange(k, 0, 0) }
    }
    fun transport(on: Boolean) { Song.playing = on; NativeEngine.playing(on) }
    fun record() = scope.launch {
        stop.set(false); recording = true
        transport(false)
        if (!Song.songMode) { Song.songMode = true; NativeEngine.songMode(true) }
        use("")  // silence the old take while recording
        delay(150)
        transport(true)
        val take = withContext(Dispatchers.IO) { recordMic(stop, 180) }
        transport(false); recording = false
        val countIn = if (Song.countIn) 16 * 15f / Song.tempo else 0f
        val cut = ((trim + countIn) * MIC_RATE).toInt()
        if (take == null || take.size <= cut) { History.undo(context); toast(context, "Nothing was recorded") }
        else runCatching {
            val name = "sample-${UUID.randomUUID()}.wav"
            File(context.filesDir, name).writeBytes(wavBytes(take.copyOfRange(cut, take.size), MIC_RATE))
            use(name)
            // A new take belongs at the bar it was recorded from.
            for (b in 0 until 64) {
                val v = if (b == Song.startBar) 0 else -1
                m.song[b] = v; NativeEngine.arrange(k, b, v)
            }
        }.onFailure { toast(context, "The take could not be saved") }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) record() else toast(context, "Microphone permission is needed")
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { Song.importSample(context, k, 0, uri); if (m.samples[0].isNotEmpty()) use(m.samples[0]) }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        NeonText("${k + 1}. AUDIO TRACK", accents(m.type).first, 18)
        NeonText(if (recording) "Recording…" else if (m.samples[0].isEmpty()) "No audio yet" else "Audio loaded", Color.White, 12)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PadButton(if (recording) "STOP" else "REC TAKE", recording, Color.Red) {
                if (recording) stop.set(true)
                else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            }
            PadButton("LOAD WAV", false, Color.White) { if (!recording) pick.launch(arrayOf("audio/*")) }
            PadButton("EDIT / MIDI", false, Color.Cyan) {
                if (!recording && m.samples[0].isNotEmpty())
                    editing = runCatching { readWav(File(context.filesDir, m.samples[0]).readBytes()) }
                        .onFailure { toast(context, "Could not open the audio") }.getOrNull()
            }
            Dial("TRIM", "${(trim * 1000).toInt()}ms", trim / .4f, Color.Cyan, Modifier.width(72.dp), { trim = it * .4f }, {}, true)
        }
        NeonText("Use headphones. Move its block on SEQ to change where it starts.", Color.Gray, 11)
    }
    editing?.let { (data, rate) ->
        WaveEditor(data, rate, { result, newRate ->
            runCatching {
                val name = "sample-${UUID.randomUUID()}.wav"
                File(context.filesDir, name).writeBytes(wavBytes(result, newRate))
                use(name)
            }.onFailure { toast(context, "Could not save the audio") }
            editing = null
        }, { editing = null })
    }
}
