package org.rackdaw.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

fun wavBytes(data: FloatArray, rate: Int): ByteArray {
    val size = data.size * 2
    val b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
    b.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(size)
    for (s in data) b.putShort((s.coerceIn(-1f, 1f) * 32767).toInt().toShort())
    return b.array()
}

// Edits a copy in memory. Nothing changes until "Use".
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaveEditor(source: FloatArray, sourceRate: Int, use: (FloatArray, Int) -> Unit, close: () -> Unit) {
    var rate by remember { mutableIntStateOf(sourceRate) }
    var recording by remember { mutableStateOf(false) }
    val stopFlag = remember { AtomicBoolean(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var data by remember { mutableStateOf(source) }
    val past = remember { mutableStateListOf<Pair<FloatArray, Int>>() }
    var start by remember { mutableFloatStateOf(0f) }
    var end by remember { mutableFloatStateOf(1f) }
    var effect by remember { mutableIntStateOf(1) }
    var a by remember { mutableFloatStateOf(.5f) }
    var b by remember { mutableFloatStateOf(.5f) }
    var player by remember { mutableStateOf<AudioTrack?>(null) }
    fun stop() { player?.release(); player = null }
    DisposableEffect(Unit) { onDispose { stopFlag.set(true); player?.release() } }
    fun change(next: FloatArray, nextRate: Int = rate) {
        if (next.size < 2 || next.size > 9_000_000) return
        stop()
        past.add(data to rate); if (past.size > 8) past.removeAt(0)
        data = next; rate = nextRate
    }
    fun selection() = data.copyOfRange((start * data.size).toInt(), (end * data.size).toInt().coerceAtLeast((start * data.size).toInt()))
    fun play() {
        stop()
        val part = selection()
        if (part.size < 2) return
        runCatching {
            val track = AudioTrack(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(),
                AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                part.size * 4, AudioTrack.MODE_STATIC, 0)
            track.write(part, 0, part.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            player = track
        }
    }
    fun record() {
        stop()
        stopFlag.set(false)
        recording = true
        scope.launch {
            val take = withContext(Dispatchers.IO) { recordMic(stopFlag) }
            recording = false
            if (take == null) toast(context, "The microphone could not be used")
            else { change(take, MIC_RATE); start = 0f; end = 1f }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record() else toast(context, "Microphone permission is needed to record")
    }
    FullScreen(close) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(8.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PadButton("SAVE", !recording && data.size > 2, Color(0xFF3DFF6E)) {
                        if (!recording && data.size > 2) { stop(); use(data, rate) }
                    }
                    PadButton("CANCEL", false, Color.White) { stop(); close() }
                    PadButton(if (recording) "STOP" else "RECORD", recording, Color(0xFFFF3B3B)) {
                        if (recording) stopFlag.set(true)
                        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED) record()
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    PadButton("→MIDI", false, Color.Cyan) {
                        val part = selection()
                        scope.launch {
                            val result = withContext(Dispatchers.Default) { audioToNotes(part, rate, Song.tempo) }
                            if (result == null) toast(context, "No clear notes found")
                            else {
                                Song.noteClip = result.first
                                val top = "${NoteNames[result.second % 12]}${result.second / 12 - 1}"
                                toast(context, "Copied. In a synth: SELECT, PASTE, tap $top to keep pitch")
                            }
                        }
                    }
                    NeonText("  %.2f s".format(data.size / rate.toFloat()), Cyan, 14)
                }
                Canvas(Modifier.fillMaxWidth().height(110.dp).background(Color.Black)) {
                    val columns = size.width.toInt().coerceAtLeast(1)
                    for (x in 0 until columns) {
                        val from = (x.toLong() * data.size / columns).toInt()
                        val to = ((x + 1L) * data.size / columns).toInt().coerceIn(from + 1, data.size)
                        var peak = 0f
                        for (i in from until to) peak = maxOf(peak, abs(data[i]))
                        val h = peak.coerceAtMost(1f) * size.height / 2
                        drawLine(Cyan, Offset(x.toFloat(), size.height / 2 - h), Offset(x.toFloat(), size.height / 2 + h + 1))
                    }
                    drawRect(Color.Black.copy(alpha = .7f), size = Size(start * size.width, size.height))
                    drawRect(Color.Black.copy(alpha = .7f), Offset(end * size.width, 0f), Size((1 - end) * size.width, size.height))
                }
                RangeSlider(start..end, { start = it.start; end = it.endInclusive })
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    PadButton("PLAY", false, Cyan) { play() }
                    PadButton("STOP", false, Cyan) { stop() }
                    PadButton("CROP", false, Pink) { change(selection()); start = 0f; end = 1f }
                    PadButton("NORM", false, Pink) {
                        val peak = data.maxOf { abs(it) }
                        if (peak > 0) change(FloatArray(data.size) { data[it] * .98f / peak })
                    }
                    PadButton("REV", false, Pink) { change(data.reversedArray()) }
                    PadButton("FADE", false, Pink) {  // 10 ms in, last tenth out
                        val fadeIn = rate / 100f
                        val out = data.size / 10f
                        change(FloatArray(data.size) { data[it] * minOf(1f, it / fadeIn, (data.size - 1 - it) / out) })
                    }
                    PadButton("UNDO", false, Cyan) { past.removeLastOrNull()?.let { stop(); data = it.first; rate = it.second } }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    listOf("Delay", "Reverb", "Drive", "Filter", "Compressor", "Chorus").forEachIndexed { i, name ->
                        FilterChip(effect == i + 1, { effect = i + 1 }, { Text(name) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dial("A", "%.2f".format(a), a, Pink, Modifier.width(64.dp), { a = it }, {}, true)
                    Dial("B", "%.2f".format(b), b, Pink, Modifier.width(64.dp), { b = it }, {}, true)
                    PadButton("APPLY", false, Pink) { change(NativeEngine.process(data, rate, effect, a, b)) }
                }
            }
        }
    }
}

const val MIC_RATE = 48000

// Mono, up to 30 seconds, until stop is set. Permission is checked by the caller.
@SuppressLint("MissingPermission")
fun recordMic(stop: AtomicBoolean, seconds: Int = 30): FloatArray? = runCatching {
    val min = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val mic = AudioRecord(MediaRecorder.AudioSource.MIC, MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8192))
    try {
        check(mic.state == AudioRecord.STATE_INITIALIZED)
        val out = FloatArray(MIC_RATE * seconds)
        val chunk = ShortArray(1024)
        var size = 0
        mic.startRecording()
        while (!stop.get() && size < out.size) {
            val n = mic.read(chunk, 0, minOf(chunk.size, out.size - size))
            if (n <= 0) break
            for (i in 0 until n) out[size++] = chunk[i] / 32768f
        }
        mic.stop()
        out.copyOf(size)
    } finally { mic.release() }
}.getOrNull()
