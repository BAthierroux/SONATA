@file:OptIn(UnstableApi::class)

package app.sonata.n4ta.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.sonata.n4ta.data.FxSettings
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The ソN4TA! sound rack: 10-band EQ, preamp, bass shelf, reverb, stereo width, 8D orbit,
 * karaoke (centre cancel) and a safety limiter. Speed/pitch are handled by Sonic after this.
 *
 * Works on 16-bit or float PCM, so the very same processor renders exports in Transformer.
 * [settings] can be swapped live from any thread; gains are smoothed per sample.
 */
class FxProcessor(initial: FxSettings = FxSettings()) : BaseAudioProcessor() {

    @Volatile
    var settings: FxSettings = initial

    private var applied: FxSettings? = null
    private var sampleRate = 44100
    private var channels = 2
    private var isFloat = false

    private val eqL = Array(FxSettings.EQ_BANDS.size) { Biquad() }
    private val eqR = Array(FxSettings.EQ_BANDS.size) { Biquad() }
    private val bassL = Biquad()
    private val bassR = Biquad()
    private val kLowL = Biquad()
    private val kLowR = Biquad()
    private var reverb: Freeverb? = null

    private val preamp = Smooth(1f)
    private val wet = Smooth(0f)
    private val dry = Smooth(1f)
    private val width = Smooth(1f)
    private val orbitDepth = Smooth(0f)
    private val karaoke = Smooth(0f)
    private var orbitPhase = 0.0
    private var orbitInc = 0.0
    private var limEnv = 1f
    private var eqActive = false
    private var reverbActive = false

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        isFloat = enc == C.ENCODING_PCM_FLOAT
        applied = null
        reverb = null
        return inputAudioFormat
    }

    private fun reconfigure(s: FxSettings) {
        val prev = applied
        applied = s
        val bypass = s.bypass
        // EQ
        eqActive = false
        for (i in FxSettings.EQ_BANDS.indices) {
            val g = if (bypass || !s.eqOn) 0f else s.eqAt(i)
            if (prev == null || prev.eqAt(i) != s.eqAt(i) || prev.eqOn != s.eqOn || prev.bypass != bypass) {
                eqL[i].peaking(sampleRate, FxSettings.EQ_BANDS[i], 1.25f, g)
                eqR[i].peaking(sampleRate, FxSettings.EQ_BANDS[i], 1.25f, g)
            }
            if (eqL[i].active) eqActive = true
        }
        val bass = if (bypass) 0f else s.bass
        bassL.lowShelf(sampleRate, 95f, bass)
        bassR.lowShelf(sampleRate, 95f, bass)
        if (!kLowL.active) {
            kLowL.lowPass(sampleRate, 180f)
            kLowR.lowPass(sampleRate, 180f)
        }

        preamp.target = if (bypass) 1f else 10f.pow(s.preamp / 20f)
        val mix = if (bypass) 0f else s.reverbMix.coerceIn(0f, 1f)
        wet.target = mix * 3f
        dry.target = 1f - mix * 0.35f
        reverbActive = mix > 0f || wet.value > 0.0005f
        if (reverbActive) {
            val rv = reverb ?: Freeverb(sampleRate).also { reverb = it }
            rv.setRoom(s.reverbSize, s.reverbDamp)
        }
        width.target = if (bypass) 1f else s.width.coerceIn(0f, 2f)
        orbitDepth.target = if (bypass || s.orbit <= 0f) 0f else 1f
        if (s.orbit > 0f) orbitInc = 2 * PI * s.orbit / sampleRate
        karaoke.target = if (bypass) 0f else s.karaoke.coerceIn(0f, 1f)
        if (prev == null) {
            preamp.snap(); wet.snap(); dry.snap(); width.snap(); orbitDepth.snap(); karaoke.snap()
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val start = inputBuffer.position()
        val end = inputBuffer.limit()
        val size = end - start
        if (size == 0) return
        val s = settings
        if (s !== applied) reconfigure(s)

        val out = replaceOutputBuffer(size)
        val bps = if (isFloat) 4 else 2
        val frameBytes = bps * channels
        val frames = size / frameBytes
        val stereo = channels >= 2
        var rv = reverb
        if (reverbActive && rv == null) rv = Freeverb(sampleRate).also { reverb = it; it.setRoom(s.reverbSize, s.reverbDamp) }

        for (f in 0 until frames) {
            val base = start + f * frameBytes
            var l = read(inputBuffer, base)
            var r = if (stereo) read(inputBuffer, base + bps) else l

            // preamp
            val g = preamp.next()
            l *= g; r *= g

            // bass + EQ
            l = bassL.process(l); r = bassR.process(r)
            if (eqActive) {
                for (i in eqL.indices) {
                    l = eqL[i].process(l)
                    r = eqR[i].process(r)
                }
            }

            // karaoke: cancel the centre (vocals) but keep the low end
            val k = karaoke.next()
            if (k > 0.001f) {
                val low = kLowL.process((l + r) * 0.5f)
                val side = (l - r) * 0.5f
                val kl = side + low
                val kr = -side + low
                l += (kl - l) * k
                r += (kr - r) * k
            }

            // stereo width (mid/side)
            val w = width.next()
            if (abs(w - 1f) > 0.001f) {
                val mid = (l + r) * 0.5f
                val side = (l - r) * 0.5f * w
                l = mid + side
                r = mid - side
            }

            // 8D orbit: equal-power auto-pan of the mono image
            val od = orbitDepth.next()
            if (od > 0.001f) {
                orbitPhase += orbitInc
                if (orbitPhase > 2 * PI) orbitPhase -= 2 * PI
                val pan = sin(orbitPhase) // -1..1
                val ang = (pan + 1) * PI / 4
                val gl = (cos(ang) * 1.4142).toFloat()
                val gr = (sin(ang) * 1.4142).toFloat()
                val m = (l + r) * 0.5f
                val pl = m * gl
                val pr = m * gr
                l += (pl - l) * od
                r += (pr - r) * od
            }

            // reverb
            val wv = wet.next()
            val dv = dry.next()
            if (rv != null && (reverbActive || wv > 0.0005f)) {
                rv.process(l, r)
                l = l * dv + rv.outL * wv
                r = r * dv + rv.outR * wv
            }

            // limiter: fast attack, slow release, then a soft knee
            val peak = max(abs(l), abs(r))
            val target = if (peak > 0.97f) 0.97f / peak else 1f
            limEnv = if (target < limEnv) target else limEnv + (target - limEnv) * 0.0004f
            l *= limEnv; r *= limEnv

            if (stereo) {
                write(out, l)
                write(out, r)
                for (c in 2 until channels) {
                    if (isFloat) out.putFloat(inputBuffer.getFloat(base + c * bps))
                    else out.putShort(inputBuffer.getShort(base + c * bps))
                }
            } else {
                write(out, (l + r) * 0.5f)
            }
        }
        inputBuffer.position(end)
        out.flip()
    }

    private fun read(buf: ByteBuffer, pos: Int): Float =
        if (isFloat) buf.getFloat(pos) else buf.getShort(pos) / 32768f

    private fun write(buf: ByteBuffer, v: Float) {
        val c = when {
            v > 1f -> 1f
            v < -1f -> -1f
            else -> v
        }
        // the exact inverse of read(): an untouched sample comes back bit-identical
        if (isFloat) buf.putFloat(c) else buf.putShort((c * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
    }

    override fun onFlush() {
        eqL.forEach { it.reset() }; eqR.forEach { it.reset() }
        bassL.reset(); bassR.reset(); kLowL.reset(); kLowR.reset()
        reverb?.clear()
        limEnv = 1f
    }

    override fun onReset() {
        applied = null
        reverb = null
        orbitPhase = 0.0
    }
}
