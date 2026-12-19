// C API over the shared sound engine for the desktop app (compiled to WebAssembly, driven from an
// AudioWorklet). One engine per handle; audio moves through fixed scratch buffers so the JS side
// never has to allocate on the audio thread.
#include <cstdlib>
#include <new>
#include "engine.h"
#include "sonata/params.h"

namespace {
constexpr int CHUNK = 8192;

struct Box {
    sonata::Engine engine;
    float params[sonata::P_COUNT];
    float inL[CHUNK], inR[CHUNK], outL[CHUNK], outR[CHUNK];
};
} // namespace

#define API extern "C" __attribute__((used, visibility("default")))

API Box *sn_create() {
    Box *b = new (std::nothrow) Box();
    if (!b) return nullptr;
    for (int i = 0; i < sonata::P_COUNT; ++i) b->params[i] = sonata::paramDefault(i);
    return b;
}
API void sn_destroy(Box *b) { delete b; }
API int sn_chunk() { return CHUNK; }
API int sn_param_count() { return sonata::P_COUNT; }

API void sn_configure(Box *b, double sampleRate) { b->engine.configure(sampleRate); b->engine.setParams(b->params); }
API float *sn_params(Box *b) { return b->params; }
API void sn_apply(Box *b) { b->engine.setParams(b->params); }
API void sn_reset(Box *b) { b->engine.reset(); }

API float *sn_in_l(Box *b) { return b->inL; }
API float *sn_in_r(Box *b) { return b->inR; }
API float *sn_out_l(Box *b) { return b->outL; }
API float *sn_out_r(Box *b) { return b->outR; }

/// feeds `frames` (<= CHUNK) from the input scratch buffers
API void sn_write(Box *b, int frames) { b->engine.write(b->inL, b->inR, frames); }
API void sn_end(Box *b) { b->engine.endOfStream(); }
API int sn_available(Box *b) { return b->engine.available(); }
/// copies up to `maxFrames` (<= CHUNK) into the output scratch buffers
API int sn_read(Box *b, int maxFrames) { return b->engine.read(b->outL, b->outR, maxFrames); }
API int sn_ended(Box *b) { return b->engine.ended() ? 1 : 0; }
API double sn_media_at(Box *b, double outputFrames) { return b->engine.mediaFramesAt(outputFrames); }
API double sn_speed(Box *b) { return b->engine.targetSpeed(); }
