package app.sonata.n4ta.ui.kit

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen poster backdrops, one per part of the app, drawn behind the content.
 * Built from the reference posters: the pixel-halftone sun, graph paper with crop marks and
 * barcodes, a halftone signal field, the red tear with redaction bars, and the thermal crowd
 * with detection boxes. Only paper, ink and the live accent are used, and the loud parts sit
 * at the edges so lists stay readable. Everything moves with the music.
 */
enum class Scene { SOLAR, SCHEMATIC, SIGNAL, REDACTED, THERMAL, STAGE }

@Composable
fun Backdrop(scene: Scene, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val measurer = rememberTextMeasurer(cacheSize = 48)
    Spacer(
        modifier
            .fillMaxSize()
            .drawWithCache {
                when (scene) {
                    Scene.SOLAR -> solar(pal, live, measurer)
                    Scene.SCHEMATIC -> schematic(pal, live, measurer)
                    Scene.SIGNAL -> signal(pal, live, measurer)
                    Scene.REDACTED -> redacted(pal, live, measurer)
                    Scene.THERMAL -> thermal(pal, live, measurer)
                    Scene.STAGE -> stage(pal, live)
                }
            },
    )
}

/** An accent glow around the edges that flashes on every beat. Draws over the content. */
fun Modifier.beatFrame(live: Live): Modifier = this.drawWithContent {
    drawContent()
    val a = (live.kick * 0.42f + live.pulse * 0.10f).coerceAtMost(0.5f)
    if (a < 0.01f) return@drawWithContent
    val c = live.accent
    val d = 26.dp.toPx() * (0.6f + live.kick * 0.6f)
    val clear = Color.Transparent
    drawRect(Brush.verticalGradient(listOf(c.copy(alpha = a), clear), 0f, d), Offset.Zero, Size(size.width, d))
    drawRect(Brush.verticalGradient(listOf(clear, c.copy(alpha = a)), size.height - d, size.height), Offset(0f, size.height - d), Size(size.width, d))
    drawRect(Brush.horizontalGradient(listOf(c.copy(alpha = a), clear), 0f, d), Offset.Zero, Size(d, size.height))
    drawRect(Brush.horizontalGradient(listOf(clear, c.copy(alpha = a)), size.width - d, size.width), Offset(size.width - d, 0f), Size(d, size.height))
}

// ------------------------------------------------------------------ halftone helper

/** Per-dot size, 0..1 of the cell. A fun interface so nothing gets boxed per dot. */
private fun interface DotSize {
    fun at(i: Int): Float
}

/**
 * A grid of dots drawn with a handful of native drawPoints calls (dots are bucketed by size),
 * so a thousand-dot halftone redraws every frame for almost nothing.
 */
private class Halftone(capacity: Int, private val buckets: Int = 14) {
    val xs = FloatArray(capacity)
    val ys = FloatArray(capacity)
    val w = FloatArray(capacity)
    var n = 0
        private set
    private val bx = Array(buckets) { FloatArray(capacity * 2) }
    private val bn = IntArray(buckets)
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
    }

    fun add(x: Float, y: Float, weight: Float) {
        if (n >= xs.size) return
        xs[n] = x; ys[n] = y; w[n] = weight; n++
    }

    fun draw(scope: DrawScope, color: Color, cell: Float, square: Boolean, size: DotSize) {
        bn.fill(0)
        for (i in 0 until n) {
            val s = size.at(i)
            if (s < 0.05f) continue
            val b = min(buckets - 1, (s.coerceAtMost(1f) * buckets).toInt())
            val arr = bx[b]
            val k = bn[b]
            arr[k] = xs[i]; arr[k + 1] = ys[i]
            bn[b] = k + 2
        }
        paint.color = color.toArgb()
        paint.strokeCap = if (square) android.graphics.Paint.Cap.SQUARE else android.graphics.Paint.Cap.ROUND
        scope.drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            for (b in 0 until buckets) {
                if (bn[b] == 0) continue
                paint.strokeWidth = cell * (b + 0.75f) / buckets
                nc.drawPoints(bx[b], 0, bn[b], paint)
            }
        }
    }
}

