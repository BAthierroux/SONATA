// A smooth algorithmic reverb: pre-delay -> low cut -> 4-step 8-channel diffuser ->
// 8-channel feedback delay network (Householder mix, modulated delays, damping).
// Replaces the old Freeverb, which rang metallically and boomed on bass-heavy songs.
#pragma once

#include "dsp.h"
#include <array>

namespace sonata {

class Reverb {
public:
    static constexpr int N = 8;

    void configure(double sampleRate) {
        fs = sampleRate;
        int maxDelay = int(fs * 0.5) + 64;       // feedback lines up to 0.5 s
        for (auto &d : loop) d.resize(maxDelay);
        int maxDiff = int(fs * 0.1) + 8;
        for (auto &step : diff) for (auto &d : step.lines) d.resize(maxDiff);
        preL.resize(int(fs * 0.2) + 8);
        preR.resize(int(fs * 0.2) + 8);
        // fixed pseudo-random layout so every phone and the desktop sound the same
        uint32_t seed = 0x51A7A001u;
        auto rnd = [&]() { seed = seed * 1664525u + 1013904223u; return (seed >> 8) * (1.0f / 16777216.0f); };
        for (int s = 0; s < 4; ++s) {
            for (int i = 0; i < N; ++i) {
                diff[s].rel[i] = (i + rnd()) / N;   // spread evenly inside the step's range
                diff[s].flip[i] = rnd() < 0.5f;
            }
            // shuffle channel order
            for (int i = N - 1; i > 0; --i) { int j = int(rnd() * (i + 1)) % (i + 1); std::swap(diff[s].order[i], diff[s].order[j]); }
        }
        for (int i = 0; i < N; ++i) {
            lfo[i].phase = rnd();
            lfo[i].setRate(fs, 0.21 + 0.11 * i * (0.9 + 0.2 * rnd()));
        }
        // diffusion is fixed (moving it while a slider is dragged would crackle)
        const double diffMs = 36;
        for (int s = 0; s < 4; ++s) {
            double range = diffMs * std::pow(0.5, 3 - s) * 0.001 * fs;
            for (int i = 0; i < N; ++i) diff[s].delay[i] = std::max(1, int(diff[s].rel[i] * range) + 1);
        }
        lastSize = lastDamp = lastLowCut = lastPre = -1;
        update(0.6f, 0.45f, 18.0f, 120.0f);
        clear();
    }

    void clear() {
        for (auto &d : loop) d.clear();
        for (auto &step : diff) for (auto &d : step.lines) d.clear();
        preL.clear(); preR.clear();
        for (auto &f : damp) f.reset();
        hpL.reset(); hpR.reset(); toneL.reset(); toneR.reset();
        energy = 0;
    }

    /// size, damp: 0..1; preMs: 0..150; lowCutHz: 20..600
    void update(float size, float dampAmt, float preMs, float lowCutHz) {
        if (size == lastSize && dampAmt == lastDamp && preMs == lastPre && lowCutHz == lastLowCut) return;
        lastSize = size; lastDamp = dampAmt; lastPre = preMs; lastLowCut = lowCutHz;
        size = clampf(size, 0, 1);
        rt60 = 0.25 * std::pow(2.0, size * 5.3);            // 0.25 s .. ~10 s
        double room = 0.45 + size * 0.9;                   // scales the geometry
        double minMs = 38 * room, maxMs = 95 * room;
        double gainSq = 0;
        for (int i = 0; i < N; ++i) {
            double r = i / double(N - 1);
            double ms = minMs * std::pow(maxMs / minMs, r);
            base[i] = float(ms * 0.001 * fs);
            double g = std::pow(10.0, -3.0 * (ms * 0.001) / rt60);
            gain[i] = float(g);
            gainSq += g * g;
        }
        // keep the perceived wet level about the same from small rooms to cathedrals
        double meanG2 = gainSq / N;
        norm = float(std::sqrt(1.0 - std::min(meanG2, 0.9995)) * 1.35);
        double cutoff = 16000.0 * std::pow(1300.0 / 16000.0, clampf(dampAmt, 0, 1));
        for (auto &f : damp) f.setCutoff(fs, cutoff);
        toneL.setCutoff(fs, std::min(cutoff * 1.6, 18000.0));
        toneR.setCutoff(fs, std::min(cutoff * 1.6, 18000.0));
        hpL.highPass(fs, clampf(lowCutHz, 20, 1000), 0.6);
        hpR.highPass(fs, clampf(lowCutHz, 20, 1000), 0.6);
        preSamples = std::max(2.0f, float(clampf(preMs, 0, 190) * 0.001 * fs));
        modDepth = float(0.0009 * fs * (0.4 + size));       // ~0.4-1.3 ms wobble kills metallic ringing
    }

