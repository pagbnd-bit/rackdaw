package org.rackdaw.app

// Knob numbers follow Controls in Song.kt. Anything not listed goes back to its default.
class Preset(val name: String, val values: Map<Int, Float>)

private fun p(name: String, vararg v: Pair<Int, Number>) = Preset(name, v.associate { it.first to it.second.toFloat() })

val SoundKnobs = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 20, 21, 23, 24, 25, 26, 51, 52, 53, 54) + (55..71)

fun presetsFor(type: Int) = when (type) {
    SYNTH -> listOf(p("Init"),
        p("Fat bass", 0 to 700, 1 to .3, 3 to .25, 4 to .5, 6 to .8, 7 to -12),
        p("Bright lead", 0 to 5000, 1 to .2, 5 to .25, 6 to .6, 21 to .4),
        p("Warm pad", 0 to 1500, 2 to .6, 5 to 1.5, 6 to .7, 8 to .3, 9 to .2, 21 to .5),
        p("Pluck", 0 to 2500, 3 to .2, 4 to 0, 5 to .2, 6 to .5, 7 to 12),
        p("FM bell", 2 to .005, 3 to 1.2, 4 to 0, 5 to 1.2, 7 to 7, 20 to .6),
        p("Super saw", 0 to 6500, 5 to .35, 6 to 1, 21 to .8),
        p("Organ", 0 to 3500, 5 to .05, 6 to .8, 7 to 12),
        p("Brass", 0 to 1800, 1 to .25, 2 to .08, 3 to .4, 4 to .7, 6 to .7, 21 to .2),
        p("Wobble", 0 to 700, 1 to .6, 6 to .8, 7 to -12, 8 to 4, 9 to .7),
        p("Growl", 0 to 1200, 1 to .5, 7 to -12, 20 to .45, 21 to .2))
    PCM -> listOf(p("Natural", 0 to 8000),
        p("Soft swell", 0 to 3000, 2 to .5, 5 to 1.2),
        p("Short pluck", 0 to 6000, 3 to .25, 4 to 0, 5 to .2),
        p("Wide", 0 to 8000, 5 to .4, 21 to .5),
        p("Lo-fi", 0 to 1800, 1 to .3, 23 to 2),
        p("Slow strings", 0 to 4000, 2 to .8, 5 to 1.8, 21 to .35),
        p("Vibrato-style sweep", 0 to 2500, 1 to .4, 8 to 5, 9 to .25),
        p("Thin", 0 to 900, 23 to 1),
        p("Metallic", 7 to 7, 20 to .35))
    STRINGS -> listOf(p("Guitar", 0 to 3000, 1 to .4, 3 to .8, 5 to .3),
        p("Harp", 0 to 5000, 1 to .15, 3 to 1.6, 5 to 1.2),
        p("Pizzicato", 0 to 1500, 1 to .6, 3 to .05, 5 to .1),
        p("Steel", 0 to 8000, 1 to .8, 3 to 1.2, 5 to .5),
        p("Muted bass", 0 to 500, 1 to .2, 3 to .4, 5 to .08))
    WAVE -> listOf(p("Init", 0 to 6000),
        p("Super lead", 0 to 7000, 5 to .3, 6 to 1, 21 to .8, 51 to .66, 52 to .66),
        p("Growl bass", 0 to 900, 1 to .5, 7 to -12, 8 to 3, 51 to .5, 53 to .8, 54 to .6),
        p("Evolving pad", 0 to 2500, 2 to 1, 5 to 2, 6 to .7, 8 to .2, 21 to .5, 51 to .2, 53 to 1),
        p("Glass pluck", 0 to 5000, 3 to .3, 4 to 0, 5 to .4, 7 to 12, 51 to 0, 52 to .33, 6 to .5))
    else -> listOf(p("Init", 0 to 600, 1 to .6, 24 to .5, 25 to .5),
        p("Acid squelch", 0 to 400, 1 to .9, 3 to .25, 24 to .8, 25 to .8),
        p("Deep sub", 0 to 250, 1 to .1, 24 to .2, 26 to 1),
        p("Rubber", 0 to 500, 1 to .7, 3 to .12, 24 to .7, 26 to 1),
        p("Hollow", 0 to 900, 1 to .4, 3 to .4, 24 to .3, 26 to 1),
        p("Screamer", 0 to 1100, 1 to .95, 3 to .5, 24 to .6, 25 to 1),
        p("Soft pluck", 0 to 800, 1 to .2, 3 to .2, 24 to .5, 25 to .2))
}