private fun smooth(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

private fun frac(x: Float) = x - floor(x)

/** 0..1 progress of the ring that fires on each beat. */
private fun ringT(live: Live, ms: Long, lengthMs: Float): Float =
    if (live.beatAt == 0L) 1f else ((ms - live.beatAt) / lengthMs).coerceIn(0f, 1f)

private val tiny = TextStyle(fontFamily = Fonts.mono, fontSize = 9.sp, letterSpacing = 0.6.sp)
private val tinyB = TextStyle(fontFamily = Fonts.mono, fontSize = 9.sp, letterSpacing = 0.6.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)

// ------------------------------------------------------------------ 01 LIBRARY: the halftone sun

private val BAYER = floatArrayOf(
    0f, 32f, 8f, 40f, 2f, 34f, 10f, 42f,
    48f, 16f, 56f, 24f, 50f, 18f, 58f, 26f,
    12f, 44f, 4f, 36f, 14f, 46f, 6f, 38f,
    60f, 28f, 52f, 20f, 62f, 30f, 54f, 22f,
    3f, 35f, 11f, 43f, 1f, 33f, 9f, 41f,
    51f, 19f, 59f, 27f, 49f, 17f, 57f, 25f,
    15f, 47f, 7f, 39f, 13f, 45f, 5f, 37f,
    63f, 31f, 55f, 23f, 61f, 29f, 53f, 21f,
).also { for (i in it.indices) it[i] = (it[i] + 0.5f) / 64f }

private fun CacheDrawScope.solar(pal: Palette, live: Live, tm: TextMeasurer): DrawResult {
    val w = size.width
    val h = size.height
    val cell = 7.dp.toPx()
    val cx = w * 0.86f
    val cy = h * 0.09f
    val r = w * 0.44f
    val reach = r * 1.5f
    // pixel sun: each cell is a full pixel, switched on by ordered (Bayer) dithering against
    // a radial falloff, so the disc frays into pixels at the edge like a halftone print
    val sun = Halftone(9000)
    val thr = FloatArray(9000)
    var row = 0
    var y = cell / 2
    while (y < min(h, cy + reach)) {
        var col = 0
        var x = w - cell / 2
        while (x > cx - reach && x > 0) {
            val d = hypot(x - cx, y - cy) / r
            val dy = (y - cy) / r
            // sunset bands through the lower part, thicker towards the bottom
            val band = dy > 0.3f && frac(dy * 6f) < (dy - 0.3f) * 0.9f
            if (d < 1.5f && !band) {
                thr[sun.n] = BAYER[(row and 7) * 8 + (col and 7)]
                sun.add(x, y, d)
            }
            x -= cell
            col++
        }
        y += cell
        row++
    }
    val ground = Halftone(3000)
    val gTop = h * 0.84f
    y = gTop
    row = 0
    while (y < h + cell) {
        var x = cell + if (row % 2 == 1) cell else 0f
        while (x < w) {
            ground.add(x, y, (y - gTop) / (h - gTop))
            x += cell * 2
        }
        y += cell * 1.4f
        row++
    }
    return onDrawBehind {
        val ms = System.currentTimeMillis()
        val p = live.pulse
        val k = live.kick
        val lv = live.level
        val accent = live.accent
        // the beat pushes the frayed edge outwards
        val grow = 1f + 0.06f * p + 0.12f * k
        sun.draw(this, accent, cell * 1.02f, square = true) { i ->
            val d = sun.w[i] / grow
            // 1 inside the core, falling to 0 past the rim
            val cover = 1f - smooth(0.62f, 1.18f, d)
            if (cover > thr[i]) 0.999f else 0f
        }
        val t = ringT(live, ms, 700f)
        if (t < 1f) {
            val rr = r * grow * (1.1f + t * 0.6f)
            drawCircle(accent.copy(alpha = (1 - t) * 0.8f), rr, Offset(cx, cy), style = Stroke((1 - t) * 5.dp.toPx() + 1f))
        }
        drawCircle(pal.ink.copy(alpha = 0.22f), r * 1.55f, Offset(cx, cy), style = Stroke(1.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 9f), (ms / 40f) % 14f)))
        ground.draw(this, pal.ink.copy(alpha = 0.07f), cell * 2f, square = false) { i ->
            val g = ground.w[i]
            g * (0.55f + 0.3f * lv) + k * 0.1f * g
        }
    }
}

