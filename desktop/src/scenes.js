// Poster backdrops behind the content, one per kind of page — drawn on a canvas, static parts cached,
// the moving parts (beat rings, scan lasers, the oscilloscope) redrawn every frame.
import { live, rgbCss } from './live.js';

const PAPER = '#E8E5DF', INK = '#141414';
const INK_RGB = [20, 20, 20];
const BAYER = [
    0, 32, 8, 40, 2, 34, 10, 42, 48, 16, 56, 24, 50, 18, 58, 26, 12, 44, 4, 36, 14, 46, 6, 38, 60, 28, 52, 20, 62, 30, 54, 22,
    3, 35, 11, 43, 1, 33, 9, 41, 51, 19, 59, 27, 49, 17, 57, 25, 15, 47, 7, 39, 13, 45, 5, 37, 63, 31, 55, 23, 61, 29, 53, 21,
].map((v) => (v + 0.5) / 64);

const ink = (a) => rgbCss(INK_RGB, a);
const rand = (seed) => () => { seed = (seed * 16807) % 2147483647; return (seed - 1) / 2147483646; };
const smooth = (a, b, x) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };

function sprite(w, h, draw) {
    const c = new OffscreenCanvas(Math.max(1, Math.ceil(w)), Math.max(1, Math.ceil(h)));
    draw(c.getContext('2d'));
    return c;
}

/** a dithered pixel disc in one colour, with sunset bands cut through its lower half */
function pixelSun(R, cell, color, bands) {
    const size = Math.ceil((R * 2) / cell) * cell;
    return sprite(size, size, (g) => {
        g.fillStyle = color;
        const n = size / cell, c = size / 2;
        for (let j = 0; j < n; j++) {
            const y = j * cell + cell / 2;
            const ny = (y - c) / R; // -1..1
            if (bands && ny > 0.08) {
                // gaps widen towards the bottom, like a sunset
                const k = (ny - 0.08) / 0.92;
                const period = 0.16;
                const ph = ((ny - 0.08) % period) / period;
                if (ph < 0.15 + k * 0.55) continue;
            }
            for (let i = 0; i < n; i++) {
                const x = i * cell + cell / 2;
                const d = Math.hypot(x - c, y - c);
                const v = 1 - smooth(R * 0.58, R, d);
                if (v <= 0) continue;
                if (v >= BAYER[(j % 8) * 8 + (i % 8)]) g.fillRect(i * cell, j * cell, cell - 1, cell - 1);
            }
        }
    });
}

class Scene {
    constructor() { this.cache = null; this.key = ''; }
    static(g, w, h, c) {}
    frame(g, w, h, t, c) {}
    render(g, w, h, t, colors) {
        const key = `${w}x${h}:${Math.round(live.hue / 3)}`;
        if (key !== this.key) {
            this.key = key;
            this.cache = sprite(w, h, (s) => this.static(s, w, h, colors));
        }
        g.drawImage(this.cache, 0, 0);
        this.frame(g, w, h, t, colors);
    }
}

// ------------------------------------------------------------------ SOLAR (library)

