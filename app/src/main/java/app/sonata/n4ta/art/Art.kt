package app.sonata.n4ta.art

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.core.content.res.ResourcesCompat
import app.sonata.n4ta.R
import app.sonata.n4ta.data.Song
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Deterministic little helpers so a song always gets the same poster. */
object Seeds {
    fun of(key: String): Int = key.hashCode() and 0x7fffffff
    fun shape(key: String): Int = of(key) % 3          // 0 sun, 1 burst, 2 block
    fun angle(key: String): Float = listOf(45f, 15f, 75f, 30f)[of(key) % 4]
}

object Shapes {
    /** Star burst as x,y pairs on a unit circle (radius 1), slightly hand-made looking. */
    fun burst(seed: Int, spikes: Int = 16, inner: Float = 0.52f): FloatArray {
        val rnd = java.util.Random(seed.toLong())
        val n = spikes * 2
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = (2 * PI * i / n - PI / 2).toFloat()
            val r = if (i % 2 == 0) 1f - rnd.nextFloat() * 0.22f else inner + rnd.nextFloat() * 0.12f
            out[i * 2] = cos(a) * r
            out[i * 2 + 1] = sin(a) * r
        }
        return out
    }

    fun burstPath(seed: Int, cx: Float, cy: Float, radius: Float, spikes: Int = 16): Path {
        val p = Path()
        val pts = burst(seed, spikes)
        for (i in 0 until pts.size / 2) {
            val x = cx + pts[i * 2] * radius
            val y = cy + pts[i * 2 + 1] * radius
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return p
    }
}

object Halftone {
    /**
     * Turns an image into a black dot screen on a transparent bitmap. Dots grow with darkness,
     * the grid is rotated like a print screen, levels are stretched for a punchy poster look.
     */
    fun render(src: Bitmap, size: Int, cell: Float, angleDeg: Float): Bitmap {
        val g = 160
        val small = Bitmap.createScaledBitmap(src, g, g, true)
        val px = IntArray(g * g)
        small.getPixels(px, 0, g, 0, 0, g, g)
        if (small !== src) small.recycle()
        val lum = FloatArray(g * g)
        val hist = IntArray(256)
        for (i in px.indices) {
            val c = px[i]
            val a = (c ushr 24) / 255f
            val r = (c shr 16) and 0xFF
            val gg = (c shr 8) and 0xFF
            val b = c and 0xFF
            var l = (0.299f * r + 0.587f * gg + 0.114f * b)
            l = l * a + 255f * (1 - a) // transparent = paper
            lum[i] = l
            hist[l.toInt().coerceIn(0, 255)]++
        }
        // auto levels (2%..98%)
        var lo = 0
        var hi = 255
        var acc = 0
        val total = g * g
        for (i in 0..255) { acc += hist[i]; if (acc > total * 0.02f) { lo = i; break } }
        acc = 0
        for (i in 255 downTo 0) { acc += hist[i]; if (acc > total * 0.02f) { hi = i; break } }
        val span = (hi - lo).coerceAtLeast(24).toFloat()
        val dark = FloatArray(g * g) { i ->
            val v = ((lum[i] - lo) / span).coerceIn(0f, 1f)
            (1f - v).let { it * it * 0.35f + it * 0.65f }
        }

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val rad = Math.toRadians(angleDeg.toDouble())
        val ca = cos(rad).toFloat()
        val sa = sin(rad).toFloat()
        val half = size / 2f
        val ext = size * 0.75f
        var y = -ext
        while (y <= ext) {
            var x = -ext
            while (x <= ext) {
                val ix = half + x * ca - y * sa
                val iy = half + x * sa + y * ca
                if (ix > -cell && iy > -cell && ix < size + cell && iy < size + cell) {
                    val d = sample(dark, g, ix / size * (g - 1), iy / size * (g - 1))
                    val r = cell * 0.5f * sqrt(d) * 1.2f
                    if (r > 0.4f) canvas.drawCircle(ix, iy, r, paint)
                }
                x += cell
            }
            y += cell
        }
        return out
    }

    private fun sample(a: FloatArray, g: Int, fx: Float, fy: Float): Float {
        val x = fx.coerceIn(0f, g - 1f)
        val y = fy.coerceIn(0f, g - 1f)
        val x0 = x.toInt(); val y0 = y.toInt()
        val x1 = min(x0 + 1, g - 1); val y1 = min(y0 + 1, g - 1)
        val tx = x - x0; val ty = y - y0
        val top = a[y0 * g + x0] * (1 - tx) + a[y0 * g + x1] * tx
        val bot = a[y1 * g + x0] * (1 - tx) + a[y1 * g + x1] * tx
        return top * (1 - ty) + bot * ty
    }
}

/**
 * Loads artwork from the phone and keeps processed versions around:
 *  - source: the real cover (or null)
 *  - mask: the halftone dot screen (real cover or a generated typographic poster)
 */
class ArtRepo(private val context: Context) {
    private val noArt = java.util.Collections.synchronizedSet(HashSet<String>())
    private val sources = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val masks = object : LruCache<String, Bitmap>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private var anton: Typeface? = null