// ------------------------------------------------------------------ 02 LISTS: graph paper, crop marks, barcode

private fun CacheDrawScope.schematic(pal: Palette, live: Live, tm: TextMeasurer): DrawResult {
    val w = size.width
    val h = size.height
    val minor = 8.dp.toPx()
    val major = minor * 5
    val rnd = Random(7)
    // barcode: horizontal bars down the right edge
    val bars = ArrayList<Pair<Float, Float>>()
    var by = h * 0.18f
    while (by < h * 0.82f) {
        val t = (1 + rnd.nextInt(4)) * 1.6.dp.toPx()
        bars += by to t
        by += t + (1 + rnd.nextInt(3)) * 1.6.dp.toPx()
    }
    val labels = (0..(h / (major * 2)).toInt()).map { tm.measure(pad3(it * 80), tiny) }
    val code = tm.measure("SET—LIST / 0${1 + (w.toInt() % 8)}", tinyB)
    val tx = w * 0.13f
    val ty = h * 0.84f
    return onDrawBehind {
        val ms = System.currentTimeMillis()
        val p = live.pulse
        val k = live.kick
        val accent = live.accent
        val ink = pal.ink
        // graph paper
        var x = 0f
        while (x < w) { drawLine(ink.copy(alpha = if ((x / minor).toInt() % 5 == 0) 0.08f else 0.035f), Offset(x, 0f), Offset(x, h), 1f); x += minor }
        var y = 0f
        while (y < h) { drawLine(ink.copy(alpha = if ((y / minor).toInt() % 5 == 0) 0.08f else 0.035f), Offset(0f, y), Offset(w, y), 1f); y += minor }
        // ruler down the left edge
        y = 0f
        var i = 0
        while (y < h) {
            val long = i % 5 == 0
            drawLine(ink.copy(alpha = 0.35f), Offset(0f, y), Offset(if (long) 9.dp.toPx() else 4.dp.toPx(), y), 1.2f)
            if (i % 10 == 0) labels.getOrNull(i / 10)?.let { drawText(it, color = ink.copy(alpha = 0.22f), topLeft = Offset(11.dp.toPx(), y - it.size.height / 2f)) }
            y += minor
            i++
        }
        // registration target, bottom left, beating
        val beatR = 1f + 0.06f * p + 0.1f * k
        drawLine(accent.copy(alpha = 0.35f), Offset(0f, ty), Offset(w, ty), 1.2f)
        drawLine(accent.copy(alpha = 0.35f), Offset(tx, 0f), Offset(tx, h), 1.2f)
        for (j in 1..3) drawCircle(accent.copy(alpha = 0.85f - j * 0.18f), j * 34.dp.toPx() * beatR, Offset(tx, ty), style = Stroke(if (j == 1) 3.dp.toPx() else 1.5.dp.toPx()))
        drawCircle(accent, 9.dp.toPx() * beatR, Offset(tx, ty))
        rotate((ms / 60f) % 360f, Offset(tx, ty)) {
            drawCircle(ink.copy(alpha = 0.5f), 120.dp.toPx(), Offset(tx, ty), style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 14f))))
        }
        val t = ringT(live, ms, 650f)
        if (t < 1f) drawCircle(accent.copy(alpha = (1 - t) * 0.7f), (34 + t * 120).dp.toPx(), Offset(tx, ty), style = Stroke(2.dp.toPx() * (1 - t) + 1f))
        drawText(code, color = ink.copy(alpha = 0.4f), topLeft = Offset(tx + 40.dp.toPx(), ty + 6.dp.toPx()))
        // barcode with a scanning laser
        val bx0 = w - 10.dp.toPx()
        val bw = 7.dp.toPx()
        val laser = h * 0.18f + (h * 0.64f) * (0.5f + 0.5f * sin(ms / 900.0).toFloat())
        for ((yy, th) in bars) {
            val hit = abs(yy - laser) < 22.dp.toPx()
            drawRect(if (hit) accent else ink.copy(alpha = 0.5f), Offset(bx0, yy), Size(bw * (if (hit) 1f + k * 0.4f else 1f), th))
        }
        drawLine(accent, Offset(bx0 - 6.dp.toPx(), laser), Offset(w, laser), 2.dp.toPx())
        // crop marks
        val m = 10.dp.toPx()
        val l = 18.dp.toPx()
        val st = 1.5.dp.toPx()
        for ((cx, cy) in listOf(m to m, w - m to m, m to h - m, w - m to h - m)) {
            val sx = if (cx < w / 2) 1 else -1
            val sy = if (cy < h / 2) 1 else -1
            drawLine(ink, Offset(cx, cy), Offset(cx + sx * l, cy), st)
            drawLine(ink, Offset(cx, cy), Offset(cx, cy + sy * l), st)
        }
    }
}