class Solar extends Scene {
    static(g, w, h, c) {
        const R = Math.min(w * 0.24, h * 0.44);
        this.R = R; this.cx = w * 0.93; this.cy = -h * 0.04;
        const cell = Math.max(8, Math.round(R / 34));
        this.sunBase = pixelSun(R, cell, c.base, true);
        this.sunLit = pixelSun(R, cell, c.lit, true);
        // dashed orbit
        g.save();
        g.setLineDash([2, 9]);
        g.strokeStyle = ink(0.22);
        g.lineWidth = 1;
        g.beginPath(); g.arc(this.cx, this.cy, R * 1.32, 0, Math.PI * 2); g.stroke();
        g.setLineDash([]);
        g.strokeStyle = ink(0.08);
        g.beginPath(); g.arc(this.cx, this.cy, R * 1.75, 0, Math.PI * 2); g.stroke();
        g.restore();
        // ground: halftone dots growing towards the bottom
        const step = 16;
        for (let y = h * 0.78; y < h + step; y += step) {
            const k = (y - h * 0.78) / (h * 0.22);
            const r = 0.6 + k * 3.2;
            g.fillStyle = ink(0.06 + k * 0.05);
            for (let x = ((y / step) % 2) * step / 2; x < w; x += step) {
                g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.fill();
            }
        }
    }
    frame(g, w, h, t) {
        const R = this.R, s = 1 + live.pulse * 0.02 + live.kick * 0.03;
        const sw = this.sunBase.width * s;
        g.drawImage(this.sunBase, this.cx - sw / 2, this.cy - sw / 2, sw, sw);
        const lit = Math.min(1, live.pulse * 0.7 + live.kick * 0.5);
        if (lit > 0.02) {
            g.globalAlpha = lit;
            g.drawImage(this.sunLit, this.cx - sw / 2, this.cy - sw / 2, sw, sw);
            g.globalAlpha = 1;
        }
        // the beat ring
        if (live.kick > 0.02) {
            const k = live.kick;
            g.strokeStyle = rgbCss(live.accent, k * 0.7);
            g.lineWidth = 2 + k * 3;
            g.beginPath(); g.arc(this.cx, this.cy, R * (1.05 + (1 - k) * 0.45), 0, Math.PI * 2); g.stroke();
        }
        // a satellite on the orbit
        const a = t * 0.00012 + 2.2;
        const ox = this.cx + Math.cos(a) * R * 1.32, oy = this.cy + Math.sin(a) * R * 1.32;
        g.fillStyle = INK;
        g.fillRect(ox - 4, oy - 4, 8, 8);
    }
}

// ------------------------------------------------------------------ SCHEMATIC (lists, albums, artists)

class Schematic extends Scene {
    static(g, w, h) {
        for (let x = 0; x < w; x += 16) { g.fillStyle = ink(x % 80 === 0 ? 0.075 : 0.035); g.fillRect(x, 0, 1, h); }
        for (let y = 0; y < h; y += 16) { g.fillStyle = ink(y % 80 === 0 ? 0.075 : 0.035); g.fillRect(0, y, w, 1); }
        // left ruler
        g.fillStyle = ink(0.4);
        g.font = '9px "JB Mono"';
        for (let y = 0; y < h; y += 16) {
            const major = y % 80 === 0;
            g.fillRect(0, y, major ? 12 : 6, 1);
            if (major && y > 0) { g.fillStyle = ink(0.22); g.fillText(String(y / 16).padStart(2, '0'), 15, y + 3); g.fillStyle = ink(0.4); }
        }
        // crop marks
        const m = 22, L = 14;
        g.fillStyle = ink(0.55);
        for (const [x, y, dx, dy] of [[m, m, 1, 1], [w - m, m, -1, 1], [m, h - m, 1, -1], [w - m, h - m, -1, -1]]) {
            g.fillRect(dx > 0 ? x : x - L, y, L, 1);
            g.fillRect(x, dy > 0 ? y : y - L, 1, L);
        }
        // barcode on the right edge
        const r = rand(7);
        let y = h * 0.45;
        const bx = w - 26;
        while (y < h - 40) {
            const thick = 1 + Math.floor(r() * 4);
            g.fillStyle = ink(0.75);
            g.fillRect(bx, y, 12, thick);
            y += thick + 1 + Math.floor(r() * 4);
        }
        g.save();
        g.translate(bx - 6, h - 46);
        g.rotate(-Math.PI / 2);
        g.font = '9px "JB Mono"';
        g.fillStyle = ink(0.4);
        g.fillText('SN-4TA · 0700 · 26.5', 0, 0);
        g.restore();
        this.bx = bx;
    }
    frame(g, w, h, t) {
        // registration target, filled on the beat
        const x = 64, y = h - 64, r = 26;
        g.strokeStyle = ink(0.7);
        g.lineWidth = 1;
        g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.stroke();
        g.beginPath(); g.arc(x, y, r * 0.55, 0, Math.PI * 2); g.stroke();
        g.fillStyle = ink(0.7);
        g.fillRect(x - r - 10, y, (r + 10) * 2, 1);
        g.fillRect(x, y - r - 10, 1, (r + 10) * 2);
        if (live.kick > 0.02) {
            g.fillStyle = rgbCss(live.accent, live.kick);
            g.beginPath(); g.arc(x, y, r * 0.55 * (0.6 + live.kick * 0.4), 0, Math.PI * 2); g.fill();
        }
        // the scanning laser over the barcode
        const top = h * 0.45, span = h - 40 - top;
        const ly = top + ((Math.sin(t * 0.0011) + 1) / 2) * span;
        g.fillStyle = rgbCss(live.accent, 0.85);
        g.fillRect(this.bx - 14, ly, 34, 2);
        g.fillStyle = rgbCss(live.accent, 0.15);
        g.fillRect(this.bx - 14, ly - 6, 34, 14);
    }
}

