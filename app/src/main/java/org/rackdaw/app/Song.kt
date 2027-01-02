package org.rackdaw.app

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

const val SYNTH = 1
const val DRUMS = 2
const val PCM = 3
const val BASS = 4
const val STRINGS = 5
const val AUDIO = 6
const val WAVE = 7
val MasterControls = listOf(
    Control("Low", -12f, 12f, 0f), Control("Mid", -12f, 12f, 0f), Control("High", -12f, 12f, 0f),
    Control("Compress", 0f, 1f, 0f), Control("Reverb", 0f, 1f, 0f), Control("Volume", 0f, 1.5f, 1f),
)

class Control(val name: String, val min: Float, val max: Float, val default: Float)
// Order must match params.h.
val Controls = listOf(
    Control("Cutoff", 100f, 8000f, 3000f), Control("Resonance", 0f, 1f, 0f),
    Control("Attack", .005f, 2f, .005f), Control("Decay", .01f, 2f, .2f),
    Control("Sustain", 0f, 1f, 1f), Control("Release", .01f, 3f, .15f),
    Control("Osc 2", 0f, 1f, 0f), Control("Osc 2 pitch", -12f, 12f, 0f),
    Control("LFO rate", .1f, 20f, 4f), Control("LFO depth", 0f, 1f, 0f),
    Control("Level", 0f, 1.5f, 1f), Control("Pan", -1f, 1f, 0f),
    Control("Mute", 0f, 1f, 0f), Control("Solo", 0f, 1f, 0f),
    Control("Effect 1", 0f, 6f, 0f), Control("A", 0f, 1f, .5f), Control("B", 0f, 1f, .5f),
    Control("Effect 2", 0f, 6f, 0f), Control("A", 0f, 1f, .5f), Control("B", 0f, 1f, .5f),
    Control("FM", 0f, 1f, 0f), Control("Unison", 0f, 1f, 0f),
    Control("Bend", -12f, 12f, 0f), Control("Filter type", 0f, 3f, 0f),
    Control("Env mod", 0f, 1f, .5f), Control("Accent", 0f, 1f, .5f), Control("Wave", 0f, 1f, 0f),
) + List(8) { Control("Volume", 0f, 1.5f, 1f) } + List(8) { Control("Tune", -12f, 12f, 0f) } +
    List(8) { Control("Decay", 0f, 1f, 1f) } + listOf(Control("Wave A", 0f, 1f, .66f),
    Control("Wave B", 0f, 1f, 1f), Control("LFO to wave", 0f, 1f, 0f), Control("Sub", 0f, 1f, 0f),
    Control("Env attack", .005f, 2f, .005f), Control("Env decay", .01f, 3f, .4f), Control("Env sustain", 0f, 1f, 0f),
    Control("Env release", .01f, 3f, .3f), Control("Env amount", -1f, 1f, 0f)) +
    List(12) { i -> if (i % 3 == 2) Control("Amount", -1f, 1f, 0f) else Control("Route", 0f, 5f, 0f) } +
    listOf(Control("Reverb send", 0f, 1f, 0f), Control("Duck", 0f, 1f, 0f))

class Machine(val type: Int) {
    val cells = mutableStateMapOf<Int, Int>()  // only filled cells; index = step * 6 + note
    val song = mutableStateListOf<Int>().apply { repeat(64) { add(-1) } }  // pattern * 8 + bar
    val lengths = mutableStateListOf<Int>().apply { repeat(64) { add(1) } }
    val params = mutableStateListOf<Float>().apply { addAll(Controls.map { it.default }) }
    val samples = mutableStateListOf<String>().apply { repeat(8) { add("") } }  // file names
    val auto = mutableStateMapOf<Int, Float>()  // key = knob * POINTS + position
    var pattern by mutableIntStateOf(0)
    val name get() = when (type) { SYNTH -> "SubSynth"; PCM -> "PCMSynth"; BASS -> "BassLine"; STRINGS -> "StringSynth"; AUDIO -> "AudioTrack"; WAVE -> "WaveSynth"; else -> "Drums" }
}

const val POINTS = 9216  // automation positions per knob, as in rack.h
const val SONG_AT = 8192

class Clip(val type: Int, val length: Int, val cells: Map<Int, Int>, val auto: Map<Int, Float>)