// ------------------------------------------------------------------ 03 FX: halftone signal field

private fun CacheDrawScope.signal(pal: Palette, live: Live, tm: TextMeasurer): DrawResult {
    val w = size.width
    val h = size.height
    val cell = 10.dp.toPx()
    val top = h * 0.72f
    val field = Halftone(5000)
    var y = top
    while (y < h + cell) {
        var x = cell / 2
        while (x < w) { field.add(x, y, 0f); x += cell }
        y += cell
    }
    return onDrawBehind {
        val ms = System.currentTimeMillis()
        val p = live.pulse
        val k = live.kick
        val lv = live.level
        val accent = live.accent
        val t = live.positionMs / 1000f + ms % 100_000L / 4000f
        val amp = (h - top) * (0.18f + 0.22f * lv + 0.22f * k)
        val base = top + (h - top) * 0.45f
        field.draw(this, accent.copy(alpha = 0.3f), cell, square = false) { i ->
            val x = field.xs[i] / w
            val wave = sin((x * 6.3f + t * 1.7f).toDouble()).toFloat() * 0.55f +
                sin((x * 13.1f - t * 2.3f).toDouble()).toFloat() * 0.3f +
                sin((x * 27.7f + t * 3.1f).toDouble()).toFloat() * 0.15f * (0.5f + p)
            val surface = base - wave * amp
            ((field.ys[i] - surface) / (h - top) * 2.2f).coerceIn(0f, 1f) * (0.75f + 0.3f * k)
        }
        // oscilloscope trace on top of the field
        val path = Path()
        var x = 0f
        while (x <= w) {
            val xf = x / w
            val v = sin((xf * 6.3f + t * 1.7f).toDouble()).toFloat() * 0.55f + sin((xf * 13.1f - t * 2.3f).toDouble()).toFloat() * 0.3f
            val yy = base - v * amp - 14.dp.toPx()
            if (x == 0f) path.moveTo(x, yy) else path.lineTo(x, yy)
            x += 6.dp.toPx()
        }
        drawPath(path, pal.ink.copy(alpha = 0.3f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        // log frequency ticks down the right edge, like a spectrum ruler
        val r0 = h * 0.12f
        val r1 = h * 0.62f
        for (j in 0..30) {
            val yy = r0 + (r1 - r0) * j / 30f
            val long = j % 10 == 0
            val lw = if (long) 9.dp.toPx() else if (j % 5 == 0) 6.dp.toPx() else 3.dp.toPx()
            drawLine(pal.ink.copy(alpha = 0.4f), Offset(w - lw, yy), Offset(w, yy), 1.2f)
        }
        // a level meter that rides the loudness
        val mh = (r1 - r0) * (0.15f + 0.85f * lv)
        drawRect(accent, Offset(w - 3.dp.toPx(), r1 - mh), Size(3.dp.toPx(), mh))
        drawLine(accent, Offset(0f, top), Offset(w * (0.25f + 0.75f * lv), top), 2.dp.toPx())
    }
}

// ------------------------------------------------------------------ 04 VAULT: the red tear and redaction

private fun CacheDrawScope.redacted(pal: Palette, live: Live, tm: TextMeasurer): DrawResult {
    val w = size.width
    val h = size.height
    val rnd = Random(11)
    fun torn(x0: Float, y0: Float, x1: Float, y1: Float, rough: Float): List<Offset> {
        val pts = ArrayList<Offset>()
        val len = hypot(x1 - x0, y1 - y0)
        val steps = (len / 6.dp.toPx()).toInt().coerceAtLeast(2)
        val nx = -(y1 - y0) / len
        val ny = (x1 - x0) / len
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val j = (rnd.nextFloat() - 0.5f) * rough + (if (rnd.nextInt(7) == 0) (rnd.nextFloat() - 0.5f) * rough * 2.5f else 0f)
            pts += Offset(x0 + (x1 - x0) * t + nx * j, y0 + (y1 - y0) * t + ny * j)
        }
        return pts
    }
    // a strip torn away from the top-right corner, red showing through
    val edgeA = torn(w * 0.30f, -20f, w + 20f, h * 0.38f, 14.dp.toPx())
    val edgeB = torn(w + 20f, h * 0.17f, w * 0.64f, -20f, 10.dp.toPx())
    val tear = Path().apply {
        moveTo(edgeA[0].x, edgeA[0].y)
        edgeA.forEach { lineTo(it.x, it.y) }
        edgeB.forEach { lineTo(it.x, it.y) }
        close()
    }
    // the paper fibre: a slightly fatter copy under the red
    val fibre = Path().apply {
        val grow = 4.dp.toPx()
        moveTo(edgeA[0].x - grow, edgeA[0].y)
        edgeA.forEach { lineTo(it.x - grow * 0.7f, it.y + grow) }
        edgeB.forEach { lineTo(it.x + grow * 0.7f, it.y - grow) }
        close()
    }
    // redaction: a "document" of black bars, bottom left
    val doc = ArrayList<Pair<Offset, Size>>()
    var y = h * 0.62f
    val lh = 13.dp.toPx()
    while (y < h - 8.dp.toPx()) {
        var x = 14.dp.toPx()
        while (x < w * 0.72f) {
            val ww = (22 + rnd.nextInt(80)).dp.toPx()
            doc += Offset(x, y) to Size(min(ww, w * 0.72f - x), lh * 0.62f)
            x += ww + (5 + rnd.nextInt(8)).dp.toPx()
        }
        y += lh
    }
    val stamp = tm.measure("CLASSIFIED", TextStyle(fontFamily = Fonts.anton, fontSize = 64.sp))
    val sub = tm.measure("FILE 04 · HIDDEN FROM SHUFFLE · EYES ONLY", tinyB)
    val dots = Halftone(4000)
    // ink halftone shading inside the tear along its lower edge
    var hy = 0f
    val cell = 7.dp.toPx()
    while (hy < h * 0.42f) {
        var hx = w * 0.28f
        while (hx < w) { dots.add(hx, hy, 0f); hx += cell }
        hy += cell
    }
    return onDrawBehind {
        val ms = System.currentTimeMillis()
        val p = live.pulse
        val k = live.kick
        val accent = live.accent
        val s = 1f + 0.04f * p + 0.06f * k
        // document bars, faint
        for ((o, sz) in doc) drawRect(pal.ink.copy(alpha = 0.05f), o, sz)
        // scanline sweeping down
        val sy = (ms % 5200L) / 5200f * h
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.16f)), sy - 60.dp.toPx(), sy), Offset(0f, sy - 60.dp.toPx()), Size(w, 60.dp.toPx()))
        drawLine(accent.copy(alpha = 0.6f), Offset(0f, sy), Offset(w, sy), 1.5f)
        // the stamp
        rotate(-11f, Offset(w * 0.5f, h * 0.48f)) {
            drawText(stamp, color = accent.copy(alpha = 0.13f + 0.25f * k), topLeft = Offset(w * 0.5f - stamp.size.width / 2f, h * 0.48f - stamp.size.height / 2f), drawStyle = Stroke(2.dp.toPx()))
        }
        // the tear, scaled from the corner with the beat
        scale(s, Offset(w, 0f)) {
            drawPath(fibre, pal.paper3)
            drawPath(tear, accent)
            clipPath(tear) {
                dots.draw(this, pal.ink.copy(alpha = 0.22f), cell, square = false) { i ->
                    // darker towards the lower torn edge (distance from the corner)
                    val d = hypot(w - dots.xs[i], dots.ys[i]) / (w * 0.75f)
                    smooth(0.45f, 0.95f, d) * (0.55f + 0.35f * k)
                }
            }
        }
        drawText(sub, color = pal.ink.copy(alpha = 0.6f), topLeft = Offset(14.dp.toPx(), h * 0.62f - sub.size.height - 6.dp.toPx()))
    }
}

