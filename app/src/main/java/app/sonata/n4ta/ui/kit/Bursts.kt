package app.sonata.n4ta.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * One-shot poster animations for actions: a pixel heart bursting for a favourite, a black
 * redaction bar for hiding, an accent wipe for loading a build, scrambled type for shuffle
 * and a rubber stamp for things that were saved. They float over everything, never take
 * touches, and get out of the way in about a second.
 */
enum class BurstKind(val ms: Int) {
    FAV(1150), UNFAV(850), HIDE(1250), UNHIDE(1000), BUILD(1100), SHUFFLE(950), STAMP(1350), DELETE(1200),
}

class Burst(val id: Long, val kind: BurstKind, val text: String, val sub: String?)

/** Holds the burst that is showing. */
class Bursts {
    var current by mutableStateOf<Burst?>(null)
    private var seq = 0L
    /** sideways jolt of the whole screen, 0 when still */
    var shake by mutableStateOf(0f)

    fun fire(kind: BurstKind, text: String, sub: String? = null) {
        current = Burst(++seq, kind, text, sub)
    }
}

private val pixelHeart = listOf(
    ".XX...XX.",
    "XXXX.XXXX",
    "XXXXXXXXX",
    "XXXXXXXXX",
    ".XXXXXXX.",
    "..XXXXX..",
    "...XXX...",
    "....X....",
)

private val scramble = "#%&@$?!01ソN4TA/<>+=*".toCharArray()

private val stampStyle = TextStyle(fontFamily = Fonts.anton, fontSize = 46.sp, lineHeight = 46.sp, letterSpacing = 1.sp)
private val heroStyle = TextStyle(fontFamily = Fonts.anton, fontSize = 64.sp, lineHeight = 62.sp)
private val monoStyle = TextStyle(fontFamily = Fonts.mono, fontSize = 12.sp, letterSpacing = 1.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)

private fun ease(t: Float) = 1 - (1 - t) * (1 - t) * (1 - t)
private fun back(t: Float): Float {
    val c1 = 2.2f
    val c3 = c1 + 1
    val u = t - 1
    return 1 + c3 * u * u * u + c1 * u * u
}
private fun span(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

@Composable
fun BurstHost(bursts: Bursts, modifier: Modifier = Modifier) {
    val b = bursts.current ?: return
    val pal = LocalPalette.current
    val live = LocalLive.current
    val reduce = LocalSettings.current.reduceMotion
    val tm = rememberTextMeasurer(cacheSize = 32)
    val t = remember(b.id) { Animatable(0f) }
    LaunchedEffect(b.id) {
        val total = if (reduce) min(b.kind.ms, 700) else b.kind.ms
        t.animateTo(1f, tween(total, easing = LinearEasing)) {
            // a jolt when something lands
            if (!reduce) {
                val impact = when (b.kind) {
                    BurstKind.STAMP, BurstKind.DELETE -> span(value, 0.18f, 0.42f)
                    BurstKind.FAV -> span(value, 0.12f, 0.35f)
                    BurstKind.HIDE -> span(value, 0.3f, 0.5f)
                    else -> 1f
                }
                bursts.shake = if (impact in 0.001f..0.999f) sin(impact * PI * 5).toFloat() * (1 - impact) * 9f else 0f
            }
        }
        bursts.shake = 0f
        if (bursts.current?.id == b.id) bursts.current = null
    }
    Canvas(modifier.fillMaxSize()) {
        val v = t.value
        when (b.kind) {
            BurstKind.FAV -> heart(v, live.accent, pal, tm, b, broken = false)
            BurstKind.UNFAV -> heart(v, pal.grey, pal, tm, b, broken = true)
            BurstKind.HIDE -> redact(v, live.accent, pal, tm, b, reveal = false)
            BurstKind.UNHIDE -> redact(v, live.accent, pal, tm, b, reveal = true)
            BurstKind.BUILD -> wipe(v, live.accent, pal, tm, b)
            BurstKind.SHUFFLE -> shuffle(v, live.accent, pal, tm, b)
            BurstKind.STAMP -> stamp(v, live.accent, pal, tm, b)
            BurstKind.DELETE -> stamp(v, pal.ink, pal, tm, b)
        }
    }
}

private fun DrawScope.fitted(tm: TextMeasurer, text: String, style: TextStyle, maxW: Float) =
    tm.measure(text, style, maxLines = 1, overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = maxW.toInt().coerceAtLeast(1)))