// offset: hundredths of a step after the grid line
fun noteCell(note: Int, length: Int, velocity: Int, offset: Int = 0) =
    note or (length shl 8) or (velocity shl 16) or (offset shl 24)

object Song {
    val machines = mutableStateListOf<Machine?>().apply { repeat(14) { add(null) } }
    var tempo by mutableFloatStateOf(120f)
    var clip by mutableStateOf<Clip?>(null)
    var recording by mutableStateOf(false)
    val master = mutableStateListOf<Float>().apply { addAll(MasterControls.map { it.default }) }
    var noteClip by mutableStateOf(emptyList<Triple<Int, Int, Int>>())
    var chord by mutableIntStateOf(0)  // index into ChordShapes
    var playKey by mutableIntStateOf(0)
    var playScale by mutableIntStateOf(0)
    val customNotes = mutableStateListOf(0, 2, 4, 5, 7, 9, 11)
    val chordChoice = mutableStateMapOf<String, String>()  // play screen button -> chosen chord
    var collapsed by mutableStateOf(false)
    var quantize by mutableStateOf(true)  // snap recorded notes to the grid
    var free by mutableStateOf(false)  // drag notes between grid lines
    var startBar by mutableIntStateOf(0)  // first selected bar on SEQ; playback starts there
    var endBar by mutableIntStateOf(0)
    var loop by mutableStateOf(false)
    var metronome by mutableStateOf(false)
    var countIn by mutableStateOf(false)
    fun region() = NativeEngine.region(startBar, endBar, loop)
    fun select(from: Int, to: Int) { startBar = from; endBar = to; region() }
    var barClip = emptyList<Triple<Int, Int, Int>>()  // machine slot, bar within the copy, value
    var barClipLength by mutableIntStateOf(0)
    var name by mutableStateOf("song")
    var swing by mutableFloatStateOf(0f)
    var ghost by mutableStateOf(false)
    var focus = 0  // machine that MIDI plays
    var zoomX by mutableIntStateOf(40)  // piano roll: dp per step and per note
    var zoomY by mutableIntStateOf(26)
    var playing by mutableStateOf(false)
    var songMode by mutableStateOf(false)

    fun put(context: Context, k: Int, m: Machine?) {
        NativeEngine.type(k, 0)
        NativeEngine.clear(k)
        machines[k] = m
        for (c in 0 until 8) loadSample(context, k, c, if (m?.type == DRUMS || m?.type == AUDIO) m.samples[c] else "")
        if (m?.type == PCM || m?.type == WAVE) loadBank(context, k, m) else NativeEngine.bank(k, null, null)
        if (m == null) return
        m.cells.forEach { (i, v) -> NativeEngine.cell(k, i, v) }
        m.song.forEachIndexed { i, v -> NativeEngine.arrange(k, i, v) }
        m.params.forEachIndexed { i, v -> NativeEngine.param(k, i, v) }
        m.auto.forEach { (i, v) -> NativeEngine.automate(k, i, v) }
        m.lengths.forEachIndexed { i, v -> NativeEngine.length(k, i, v) }
        NativeEngine.select(k, m.pattern)
        NativeEngine.type(k, m.type)
    }

    fun loadSample(context: Context, k: Int, channel: Int, name: String) {
        if (name.startsWith("kit:")) {
            val id = name.drop(4).toIntOrNull()
            if (id != null && id in KitSounds.indices) NativeEngine.kit(k, channel, id)
            return
        }
        val wav = if (name.isEmpty()) null
            else runCatching { readWav(File(context.filesDir, name).readBytes()) }.getOrNull()
        NativeEngine.sample(k, channel, wav?.first, wav?.second ?: 48000)
    }

    private var cached: Pair<String, Sf2>? = null
    fun soundFont(context: Context, name: String): Sf2 = cached?.takeIf { it.first == name }?.second
        ?: Sf2(File(context.filesDir, name).readBytes()).also { cached = name to it }