// ------------------------------------------------------------------ 05 SYSTEM: thermal crowd

private class Person(val x: Float, val y: Float, val s: Float, val heat: Float, val tagged: Boolean, val id: Int)

private fun CacheDrawScope.thermal(pal: Palette, live: Live, tm: TextMeasurer): DrawResult {
    val w = size.width
    val h = size.height
    val rnd = Random(3)
    val people = ArrayList<Person>()
    val u = w / 6.5f
    // back row smaller and cooler, front row bigger and hotter
    for (row in 0..1) {
        val n = if (row == 0) 7 else 5
        for (i in 0 until n) {
            val x = (i + 0.5f + (rnd.nextFloat() - 0.5f) * 0.5f) * w / n
            val sc = if (row == 0) 0.7f + rnd.nextFloat() * 0.15f else 1f + rnd.nextFloat() * 0.2f
            val y = h * (if (row == 0) 0.86f else 0.98f)
            people += Person(x, y, sc * u, if (row == 0) 0.55f else 0.85f, tagged = (row == 1 && (i == 1 || i == 3)) || (row == 0 && i == 5), id = 700 + rnd.nextInt(99))
        }
    }
    val tags = people.filter { it.tagged }.associate { it.id to tm.measure("PERSON_0${it.id}", tinyB) }
    val rec = tm.measure("REC", tinyB)
    val cam = tm.measure("CAM_05 · THERMAL · 1/60", tiny)
    return onDrawBehind {
        val ms = System.currentTimeMillis()
        val k = live.kick
        val lv = live.level
        val accent = live.accent
        val ink = pal.ink
        // heat blobs
        for (pp in people) {
            val glow = (pp.heat * (0.75f + 0.35f * lv)).coerceAtMost(1f)
            val head = Offset(pp.x, pp.y - pp.s * 0.95f)
            drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = 0.22f * glow), ink.copy(alpha = 0.06f * glow), Color.Transparent), head, pp.s * 0.75f), pp.s * 0.75f, head)
            val body = Offset(pp.x, pp.y + pp.s * 0.2f)
            drawOval(
                Brush.radialGradient(listOf(ink.copy(alpha = 0.16f * glow), ink.copy(alpha = 0.04f * glow), Color.Transparent), body, pp.s * 1.1f),
                Offset(pp.x - pp.s * 1.05f, pp.y - pp.s * 0.45f), Size(pp.s * 2.1f, pp.s * 1.6f),
            )
        }
        // scanlines
        var y = 0f
        val step = 3.dp.toPx()
        while (y < h) { drawLine(ink.copy(alpha = 0.03f), Offset(0f, y), Offset(w, y), 1f); y += step }
        // detection boxes, nudged on every beat
        val beat = live.beat
        val st = (1.5f + k * 2f).dp.toPx()
        for (pp in people) {
            if (!pp.tagged) continue
            val r = Random(pp.id * 31 + beat)
            val jx = (r.nextFloat() - 0.5f) * 5.dp.toPx() * (0.3f + k)
            val jy = (r.nextFloat() - 0.5f) * 5.dp.toPx() * (0.3f + k)
            val left = pp.x - pp.s * 0.85f + jx
            val topY = pp.y - pp.s * 1.75f + jy
            val bw = pp.s * 1.7f
            val bh = pp.s * 1.95f
            drawRect(accent.copy(alpha = 0.4f + 0.5f * k), Offset(left, topY), Size(bw, bh), style = Stroke(st))
            val lay = tags[pp.id] ?: continue
            drawRect(accent.copy(alpha = 0.45f + 0.45f * k), Offset(left - st / 2, topY - lay.size.height - 3.dp.toPx()), Size(lay.size.width + 8.dp.toPx(), lay.size.height + 3.dp.toPx()))
            drawText(lay, color = OnAccent.copy(alpha = 0.85f), topLeft = Offset(left + 4.dp.toPx() - st / 2, topY - lay.size.height - 1.5.dp.toPx()))
            val conf = 0.80f + r.nextFloat() * 0.19f
            val cl = tm.measure("%.2f".format(conf), tiny)
            drawText(cl, color = accent.copy(alpha = 0.6f), topLeft = Offset(left + 2.dp.toPx(), topY + bh + 2.dp.toPx()))
        }
        // viewfinder corners
        val m = 12.dp.toPx()
        val l = 26.dp.toPx()
        val cs = 2.5.dp.toPx()
        for ((cx, cy) in listOf(m to m, w - m to m, m to h - m, w - m to h - m)) {
            val sx = if (cx < w / 2) 1 else -1
            val sy = if (cy < h / 2) 1 else -1
            drawLine(ink.copy(alpha = 0.7f), Offset(cx, cy), Offset(cx + sx * l, cy), cs)
            drawLine(ink.copy(alpha = 0.7f), Offset(cx, cy), Offset(cx, cy + sy * l), cs)
        }
        // REC blinks on the beat
        val on = (ms / 600) % 2 == 0L || k > 0.3f
        val rx = w - m - rec.size.width - 4.dp.toPx()
        val ry = h - m - rec.size.height - 8.dp.toPx()
        if (on) drawCircle(accent, 4.dp.toPx() * (1f + k * 0.5f), Offset(rx - 9.dp.toPx(), ry + rec.size.height / 2f))
        drawText(rec, color = ink, topLeft = Offset(rx, ry))
        drawText(cam, color = ink.copy(alpha = 0.6f), topLeft = Offset(m + 8.dp.toPx(), h - m - cam.size.height - 8.dp.toPx()))
    }
}

