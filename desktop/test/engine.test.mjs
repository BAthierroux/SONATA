// Runs the WebAssembly sound engine outside the browser: node test/engine.test.mjs
import fs from 'node:fs';
import vm from 'node:vm';
import { pack, DEFAULT_FX, COUNT } from '../src/fx.js';

const here = new URL('.', import.meta.url);
const ctx = {
    sampleRate: 48000,
    AudioWorkletProcessor: class { constructor() { this.port = { postMessage() {}, onmessage: null }; } },
    registerProcessor() {},
    WebAssembly, Float32Array, DataView, Math,
};
ctx.globalThis = ctx;
vm.runInNewContext(fs.readFileSync(new URL('../src/worklet.js', here), 'utf8'), ctx);
const module = new WebAssembly.Module(fs.readFileSync(new URL('../src/engine.wasm', here)));

let fails = 0;
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails++; };

function run(fx, seconds = 4) {
    const core = new ctx.SonataEngineCore(module);
    core.configure(48000);
    core.setParams(pack(fx));
    const n = seconds * 48000;
    const l = new Float32Array(n), r = new Float32Array(n);
    for (let i = 0; i < n; i++) {
        const t = i / 48000;
        const kick = (i % 24000) < 2400 ? Math.sin(2 * Math.PI * 55 * t) * (1 - (i % 24000) / 2400) : 0;
        l[i] = 0.3 * Math.sin(2 * Math.PI * 440 * t) + 0.4 * kick;
        r[i] = 0.3 * Math.sin(2 * Math.PI * 660 * t) + 0.4 * kick;
    }
    const outL = [], outR = [];
    const bl = new Float32Array(128), br = new Float32Array(128);
    let src = 0, fedEnd = false, total = 0, media = [];
    for (let guard = 0; guard < 1e6; guard++) {
        while (core.available() < 128 && !fedEnd) {
            const k = Math.min(1024, n - src);
            if (k <= 0) { core.end(); fedEnd = true; break; }
            core.write(l, r, src, k); src += k;
        }
        const got = core.read(bl, br, 0, 128);
        for (let i = 0; i < got; i++) { outL.push(bl[i]); outR.push(br[i]); }
        total += got;
        media.push(core.mediaAt(total));
        if (got < 128 && fedEnd && core.ended()) break;
    }
    return { outL, outR, total, media, n };
}

const finite = (a) => a.every(Number.isFinite);
const peak = (a) => a.reduce((m, v) => Math.max(m, Math.abs(v)), 0);
const rms = (a) => Math.sqrt(a.reduce((s, v) => s + v * v, 0) / Math.max(1, a.length));

check(pack(DEFAULT_FX).length === COUNT, 'param pack has ' + COUNT + ' values');

{
    const t0 = Date.now();
    const o = run({ ...DEFAULT_FX });
    check(Math.abs(o.total - o.n) < 4800, `neutral: ${o.total} frames out for ${o.n} in`);
    check(finite(o.outL) && finite(o.outR), 'neutral: all samples finite');
    check(Math.abs(rms(o.outL) - 0.25) < 0.08, 'neutral: level kept (rms ' + rms(o.outL).toFixed(3) + ')');
    console.log('     ' + (Date.now() - t0) + ' ms for 4 s');
}
{
    const t0 = Date.now();
    const o = run({ ...DEFAULT_FX, tempo: 0.8, reverbMix: 0.35, reverbSize: 0.72, reverbDamp: 0.55, reverbPre: 25, reverbLowCut: 160 });
    const want = o.n / 0.8;
    check(Math.abs(o.total - want) < 0.05 * want, `slowed + reverb: ${o.total} frames, expected about ${Math.round(want)}`);
    check(finite(o.outL) && finite(o.outR), 'slowed + reverb: finite');
    check(peak(o.outL) <= 1.0001 && peak(o.outR) <= 1.0001, 'slowed + reverb: limiter keeps peaks ≤ 0 dBFS (' + peak(o.outL).toFixed(3) + ')');
    const mono = o.media.every((v, i) => i === 0 || v >= o.media[i - 1] - 1e-6);
    check(mono, 'playhead never runs backwards');
    check(Math.abs(o.media[o.media.length - 1] - o.n) < 4800, 'playhead ends at the song end (' + Math.round(o.media[o.media.length - 1]) + ')');
    console.log('     ' + (Date.now() - t0) + ' ms for 4 s of input → ' + (o.total / 48000).toFixed(2) + ' s');
}
{
    const o = run({ ...DEFAULT_FX, pitch: -3, rate: 1.25, crushBits: 6, crushDown: 4, earrape: 0.6, orbit: 0.15, chorusMix: 0.4, echoMix: 0.3, flangerMix: 0.3, phaserMix: 0.3, lofi: 0.5, karaoke: 0.5, distDrive: 0.5 });
    check(finite(o.outL) && finite(o.outR), 'everything at once: finite');
    check(peak(o.outL) <= 1.0001, 'everything at once: peaks contained (' + peak(o.outL).toFixed(3) + ')');
    check(Math.abs(o.total - o.n / 1.25) < 0.05 * o.n, 'rate 1.25: ' + o.total + ' frames');
}
console.log(fails ? fails + ' FAILED' : 'all good');
process.exit(fails ? 1 : 0);