    fun loadBank(context: Context, k: Int, m: Machine) {
        val name = m.samples[0]
        val bank = if (name.isEmpty()) null else runCatching {
            if (m.type == WAVE) {  // a wavetable: up to 64 frames of 2048; a shorter file is one cycle
                val d = readWav(File(context.filesDir, name).readBytes()).first
                val table = if (d.size >= 2048) d.copyOf(minOf(64, d.size / 2048) * 2048)
                    else FloatArray(2048) { d[it * d.size / 2048] }
                BankData(table, FloatArray(0))
            } else if (name.endsWith(".sf2")) soundFont(context, name).load(m.samples[1].toIntOrNull() ?: 0)
            else readWav(File(context.filesDir, name).readBytes()).let { (d, rate) ->
                BankData(d, floatArrayOf(0f, 127f, 0f, 127f, 60f, 0f, 1f, 0f, d.size.toFloat(), 0f, 0f, rate.toFloat(), 0f))
            }
        }.onFailure { toast(context, "That sound could not be loaded") }.getOrNull()
        NativeEngine.bank(k, bank?.data, bank?.zones)
    }

    fun importBank(context: Context, k: Int, uri: Uri) {
        val m = machines[k] ?: return
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            require(bytes.size <= 64_000_000)
            val isFont = bytes.size > 12 && String(bytes, 8, 4) == "sfbk"
            if (isFont) Sf2(bytes) else readWav(bytes)
            val name = "sample-${UUID.randomUUID()}.${if (isFont) "sf2" else "wav"}"
            File(context.filesDir, name).writeBytes(bytes)
            History.mark()
            m.samples[0] = name
            m.samples[1] = "0"
            loadBank(context, k, m)
        }.onFailure { toast(context, "Use an .sf2 up to 64 MB or a WAV up to 10 MB") }
    }

    // Copies the chosen file into the app so it is still there next time.
    fun importSample(context: Context, k: Int, channel: Int, uri: Uri) {
        val m = machines[k] ?: return
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            readWav(bytes)
            val name = "sample-${UUID.randomUUID()}.wav"
            File(context.filesDir, name).writeBytes(bytes)
            History.mark()
            m.samples[channel] = name
            loadSample(context, k, channel, name)
        }.onFailure { toast(context, "Use a PCM or float WAV up to 10 MB") }
    }
}

