package app.sonata.n4ta.audio

import app.sonata.n4ta.data.FxSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The Kotlin packing must follow core/include/sonata/params.h exactly. */
class FxParamsTest {
    private fun enumNames(): List<String> {
        val header = File("../core/include/sonata/params.h").takeIf { it.exists() } ?: File("core/include/sonata/params.h")
        val text = header.readText()
        val body = text.substring(text.indexOf("enum Param"), text.indexOf("P_COUNT"))
            .lines().joinToString("\n") { it.substringBefore("//") }
        return Regex("\\bP_[A-Z0-9_]+").findAll(body).map { it.value }.toList()
    }

    @Test
    fun layoutMatchesHeader() {
        val names = enumNames()
        assertEquals(FxParams.COUNT, names.size)
        val f = FxSettings(
            bypass = true, tempo = 1.1f, pitch = 2.5f, rate = 0.9f, keepVoice = true, preamp = -3f, eqOn = false,
            eq = List(10) { it + 0.5f }, bass = 4f, filterLow = 100f, filterHigh = 9000f, filterRes = 0.3f,
            distDrive = 0.2f, distTone = 0.7f, distMix = 0.8f, crushBits = 8f, crushDown = 4f, crushMix = 0.6f, earrape = 0.4f,
            chorusMix = 0.11f, chorusRate = 1.2f, chorusDepth = 0.33f, flangerMix = 0.12f, flangerRate = 0.5f, flangerDepth = 0.44f,
            flangerFeedback = -0.2f, phaserMix = 0.13f, phaserRate = 0.6f, phaserDepth = 0.55f, phaserFeedback = 0.25f,
            tremoloDepth = 0.14f, tremoloRate = 7f, lofi = 0.15f, echoMix = 0.16f, echoTime = 420f, echoFeedback = 0.5f,
            echoPingPong = true, echoTone = 0.3f, reverbMix = 0.17f, reverbSize = 0.7f, reverbDamp = 0.2f, reverbPre = 40f,
            reverbLowCut = 200f, width = 1.4f, orbit = 0.3f, karaoke = 0.5f,
        )
        val expected = mapOf(
            "P_BYPASS" to 1f, "P_TEMPO" to 1.1f, "P_PITCH" to 2.5f, "P_RATE" to 0.9f, "P_KEEP_VOICE" to 1f, "P_PREAMP" to -3f,
            "P_EQ_ON" to 0f, "P_BASS" to 4f, "P_FILTER_LOW" to 100f, "P_FILTER_HIGH" to 9000f, "P_FILTER_RES" to 0.3f,
            "P_DIST_DRIVE" to 0.2f, "P_DIST_TONE" to 0.7f, "P_DIST_MIX" to 0.8f, "P_CRUSH_BITS" to 8f, "P_CRUSH_DOWN" to 4f,
            "P_CRUSH_MIX" to 0.6f, "P_EARRAPE" to 0.4f, "P_CHORUS_MIX" to 0.11f, "P_CHORUS_RATE" to 1.2f, "P_CHORUS_DEPTH" to 0.33f,
            "P_FLANGER_MIX" to 0.12f, "P_FLANGER_RATE" to 0.5f, "P_FLANGER_DEPTH" to 0.44f, "P_FLANGER_FEEDBACK" to -0.2f,
            "P_PHASER_MIX" to 0.13f, "P_PHASER_RATE" to 0.6f, "P_PHASER_DEPTH" to 0.55f, "P_PHASER_FEEDBACK" to 0.25f,
            "P_TREMOLO_DEPTH" to 0.14f, "P_TREMOLO_RATE" to 7f, "P_LOFI" to 0.15f, "P_ECHO_MIX" to 0.16f, "P_ECHO_TIME" to 420f,
            "P_ECHO_FEEDBACK" to 0.5f, "P_ECHO_PINGPONG" to 1f, "P_ECHO_TONE" to 0.3f, "P_REVERB_MIX" to 0.17f,
            "P_REVERB_SIZE" to 0.7f, "P_REVERB_DAMP" to 0.2f, "P_REVERB_PRE" to 40f, "P_REVERB_LOWCUT" to 200f,
            "P_WIDTH" to 1.4f, "P_ORBIT" to 0.3f, "P_KARAOKE" to 0.5f,
        ) + (0 until 10).associate { "P_EQ$it" to it + 0.5f }
        val packed = FxParams.pack(f)
        names.forEachIndexed { i, n -> assertEquals(n, expected.getValue(n), packed[i], 1e-6f) }
    }

    @Test
    fun defaultsAreNeutral() {
        val p = FxParams.pack(FxSettings())
        assertEquals(1f, p[1], 0f) // tempo
        assertEquals(16f, p[enumNames().indexOf("P_CRUSH_BITS")], 0f)
        assertEquals(20000f, p[enumNames().indexOf("P_FILTER_HIGH")], 0f)
    }
}
