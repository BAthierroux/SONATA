package app.sonata.n4ta.audio

import app.sonata.n4ta.data.FxSettings

/** Packs [FxSettings] in the order of core/include/sonata/params.h (desktop/src/fx.js mirrors it too). */
object FxParams {
    const val COUNT = 55

    fun pack(f: FxSettings): FloatArray {
        val p = ArrayList<Float>(COUNT)
        fun b(v: Boolean) = if (v) 1f else 0f
        p += b(f.bypass)
        p += f.tempo; p += f.pitch; p += f.rate; p += b(f.keepVoice)
        p += f.preamp; p += b(f.eqOn)
        for (i in 0 until 10) p += f.eqAt(i)
        p += f.bass
        p += f.filterLow; p += f.filterHigh; p += f.filterRes
        p += f.distDrive; p += f.distTone; p += f.distMix
        p += f.crushBits; p += f.crushDown; p += f.crushMix; p += f.earrape
        p += f.chorusMix; p += f.chorusRate; p += f.chorusDepth
        p += f.flangerMix; p += f.flangerRate; p += f.flangerDepth; p += f.flangerFeedback
        p += f.phaserMix; p += f.phaserRate; p += f.phaserDepth; p += f.phaserFeedback
        p += f.tremoloDepth; p += f.tremoloRate
        p += f.lofi
        p += f.echoMix; p += f.echoTime; p += f.echoFeedback; p += b(f.echoPingPong); p += f.echoTone
        p += f.reverbMix; p += f.reverbSize; p += f.reverbDamp; p += f.reverbPre; p += f.reverbLowCut
        p += f.width; p += f.orbit; p += f.karaoke
        check(p.size == COUNT) { "param layout drifted: ${p.size}" }
        return p.toFloatArray()
    }
}
