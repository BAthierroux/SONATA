// Windowed-sinc (Kaiser) kernel tables for the "rate" stage: vinyl-style speed + pitch.
// A proper band-limited resampler, so slowed/nightcore sounds like a record, not a cheap
// linear interpolator.
#pragma once

#include "dsp.h"
#include <memory>

namespace sonata {

class SincTable {
public:
    int half = 16;        // taps on each side
    int phases = 512;
    float cutoff = 0.97f; // fraction of the input Nyquist
    std::vector<float> data; // (phases + 1) rows of 2*half taps

    void build(float cut, int baseHalf = 16, int nPhases = 512) {
        cutoff = cut;
        half = int(std::ceil(baseHalf / std::min(1.0f, cut / 0.97f)));
        phases = nPhases;
        data.assign(size_t(phases + 1) * 2 * half, 0.0f);
        const double beta = 9.0;
        const double i0b = bessel0(beta);
        for (int p = 0; p <= phases; ++p) {
            double frac = double(p) / phases;
            double sum = 0;
            float *row = &data[size_t(p) * 2 * half];
            for (int j = 0; j < 2 * half; ++j) {
                double t = (j - half + 1) - frac;
                double x = t / half;
                double w = (std::fabs(x) >= 1) ? 0.0 : bessel0(beta * std::sqrt(1 - x * x)) / i0b;
                double s = (std::fabs(t) < 1e-12) ? 1.0 : std::sin(kPi * cut * t) / (kPi * cut * t);
                double v = cut * s * w;
                row[j] = float(v);
                sum += v;
            }
            // unity DC gain at every phase
            for (int j = 0; j < 2 * half; ++j) row[j] = float(row[j] / sum);
        }
    }

private:
    static double bessel0(double x) {
        double sum = 1, term = 1, y = x * x / 4;
        for (int k = 1; k < 40; ++k) {
            term *= y / (double(k) * k);
            sum += term;
            if (term < 1e-12 * sum) break;
        }
        return sum;
    }
};

/// Holds one table for slowing down and a few for speeding up (lower cutoff = anti-aliasing).
class SincBank {
public:
    static constexpr int kMaxKey = 16;          // rates up to 2.0 in 1/16 steps

    static int keyFor(double rate) {
        if (rate <= 1.0) return 0;
        return std::min(kMaxKey, std::max(1, int(std::ceil((rate - 1.0) * 16 - 1e-9))));
    }
    /// builds every table up front, so nothing is allocated on the audio thread
    void build() {
        for (int k = 0; k <= kMaxKey; ++k) {
            tables[k] = std::make_unique<SincTable>();
            tables[k]->build(float(0.97 / (1.0 + k / 16.0)));
        }
    }
    const SincTable *get(int key) const { return tables[key].get(); }
    static constexpr int maxHalf() { return 34; }

private:
    std::unique_ptr<SincTable> tables[kMaxKey + 1];
};

} // namespace sonata