    private fun antonFace(): Typeface {
        anton?.let { return it }
        val t = try { ResourcesCompat.getFont(context, R.font.anton) } catch (_: Exception) { null } ?: Typeface.DEFAULT_BOLD
        anton = t
        return t
    }

    private fun id(song: Song) = if (song.coverRev > 0) "${song.key}#${song.coverRev}" else song.key

    /** Real artwork (blocking): your own cover if you made one, else the file's. */
    fun source(song: Song, size: Int): Bitmap? {
        val id = id(song)
        val ck = "$id@$size"
        sources.get(ck)?.let { return it }
        if (id in noArt) return null
        val bmp = loadSource(song, size)
        if (bmp == null) noArt += id else sources.put(ck, bmp)
        return bmp
    }

    fun hasArt(song: Song): Boolean? = when {
        id(song) in noArt -> false
        sources.snapshot().keys.any { it.startsWith(id(song) + "@") } -> true
        else -> null
    }

    /** The file's own embedded / album artwork, ignoring custom covers (blocking). */
    fun fileArt(song: Song, size: Int): Bitmap? = loadSource(song.copy(coverRev = 0), size)

    private fun loadSource(song: Song, size: Int): Bitmap? {
        if (song.coverRev > 0) {
            val f = app.sonata.n4ta.data.Covers.file(context, song.key)
            if (f.exists()) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= size) sample *= 2
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.let { return scaleTo(it, size) }
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return context.contentResolver.loadThumbnail(song.uri, Size(size, size), null)
            } catch (_: Exception) {
            }
        } else {
            try {
                val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), song.albumId)
                context.contentResolver.openInputStream(art)?.use { s ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                    BitmapFactory.decodeStream(s, null, opts)?.let { return scaleTo(it, size) }
                }
            } catch (_: Exception) {
            }
        }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, song.uri)
            r.embeddedPicture?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.let { scaleTo(it, size) }
            }
        } catch (_: Exception) {
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    private fun scaleTo(b: Bitmap, size: Int): Bitmap {
        val s = min(b.width, b.height)
        if (s <= 0) return b
        val cropped = Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s)
        return if (s > size) Bitmap.createScaledBitmap(cropped, size, size, true) else cropped
    }

    /** A grayscale typographic image used when a song has no cover. */
    fun procedural(song: Song, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val seed = Seeds.of(song.key)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // soft shadow gradient from a corner
        val corner = seed % 4
        val gx = if (corner % 2 == 0) 0f else size.toFloat()
        val gy = if (corner < 2) size.toFloat() else 0f
        p.shader = RadialGradient(gx, gy, size * 1.1f, Color.argb(170, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        p.shader = null
        // huge initial
        p.typeface = antonFace()
        p.color = Color.BLACK
        p.textSize = size * 1.05f
        p.textAlign = Paint.Align.CENTER
        val dx = ((seed / 7) % 20 - 10) / 100f * size
        c.drawText(song.initial, size / 2f + dx, size * 0.93f, p)
        // a horizontal fade band to break the letter, like a print error
        p.shader = LinearGradient(0f, size * 0.55f, 0f, size * 0.75f, Color.TRANSPARENT, Color.argb(200, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRect(0f, size * 0.55f, size.toFloat(), size * 0.8f, p)
        return b
    }

    /** Halftone dots for this song, black on transparent. Blocking. */
    fun mask(song: Song, size: Int): Bitmap {
        val ck = "${id(song)}@$size"
        masks.get(ck)?.let { return it }
        val src = source(song, 512) ?: procedural(song, 512)
        val cell = (size / 62f).coerceAtLeast(3.2f)
        val m = Halftone.render(src, size, cell, Seeds.angle(song.key))
        masks.put(ck, m)
        return m
    }

    /** A full poster bitmap (for widget, notification and lock screen). Blocking. */
    fun poster(song: Song?, size: Int, accent: Int, paper: Int, ink: Int, original: Boolean = false): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(paper)
        if (song == null) {
            drawShape(c, 0, 1, size, accent)
            return out
        }
        if (original) {
            source(song, size)?.let { src ->
                c.drawBitmap(src, null, android.graphics.Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
                return out
            }
        }
        drawShape(c, Seeds.shape(song.key), Seeds.of(song.key), size, accent)
        val m = mask(song, size)
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN) }
        c.drawBitmap(m, null, android.graphics.Rect(0, 0, size, size), p)
        // corner squares
        val sq = size * 0.035f
        val sp = Paint().apply { color = accent }
        for (i in 0..2) c.drawRect(size * 0.06f + i * sq * 1.8f, size * 0.06f, size * 0.06f + i * sq * 1.8f + sq, size * 0.06f + sq, sp)
        return out
    }

    private fun drawShape(c: Canvas, kind: Int, seed: Int, size: Int, accent: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val s = size.toFloat()
        when (kind) {
            0 -> c.drawCircle(s * 0.56f, s * 0.44f, s * 0.34f, p)
            1 -> c.drawPath(Shapes.burstPath(seed, s * 0.5f, s * 0.5f, s * 0.5f), p)
            else -> c.drawRect(s * 0.52f, 0f, s * 0.86f, s, p)
        }
    }
}
