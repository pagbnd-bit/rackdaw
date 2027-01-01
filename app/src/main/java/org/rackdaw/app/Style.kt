package org.rackdaw.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

val Cyan = Color(0xFF35E6FF)
val Pink = Color(0xFFFF3FD1)
private val Night = Color(0xFF0D0A24)
private val PanelTop = Color(0xFF221A4D)

val Neon = darkColorScheme(primary = Pink, secondary = Cyan, background = Night, surface = Night)

// Two colors per instrument.
fun accents(type: Int) = when (type) {
    PCM -> Color(0xFF4DFF91) to Color(0xFFFFC23D)
    BASS -> Color(0xFFFF8A2B) to Color(0xFFFFF04D)
    STRINGS -> Color(0xFF9D7BFF) to Color(0xFF5CFFE0)
    else -> Cyan to Pink
}

@Composable
fun NeonText(text: String, color: Color, size: Int = 12) =
    Text(text, color = color, fontSize = size.sp, fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold, maxLines = 1)

@Composable
fun Panel(title: String, accent: Color, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.background(Brush.verticalGradient(listOf(PanelTop, Night)), shape)
        .border(1.5.dp, accent, shape).padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        NeonText(title, accent)
        content()
    }
}

// A glowing line graph; y is 0 at the bottom and 1 at the top.
@Composable
fun Screen(color: Color, y: (Float) -> Float) {
    Canvas(Modifier.fillMaxWidth().height(24.dp).background(Color.Black, RoundedCornerShape(6.dp)).padding(4.dp)) {
        val path = Path()
        for (n in 0..120) {
            val x = n / 120f
            val py = size.height * (1f - y(x).coerceIn(0f, 1f))
            if (n == 0) path.moveTo(0f, py) else path.lineTo(x * size.width, py)
        }
        drawPath(path, color.copy(alpha = .3f), style = Stroke(6.dp.toPx()))
        drawPath(path, color, style = Stroke(2.dp.toPx()))
    }
}

// Drag up or down. position is 0..1.
@Composable
fun Dial(name: String, value: String, position: Float, accent: Color, modifier: Modifier,
         change: (Float) -> Unit, done: () -> Unit, small: Boolean = false) {
    val now by rememberUpdatedState(position)
    val onChange by rememberUpdatedState(change)
    val onDone by rememberUpdatedState(done)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(if (small) 30.dp else 36.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var at = now
                var y = down.position.y
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val moved = y - c.position.y
                    y = c.position.y
                    c.consume()
                    if (!c.pressed) break
                    if (moved != 0f) {
                        at = (at + moved / 160.dp.toPx()).coerceIn(0f, 1f)
                        onChange(at)
                    }
                }
                onDone()
            }
        }) {
            val ring = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
            val inset = Offset(4.dp.toPx(), 4.dp.toPx())
            val arc = Size(size.width - inset.x * 2, size.height - inset.y * 2)
            drawArc(Color(0xFF3A2F6B), 135f, 270f, false, inset, arc, style = ring)
            drawArc(accent, 135f, 270f * position, false, inset, arc, style = ring)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF4A3F85), Color(0xFF0A0718))), size.width * .31f)
            val angle = (135f + 270f * position) * PI.toFloat() / 180f
            val dir = Offset(cos(angle), sin(angle))
            drawLine(Color.White, center + dir * (size.width * .12f), center + dir * (size.width * .29f),
                3.dp.toPx(), StrokeCap.Round)
        }
        if (small) NeonText("$name $value", accent, 9)
        else { NeonText(name, Color.White, 8); NeonText(value, accent, 8) }
    }
}

// Two octaves and a top C, with black keys laid over the white ones.
@Composable
fun Keyboard(slot: Int, low: Int, accent: Color, modifier: Modifier = Modifier) {
    val white = (0..24).map { low + it }.filter { it % 12 !in listOf(1, 3, 6, 8, 10) }
    BoxWithConstraints(modifier.fillMaxWidth().height(76.dp).border(2.dp, accent).padding(2.dp)) {
        val w = maxWidth / white.size
        white.forEachIndexed { i, note -> PianoKey(slot, note, false, accent, Modifier.offset(x = w * i).width(w).fillMaxHeight()) }
        white.forEachIndexed { i, note ->
            if (note % 12 in listOf(0, 2, 5, 7, 9) && note < low + 24) PianoKey(slot, note + 1, true, accent,
                Modifier.offset(x = w * (i + 1) - w * .32f).width(w * .64f).fillMaxHeight(.6f))
        }
    }
}

@Composable
private fun PianoKey(slot: Int, note: Int, black: Boolean, accent: Color, modifier: Modifier) {
    var down by remember { mutableStateOf(false) }
    val colors = if (down) listOf(accent, Color.White)
        else if (black) listOf(Color(0xFF05030F), Color(0xFF2B2158))
        else listOf(Color(0xFFCFC8F5), Color.White)
    val shape = RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)
    Box(modifier.padding(horizontal = 1.dp).background(Brush.verticalGradient(colors), shape)
        .pointerInput(slot, note) {
            awaitEachGesture {
                awaitFirstDown()
                down = true
                Live.press(slot, note)
                try { waitForUpOrCancellation() } finally { down = false; Live.release(slot, note) }
            }
        })
}

// A chunky hardware button with a light strip. res/drawable/button_up and button_down replace the face.
@Composable
fun PadButton(label: String, lit: Boolean, color: Color, click: () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    Box(Modifier.padding(horizontal = 2.dp).size(64.dp, 40.dp).clickable(onClick = click),
        contentAlignment = Alignment.Center) {
        Art(if (lit) "button_down" else "button_up", Modifier.matchParentSize()) { m ->
            val face = if (lit) listOf(Color(0xFF23252E), Color(0xFF3A3E4C)) else listOf(Color(0xFF6E7385), Color(0xFF2C2F3A))
            Box(m.background(Brush.verticalGradient(face), shape).border(1.5.dp, Color(0xFF0B0C11), shape))
        }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 5.dp).size(36.dp, 4.dp)
            .background(if (lit) color else Color(0xFF15161D), shape))
        NeonText(label, if (lit) color else Color.White, 11)
    }
}
