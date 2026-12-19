// ソN4TA! desktop audio thread: the shared C++ sound engine (engine.wasm) inside an AudioWorklet.
// The decoded song lives here as planar float PCM; the engine is fed from it on demand, exactly the
// way the phone feeds it from ExoPlayer, so speed / pitch / reverb / effects sound the same.

class EngineCore {
    constructor(module) {
        const self = this;
        const imports = {
            env: { emscripten_notify_memory_growth() { self.buf = null; } },
            wasi_snapshot_preview1: {
                fd_close: () => 0,
                fd_seek: () => 0,
                // nothing is printed, but answer honestly so a stray write can never spin
                fd_write(fd, iovs, n, written) {
                    const v = new DataView(self.x.memory.buffer);
                    let total = 0;
                    for (let i = 0; i < n; i++) total += v.getUint32(iovs + i * 8 + 4, true);
                    v.setUint32(written, total, true);
                    return 0;
                },
            },
        };
        this.x = new WebAssembly.Instance(module, imports).exports;
        if (this.x._initialize) this.x._initialize();
        this.h = this.x.sn_create();
        this.chunk = this.x.sn_chunk();
        this.count = this.x.sn_param_count();
        this.buf = null;
        this.views();
    }

    views() {
        const b = this.x.memory.buffer;
        if (b === this.buf) return;
        this.buf = b;
        const x = this.x, h = this.h, c = this.chunk;
        this.p = new Float32Array(b, x.sn_params(h), this.count);
        this.inL = new Float32Array(b, x.sn_in_l(h), c);
        this.inR = new Float32Array(b, x.sn_in_r(h), c);
        this.outL = new Float32Array(b, x.sn_out_l(h), c);
        this.outR = new Float32Array(b, x.sn_out_r(h), c);
    }

    configure(fs) { this.x.sn_configure(this.h, fs); }
    setParams(arr) { this.views(); this.p.set(arr.subarray ? arr.subarray(0, this.count) : arr.slice(0, this.count)); this.x.sn_apply(this.h); }
    reset() { this.x.sn_reset(this.h); }
    end() { this.x.sn_end(this.h); }
    available() { return this.x.sn_available(this.h); }
    ended() { return this.x.sn_ended(this.h) !== 0; }
    mediaAt(out) { return this.x.sn_media_at(this.h, out); }

    /** feeds frames [from, from+n) of planar arrays l/r */
    write(l, r, from, n) {
        while (n > 0) {
            const k = Math.min(n, this.chunk);
            this.views();
            if (l instanceof Int16Array) {
                const inL = this.inL, inR = this.inR, s = 1 / 32768;
                for (let i = 0; i < k; i++) { inL[i] = l[from + i] * s; inR[i] = r[from + i] * s; }
            } else {
                this.inL.set(l.subarray(from, from + k));
                this.inR.set(r.subarray(from, from + k));
            }
            this.x.sn_write(this.h, k);
            from += k; n -= k;
        }
    }

    /** reads up to n frames into l/r at offset `at`; returns frames read */
    read(l, r, at, n) {
        const got = this.x.sn_read(this.h, Math.min(n, this.chunk));
        this.views();
        if (got > 0) {
            l.set(this.outL.subarray(0, got), at);
            r.set(this.outR.subarray(0, got), at);
        }
        return got;
    }
}

const FEED = 1024;
const FADE_SEC = 0.012;

class SonataProcessor extends AudioWorkletProcessor {
    constructor() {
        super();
        this.core = null;
        this.l = null; this.r = null; this.len = 0; this.id = 0;
        this.src = 0; this.seekBase = 0; this.out = 0;
        this.fedEnd = false; this.endSent = false;
        this.playing = false;
        this.g = 0; this.gt = 0; this.step = 1 / (FADE_SEC * sampleRate);
        this.pending = null; // 'pause' | {seek}
        this.tick = 0;
        this.params = null;
        this.port.onmessage = (e) => this.message(e.data);
    }

