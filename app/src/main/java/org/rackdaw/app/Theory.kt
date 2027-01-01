package org.rackdaw.app

// Chords for tap-to-add: name and semitones above the tapped note.
val ChordShapes = listOf("1 NOTE" to listOf(0), "MAJ" to listOf(0, 4, 7), "MIN" to listOf(0, 3, 7),
    "7TH" to listOf(0, 4, 7, 10), "MAJ7" to listOf(0, 4, 7, 11), "MIN7" to listOf(0, 3, 7, 10),
    "SUS4" to listOf(0, 5, 7), "POWER" to listOf(0, 7), "OCTAVE" to listOf(0, 12))

// One line per channel (kick, snare, hat, clap, open hat, tom, rim, bell), 16 steps.
class Beat(val name: String, vararg val rows: String) {
    fun mask(step: Int) = rows.indices.fold(0) { m, c -> if (rows[c].getOrElse(step) { '.' } == 'x') m or (1 shl c) else m }
}

val Beats = listOf(
    Beat("Four on the floor (120)", "x...x...x...x...", "....x.......x...", "..x...x...x...x."),
    Beat("House (124)", "x...x...x...x...", "", "xx.xxx.xxx.xxx.x", "....x.......x...", "..x...x...x...x."),
    Beat("Rock (110)", "x.......x.x.....", "....x.......x...", "x.x.x.x.x.x.x.x."),
    Beat("Boom bap (90)", "x......x..x.....", "....x.......x...", "x.x.x.x.x.x.x.x."),
    Beat("Trap (140)", "x......x..x.....", "", "x.x.x.x.x.xxx.xx", "........x......."),
    Beat("Breakbeat (130)", "x.x.......xx....", "....x..x.x..x..x", "x.x.x.x.x.x.x.x."),
    Beat("Reggaeton (95)", "x...x...x...x...", "...x..x....x..x.", "x.x.x.x.x.x.x.x."),
    Beat("Lo-fi (80)", "x.........x.....", "", "x...x...x...x...", "", "", "", "....x.......x..x"),
)

class Note(val step: Int, val pitch: Int, val length: Int)

val BassStyles = listOf("Bass: root notes", "Bass: octave bounce", "Bass: walking", "Bass: syncopated")
val ChordStyles = listOf("Chords: pads", "Chords: stabs", "Chords: arpeggio")

// Finds a key for the source part, picks one chord per bar that fits it, then writes in the chosen style.
fun writePart(source: List<Note>, bars: Int, style: String): List<Note> {
    val weight = IntArray(12)
    for (n in source) weight[n.pitch % 12] += n.length
    val major = listOf(0, 2, 4, 5, 7, 9, 11)
    val minor = listOf(0, 2, 3, 5, 7, 8, 10)
    val first = source.minByOrNull { it.step }?.pitch?.rem(12)
    val keys = (0 until 12).flatMap { t -> listOf(major, minor).map { s -> s.map { (it + t) % 12 } } }
    val scale = keys.maxByOrNull { k ->
        (0 until 12).sumOf { (if (it in k) 2 else -2) * weight[it] } + weight[k[0]] + weight[k[4]] / 2 +
            if (first == k[0]) 2 else 0
    }!!
    // Triads of the key, leaving out the diminished one.
    val triads = (0 until 7).map { d -> listOf(scale[d], scale[(d + 2) % 7], scale[(d + 4) % 7]) to d }
        .filter { (c, _) -> (c[2] - c[0] + 12) % 12 == 7 }
    val chords = (0 until bars).map { bar ->
        val here = source.filter { it.step / 16 == bar }
        if (here.isEmpty()) triads.first { it.second == 0 }.first
        else triads.maxByOrNull { (c, d) ->
            here.sumOf { n ->
                val pc = n.pitch % 12
                (if (pc in c) 4 * n.length else 0) + (if (pc == c[0]) 2 * n.length else 0) + (if (pc == c[0] && n.step % 16 == 0) 4 else 0)
            } + if (d in listOf(0, 3, 4)) 1 else 0
        }!!.first
    }
    val out = ArrayList<Note>()
    chords.forEachIndexed { bar, c ->
        val third = (c[1] - c[0] + 12) % 12
        fun add(s: Int, pitch: Int, length: Int) = out.add(Note(bar * 16 + s, pitch, length))
        val low = 36 + c[0]
        val mid = 55 + (c[0] - 7 + 12) % 12
        val triad = listOf(mid, mid + third, mid + 7)
        when (style) {
            "Bass: root notes" -> { add(0, low, 8); add(8, low, 8) }
            "Bass: octave bounce" -> for (s in 0 until 16 step 2) add(s, if (s % 4 == 2) low + 12 else low, 1)
            "Bass: walking" -> {
                val next = 36 + chords[(bar + 1) % bars][0]
                add(0, low, 4); add(4, low + third, 4); add(8, low + 7, 4)
                add(12, next + if (next > low) -1 else 1, 4)
            }
            "Bass: syncopated" -> {
                add(0, low, 3); add(3, low, 3); add(6, low + 7, 2); add(10, low + 7, 2); add(14, low + 12, 2)
            }
            "Chords: pads" -> triad.forEach { add(0, it, 16) }
            "Chords: stabs" -> for (s in listOf(2, 6, 10, 14)) triad.forEach { add(s, it, 1) }
            else -> for (s in 0 until 16) add(s, (triad + (mid + 12))[s % 4], 1)
        }
        Unit
    }
    return out
}
