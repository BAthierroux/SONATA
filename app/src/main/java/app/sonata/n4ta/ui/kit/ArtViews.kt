@file:OptIn(ExperimentalCoroutinesApi::class)

package app.sonata.n4ta.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.art.Seeds
import app.sonata.n4ta.art.Shapes
import app.sonata.n4ta.data.ArtStyle
import app.sonata.n4ta.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

private val artIo = Dispatchers.IO.limitedParallelism(4)

@Composable
fun rememberSource(song: Song?, size: Int): State<ImageBitmap?> =
    produceState<ImageBitmap?>(null, song?.key, song?.coverRev, size) {
        value = song?.let { s -> withContext(artIo) { SonataApp.instance.art.source(s, size)?.asImageBitmap() } }
    }

@Composable
fun rememberMask(song: Song?, size: Int): State<ImageBitmap?> =
    produceState<ImageBitmap?>(null, song?.key, song?.coverRev, size) {
        value = song?.let { s -> withContext(Dispatchers.Default) { SonataApp.instance.art.mask(s, size).asImageBitmap() } }
    }

/** luminance -> mix(dark, light), with a little extra contrast. A poster duotone. */
fun duotone(dark: Color, light: Color, contrast: Float = 1.3f): ColorFilter {
    val k = contrast
    val off = 0.5f - 0.5f * k
    fun row(d: Float, l: Float): FloatArray {
        val span = l - d
        return floatArrayOf(span * 0.299f * k, span * 0.587f * k, span * 0.114f * k, 0f, (d + span * off) * 255f)
    }
    val r = row(dark.red, light.red)
    val g = row(dark.green, light.green)
    val b = row(dark.blue, light.blue)
    return ColorFilter.colorMatrix(ColorMatrix(r + g + b + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
}

private fun DrawScope.accentShape(kind: Int, seed: Int, color: Color, scale: Float, spin: Float) {
    val w = size.width
    val h = size.height
    scale(scale, scale, pivot = Offset(w / 2, h / 2)) {
        when (kind) {
            0 -> drawCircle(color, w * 0.34f, Offset(w * 0.56f, h * 0.44f))
            1 -> rotate(spin, Offset(w / 2, h / 2)) {
                val pts = Shapes.burst(seed)
                val path = Path()
                for (i in 0 until pts.size / 2) {
                    val x = w / 2 + pts[i * 2] * w * 0.5f
                    val y = h / 2 + pts[i * 2 + 1] * h * 0.5f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, color)
            }
            else -> drawRect(color, Offset(w * 0.52f, 0f), Size(w * 0.34f, h))
        }
    }
}

/**
 * The big poster artwork: an accent shape that pulses with the beat behind a halftone
 * print of the cover (or of a generated typographic cover when the song has none).
 */
@Composable
fun PosterArt(song: Song?, modifier: Modifier = Modifier, style: ArtStyle = LocalSettings.current.artStyle) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val mask by rememberMask(song, 720)
    val src by rememberSource(if (style == ArtStyle.HALFTONE) null else song, 720)
    val key = song?.key ?: "none"
    val kind = remember(key) { Seeds.shape(key) }
    val seed = remember(key) { Seeds.of(key) }
    val reduce = LocalSettings.current.reduceMotion
    Canvas(modifier) {
        val p = live.pulse
        val accent = live.accent
        val dst = IntSize(size.width.toInt(), size.height.toInt())
        drawRect(pal.paper2)
        when {
            style == ArtStyle.ORIGINAL && src != null -> {
                drawImage(src!!, dstSize = dst, filterQuality = FilterQuality.Medium)
                drawRect(accent, Offset(0f, size.height - 6.dp.toPx() * (1 + p)), Size(size.width, 6.dp.toPx() * (1 + p)))
            }
            style == ArtStyle.DUOTONE && src != null -> {
                drawImage(src!!, dstSize = dst, colorFilter = duotone(pal.ink, accent), filterQuality = FilterQuality.Medium)
            }
            else -> {
                val spin = if (reduce) 0f else (live.positionMs % 60_000L) / 60_000f * 360f * 0.25f
                accentShape(kind, seed, accent, 1f + p * 0.09f, spin)
                mask?.let { drawImage(it, dstSize = dst, colorFilter = ColorFilter.tint(pal.ink), filterQuality = FilterQuality.Medium) }
            }
        }
    }
}

/** Small list artwork: high-contrast black & white, duotone accent when it's playing. */
@Composable
fun Thumb(song: Song, modifier: Modifier = Modifier, playing: Boolean = false) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val src by rememberSource(song, 160)
    Box(modifier.drawBehind { drawRect(pal.paper3) }, contentAlignment = Alignment.Center) {
        if (src == null) SText(song.initial, Type.h3, color = pal.ink.copy(alpha = 0.75f))
        Canvas(Modifier.fillMaxSize()) {
            val img = src
            val dst = IntSize(size.width.toInt(), size.height.toInt())
            if (img != null) {
                drawImage(
                    img, dstSize = dst, filterQuality = FilterQuality.Low,
                    colorFilter = if (playing) duotone(pal.ink, live.accent) else duotone(Color(0xFF141414), Color(0xFFE8E5DF), 1.2f),
                )
            }
            if (playing) {
                val s = size.width * (0.2f + live.pulse * 0.22f + live.kick * 0.18f)
                drawRect(live.accent, Offset(0f, size.height - s), Size(s, s))
            }
        }
    }
}

/** Seek bar shaped like the song's loudness; tap or drag to jump. */
@Composable
fun WaveSeek(durationMs: Long, modifier: Modifier = Modifier, bars: Int = 64, onSeek: (Long) -> Unit) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val map by SonataApp.instance.pulse.current.collectAsState()
    val wave = remember(map, bars) { map?.waveform(bars) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = durationMs.coerceAtLeast(1)
    Canvas(
        modifier
            .pointerInput(dur) {
                detectTapGestures { onSeek((it.x / size.width * dur).toLong()) }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { drag?.let { onSeek((it * dur).toLong()) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            },
    ) {
        val frac = drag ?: (live.positionMs.toFloat() / dur).coerceIn(0f, 1f)
        val step = size.width / bars
        val bw = step * 0.56f
        val mid = size.height / 2
        val accent = live.accent
        for (i in 0 until bars) {
            val v = wave?.get(i) ?: (0.18f + 0.1f * ((i * 37) % 7) / 7f)
            val hh = (v * 0.92f + 0.06f) * size.height
            val x = i * step + (step - bw) / 2
            val played = (i + 0.5f) / bars <= frac
            drawRect(if (played) accent else pal.ink.copy(alpha = 0.22f), Offset(x, mid - hh / 2), Size(bw, hh))
        }
        val px = frac * size.width
        drawRect(pal.ink, Offset(px - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}
