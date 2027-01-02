package org.rackdaw.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Project.restore(this)
        setContent { MaterialTheme(colorScheme = Neon) { Surface { RackScreen(); Overlay.page?.invoke() } } }
    }
    override fun onStart() { super.onStart(); NativeEngine.start(); Midi.start(this) }
    override fun onStop() {
        Midi.stop(); NativeEngine.stop(); Song.playing = false; Project.autosave(this)
        super.onStop()
    }
}
