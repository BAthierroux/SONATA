// ソN4TA! streaming engine: input -> time-stretch / pitch (Signalsmith Stretch) -> vinyl rate
// (windowed-sinc) -> effect rack -> limiter. The same code runs on Android (JNI) and the desktop
// app (WebAssembly), so a build sounds identical on both.
//
// Changes never interrupt the stream: tempo, pitch and rate glide, the stretcher is only engaged
// while it is needed and cross-fades in and out, and media positions are tracked per output frame
// so the player can show where the song really is.
#pragma once

#include "fx.h"
#include "resampler.h"
#include <deque>
#include <memory>
#include <mutex>

namespace sonata {

struct StretchBox;

/// Growing buffer addressed by absolute frame index.
template <typename T>
struct Track {
    std::vector<T> d;
    size_t head = 0;
    int64_t base = 0; // absolute index of d[head]

    int64_t begin() const { return base; }
    int64_t end() const { return base + int64_t(d.size() - head); }
    T *ptr(int64_t i) { return d.data() + head + size_t(i - base); }
    T at(int64_t i) const { return d[head + size_t(i - base)]; }
    void push(T v) { d.push_back(v); }
    void push(const T *x, int n) { d.insert(d.end(), x, x + n); }
    void pushN(T v, int64_t n) { d.insert(d.end(), size_t(std::max<int64_t>(0, n)), v); }
    void dropBefore(int64_t i) {
        if (i <= base) return;
        int64_t n = std::min<int64_t>(i - base, end() - base);
        head += size_t(n);
        base += n;
        if (head > 16384 && head * 2 > d.size()) {
            d.erase(d.begin(), d.begin() + std::ptrdiff_t(head));
            head = 0;
        }
    }
    void clear(int64_t newBase) { d.clear(); head = 0; base = newBase; }
};

class Engine {
public:
    Engine();
    ~Engine();

    void configure(double sampleRate);
    /// P_COUNT values (see params.h). Safe to call from any thread.
    void setParams(const float *p);
    /// let echoes and reverb ring out after the end of the stream (exports)
    void setRenderTail(bool on) { renderTail = on; }
    /// drop everything (seek / new stream); parameters jump straight to their targets
    void reset();

    /// planar stereo input
    void write(const float *l, const float *r, int frames);
    void endOfStream();

    int available() const { return int(outL.size() - outRead); }
    /// planar stereo output; returns frames copied
    int read(float *l, float *r, int maxFrames);
    bool ended() const;

    /// input frames consumed for `outputFrames` of output since the last reset (for the playhead)
    double mediaFramesAt(double outputFrames) const;
    /// speed the user asked for (tempo x rate), 1 when bypassed
    double targetSpeed() const { return tempoT * rateT; }
    double sampleRate() const { return fs; }

private:
    enum State { DRY, TO_WET, WET, TO_DRY };
    static constexpr int S = 256;     // stage block size
    static constexpr int PAD = 48;    // sinc history padding

    void pump();
    void pullParams();
    bool produceB();
    int produceC(float *l, float *r, double *m, int maxFrames);
    void prime(int64_t at, double tempo);
    void padInput(int64_t upTo);
    int seekLen(double tempo) const;
    void finishB();
    void appendOut(const float *l, const float *r, int n, double media0, double media1);
    void updateStretchPitch();
    double nextWetMedia() const { return ring[ringHead]; }
    void ringPush(double v) {
        ring[(ringHead + ringCount) & ringMask] = v;
        ++ringCount;
    }
    double ringPop() {
        double v = ring[ringHead];
        ringHead = (ringHead + 1) & ringMask;
        --ringCount;
        return v;
    }

    double fs = 44100;
    std::unique_ptr<StretchBox> st;
    int inLat = 0, outLat = 0;
    FxChain fx;
    SincBank sinc;

    // parameters
    std::mutex paramMutex;
    float staged[P_COUNT];
    bool stagedDirty = false;
    float p[P_COUNT];
    double tempoT = 1, pitchT = 0, rateT = 1;
    double tempoS = 1, pitchS = 0, rateS = 1;
    bool keepVoice = false;
    double glideB = 1, glideRate = 1;
    double appliedTranspose = -1;
    int appliedKeep = -1;

    // input
    Track<float> inL, inR;
    int64_t inEndReal = 0;
    bool eos = false;

    // stage B: dry or stretched (with cross-fades)
    State state = DRY;
    bool primePending = false;
    int64_t dryPos = 0, feedPos = 0;
    double tempoAcc = 0;
    std::vector<double> ring;
    size_t ringHead = 0, ringCount = 0, ringMask = 0;
    int fadeLen = 1, fadePos = 0;
    bool bDone = false, bPadded = false;
    int64_t bEnd = 0;
    Track<float> bL, bR;
    Track<double> bM;
    std::vector<float> wl, wr;

    // stage C: rate
    double x = 0;
    int rateKey = -1;
    const SincTable *tab = nullptr;
    bool cDone = false;

    // stage D: effects + output
    std::vector<float> outL, outR;
    size_t outRead = 0;
    std::deque<std::pair<int64_t, double>> marks; // fx-input frame -> media frame
    std::pair<int64_t, double> markEnd{0, 0};
    int64_t fxFrames = 0, tailFrames = 0;
    bool renderTail = false, dDone = false;
};

} // namespace sonata
