// Hosts the sound engine: decodes a mirrored song, hands its PCM to the AudioWorklet and keeps a
// smooth playhead for the UI.
import { pack, normalize, speedOf } from './fx.js';

const toI16 = (f) => {
    const out = new Int16Array(f.length);
    for (let i = 0; i < f.length; i++) {
        const v = f[i];
        out[i] = v >= 1 ? 32767 : v <= -1 ? -32768 : Math.round(v * 32767);
    }
    return out;
};

export class Player extends EventTarget {
    constructor() {
        super();
        this.ctx = null;
        this.node = null;
        this.song = null;
        this.id = 0;
        this.frames = 0;
        this.sr = 48000;
        this.pos = 0;          // media frames at the last report
        this.posAt = 0;        // performance.now() of the last report
        this.playing = false;
        this.loading = false;
        this.fx = normalize({});
        this.volume = 0.85;
        this.next = null;      // { key, promise } decoded ahead of time
    }

    async init() {
        this.ctx = new AudioContext({ latencyHint: 'playback' });
        this.sr = this.ctx.sampleRate;
        await this.ctx.audioWorklet.addModule('worklet.js');
        const wasm = await WebAssembly.compileStreaming(fetch('engine.wasm'));
        this.node = new AudioWorkletNode(this.ctx, 'sonata-engine', { numberOfInputs: 0, numberOfOutputs: 1, outputChannelCount: [2] });
        this.gain = this.ctx.createGain();
        this.gain.gain.value = this.curve(this.volume);
        this.analyser = this.ctx.createAnalyser();
        this.analyser.fftSize = 2048;
        this.analyser.smoothingTimeConstant = 0;
        this.node.connect(this.analyser);
        this.node.connect(this.gain).connect(this.ctx.destination);
        const ready = new Promise((resolve, reject) => {
            this.node.port.onmessage = (e) => {
                const m = e.data;
                if (m.type === 'ready') resolve();
                else if (m.type === 'error') reject(new Error(m.message));
                else this.message(m);
            };
        });
        this.node.port.postMessage({ type: 'params', params: pack(this.fx) });
        this.node.port.postMessage({ type: 'init', module: wasm });
        await ready;
    }

    message(m) {
        if (m.id !== this.id) return;
        if (m.type === 'pos') {
            this.pos = m.frame;
            this.posAt = performance.now();
            if (this.playing !== m.playing) {
                this.playing = m.playing;
                this.emit('state');
            }
        } else if (m.type === 'ended') {
            this.playing = false;
            this.emit('ended');
        }
    }

    emit(type, detail) { this.dispatchEvent(new CustomEvent(type, { detail })); }

    curve(v) { return v * v; }

    setVolume(v) {
        this.volume = Math.min(1, Math.max(0, v));
        if (this.gain) this.gain.gain.setTargetAtTime(this.curve(this.volume), this.ctx.currentTime, 0.02);
    }

    setFx(fx) {
        this.fx = normalize(fx);
        if (this.node) this.node.port.postMessage({ type: 'params', params: pack(this.fx) });
    }

    async decode(key) {
        const res = await fetch('media/song/' + encodeURIComponent(key));
        if (!res.ok) {
            const why = res.status === 503 ? 'not downloaded yet and the phone is offline' : (await res.text()) || 'HTTP ' + res.status;
            throw new Error(why);
        }
        const buf = await this.ctx.decodeAudioData(await res.arrayBuffer());
        const l = toI16(buf.getChannelData(0));
        const r = buf.numberOfChannels > 1 ? toI16(buf.getChannelData(1)) : null;
        return { key, l, r, frames: buf.length };
    }

    /** decodes the next song in the background so the change is instant */
    preload(song) {
        if (!song || (this.next && this.next.key === song.key)) return;
        if (song.durationMs > 15 * 60 * 1000) return; // long mixes: decode when needed
        const promise = this.decode(song.key).catch(() => null);
        this.next = { key: song.key, promise };
    }

    async load(song, { play = true, at = 0 } = {}) {
        const id = ++this.id;
        this.song = song;
        this.loading = true;
        this.playing = false;
        this.pos = Math.round(at * this.sr);
        this.posAt = performance.now();
        this.frames = Math.round((song.durationMs / 1000) * this.sr);
        this.emit('load');
        let pcm = null;
        try {
            if (this.next && this.next.key === song.key) {
                pcm = await this.next.promise;
                this.next = null;
            }
            if (!pcm) pcm = await this.decode(song.key);
        } catch (e) {
            if (id === this.id) {
                this.loading = false;
                this.emit('error', e);
            }
            return false;
        }
        if (id !== this.id) return false;
        this.frames = pcm.frames;
        this.loading = false;
        if (play && this.ctx.state !== 'running') await this.ctx.resume();
        const transfer = [pcm.l.buffer];
        if (pcm.r) transfer.push(pcm.r.buffer);
        this.node.port.postMessage({ type: 'load', id, l: pcm.l.buffer, r: pcm.r ? pcm.r.buffer : null, at: this.pos, play, i16: true }, transfer);
        this.playing = play;
        this.emit('state');
        return true;
    }

    async play() {
        if (!this.song) return;
        if (this.ctx.state !== 'running') await this.ctx.resume();
        this.node.port.postMessage({ type: 'play' });
        this.playing = true;
        this.posAt = performance.now();
        this.emit('state');
    }

    pause() {
        this.node.port.postMessage({ type: 'pause' });
        this.playing = false;
        this.emit('state');
    }

    seek(sec) {
        const f = Math.max(0, Math.min(this.frames, Math.round(sec * this.sr)));
        this.pos = f;
        this.posAt = performance.now();
        this.node.port.postMessage({ type: 'seek', frame: f });
        this.emit('seek');
    }

    /** media position in seconds, smoothed between the worklet's reports */
    get position() {
        let f = this.pos;
        if (this.playing && !this.loading) {
            const ahead = Math.min(0.08, (performance.now() - this.posAt) / 1000) * speedOf(this.fx);
            f += ahead * this.sr;
        }
        return Math.max(0, Math.min(this.frames, f)) / this.sr;
    }

    get duration() { return this.frames / this.sr; }
}
