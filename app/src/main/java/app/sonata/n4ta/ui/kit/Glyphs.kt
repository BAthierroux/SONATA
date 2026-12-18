package app.sonata.n4ta.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Blocky, poster-style icons drawn on a 24-unit grid. No icon fonts, no image files. */
enum class G {
    PLAY, PAUSE, NEXT, PREV, SHUFFLE, SMART, ORDER, REPEAT, REPEAT_ONE, HEART, HEART_FILL, PLUS, SEARCH, SORT,
    MORE, CLOSE, CHECK, ARROW_DL, ARROW_UR, DOWN, BACK, HIDE, EYE, TRASH, UNDO, FOLDER, DICE, QUEUE, FX,
    TIMER, LOOP, EXPORT, DRAG, SHARE, INFO, DISC, LIST, LOCK, GEAR, PIN, MINUS, LIB, SAVE, RESTORE
}

@Composable
fun Glyph(g: G, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color? = null) {
    val live = LocalLive.current
    Canvas(modifier.size(size)) {
        drawGlyph(g, tint ?: live.accent)
    }
}

fun DrawScope.drawGlyph(g: G, c: Color) {
    val u = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun rect(x: Float, y: Float, w: Float, h: Float) = drawRect(c, p(x, y), Size(w * u, h * u))
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 2f) =
        drawLine(c, p(x1, y1), p(x2, y2), strokeWidth = w * u, cap = StrokeCap.Square)
    fun poly(vararg xy: Float, fill: Boolean = true, w: Float = 2f) {
        val path = Path()
        path.moveTo(xy[0] * u, xy[1] * u)
        var i = 2
        while (i < xy.size) { path.lineTo(xy[i] * u, xy[i + 1] * u); i += 2 }
        if (fill) { path.close(); drawPath(path, c) } else drawPath(path, c, style = Stroke(w * u, cap = StrokeCap.Square, join = StrokeJoin.Miter))
    }
    fun ring(cx: Float, cy: Float, r: Float, w: Float = 2f) = drawCircle(c, r * u, p(cx, cy), style = Stroke(w * u))
    fun heartPath(): Path = Path().apply {
        moveTo(12f * u, 20.5f * u)
        lineTo(3.6f * u, 12.1f * u)
        cubicTo(1.6f * u, 10.1f * u, 1.6f * u, 6.9f * u, 3.6f * u, 4.9f * u)
        cubicTo(5.6f * u, 2.9f * u, 8.7f * u, 2.9f * u, 10.7f * u, 4.9f * u)
        lineTo(12f * u, 6.2f * u)
        lineTo(13.3f * u, 4.9f * u)
        cubicTo(15.3f * u, 2.9f * u, 18.4f * u, 2.9f * u, 20.4f * u, 4.9f * u)
        cubicTo(22.4f * u, 6.9f * u, 22.4f * u, 10.1f * u, 20.4f * u, 12.1f * u)
        close()
    }

    when (g) {
        G.PLAY -> poly(7f, 4.5f, 19.5f, 12f, 7f, 19.5f)
        G.PAUSE -> { rect(6f, 5f, 4.2f, 14f); rect(13.8f, 5f, 4.2f, 14f) }
        G.NEXT -> { poly(5f, 5.5f, 14f, 12f, 5f, 18.5f); rect(15.5f, 5.5f, 3f, 13f) }
        G.PREV -> { poly(19f, 5.5f, 10f, 12f, 19f, 18.5f); rect(5.5f, 5.5f, 3f, 13f) }
        G.SHUFFLE, G.SMART -> {
            poly(3f, 7f, 7.5f, 7f, 16.5f, 17f, 19f, 17f, fill = false)
            poly(3f, 17f, 7.5f, 17f, 16.5f, 7f, 19f, 7f, fill = false)
            poly(18f, 4f, 21.5f, 7f, 18f, 10f)
            poly(18f, 14f, 21.5f, 17f, 18f, 20f)
            if (g == G.SMART) rect(10f, 1.5f, 4f, 4f)
        }
        G.ORDER -> {
            line(3f, 8f, 18f, 8f); poly(17f, 5f, 21f, 8f, 17f, 11f)
            line(3f, 16f, 18f, 16f); poly(17f, 13f, 21f, 16f, 17f, 19f)
        }
        G.REPEAT, G.REPEAT_ONE -> {
            poly(5f, 13f, 5f, 8f, 17f, 8f, fill = false)
            poly(16f, 5f, 20f, 8f, 16f, 11f)
            poly(19f, 11f, 19f, 16f, 7f, 16f, fill = false)
            poly(8f, 13f, 4f, 16f, 8f, 19f)
            if (g == G.REPEAT_ONE) rect(11f, 10f, 2.5f, 4.5f)
        }
        G.HEART -> drawPath(heartPath(), c, style = Stroke(2f * u, join = StrokeJoin.Miter))
        G.HEART_FILL -> drawPath(heartPath(), c)
        G.PLUS -> { rect(11f, 4f, 2.2f, 16f); rect(4f, 11f, 16f, 2.2f) }
        G.MINUS -> rect(4f, 11f, 16f, 2.2f)
        G.SEARCH -> { ring(10.5f, 10.5f, 6f); line(15f, 15f, 20f, 20f, 2.6f) }
        G.SORT -> { rect(4f, 6f, 16f, 2f); rect(4f, 11f, 11f, 2f); rect(4f, 16f, 6f, 2f) }
        G.MORE -> { rect(10.5f, 4f, 3f, 3f); rect(10.5f, 10.5f, 3f, 3f); rect(10.5f, 17f, 3f, 3f) }
        G.CLOSE -> { line(5.5f, 5.5f, 18.5f, 18.5f, 2.4f); line(18.5f, 5.5f, 5.5f, 18.5f, 2.4f) }
        G.CHECK -> poly(4f, 12.5f, 9.5f, 18f, 20f, 6.5f, fill = false, w = 2.6f)
        G.ARROW_DL -> { poly(5f, 9f, 5f, 19f, 15f, 19f, 15f, 15.5f, 11f, 15.5f, 19.5f, 7f, 17f, 4.5f, 8.5f, 13f, 8.5f, 9f) }
        G.ARROW_UR -> rotate(180f) { poly(5f, 9f, 5f, 19f, 15f, 19f, 15f, 15.5f, 11f, 15.5f, 19.5f, 7f, 17f, 4.5f, 8.5f, 13f, 8.5f, 9f) }
        G.DOWN -> poly(5f, 9f, 12f, 16f, 19f, 9f, fill = false, w = 2.4f)
        G.BACK -> poly(15f, 5f, 8f, 12f, 15f, 19f, fill = false, w = 2.4f)
        G.HIDE -> {
            poly(2.5f, 12f, 7f, 7f, 12f, 5.5f, 17f, 7f, 21.5f, 12f, 17f, 17f, 12f, 18.5f, 7f, 17f, fill = false)
            ring(12f, 12f, 3f)
            line(4f, 20f, 20f, 4f, 2.2f)
        }
        G.EYE -> {
            poly(2.5f, 12f, 7f, 7f, 12f, 5.5f, 17f, 7f, 21.5f, 12f, 17f, 17f, 12f, 18.5f, 7f, 17f, fill = false)
            drawCircle(c, 3.2f * u, p(12f, 12f))
        }
        G.TRASH -> { rect(4f, 5f, 16f, 2f); rect(9f, 2.5f, 6f, 2f); poly(6f, 8.5f, 18f, 8.5f, 17f, 21f, 7f, 21f, fill = false) }
        G.UNDO -> { poly(9f, 4f, 4f, 9f, 9f, 14f); poly(5f, 9f, 15f, 9f, 19f, 12.5f, 19f, 16f, 15f, 19.5f, 9f, 19.5f, fill = false) }
        G.FOLDER -> poly(3f, 5f, 10f, 5f, 12f, 7.5f, 21f, 7.5f, 21f, 19f, 3f, 19f, fill = false)
        G.DICE -> {
            poly(4f, 4f, 20f, 4f, 20f, 20f, 4f, 20f, fill = false)
            rect(7f, 7f, 3f, 3f); rect(14f, 14f, 3f, 3f); rect(10.5f, 10.5f, 3f, 3f); rect(14f, 7f, 3f, 3f); rect(7f, 14f, 3f, 3f)
        }
        G.QUEUE -> { rect(3f, 5f, 13f, 2f); rect(3f, 10f, 13f, 2f); rect(3f, 15f, 8f, 2f); poly(14f, 13.5f, 21f, 17.5f, 14f, 21.5f) }
        G.FX -> {
            rect(5f, 3f, 2f, 18f); rect(11f, 3f, 2f, 18f); rect(17f, 3f, 2f, 18f)
            rect(3.5f, 13f, 5f, 3.5f); rect(9.5f, 6f, 5f, 3.5f); rect(15.5f, 15f, 5f, 3.5f)
        }
        G.TIMER -> { ring(12f, 13f, 7.5f); rect(10f, 2f, 4f, 2f); line(12f, 13f, 12f, 8.5f, 2.2f); line(12f, 13f, 15f, 15f, 2.2f) }
        G.LOOP -> { rect(4f, 5f, 2.4f, 14f); rect(17.6f, 5f, 2.4f, 14f); line(8f, 12f, 16f, 12f, 2f); poly(13f, 9f, 16.5f, 12f, 13f, 15f) }
        G.EXPORT -> { poly(4f, 10f, 4f, 20f, 20f, 20f, 20f, 10f, fill = false); rect(11f, 3f, 2.2f, 11f); poly(7.5f, 7f, 12.1f, 2f, 16.7f, 7f) }
        G.SAVE -> { poly(4f, 4f, 17f, 4f, 20f, 7f, 20f, 20f, 4f, 20f, fill = false); rect(8f, 4f, 7f, 5f); rect(7f, 13f, 10f, 7f) }
        G.RESTORE -> { poly(4f, 14f, 4f, 20f, 20f, 20f, 20f, 14f, fill = false); rect(11f, 8f, 2.2f, 10f); poly(7.5f, 9f, 12.1f, 3f, 16.7f, 9f) }
        G.DRAG -> { rect(5f, 8f, 14f, 2f); rect(5f, 14f, 14f, 2f) }
        G.SHARE -> { drawCircle(c, 2.8f * u, p(6f, 12f)); drawCircle(c, 2.8f * u, p(18f, 5.5f)); drawCircle(c, 2.8f * u, p(18f, 18.5f)); line(6f, 12f, 18f, 5.5f); line(6f, 12f, 18f, 18.5f) }
        G.INFO -> { ring(12f, 12f, 9f); rect(11f, 10.5f, 2.2f, 7f); rect(11f, 6.5f, 2.2f, 2.2f) }
        G.DISC -> { ring(12f, 12f, 9f); drawCircle(c, 2.5f * u, p(12f, 12f)) }
        G.LIST, G.LIB -> { rect(3f, 5f, 18f, 2f); rect(3f, 11f, 18f, 2f); rect(3f, 17f, 12f, 2f) }
        G.LOCK -> { poly(7f, 11f, 7f, 7f, 12f, 3.5f, 17f, 7f, 17f, 11f, fill = false); rect(4.5f, 11f, 15f, 10f) }
        G.GEAR -> { ring(12f, 12f, 6.5f, 2.6f); for (i in 0 until 8) rotate(i * 45f, p(12f, 12f)) { rect(10.8f, 1.8f, 2.4f, 4f) } }
        G.PIN -> { poly(8f, 3f, 16f, 3f, 15f, 10f, 18f, 13f, 6f, 13f, 9f, 10f); rect(11f, 13f, 2f, 8f) }
    }
}