// ---------------------------------------------------------------- favourite

private fun DrawScope.heart(t: Float, color: Color, pal: Palette, tm: TextMeasurer, b: Burst, broken: Boolean) {
    val c = Offset(size.width / 2, size.height * 0.42f)
    val fade = 1 - span(t, 0.75f, 1f)
    val px = 15.dp.toPx()
    val gw = pixelHeart[0].length * px
    val gh = pixelHeart.size * px
    if (!broken) {
        // flash of accent behind everything
        val flash = (1 - span(t, 0f, 0.35f)) * 0.22f
        if (flash > 0) drawRect(color.copy(alpha = flash))
        val s = back(span(t, 0f, 0.38f)) * fade + (1 - fade) * 1.15f
        // squares flying out
        val r = Random(b.id)
        val fly = ease(span(t, 0.08f, 0.85f))
        repeat(22) {
            val a = r.nextFloat() * 2 * PI
            val dist = (90 + r.nextInt(160)).dp.toPx() * fly
            val sq = (5 + r.nextInt(10)).dp.toPx() * (1 - fly * 0.7f)
            val p = c + Offset((cos(a) * dist).toFloat(), (sin(a) * dist).toFloat())
            rotate(fly * 220f * (if (it % 2 == 0) 1 else -1), p) {
                drawRect(if (it % 3 == 0) pal.ink.copy(alpha = fade) else color.copy(alpha = fade), p - Offset(sq / 2, sq / 2), Size(sq, sq))
            }
        }
        scale(s, c) {
            pixelHeart.forEachIndexed { y, row ->
                row.forEachIndexed { x, ch ->
                    if (ch == 'X') drawRect(color.copy(alpha = fade), Offset(c.x - gw / 2 + x * px, c.y - gh / 2 + y * px), Size(px + 0.5f, px + 0.5f))
                }
            }
        }
        // rings
        for (i in 0..1) {
            val rt = span(t, 0.1f + i * 0.12f, 0.75f + i * 0.12f)
            if (rt in 0.001f..0.999f) drawCircle(color.copy(alpha = (1 - rt) * 0.8f), gw * (0.6f + rt * 1.4f), c, style = Stroke(6.dp.toPx() * (1 - rt) + 1f))
        }
    } else {
        // heart cracks down the middle and the halves fall away
        val fall = ease(span(t, 0.2f, 1f))
        val inT = ease(span(t, 0f, 0.2f))
        pixelHeart.forEachIndexed { y, row ->
            row.forEachIndexed { x, ch ->
                if (ch != 'X') return@forEachIndexed
                val left = x < row.length / 2 || (x == row.length / 2 && y % 2 == 0)
                val dx = (if (left) -1 else 1) * fall * 40.dp.toPx()
                val dy = fall * fall * 160.dp.toPx()
                val o = Offset(c.x - gw / 2 + x * px + dx, c.y - gh / 2 + y * px + dy)
                rotate((if (left) -1 else 1) * fall * 25f, c) {
                    drawRect(color.copy(alpha = inT * fade), o, Size(px + 0.5f, px + 0.5f))
                }
            }
        }
    }
    // label stamp
    val lt = span(t, 0.22f, 0.4f)
    if (lt > 0) {
        val lay = fitted(tm, b.text, monoStyle, size.width * 0.8f)
        val pad = 10.dp.toPx()
        val lw = lay.size.width + pad * 2
        val lh = lay.size.height + pad * 1.2f
        val o = Offset(c.x - lw / 2, c.y + gh * 0.75f + (1 - ease(lt)) * 30.dp.toPx())
        drawRect(pal.ink.copy(alpha = fade * ease(lt)), o, Size(lw, lh))
        drawText(lay, color = pal.paper.copy(alpha = fade * ease(lt)), topLeft = o + Offset(pad, pad * 0.6f))
        b.sub?.let {
            val s2 = fitted(tm, it, monoStyle.copy(fontSize = 10.sp), size.width * 0.8f)
            drawText(s2, color = pal.ink.copy(alpha = fade * ease(lt)), topLeft = Offset(c.x - s2.size.width / 2, o.y + lh + 6.dp.toPx()))
        }
    }
}

