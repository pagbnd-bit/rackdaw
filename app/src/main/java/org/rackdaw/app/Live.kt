package org.rackdaw.app

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper

// Notes played live, from the screen or a MIDI keyboard. Main thread only.
object Live {
    private class Held(val k: Int, val key: Int, val start: Int)
    private val held = HashMap<Pair<Int, Int>, Held>()

    // For drums, note is the channel 0..7. With Rec on while playing, the note is written down.
    fun press(k: Int, note: Int, velocity: Int = 100) {
        NativeEngine.note(k, note, true, velocity)
        val m = Song.machines[k] ?: return
        val pos = NativeEngine.position()
        if (!Song.recording || !Song.playing || pos < 0) return
        val v = if (Song.songMode) m.song[pos / 16] else m.pattern * 8 + pos / 16 % m.lengths[m.pattern]
        if (v < 0) return
        // Quantized notes go to the nearest step; otherwise the time past the step is kept.
        val late = NativeEngine.phase().coerceIn(0f, .99f)
        val drumsOnly = m.type == DRUMS
        val near = if ((Song.quantize || drumsOnly) && late > .5f) 1 else 0
        val step = v * 16 + (pos % 16 + near).coerceAtMost(15)
        val offset = if (Song.quantize || drumsOnly) 0 else (late * 100).toInt()
        val drums = m.type == DRUMS
        val key = if (drums) step * 6 else (0 until 6).map { step * 6 + it }.firstOrNull { it !in m.cells } ?: return
        History.mark()
        val cell = if (drums) (m.cells[key] ?: 0) or (1 shl note) else noteCell(note, 1, velocity, offset)
        m.cells[key] = cell
        NativeEngine.cell(k, key, cell)
        if (!drums) held[k to note] = Held(k, key, pos)
    }

    // Stretches a recorded note to how long it was held.
    fun release(k: Int, note: Int) {
        NativeEngine.note(k, note, false, 0)
        val h = held.remove(k to note) ?: return
        val m = Song.machines[h.k] ?: return
        val cell = m.cells[h.key] ?: return
        val pos = NativeEngine.position()
        if (pos < 0) return
        val length = (pos - h.start).coerceIn(1, 128)
        val longer = noteCell(cell and 127, length, cell shr 16 and 127, cell shr 24)
        m.cells[h.key] = longer
        NativeEngine.cell(h.k, h.key, longer)
    }
}

// USB (and already connected Bluetooth) MIDI keyboards play the machine last opened in EDIT.
object Midi {
    private val main = Handler(Looper.getMainLooper())
    private val open = HashMap<Int, MidiDevice?>()
    private val sounding = HashMap<Int, Pair<Int, Int>>()  // MIDI note -> slot, engine note
    private var callback: MidiManager.DeviceCallback? = null
    private var manager: MidiManager? = null

    @Suppress("DEPRECATION")
    fun start(context: Context) {
        val midi = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager ?: return
        manager = midi
        callback = object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(info: MidiDeviceInfo) = connect(midi, info)
            override fun onDeviceRemoved(info: MidiDeviceInfo) { runCatching { open.remove(info.id)?.close() } }
        }.also { midi.registerDeviceCallback(it, main) }
        midi.devices.forEach { connect(midi, it) }
    }

    fun stop() {
        callback?.let { manager?.unregisterDeviceCallback(it) }
        callback = null
        open.values.forEach { runCatching { it?.close() } }
        open.clear()
        sounding.values.forEach { (k, n) -> Live.release(k, n) }
        sounding.clear()
    }

    private fun connect(midi: MidiManager, info: MidiDeviceInfo) {
        if (info.outputPortCount == 0 || info.id in open) return
        open[info.id] = null
        midi.openDevice(info, { device ->
            if (device == null || info.id !in open) { device?.close(); return@openDevice }
            open[info.id] = device
            device.openOutputPort(0)?.connect(object : MidiReceiver() {
                private var status = 0
                private val data = ArrayList<Int>()
                override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
                    for (i in offset until offset + count) {
                        val b = msg[i].toInt() and 255
                        if (b >= 0xF8) continue  // clock and other real-time bytes
                        if (b >= 0x80) { status = if (b < 0xF0) b else 0; data.clear(); continue }
                        if (status == 0) continue
                        data.add(b)
                        val needed = if ((status and 0xF0) in listOf(0xC0, 0xD0)) 1 else 2
                        if (data.size < needed) continue
                        val s = status
                        val first = data[0]
                        val second = data.getOrElse(1) { 0 }
                        data.clear()
                        main.post { handle(s and 0xF0, first, second) }
                    }
                }
            })
        }, main)
    }

    private fun handle(type: Int, note: Int, value: Int) {
        val k = if (Song.machines[Song.focus] != null) Song.focus else Song.machines.indexOfFirst { it != null }
        if (type == 0x90 && value > 0) {
            val m = Song.machines.getOrNull(k)?.takeIf { it.type != AUDIO } ?: return
            // General MIDI drum notes for kick, snare, hat, clap, open hat, tom, rim, cowbell.
            val n = if (m.type == DRUMS) listOf(36, 38, 42, 39, 46, 45, 37, 56).indexOf(note) else note
            if (n < 0) return
            sounding[note] = k to n
            Live.press(k, n, value)
        } else if (type == 0x80 || type == 0x90) {
            sounding.remove(note)?.let { (slot, n) -> Live.release(slot, n) }
        } else if (type == 0xE0 && k >= 0) {  // pitch wheel: two semitones each way
            NativeEngine.param(k, 22, ((value shl 7 or note) - 8192) / 4096f)
        }
    }
}