// ------------------------------------------------------------------ now playing: halftone ground + pill

private fun CacheDrawScope.stage(pal: Palette, live: Live): DrawResult {
    val w = size.width
    val h = size.height
    val cell = 8.dp.toPx()
    val ground = Halftone(4000)
    val gTop = h * 0.58f
    var y = gTop
    var row = 0
    while (y < h + cell) {
        var x = cell / 2 + if (row % 2 == 1) cell / 2 else 0f
        while (x < w) { ground.add(x, y, (y - gTop) / (h - gTop)); x += cell }
        y += cell
        row++
    }
    val pill = Path().apply {
        val pw = w * 0.9f
        val ph = w * 0.3f
        addRoundRect(androidx.compose.ui.geometry.RoundRect(-pw / 2, -ph / 2, pw / 2, ph / 2, CornerRadius(ph / 2)))
    }
    return onDrawBehind {
        val k = live.kick
        val lv = live.level
        val accent = live.accent
        // the pill, tilted, only its round end peeking in from the bottom-left corner
        translate(-w * 0.12f, h * 1.02f) {
            rotate(-28f, Offset.Zero) {
                scale(1f + 0.05f * k, Offset.Zero) {
                    drawPath(pill, accent.copy(alpha = 0.16f + 0.14f * k))
                    drawPath(pill, accent.copy(alpha = 0.6f), style = Stroke(2.dp.toPx()))
                }
            }
        }
        ground.draw(this, pal.ink.copy(alpha = 0.085f), cell, square = false) { i ->
            val g = ground.w[i]
            val wob = 0.5f + 0.5f * sin((ground.xs[i] / w * 9f + live.positionMs / 700f).toDouble()).toFloat()
            g * (0.55f + 0.45f * wob * lv) + k * 0.15f * g
        }
    }
}