// ---------------------------------------------------------------- hide / unhide

private fun DrawScope.redact(t: Float, accent: Color, pal: Palette, tm: TextMeasurer, b: Burst, reveal: Boolean) {
    val barH = 84.dp.toPx()
    val y = size.height * 0.44f - barH / 2
    // the bar slams across, holds, and leaves to the right
    val inP = ease(span(t, 0f, 0.3f))
    val outP = ease(span(t, 0.78f, 1f))
    val x0 = size.width * outP
    val x1 = size.width * inP
    if (x1 <= x0) return
    drawRect(pal.ink.copy(alpha = 0.18f * (1 - outP)), Offset(0f, y + 8.dp.toPx()), Size(size.width, barH))
    drawRect(pal.ink, Offset(x0, y), Size(x1 - x0, barH))
    // little bars ("redacted text") above and below
    val r = Random(b.id)
    for (row in listOf(-1, 1)) {
        var x = 18.dp.toPx()
        val ry = if (row < 0) y - 16.dp.toPx() else y + barH + 8.dp.toPx()
        while (x < size.width - 18.dp.toPx()) {
            val w = (20 + r.nextInt(70)).dp.toPx()
            val e = min(x + w, x1)
            if (e > x && x >= x0) drawRect(pal.ink.copy(alpha = 0.85f), Offset(x, ry), Size(e - x, 8.dp.toPx()))
            x += w + 6.dp.toPx()
        }
    }
    clipRect(x0, y, x1, y + barH) {
        val head = fitted(tm, if (reveal) "RESTORED → LIBRARY" else "HIDDEN → VAULT", monoStyle, size.width - 40.dp.toPx())
        drawText(head, color = accent, topLeft = Offset(20.dp.toPx(), y + 14.dp.toPx()))
        val title = fitted(tm, b.text.uppercase(), stampStyle.copy(fontSize = 28.sp, lineHeight = 30.sp), size.width - 40.dp.toPx())
        drawText(title, color = pal.paper, topLeft = Offset(20.dp.toPx(), y + 32.dp.toPx()))
    }
    // the stamp lands on top
    val st = span(t, 0.28f, 0.42f)
    if (st > 0) {
        val word = if (reveal) "UNSEALED" else "REDACTED"
        val lay = tm.measure(word, stampStyle.copy(fontSize = 34.sp))
        val sc = 1f + (1 - ease(st)) * 1.4f
        val c = Offset(size.width * 0.68f, y + barH + 4.dp.toPx())
        val a = ease(st) * (1 - outP)
        rotate(-9f, c) {
            scale(sc, c) {
                val pad = 8.dp.toPx()
                val tl = c - Offset(lay.size.width / 2f + pad, lay.size.height / 2f + pad / 2)
                val sz = Size(lay.size.width + pad * 2, lay.size.height + pad)
                drawRect(pal.paper.copy(alpha = a * 0.9f), tl, sz)
                drawRect(accent.copy(alpha = a), tl, sz, style = Stroke(3.dp.toPx()))
                drawText(lay, color = accent.copy(alpha = a), topLeft = c - Offset(lay.size.width / 2f, lay.size.height / 2f))
            }
        }
    }
}

// ---------------------------------------------------------------- build loaded

