// The ソN4TA! effect rack, applied after the time-stretch and the rate resampler.
#pragma once

#include "dsp.h"
#include "reverb.h"
#include "sonata/params.h"
#include <array>

namespace sonata {

/// Lookahead brickwall limiter (stereo linked): min-hold over the lookahead window, smooth release,
/// then a box filter so the gain is fully down exactly when the peak leaves the delay line.
class Limiter {
public:
    void configure(double fs);
    void reset();
    inline void process(float &l, float &r);
    int latency() const { return look; }
    float ceiling = 1.0f;

private:
    int look = 64;
    std::vector<float> dl, dr;            // signal delay
    std::vector<float> qv; std::vector<int64_t> qi; int qh = 0, qt = 0; // monotonic deque (ring)
    std::vector<float> box; double boxSum = 0; int boxPos = 0;
    int pos = 0; int64_t n = 0;
    float env = 1, release = 0.001f;
};

class FxChain {
public:
    void configure(double sampleRate);
    void reset();
    /// target parameters; smoothed internally
    void setParams(const float *p);
    /// jump straight to the target parameters (after a seek)
    void snap();
    /// in-place stereo processing
    void process(float *l, float *r, int frames);
    /// still producing sound from echoes / reverb after the input stopped
    bool tailActive() const;
    int latency() const { return limiter.latency(); }

private:
    void processBlock(float *l, float *r, int n);
    void updateCoefficients();

    double fs = 44100;
    std::array<float, P_COUNT> target{}, prevV{}, v{};
    float smoothCoef = 1;
    bool first = true;

    // tone
    std::array<Biquad, 10> eqL, eqR;
    Biquad bassL, bassR, hp1L, hp1R, hp2L, hp2R, lp1L, lp1R, lp2L, lp2R;
    bool hpOn = false, lpOn = false, eqActive = false;
    Biquad kLowL; // karaoke keeps the lows
    // dirt
    OnePole distToneL, distToneR, dcL, dcR;
    float crushPhase = 0, holdL = 0, holdR = 0;
    Biquad rapeBassL, rapeBassR;
    // modulation
    DelayLine chorusL, chorusR; Lfo chorusLfo;
    DelayLine flangL, flangR; Lfo flangLfo; float flangFbL = 0, flangFbR = 0;
    std::array<float, 6> phzL{}, phzR{}; Lfo phaserLfo; float phFbL = 0, phFbR = 0, phA = 0;
    Lfo tremLfo;
    // lo-fi
    DelayLine wowL, wowR; Lfo wowLfo, flutterLfo; Biquad lofiHpL, lofiHpR, lofiLpL, lofiLpR;
    OnePole crackleLp, hissLp; Noise noise; float crackle = 0;
    // space
    DelayLine echoL, echoR; OnePole echoToneL, echoToneR, echoLowL, echoLowR; float echoTime = 0, echoEnergy = 0;
    Reverb reverb;
    DelayLine earL, earR; OnePole shadowL, shadowR; Lfo orbitLfo;
    Limiter limiter;

    // activity (with hysteresis so modules keep running while their mix fades out)
    bool chorusOn = false, flangOn = false, phaserOn = false, echoOn = false, reverbOn = false, lofiOn = false, orbitOn = false;
};

} // namespace sonata
