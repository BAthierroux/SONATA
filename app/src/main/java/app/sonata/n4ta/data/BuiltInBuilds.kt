package app.sonata.n4ta.data

/** Ready-made builds. Users can save their own next to these. */
object BuiltInBuilds {
    private fun eq(vararg db: Float) = db.toList()
    private fun b(id: String, name: String, fx: FxSettings) = FxBuild(id, name, fx, builtIn = true, createdAt = 0)

    val all: List<FxBuild> = listOf(
        b("bi_flat", "ORIGINAL", FxSettings()),
        b(
            "bi_slowed", "SLOWED + REVERB",
            FxSettings(
                rate = 0.85f, bass = 3f, reverbMix = 0.4f, reverbSize = 0.72f, reverbDamp = 0.55f,
                reverbPre = 25f, reverbLowCut = 160f, width = 1.15f,
            ),
        ),
        b("bi_nightcore", "NIGHTCORE", FxSettings(rate = 1.25f, eq = eq(0f, 0f, -1f, -1f, 0f, 0f, 1f, 2f, 2.5f, 2f))),
        b("bi_daycore", "DAYCORE", FxSettings(rate = 0.8f, reverbMix = 0.18f, reverbSize = 0.55f)),
        b("bi_vapor", "VAPORWAVE", FxSettings(rate = 0.8f, chorusMix = 0.35f, reverbMix = 0.35f, reverbSize = 0.7f, lofi = 0.2f, reverbLowCut = 180f)),
        b("bi_bass", "BASS HIT", FxSettings(bass = 8f, preamp = -2f, eq = eq(4f, 3f, 1.5f, 0f, -1f, 0f, 0f, 0.5f, 1f, 1f))),
        b("bi_8d", "8D ORBIT", FxSettings(orbit = 0.12f, reverbMix = 0.2f, reverbSize = 0.55f, width = 1.2f)),
        b("bi_hall", "CONCERT HALL", FxSettings(reverbMix = 0.3f, reverbSize = 0.62f, reverbDamp = 0.35f, reverbPre = 30f, width = 1.3f)),
        b(
            "bi_lofi", "LO-FI",
            FxSettings(rate = 0.95f, lofi = 0.6f, reverbMix = 0.12f, reverbSize = 0.4f, eq = eq(-2f, 0f, 1f, 1.5f, 1f, 0f, -1f, -2f, -3f, -4f), width = 0.8f),
        ),
        b("bi_underwater", "UNDERWATER", FxSettings(rate = 0.92f, filterHigh = 650f, filterRes = 0.3f, chorusMix = 0.3f, reverbMix = 0.3f, reverbSize = 0.6f)),
        b("bi_radio", "OLD RADIO", FxSettings(filterLow = 380f, filterHigh = 3600f, filterRes = 0.2f, distDrive = 0.25f, distMix = 0.6f, lofi = 0.25f, width = 0f)),
        b("bi_8bit", "8-BIT", FxSettings(crushBits = 5f, crushDown = 6f, crushMix = 1f, filterHigh = 9000f)),
        b("bi_echo", "ECHO CHAMBER", FxSettings(echoMix = 0.35f, echoTime = 375f, echoFeedback = 0.45f, echoPingPong = true, reverbMix = 0.2f)),
        b("bi_phase", "PHASE DREAM", FxSettings(phaserMix = 0.6f, phaserRate = 0.25f, reverbMix = 0.22f, reverbSize = 0.6f)),
        b("bi_chipmunk", "CHIPMUNK", FxSettings(pitch = 6f, tempo = 1.08f)),
        b("bi_demon", "DEMON", FxSettings(pitch = -6f, distDrive = 0.15f, distMix = 0.5f, reverbMix = 0.22f, reverbSize = 0.7f, bass = 4f)),
        b("bi_earrape", "EARRAPE", FxSettings(earrape = 0.8f)),
        b("bi_karaoke", "KARAOKE", FxSettings(karaoke = 0.9f, reverbMix = 0.08f)),
        b("bi_vocal", "VOCAL FOCUS", FxSettings(eq = eq(-3f, -2f, -1f, 0f, 1.5f, 3f, 3f, 2f, 0f, -1f))),
    )
}
