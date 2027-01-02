package org.rackdaw.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

private val blackKeys = listOf(1, 3, 6, 8, 10)

// Plays whatever is under each finger, so sliding across keys plays them in turn.
@Composable
private fun Glide(slot: Int, layout: Any, noteAt: (Offset, Float, Float) -> Int, modifier: Modifier,
                  content: @Composable BoxWithConstraintsScope.(Set<Int>) -> Unit) {
    var down by remember { mutableStateOf(emptySet<Int>()) }
    BoxWithConstraints(modifier.pointerInput(slot, layout) {
        val fingers = HashMap<PointerId, Int>()
        try {
            awaitPointerEventScope {
                while (true) {
                    for (c in awaitPointerEvent().changes) {
                        val now = if (c.pressed) noteAt(c.position, size.width.toFloat(), size.height.toFloat()) else null
                        val old = fingers[c.id]
                        if (now != old) {
                            if (old != null) {
                                fingers.remove(c.id)
                                if (old !in fingers.values) Live.release(slot, old)
                            }
                            if (now != null) {
                                if (now !in fingers.values) Live.press(slot, now)
                                fingers[c.id] = now
                            }
                            down = fingers.values.toSet()
                        }
                        c.consume()
                    }
                }
            }
        } finally {
            fingers.values.toSet().forEach { Live.release(slot, it) }
            down = emptySet()
        }
    }) { content(down) }
}

// A piano from low to high (both white keys).
@Composable
fun Keyboard(slot: Int, low: Int, accent: Color, modifier: Modifier, high: Int = low + 24) {
    val white = (low..high).filter { it % 12 !in blackKeys }
    val hasBlack = { i: Int -> white[i] % 12 in listOf(0, 2, 5, 7, 9) && white[i] + 1 < high }
    Glide(slot, low to high, { at, width, height ->
        val w = width / white.size
        val i = (at.x / w).toInt().coerceIn(0, white.size - 1)
        var note = white[i]
        if (at.y < height * .6f) {  // black keys straddle the gaps
            val inside = at.x - i * w
            if (inside > w * .68f && hasBlack(i)) note = white[i] + 1
            else if (inside < w * .32f && i > 0 && hasBlack(i - 1)) note = white[i - 1] + 1
        }
        note
    }, modifier.border(2.dp, accent).padding(2.dp)) { down ->
        val w = maxWidth / white.size
        fun colors(note: Int, black: Boolean) = Brush.verticalGradient(
            if (note in down) listOf(accent, Color.White)
            else if (black) listOf(Color(0xFF05030F), Color(0xFF2B2158)) else listOf(Color(0xFFCFC8F5), Color.White))
        val shape = RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)
        white.forEachIndexed { i, n ->
            Box(Modifier.offset(x = w * i).width(w).fillMaxHeight().padding(horizontal = 1.dp).background(colors(n, false), shape))
        }
        white.forEachIndexed { i, n ->
            if (hasBlack(i)) Box(Modifier.offset(x = w * (i + 1) - w * .32f).width(w * .64f).fillMaxHeight(.6f)
                .background(colors(n + 1, true), shape))
        }
    }
}

// Only the notes of a scale, as equal pads, so there are no wrong notes. Key notes are tinted.
@Composable
fun ScalePads(slot: Int, notes: List<Int>, root: Int, accent: Color, modifier: Modifier) {
    if (notes.isEmpty()) return
    Glide(slot, notes, { at, width, _ -> notes[(at.x / width * notes.size).toInt().coerceIn(0, notes.size - 1)] },
        modifier) { down ->
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (n in notes) Box(Modifier.weight(1f).fillMaxHeight().background(
                if (n in down) Color.White else if (n % 12 == root) accent else accent.copy(alpha = .35f),
                RoundedCornerShape(6.dp)), contentAlignment = Alignment.BottomCenter) {
                NeonText(NoteNames[n % 12], if (n % 12 == root || n in down) Color.Black else Color.White, 12)
            }
        }
    }
}