// Mono samples and sample rate. Handles 8/16/24/32-bit PCM and 32-bit float.
fun readWav(bytes: ByteArray): Pair<FloatArray, Int> {
    require(bytes.size in 44..40_000_000 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE")
    val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var at = 12; var format = 0; var channels = 0; var rate = 0; var bits = 0
    while (at + 8 <= bytes.size) {
        val id = String(bytes, at, 4)
        val size = b.getInt(at + 4)
        require(size >= 0)
        if (id == "fmt ") {
            format = b.getShort(at + 8).toInt() and 0xffff
            channels = b.getShort(at + 10).toInt()
            rate = b.getInt(at + 12)
            bits = b.getShort(at + 22).toInt()
            if (format == 0xfffe) format = b.getShort(at + 32).toInt()
        } else if (id == "data") {
            require(channels in 1..8 && rate in 4000..192000 && bits in listOf(8, 16, 24, 32))
            require(format == 1 || (format == 3 && bits == 32))
            val width = bits / 8
            val frames = minOf(size, bytes.size - at - 8) / (width * channels)
            fun value(p: Int) = when {
                format == 3 -> b.getFloat(p)
                width == 1 -> ((bytes[p].toInt() and 255) - 128) / 128f
                else -> {
                    var v = 0
                    for (i in 0 until width) v = v or ((bytes[p + i].toInt() and 255) shl (8 * i + 32 - bits))
                    v / 2147483648f
                }
            }
            return FloatArray(frames) { f ->
                var sum = 0f
                for (c in 0 until channels) sum += value(at + 8 + (f * channels + c) * width)
                sum / channels
            } to rate
        }
        at += 8 + size + (size and 1)
    }
    error("No audio data")
}

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

object Project {
    private var loaded = false

    private fun encode() = JSONObject().put("version", 8).put("name", Song.name).put("tempo", Song.tempo.toDouble()).put("swing", Song.swing.toDouble())
        .put("master", JSONArray(Song.master.toList()))
        .put("machines", JSONArray().apply {
            Song.machines.forEachIndexed { k, m ->
                if (m != null) put(JSONObject().put("auto", JSONArray(m.auto.flatMap { listOf<Any>(it.key, it.value.toDouble()) })).put("lengths", JSONArray(m.lengths.toList())).put("slot", k).put("type", m.type)
                    .put("cells", JSONArray(m.cells.flatMap { listOf(it.key, it.value) })).put("song", JSONArray(m.song.toList()))
                    .put("params", JSONArray(m.params.toList())).put("samples", JSONArray(m.samples.toList())))
            }
        }).toString()

    private fun ints(a: JSONArray, size: Int, empty: Int) =
        List(size) { if (it < a.length()) a.getInt(it) else empty }

    // Before version 5 there were eight one-bar patterns, and the song held pattern numbers.
    private fun machine(type: Int, cells: Map<Int, Int>, song: List<Int>, params: List<Float>,
                        lengths: List<Int>? = null) = Machine(type).also { m ->
        require(type in SYNTH..WAVE)
        val old = lengths == null
        cells.forEach { (i, v) -> if (i in 0 until 49152 && v > 0) m.cells[i] = v }
        song.forEachIndexed { i, v -> if (v >= 0) m.song[i] = (if (old) v * 8 else v).coerceAtMost(511) }
        lengths?.forEachIndexed { i, v -> m.lengths[i] = v.coerceIn(1, 8) }
        params.forEachIndexed { i, v -> m.params[i] = v.coerceIn(Controls[i].min, Controls[i].max) }
    }

    // Before version 7: one value per step (a note number or a drum mask), in a full list.
    private fun upgrade(type: Int, dense: List<Int>, eightPatterns: Boolean) = buildMap {
        dense.forEachIndexed { i, v ->
            val step = if (eightPatterns) i / 16 * 128 + i % 16 else i
            if (v > 0) put(step * 6, if (type == SYNTH) noteCell(v.coerceAtMost(127), 1, 100) else v.coerceAtMost(255))
        }
    }

    fun newSong(context: Context) {
        for (k in 0 until 14) Song.put(context, k, null)
        Song.put(context, 0, Machine(SYNTH))
        Song.put(context, 1, Machine(DRUMS))
        Song.name = "song"
        Song.tempo = 120f; NativeEngine.tempo(120f)
        Song.swing = 0f; NativeEngine.swing(0f)
        MasterControls.forEachIndexed { i, c -> Song.master[i] = c.default; NativeEngine.master(i, c.default) }
        Song.loop = false; Song.select(0, 0)
        History.clear()
    }

    // Parses everything before changing the song. Versions 1 to 3 had one synth and one drum machine.
    private fun decode(context: Context, text: String) {
        val o = JSONObject(text)
        val version = o.getInt("version")
        require(version in 1..8) { "Unsupported project version" }
        val found = arrayOfNulls<Machine>(14)
        if (version >= 4) {
            val list = o.getJSONArray("machines")
            for (n in 0 until list.length()) {
                val j = list.getJSONObject(n)
                val p = j.getJSONArray("params")
                val new = version >= 5
                val type = j.getInt("type")
                val a = j.getJSONArray("cells")
                val cells = if (version >= 7) (0 until a.length() / 2).associate { a.getInt(2 * it) to a.getInt(2 * it + 1) }
                    else upgrade(type, ints(a, if (new) 8192 else 128, 0), !new)
                val m = machine(type, cells,
                    ints(j.getJSONArray("song"), if (new) 64 else 32, -1), List(p.length().coerceAtMost(Controls.size)) { p.getDouble(it).toFloat() },
                    if (new) ints(j.getJSONArray("lengths"), 64, 1) else null)
                j.optJSONArray("auto")?.let { points ->
                    for (i in 0 until points.length() / 2) {
                        val key = points.getInt(2 * i)
                        val knob = key / POINTS
                        if (key >= 0 && knob < 27) m.auto[key] =
                            points.getDouble(2 * i + 1).toFloat().coerceIn(Controls[knob].min, Controls[knob].max)
                    }
                }
                val names = j.getJSONArray("samples")
                for (c in 0 until 8) m.samples[c] = names.getString(c).let { File(it).name }
                found[j.getInt("slot")] = m
            }
        } else {
            val song = if (version == 1) List(64) { -1 } else ints(o.getJSONArray("song"), 64, -1)
            for (t in 0..1) {
                val params = Controls.map { it.default }.toMutableList()
                if (version == 3) {
                    val p = o.getJSONArray("params")
                    if (t == 0) for (i in 0 until 14) params[i] = p.getDouble(i).toFloat()
                    else for (i in 0 until 4) params[10 + i] = p.getDouble(14 + i).toFloat()
                } else if (t == 0) params[0] = o.getDouble("cutoff").toFloat()
                val cells = ints(o.getJSONArray(if (t == 0) "steps" else "hits"), 128, 0)
                found[t] = machine(t + 1, upgrade(t + 1, cells, true), song.subList(t * 32, t * 32 + 32), params)
            }
        }
        Song.tempo = o.getDouble("tempo").toFloat().coerceIn(60f, 200f)
        NativeEngine.tempo(Song.tempo)
        val saved = o.optJSONArray("master")
        MasterControls.forEachIndexed { i, c ->
            Song.master[i] = (saved?.optDouble(i, c.default.toDouble())?.toFloat() ?: c.default).coerceIn(c.min, c.max)
            NativeEngine.master(i, Song.master[i])
        }
        Song.swing = o.optDouble("swing", 0.0).toFloat().coerceIn(0f, .5f)
        NativeEngine.swing(Song.swing)
        Song.name = o.optString("name", "song")
        History.clear()
        for (k in 0 until 14) Song.put(context, k, found[k])
    }

    fun restore(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.filesDir, "autosave.json")
        if (file.exists()) runCatching { decode(context, file.readText()) }.onSuccess { return }.onFailure {
            file.copyTo(File(context.filesDir, "autosave.bad.json"), overwrite = true)
            toast(context, "Could not restore the last song")
        }
        Song.put(context, 0, Machine(SYNTH))
        Song.put(context, 1, Machine(DRUMS))
    }

    private var written = ""

    // Called every few seconds and on leaving; writes only when something changed.
    fun autosave(context: Context) {
        if (!loaded) return
        runCatching {
            val text = encode()
            if (text == written) return
            val temp = File(context.filesDir, "autosave.tmp")
            temp.writeText(text)
            check(temp.renameTo(File(context.filesDir, "autosave.json")))
            written = text
        }.onFailure { toast(context, "Autosave failed") }
    }

    // A project file is a zip: song.json plus the WAVs it uses.
    fun save(context: Context, uri: Uri) {
        runCatching {
            ZipOutputStream(context.contentResolver.openOutputStream(uri, "wt")!!).use { zip ->
                fun add(name: String, data: ByteArray) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
                }
                add("song.json", encode().toByteArray())
                Song.machines.flatMap { it?.samples?.toList().orEmpty() }.filter { it.startsWith("sample-") }
                    .distinct().forEach { add(it, File(context.filesDir, it).readBytes()) }
            }
        }.onSuccess { toast(context, "Saved") }.onFailure { toast(context, "Save failed") }
    }

    // Also opens the plain JSON files saved by earlier versions.
    fun open(context: Context, uri: Uri) {
        runCatching {
            val input = BufferedInputStream(context.contentResolver.openInputStream(uri)!!)
            input.use {
                input.mark(2)
                val isZip = input.read() == 'P'.code && input.read() == 'K'.code
                input.reset()
                if (!isZip) decode(context, input.reader().readText())
                else openZip(context, ZipInputStream(input))
            }
        }.onFailure { toast(context, "That file could not be opened") }
    }

    private fun openZip(context: Context, zip: ZipInputStream) {
        var json: String? = null
        var total = 0
        val safe = Regex("sample-[0-9a-f-]+\\.(wav|sf2)")  // no paths from the file are trusted
        while (true) {
            val entry = zip.nextEntry ?: break
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(65536)
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                total += n
                require(total <= 100_000_000) { "Project too large" }
                out.write(buffer, 0, n)
            }
            if (entry.name == "song.json") json = out.toString("UTF-8")
            else if (safe.matches(entry.name)) {
                val file = File(context.filesDir, entry.name)
                if (!file.exists()) file.writeBytes(out.toByteArray())
            }
        }
        decode(context, requireNotNull(json))
    }

    // Returns a message for the user. Runs off the main thread.
    fun wav(pcm: ShortArray): ByteArray {
        val data = pcm.size * 2
        val wav = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(2).putInt(48000).putInt(192000).putShort(4).putShort(16)
        wav.put("data".toByteArray()).putInt(data)
        for (s in pcm) wav.putShort(s)
        return wav.array()
    }

    // Returns a message for the user. Runs off the main thread. With LOOP on, only that section.
    fun exportWav(context: Context, uri: Uri): String = runCatching {
        val pcm = NativeEngine.bounce(-1)
        check(pcm.isNotEmpty())
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(wav(pcm)) }
        "Exported"
    }.getOrDefault("Export failed. Is anything in the Song view?")
}
