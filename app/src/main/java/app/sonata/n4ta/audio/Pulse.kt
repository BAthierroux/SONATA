package app.sonata.n4ta.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import android.util.LruCache
import app.sonata.n4ta.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Loudness + "punch" (bass transients) for a whole song, one value every [hopMs].
 * Looked up with the player position, so the UI pulse lines up with what you hear,
 * at any speed.
 */
class PulseMap(val hopMs: Int, val level: ByteArray, val punch: ByteArray) {
    val size get() = level.size

    private fun sample(arr: ByteArray, posMs: Long): Float {
        if (arr.isEmpty() || posMs < 0) return 0f
        val x = posMs.toFloat() / hopMs
        val i = x.toInt()
        if (i >= arr.size - 1) return if (i < arr.size) (arr[i].toInt() and 0xFF) / 255f else 0f
        val a = (arr[i].toInt() and 0xFF) / 255f
        val b = (arr[i + 1].toInt() and 0xFF) / 255f
        return a + (b - a) * (x - i)
    }

    fun levelAt(posMs: Long) = sample(level, posMs)
    fun punchAt(posMs: Long) = sample(punch, posMs)

    /** a 0..1 "how hard is it hitting right now" value */
    fun energyAt(posMs: Long): Float {
        val p = punchAt(posMs)
        val l = levelAt(posMs)
        return (p * 0.72f + l * l * 0.4f).coerceIn(0f, 1f)
    }

    /** Downsampled loudness for a waveform seek bar. */
    fun waveform(bars: Int): FloatArray {
        if (level.isEmpty()) return FloatArray(bars)
        val out = FloatArray(bars)
        val per = level.size.toFloat() / bars
        for (b in 0 until bars) {
            val s = (b * per).toInt()
            val e = ((b + 1) * per).toInt().coerceAtMost(level.size).coerceAtLeast(s + 1)
            var m = 0
            for (i in s until e) m = max(m, level[i].toInt() and 0xFF)
            out[b] = m / 255f
        }
        return out
    }
}

object PulseAnalyzer {
    const val HOP_MS = 20

    private class Floats {
        var data = FloatArray(4096)
        var n = 0
        fun add(v: Float) {
            if (n == data.size) data = data.copyOf(data.size * 2)
            data[n++] = v
        }
    }