    /// Processes one stereo sample; outputs are wet only.
    inline void process(float inL, float inR, float &outL, float &outR) {
        // pre-delay + low cut + gentle high cut on the send
        preL.write(inL); preR.write(inR);
        float l = toneL.lp(hpL.process(preL.readFrac(preSamples)));
        float r = toneR.lp(hpR.process(preR.readFrac(preSamples)));

        std::array<float, N> x;
        for (int i = 0; i < N; ++i) x[i] = (i & 1) ? r : l;
        x[2] = -x[2]; x[5] = -x[5];

        // diffusion: delay, shuffle + flip, Hadamard
        for (int s = 0; s < 4; ++s) {
            std::array<float, N> y;
            for (int i = 0; i < N; ++i) {
                diff[s].lines[i].write(x[i]);
                float v = diff[s].lines[i].read(diff[s].delay[i]);
                y[diff[s].order[i]] = diff[s].flip[i] ? -v : v;
            }
            hadamard(y);
            x = y;
        }
        std::array<float, N> early = x;

        // feedback network
        std::array<float, N> d;
        for (int i = 0; i < N; ++i) {
            float m = base[i] + modDepth * lfo[i].next();
            d[i] = loop[i].readFrac(std::max(m, 4.0f));
        }
        std::array<float, N> fb = d;
        householder(fb);
        for (int i = 0; i < N; ++i) {
            float v = damp[i].lp(fb[i]) * gain[i] + early[i];
            if (std::fabs(v) < 1e-18f) v = 0;
            loop[i].write(v);
        }

        float sl = 0, sr = 0;
        for (int i = 0; i < N; ++i) {
            float tap = d[i] + 0.35f * early[i];
            sl += kOutL[i] * tap;
            sr += kOutR[i] * tap;
        }
        outL = sl * norm * 0.3535534f;
        outR = sr * norm * 0.3535534f;
        energy = energy * 0.9995f + (outL * outL + outR * outR);
    }

    /// true while the tail is still audible (lets the engine stop processing silence)
    bool ringing() const { return energy > 1e-9f; }

private:
    struct DiffStep {
        std::array<DelayLine, N> lines;
        std::array<int, N> delay{};
        std::array<float, N> rel{};
        std::array<bool, N> flip{};
        std::array<int, N> order{{0, 1, 2, 3, 4, 5, 6, 7}};
    };

    static inline void hadamard(std::array<float, N> &v) {
        for (int h = 1; h < N; h <<= 1)
            for (int i = 0; i < N; i += h * 2)
                for (int j = i; j < i + h; ++j) {
                    float a = v[j], b = v[j + h];
                    v[j] = a + b; v[j + h] = a - b;
                }
        for (auto &x : v) x *= 0.35355339f;
    }
    static inline void householder(std::array<float, N> &v) {
        float s = 0;
        for (float x : v) s += x;
        s *= 2.0f / N;
        for (auto &x : v) x -= s;
    }

    static constexpr float kOutL[N] = {1, -1, 1, -1, 1, -1, 1, -1};
    static constexpr float kOutR[N] = {1, 1, -1, -1, 1, 1, -1, -1};

    double fs = 44100, rt60 = 2;
    std::array<DiffStep, 4> diff;
    std::array<DelayLine, N> loop;
    std::array<OnePole, N> damp;
    std::array<Lfo, N> lfo;
    std::array<float, N> base{}, gain{};
    DelayLine preL, preR;
    float preSamples = 2;
    Biquad hpL, hpR;
    OnePole toneL, toneR;
    float norm = 1, modDepth = 20, energy = 0;
    float lastSize = -1, lastDamp = -1, lastPre = -1, lastLowCut = -1;
};

} // namespace sonata
