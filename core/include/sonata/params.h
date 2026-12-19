// ソN4TA! sound engine: parameter list shared by Android (Kotlin), desktop (JS) and the C++ core.
// The order is part of the contract: Kotlin FxParams.pack() and desktop/src/fx.js mirror it.
#pragma once

namespace sonata {

enum Param : int {
    P_BYPASS = 0,
    // speed / pitch
    P_TEMPO,        // 0.25..3   speed without pitch change
    P_PITCH,        // -12..12   semitones (fractional = cents)
    P_RATE,         // 0.5..2    vinyl: speed and pitch together
    P_KEEP_VOICE,   // 0/1       formant compensation while pitching
    // tone
    P_PREAMP,       // dB -12..12
    P_EQ_ON,        // 0/1
    P_EQ0, P_EQ1, P_EQ2, P_EQ3, P_EQ4, P_EQ5, P_EQ6, P_EQ7, P_EQ8, P_EQ9, // dB -12..12
    P_BASS,         // dB 0..15 low shelf
    P_FILTER_LOW,   // Hz 20..2000 high-pass (20 = off)
    P_FILTER_HIGH,  // Hz 200..20000 low-pass (20000 = off)
    P_FILTER_RES,   // 0..1 resonance
    // dirt
    P_DIST_DRIVE,   // 0..1
    P_DIST_TONE,    // 0..1 dark..bright
    P_DIST_MIX,     // 0..1
    P_CRUSH_BITS,   // 1..16 (16 = off)
    P_CRUSH_DOWN,   // 1..40 sample-rate divider (1 = off)
    P_CRUSH_MIX,    // 0..1
    P_EARRAPE,      // 0..1
    // modulation
    P_CHORUS_MIX, P_CHORUS_RATE, P_CHORUS_DEPTH,                      // 0..1, Hz 0.1..3, 0..1
    P_FLANGER_MIX, P_FLANGER_RATE, P_FLANGER_DEPTH, P_FLANGER_FEEDBACK, // 0..1, Hz 0.05..2, 0..1, -1..1
    P_PHASER_MIX, P_PHASER_RATE, P_PHASER_DEPTH, P_PHASER_FEEDBACK,     // 0..1, Hz 0.05..4, 0..1, 0..1
    P_TREMOLO_DEPTH, P_TREMOLO_RATE,                                  // 0..1, Hz 0.5..16
    P_LOFI,         // 0..1 wow, flutter, crackle, band-limit
    // space
    P_ECHO_MIX, P_ECHO_TIME, P_ECHO_FEEDBACK, P_ECHO_PINGPONG, P_ECHO_TONE, // 0..1, ms 20..1500, 0..0.95, 0/1, 0..1
    P_REVERB_MIX, P_REVERB_SIZE, P_REVERB_DAMP, P_REVERB_PRE, P_REVERB_LOWCUT, // 0..1, 0..1, 0..1, ms 0..150, Hz 20..600
    P_WIDTH,        // 0..2 (1 = untouched)
    P_ORBIT,        // 8D rotation, Hz (0 = off)
    P_KARAOKE,      // 0..1 centre (vocal) removal
    P_COUNT
};

/// Neutral values: the engine is transparent when every parameter has its default.
inline float paramDefault(int p) {
    switch (p) {
        case P_TEMPO: case P_RATE: case P_EQ_ON: case P_WIDTH: return 1.0f;
        case P_FILTER_LOW: return 20.0f;
        case P_FILTER_HIGH: return 20000.0f;
        case P_DIST_TONE: return 0.5f;
        case P_DIST_MIX: case P_CRUSH_MIX: return 1.0f;
        case P_CRUSH_BITS: return 16.0f;
        case P_CRUSH_DOWN: return 1.0f;
        case P_CHORUS_RATE: return 0.8f;
        case P_CHORUS_DEPTH: return 0.5f;
        case P_FLANGER_RATE: return 0.25f;
        case P_FLANGER_DEPTH: return 0.6f;
        case P_FLANGER_FEEDBACK: return 0.5f;
        case P_PHASER_RATE: return 0.4f;
        case P_PHASER_DEPTH: return 0.7f;
        case P_PHASER_FEEDBACK: return 0.4f;
        case P_TREMOLO_RATE: return 5.0f;
        case P_ECHO_TIME: return 350.0f;
        case P_ECHO_FEEDBACK: return 0.35f;
        case P_ECHO_TONE: return 0.6f;
        case P_REVERB_SIZE: return 0.6f;
        case P_REVERB_DAMP: return 0.45f;
        case P_REVERB_PRE: return 18.0f;
        case P_REVERB_LOWCUT: return 120.0f;
        default: return 0.0f;
    }
}

constexpr float EQ_FREQS[10] = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};

} // namespace sonata
