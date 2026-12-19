// Small DSP building blocks used by the effects.
#pragma once

#include <cmath>
#include <cstdint>
#include <vector>
#include <algorithm>

namespace sonata {

constexpr double kPi = 3.14159265358979323846;

inline float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
inline float dbToGain(float db) { return std::pow(10.0f, db * 0.05f); }

/// One-pole smoother for control values (time constant in seconds).
struct Smoother {
    float value = 0, target = 0, coef = 1;
    void setTime(float seconds, float rate) { coef = seconds <= 0 ? 1.0f : 1.0f - std::exp(-1.0f / (seconds * rate)); }
    void snap(float v) { value = target = v; }
    float next() {
        value += (target - value) * coef;
        if (std::fabs(target - value) < 1e-6f) value = target;
        return value;
    }
    bool moving() const { return value != target; }
};

/// RBJ biquad in transposed direct form II, coefficients computed in double.
struct Biquad {
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    float z1 = 0, z2 = 0;
    bool active = false;

    inline float process(float x) {
        float y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }
    void reset() { z1 = z2 = 0; }
    void set(double nb0, double nb1, double nb2, double na0, double na1, double na2) {
        b0 = float(nb0 / na0); b1 = float(nb1 / na0); b2 = float(nb2 / na0);
        a1 = float(na1 / na0); a2 = float(na2 / na0);
        active = true;
    }
    void peaking(double fs, double f0, double q, double gainDb) {
        if (std::fabs(gainDb) < 0.01 || f0 >= fs * 0.48) { active = false; return; }
        double a = std::pow(10.0, gainDb / 40.0), w0 = 2 * kPi * f0 / fs;
        double alpha = std::sin(w0) / (2 * q), c = std::cos(w0);
        set(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a);
    }
    void lowShelf(double fs, double f0, double gainDb, double slope = 0.9) {
        if (std::fabs(gainDb) < 0.01) { active = false; return; }
        double a = std::pow(10.0, gainDb / 40.0), w0 = 2 * kPi * f0 / fs, c = std::cos(w0);
        double alpha = std::sin(w0) / 2 * std::sqrt((a + 1 / a) * (1 / slope - 1) + 2);
        double sa = 2 * std::sqrt(a) * alpha;
        set(a * ((a + 1) - (a - 1) * c + sa), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - sa),
            (a + 1) + (a - 1) * c + sa, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - sa);
    }
    void lowPass(double fs, double f0, double q = 0.7071) {
        f0 = std::min(f0, fs * 0.49);
        double w0 = 2 * kPi * f0 / fs, alpha = std::sin(w0) / (2 * q), c = std::cos(w0);
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha);
    }
    void highPass(double fs, double f0, double q = 0.7071) {
        f0 = std::min(f0, fs * 0.49);
        double w0 = 2 * kPi * f0 / fs, alpha = std::sin(w0) / (2 * q), c = std::cos(w0);
        set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha);
    }
};

/// First-order low-pass (also gives the high-pass as x - lp).
struct OnePole {
    float a = 1, z = 0;
    void setCutoff(double fs, double hz) { a = float(1.0 - std::exp(-2 * kPi * std::min(hz, fs * 0.49) / fs)); }
    inline float lp(float x) { z += a * (x - z); return z; }
    inline float hp(float x) { return x - lp(x); }
    void reset() { z = 0; }
};

/// Mono delay line with integer and fractional (cubic) reads. Size is rounded up to a power of two.
struct DelayLine {
    std::vector<float> buf;
    uint32_t mask = 0, pos = 0;

    void resize(int minSamples) {
        uint32_t n = 1;
        while (n < uint32_t(minSamples + 4)) n <<= 1;
        buf.assign(n, 0.0f);
        mask = n - 1;
        pos = 0;
    }
    void clear() { std::fill(buf.begin(), buf.end(), 0.0f); }
    inline void write(float x) { pos = (pos + 1) & mask; buf[pos] = x; }
    /// d >= 1: the sample written d writes ago
    inline float read(int d) const { return buf[(pos - uint32_t(d)) & mask]; }
    /// fractional delay, d >= 2 (cubic Hermite)
    inline float readFrac(float d) const {
        int i = int(d);
        float f = d - float(i);
        float xm1 = read(i - 1), x0 = read(i), x1 = read(i + 1), x2 = read(i + 2);
        float c1 = 0.5f * (x1 - xm1);
        float c2 = xm1 - 2.5f * x0 + 2.0f * x1 - 0.5f * x2;
        float c3 = 0.5f * (x2 - xm1) + 1.5f * (x0 - x1);
        return ((c3 * f + c2) * f + c1) * f + x0;
    }
};

/// Sine LFO by rotation (cheap, drift-corrected).
struct Lfo {
    double phase = 0, inc = 0;
    void setRate(double fs, double hz) { inc = hz / fs; }
    inline float next() {
        phase += inc;
        if (phase >= 1.0) phase -= 1.0;
        return float(std::sin(2 * kPi * phase));
    }
    inline float valueAt(double offset) const { return float(std::sin(2 * kPi * (phase + offset))); }
};

/// xorshift noise, -1..1
struct Noise {
    uint32_t s = 0x9E3779B9u;
    inline float next() {
        s ^= s << 13; s ^= s >> 17; s ^= s << 5;
        return float(int32_t(s)) * (1.0f / 2147483648.0f);
    }
};

inline float softClip(float x) {
    // smooth, cheap tanh-like curve
    if (x > 3.0f) return 1.0f;
    if (x < -3.0f) return -1.0f;
    float x2 = x * x;
    return x * (27.0f + x2) / (27.0f + 9.0f * x2);
}

} // namespace sonata
