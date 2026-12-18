package app.sonata.n4ta.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** RBJ cookbook biquad, transposed direct form II. */
class Biquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = 0f
    private var z2 = 0f
    var active = false
        private set

    fun process(x: Float): Float {
        if (!active) return x
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        if (abs(z1) < 1e-20f) z1 = 0f
        if (abs(z2) < 1e-20f) z2 = 0f
        return y
    }

    fun reset() {
        z1 = 0f; z2 = 0f
    }

    fun bypass() {
        active = false
    }

    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = (nb0 / na0).toFloat(); b1 = (nb1 / na0).toFloat(); b2 = (nb2 / na0).toFloat()
        a1 = (na1 / na0).toFloat(); a2 = (na2 / na0).toFloat()
        active = true
    }

    fun peaking(fs: Int, f0: Float, q: Float, gainDb: Float) {
        if (abs(gainDb) < 0.01f || f0 >= fs * 0.48f) { active = false; return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * f0 / fs
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        set(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }

    fun lowShelf(fs: Int, f0: Float, gainDb: Float, slope: Double = 0.9) {
        if (abs(gainDb) < 0.01f) { active = false; return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * f0 / fs
        val c = cos(w0)
        val alpha = sin(w0) / 2 * sqrt((a + 1 / a) * (1 / slope - 1) + 2)
        val sa = 2 * sqrt(a) * alpha
        set(
            a * ((a + 1) - (a - 1) * c + sa),
            2 * a * ((a - 1) - (a + 1) * c),
            a * ((a + 1) - (a - 1) * c - sa),
            (a + 1) + (a - 1) * c + sa,
            -2 * ((a - 1) + (a + 1) * c),
            (a + 1) + (a - 1) * c - sa,
        )
    }

    fun lowPass(fs: Int, f0: Float, q: Float = 0.707f) {
        val w0 = 2 * PI * f0 / fs
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
    }
}

/** Freeverb (Jezar at Dreampoint, public domain), stereo. */
class Freeverb(sampleRate: Int) {
    private class Comb(size: Int) {
        val buf = FloatArray(size)
        var idx = 0
        var store = 0f
        var feedback = 0.84f
        var damp1 = 0.2f
        var damp2 = 0.8f
        fun process(input: Float): Float {
            val out = buf[idx]
            store = out * damp2 + store * damp1
            if (abs(store) < 1e-20f) store = 0f
            buf[idx] = input + store * feedback
            if (++idx >= buf.size) idx = 0
            return out
        }
        fun clear() { buf.fill(0f); store = 0f }
    }

    private class AllPass(size: Int) {
        val buf = FloatArray(size)
        var idx = 0
        fun process(input: Float): Float {
            val b = buf[idx]
            val out = -input + b
            var v = input + b * 0.5f
            if (abs(v) < 1e-20f) v = 0f
            buf[idx] = v
            if (++idx >= buf.size) idx = 0
            return out
        }
        fun clear() = buf.fill(0f)
    }

    private val scale = sampleRate / 44100.0
    private val combL = COMBS.map { Comb((it * scale).toInt().coerceAtLeast(8)) }
    private val combR = COMBS.map { Comb(((it + SPREAD) * scale).toInt().coerceAtLeast(8)) }
    private val apL = ALLPASSES.map { AllPass((it * scale).toInt().coerceAtLeast(8)) }
    private val apR = ALLPASSES.map { AllPass(((it + SPREAD) * scale).toInt().coerceAtLeast(8)) }

    // simple pre-delay gives the "space" some clarity
    private val pre = FloatArray((0.018 * sampleRate).toInt().coerceAtLeast(1) * 2)
    private var preIdx = 0

    var outL = 0f
        private set
    var outR = 0f
        private set

    fun setRoom(size: Float, damp: Float) {
        val fb = 0.7f + size.coerceIn(0f, 1f) * 0.28f
        val d = damp.coerceIn(0f, 1f) * 0.4f
        for (c in combL) { c.feedback = fb; c.damp1 = d; c.damp2 = 1 - d }
        for (c in combR) { c.feedback = fb; c.damp1 = d; c.damp2 = 1 - d }
    }

    fun process(l: Float, r: Float) {
        // pre-delay on the mono send
        val send = (l + r) * 0.015f
        val delayed = pre[preIdx]
        pre[preIdx] = send
        if (++preIdx >= pre.size) preIdx = 0
        var sl = 0f
        var sr = 0f
        for (i in combL.indices) {
            sl += combL[i].process(delayed)
            sr += combR[i].process(delayed)
        }
        for (i in apL.indices) {
            sl = apL[i].process(sl)
            sr = apR[i].process(sr)
        }
        outL = sl
        outR = sr
    }

    fun clear() {
        combL.forEach { it.clear() }; combR.forEach { it.clear() }
        apL.forEach { it.clear() }; apR.forEach { it.clear() }
        pre.fill(0f)
    }

    companion object {
        private val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val ALLPASSES = intArrayOf(556, 441, 341, 225)
        private const val SPREAD = 23
    }
}

/** One-pole parameter smoother so knobs never click. */
class Smooth(var value: Float, private val coef: Float = 0.0015f) {
    var target = value
    fun next(): Float {
        value += (target - value) * coef
        return value
    }
    fun snap() { value = target }
}
