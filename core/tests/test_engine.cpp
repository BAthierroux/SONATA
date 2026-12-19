// Host tests for the ソN4TA! sound engine.
// Build: see core/tests/run.sh
#include "../src/engine.h"
#include <chrono>
#include <cstdio>
#include <functional>
#include <random>
#include <string>

using namespace sonata;

static int failures = 0, checks = 0;
#define CHECK(cond, ...)                                                    \
    do {                                                                    \
        ++checks;                                                           \
        if (!(cond)) {                                                      \
            ++failures;                                                     \
            std::printf("  FAIL %s:%d  %s  ", __FILE__, __LINE__, #cond);   \
            std::printf(__VA_ARGS__);                                       \
            std::printf("\n");                                              \
        }                                                                   \
    } while (0)

static const double FS = 44100;

struct Params {
    float v[P_COUNT];
    Params() { for (int i = 0; i < P_COUNT; ++i) v[i] = paramDefault(i); }
    Params &set(int p, float x) { v[p] = x; return *this; }
};

struct Out {
    std::vector<float> l, r;
};

/// feeds the signal in uneven chunks (like a real decoder) and collects everything
static Out run(Engine &e, const std::vector<float> &l, const std::vector<float> &r,
               std::function<void(Engine &, size_t)> onChunk = nullptr) {
    Out o;
    std::mt19937 rng(7);
    size_t pos = 0;
    float bl[8192], br[8192];
    while (pos < l.size()) {
        size_t n = std::min<size_t>(l.size() - pos, 300 + rng() % 3000);
        if (onChunk) onChunk(e, pos);
        e.write(&l[pos], &r[pos], int(n));
        pos += n;
        int k;
        while ((k = e.read(bl, br, 8192)) > 0) { o.l.insert(o.l.end(), bl, bl + k); o.r.insert(o.r.end(), br, br + k); }
    }
    e.endOfStream();
    int k;
    while ((k = e.read(bl, br, 8192)) > 0) { o.l.insert(o.l.end(), bl, bl + k); o.r.insert(o.r.end(), br, br + k); }
    return o;
}

static std::vector<float> sine(double hz, double seconds, double amp = 0.5) {
    std::vector<float> s(size_t(seconds * FS));
    for (size_t i = 0; i < s.size(); ++i) s[i] = float(amp * std::sin(2 * kPi * hz * i / FS));
    return s;
}

static std::vector<float> music(double seconds, uint32_t seed = 1) {
    // chords + drums + noise: a rough stand-in for a song
    std::vector<float> s(size_t(seconds * FS));
    std::mt19937 rng(seed);
    std::uniform_real_distribution<float> u(-1, 1);
    double f[3] = {220, 277.18, 329.63};
    for (size_t i = 0; i < s.size(); ++i) {
        double t = i / FS;
        double v = 0;
        for (double hz : f) v += 0.12 * std::sin(2 * kPi * hz * t) + 0.04 * std::sin(2 * kPi * hz * 2 * t);
        double beat = std::fmod(t, 0.5);
        v += 0.5 * std::exp(-beat * 18) * std::sin(2 * kPi * 55 * beat * (1 + 2 * std::exp(-beat * 30)));
        double hat = std::fmod(t + 0.25, 0.5);
        v += 0.08 * std::exp(-hat * 60) * u(rng);
        s[i] = float(v);
    }
    return s;
}

/// average frequency by zero crossings (skipping the edges)
static double freqOf(const std::vector<float> &s, size_t from, size_t to) {
    int crossings = 0;
    double first = -1, last = -1;
    for (size_t i = from + 1; i < to && i < s.size(); ++i) {
        if (s[i - 1] < 0 && s[i] >= 0) {
            double t = (i - 1) + s[i - 1] / (s[i - 1] - s[i]);
            if (first < 0) first = t; else ++crossings;
            last = t;
        }
    }
    return crossings > 0 ? crossings / ((last - first) / FS) : 0;
}

static double rms(const std::vector<float> &s, size_t from, size_t to) {
    double a = 0;
    to = std::min(to, s.size());
    for (size_t i = from; i < to; ++i) a += double(s[i]) * s[i];
    return to > from ? std::sqrt(a / double(to - from)) : 0;
}

static float peak(const Out &o) {
    float p = 0;
    for (size_t i = 0; i < o.l.size(); ++i) p = std::max(p, std::max(std::fabs(o.l[i]), std::fabs(o.r[i])));
    return p;
}

static bool finite(const Out &o) {
    for (size_t i = 0; i < o.l.size(); ++i)
        if (!std::isfinite(o.l[i]) || !std::isfinite(o.r[i])) return false;
    return true;
}

static void testNeutral() {
    std::printf("neutral is bit-exact\n");
    Engine e; e.configure(FS);
    Params p; e.setParams(p.v); e.reset();
    auto l = music(3, 1), r = music(3, 2);
    for (auto &v : l) v *= 0.9f;
    Out o = run(e, l, r);
    const int lat = 66; // limiter look-ahead (1.5 ms)
    CHECK(o.l.size() == l.size() + lat, "size %zu vs %zu", o.l.size(), l.size() + lat);
    size_t bad = 0;
    for (size_t i = 0; i < l.size() && i + lat < o.l.size(); ++i)
        if (o.l[i + lat] != l[i] || o.r[i + lat] != r[i]) ++bad;
    CHECK(bad == 0, "%zu samples differ", bad);
    CHECK(e.ended(), "not ended");
    double m = e.mediaFramesAt(double(o.l.size()));
    CHECK(std::fabs(m - double(l.size())) < 2, "media at end %.1f vs %zu", m, l.size());
    m = e.mediaFramesAt(lat + 1000.0);
    CHECK(std::fabs(m - 1000) < 1, "media mid %.1f", m);
}

static void testTempo(float tempo) {
    std::printf("tempo %.2f keeps pitch and scales length\n", tempo);
    Engine e; e.configure(FS);
    Params p; p.set(P_TEMPO, tempo); e.setParams(p.v); e.reset();
    auto s = sine(440, 4);
    Out o = run(e, s, s);
    double expect = s.size() / tempo;
    CHECK(std::fabs(o.l.size() - expect) < FS * 0.02, "len %zu vs %.0f", o.l.size(), expect);
    double f = freqOf(o.l, size_t(FS * 0.5), o.l.size() - size_t(FS * 0.5));
    CHECK(std::fabs(f - 440) < 2, "freq %.2f", f);
    CHECK(finite(o) && peak(o) <= 1.0f, "peak %.3f", peak(o));
    // playhead: halfway through the output is halfway through the song
    double m = e.mediaFramesAt(o.l.size() * 0.5);
    CHECK(std::fabs(m - s.size() * 0.5) < FS * 0.01, "media %.0f vs %.0f", m, s.size() * 0.5);
}

static void testPitch(float semis, bool keepVoice) {
    std::printf("pitch %+.1f%s\n", semis, keepVoice ? " (keep voice)" : "");
    Engine e; e.configure(FS);
    Params p; p.set(P_PITCH, semis).set(P_KEEP_VOICE, keepVoice ? 1 : 0); e.setParams(p.v); e.reset();
    auto s = sine(440, 3);
    Out o = run(e, s, s);
    double f = freqOf(o.l, size_t(FS * 0.5), o.l.size() - size_t(FS * 0.5));
    double expect = 440 * std::pow(2.0, semis / 12.0);
    CHECK(std::fabs(f - expect) < expect * 0.006, "freq %.2f vs %.2f", f, expect);
    CHECK(std::fabs(double(o.l.size()) - double(s.size())) < FS * 0.02, "len %zu", o.l.size());
}

static void testRate(float rate) {
    std::printf("rate %.2f (vinyl)\n", rate);
    Engine e; e.configure(FS);
    Params p; p.set(P_RATE, rate); e.setParams(p.v); e.reset();
    auto s = sine(1000, 3);
    Out o = run(e, s, s);
    double f = freqOf(o.l, size_t(FS * 0.3), o.l.size() - size_t(FS * 0.3));
    CHECK(std::fabs(f - 1000 * rate) < 1, "freq %.2f", f);
    CHECK(std::fabs(o.l.size() - s.size() / rate) < 300, "len %zu vs %.0f", o.l.size(), s.size() / rate);
    // a clean resampler leaves no harmonics / images: a pure tone stays pure
    double a = rms(o.l, size_t(FS), size_t(FS * 2));
    CHECK(std::fabs(a - 0.5 / std::sqrt(2.0)) < 0.01, "rms %.4f", a);
}

/// second difference spike detector: a pure tone has a tiny, smooth second difference
static double worstClick(const std::vector<float> &s, size_t from) {
    double worst = 0;
    for (size_t i = from + 2; i < s.size(); ++i)
        worst = std::max(worst, double(std::fabs(s[i] - 2 * s[i - 1] + s[i - 2])));
    return worst;
}

static void testLiveChanges() {
    std::printf("live tempo / pitch / rate changes glide without clicks\n");
    Engine e; e.configure(FS);
    Params p; e.setParams(p.v); e.reset();
    auto s = sine(330, 12, 0.4);
    size_t step = 0;
    std::vector<double> mediaChecks;
    Out o = run(e, s, s, [&](Engine &en, size_t pos) {
        Params q;
        double t = pos / FS;
        // drag sliders around like a user would, including back to neutral
        if (t > 1 && t < 3) q.set(P_TEMPO, float(1 - 0.25 * (t - 1)));
        else if (t >= 3 && t < 5) q.set(P_TEMPO, 0.5f).set(P_PITCH, float(-3 * (t - 3)));
        else if (t >= 5 && t < 6) q.set(P_RATE, 0.85f);
        else if (t >= 6 && t < 7) q.set(P_RATE, 1.3f).set(P_PITCH, 2.0f);
        else if (t >= 8 && t < 9) q.set(P_TEMPO, 1.4f);
        en.setParams(q.v);
        ++step;
    });
    // with a 330 Hz tone (max 880 Hz after +2 st and rate 1.3) the second difference stays well below 0.02
    double click = worstClick(o.l, size_t(FS * 0.2));
    CHECK(click < 0.02, "worst second difference %.4f", click);
    CHECK(finite(o) && peak(o) <= 1.0f, "peak");
    // the playhead never goes backwards and ends at the end of the song
    double prev = -1;
    bool mono = true;
    for (size_t i = 0; i < o.l.size(); i += 64) {
        double m = e.mediaFramesAt(double(i));
        if (m < prev - 1e-6) mono = false;
        prev = m;
    }
    CHECK(mono, "playhead went backwards");
    double end = e.mediaFramesAt(double(o.l.size()));
    CHECK(std::fabs(end - double(s.size())) < FS * 0.01, "end %.0f vs %zu", end, s.size());
    // back to neutral at the end: bit-exact again
    const int lat = 66;
    size_t tailStart = o.l.size() - size_t(FS * 1.0);
    double m0 = e.mediaFramesAt(double(tailStart));
    long off = long(std::llround(m0)) - long(tailStart) + lat;
    size_t bad = 0;
    for (size_t i = tailStart; i < o.l.size() - lat - 10; ++i) {
        long j = long(i) - lat + off;
        if (j >= 0 && size_t(j) < s.size() && o.l[i] != s[size_t(j)]) ++bad;
    }
    CHECK(bad == 0, "%zu samples differ after returning to neutral", bad);
}

static void testAlignment(float tempo) {
    std::printf("stretcher output lines up with the playhead (tempo %.1f)\n", tempo);
    // clicks every 0.25 s; a near-neutral pitch keeps the stretcher engaged
    std::vector<float> s(size_t(FS * 4), 0.0f);
    for (size_t i = size_t(FS * 0.3); i < s.size(); i += size_t(FS * 0.25)) s[i] = 0.9f;
    Engine e; e.configure(FS);
    Params p; p.set(P_PITCH, 0.001f).set(P_TEMPO, tempo); e.setParams(p.v); e.reset();
    Out o = run(e, s, s);
    int found = 0;
    double worst = 0;
    for (size_t i = 0; i < o.l.size();) {
        if (std::fabs(o.l[i]) < 0.05f) { ++i; continue; }
        size_t best = i; float bv = 0;
        for (size_t j = i; j < i + 4000 && j < o.l.size(); ++j)
            if (std::fabs(o.l[j]) > bv) { bv = std::fabs(o.l[j]); best = j; }
        double m = e.mediaFramesAt(double(best));
        double k = std::round((m - FS * 0.3) / (FS * 0.25));
        worst = std::max(worst, std::fabs(m - (FS * 0.3 + k * FS * 0.25)));
        ++found;
        i = best + size_t(FS * 0.1);
    }
    CHECK(found >= 14, "found %d", found);
    CHECK(worst < FS * 0.003, "misaligned by %.1f ms", worst / FS * 1000);
}

static void testReverbLevels() {
    std::printf("reverb level stays consistent across sizes, no boom\n");
    auto l = music(6, 3), r = music(6, 4);
    double dryRms;
    {
        Engine e; e.configure(FS); Params p; e.setParams(p.v); e.reset();
        Out o = run(e, l, r);
        dryRms = rms(o.l, size_t(FS), size_t(FS * 5));
    }
    std::vector<double> levels;
    for (float size : {0.0f, 0.3f, 0.6f, 0.85f, 1.0f}) {
        Engine e; e.configure(FS);
        Params p; p.set(P_REVERB_MIX, 0.45f).set(P_REVERB_SIZE, size); e.setParams(p.v); e.reset();
        Out o = run(e, l, r);
        double a = rms(o.l, size_t(FS), size_t(FS * 5));
        levels.push_back(20 * std::log10(a / dryRms));
        CHECK(finite(o) && peak(o) <= 0.97f + 1e-6f, "peak %.3f", peak(o));
    }
    double lo = *std::min_element(levels.begin(), levels.end()), hi = *std::max_element(levels.begin(), levels.end());
    std::printf("    level vs dry (dB):");
    for (double d : levels) std::printf(" %+.1f", d);
    std::printf("\n");
    CHECK(hi - lo < 4.5, "spread %.1f dB", hi - lo);
    CHECK(hi < 3.0 && lo > -4.0, "range %.1f..%.1f dB", lo, hi);
}

static void testTail() {
    std::printf("exports let the echo and reverb ring out\n");
    Engine e; e.configure(FS); e.setRenderTail(true);
    Params p; p.set(P_ECHO_MIX, 0.5f).set(P_REVERB_MIX, 0.4f).set(P_REVERB_SIZE, 0.8f); e.setParams(p.v); e.reset();
    auto s = music(2);
    Out o = run(e, s, s);
    CHECK(o.l.size() > s.size() + FS * 1.0, "len %zu", o.l.size());
    CHECK(rms(o.l, s.size() + 66, s.size() + 66 + size_t(FS * 0.5)) > 1e-3, "tail silent");
    CHECK(e.ended(), "not ended");
}

static void testExtremes() {
    std::printf("every effect at its extremes stays finite and under the ceiling\n");
    auto l = music(3, 5), r = music(3, 6);
    for (auto &v : l) v *= 1.4f; // a hot master
    struct Case { const char *name; std::vector<std::pair<int, float>> set; };
    std::vector<Case> cases = {
        {"eq max", {{P_EQ0, 12}, {P_EQ1, 12}, {P_EQ2, 12}, {P_EQ3, 12}, {P_EQ4, 12}, {P_EQ5, 12}, {P_EQ6, 12}, {P_EQ7, 12}, {P_EQ8, 12}, {P_EQ9, 12}, {P_PREAMP, 12}, {P_BASS, 15}}},
        {"eq min", {{P_EQ0, -12}, {P_EQ5, -12}, {P_EQ9, -12}, {P_PREAMP, -12}}},
        {"high-pass", {{P_FILTER_LOW, 2000}, {P_FILTER_RES, 1}}},
        {"low-pass", {{P_FILTER_HIGH, 200}, {P_FILTER_RES, 1}}},
        {"distortion", {{P_DIST_DRIVE, 1}, {P_DIST_TONE, 1}, {P_DIST_MIX, 1}}},
        {"bitcrush", {{P_CRUSH_BITS, 1}, {P_CRUSH_DOWN, 40}, {P_CRUSH_MIX, 1}}},
        {"earrape", {{P_EARRAPE, 1}}},
        {"chorus", {{P_CHORUS_MIX, 1}, {P_CHORUS_RATE, 3}, {P_CHORUS_DEPTH, 1}}},
        {"flanger", {{P_FLANGER_MIX, 1}, {P_FLANGER_RATE, 2}, {P_FLANGER_DEPTH, 1}, {P_FLANGER_FEEDBACK, 1}}},
        {"flanger neg", {{P_FLANGER_MIX, 1}, {P_FLANGER_FEEDBACK, -1}}},
        {"phaser", {{P_PHASER_MIX, 1}, {P_PHASER_RATE, 4}, {P_PHASER_DEPTH, 1}, {P_PHASER_FEEDBACK, 1}}},
        {"tremolo", {{P_TREMOLO_DEPTH, 1}, {P_TREMOLO_RATE, 16}}},
        {"lofi", {{P_LOFI, 1}}},
        {"echo", {{P_ECHO_MIX, 1}, {P_ECHO_TIME, 20}, {P_ECHO_FEEDBACK, 0.95f}, {P_ECHO_PINGPONG, 1}}},
        {"echo long", {{P_ECHO_MIX, 1}, {P_ECHO_TIME, 1500}, {P_ECHO_FEEDBACK, 0.95f}, {P_ECHO_TONE, 0}}},
        {"reverb", {{P_REVERB_MIX, 1}, {P_REVERB_SIZE, 1}, {P_REVERB_DAMP, 0}, {P_REVERB_PRE, 150}, {P_REVERB_LOWCUT, 20}}},
        {"width", {{P_WIDTH, 2}}},
        {"8d", {{P_ORBIT, 2}}},
        {"karaoke", {{P_KARAOKE, 1}}},
        {"everything", {{P_TEMPO, 3}, {P_PITCH, 12}, {P_RATE, 2}, {P_KEEP_VOICE, 1}, {P_EARRAPE, 1}, {P_CRUSH_BITS, 3}, {P_DIST_DRIVE, 1},
                        {P_CHORUS_MIX, 1}, {P_FLANGER_MIX, 1}, {P_PHASER_MIX, 1}, {P_LOFI, 1}, {P_ECHO_MIX, 1}, {P_REVERB_MIX, 1},
                        {P_WIDTH, 2}, {P_ORBIT, 1}, {P_BASS, 15}, {P_PREAMP, 12}}},
        {"slowest", {{P_TEMPO, 0.25f}, {P_PITCH, -12}, {P_RATE, 0.5f}}},
    };
    for (auto &c : cases) {
        Engine e; e.configure(FS);
        Params p;
        for (auto &kv : c.set) p.set(kv.first, kv.second);
        e.setParams(p.v); e.reset();
        Out o = run(e, l, r);
        float pk = peak(o);
        CHECK(finite(o) && pk <= 0.97f + 1e-6f && o.l.size() > 1000, "%s: peak %.3f len %zu", c.name, pk, o.l.size());
        CHECK(rms(o.l, o.l.size() / 4, o.l.size() / 2) > 1e-3, "%s: silent", c.name);
    }
}

static void testBypassAndSeek() {
    std::printf("bypass and reset behave\n");
    Engine e; e.configure(FS);
    Params p; p.set(P_TEMPO, 0.7f).set(P_REVERB_MIX, 0.5f).set(P_BYPASS, 1);
    e.setParams(p.v); e.reset();
    auto s = music(2);
    Out o = run(e, s, s);
    CHECK(o.l.size() == s.size() + 66, "bypass len %zu", o.l.size());
    // after a reset with effects on, it starts stretched straight away
    p.set(P_BYPASS, 0); e.setParams(p.v); e.reset();
    Out o2 = run(e, s, s);
    CHECK(std::fabs(o2.l.size() - s.size() / 0.7) < FS * 0.02, "len after reset %zu", o2.l.size());
}

static void benchmark() {
    std::printf("speed\n");
    auto l = music(30, 8), r = music(30, 9);
    struct B { const char *name; std::vector<std::pair<int, float>> set; };
    std::vector<B> cases = {
        {"neutral", {}},
        {"slowed + reverb (rate)", {{P_RATE, 0.85f}, {P_REVERB_MIX, 0.38f}, {P_BASS, 3}}},
        {"tempo 0.8 + pitch -2 + eq + reverb", {{P_TEMPO, 0.8f}, {P_PITCH, -2}, {P_EQ0, 4}, {P_EQ8, -3}, {P_REVERB_MIX, 0.3f}}},
        {"pitch +3 keep voice", {{P_PITCH, 3}, {P_KEEP_VOICE, 1}}},
        {"everything", {{P_TEMPO, 1.2f}, {P_PITCH, 2}, {P_RATE, 1.1f}, {P_CHORUS_MIX, 0.5f}, {P_PHASER_MIX, 0.5f}, {P_ECHO_MIX, 0.4f}, {P_REVERB_MIX, 0.4f}, {P_ORBIT, 0.2f}, {P_LOFI, 0.5f}}},
    };
    for (auto &c : cases) {
        Engine e; e.configure(FS);
        Params p;
        for (auto &kv : c.set) p.set(kv.first, kv.second);
        e.setParams(p.v); e.reset();
        auto t0 = std::chrono::steady_clock::now();
        Out o = run(e, l, r);
        double sec = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        std::printf("    %-38s %6.1fx realtime\n", c.name, (o.l.size() / FS) / sec);
    }
}

int main(int argc, char **argv) {
    testNeutral();
    testTempo(0.5f); testTempo(0.8f); testTempo(1.5f); testTempo(2.5f);
    testPitch(12, false); testPitch(-5, false); testPitch(3.5f, true); testPitch(-12, false);
    testRate(0.8f); testRate(0.5f); testRate(1.25f); testRate(2.0f);
    testLiveChanges();
    testAlignment(1.0f); testAlignment(0.5f);
    testReverbLevels();
    testTail();
    testExtremes();
    testBypassAndSeek();
    if (argc > 1 && std::string(argv[1]) == "--bench") benchmark();
    std::printf("\n%d checks, %d failures\n", checks, failures);
    return failures ? 1 : 0;
}