private fun DrawScope.wipe(t: Float, accent: Color, pal: Palette, tm: TextMeasurer, b: Burst) {
    val bandH = 150.dp.toPx()
    val cy = size.height * 0.42f
    val skew = 60.dp.toPx()
    val inP = ease(span(t, 0f, 0.32f))
    val outP = ease(span(t, 0.7f, 1f))
    val w = size.width + skew * 2
    val x0 = -skew + w * outP
    val x1 = -skew + w * inP
    if (x1 <= x0) return
    val band = Path().apply {
        moveTo(x0 + skew, cy - bandH / 2)
        lineTo(x1 + skew, cy - bandH / 2)
        lineTo(x1, cy + bandH / 2)
        lineTo(x0, cy + bandH / 2)
        close()
    }
    drawPath(band, pal.ink, alpha = 1f)
    translate(0f, -10.dp.toPx()) { drawPath(band, accent) }
    clipRect(x0, cy - bandH, x1 + skew, cy + bandH) {
        val slide = (1 - ease(span(t, 0.05f, 0.45f))) * 120.dp.toPx() - outP * 80.dp.toPx()
        val lay = fitted(tm, b.text.uppercase(), heroStyle, size.width - 36.dp.toPx())
        drawText(lay, color = OnAccent, topLeft = Offset(18.dp.toPx() + slide, cy - lay.size.height / 2f - 16.dp.toPx()))
        val sub = fitted(tm, b.sub ?: "BUILD LOADED", monoStyle, size.width - 36.dp.toPx())
        drawText(sub, color = OnAccent, topLeft = Offset(20.dp.toPx() - slide * 0.5f, cy - bandH / 2 + 4.dp.toPx()))
        // tick marks along the bottom edge, like a ruler
        var x = 0f
        var i = 0
        while (x < size.width) {
            drawLine(OnAccent.copy(alpha = 0.8f), Offset(x, cy + bandH / 2 - 10.dp.toPx() - (if (i % 5 == 0) 10.dp.toPx() else 4.dp.toPx())), Offset(x, cy + bandH / 2 - 10.dp.toPx()), 2f)
            x += 8.dp.toPx(); i++
        }
    }
}

// ---------------------------------------------------------------- shuffle

private fun DrawScope.shuffle(t: Float, accent: Color, pal: Palette, tm: TextMeasurer, b: Burst) {
    val c = Offset(size.width / 2, size.height * 0.42f)
    val fade = 1 - span(t, 0.78f, 1f)
    // a grid of tiles flipping at random
    val n = 6
    val cell = 22.dp.toPx()
    val r = Random(b.id + (t * 14).toInt())
    for (y in 0 until n) for (x in 0 until n) {
        val on = r.nextFloat() < 0.45f
        val o = Offset(c.x - n * cell / 2 + x * cell, c.y - n * cell - 20.dp.toPx() + y * cell)
        val grow = ease(span(t, 0.02f * (x + y), 0.25f + 0.02f * (x + y)))
        if (on) drawRect((if ((x + y) % 4 == 0) pal.ink else accent).copy(alpha = fade), o + Offset(cell * (1 - grow) / 2, cell * (1 - grow) / 2), Size(cell * grow - 2f, cell * grow - 2f))
        else drawRect(pal.ink.copy(alpha = 0.25f * fade), o, Size(cell - 2f, cell - 2f), style = Stroke(1.5f))
    }
    // the word, letters resolving one by one
    val word = b.text.uppercase()
    val settled = (span(t, 0.15f, 0.6f) * word.length).toInt()
    val rr = Random((t * 30).toInt() + b.id.toInt())
    val shown = buildString {
        word.forEachIndexed { i, ch -> append(if (i < settled || ch == ' ') ch else scramble[rr.nextInt(scramble.size)]) }
    }
    val lay = fitted(tm, shown, heroStyle, size.width - 40.dp.toPx())
    val o = Offset(c.x - lay.size.width / 2, c.y + 4.dp.toPx())
    drawRect(accent.copy(alpha = fade), o - Offset(10.dp.toPx(), 2.dp.toPx()), Size(lay.size.width + 20.dp.toPx(), lay.size.height + 4.dp.toPx()))
    drawText(lay, color = OnAccent.copy(alpha = fade), topLeft = o)
    b.sub?.let {
        val s = fitted(tm, it, monoStyle, size.width - 40.dp.toPx())
        drawRect(pal.ink.copy(alpha = fade), Offset(c.x - s.size.width / 2 - 8.dp.toPx(), o.y + lay.size.height + 8.dp.toPx()), Size(s.size.width + 16.dp.toPx(), s.size.height + 8.dp.toPx()))
        drawText(s, color = pal.paper.copy(alpha = fade), topLeft = Offset(c.x - s.size.width / 2, o.y + lay.size.height + 12.dp.toPx()))
    }
}

