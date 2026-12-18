package app.sonata.n4ta.data

/** Ready-made builds. Users can save their own next to these. */
object BuiltInBuilds {
    private fun eq(vararg db: Float) = db.toList()

    val all: List<FxBuild> = listOf(
        FxBuild("bi_flat", "ORIGINAL", FxSettings(), builtIn = true, createdAt = 0),
        FxBuild(
            "bi_slowed", "SLOWED + REVERB",
            FxSettings(rate = 0.85f, bass = 3f, reverbMix = 0.38f, reverbSize = 0.86f, reverbDamp = 0.55f, width = 1.15f),
            builtIn = true, createdAt = 0,
        ),
        FxBuild(
            "bi_nightcore", "NIGHTCORE",
            FxSettings(rate = 1.25f, eq = eq(0f, 0f, -1f, -1f, 0f, 0f, 1f, 2f, 2.5f, 2f)),
            builtIn = true, createdAt = 0,
        ),
        FxBuild("bi_daycore", "DAYCORE", FxSettings(rate = 0.8f, reverbMix = 0.15f, reverbSize = 0.7f), builtIn = true, createdAt = 0),
        FxBuild(
            "bi_bass", "BASS HIT",
            FxSettings(bass = 8f, preamp = -2f, eq = eq(4f, 3f, 1.5f, 0f, -1f, 0f, 0f, 0.5f, 1f, 1f)),
            builtIn = true, createdAt = 0,
        ),
        FxBuild("bi_8d", "8D ORBIT", FxSettings(orbit = 0.12f, reverbMix = 0.2f, reverbSize = 0.75f, width = 1.2f), builtIn = true, createdAt = 0),
        FxBuild(
            "bi_hall", "CONCERT HALL",
            FxSettings(reverbMix = 0.3f, reverbSize = 0.92f, reverbDamp = 0.35f, width = 1.3f),
            builtIn = true, createdAt = 0,
        ),
        FxBuild(
            "bi_lofi", "LO-FI",
            FxSettings(rate = 0.95f, reverbMix = 0.14f, reverbSize = 0.55f, eq = eq(-4f, -1f, 1f, 1.5f, 1f, 0f, -1.5f, -4f, -8f, -10f), width = 0.8f),
            builtIn = true, createdAt = 0,
        ),
        FxBuild("bi_karaoke", "KARAOKE", FxSettings(karaoke = 0.9f, reverbMix = 0.08f), builtIn = true, createdAt = 0),
        FxBuild(
            "bi_vocal", "VOCAL FOCUS",
            FxSettings(eq = eq(-3f, -2f, -1f, 0f, 1.5f, 3f, 3f, 2f, 0f, -1f)),
            builtIn = true, createdAt = 0,
        ),
    )
}
