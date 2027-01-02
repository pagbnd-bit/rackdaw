package org.rackdaw.app

import android.content.Context
import androidx.compose.runtime.*

// Undo keeps copies of the song taken just before each change.
object History {
    private data class Part(val type: Int, val cells: Map<Int, Int>, val song: List<Int>,
        val lengths: List<Int>, val params: List<Float>, val samples: List<String>, val auto: Map<Int, Float>)
    private data class Shot(val tempo: Float, val parts: List<Part?>, val master: List<Float>)

    private val past = mutableStateListOf<Shot>()
    val canUndo get() = past.isNotEmpty()
    private val future = mutableStateListOf<Shot>()
    val canRedo get() = future.isNotEmpty()

    private fun now() = Shot(Song.tempo, Song.machines.map { m ->
        m?.let { Part(it.type, it.cells.toMap(), it.song.toList(), it.lengths.toList(),
            it.params.toList(), it.samples.toList(), it.auto.toMap()) }
    }, Song.master.toList())

    fun mark() {
        val shot = now()
        future.clear()
        if (past.lastOrNull() == shot) return
        past.add(shot)
        if (past.size > 50) past.removeAt(0)
    }

    fun clear() { past.clear(); future.clear() }

    // Sends the engine only what differs.
    fun undo(context: Context) {
        val current = now()
        while (past.isNotEmpty() && past.last() == current) past.removeAt(past.lastIndex)
        val shot = past.removeLastOrNull() ?: return
        future.add(current)
        apply(context, shot)
    }

    fun redo(context: Context) {
        val shot = future.removeLastOrNull() ?: return
        past.add(now())
        apply(context, shot)
    }

    private fun apply(context: Context, shot: Shot) {
        Song.tempo = shot.tempo
        NativeEngine.tempo(shot.tempo)
        shot.master.forEachIndexed { i, v -> Song.master[i] = v; NativeEngine.master(i, v) }
        shot.parts.forEachIndexed { k, p ->
            var m = Song.machines[k]
            if (p == null) {
                if (m != null) Song.put(context, k, null)
                return@forEachIndexed
            }
            if (m == null || m.type != p.type) {
                m = Machine(p.type)
                Song.put(context, k, m)
            }
            fun <T> sync(to: MutableList<T>, from: List<T>, send: (Int, T) -> Unit) {
                from.forEachIndexed { i, v -> if (to[i] != v) { to[i] = v; send(i, v) } }
            }
            for (i in m.cells.keys.filter { it !in p.cells }) { m.cells.remove(i); NativeEngine.cell(k, i, 0) }
            for ((i, v) in p.cells) if (m.cells[i] != v) { m.cells[i] = v; NativeEngine.cell(k, i, v) }
            for (i in m.auto.keys.filter { it !in p.auto }) { m.auto.remove(i); NativeEngine.automate(k, i, Float.NaN) }
            for ((i, v) in p.auto) if (m.auto[i] != v) { m.auto[i] = v; NativeEngine.automate(k, i, v) }
            sync(m.song, p.song) { i, v -> NativeEngine.arrange(k, i, v) }
            sync(m.lengths, p.lengths) { i, v -> NativeEngine.length(k, i, v) }
            sync(m.params, p.params) { i, v -> NativeEngine.param(k, i, v) }
            val target: Machine = m
            sync(m.samples, p.samples) { i, v -> if (target.type == DRUMS || target.type == AUDIO) Song.loadSample(context, k, i, v) }
            if (target.type == PCM || target.type == WAVE) Song.loadBank(context, k, target)
        }
    }
}