    message(m) {
        switch (m.type) {
            case 'init':
                try {
                    this.core = new EngineCore(m.module);
                    this.core.configure(sampleRate);
                    if (this.params) this.core.setParams(this.params);
                    this.port.postMessage({ type: 'ready' });
                } catch (err) {
                    this.port.postMessage({ type: 'error', message: String(err && err.message || err) });
                }
                break;
            case 'params':
                this.params = m.params;
                if (this.core) this.core.setParams(m.params);
                break;
            case 'load':
                {
                    const T = m.i16 ? Int16Array : Float32Array;
                    this.l = new T(m.l);
                    this.r = m.r ? new T(m.r) : this.l;
                }
                this.len = this.l.length;
                this.id = m.id;
                this.seekNow(m.at || 0);
                this.playing = !!m.play;
                this.g = 0; this.gt = this.playing ? 1 : 0;
                this.pending = null;
                this.report(true);
                break;
            case 'unload':
                this.l = this.r = null; this.len = 0; this.playing = false;
                break;
            case 'play':
                if (!this.l) break;
                if (this.endSent) this.seekNow(0);
                this.playing = true; this.gt = 1;
                if (this.pending === 'pause') this.pending = null;
                break;
            case 'pause':
                if (this.playing) { this.gt = 0; this.pending = 'pause'; }
                break;
            case 'seek': {
                const f = Math.max(0, Math.min(this.len, Math.round(m.frame)));
                if (this.playing && this.g > 0) { this.gt = 0; this.pending = { seek: f }; }
                else { this.seekNow(f); this.report(true); }
                break;
            }
        }
    }

    seekNow(frame) {
        if (this.core) this.core.reset();
        this.src = Math.max(0, Math.min(this.len, frame | 0));
        this.seekBase = this.src;
        this.out = 0;
        this.fedEnd = false;
        this.endSent = false;
    }

    position() {
        return this.core ? this.seekBase + this.core.mediaAt(this.out) : this.seekBase;
    }

    report(now) {
        if (!now && (this.tick += 128) < sampleRate * 0.03) return;
        this.tick = 0;
        this.port.postMessage({ type: 'pos', id: this.id, frame: this.position(), playing: this.playing });
    }

    process(inputs, outputs) {
        const o = outputs[0];
        const L = o[0], R = o[1] || o[0];
        const n = L.length;
        if (!this.core || !this.l || !this.playing) {
            L.fill(0); if (R !== L) R.fill(0);
            return true;
        }
        const core = this.core;
        let guard = 0;
        while (core.available() < n && !this.fedEnd && guard++ < 96) {
            const k = Math.min(FEED, this.len - this.src);
            if (k <= 0) { core.end(); this.fedEnd = true; break; }
            core.write(this.l, this.r, this.src, k);
            this.src += k;
        }
        const got = core.read(L, R, 0, n);
        if (got < n) { L.fill(0, got); if (R !== L) R.fill(0, got); }
        this.out += got;

        // click-free pause / seek: a short gain ramp
        if (this.g !== 1 || this.gt !== 1) {
            let g = this.g;
            for (let i = 0; i < n; i++) {
                g += g < this.gt ? Math.min(this.step, this.gt - g) : -Math.min(this.step, g - this.gt);
                L[i] *= g; if (R !== L) R[i] *= g;
            }
            this.g = g;
            if (g <= 0 && this.gt === 0 && this.pending) {
                const p = this.pending;
                this.pending = null;
                if (p === 'pause') this.playing = false;
                else { this.seekNow(p.seek); this.gt = 1; }
                this.report(true);
            }
        }

        if (got < n && this.fedEnd && core.ended() && !this.endSent) {
            this.endSent = true;
            this.playing = false;
            this.report(true);
            this.port.postMessage({ type: 'ended', id: this.id });
            return true;
        }
        this.report(false);
        return true;
    }
}

registerProcessor('sonata-engine', SonataProcessor);
globalThis.SonataEngineCore = EngineCore;
