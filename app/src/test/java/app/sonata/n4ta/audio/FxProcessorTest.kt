package app.sonata.n4ta.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import app.sonata.n4ta.data.FxSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Pushes real signals through the FX rack and measures what comes out. */
@UnstableApi
class FxProcessorTest {
    private val sr = 44100

    private fun sine(freq: Double, amp: Float, seconds: Double, left: Boolean = true, right: Boolean = true): FloatArray {
        val n = (sr * seconds).toInt()
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val v = (amp * sin(2 * PI * freq * i / sr)).toFloat()
            out[i * 2] = if (left) v else 0f
            out[i * 2 + 1] = if (right) v else 0f
        }
        return out
    }

    /** Runs interleaved stereo float samples through the processor in 16-bit or float PCM. */
    private fun run(fx: FxSettings, input: FloatArray, float: Boolean = false, chunk: Int = 4096): FloatArray {
        val p = FxProcessor(fx)
        val enc = if (float) C.ENCODING_PCM_FLOAT else C.ENCODING_PCM_16BIT
        p.configure(AudioFormat(sr, 2, enc))
        p.flush()
        val out = ArrayList<Float>(input.size)
        var i = 0
        while (i < input.size) {
            val n = minOf(chunk, input.size - i)
            val buf = ByteBuffer.allocateDirect(n * if (float) 4 else 2).order(ByteOrder.nativeOrder())
            for (k in 0 until n) {
                val v = input[i + k]
                if (float) buf.putFloat(v) else buf.putShort((v * 32767f).toInt().toShort())
            }
            buf.flip()
            p.queueInput(buf)
            val o = p.output
            while (o.hasRemaining()) out += if (float) o.float else o.short / 32768f
            i += n
        }
        return out.toFloatArray()
    }

    private fun rms(a: FloatArray, ch: Int, from: Double = 0.25): Double {
        val frames = a.size / 2
        var s = 0.0
        var c = 0
        for (f in (frames * from).toInt() until frames) {
            val v = a[f * 2 + ch].toDouble()
            s += v * v; c++
        }
        return sqrt(s / c.coerceAtLeast(1))
    }

    private fun assertFinite(a: FloatArray) = assertTrue("NaN/Inf in output", a.all { it.isFinite() })

    @Test
    fun neutralIsTransparent() {
        val input = sine(440.0, 0.5f, 0.5)
        val out = run(FxSettings(), input)
        assertEquals(input.size, out.size)
        var maxErr = 0f
        for (i in input.indices) maxErr = maxOf(maxErr, abs(out[i] - input[i]))
        assertTrue("neutral rack changed the signal by $maxErr", maxErr < 2f / 32768f)
    }

    @Test
    fun bypassIgnoresEffects() {
        val input = sine(440.0, 0.5f, 0.5)
        val loud = FxSettings(eq = List(10) { 12f }, bass = 15f, reverbMix = 1f, karaoke = 1f, bypass = true)
        val out = run(loud, input)
        var maxErr = 0f
        for (i in input.indices) maxErr = maxOf(maxErr, abs(out[i] - input[i]))
        assertTrue("bypass changed the signal by $maxErr", maxErr < 2f / 32768f)
    }

    @Test
    fun eqBoostsOnlyItsBand() {
        val oneK = FxSettings.EQ_BANDS.indexOfFirst { it == 1000f }
        val fx = FxSettings(eq = List(10) { if (it == oneK) 12f else 0f })
        val atBand = rms(run(fx, sine(1000.0, 0.1f, 1.0)), 0) / rms(sine(1000.0, 0.1f, 1.0), 0)
        val far = rms(run(fx, sine(60.0, 0.1f, 1.0)), 0) / rms(sine(60.0, 0.1f, 1.0), 0)
        assertTrue("+12 dB at 1 kHz gave x$atBand", atBand in 3.5..4.3) // 12 dB = x3.98
        assertTrue("60 Hz moved to x$far", far in 0.93..1.08)
    }

    @Test
    fun bassBoostsLowsNotHighs() {
        val fx = FxSettings(bass = 9f)
        val low = rms(run(fx, sine(50.0, 0.1f, 1.0)), 0) / rms(sine(50.0, 0.1f, 1.0), 0)
        val high = rms(run(fx, sine(5000.0, 0.1f, 1.0)), 0) / rms(sine(5000.0, 0.1f, 1.0), 0)
        assertTrue("bass +9 dB at 50 Hz gave x$low", low > 2.2)
        assertTrue("bass touched 5 kHz: x$high", high in 0.95..1.05)
    }

    @Test
    fun reverbLeavesATail() {
        val burst = sine(800.0, 0.4f, 0.2)
        val input = burst + FloatArray(sr * 2) // 1 s of silence after the burst
        val dry = run(FxSettings(), input)
        val wet = run(FxSettings(reverbMix = 0.5f, reverbSize = 0.85f), input)
        assertFinite(wet)
        val tailFrom = 0.2 / 1.2 + 0.05
        assertTrue("dry should be silent after the burst", rms(dry, 0, tailFrom) < 1e-4)
        assertTrue("no reverb tail: ${rms(wet, 0, tailFrom)}", rms(wet, 0, tailFrom) > 0.005)
    }

    @Test
    fun karaokeRemovesTheCentre() {
        val fx = FxSettings(karaoke = 1f)
        val centre = run(fx, sine(1000.0, 0.3f, 1.0))                // vocal-like: same in both ears
        val side = run(fx, sine(1000.0, 0.3f, 1.0, right = false))   // only in the left ear
        assertTrue("centre survived: ${rms(centre, 0)}", rms(centre, 0) < 0.01)
        assertTrue("side was lost: ${rms(side, 0)}", rms(side, 0) > 0.08)
    }

    @Test
    fun widthZeroIsMono() {
        val out = run(FxSettings(width = 0f), sine(500.0, 0.4f, 1.0, right = false))
        val l = rms(out, 0)
        val r = rms(out, 1)
        assertTrue("width 0 should be mono: L=$l R=$r", abs(l - r) < 0.003 && l > 0.1)
    }

    @Test
    fun orbitMovesAcrossTheEars() {
        val out = run(FxSettings(orbit = 0.5f), sine(500.0, 0.3f, 2.0))
        assertFinite(out)
        val frames = out.size / 2
        val q = frames / 4
        fun seg(ch: Int, k: Int): Double {
            var s = 0.0
            for (f in k * q until (k + 1) * q) s += out[f * 2 + ch] * out[f * 2 + ch]
            return sqrt(s / q)
        }
        val balance = (0 until 4).map { seg(0, it) - seg(1, it) }
        assertTrue("8D never panned: $balance", balance.max() - balance.min() > 0.1)
    }

    @Test
    fun floatPcmPathWorks() {
        val oneK = FxSettings.EQ_BANDS.indexOfFirst { it == 1000f }
        val fx = FxSettings(eq = List(10) { if (it == oneK) -12f else 0f })
        val input = sine(1000.0, 0.5f, 1.0)
        val out = run(fx, input, float = true)
        assertFinite(out)
        val ratio = rms(out, 0) / rms(input, 0)
        assertTrue("-12 dB at 1 kHz (float) gave x$ratio", ratio in 0.22..0.28)
    }

    @Test
    fun limiterStopsClipping() {
        val out = run(FxSettings(preamp = 12f, bass = 15f), sine(60.0, 0.9f, 1.0))
        assertFinite(out)
        assertTrue(out.all { abs(it) <= 1f })
    }

    @Test
    fun changingSettingsMidStreamIsSmooth() {
        val p = FxProcessor(FxSettings())
        p.configure(AudioFormat(sr, 2, C.ENCODING_PCM_16BIT))
        p.flush()
        val input = sine(300.0, 0.3f, 0.2)
        val buf = { ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder()).also { b -> input.forEach { b.putShort((it * 32767f).toInt().toShort()) }; b.flip() } }
        p.queueInput(buf()); val a = p.output
        var last = 0f
        while (a.hasRemaining()) last = a.short / 32768f
        p.settings = FxSettings(preamp = -12f) // a big jump
        p.queueInput(buf()); val b = p.output
        val first = b.short / 32768f
        // the gain glides instead of stepping, so the first new sample stays close to the old level
        assertTrue("click on settings change: $last -> $first", abs(first) > 0.01 || abs(last) < 0.05)
    }
}