// ---------------------------------------------------------------- rubber stamp

private fun DrawScope.stamp(t: Float, color: Color, pal: Palette, tm: TextMeasurer, b: Burst) {
    val c = Offset(size.width / 2, size.height * 0.42f)
    val land = span(t, 0f, 0.22f)
    val fade = 1 - span(t, 0.8f, 1f)
    val sc = 1f + (1 - ease(land)) * 1.6f
    val a = ease(land) * fade
    val word = fitted(tm, b.text.uppercase(), stampStyle, size.width * 0.78f)
    val sub = b.sub?.let { fitted(tm, it.uppercase(), monoStyle, size.width * 0.74f) }
    val pad = 16.dp.toPx()
    val w = maxOf(word.size.width.toFloat(), (sub?.size?.width ?: 0).toFloat()) + pad * 2
    val h = word.size.height + (sub?.size?.height?.plus(6.dp.toPx()) ?: 0f) + pad * 1.4f
    // ink spatter at impact
    if (land >= 1f) {
        val st = span(t, 0.22f, 0.6f)
        val r = Random(b.id)
        repeat(18) {
            val ang = r.nextFloat() * 2 * PI
            val d = (w / 2 + r.nextInt(70).dp.toPx()) * (0.8f + ease(st) * 0.4f)
            val p = c + Offset((cos(ang) * d).toFloat(), (sin(ang) * d * 0.55f).toFloat())
            drawCircle(color.copy(alpha = (1 - st) * 0.7f), (2 + r.nextInt(5)).dp.toPx() * (1 - st * 0.5f), p)
        }
    }
    rotate(-8f, c) {
        scale(sc, c) {
            val tl = c - Offset(w / 2, h / 2)
            drawRect(pal.paper.copy(alpha = a * 0.92f), tl, Size(w, h))
            drawRoundRect(color.copy(alpha = a), tl, Size(w, h), CornerRadius(6.dp.toPx()), style = Stroke(4.dp.toPx()))
            drawRoundRect(color.copy(alpha = a), tl + Offset(6.dp.toPx(), 6.dp.toPx()), Size(w - 12.dp.toPx(), h - 12.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            drawText(word, color = color.copy(alpha = a), topLeft = Offset(c.x - word.size.width / 2, tl.y + pad * 0.7f))
            sub?.let { drawText(it, color = color.copy(alpha = a), topLeft = Offset(c.x - it.size.width / 2, tl.y + pad * 0.7f + word.size.height + 6.dp.toPx())) }
            // worn ink: paper-coloured specks over the stamp
            val r = Random(b.id * 7)
            repeat(40) {
                drawCircle(pal.paper.copy(alpha = a * 0.8f), r.nextFloat() * 2.dp.toPx() + 0.5f, tl + Offset(r.nextFloat() * w, r.nextFloat() * h))
            }
        }
    }
    // a soft vignette so the stamp reads on any screen
    if (a > 0) drawRect(Brush.radialGradient(listOf(pal.paper.copy(alpha = 0.0f), pal.ink.copy(alpha = 0.10f * a)), c, size.maxDimension * 0.7f))
}
