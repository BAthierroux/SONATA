// JNI bridge between the Kotlin NativeFxProcessor (an ExoPlayer AudioProcessor) and the C++ engine.
#include <jni.h>
#include <cstdint>
#include <cstring>
#include <vector>
#include "engine.h"

namespace {

struct Native {
    sonata::Engine engine;
    int channels = 2;
    bool isFloat = false;
    std::vector<float> l, r;
};

inline Native *N(jlong h) { return reinterpret_cast<Native *>(h); }

void deinterleave(Native &n, const uint8_t *src, int frames) {
    n.l.resize(size_t(frames));
    n.r.resize(size_t(frames));
    const int ch = n.channels;
    if (n.isFloat) {
        const float *s = reinterpret_cast<const float *>(src);
        if (ch == 1) {
            for (int i = 0; i < frames; ++i) n.l[i] = n.r[i] = s[i];
        } else if (ch == 2) {
            for (int i = 0; i < frames; ++i) { n.l[i] = s[2 * i]; n.r[i] = s[2 * i + 1]; }
        } else {
            for (int i = 0; i < frames; ++i) {
                const float *f = s + size_t(i) * ch;
                float c = 0.7071f * f[2], l = f[0] + c, r = f[1] + c;
                for (int k = 4; k < ch; ++k) ((k & 1) ? r : l) += 0.7071f * f[k]; // surrounds, LFE dropped
                n.l[i] = l * 0.6f; n.r[i] = r * 0.6f;
            }
        }
    } else {
        const int16_t *s = reinterpret_cast<const int16_t *>(src);
        const float k = 1.0f / 32768.0f;
        if (ch == 1) {
            for (int i = 0; i < frames; ++i) n.l[i] = n.r[i] = s[i] * k;
        } else if (ch == 2) {
            for (int i = 0; i < frames; ++i) { n.l[i] = s[2 * i] * k; n.r[i] = s[2 * i + 1] * k; }
        } else {
            for (int i = 0; i < frames; ++i) {
                const int16_t *f = s + size_t(i) * ch;
                float c = 0.7071f * f[2], l = f[0] + c, r = f[1] + c;
                for (int j = 4; j < ch; ++j) ((j & 1) ? r : l) += 0.7071f * f[j];
                n.l[i] = l * k * 0.6f; n.r[i] = r * k * 0.6f;
            }
        }
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nCreate(JNIEnv *, jclass) {
    return reinterpret_cast<jlong>(new Native());
}

JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nDestroy(JNIEnv *, jclass, jlong h) {
    delete N(h);
}

JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nConfigure(JNIEnv *, jclass, jlong h, jint sampleRate,
                                                                          jint channels, jboolean isFloat) {
    Native &n = *N(h);
    n.channels = channels;
    n.isFloat = isFloat;
    n.engine.configure(double(sampleRate));
}

JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nSetParams(JNIEnv *env, jclass, jlong h, jfloatArray arr) {
    jsize len = env->GetArrayLength(arr);
    if (len < sonata::P_COUNT) return;
    float p[sonata::P_COUNT];
    env->GetFloatArrayRegion(arr, 0, sonata::P_COUNT, p);
    N(h)->engine.setParams(p);
}

JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nSetRenderTail(JNIEnv *, jclass, jlong h, jboolean on) {
    N(h)->engine.setRenderTail(on);
}

JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nReset(JNIEnv *, jclass, jlong h) {
    N(h)->engine.reset();
}

/** Consumes `bytes` of interleaved PCM starting at `offset` of a direct buffer. */
JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nWrite(JNIEnv *env, jclass, jlong h, jobject buf, jint offset,
                                                                      jint bytes) {
    Native &n = *N(h);
    auto *base = static_cast<uint8_t *>(env->GetDirectBufferAddress(buf));
    if (!base) return;
    const int frameBytes = n.channels * (n.isFloat ? 4 : 2);
    const int frames = bytes / frameBytes;
    if (frames <= 0) return;
    deinterleave(n, base + offset, frames);
    n.engine.write(n.l.data(), n.r.data(), frames);
}

JNIEXPORT void JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nEndOfStream(JNIEnv *, jclass, jlong h) {
    N(h)->engine.endOfStream();
}

JNIEXPORT jint JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nAvailable(JNIEnv *, jclass, jlong h) {
    return N(h)->engine.available();
}

/** Writes up to maxFrames of interleaved stereo (same sample format as the input) at `offset`. */
JNIEXPORT jint JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nRead(JNIEnv *env, jclass, jlong h, jobject buf, jint offset,
                                                                     jint maxFrames) {
    Native &n = *N(h);
    auto *base = static_cast<uint8_t *>(env->GetDirectBufferAddress(buf));
    if (!base) return 0;
    int frames = std::min(maxFrames, n.engine.available());
    if (frames <= 0) return 0;
    n.l.resize(size_t(frames));
    n.r.resize(size_t(frames));
    frames = n.engine.read(n.l.data(), n.r.data(), frames);
    if (n.isFloat) {
        float *d = reinterpret_cast<float *>(base + offset);
        for (int i = 0; i < frames; ++i) { d[2 * i] = n.l[i]; d[2 * i + 1] = n.r[i]; }
    } else {
        int16_t *d = reinterpret_cast<int16_t *>(base + offset);
        for (int i = 0; i < frames; ++i) {
            float a = n.l[i] * 32768.0f, b = n.r[i] * 32768.0f;
            a = a > 32767.0f ? 32767.0f : (a < -32768.0f ? -32768.0f : a);
            b = b > 32767.0f ? 32767.0f : (b < -32768.0f ? -32768.0f : b);
            d[2 * i] = int16_t(a < 0 ? a - 0.5f : a + 0.5f);
            d[2 * i + 1] = int16_t(b < 0 ? b - 0.5f : b + 0.5f);
        }
    }
    return frames;
}

JNIEXPORT jboolean JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nEnded(JNIEnv *, jclass, jlong h) {
    return N(h)->engine.ended();
}

JNIEXPORT jdouble JNICALL Java_app_sonata_n4ta_audio_NativeEngine_nMediaFramesAt(JNIEnv *, jclass, jlong h, jdouble frames) {
    return N(h)->engine.mediaFramesAt(frames);
}

} // extern "C"
