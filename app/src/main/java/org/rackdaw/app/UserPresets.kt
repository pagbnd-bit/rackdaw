package org.rackdaw.app

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Sounds the user saved, shared by all songs. Stored in presets.json.
object UserPresets {
    class Saved(val type: Int, val preset: Preset)
    val all = mutableStateListOf<Saved>()
    private var loaded = false

    // Everything that shapes the sound; not level, pan, mute, solo or effect slots.
    fun knobs(type: Int) = if (type == DRUMS) (27 until Controls.size).toList() else SoundKnobs

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val list = JSONArray(File(context.filesDir, "presets.json").readText())
            for (n in 0 until list.length()) {
                val o = list.getJSONObject(n)
                val v = o.getJSONObject("values")
                all.add(Saved(o.getInt("type"), Preset(o.getString("name"),
                    v.keys().asSequence().associate { it.toInt() to v.getDouble(it).toFloat() })))
            }
        }
    }

    private fun store(context: Context) {
        val list = JSONArray()
        for (s in all) list.put(JSONObject().put("type", s.type).put("name", s.preset.name)
            .put("values", JSONObject().apply { s.preset.values.forEach { (i, v) -> put("$i", v.toDouble()) } }))
        runCatching { File(context.filesDir, "presets.json").writeText(list.toString()) }
            .onFailure { toast(context, "Preset was not saved") }
    }

    // Saving under an existing name replaces it.
    fun save(context: Context, m: Machine, name: String) {
        all.removeAll { it.type == m.type && it.preset.name == name }
        all.add(Saved(m.type, Preset(name, knobs(m.type).associateWith { m.params[it] })))
        store(context)
    }

    fun delete(context: Context, s: Saved) { all.remove(s); store(context) }

    fun apply(k: Int, m: Machine, preset: Preset) {
        History.mark()
        for (i in knobs(m.type)) {
            m.params[i] = (preset.values[i] ?: Controls[i].default).coerceIn(Controls[i].min, Controls[i].max)
            NativeEngine.param(k, i, m.params[i])
        }
    }
}