    fun analyze(context: Context, uri: Uri, cancelled: () -> Boolean): PulseMap? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i; fmt = f; break
                }
            }
            if (track < 0 || fmt == null) return null
            ex.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(fmt, null, null, 0)
            dec.start()

            var sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idle = 0

            val levels = Floats()
            val basses = Floats()
            var lp = 0f
            var lpCoef = 1f - exp(-2.0 * Math.PI * 150.0 / sampleRate).toFloat()
            var hopFrames = sampleRate * HOP_MS / 1000
            var acc = 0f
            var accBass = 0f
            var count = 0

            while (!outputDone) {
                if (cancelled()) return null
                if (!inputDone) {
                    val inIdx = dec.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val buf = dec.getInputBuffer(inIdx)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val outIdx = dec.dequeueOutputBuffer(info, 5_000)
                when {
                    outIdx >= 0 -> {
                        idle = 0
                        val ob = dec.getOutputBuffer(outIdx)
                        if (ob != null && info.size > 0) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            ob.order(ByteOrder.nativeOrder())
                            val bps = if (floatPcm) 4 else 2
                            val frameBytes = bps * channels
                            val frames = info.size / frameBytes
                            var p = info.offset
                            for (f in 0 until frames) {
                                var m = 0f
                                for (c in 0 until channels) {
                                    m += if (floatPcm) ob.getFloat(p) else ob.getShort(p) / 32768f
                                    p += bps
                                }
                                m /= channels
                                lp += (m - lp) * lpCoef
                                acc += m * m
                                accBass += lp * lp
                                if (++count >= hopFrames) {
                                    levels.add(sqrt(acc / count))
                                    basses.add(sqrt(accBass / count))
                                    acc = 0f; accBass = 0f; count = 0
                                }
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = dec.outputFormat
                        sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        hopFrames = (sampleRate * HOP_MS / 1000).coerceAtLeast(1)
                        lpCoef = 1f - exp(-2.0 * Math.PI * 150.0 / sampleRate).toFloat()
                    }
                    else -> if (inputDone && ++idle > 400) outputDone = true
                }
            }
            if (levels.n < 10) return null
            return finish(levels, basses)
        } catch (e: Exception) {
            Log.w("Pulse", "analysis failed for $uri", e)
            return null
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    private fun percentile(a: FloatArray, n: Int, q: Float): Float {
        if (n == 0) return 1f
        val c = a.copyOf(n)
        c.sort()
        return c[((n - 1) * q).toInt()].coerceAtLeast(1e-6f)
    }

    private fun finish(levels: Floats, basses: Floats): PulseMap {
        val n = levels.n
        val lvl = levels.data
        val bass = basses.data
        val lMax = percentile(lvl, n, 0.97f)
        // punch = bass energy above its own slow average (kicks, drops)
        val punch = FloatArray(n)
        var slow = bass[0]
        val a = HOP_MS / 320f
        for (i in 0 until n) {
            slow += (bass[i] - slow) * a
            punch[i] = (bass[i] - slow * 1.05f).coerceAtLeast(0f)
        }
        val pMax = percentile(punch, n, 0.96f)
        val lb = ByteArray(n) { ((lvl[it] / lMax).coerceIn(0f, 1f) * 255).toInt().toByte() }
        val pb = ByteArray(n) { ((punch[it] / pMax).coerceIn(0f, 1f) * 255).toInt().toByte() }
        return PulseMap(HOP_MS, lb, pb)
    }
}

/** Caches pulse maps in memory and on disk; analyses the current and next songs on demand. */
class PulseRepo(private val context: Context, private val scope: CoroutineScope) {
    private val mem = LruCache<String, PulseMap>(12)
    private val mutex = Mutex()
    private val dir = File(context.cacheDir, "pulse").apply { mkdirs() }
    private val _current = MutableStateFlow<PulseMap?>(null)
    val current: StateFlow<PulseMap?> = _current
    @Volatile
    private var currentKey: String? = null

    fun get(key: String): PulseMap? = mem.get(key)

    fun setCurrent(song: Song?) {
        currentKey = song?.key
        if (song == null) {
            _current.value = null
            return
        }
        val cached = mem.get(song.key)
        _current.value = cached
        if (cached == null) request(song)
    }

    fun request(song: Song) {
        if (mem.get(song.key) != null) return
        scope.launch(Dispatchers.Default) {
            val map = mutex.withLock { mem.get(song.key) ?: load(song) }
            if (map != null && song.key == currentKey) _current.value = map
        }
    }

    private suspend fun load(song: Song): PulseMap? = withContext(Dispatchers.IO) {
        val f = File(dir, song.key.replace('/', '_') + ".pm")
        readFile(f)?.let { mem.put(song.key, it); return@withContext it }
        val map = PulseAnalyzer.analyze(context, song.uri) { false } ?: return@withContext null
        mem.put(song.key, map)
        writeFile(f, map)
        map
    }

    private fun readFile(f: File): PulseMap? = try {
        if (!f.exists()) null else DataInputStream(f.inputStream().buffered()).use { inp ->
            if (inp.readInt() != MAGIC) return null
            val hop = inp.readInt()
            val n = inp.readInt()
            val l = ByteArray(n).also { inp.readFully(it) }
            val p = ByteArray(n).also { inp.readFully(it) }
            PulseMap(hop, l, p)
        }
    } catch (_: Exception) {
        null
    }

    private fun writeFile(f: File, m: PulseMap) {
        try {
            DataOutputStream(f.outputStream().buffered()).use { o ->
                o.writeInt(MAGIC); o.writeInt(m.hopMs); o.writeInt(m.size)
                o.write(m.level); o.write(m.punch)
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val MAGIC = 0x534E5031 // "SNP1"
    }
}
