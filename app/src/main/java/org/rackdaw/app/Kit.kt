package org.rackdaw.app

// Order matches builtIn() in drums.h. A channel using one stores "kit:<number>" as its sample.
val KitSounds = listOf("Kick", "Snare", "Hat", "Clap", "Open hat", "Tom", "Rim", "Cowbell",
    "808 kick", "Hard kick", "Tight snare", "Big snare", "Shaker", "Ride", "Crash", "Conga high",
    "Conga low", "Clave", "Snap", "Zap", "Sub boom", "Tambourine", "Floor tom", "High tom")

fun channelName(m: Machine, c: Int): String {
    val s = m.samples[c]
    return when {
        s.isEmpty() -> KitSounds[c]
        s.startsWith("kit:") -> KitSounds.getOrElse(s.drop(4).toIntOrNull() ?: -1) { "?" }
        else -> "WAV ${c + 1}"
    }
}
