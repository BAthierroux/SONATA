package app.sonata.n4ta.ui.kit

import app.sonata.n4ta.data.AccentMode
import app.sonata.n4ta.data.Settings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The accent is the only colour that moves. It is defined in OKLCH so that every hue it
 * drifts through has the same perceived brightness as the poster red: nothing suddenly
 * glares or goes muddy. Paper, ink and the greys never change.
 *
 * The hue is a pure function of the wall clock, so the app, the widget and the lock screen
 * artwork all agree on the colour without talking to each other.
 */
object Accent {
    const val BASE_HUE = 26.5f

    private class Lut(l: Double, c: Double) {
        val colors = IntArray(720) { oklchToArgb(l, c, it * 0.5) }
        fun at(hue: Float): Int {
            var h = hue % 360f
            if (h < 0) h += 360f
            val x = h * 2f
            val i = x.toInt() % 720
            val j = (i + 1) % 720
            return lerpArgb(colors[i], colors[j], x - x.toInt())
        }
    }

    private val paperBase = Lut(0.600, 0.225)
    private val paperLit = Lut(0.700, 0.200)
    private val inkBase = Lut(0.655, 0.200)
    private val inkLit = Lut(0.755, 0.175)

    /** 0..1 position in the drift cycle at [timeMs]. */
    fun phaseAt(timeMs: Long, s: Settings): Double {
        val period = (s.driftPeriod.coerceAtLeast(10) * 1000L)
        return Math.floorMod(timeMs - s.hueEpoch, period).toDouble() / period
    }

    /** Keeps the colour where it is when the cycle length changes. */
    fun epochFor(newPeriodSec: Int, timeMs: Long, s: Settings): Long =
        timeMs - (phaseAt(timeMs, s) * newPeriodSec.coerceAtLeast(10) * 1000L).toLong()

    fun hueAt(timeMs: Long, s: Settings): Float {
        val phase = phaseAt(timeMs, s)
        return when (s.accentMode) {
            // lingers around red (2.5x slower there than on the far side of the wheel)
            AccentMode.SPECTRUM -> (BASE_HUE + (phase - 0.6 * sin(2 * PI * phase) / (2 * PI)) * 360.0).toFloat()
            AccentMode.WARM -> (BASE_HUE + 36.0 * sin(phase * 2 * PI)).toFloat()
            AccentMode.FIXED -> s.fixedHue
        }
    }

    /** ARGB accent for a hue; [pulse] 0..1 lifts it towards a brighter, lighter version. */
    fun argb(hue: Float, ink: Boolean, pulse: Float = 0f): Int {
        val base = (if (ink) inkBase else paperBase).at(hue)
        if (pulse <= 0.001f) return base
        val lit = (if (ink) inkLit else paperLit).at(hue)
        return lerpArgb(base, lit, pulse.coerceIn(0f, 1f))
    }

    fun now(s: Settings, ink: Boolean, pulse: Float = 0f): Int = argb(hueAt(System.currentTimeMillis(), s), ink, pulse)

    // ---- colour math ----

    fun lerpArgb(a: Int, b: Int, t: Float): Int {
        val ar = (a shr 16) and 0xFF; val ag = (a shr 8) and 0xFF; val ab = a and 0xFF
        val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF
        val r = (ar + (br - ar) * t).roundToInt()
        val g = (ag + (bg - ag) * t).roundToInt()
        val bl = (ab + (bb - ab) * t).roundToInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private fun toLinear(l: Double, c: Double, hDeg: Double): DoubleArray {
        val h = hDeg * PI / 180.0
        val a = c * cos(h)
        val b = c * sin(h)
        val l1 = l + 0.3963377774 * a + 0.2158037573 * b
        val m1 = l - 0.1055613458 * a - 0.0638541728 * b
        val s1 = l - 0.0894841775 * a - 1.2914855480 * b
        val l3 = l1 * l1 * l1
        val m3 = m1 * m1 * m1
        val s3 = s1 * s1 * s1
        return doubleArrayOf(
            4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
            -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
            -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3,
        )
    }

    private fun inGamut(rgb: DoubleArray) = rgb.all { it in -0.0005..1.0005 }

    private fun gamma(x: Double): Int {
        val v = x.coerceIn(0.0, 1.0)
        val s = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
        return (s * 255).roundToInt().coerceIn(0, 255)
    }

    /** OKLCH -> sRGB, reducing chroma until the colour fits the screen gamut. */
    fun oklchToArgb(l: Double, c: Double, hDeg: Double): Int {
        var rgb = toLinear(l, c, hDeg)
        if (!inGamut(rgb)) {
            var lo = 0.0
            var hi = c
            repeat(20) {
                val mid = (lo + hi) / 2
                if (inGamut(toLinear(l, mid, hDeg))) lo = mid else hi = mid
            }
            rgb = toLinear(l, lo, hDeg)
        }
        return (0xFF shl 24) or (gamma(rgb[0]) shl 16) or (gamma(rgb[1]) shl 8) or gamma(rgb[2])
    }
}
