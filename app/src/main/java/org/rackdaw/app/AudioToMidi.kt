package org.rackdaw.app

import kotlin.math.*

// Turns one melody line (voice, whistle, single-note instrument) into notes, one 16th step at a time.
// Returns the notes for the clipboard and the highest pitch, or null if nothing was found.
fun audioToNotes(data: FloatArray, rate: Int, tempo: Float): Pair<List<Triple<Int, Int, Int>>, Int>? {
    val half = rate / 2  // work at half the sample rate
    val x = FloatArray(data.size / 2) { (data[it * 2] + data[it * 2 + 1]) * .5f }
    val window = 1024
    val minLag = half / 1500
    val maxLag = half / 50

    // YIN: the first lag where the signal nearly repeats is one period.
    fun pitch(at: Int): Int? {
        if (at < 0 || at + window + maxLag >= x.size) return null
        var energy = 0f
        for (i in 0 until window) energy += x[at + i] * x[at + i]
        if (sqrt(energy / window) < .015f) return null  // silence
        val d = FloatArray(maxLag + 1) { 1f }
        var sum = 0f
        for (lag in 1..maxLag) {
            var diff = 0f
            for (i in 0 until window) { val e = x[at + i] - x[at + i + lag]; diff += e * e }
            sum += diff
            d[lag] = if (sum > 0) diff * lag / sum else 1f
        }
        var lag = minLag
        while (lag < maxLag && d[lag] > .15f) lag++
        if (lag >= maxLag) return null
        while (lag < maxLag - 1 && d[lag + 1] < d[lag]) lag++
        var note = (69 + 12 * log2(half.toDouble() / lag / 440)).roundToInt()
        while (note < 36) note += 12
        while (note > 96) note -= 12
        return note
    }

    val step = half * 15f / tempo
    val steps = ceil(x.size / step).toInt().coerceAtMost(128)
    val loud = FloatArray(steps)
    val found = Array(steps) { s ->
        val from = (s * step).toInt()
        val to = min(x.size, ((s + 1) * step).toInt())
        var peak = 0f
        for (i in from until to) peak = max(peak, abs(x[i]))
        loud[s] = peak
        // Three looks inside the step; two must agree. Short files are read as late as they allow.
        val last = x.size - window - maxLag - 1
        val looks = listOf(.15f, .35f, .55f).mapNotNull { pitch(min((from + it * step).toInt(), last)) }
        looks.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key
    }
    val notes = ArrayList<Triple<Int, Int, Int>>()  // step, pitch, length
    for (s in 0 until steps) {
        val p = found[s] ?: continue
        val previous = notes.lastOrNull()
        val sameNote = previous != null && previous.second == p && previous.first + previous.third == s &&
            loud[s] < loud[s - 1] * 1.6f  // a jump in level is a new attack
        if (sameNote) notes[notes.lastIndex] = Triple(previous!!.first, p, previous.third + 1)
        else notes.add(Triple(s, p, 1))
    }
    if (notes.isEmpty()) return null
    val left = notes.first().first
    val top = notes.maxOf { it.second }
    val peak = loud.maxOrNull() ?: 1f
    return notes.map { (s, p, length) ->
        val velocity = (40 + 87 * loud[s] / peak).toInt().coerceIn(1, 127)
        Triple(s - left, top - p, noteCell(p, length, velocity))
    } to top
}