// ------------------------------------------------------------------ SIGNAL (FX)

class Signal extends Scene {
    static(g, w, h) {
        // log ruler on the right
        g.fillStyle = ink(0.35);
        g.font = '9px "JB Mono"';
        const x = w - 14;
        for (let dec = 0; dec < 3; dec++) {
            for (let i = 1; i < 10; i++) {
                const v = Math.log10(i * Math.pow(10, dec)) / 3;
                const y = h * 0.92 - v * h * 0.8;
                g.fillRect(x - (i === 1 ? 10 : 5), y, i === 1 ? 10 : 5, 1);
            }
        }
        g.fillRect(x, h * 0.12, 1, h * 0.8);
    }
    frame(g, w, h, t) {
        // halftone wave field, drifting
        const top = h * 0.7, step = 14;
        const ph = t * 0.0006;
        g.fillStyle = ink(0.24);
        for (let y = top; y < h + step; y += step) {
            const k = (y - top) / (h - top);
            for (let x = 0; x < w; x += step) {
                const v = 0.5 + 0.5 * Math.sin(x * 0.012 + ph + Math.sin(y * 0.02 + ph * 0.7) * 1.4);
                const r = (0.4 + v * 3.2) * (0.4 + k * 0.8) * (1 + live.kick * 0.25);
                g.fillRect(x - r, y - r, r * 2, r * 2);
            }
        }
        // the oscilloscope: what you hear, right now
        const wave = live.wave, n = wave.length, mid = h * 0.84, amp = h * 0.07;
        g.strokeStyle = rgbCss(live.accent, 0.55);
        g.lineWidth = 2;
        g.beginPath();
        for (let i = 0; i < n; i++) {
            const x = (i / (n - 1)) * w, y = mid - wave[i] * amp * 2.2;
            if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
        }
        g.stroke();
        g.fillStyle = ink(0.3);
        g.fillRect(0, mid, w, 1);
        // level meter by the ruler
        const lv = Math.min(1, live.level);
        g.fillStyle = rgbCss(live.accent, 0.85);
        g.fillRect(w - 30, h * 0.92 - lv * h * 0.8, 8, lv * h * 0.8);
    }
}

// ------------------------------------------------------------------ THERMAL (phone link)

