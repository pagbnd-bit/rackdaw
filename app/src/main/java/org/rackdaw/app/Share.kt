package org.rackdaw.app

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// One WAV per machine, zipped. Others are muted, not removed, so the kick still ducks.
private fun exportStems(context: Context, uri: Uri): String = runCatching {
    ZipOutputStream(context.contentResolver.openOutputStream(uri, "wt")!!).use { zip ->
        Song.machines.forEachIndexed { k, m ->
            if (m != null) {
                val pcm = NativeEngine.bounce(k)
                check(pcm.isNotEmpty())
                zip.putNextEntry(ZipEntry("${k + 1}-${m.name}.wav"))
                zip.write(Project.wav(pcm)); zip.closeEntry()
            }
        }
    }
    "Stems exported"
}.getOrDefault("Export failed. Is anything in the Song view?")

private fun songs(context: Context) = File(context.filesDir, "songs").apply { mkdirs() }

// Menu entries for My songs, MIDI and stems, with their dialogs.
@Composable
fun ShareMenu() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf("") }
    val stems = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { toast(context, withContext(Dispatchers.IO) { exportStems(context, uri) }) }
    }
    val midiOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")) { uri ->
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(midiBytes()) } }
            .onSuccess { toast(context, "MIDI exported") }.onFailure { toast(context, "MIDI export failed") }
    }
    val midiIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            importMidi(context, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        }.onSuccess { toast(context, "Added $it machines") }.onFailure { toast(context, "Not a MIDI file I can read") }
    }
    Box {
        PadButton("SONGS", menu, Cyan) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("Save to My songs") }, { menu = false; naming = true })
            DropdownMenuItem({ Text("My songs") }, { menu = false; listing = true })
            DropdownMenuItem({ Text("Import MIDI") }, { menu = false; midiIn.launch(arrayOf("*/*")) })
            DropdownMenuItem({ Text("Export MIDI") }, { menu = false; midiOut.launch("${Song.name}.mid") })
            DropdownMenuItem({ Text("Export stems (zip)") }, { menu = false; stems.launch("${Song.name}-stems.zip") })
        }
    }
    if (naming) {
        var name by remember { mutableStateOf(Song.name) }
        val clean = name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim()
        val exists = File(songs(context), "$clean.zip").exists()
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Song name") },
            text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true) },
            confirmButton = { TextButton({
                if (clean.isNotEmpty()) {
                    Song.name = clean
                    Project.save(context, Uri.fromFile(File(songs(context), "$clean.zip")))
                    naming = false
                }
            }) { Text(if (exists) "Replace" else "Save") } },
            dismissButton = { TextButton({ naming = false }) { Text("Cancel") } })
    }
    if (listing) AlertDialog(
        onDismissRequest = { listing = false },
        title = { Text("My songs, newest first") },
        text = {
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                var files by remember { mutableStateOf(songs(context).listFiles().orEmpty().sortedByDescending { it.lastModified() }) }
                if (files.isEmpty()) Text("Nothing saved yet")
                for (f in files) Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({
                        History.clear(); Project.open(context, Uri.fromFile(f)); listing = false
                    }, Modifier.weight(1f)) { Text(f.nameWithoutExtension) }
                    TextButton({
                        if (removing == f.name) { f.delete(); files = files - f; removing = "" } else removing = f.name
                    }) { Text(if (removing == f.name) "Confirm" else "Delete") }
                }
            }
        },
        confirmButton = { TextButton({ listing = false }) { Text("Close") } })
}
