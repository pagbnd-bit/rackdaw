package org.rackdaw.app

import java.nio.ByteBuffer
import java.nio.ByteOrder

// Sample audio plus 13 numbers per zone, in the order engine.cpp reads them.
class BankData(val data: FloatArray, val zones: FloatArray)

// Reads SoundFont 2 files: key and velocity zones, tuning, loops and attenuation.
class Sf2(bytes: ByteArray) {
    private val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    private val chunks = HashMap<String, Pair<Int, Int>>()  // id -> start, size

    init {
        require(bytes.size > 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "sfbk")
        fun walk(from: Int, to: Int) {
            var at = from
            while (at + 8 <= to) {
                val id = String(bytes, at, 4)
                val size = b.getInt(at + 4)
                require(size >= 0 && at + 8 + size <= to)
                if (id == "LIST") walk(at + 12, at + 8 + size) else chunks[id] = at + 8 to size
                at += 8 + size + (size and 1)
            }
        }
        walk(12, bytes.size)
    }

    private fun at(id: String, record: Int, index: Int) = chunks.getValue(id).first + record * index
    private fun count(id: String, record: Int) = chunks.getValue(id).second / record
    private fun u16(p: Int) = b.getShort(p).toInt() and 0xffff

    val presets: List<String> = List(maxOf(0, count("phdr", 38) - 1)) { i ->
        val p = at("phdr", 38, i)
        String(ByteArray(20) { b.get(p + it) }).substringBefore('\u0000')
    }

    // Generator lists for one preset or instrument, with its global zone merged into each.
    private fun zoneList(bags: IntRange, bag: String, gen: String, link: Int): List<Map<Int, Int>> {
        var global = emptyMap<Int, Int>()
        val out = ArrayList<Map<Int, Int>>()
        for (z in bags) {
            val gens = (u16(at(bag, 4, z)) until u16(at(bag, 4, z + 1)))
                .associate { u16(at(gen, 4, it)) to u16(at(gen, 4, it) + 2) }
            if (link in gens) out.add(global + gens) else if (z == bags.first) global = gens
        }
        return out
    }

    fun load(preset: Int): BankData {
        require(preset in presets.indices)
        fun signed(v: Int?) = v?.toShort()?.toInt() ?: 0
        fun low(v: Int?) = v?.and(255) ?: 0
        fun high(v: Int?) = v?.shr(8) ?: 127
        val samples = LinkedHashMap<Int, Int>()  // sample id -> offset in our buffer
        val zones = ArrayList<Float>()
        var total = 0
        val pBags = u16(at("phdr", 38, preset) + 24) until u16(at("phdr", 38, preset + 1) + 24)
        for (p in zoneList(pBags, "pbag", "pgen", 41)) {
            val inst = p.getValue(41)
            val iBags = u16(at("inst", 22, inst) + 20) until u16(at("inst", 22, inst + 1) + 20)
            for (z in zoneList(iBags, "ibag", "igen", 53)) {
                val lo = maxOf(low(p[43]), low(z[43]))
                val hi = minOf(high(p[43]), high(z[43]))
                val velLo = maxOf(low(p[44]), low(z[44]))
                val velHi = minOf(high(p[44]), high(z[44]))
                if (lo > hi || velLo > velHi) continue
                val id = z.getValue(53)
                val h = at("shdr", 46, id)
                val start = b.getInt(h + 20)
                val length = b.getInt(h + 24) - start
                if (length < 2 || start < 0 || (start + length) * 2L > chunks.getValue("smpl").second) continue
                val offset = samples.getOrPut(id) { total.also { total += length } }
                require(total < 16_000_000) { "Preset too large" }
                val from = (offset + signed(z[0])).coerceIn(offset, offset + length - 1)
                val end = (offset + length + signed(z[1])).coerceIn(from + 1, offset + length)
                val loopStart = (offset + b.getInt(h + 28) - start + signed(z[2])).coerceIn(from, end - 1)
                val loopEnd = (offset + b.getInt(h + 32) - start + signed(z[3])).coerceIn(loopStart, end)
                val root = z[58]?.takeIf { it < 128 } ?: (b.get(h + 40).toInt() and 255).let { if (it < 128) it else 60 }
                val cents = (signed(z[51]) + signed(p[51])) * 100 + signed(z[52]) + signed(p[52]) + b.get(h + 41)
                val gain = Math.pow(10.0, -0.4 * (signed(z[48]) + signed(p[48])).coerceIn(0, 1440) / 200).toFloat()
                val loops = ((z[54] ?: 0) and 1) == 1 && loopEnd - loopStart > 1
                listOf(lo, hi, velLo, velHi, root, cents).forEach { zones.add(it.toFloat()) }
                zones.add(gain)
                listOf(from, end, loopStart, loopEnd, b.getInt(h + 36), if (loops) 1 else 0)
                    .forEach { zones.add(it.toFloat()) }
            }
        }
        require(zones.isNotEmpty())
        val data = FloatArray(total)
        for ((id, offset) in samples) {
            val h = at("shdr", 46, id)
            val start = b.getInt(h + 20)
            val source = chunks.getValue("smpl").first + start * 2
            for (i in 0 until b.getInt(h + 24) - start) data[offset + i] = b.getShort(source + i * 2) / 32768f
        }
        return BankData(data, zones.toFloatArray())
    }
}