class Thermal extends Scene {
    static(g, w, h, c) {
        // heat blobs rising from the bottom
        for (const [x, y, r, a] of [[0.2, 0.98, 0.42, 0.55], [0.62, 1.02, 0.5, 0.5], [0.92, 0.9, 0.3, 0.4]]) {
            const grad = g.createRadialGradient(w * x, h * y, 0, w * x, h * y, Math.max(w, h) * r);
            grad.addColorStop(0, c.baseA(a));
            grad.addColorStop(0.6, c.baseA(a * 0.25));
            grad.addColorStop(1, c.baseA(0));
            g.fillStyle = grad;
            g.fillRect(0, 0, w, h);
        }
        for (let y = 0; y < h; y += 4) { g.fillStyle = ink(0.035); g.fillRect(0, y, w, 1); }
        // viewfinder corners
        const m = 28, L = 34;
        g.fillStyle = ink(0.7);
        for (const [x, y, dx, dy] of [[m, m, 1, 1], [w - m, m, -1, 1], [m, h - m, 1, -1], [w - m, h - m, -1, -1]]) {
            g.fillRect(dx > 0 ? x : x - L, y, L, 2);
            g.fillRect(x, dy > 0 ? y : y - L, 2, L);
        }
        g.font = '11px "JB Mono"';
        g.fillStyle = ink(0.55);
        g.fillText('CAM_05 · LINK', m + 10, h - m - 12);
        g.fillText('Δ 47630/TCP', w - m - 110, h - m - 12);
        this.boxes = [
            { x: 0.56, y: 0.5, w: 0.13, h: 0.3, id: '0712', c: 0.94 },
            { x: 0.73, y: 0.42, w: 0.1, h: 0.24, id: '0739', c: 0.88 },
            { x: 0.86, y: 0.56, w: 0.09, h: 0.22, id: '0701', c: 0.81 },
        ];
    }
    frame(g, w, h, t) {
        const k = live.kick;
        g.font = 'bold 10px "JB Mono"';
        this.boxes.forEach((b, i) => {
            const jx = Math.sin(t * 0.0013 + i * 2) * 4, jy = Math.cos(t * 0.0011 + i) * 3;
            const x = b.x * w + jx, y = b.y * h + jy, bw = b.w * w, bh = b.h * h;
            g.strokeStyle = rgbCss(live.accent, 0.4 + 0.5 * k);
            g.lineWidth = 2;
            g.strokeRect(x, y, bw, bh);
            const label = 'PERSON_' + b.id;
            const tw = g.measureText(label).width + 10;
            g.fillStyle = rgbCss(live.accent, 0.45 + 0.45 * k);
            g.fillRect(x - 1, y - 16, tw, 15);
            g.fillStyle = 'rgba(243,240,234,0.9)';
            g.fillText(label, x + 4, y - 5);
            const conf = (b.c + Math.sin(t * 0.004 + i) * 0.02).toFixed(2);
            g.fillStyle = rgbCss(live.accent, 0.65);
            g.fillText(conf, x + bw - 26, y + bh + 13);
        });
        // REC
        if (Math.floor(t / 600) % 2 === 0) {
            g.fillStyle = live.accentCss;
            g.beginPath(); g.arc(w - 98, 52, 5, 0, Math.PI * 2); g.fill();
        }
        g.font = 'bold 11px "JB Mono"';
        g.fillStyle = ink(0.75);
        g.fillText('REC', w - 88, 56);
    }
}

// ------------------------------------------------------------------ STAGE (now playing)

class Stage extends Scene {
    static(g, w, h, c) {
        const top = h * 0.58, step = 14;
        for (let y = top; y < h + step; y += step) {
            const k = (y - top) / (h - top);
            g.fillStyle = ink(0.06 + k * 0.1);
            const r = 0.5 + k * 4;
            for (let x = ((y / step) % 2) * 7; x < w; x += step) {
                g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.fill();
            }
        }
        g.strokeStyle = ink(0.12);
        g.lineWidth = 1;
        g.beginPath(); g.arc(w * 0.78, h * 0.3, Math.min(w, h) * 0.42, 0, Math.PI * 2); g.stroke();
        this.pillW = w * 0.62; this.pillH = w * 0.2;
        const pill = (color) => sprite(this.pillW, this.pillH, (s) => {
            s.fillStyle = color;
            const r = this.pillH / 2;
            s.beginPath();
            s.moveTo(r, 0); s.lineTo(this.pillW - r, 0); s.arc(this.pillW - r, r, r, -Math.PI / 2, Math.PI / 2);
            s.lineTo(r, this.pillH); s.arc(r, r, r, Math.PI / 2, Math.PI * 1.5); s.fill();
            // the AKIRA-style split highlight
            s.fillStyle = 'rgba(243,240,234,0.9)';
            s.fillRect(this.pillW * 0.48, 0, 6, this.pillH);
        });
        this.pillBase = pill(c.base);
        this.pillLit = pill(c.lit);
    }
    frame(g, w, h) {
        g.save();
        g.translate(-w * 0.06, h * 0.98);
        g.rotate((-28 * Math.PI) / 180);
        const s = 1 + live.kick * 0.025;
        g.scale(s, s);
        g.drawImage(this.pillBase, 0, -this.pillH / 2);
        const lit = Math.min(1, live.pulse * 0.7 + live.kick * 0.5);
        if (lit > 0.02) { g.globalAlpha = lit; g.drawImage(this.pillLit, 0, -this.pillH / 2); g.globalAlpha = 1; }
        g.restore();
    }
}

// ------------------------------------------------------------------ REDACTED (favourites)

