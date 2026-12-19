#include "fx.h"

namespace sonata {

// ------------------------------------------------------------------ limiter

void Limiter::configure(double fs) {
    look = std::max(8, int(fs * 0.0015));          // 1.5 ms lookahead
    dl.assign(look + 1, 0.0f);
    dr.assign(look + 1, 0.0f);
    qv.assign(look + 2, 1.0f);
    qi.assign(look + 2, 0);
    box.assign(look, 1.0f);
    release = float(1.0 - std::exp(-1.0 / (0.12 * fs)));
    reset();
}

void Limiter::reset() {
    std::fill(dl.begin(), dl.end(), 0.0f);
    std::fill(dr.begin(), dr.end(), 0.0f);
    std::fill(box.begin(), box.end(), 1.0f);
    boxSum = look;
    boxPos = 0; pos = 0; n = 0; qh = qt = 0; env = 1;
}

inline void Limiter::process(float &l, float &r) {
    float peak = std::max(std::fabs(l), std::fabs(r));
    float req = peak > ceiling ? ceiling / peak : 1.0f;
    const int cap = int(qv.size());
    // sliding minimum over the last look+1 samples
    while (qt != qh && qv[(qt - 1 + cap) % cap] >= req) qt = (qt - 1 + cap) % cap;
    qv[qt] = req; qi[qt] = n; qt = (qt + 1) % cap;
    while (qi[qh] <= n - (look + 1)) qh = (qh + 1) % cap;
    float wmin = qv[qh];
    env = wmin < env ? wmin : env + (wmin - env) * release;
    boxSum += env - box[boxPos];
    box[boxPos] = env;
    if (++boxPos >= look) boxPos = 0;
    float g = float(boxSum / look);
    if (g > env && wmin < 1.0f) g = std::min(g, 1.0f);
    // delay the audio by `look`
    int rd = (pos + 1) % (look + 1);
    dl[pos] = l; dr[pos] = r;
    float ol = dl[rd], orr = dr[rd];
    pos = rd;
    ++n;
    l = clampf(ol * g, -ceiling, ceiling);
    r = clampf(orr * g, -ceiling, ceiling);
    if ((n & 0xFFFF) == 0) { // re-sum to stop drift
        double s = 0; for (float b : box) s += b; boxSum = s;
    }
}

// ------------------------------------------------------------------ chain

void FxChain::configure(double sampleRate) {
    fs = sampleRate;
    smoothCoef = float(1.0 - std::exp(-32.0 / (0.03 * fs)));   // 30 ms glide, updated every 32 frames
    chorusL.resize(int(fs * 0.06)); chorusR.resize(int(fs * 0.06));
    flangL.resize(int(fs * 0.02)); flangR.resize(int(fs * 0.02));
    wowL.resize(int(fs * 0.03)); wowR.resize(int(fs * 0.03));
    echoL.resize(int(fs * 1.6)); echoR.resize(int(fs * 1.6));
    earL.resize(int(fs * 0.004)); earR.resize(int(fs * 0.004));
    reverb.configure(fs);
    limiter.configure(fs);
    kLowL.lowPass(fs, 180);
    hissLp.setCutoff(fs, 5000);
    crackleLp.setCutoff(fs, 2500);
    dcL.setCutoff(fs, 12); dcR.setCutoff(fs, 12);
    wowLfo.setRate(fs, 0.55);
    flutterLfo.setRate(fs, 6.3);
    for (int i = 0; i < P_COUNT; ++i) target[i] = paramDefault(i);
    first = true;
    reset();
}

void FxChain::reset() {
    for (auto &b : eqL) b.reset();
    for (auto &b : eqR) b.reset();
    for (Biquad *b : {&bassL, &bassR, &hp1L, &hp1R, &hp2L, &hp2R, &lp1L, &lp1R, &lp2L, &lp2R, &kLowL, &rapeBassL,
                      &rapeBassR, &lofiHpL, &lofiHpR, &lofiLpL, &lofiLpR}) b->reset();
    distToneL.reset(); distToneR.reset(); dcL.reset(); dcR.reset();
    chorusL.clear(); chorusR.clear(); flangL.clear(); flangR.clear(); wowL.clear(); wowR.clear();
    echoL.clear(); echoR.clear(); earL.clear(); earR.clear();
    echoToneL.reset(); echoToneR.reset(); echoLowL.reset(); echoLowR.reset();
    shadowL.reset(); shadowR.reset();
    phzL.fill(0); phzR.fill(0);
    flangFbL = flangFbR = phFbL = phFbR = 0;
    crushPhase = 0; holdL = holdR = 0; crackle = 0; echoEnergy = 0;
    reverb.clear();
    limiter.reset();
}

void FxChain::setParams(const float *p) {
    for (int i = 0; i < P_COUNT; ++i) target[i] = p[i];
    if (first) {
        v = target; prevV = target;
        first = false;
        updateCoefficients();
    }
}

void FxChain::snap() {
    v = target; prevV = target;
    first = false;
    updateCoefficients();
}

bool FxChain::tailActive() const {
    return (echoOn && echoEnergy > 1e-7f) || (reverbOn && reverb.ringing());
}

void FxChain::updateCoefficients() {
    // EQ + bass
    eqActive = false;
    bool eqOn = v[P_EQ_ON] > 0.5f;
    for (int i = 0; i < 10; ++i) {
        float g = eqOn ? v[P_EQ0 + i] : 0.0f;
        eqL[i].peaking(fs, EQ_FREQS[i], 1.25, g);
        eqR[i].peaking(fs, EQ_FREQS[i], 1.25, g);
        eqActive |= eqL[i].active;
    }
    bassL.lowShelf(fs, 95, v[P_BASS]);
    bassR.lowShelf(fs, 95, v[P_BASS]);
    // filter
    float res = clampf(v[P_FILTER_RES], 0, 1);
    double q = 0.7071 + res * res * 7.0;
    hpOn = v[P_FILTER_LOW] > 21.0f;
    if (hpOn) {
        hp1L.highPass(fs, v[P_FILTER_LOW], 0.5412); hp1R.highPass(fs, v[P_FILTER_LOW], 0.5412);
        hp2L.highPass(fs, v[P_FILTER_LOW], 1.3066 * (q / 0.7071)); hp2R.highPass(fs, v[P_FILTER_LOW], 1.3066 * (q / 0.7071));
    }
    lpOn = v[P_FILTER_HIGH] < 19900.0f;
    if (lpOn) {
        lp1L.lowPass(fs, v[P_FILTER_HIGH], 0.5412); lp1R.lowPass(fs, v[P_FILTER_HIGH], 0.5412);
        lp2L.lowPass(fs, v[P_FILTER_HIGH], 1.3066 * (q / 0.7071)); lp2R.lowPass(fs, v[P_FILTER_HIGH], 1.3066 * (q / 0.7071));
    }
    // dirt
    double toneHz = 1500.0 * std::pow(10.0, clampf(v[P_DIST_TONE], 0, 1) * 1.1);
    distToneL.setCutoff(fs, toneHz); distToneR.setCutoff(fs, toneHz);
    float rape = clampf(v[P_EARRAPE], 0, 1);
    rapeBassL.lowShelf(fs, 110, rape * 18.0); rapeBassR.lowShelf(fs, 110, rape * 18.0);
    // modulation
    chorusLfo.setRate(fs, clampf(v[P_CHORUS_RATE], 0.05f, 5));
    flangLfo.setRate(fs, clampf(v[P_FLANGER_RATE], 0.02f, 4));
    phaserLfo.setRate(fs, clampf(v[P_PHASER_RATE], 0.02f, 6));
    tremLfo.setRate(fs, clampf(v[P_TREMOLO_RATE], 0.1f, 20));
    // lo-fi
    float lofi = clampf(v[P_LOFI], 0, 1);
    lofiHpL.highPass(fs, 40 + lofi * 260); lofiHpR.highPass(fs, 40 + lofi * 260);
    double lofiLp = 19000.0 * std::pow(3800.0 / 19000.0, lofi);
    lofiLpL.lowPass(fs, lofiLp); lofiLpR.lowPass(fs, lofiLp);
    // echo
    double echoHz = 1800.0 * std::pow(9.0, clampf(v[P_ECHO_TONE], 0, 1));
    echoToneL.setCutoff(fs, echoHz); echoToneR.setCutoff(fs, echoHz);
    echoLowL.setCutoff(fs, 90); echoLowR.setCutoff(fs, 90);
    // reverb
    reverb.update(v[P_REVERB_SIZE], v[P_REVERB_DAMP], v[P_REVERB_PRE], v[P_REVERB_LOWCUT]);
    // 8D
    orbitLfo.setRate(fs, std::max(0.0f, v[P_ORBIT]));
}

void FxChain::process(float *l, float *r, int frames) {
    int done = 0;
    while (done < frames) {
        int n = std::min(32, frames - done);
        processBlock(l + done, r + done, n);
        done += n;
    }
}

void FxChain::processBlock(float *L, float *R, int n) {
    // smooth all parameters once per sub-block
    prevV = v;
    bool moved = false;
    for (int i = 0; i < P_COUNT; ++i) {
        float t = target[i];
        float x = v[i] + (t - v[i]) * smoothCoef;
        if (std::fabs(t - x) < 1e-5f * (1.0f + std::fabs(t))) x = t;
        if (x != v[i]) moved = true;
        v[i] = x;
    }
    // switches don't glide
    v[P_EQ_ON] = target[P_EQ_ON];
    v[P_ECHO_PINGPONG] = target[P_ECHO_PINGPONG];
    if (moved) updateCoefficients();

    const float inv = 1.0f / n;
    auto lerp = [&](int p, int i) { return prevV[p] + (v[p] - prevV[p]) * (i + 1) * inv; };

    const float bypass = v[P_BYPASS];          // 0 = effects, 1 = untouched (cross-fades)
    const bool bypassed = bypass >= 0.9999f && prevV[P_BYPASS] >= 0.9999f;

    const bool karaoke = v[P_KARAOKE] > 1e-4f || prevV[P_KARAOKE] > 1e-4f;
    const bool dist = v[P_DIST_DRIVE] > 1e-4f || prevV[P_DIST_DRIVE] > 1e-4f;
    const bool crush = (v[P_CRUSH_BITS] < 15.99f || v[P_CRUSH_DOWN] > 1.001f) && v[P_CRUSH_MIX] > 1e-4f;
    const bool rape = v[P_EARRAPE] > 1e-4f || prevV[P_EARRAPE] > 1e-4f;
    auto engage = [&](bool &flag, bool want, auto clearFn) { if (want && !flag) clearFn(); flag = want; };
    engage(chorusOn, v[P_CHORUS_MIX] > 1e-4f || prevV[P_CHORUS_MIX] > 1e-4f, [&] { chorusL.clear(); chorusR.clear(); });
    engage(flangOn, v[P_FLANGER_MIX] > 1e-4f || prevV[P_FLANGER_MIX] > 1e-4f, [&] { flangL.clear(); flangR.clear(); flangFbL = flangFbR = 0; });
    engage(phaserOn, v[P_PHASER_MIX] > 1e-4f || prevV[P_PHASER_MIX] > 1e-4f, [&] { phzL.fill(0); phzR.fill(0); phFbL = phFbR = 0; });
    engage(lofiOn, v[P_LOFI] > 1e-4f || prevV[P_LOFI] > 1e-4f, [&] { wowL.clear(); wowR.clear(); });
    engage(echoOn, v[P_ECHO_MIX] > 1e-4f || prevV[P_ECHO_MIX] > 1e-4f || (echoOn && echoEnergy > 1e-7f),
           [&] { echoL.clear(); echoR.clear(); echoEnergy = 0; echoTime = std::max(2.0f, v[P_ECHO_TIME] * 0.001f * float(fs)); });
    engage(reverbOn, v[P_REVERB_MIX] > 1e-4f || prevV[P_REVERB_MIX] > 1e-4f || (reverbOn && reverb.ringing()), [&] { reverb.clear(); });
    engage(orbitOn, v[P_ORBIT] > 1e-4f, [&] { earL.clear(); earR.clear(); });
    const bool trem = v[P_TREMOLO_DEPTH] > 1e-4f || prevV[P_TREMOLO_DEPTH] > 1e-4f;
    const bool widthOn = std::fabs(v[P_WIDTH] - 1) > 1e-4f || std::fabs(prevV[P_WIDTH] - 1) > 1e-4f;
    const bool preOn = std::fabs(v[P_PREAMP]) > 1e-4f || std::fabs(prevV[P_PREAMP]) > 1e-4f;

    // phaser coefficient follows the LFO slowly (once per sub-block)
    if (phaserOn) {
        float lfo = 0.5f * (1 + phaserLfo.valueAt(0));
        double f = 220.0 * std::pow(2.0, clampf(v[P_PHASER_DEPTH], 0, 1) * 4.2 * lfo);
        double t = std::tan(kPi * std::min(f, fs * 0.45) / fs);
        phA = float((t - 1) / (t + 1));
        phaserLfo.phase += phaserLfo.inc * n;
        if (phaserLfo.phase >= 1) phaserLfo.phase -= 1;
    }
    const float echoTarget = std::max(2.0f, v[P_ECHO_TIME] * 0.001f * float(fs));
    const bool neutralChain = !karaoke && !dist && !crush && !rape && !chorusOn && !flangOn && !phaserOn && !trem && !lofiOn &&
                              !echoOn && !reverbOn && !orbitOn && !widthOn && !preOn && !eqActive && !bassL.active && !hpOn && !lpOn;
    limiter.ceiling = neutralChain ? 1.0f : 0.97f;

    for (int i = 0; i < n; ++i) {
        float l = L[i], r = R[i];
        const float dryL = l, dryR = r;
        if (!bypassed) {
            if (preOn) { float g = dbToGain(lerp(P_PREAMP, i)); l *= g; r *= g; }

            if (karaoke) {
                float k = lerp(P_KARAOKE, i);
                float low = kLowL.process((l + r) * 0.5f);
                float side = (l - r) * 0.5f;
                l += (side + low - l) * k;
                r += (-side + low - r) * k;
            }
            if (hpOn) { l = hp2L.process(hp1L.process(l)); r = hp2R.process(hp1R.process(r)); }
            if (lpOn) { l = lp2L.process(lp1L.process(l)); r = lp2R.process(lp1R.process(r)); }
            if (bassL.active) { l = bassL.process(l); r = bassR.process(r); }
            if (eqActive) for (int b = 0; b < 10; ++b) { l = eqL[b].process(l); r = eqR[b].process(r); }

            if (dist) {
                float d = lerp(P_DIST_DRIVE, i), mix = lerp(P_DIST_MIX, i);
                float g = 1.0f + d * d * 40.0f, bias = 0.12f * d;
                float comp = 1.0f / (1.0f + d * 1.2f);
                float yl = distToneL.lp(softClip(l * g + bias) - softClip(bias));
                float yr = distToneR.lp(softClip(r * g + bias) - softClip(bias));
                yl = dcL.hp(yl) * comp * 1.6f; yr = dcR.hp(yr) * comp * 1.6f;
                l += (yl - l) * mix; r += (yr - r) * mix;
            }
            if (crush) {
                float bits = clampf(lerp(P_CRUSH_BITS, i), 1, 16), down = clampf(lerp(P_CRUSH_DOWN, i), 1, 64);
                float mix = lerp(P_CRUSH_MIX, i);
                crushPhase += 1.0f;
                if (crushPhase >= down) {
                    crushPhase -= down;
                    float levels = std::exp2(bits - 1.0f);
                    holdL = std::round(l * levels) / levels;
                    holdR = std::round(r * levels) / levels;
                }
                l += (holdL - l) * mix; r += (holdR - r) * mix;
            }
            if (rape) {
                float a = lerp(P_EARRAPE, i);
                float g = dbToGain(a * 42.0f);
                float yl = clampf(rapeBassL.process(l) * g, -1, 1);
                float yr = clampf(rapeBassR.process(r) * g, -1, 1);
                float k = std::min(1.0f, a * 4.0f);
                l += (yl - l) * k; r += (yr - r) * k;
            }

            if (chorusOn) {
                float mix = lerp(P_CHORUS_MIX, i), depth = clampf(v[P_CHORUS_DEPTH], 0, 1);
                chorusL.write(l); chorusR.write(r);
                float base = 0.016f * float(fs), dep = (0.0015f + depth * 0.007f) * float(fs);
                float wl = 0, wr = 0;
                for (int k = 0; k < 3; ++k) {
                    double ph = k / 3.0;
                    wl += chorusL.readFrac(base + dep * 0.5f * (1 + chorusLfo.valueAt(ph)));
                    wr += chorusR.readFrac(base + dep * 0.5f * (1 + chorusLfo.valueAt(ph + 0.25)));
                }
                chorusLfo.next();
                wl *= 0.3333f; wr *= 0.3333f;
                l = l * (1 - 0.35f * mix) + wl * mix * 0.85f;
                r = r * (1 - 0.35f * mix) + wr * mix * 0.85f;
            }
            if (flangOn) {
                float mix = lerp(P_FLANGER_MIX, i), depth = clampf(v[P_FLANGER_DEPTH], 0, 1);
                float fb = clampf(v[P_FLANGER_FEEDBACK], -0.95f, 0.95f);
                float lfoL = 0.5f * (1 + flangLfo.valueAt(0)), lfoR = 0.5f * (1 + flangLfo.valueAt(0.25));
                flangLfo.next();
                float base = 0.0004f * float(fs), span = (0.0008f + depth * 0.0055f) * float(fs);
                float yl = flangL.readFrac(std::max(2.0f, base + span * lfoL));
                float yr = flangR.readFrac(std::max(2.0f, base + span * lfoR));
                flangL.write(softClip(l + yl * fb)); flangR.write(softClip(r + yr * fb));
                l = (l + yl * mix) / (1 + 0.5f * mix);
                r = (r + yr * mix) / (1 + 0.5f * mix);
            }
            if (phaserOn) {
                float mix = lerp(P_PHASER_MIX, i), fb = clampf(v[P_PHASER_FEEDBACK], 0, 0.9f);
                float xl = l + phFbL * fb, xr = r + phFbR * fb;
                for (int s = 0; s < 6; ++s) {
                    float yl = phA * xl + phzL[s]; phzL[s] = xl - phA * yl; xl = yl;
                    float yr = phA * xr + phzR[s]; phzR[s] = xr - phA * yr; xr = yr;
                }
                phFbL = softClip(xl); phFbR = softClip(xr);
                l = (l + xl * mix) / (1 + mix * 0.6f);
                r = (r + xr * mix) / (1 + mix * 0.6f);
            }
            if (trem) {
                float depth = lerp(P_TREMOLO_DEPTH, i);
                float g = 1 - depth * 0.5f * (1 - tremLfo.next());
                l *= g; r *= g;
            }
            if (lofiOn) {
                float a = lerp(P_LOFI, i);
                wowL.write(l); wowR.write(r);
                float d = 0.009f * float(fs) + a * (0.0022f * float(fs) * wowLfo.next() + 0.00028f * float(fs) * flutterLfo.next());
                float yl = wowL.readFrac(d), yr = wowR.readFrac(d);
                yl = lofiLpL.process(lofiHpL.process(yl)); yr = lofiLpR.process(lofiHpR.process(yr));
                float m = (yl + yr) * 0.5f;
                yl = m + (yl - m) * (1 - 0.35f * a); yr = m + (yr - m) * (1 - 0.35f * a);
                // dust and hiss
                float nz = noise.next();
                if (std::fabs(nz) > 1.0f - 0.0006f * a) crackle += nz * 0.6f * a;
                crackle *= 0.86f;
                float dust = crackleLp.lp(crackle) + hissLp.lp(noise.next()) * 0.012f * a;
                yl = softClip((yl + dust) * (1 + 0.6f * a)) / (1 + 0.3f * a);
                yr = softClip((yr + dust) * (1 + 0.6f * a)) / (1 + 0.3f * a);
                float k = std::min(1.0f, a * 6.0f);
                l += (yl - l) * k; r += (yr - r) * k;
            }
            if (echoOn) {
                float mix = lerp(P_ECHO_MIX, i), fb = clampf(v[P_ECHO_FEEDBACK], 0, 0.95f);
                echoTime += (echoTarget - echoTime) * 0.0004f;
                float yl = echoL.readFrac(echoTime), yr = echoR.readFrac(echoTime);
                float inL = l * mix, inR = r * mix;
                if (v[P_ECHO_PINGPONG] > 0.5f) {
                    echoL.write(echoLowL.hp(echoToneL.lp(softClip((inL + inR) * 0.5f + yr * fb))));
                    echoR.write(echoLowR.hp(echoToneR.lp(softClip(yl * fb))));
                } else {
                    echoL.write(echoLowL.hp(echoToneL.lp(softClip(inL + yl * fb))));
                    echoR.write(echoLowR.hp(echoToneR.lp(softClip(inR + yr * fb))));
                }
                echoEnergy = echoEnergy * 0.9999f + yl * yl + yr * yr;
                l = l * (1 - 0.2f * mix) + yl * 0.9f;
                r = r * (1 - 0.2f * mix) + yr * 0.9f;
            }
            if (reverbOn) {
                float mix = lerp(P_REVERB_MIX, i);
                float wl, wr;
                reverb.process(l * mix, r * mix, wl, wr);
                float dry = 1 - 0.45f * mix;
                l = l * dry + wl * 1.25f;
                r = r * dry + wr * 1.25f;
            }
            if (widthOn) {
                float w = clampf(lerp(P_WIDTH, i), 0, 2);
                float mid = (l + r) * 0.5f, side = (l - r) * 0.5f * w;
                l = mid + side; r = mid - side;
            }
            if (orbitOn) {
                // 8D: the mix circles the head; the far ear hears it later and darker
                float pan = orbitLfo.next();
                double ang = (pan + 1) * kPi * 0.25;
                float gl = float(std::cos(ang) * 1.41421356), gr = float(std::sin(ang) * 1.41421356);
                float m = (l + r) * 0.5f;
                earL.write(m); earR.write(m);
                float itd = 0.00062f * float(fs);
                float yl = earL.readFrac(2.0f + std::max(0.0f, pan) * itd);
                float yr = earR.readFrac(2.0f + std::max(0.0f, -pan) * itd);
                shadowL.setCutoff(fs, 20000.0 - std::max(0.0f, pan) * 15500.0);
                shadowR.setCutoff(fs, 20000.0 - std::max(0.0f, -pan) * 15500.0);
                yl = shadowL.lp(yl) * gl; yr = shadowR.lp(yr) * gr;
                // keep a little of the original stereo so it doesn't collapse
                l = yl * 0.85f + l * 0.15f; r = yr * 0.85f + r * 0.15f;
            }
            if (bypass > 1e-4f) {
                float b = lerp(P_BYPASS, i);
                l += (dryL - l) * b; r += (dryR - r) * b;
            }
        }
        limiter.process(l, r);
        L[i] = l; R[i] = r;
    }
}

} // namespace sonata
