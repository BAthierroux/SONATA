// The accent drift and the pulse — the same maths as the phone (Accent.kt + LiveDriver), so the red
// on the desktop moves with the one on the phone. Only the accent ever changes colour.

const BASE_HUE = 26.5;

function toLinear(l, c, hDeg) {
    const h = (hDeg * Math.PI) / 180;
    const a = c * Math.cos(h), b = c * Math.sin(h);
    const l1 = l + 0.3963377774 * a + 0.2158037573 * b;
    const m1 = l - 0.1055613458 * a - 0.0638541728 * b;
    const s1 = l - 0.0894841775 * a - 1.291485548 * b;
    const l3 = l1 ** 3, m3 = m1 ** 3, s3 = s1 ** 3;
    return [
        4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
        -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
        -0.0041960863 * l3 - 0.7034186147 * m3 + 1.707614701 * s3,
    ];
}
const inGamut = (rgb) => rgb.every((v) => v >= -0.0005 && v <= 1.0005);
const gamma = (x) => {
    const v = Math.min(1, Math.max(0, x));
    const s = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
    return Math.min(255, Math.max(0, Math.round(s * 255)));
};

/** OKLCH -> [r,g,b], reducing chroma until it fits sRGB (as on the phone) */
export function oklch(l, c, h) {
    let rgb = toLinear(l, c, h);
    if (!inGamut(rgb)) {
        let lo = 0, hi = c;
        for (let i = 0; i < 20; i++) {
            const mid = (lo + hi) / 2;
            if (inGamut(toLinear(l, mid, h))) lo = mid; else hi = mid;
        }
        rgb = toLinear(l, lo, h);
    }
    return rgb.map(gamma);
}

function lut(l, c) {
    const t = new Array(720);
    for (let i = 0; i < 720; i++) t[i] = oklch(l, c, i * 0.5);
    return (hue) => {
        let h = hue % 360; if (h < 0) h += 360;
        const x = h * 2, i = Math.floor(x) % 720, j = (i + 1) % 720, f = x - Math.floor(x);
        const a = t[i], b = t[j];
        return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f];
    };
}
const paperBase = lut(0.6, 0.225);
const paperLit = lut(0.7, 0.2);

export const rgbCss = (c, a = 1) => (a >= 1 ? `rgb(${c[0] | 0},${c[1] | 0},${c[2] | 0})` : `rgba(${c[0] | 0},${c[1] | 0},${c[2] | 0},${a})`);
const mix = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t];

export function hueAt(ms, look) {
    const period = Math.max(10, look.driftPeriod || 900) * 1000;
    const phase = (((ms - (look.hueEpoch || 0)) % period) + period) % period / period;
    switch (look.accentMode) {
        case 'WARM': return BASE_HUE + 36 * Math.sin(phase * 2 * Math.PI);
        case 'FIXED': return look.fixedHue ?? BASE_HUE;
        default: return BASE_HUE + (phase - (0.6 * Math.sin(2 * Math.PI * phase)) / (2 * Math.PI)) * 360;
    }
}

/**
 * Everything that moves with the music, updated once per frame. Read it from animation frames only.
 */
export const live = {
    pulse: 0, kick: 0, level: 0, beat: 0, beatAt: 0,
    hue: BASE_HUE,
    accent: [227, 36, 43], accentBase: [227, 36, 43],
    accentCss: 'rgb(227,36,43)', baseCss: 'rgb(227,36,43)', litCss: 'rgb(255,90,80)',
    wave: new Float32Array(512),
    playing: false,
    look: { accentMode: 'SPECTRUM', driftPeriod: 900, hueEpoch: 0, fixedHue: BASE_HUE, pulse: 0.6 },
};

const listeners = new Set();
export function onFrame(fn) { listeners.add(fn); return () => listeners.delete(fn); }

let analyser = null, freq = null, time = null;
export function attachAnalyser(a) {
    analyser = a;
    freq = new Float32Array(a.frequencyBinCount);
    time = new Float32Array(a.fftSize);
}

// detector state
let last = performance.now();
let bassPeak = 1e-4, levelPeak = 1e-4, floor = 0, prevPunch = 0, env = 0;
let lastBaseUpdate = 0;

function measure(dt, now) {
    if (!analyser || !live.playing) {
        // let everything settle when nothing plays
        env *= Math.exp(-dt / 0.25);
        live.level = env;
        live.kick *= Math.exp(-dt / 0.15);
        live.wave.fill(0);
        return;
    }
    analyser.getFloatFrequencyData(freq);
    analyser.getFloatTimeDomainData(time);
    const binHz = analyser.context.sampleRate / analyser.fftSize;
    const lo = Math.max(1, Math.floor(35 / binHz)), hi = Math.max(lo + 1, Math.ceil(150 / binHz));
    let bass = 0;
    for (let i = lo; i <= hi; i++) bass += Math.pow(10, freq[i] / 10);
    bass = Math.sqrt(bass / (hi - lo + 1));
    let sum = 0;
    for (let i = 0; i < time.length; i++) sum += time[i] * time[i];
    const rms = Math.sqrt(sum / time.length);
    // the waveform for the oscilloscope
    const step = time.length / live.wave.length;
    for (let i = 0; i < live.wave.length; i++) live.wave[i] = time[Math.floor(i * step)];

    // self-normalising: peaks fall slowly so quiet songs still pulse
    bassPeak = Math.max(bass, bassPeak * Math.exp(-dt / 6));
    levelPeak = Math.max(rms, levelPeak * Math.exp(-dt / 6));
    const punch = Math.min(1, bass / (bassPeak + 1e-6));
    const level = Math.min(1, rms / (levelPeak + 1e-6));
    floor += (punch - floor) * (1 - Math.exp(-dt / 0.45));
    const rising = punch - prevPunch;
    prevPunch = punch;
    if (punch > floor * 1.25 + 0.12 && rising > 0.035 && now - live.beatAt > 180) {
        live.kick = 1;
        live.beat++;
        live.beatAt = now;
    } else {
        live.kick *= Math.exp(-dt / 0.15);
    }
    if (level > env) env += (level - env) * 0.8;
    else env *= Math.exp(-dt / 0.16);
    live.level = env;
}

function frame(now) {
    const dt = Math.min(0.1, (now - last) / 1000);
    last = now;
    measure(dt, now);
    const strength = Math.min(1.67, (live.look.pulse ?? 0.6) / 0.6);
    const p = Math.min(1, live.level * 1.35) * strength;
    live.pulse = p;
    const ms = Date.now();
    live.hue = hueAt(ms, live.look);
    const base = paperBase(live.hue);
    live.accentBase = base;
    const litC = paperLit(live.hue);
    const lit = Math.min(1, p * 0.7 + live.kick * 0.5);
    live.accent = mix(base, litC, lit);
    live.accentCss = rgbCss(live.accent);
    if (now - lastBaseUpdate > 500) {
        lastBaseUpdate = now;
        live.baseCss = rgbCss(base);
        live.litCss = rgbCss(litC);
        document.documentElement.style.setProperty('--accent', live.baseCss);
    }
    for (const fn of listeners) {
        try { fn(live, dt, now); } catch (e) { console.error(e); }
    }
    requestAnimationFrame(frame);
}

export function startLive() {
    live.baseCss = rgbCss(paperBase(hueAt(Date.now(), live.look)));
    document.documentElement.style.setProperty('--accent', live.baseCss);
    requestAnimationFrame(frame);
}