class Redacted extends Scene {
    static(g, w, h, c) {
        // faint redaction bars
        const r = rand(11);
        for (let y = h * 0.5; y < h - 30; y += 22) {
            let x = 40 + r() * 80;
            while (x < w - 80) {
                const len = 40 + r() * 180;
                g.fillStyle = ink(r() < 0.3 ? 0.07 : 0.035);
                g.fillRect(x, y, Math.min(len, w - 80 - x), 12);
                x += len + 14 + r() * 30;
            }
        }
        // the torn accent strip, top right
        const tear = new Path2D();
        const x0 = w * 0.58;
        tear.moveTo(x0, 0);
        tear.lineTo(w, 0);
        tear.lineTo(w, h * 0.36);
        const rr = rand(3);
        let x = w, y = h * 0.36;
        while (x > x0) {
            x -= 8 + rr() * 22;
            y = h * 0.36 - ((w - x) / (w - x0)) * h * 0.36 + (rr() - 0.5) * 18;
            tear.lineTo(Math.max(x0, x), Math.max(0, y));
        }
        tear.closePath();
        this.tear = tear;
        g.save();
        g.clip(tear);
        g.fillStyle = c.base;
        g.fillRect(0, 0, w, h);
        for (let yy = 0; yy < h * 0.4; yy += 9) {
            for (let xx = x0 + ((yy / 9) % 2) * 4.5; xx < w; xx += 9) {
                const k = (xx - x0) / (w - x0);
                g.fillStyle = ink(0.32);
                g.beginPath(); g.arc(xx, yy, 0.6 + k * 2.4, 0, Math.PI * 2); g.fill();
            }
        }
        g.restore();
        g.strokeStyle = 'rgba(243,240,234,0.9)';
        g.lineWidth = 2;
        g.stroke(tear);
    }
    frame(g, w, h, t) {
        // scanline sweep
        const y = ((t * 0.08) % (h + 200)) - 100;
        g.fillStyle = rgbCss(live.accent, 0.1);
        g.fillRect(0, y, w, 40);
        // the stamp
        g.save();
        g.translate(w * 0.7, h * 0.8);
        g.rotate(-0.14);
        g.strokeStyle = rgbCss(live.accent, 0.18 + live.kick * 0.35);
        g.lineWidth = 3;
        g.strokeRect(-150, -34, 300, 68);
        g.font = '44px Anton';
        g.textAlign = 'center';
        g.fillStyle = rgbCss(live.accent, 0.14 + live.kick * 0.3);
        g.fillText('FAVOURITE', 0, 16);
        g.restore();
    }
}

const SCENES = { solar: Solar, schematic: Schematic, signal: Signal, thermal: Thermal, stage: Stage, redacted: Redacted };

export class Backdrop {
    constructor(canvas) {
        this.canvas = canvas;
        this.g = canvas.getContext('2d');
        this.scenes = {};
        this.name = 'solar';
        this.prev = null;
        this.fade = 1;
        this.enabled = true;
        new ResizeObserver(() => this.resize()).observe(canvas.parentElement);
        this.resize();
    }
    resize() {
        const r = this.canvas.parentElement.getBoundingClientRect();
        this.dpr = Math.min(1.5, window.devicePixelRatio || 1);
        this.w = Math.max(1, Math.round(r.width));
        this.h = Math.max(1, Math.round(r.height));
        this.canvas.width = Math.round(this.w * this.dpr);
        this.canvas.height = Math.round(this.h * this.dpr);
    }
    scene(name) {
        if (!this.scenes[name]) this.scenes[name] = new SCENES[name]();
        return this.scenes[name];
    }
    show(name) {
        if (name === this.name) return;
        this.prev = this.name;
        this.name = name;
        this.fade = 0;
    }
    draw(t, dt) {
        const g = this.g;
        g.setTransform(this.dpr, 0, 0, this.dpr, 0, 0);
        g.clearRect(0, 0, this.w, this.h);
        if (!this.enabled) return;
        const colors = {
            base: live.baseCss,
            lit: live.litCss,
            baseA: (a) => rgbCss(live.accentBase, a),
        };
        this.fade = Math.min(1, this.fade + dt * 3.5);
        if (this.prev && this.fade < 1) {
            g.globalAlpha = 1 - this.fade;
            this.scene(this.prev).render(g, this.w, this.h, t, colors);
        }
        g.globalAlpha = this.fade;
        this.scene(this.name).render(g, this.w, this.h, t, colors);
        g.globalAlpha = 1;
    }
}
