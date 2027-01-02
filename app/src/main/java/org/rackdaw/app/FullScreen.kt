package org.rackdaw.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

// A page drawn over the app inside the activity's own window. A Dialog could be wider than the visible screen.
object Overlay {
    var page by mutableStateOf<(@Composable () -> Unit)?>(null)
}

@Composable
fun FullScreen(close: () -> Unit, content: @Composable () -> Unit) {
    val body by rememberUpdatedState(content)
    val back by rememberUpdatedState(close)
    DisposableEffect(Unit) {
        val page: @Composable () -> Unit = {
            BackHandler { back() }
            Surface(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().safeDrawingPadding()) { body() } }
        }
        Overlay.page = page
        onDispose { Overlay.page = null }
    }
}
