package org.rackdaw.app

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
fun WaveEditor(source: FloatArray, rate: Int, use: (FloatArray) -> Unit, close: () -> Unit) {
    var data by remember { mutableStateOf(source) }
    val past = remember { mutableStateListOf<FloatArray>() }
    var start by remember { mutableFloatStateOf(0f) }
    var end by remember { mutableFloatStateOf(1f) }
    var effect by remember { mutableIntStateOf(1) }
    var a by remember { mutableFloatStateOf(.5f) }
    var b by remember { mutableFloatStateOf(.5f) }
    var player by remember { mutableStateOf<AudioTrack?>(null) }
    fun stop() { player?.release(); player = null }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    fun change(next: FloatArray) {
        if (next.size < 2 || next.size > 4_000_000) return
        stop()
        past.add(data); if (past.size > 8) past.removeAt(0)
        data = next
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
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
                NeonText("WAV EDITOR  %.2f s".format(data.size / rate.toFloat()), Cyan, 16)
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
                    PadButton("UNDO", false, Cyan) { past.removeLastOrNull()?.let { stop(); data = it } }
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
                    Spacer(Modifier.weight(1f))
                    TextButton({ stop(); close() }) { Text("Cancel") }
                    Button({ stop(); use(data) }) { Text("Use") }
                }
            }
        }
    }
}
