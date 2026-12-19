#include "engine.h"
#include "signalsmith-stretch.h"
#include <cstring>

#if defined(__x86_64__) || defined(__i386__) || defined(_M_X64)
#include <xmmintrin.h>
#endif

namespace sonata {

struct StretchBox {
    signalsmith::stretch::SignalsmithStretch<float> s{0x50AA7A};
};

namespace {
/// Flush denormals to zero while processing (reverb / echo tails would otherwise cost a lot of CPU).
struct DenormalGuard {
#if defined(__x86_64__) || defined(_M_X64)
    unsigned int old;
    DenormalGuard() : old(_mm_getcsr()) { _mm_setcsr(old | 0x8040); }
    ~DenormalGuard() { _mm_setcsr(old); }
#elif defined(__aarch64__)
    uint64_t old;
    DenormalGuard() {
        asm volatile("mrs %0, fpcr" : "=r"(old));
        uint64_t n = old | (uint64_t(1) << 24);
        asm volatile("msr fpcr, %0" ::"r"(n));
    }
    ~DenormalGuard() { asm volatile("msr fpcr, %0" ::"r"(old)); }
#elif defined(__arm__) && defined(__ARM_FP)
    uint32_t old;
    DenormalGuard() {
        asm volatile("vmrs %0, fpscr" : "=r"(old));
        uint32_t n = old | (1u << 24);
        asm volatile("vmsr fpscr, %0" ::"r"(n));
    }
    ~DenormalGuard() { asm volatile("vmsr fpscr, %0" ::"r"(old)); }
#else
    DenormalGuard() {}
#endif
};

/// smooth, equal-gain fade (the dry and stretched signals are strongly correlated)
inline float fadeCurve(float t) { return 0.5f - 0.5f * float(std::cos(kPi * clampf(t, 0, 1))); }
} // namespace

Engine::Engine() : st(new StretchBox) {
    for (int i = 0; i < P_COUNT; ++i) staged[i] = p[i] = paramDefault(i);
}
Engine::~Engine() = default;

void Engine::configure(double sampleRate) {
    fs = sampleRate;
    st->s.presetDefault(2, float(fs));
    inLat = st->s.inputLatency();
    outLat = st->s.outputLatency();
    size_t cap = 1;
    while (cap < size_t(outLat + 4 * S + 8)) cap <<= 1;
    ring.assign(cap, 0.0);
    ringMask = cap - 1;
    wl.assign(S, 0.0f);
    wr.assign(S, 0.0f);
    fadeLen = std::max(1, int(fs * 0.03));
    glideB = 1.0 - std::exp(-double(S) / (0.085 * fs));
    glideRate = 1.0 - std::exp(-1.0 / (0.085 * fs));
    fx.configure(fs);
    if (!sinc.get(0)) sinc.build();
    appliedTranspose = -1;
    appliedKeep = -1;
    stagedDirty = true;
    reset();
}

void Engine::setParams(const float *np) {
    std::lock_guard<std::mutex> lock(paramMutex);
    std::memcpy(staged, np, sizeof(staged));
    stagedDirty = true;
}

void Engine::pullParams() {
    {
        std::unique_lock<std::mutex> lock(paramMutex, std::try_to_lock);
        if (!lock.owns_lock() || !stagedDirty) return;
        std::memcpy(p, staged, sizeof(p));
        stagedDirty = false;
    }
    const bool bypass = p[P_BYPASS] > 0.5f;
    tempoT = bypass ? 1.0 : clampf(p[P_TEMPO], 0.25f, 3.0f);
    pitchT = bypass ? 0.0 : clampf(p[P_PITCH], -24.0f, 24.0f);
    rateT = bypass ? 1.0 : clampf(p[P_RATE], 0.5f, 2.0f);
    if (std::fabs(tempoT - 1) < 1e-4) tempoT = 1;
    if (std::fabs(pitchT) < 1e-3) pitchT = 0;
    if (std::fabs(rateT - 1) < 1e-4) rateT = 1;
    keepVoice = p[P_KEEP_VOICE] > 0.5f;
    fx.setParams(p);
}

int Engine::seekLen(double tempo) const { return st->s.outputSeekLength(float(tempo)); }

void Engine::reset() {
    inL.clear(0);
    inR.clear(0);
    inEndReal = 0;
    eos = false;
    bL.clear(-PAD); bR.clear(-PAD); bM.clear(-PAD);
    bL.pushN(0.0f, PAD); bR.pushN(0.0f, PAD); bM.pushN(0.0, PAD);
    bDone = bPadded = false;
    bEnd = 0;
    x = 0;
    cDone = false;
    outL.clear(); outR.clear();
    outRead = 0;
    marks.clear();
    markEnd = {0, 0};
    fxFrames = tailFrames = 0;
    dDone = false;
    ringHead = ringCount = 0;
    tempoAcc = 0;
    dryPos = feedPos = 0;

    stagedDirty = true;
    pullParams();
    tempoS = tempoT;
    pitchS = pitchT;
    rateS = rateT;
    st->s.reset();
    fx.reset();
    fx.snap();
    if (tempoS != 1 || pitchS != 0) {
        state = WET;
        primePending = true;
    } else {
        state = DRY;
        primePending = false;
    }
}

void Engine::write(const float *l, const float *r, int frames) {
    if (eos || frames <= 0) return;
    inL.push(l, frames);
    inR.push(r, frames);
    inEndReal += frames;
    pump();
}

void Engine::endOfStream() {
    if (eos) return;
    eos = true;
    pump();
}

int Engine::read(float *l, float *r, int maxFrames) {
    int n = std::min(maxFrames, available());
    if (n <= 0) return 0;
    std::memcpy(l, outL.data() + outRead, sizeof(float) * size_t(n));
    std::memcpy(r, outR.data() + outRead, sizeof(float) * size_t(n));
    outRead += size_t(n);
    if (outRead == outL.size()) {
        outL.clear(); outR.clear(); outRead = 0;
    } else if (outRead > 65536 && outRead * 2 > outL.size()) {
        outL.erase(outL.begin(), outL.begin() + std::ptrdiff_t(outRead));
        outR.erase(outR.begin(), outR.begin() + std::ptrdiff_t(outRead));
        outRead = 0;
    }
    return n;
}

bool Engine::ended() const { return eos && dDone && available() == 0; }

double Engine::mediaFramesAt(double outputFrames) const {
    double idx = outputFrames - fx.latency();
    if (marks.empty() || idx <= marks.front().first) return marks.empty() ? 0.0 : marks.front().second;
    if (idx >= markEnd.first) return markEnd.second;
    // last mark at or before idx
    auto it = std::upper_bound(marks.begin(), marks.end(), idx,
                               [](double v, const std::pair<int64_t, double> &m) { return v < double(m.first); });
    auto a = *(it - 1);
    auto b = (it == marks.end()) ? markEnd : *it;
    double span = double(b.first - a.first);
    double t = span > 0 ? (idx - double(a.first)) / span : 0.0;
    return a.second + (b.second - a.second) * t;
}

// ----------------------------------------------------------------------------------- stage B

void Engine::padInput(int64_t upTo) {
    int64_t n = upTo - inL.end();
    if (n > 0) { inL.pushN(0.0f, n); inR.pushN(0.0f, n); }
}

void Engine::updateStretchPitch() {
    double f = std::pow(2.0, pitchS / 12.0);
    int keep = keepVoice ? 1 : 0;
    if (f != appliedTranspose || keep != appliedKeep) {
        st->s.setTransposeFactor(float(f), keep ? float(8000.0 / fs) : 0.0f);
        if (keep != appliedKeep) st->s.setFormantFactor(1.0f, keep != 0);
        appliedTranspose = f;
        appliedKeep = keep;
    }
}

void Engine::prime(int64_t at, double tempo) {
    int len = seekLen(tempo);
    padInput(at + len); // only short when the stream has ended
    updateStretchPitch();
    float *ins[2] = {inL.ptr(at), inR.ptr(at)};
    st->s.outputSeek(ins, len);
    feedPos = at + len;
    tempoAcc = 0;
    ringHead = ringCount = 0;
    for (int j = 0; j < outLat; ++j) ringPush(double(at) + j * tempo);
}

void Engine::finishB() {
    if (bDone) return;
    bDone = true;
    bEnd = bL.end();
}

bool Engine::produceB() {
    if (bDone) return false;
    const int64_t realEnd = inEndReal;

    if (state == WET) {
        tempoS += (tempoT - tempoS) * glideB;
        pitchS += (pitchT - pitchS) * glideB;
        if (std::fabs(tempoT - tempoS) < 2e-4) tempoS = tempoT;
        if (std::fabs(pitchT - pitchS) < 2e-3) pitchS = pitchT;
    }
    const bool wantWet = !(tempoT == 1 && pitchT == 0 && tempoS == 1 && pitchS == 0);

    if (primePending) {
        if (!eos && inL.end() < seekLen(tempoS)) return false;
        prime(0, tempoS);
        primePending = false;
    }

    if (state == DRY) {
        if (wantWet) {
            if (!eos && inL.end() < dryPos + seekLen(1.0)) return false;
            prime(dryPos, 1.0);
            state = TO_WET;
            fadePos = 0;
        } else {
            int64_t left = realEnd - dryPos;
            if (!eos && left < S + seekLen(1.0)) return false; // keep enough look-ahead to engage the stretcher
            if (left <= 0) { finishB(); return false; }
            int n = int(std::min<int64_t>(S, left));
            bL.push(inL.ptr(dryPos), n);
            bR.push(inR.ptr(dryPos), n);
            for (int j = 0; j < n; ++j) bM.push(double(dryPos + j));
            dryPos += n;
            inL.dropBefore(dryPos); inR.dropBefore(dryPos);
            return true;
        }
    } else if (state == TO_WET && !wantWet) {
        state = TO_DRY;
    } else if (state == TO_DRY && wantWet) {
        state = TO_WET;
    }

    // stretched block (with a dry cross-fade while engaging / releasing)
    const double tempo = state == WET ? tempoS : 1.0;
    const double want = S * tempo + tempoAcc;
    const int inN = int(std::floor(want));
    const bool mixing = state != WET;
    int64_t needEnd = feedPos + inN;
    if (mixing) needEnd = std::max(needEnd, dryPos + S);
    if (inL.end() < needEnd) {
        if (!eos) return false;
        padInput(needEnd);
    }
    tempoAcc = want - inN;
    updateStretchPitch();
    float *ins[2] = {inL.ptr(feedPos), inR.ptr(feedPos)};
    float *outs[2] = {wl.data(), wr.data()};
    st->s.process(ins, inN, outs, S);

    double media[S];
    const double synth0 = double(feedPos - inLat), step = double(inN) / S;
    for (int j = 0; j < S; ++j) {
        ringPush(synth0 + j * step);
        media[j] = ringPop();
    }
    feedPos += inN;

    int n = S;
    if (mixing) {
        const float *dl = inL.ptr(dryPos), *dr = inR.ptr(dryPos);
        const int dir = state == TO_WET ? 1 : -1;
        for (int j = 0; j < S; ++j) {
            fadePos = std::min(fadeLen, std::max(0, fadePos + dir));
            float g = fadeCurve(float(fadePos) / fadeLen);
            wl[j] = dl[j] + (wl[j] - dl[j]) * g;
            wr[j] = dr[j] + (wr[j] - dr[j]) * g;
            media[j] = double(dryPos + j);
        }
        dryPos += S;
        if (state == TO_WET && fadePos >= fadeLen) state = WET;
        else if (state == TO_DRY && fadePos <= 0) state = DRY;
    }

    if (eos) { // stop exactly at the end of the song
        for (int j = 0; j < S; ++j)
            if (media[j] >= double(realEnd)) { n = j; break; }
    }
    if (n > 0) {
        bL.push(wl.data(), n);
        bR.push(wr.data(), n);
        bM.push(media, n);
    }
    if (n < S) finishB();

    if (state == WET && !wantWet) {
        // speed and pitch are back to neutral: return to the untouched signal
        dryPos = std::max<int64_t>(inL.begin(), std::llround(nextWetMedia()));
        state = TO_DRY;
        fadePos = fadeLen;
    }
    int64_t keep = (state == WET) ? int64_t(std::floor(nextWetMedia())) - 8 : dryPos;
    keep = std::min(keep, state == DRY ? dryPos : feedPos);
    inL.dropBefore(keep); inR.dropBefore(keep);
    return n > 0;
}

// ----------------------------------------------------------------------------------- stage C

int Engine::produceC(float *L, float *R, double *M, int maxFrames) {
    int n = 0;
    while (n < maxFrames && !cDone) {
        // vinyl rate glides per sample
        if (rateS != rateT) {
            rateS += (rateT - rateS) * glideRate;
            if (std::fabs(rateT - rateS) < 1e-6) rateS = rateT;
        }
        const double xf = std::floor(x);
        const double frac = x - xf;
        const int64_t i0 = int64_t(xf);
        const bool exact = rateS == 1.0 && frac == 0.0;
        if (!exact) {
            int key = SincBank::keyFor(rateS);
            if (key != rateKey) { rateKey = key; tab = sinc.get(key); }
        }
        const int half = exact ? 0 : tab->half;
        const int64_t need = i0 + (exact ? 1 : half + 1);

        while (bL.end() < need && !bDone)
            if (!produceB()) break;
        if (bDone && x >= double(bEnd)) { cDone = true; break; }
        if (bL.end() < need) {
            if (!bDone) break; // waiting for input
            if (!bPadded) {
                double last = bM.end() > bM.begin() ? bM.at(bM.end() - 1) : 0.0;
                bL.pushN(0.0f, PAD + 2); bR.pushN(0.0f, PAD + 2); bM.pushN(last, PAD + 2);
                bPadded = true;
                continue;
            }
            cDone = true;
            break;
        }

        double step = rateS;
        if (exact) {
            L[n] = bL.at(i0);
            R[n] = bR.at(i0);
            M[n] = bM.at(i0);
        } else {
            const int taps = 2 * half;
            double pf = frac * tab->phases;
            int ph = std::min(tab->phases - 1, int(pf));
            float w = float(pf - ph);
            const float *r0 = tab->data.data() + size_t(ph) * taps;
            const float *r1 = r0 + taps;
            const float *sl = bL.ptr(i0 - half + 1), *sr = bR.ptr(i0 - half + 1);
            float al0 = 0, al1 = 0, ar0 = 0, ar1 = 0;
            for (int j = 0; j < taps; ++j) {
                al0 += r0[j] * sl[j]; al1 += r1[j] * sl[j];
                ar0 += r0[j] * sr[j]; ar1 += r1[j] * sr[j];
            }
            L[n] = al0 + (al1 - al0) * w;
            R[n] = ar0 + (ar1 - ar0) * w;
            double m0 = bM.at(i0), m1 = bM.at(i0 + 1);
            M[n] = m0 + (m1 - m0) * frac;
            if (rateS == 1.0) {
                // back at normal speed: drift onto whole samples over ~20 ms so playback is bit-exact again
                double rem = std::ceil(x) - x;
                step = 1.0 + std::min(rem, 1.0 / 1024);
            }
        }
        x += step;
        if (rateS == 1.0 && std::fabs(x - std::round(x)) < 1e-9) x = std::round(x);
        ++n;
    }
    bL.dropBefore(int64_t(std::floor(x)) - SincBank::maxHalf() - 2);
    bR.dropBefore(int64_t(std::floor(x)) - SincBank::maxHalf() - 2);
    bM.dropBefore(int64_t(std::floor(x)) - SincBank::maxHalf() - 2);
    return n;
}

// ----------------------------------------------------------------------------------- stage D

void Engine::appendOut(const float *l, const float *r, int n, double media0, double media1) {
    marks.push_back({fxFrames, media0});
    while (marks.size() > 12000) marks.pop_front();
    fxFrames += n;
    markEnd = {fxFrames, media1};
    outL.insert(outL.end(), l, l + n);
    outR.insert(outR.end(), r, r + n);
}

void Engine::pump() {
    DenormalGuard guard;
    pullParams();
    float l[S], r[S];
    double m[S];
    while (!dDone) {
        int n = produceC(l, r, m, S);
        if (n > 0) {
            double slope = n > 1 ? (m[n - 1] - m[0]) / (n - 1) : rateS;
            fx.process(l, r, n);
            appendOut(l, r, n, m[0], m[n - 1] + slope);
        }
        if (n == S) continue;
        if (!cDone) break; // needs more input
        // end of stream: optional echo / reverb tail, then flush the limiter's look-ahead
        const double endMedia = double(inEndReal);
        while (renderTail && fx.tailActive() && tailFrames < int64_t(fs * 15)) {
            std::fill(l, l + S, 0.0f); std::fill(r, r + S, 0.0f);
            fx.process(l, r, S);
            appendOut(l, r, S, endMedia, endMedia);
            tailFrames += S;
        }
        int left = fx.latency();
        while (left > 0) {
            int k = std::min(left, S);
            std::fill(l, l + k, 0.0f); std::fill(r, r + k, 0.0f);
            fx.process(l, r, k);
            appendOut(l, r, k, endMedia, endMedia);
            left -= k;
        }
        dDone = true;
    }
}

} // namespace sonata
