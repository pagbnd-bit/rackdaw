package org.rackdaw.app

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

private const val STEP = 24  // ticks per 16th at 96 ticks per quarter
private val DrumNotes = listOf(36, 38, 42, 39, 46, 45, 37, 56)

// Standard MIDI file, one track per synth or drum machine, following the song timeline.
fun midiBytes(): ByteArray {
    val tracks = ArrayList<ByteArray>()
    fun track(events: List<Pair<Int, IntArray>>) {
        val out = ByteArrayOutputStream()
        var last = 0
        for ((tick, bytes) in events.sortedBy { it.first }) {
            var delta = tick - last
            last = tick
            val v = ArrayList<Int>()
            v.add(delta and 127)
            while (delta > 127) { delta = delta shr 7; v.add(0, (delta and 127) or 128) }
            v.forEach { out.write(it) }
            bytes.forEach { out.write(it) }
        }
        out.write(byteArrayOf(0, -1, 0x2f, 0))
        tracks.add(out.toByteArray())
    }
    val micro = (60_000_000 / Song.tempo).toInt()
    track(listOf(0 to intArrayOf(0xff, 0x51, 3, micro shr 16, micro shr 8 and 255, micro and 255)))
    val arranged = Song.machines.any { m -> m != null && m.song.any { it >= 0 } }
    var channel = 0
    for (m in Song.machines) {
        if (m == null || m.type == AUDIO) continue
        val drums = m.type == DRUMS
        val ch = if (drums) 9 else (channel++ % 9)
        val events = ArrayList<Pair<Int, IntArray>>()
        // Without a timeline, export the selected pattern.
        val bars = if (arranged) m.song.toList() else List(m.lengths[m.pattern]) { m.pattern * 8 + it }
        bars.forEachIndexed { bar, v ->
            if (v < 0) return@forEachIndexed
            for ((i, cell) in m.cells) {
                if (i / 96 != v) continue
                val tick = (bar * 16 + i / 6 % 16) * STEP
                fun add(note: Int, velocity: Int, at: Int, length: Int) {
                    events.add(at to intArrayOf(0x90 or ch, note, velocity.coerceIn(1, 127)))
                    events.add(at + length to intArrayOf(0x80 or ch, note, 0))
                }
                if (drums) { for (c in 0 until 8) if (cell and (1 shl c) != 0) add(DrumNotes[c], 100, tick, STEP - 1) }
                else add(cell and 127, cell shr 16 and 127, tick + (cell shr 24) * STEP / 100, (cell shr 8 and 255) * STEP - 1)
            }
        }
        if (events.isNotEmpty()) track(events)
    }
    val out = ByteArrayOutputStream()
    val d = DataOutputStream(out)
    d.writeBytes("MThd"); d.writeInt(6); d.writeShort(1); d.writeShort(tracks.size); d.writeShort(96)
    for (t in tracks) { d.writeBytes("MTrk"); d.writeInt(t.size); d.write(t) }
    return out.toByteArray()
}

private class MidiNote(val part: Int, val start: Long, var end: Long, val pitch: Int, val velocity: Int)

// Adds each part of a MIDI file as a new machine in a free slot, with its notes on the timeline.
fun importMidi(context: Context, b: ByteArray): Int {
    require(b.size in 14..2_000_000 && String(b, 0, 4) == "MThd")
    var at = 0
    fun byte() = b[at++].toInt() and 255
    fun number(n: Int) = (0 until n).fold(0L) { v, _ -> (v shl 8) or byte().toLong() }
    fun variable(): Long { var v = 0L; do { val c = byte(); v = (v shl 7) or (c and 127).toLong() } while (c >= 128); return v }
    at = 12
    val division = number(2).toInt()
    require(division in 1..32767)
    at = 8 + ((b[7].toInt() and 255))
    val notes = ArrayList<MidiNote>()
    var tempo = 0f
    var track = 0
    while (at + 8 <= b.size) {
        val id = String(b, at, 4); at += 4
        val end = minOf(b.size.toLong(), number(4) + at).toInt()
        if (id != "MTrk") { at = end; continue }
        var tick = 0L
        var status = 0
        val open = HashMap<Int, MidiNote>()
        while (at < end) {
            tick += variable()
            if (b[at].toInt() and 128 != 0) status = byte()
            if (status == 0xff) {
                val type = byte(); val size = variable().toInt()
                if (type == 0x51 && size == 3 && tempo == 0f) tempo = 60_000_000f / number(3) else at += size
                status = 0
            } else if (status >= 0xf0) { at += variable().toInt(); status = 0 }
            else {
                require(status >= 128)
                val kind = status and 0xf0
                val channel = status and 15
                val first = byte()
                val second = if (kind == 0xc0 || kind == 0xd0) 0 else byte()
                val key = channel * 128 + first
                if (kind == 0x90 || kind == 0x80) {
                    open.remove(key)?.let { it.end = tick }
                    if (kind == 0x90 && second > 0) {
                        val n = MidiNote(track * 16 + channel, tick, tick + division / 4, first, second)
                        notes.add(n); open[key] = n
                    }
                }
            }
        }
        at = end
        track++
    }
    require(notes.isNotEmpty())
    History.mark()
    if (tempo > 0) { Song.tempo = tempo.coerceIn(60f, 200f); NativeEngine.tempo(Song.tempo) }
    val step = division / 4.0
    var added = 0
    for ((part, list) in notes.groupBy { it.part }) {
        val k = Song.machines.indexOfFirst { it == null }
        if (k < 0) break
        val drums = part % 16 == 9
        val m = Machine(if (drums) DRUMS else SYNTH)
        // One 8-bar pattern for each 8 bars of the file, up to 64 bars.
        for (n in list) {
            val position = n.start / step
            val s = position.toInt()
            if (s >= 64 * 16) continue
            val block = s / 128
            m.lengths[block] = 8
            for (i in 0 until 8) m.song[block * 8 + i] = block * 8 + i
            val base = (block * 128 + s % 128) * 6
            if (drums) {
                val c = DrumNotes.indexOf(n.pitch)
                if (c >= 0) m.cells[base] = (m.cells[base] ?: 0) or (1 shl c)
            } else {
                val free = (0 until 6).map { base + it }.firstOrNull { it !in m.cells } ?: continue
                val length = ((n.end - n.start) / step + .5).toInt().coerceIn(1, 128)
                m.cells[free] = noteCell(n.pitch, length, n.velocity, ((position - s) * 100).toInt())
            }
        }
        Song.put(context, k, m)
        added++
    }
    return added
}
